// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.application

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.ConstList
import evaka.core.EvakaEnv
import evaka.core.decision.Decision
import evaka.core.decision.DecisionDraft
import evaka.core.decision.DecisionDraftUpdate
import evaka.core.decision.DecisionService
import evaka.core.decision.DecisionType
import evaka.core.decision.fetchDecisionDrafts
import evaka.core.decision.getDecision
import evaka.core.decision.getDecisionsByApplication
import evaka.core.decision.reasoning.getApplicationDecisionReasoningStats
import evaka.core.decision.reasoning.resolveApplicableGenericReasoning
import evaka.core.decision.updateDecisionDrafts
import evaka.core.identity.Ssn
import evaka.core.person.CreatePersonBody
import evaka.core.person.PersonJSON
import evaka.core.person.createPerson
import evaka.core.person.getDependantGuardians
import evaka.core.person.getPersonById
import evaka.core.placement.PlacementPlanConfirmationStatus
import evaka.core.placement.PlacementPlanDetails
import evaka.core.placement.PlacementPlanDraft
import evaka.core.placement.PlacementPlanRejectReason
import evaka.core.placement.PlacementPlanService
import evaka.core.placement.PlacementPlanUnit
import evaka.core.placement.getPlacementPlanUnit
import evaka.core.placement.getPlacementPlans
import evaka.core.shared.ApplicationId
import evaka.core.shared.AreaId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.DecisionId
import evaka.core.shared.DecisionIndividualReasoningId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.PersonId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.DatabaseEnum
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.Forbidden
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import evaka.core.shared.utils.letIf
import evaka.core.vtj.VtjSyncService
import java.time.LocalDate
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

enum class ApplicationTypeToggle {
    CLUB,
    DAYCARE,
    PRESCHOOL,
    ALL,
}

enum class ApplicationPreschoolTypeToggle {
    PRESCHOOL_ONLY,
    PRESCHOOL_DAYCARE,
    PRESCHOOL_CLUB,
    PREPARATORY_ONLY,
    PREPARATORY_DAYCARE,
    DAYCARE_ONLY,
}

enum class ApplicationDistinctions {
    SECONDARY,
}

@ConstList("applicationDateTypeOptions")
enum class ApplicationDateType {
    DUE,
    START,
    ARRIVAL,
}

@ConstList(name = "applicationStatusOptions")
enum class ApplicationStatusOption : DatabaseEnum {
    SENT,
    WAITING_PLACEMENT,
    WAITING_UNIT_CONFIRMATION,
    WAITING_DECISION,
    WAITING_MAILING,
    WAITING_CONFIRMATION,
    REJECTED,
    ACTIVE,
    CANCELLED;

    override val sqlType: String = "application_status_type"
}

enum class TransferApplicationFilter {
    TRANSFER_ONLY,
    NO_TRANSFER,
    ALL,
}

enum class VoucherApplicationFilter {
    VOUCHER_FIRST_CHOICE,
    VOUCHER_ONLY,
    NO_VOUCHER,
}

@RestController
@RequestMapping("/employee/applications")
class ApplicationControllerV2(
    private val accessControl: AccessControl,
    private val vtjSyncService: VtjSyncService,
    private val applicationStateService: ApplicationStateService,
    private val placementPlanService: PlacementPlanService,
    private val decisionService: DecisionService,
    private val evakaEnv: EvakaEnv,
    private val featureConfig: FeatureConfig,
) {
    @PostMapping
    fun createPaperApplication(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: PaperApplicationCreateRequest,
    ): ApplicationId {
        val audit =
            AuditContext()
                .add(body.childId)
                .addMeta("applicationType", body.type)
                .observeDate(body.sentDate)
        val (guardianId, applicationId) =
            db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Global.CREATE_PAPER_APPLICATION,
                    )
                }
                val existingGuardianId =
                    body.guardianId
                        ?: body.guardianSsn
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { Ssn.parse(it) ?: throw BadRequest("Invalid guardian SSN") }
                            ?.let {
                                vtjSyncService
                                    .getOrCreatePerson(dbc, user.evakaUserId, clock, it)
                                    .person
                                    .id
                            }
                if (existingGuardianId != null) {
                    // The application form lists the guardian's dependants as other children.
                    // The guardian need not be a head of family yet, so the dependant-sync rule
                    // is not checked.
                    vtjSyncService.syncDependantsForFamilySetup(
                        dbc,
                        user.evakaUserId,
                        clock,
                        existingGuardianId,
                    )
                }
                vtjSyncService.ensureGuardiansSynced(dbc, user.evakaUserId, clock, body.childId)
                dbc.transaction { tx ->
                    val guardianId =
                        existingGuardianId
                            ?: body.guardianToBeCreated?.let { createPerson(tx, it) }
                            ?: throw BadRequest(
                                "Could not find guardian info from paper application request for ${body.childId}",
                            )
                    guardianId to
                        savePaperApplication(
                            tx,
                            user,
                            clock,
                            body,
                            guardianId,
                            applicationStateService,
                        )
                }
            }
        audit.add(guardianId).add(applicationId)
        audit.log(Audit.ApplicationCreate, clock)
        return applicationId
    }

    @PostMapping("/search")
    fun getApplicationSummaries(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: SearchApplicationRequest,
    ): PagedApplicationSummaries {
        if (
            body.periodStart != null && body.periodEnd != null && body.periodStart > body.periodEnd
        ) {
            throw BadRequest(
                "Date parameter periodEnd ($body.periodEnd) cannot be before periodStart ($body.periodStart)",
            )
        }
        val audit =
            AuditContext()
                .add(body.units.orEmpty())
                .add(body.areas.orEmpty())
                .addMeta("type", body.type)
                .observeDate(body.periodStart)
        body.statuses?.let { audit.addMeta("statuses", it) }
        body.basis?.let { audit.addMeta("basis", it) }
        body.preschoolType?.let { audit.addMeta("preschoolType", it) }
        body.dateType?.let { audit.addMeta("dateType", it) }
        body.distinctions?.let { audit.addMeta("distinctions", it) }
        body.transferApplications?.let { audit.addMeta("transferApplications", it) }
        body.voucherApplications?.let { audit.addMeta("voucherApplications", it) }
        return db.connect { dbc ->
                dbc.read { tx ->
                    val canReadServiceWorkerNotes =
                        accessControl.hasPermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Global.READ_SERVICE_WORKER_APPLICATION_NOTES,
                        )

                    val readWithoutAssistanceNeed =
                        accessControl.getAuthorizationFilter(
                            tx,
                            user,
                            clock,
                            Action.Application.READ,
                        )
                    val readWithAssistanceNeed =
                        accessControl.getAuthorizationFilter(
                            tx,
                            user,
                            clock,
                            Action.Application.READ_IF_HAS_ASSISTANCE_NEED,
                        )

                    if (readWithoutAssistanceNeed == null && readWithAssistanceNeed == null) {
                        throw Forbidden()
                    }

                    val summaries =
                        tx.fetchApplicationSummaries(
                            today = clock.today(),
                            params = body,
                            readWithoutAssistanceNeed = readWithoutAssistanceNeed,
                            readWithAssistanceNeed = readWithAssistanceNeed,
                            canReadServiceWorkerNotes = canReadServiceWorkerNotes,
                            matchAddresses =
                                accessControl.hasPermissionFor(
                                    tx,
                                    user,
                                    clock,
                                    Action.Global.SEARCH_PEOPLE_BY_ADDRESS,
                                ),
                        )
                    val permittedActions =
                        accessControl.getPermittedActions<ApplicationId, Action.Application>(
                            tx,
                            user,
                            clock,
                            summaries.data.map { it.id },
                        )
                    val reasoningStats =
                        if (evakaEnv.decisionReasoningEnabled)
                            tx.getApplicationDecisionReasoningStats(
                                summaries.data
                                    .filter { it.status == ApplicationStatus.WAITING_DECISION }
                                    .map { it.id }
                                    .toSet(),
                                featureConfig.decisionsWithoutReasonings,
                            )
                        else emptyMap()
                    summaries.copy(
                        data =
                            summaries.data.map {
                                val stats = reasoningStats[it.id]
                                it.copy(
                                    permittedActions = permittedActions[it.id] ?: emptySet(),
                                    individualReasoningCount = stats?.individualReasoningCount ?: 0,
                                    reasoningWarningCount = stats?.reasoningWarningCount ?: 0,
                                )
                            },
                    )
                }
            }
            .also {
                audit.addMeta("count", it.total)
                audit.log(Audit.ApplicationSearch, clock)
            }
    }

    @GetMapping("/by-guardian/{guardianId}")
    fun getGuardianApplicationSummaries(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable guardianId: PersonId,
    ): List<PersonApplicationSummary> {
        val audit = AuditContext().add(guardianId)
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Person.READ_APPLICATIONS,
                        guardianId,
                    )
                    it.fetchApplicationSummariesForGuardian(guardianId)
                }
            }
            .also { summaries ->
                audit
                    .add(summaries.map { it.applicationId })
                    .add(summaries.map { it.childId })
                    .add(summaries.mapNotNull { it.preferredUnitId })
                    .observeDate(summaries.mapNotNull { it.preferredStartDate }.minOrNull())
                audit.log(Audit.ApplicationRead, clock)
            }
    }

    @GetMapping("/by-child/{childId}")
    fun getChildApplicationSummaries(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
    ): List<PersonApplicationSummary> {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.READ_APPLICATION,
                        childId,
                    )
                    val filter =
                        accessControl.requireAuthorizationFilter(
                            it,
                            user,
                            clock,
                            Action.Application.READ,
                        )
                    it.fetchApplicationSummariesForChild(childId, filter)
                }
            }
            .also { summaries ->
                audit
                    .add(summaries.map { it.applicationId })
                    .add(summaries.map { it.guardianId })
                    .add(summaries.mapNotNull { it.preferredUnitId })
                    .observeDate(summaries.mapNotNull { it.preferredStartDate }.minOrNull())
                audit.log(Audit.ApplicationRead, clock)
            }
    }

    @GetMapping("/{applicationId}")
    fun getApplicationDetails(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
    ): ApplicationResponse {
        val audit = AuditContext().add(applicationId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    val application =
                        tx.fetchApplicationDetails(applicationId)
                            ?: throw NotFound("Application $applicationId was not found")

                    val action =
                        when {
                            application.form.child.assistanceNeeded -> {
                                Action.Application.READ_IF_HAS_ASSISTANCE_NEED
                            }

                            else -> {
                                Action.Application.READ
                            }
                        }
                    accessControl.requirePermissionFor(tx, user, clock, action, applicationId)

                    val decisionFilter =
                        accessControl.requireAuthorizationFilter(
                            tx,
                            user,
                            clock,
                            Action.Decision.READ,
                        )

                    val decisions = tx.getDecisionsByApplication(applicationId, decisionFilter)
                    val guardians =
                        tx.getDependantGuardians(application.childId).map(PersonJSON::from)

                    val attachments =
                        tx.getApplicationAttachments(applicationId).let { allAttachments ->
                            val permissions =
                                accessControl.checkPermissionFor(
                                    tx,
                                    user,
                                    clock,
                                    Action.Attachment.READ_APPLICATION_ATTACHMENT,
                                    allAttachments.map { it.id },
                                )
                            allAttachments.filter { attachment ->
                                permissions[attachment.id]?.isPermitted() ?: false
                            }
                        }

                    val permittedActions =
                        accessControl.getPermittedActions<ApplicationId, Action.Application>(
                            tx,
                            user,
                            clock,
                            applicationId,
                        )

                    audit
                        .add(application.childId)
                        .add(application.guardianId)
                        .add(guardians.map { it.id })
                        .add(decisions.map { it.id })
                        .add(decisions.map { it.unit.id })
                        .add(application.form.preferences.preferredUnits.map { it.id })
                        .add(attachments.map { it.id })
                        .observeDate(decisions.minOfOrNull { it.startDate })
                        .observeDate(application.form.preferences.preferredStartDate)

                    ApplicationResponse(
                        application = application.copy(attachments = attachments),
                        decisions = decisions,
                        guardians = guardians,
                        attachments = attachments,
                        permittedActions = permittedActions,
                    )
                }
            }
            .also { audit.log(Audit.ApplicationRead, clock) }
    }

    @PutMapping("/{applicationId}")
    fun updateApplication(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody application: ApplicationUpdate,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Application.UPDATE,
                        applicationId,
                    )
                    applicationStateService.updateApplicationContentsServiceWorker(
                        it,
                        user,
                        clock.now(),
                        audit,
                        applicationId,
                        application,
                        user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ApplicationUpdate, clock) }
    }

    @PostMapping("/{applicationId}/actions/send-application")
    fun sendApplication(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.sendApplication(it, user, clock, audit, applicationId)
                }
            }
            .also { audit.log(Audit.ApplicationSend, clock) }
    }

    @PutMapping("/{applicationId}/actions/update-and-send-application")
    fun updateAndSendApplication(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody application: ApplicationUpdate,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Application.UPDATE,
                        applicationId,
                    )
                    applicationStateService.updateApplicationContentsServiceWorker(
                        it,
                        user,
                        clock.now(),
                        audit,
                        applicationId,
                        application,
                        user.evakaUserId,
                    )
                    applicationStateService.sendApplication(it, user, clock, audit, applicationId)
                }
            }
            .also { audit.log(Audit.ApplicationSend, clock) }
    }

    @PostMapping("/{applicationId}/actions/set-verified")
    fun setApplicationVerified(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestParam confidential: Boolean?,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.setVerified(
                        it,
                        user,
                        clock,
                        audit,
                        applicationId,
                        confidential,
                    )
                }
            }
            .also { audit.log(Audit.ApplicationAdminDetailsUpdate, clock) }
    }

    @GetMapping("/{applicationId}/placement-draft")
    fun getPlacementPlanDraft(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
    ): PlacementPlanDraft {
        val audit = AuditContext().add(applicationId)
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Application.READ_PLACEMENT_PLAN_DRAFT,
                        applicationId,
                    )
                    placementPlanService.getPlacementPlanDraft(
                        it,
                        applicationId,
                        minStartDate = clock.today(),
                    )
                }
            }
            .also { draft ->
                audit
                    .add(draft.child.id)
                    .add(draft.preferredUnits.map { unit -> unit.id })
                    .add(draft.placements.map { placement -> placement.id })
                    .observeDate(draft.period.start)
                    .observeDate(draft.preschoolDaycarePeriod?.start)
                audit.log(Audit.PlacementPlanDraftRead, clock)
            }
    }

    private fun validateDecisionDrafts(
        decisionDrafts: List<DecisionDraft>,
    ): Pair<DecisionDraft, DecisionDraft?> {
        if (decisionDrafts.isEmpty()) {
            throw IllegalStateException("At least one decision draft must be provided")
        }
        if (decisionDrafts.size > 2) {
            throw IllegalStateException("At most two decision drafts can be provided")
        }
        if (decisionDrafts.size == 1) {
            return Pair(decisionDrafts[0], null)
        }
        val primaryDecision =
            decisionDrafts.firstOrNull {
                it.type in listOf(DecisionType.PRESCHOOL, DecisionType.PREPARATORY_EDUCATION)
            }
                ?: throw IllegalStateException(
                    "Found two decision drafts but none of them is of type ${DecisionType.PRESCHOOL} or ${DecisionType.PREPARATORY_EDUCATION}",
                )

        val connectedDecision = decisionDrafts.firstOrNull { it.id != primaryDecision.id }
        if (connectedDecision != null) {
            if (
                connectedDecision.type !in
                    listOf(DecisionType.PRESCHOOL_DAYCARE, DecisionType.PRESCHOOL_CLUB)
            ) {
                throw IllegalStateException(
                    "Found two decision drafts but the connected decision is not of type ${DecisionType.PRESCHOOL_DAYCARE} or ${DecisionType.PRESCHOOL_CLUB}",
                )
            }
        }
        return Pair(primaryDecision, connectedDecision)
    }

    @GetMapping("/{applicationId}/decision-drafts")
    fun getDecisionDrafts(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
    ): DecisionDraftGroup {
        val audit = AuditContext().add(applicationId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Application.READ_DECISION_DRAFT,
                        applicationId,
                    )

                    val application =
                        tx.fetchApplicationDetails(applicationId)
                            ?: throw NotFound("Application $applicationId not found")
                    audit.add(application.childId).add(application.guardianId)

                    if (application.status != ApplicationStatus.WAITING_DECISION) {
                        throw Conflict(
                            "Cannot get decision drafts for application with status ${application.status}",
                        )
                    }

                    val placementUnit = tx.getPlacementPlanUnit(applicationId)
                    audit.add(placementUnit.id)

                    val decisionDrafts =
                        tx.fetchDecisionDrafts(applicationId).letIf(
                            evakaEnv.decisionReasoningEnabled,
                        ) { drafts ->
                            drafts.map {
                                it.copy(
                                    genericReasoning =
                                        if (it.type in featureConfig.decisionsWithoutReasonings)
                                            null
                                        else
                                            resolveApplicableGenericReasoning(
                                                tx,
                                                it.type,
                                                it.startDate,
                                            ),
                                )
                            }
                        }
                    decisionDrafts.forEach { audit.add(it.id).observeDate(it.startDate) }

                    val (primaryDecision, connectedDecision) =
                        validateDecisionDrafts(decisionDrafts)

                    val applicationGuardian =
                        tx.getPersonById(application.guardianId)
                            ?: throw NotFound("Guardian ${application.guardianId} not found")
                    val child =
                        tx.getPersonById(application.childId)
                            ?: throw NotFound("Child ${application.childId} not found")
                    val vtjGuardians = tx.getDependantGuardians(child.id)

                    val applicationGuardianIsVtjGuardian: Boolean = vtjGuardians.any {
                        it.id == application.guardianId
                    }
                    val otherGuardian =
                        tx.getApplicationOtherGuardians(applicationId)
                            .also { audit.add(it) }
                            .firstOrNull()
                            ?.let { tx.getPersonById(it) }

                    DecisionDraftGroup(
                        decisions = decisionDrafts,
                        primaryDecision = primaryDecision,
                        connectedDecision = connectedDecision,
                        placementUnit = placementUnit,
                        guardian =
                            GuardianInfo(
                                firstName = applicationGuardian.firstName,
                                lastName = applicationGuardian.lastName,
                                ssn = applicationGuardian.ssn?.value,
                                isVtjGuardian = applicationGuardianIsVtjGuardian,
                            ),
                        child =
                            ChildInfo(
                                firstName = child.firstName,
                                lastName = child.lastName,
                                ssn = child.ssn?.value,
                            ),
                        otherGuardian =
                            otherGuardian?.let {
                                GuardianInfo(
                                    id = it.id,
                                    firstName = it.firstName,
                                    lastName = it.lastName,
                                    ssn = it.ssn?.value,
                                    isVtjGuardian = true,
                                )
                            },
                    )
                }
            }
            .also { audit.log(Audit.DecisionDraftRead, clock) }
    }

    @GetMapping(
        "/{applicationId}/decision-drafts/{decisionId}/preview",
        produces = [MediaType.APPLICATION_PDF_VALUE],
    )
    fun previewDecisionDraftPdf(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @PathVariable decisionId: DecisionId,
        @RequestParam unitId: DaycareId,
        @RequestParam startDate: LocalDate,
        @RequestParam endDate: LocalDate,
        @RequestParam(required = false)
        individualReasoningIds: Set<DecisionIndividualReasoningId> = emptySet(),
    ): ResponseEntity<ByteArrayResource> {
        val audit = AuditContext().add(applicationId).add(decisionId).observeDate(startDate)
        val pdf =
            db.connect { dbc ->
                    dbc.read { tx ->
                        accessControl.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Application.READ_DECISION_DRAFT,
                            applicationId,
                        )

                        val application =
                            tx.fetchApplicationDetails(applicationId)
                                ?: throw NotFound("Application $applicationId not found")
                        val otherGuardians = tx.getApplicationOtherGuardians(applicationId)
                        audit
                            .add(application.childId)
                            .add(application.guardianId)
                            .add(otherGuardians)

                        if (application.status != ApplicationStatus.WAITING_DECISION) {
                            throw Conflict(
                                "Cannot preview decision drafts for application with status ${application.status}",
                            )
                        }

                        val decision =
                            tx.getDecision(decisionId)?.takeIf {
                                it.applicationId == applicationId && it.sentDate == null
                            }
                                ?: throw NotFound(
                                    "No decision draft $decisionId in application $applicationId",
                                )

                        decisionService.previewDecisionPdf(
                            tx,
                            clock,
                            decision,
                            unitId = unitId,
                            startDate = startDate,
                            endDate = endDate,
                            individualReasoningIds = individualReasoningIds,
                        )
                    }
                }
                .also { audit.log(Audit.DecisionDraftPreviewPdf, clock) }
        val resource = ByteArrayResource(pdf.bytes)
        return ResponseEntity.ok()
            .contentLength(resource.contentLength())
            .contentType(MediaType.APPLICATION_PDF)
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(pdf.name, Charsets.UTF_8).build().toString(),
            )
            .body(resource)
    }

    @PutMapping("/{applicationId}/decision-drafts")
    fun updateDecisionDrafts(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody body: List<DecisionDraftUpdate>,
    ) {
        val audit =
            AuditContext()
                .add(applicationId)
                .add(body.map { it.id })
                .add(body.map { it.unitId })
                .add(body.flatMap { it.individualReasoningIds })
        body.forEach { audit.observeDate(it.startDate) }
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Application.UPDATE_DECISION_DRAFT,
                        applicationId,
                    )
                    tx.fetchApplicationDetails(applicationId)?.also { application ->
                        audit.add(application.childId).add(application.guardianId)
                    }
                    tx.getApplicationOtherGuardians(applicationId).also { audit.add(it) }
                    updateDecisionDrafts(
                        tx,
                        applicationId,
                        body,
                        clock.now(),
                        user.evakaUserId,
                        evakaEnv.decisionReasoningEnabled,
                        featureConfig.decisionsWithoutReasonings,
                    )
                }
            }
            .also { audit.log(Audit.DecisionDraftUpdate, clock) }
    }

    @PostMapping("/placement-proposals/{unitId}/accept")
    fun acceptPlacementProposal(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @RequestBody body: AcceptPlacementProposalRequest,
    ) {
        val audit = AuditContext().add(unitId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.confirmPlacementProposalChanges(
                        it,
                        user,
                        clock,
                        audit,
                        unitId,
                        body.rejectReasonTranslations,
                    )
                }
            }
            .also { audit.log(Audit.PlacementProposalAccept, clock) }
    }

    @PostMapping("/{applicationId}/actions/create-placement-plan")
    fun createPlacementPlan(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody body: DaycarePlacementPlan,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Application.CREATE_PLACEMENT_PLAN,
                        applicationId,
                    )
                    applicationStateService.createPlacementPlan(
                        it,
                        user,
                        clock,
                        audit,
                        applicationId,
                        body,
                    )
                }
            }
            .also { audit.log(Audit.PlacementPlanCreate, clock) }
    }

    @PostMapping("/{applicationId}/actions/respond-to-placement-proposal")
    fun respondToPlacementProposal(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody body: PlacementProposalConfirmationUpdate,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.respondToPlacementProposal(
                        it,
                        user,
                        clock,
                        audit,
                        applicationId,
                        body.status,
                        body.reason,
                        body.otherReason,
                    )
                }
            }
            .also { audit.log(Audit.PlacementPlanRespond, clock) }
    }

    @PostMapping("/{applicationId}/actions/accept-decision")
    fun acceptDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody body: AcceptDecisionRequest,
    ) {
        val audit = AuditContext().add(applicationId).add(body.decisionId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.acceptDecision(
                        it,
                        user,
                        clock,
                        audit,
                        applicationId,
                        body.decisionId,
                        body.requestedStartDate,
                    )
                }
            }
            .also { audit.log(Audit.DecisionAccept, clock) }
    }

    @PostMapping("/{applicationId}/actions/reject-decision")
    fun rejectDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestBody body: RejectDecisionRequest,
    ) {
        val audit = AuditContext().add(applicationId).add(body.decisionId)
        db.connect { dbc ->
                dbc.transaction {
                    applicationStateService.rejectDecision(
                        it,
                        user,
                        clock,
                        audit,
                        applicationId,
                        body.decisionId,
                    )
                }
            }
            .also { audit.log(Audit.DecisionReject, clock) }
    }

    @PostMapping("/{applicationId}/actions/cancel-application")
    fun cancelApplication(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @RequestParam confidential: Boolean?,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    applicationStateService.cancelApplication(
                        tx,
                        user,
                        clock,
                        audit,
                        applicationId,
                        confidential,
                    )
                }
            }
            .also { audit.log(Audit.ApplicationCancel, clock) }
    }

    @PostMapping("/{applicationId}/actions/{action}")
    fun simpleApplicationAction(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable applicationId: ApplicationId,
        @PathVariable action: SimpleApplicationAction,
    ) {
        val audit = AuditContext().add(applicationId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    applicationStateService.doSimpleAction(
                        tx,
                        user,
                        clock,
                        audit,
                        action,
                        applicationId,
                    )
                }
            }
            .also { audit.log(action.auditEvent, clock) }
    }

    @PostMapping("/batch/actions/{action}")
    fun simpleBatchAction(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable action: SimpleApplicationAction,
        @RequestBody body: SimpleBatchRequest,
    ) {
        val audit = AuditContext().add(body.applicationIds)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    applicationStateService.doSimpleAction(
                        tx,
                        user,
                        clock,
                        audit,
                        action,
                        body.applicationIds,
                    )
                }
            }
            .also { audit.log(action.auditEvent, clock) }
    }

    @GetMapping("/units/{unitId}")
    fun getUnitApplications(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
    ): UnitApplications {
        val audit = AuditContext().add(unitId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_APPLICATIONS_AND_PLACEMENT_PLANS,
                        unitId,
                    )
                    val placementProposals =
                        tx.getPlacementPlans(
                            clock.today(),
                            unitId,
                            null,
                            null,
                            listOf(ApplicationStatus.WAITING_UNIT_CONFIRMATION),
                        )
                    val placementPlans =
                        tx.getPlacementPlans(
                            clock.today(),
                            unitId,
                            null,
                            null,
                            listOf(
                                ApplicationStatus.WAITING_CONFIRMATION,
                                ApplicationStatus.WAITING_MAILING,
                                ApplicationStatus.REJECTED,
                            ),
                        )
                    val applications = tx.getApplicationUnitSummaries(unitId)
                    val transferApplications =
                        if (
                            accessControl.hasPermissionFor(
                                tx,
                                user,
                                clock,
                                Action.Unit.READ_TRANSFER_APPLICATIONS,
                                unitId,
                            )
                        )
                            tx.getTransferApplicationUnitSummaries(unitId, clock.today())
                        else null
                    val plans = placementProposals + placementPlans
                    audit
                        .add(plans.map { it.id })
                        .add(plans.map { it.applicationId })
                        .add(plans.map { it.child.id })
                        .add(applications.map { it.applicationId })
                        .add(transferApplications.orEmpty().map { it.applicationId })
                        .observeDate(applications.minOfOrNull { it.preferredStartDate })
                        .observeDate(plans.minOfOrNull { it.period.start })
                        .observeDate(
                            transferApplications.orEmpty().minOfOrNull { it.preferredStartDate },
                        )
                    UnitApplications(
                        placementProposals = placementProposals,
                        placementPlans = placementPlans,
                        applications = applications,
                        transferApplications = transferApplications,
                    )
                }
            }
            .also { audit.log(Audit.UnitApplicationsRead, clock) }
    }
}

data class PaperApplicationCreateRequest(
    val childId: ChildId,
    val guardianId: PersonId? = null,
    val guardianToBeCreated: CreatePersonBody?,
    val guardianSsn: String? = null,
    val type: ApplicationType,
    val sentDate: LocalDate,
    val hideFromGuardian: Boolean,
    val transferApplication: Boolean,
)

data class SearchApplicationRequest(
    val page: Int?,
    val sortBy: ApplicationSortColumn?,
    val sortDir: ApplicationSortDirection?,
    val areas: List<AreaId>?,
    val units: List<DaycareId>?,
    val basis: List<ApplicationBasis>?,
    val type: ApplicationTypeToggle,
    val preschoolType: List<ApplicationPreschoolTypeToggle>?,
    val statuses: List<ApplicationStatusOption>?,
    val dateType: List<ApplicationDateType>?,
    val distinctions: List<ApplicationDistinctions>?,
    val periodStart: LocalDate?,
    val periodEnd: LocalDate?,
    val searchTerms: String?,
    val transferApplications: TransferApplicationFilter?,
    val voucherApplications: VoucherApplicationFilter?,
)

data class ApplicationResponse(
    val application: ApplicationDetails,
    val decisions: List<Decision>,
    val guardians: List<PersonJSON>,
    val attachments: List<ApplicationAttachment>,
    val permittedActions: Set<Action.Application>,
)

data class SimpleBatchRequest(val applicationIds: Set<ApplicationId>)

data class PlacementProposalConfirmationUpdate(
    val status: PlacementPlanConfirmationStatus,
    val reason: PlacementPlanRejectReason?,
    val otherReason: String?,
)

data class AcceptPlacementProposalRequest(
    val rejectReasonTranslations: Map<PlacementPlanRejectReason, String>,
)

data class DaycarePlacementPlan(
    val unitId: DaycareId,
    val period: FiniteDateRange,
    val preschoolDaycarePeriod: FiniteDateRange? = null,
)

data class AcceptDecisionRequest(val decisionId: DecisionId, val requestedStartDate: LocalDate)

data class RejectDecisionRequest(val decisionId: DecisionId)

data class DecisionDraftGroup(
    val decisions: List<DecisionDraft>, // deprecated
    val primaryDecision: DecisionDraft,
    val connectedDecision: DecisionDraft?,
    val placementUnit: PlacementPlanUnit,
    val guardian: GuardianInfo,
    val otherGuardian: GuardianInfo?,
    val child: ChildInfo,
)

data class ChildInfo(val ssn: String?, val firstName: String, val lastName: String)

data class GuardianInfo(
    val id: PersonId? = null,
    val ssn: String?,
    val firstName: String,
    val lastName: String,
    val isVtjGuardian: Boolean,
)

data class UnitApplications(
    val placementProposals: List<PlacementPlanDetails>,
    val placementPlans: List<PlacementPlanDetails>,
    val applications: List<ApplicationUnitSummary>,
    val transferApplications: List<TransferApplicationUnitSummary>?,
)
