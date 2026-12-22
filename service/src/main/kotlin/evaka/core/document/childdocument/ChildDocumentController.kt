// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.EvakaEnv
import evaka.core.caseprocess.CaseProcessState
import evaka.core.caseprocess.deleteOrphanedCaseProcesses
import evaka.core.caseprocess.getCaseProcessByChildDocumentId
import evaka.core.caseprocess.getChildDocumentCaseProcessId
import evaka.core.caseprocess.insertCaseProcess
import evaka.core.caseprocess.insertCaseProcessHistoryRow
import evaka.core.caseprocess.updateDocumentCaseProcessHistory
import evaka.core.document.CITIZEN_DOCUMENT_CREATION_DAYS_BEFORE_PLACEMENT
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentTemplate
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.getCurrentOrNextPlacement
import evaka.core.document.getTemplate
import evaka.core.document.isTemplateApplicableToPlacement
import evaka.core.employee.Employee
import evaka.core.person.listPersonByDuplicateOf
import evaka.core.placement.getPlacementsForChildDuring
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildDocumentDecisionId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildDocumentPublishedVersionId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.EmployeeId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.GroupId
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.psqlCause
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import java.time.LocalDate
import org.jdbi.v3.core.JdbiException
import org.postgresql.util.PSQLState
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/employee/child-documents")
class ChildDocumentController(
    private val accessControl: AccessControl,
    private val childDocumentService: ChildDocumentService,
    private val featureConfig: FeatureConfig,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val evakaEnv: EvakaEnv,
) {
    @PostMapping("/document")
    fun createDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: ChildDocumentCreateRequest,
    ): ChildDocumentId {
        val audit = AuditContext().add(body.childId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.CREATE_CHILD_DOCUMENT,
                        body.childId,
                    )

                    val template =
                        getTemplateForNewDocument(tx, body.childId, body.templateId, clock)
                    if (template.type.decision) {
                        throw BadRequest(
                            "Cannot create document. Template ${body.templateId} is for decision",
                        )
                    }
                    createChildDocument(tx, user, clock, body.childId, template).also {
                        audit.add(it)
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentCreate, clock) }
    }

    @PostMapping("/decision")
    fun createDecisionDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: ChildDocumentCreateRequest,
    ): ChildDocumentId {
        val audit = AuditContext().add(body.childId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.CREATE_CHILD_DECISION_DOCUMENT,
                        body.childId,
                    )

                    val template =
                        getTemplateForNewDocument(tx, body.childId, body.templateId, clock)
                    if (!template.type.decision) {
                        throw BadRequest(
                            "Cannot create decision. Template ${body.templateId} is not for decision",
                        )
                    }
                    createChildDocument(tx, user, clock, body.childId, template).also {
                        audit.add(it)
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentCreate, clock) }
    }

    /**
     * A document of a process template joins the child's open case of the process, or opens a new
     * case when the child has none. A document of a plain template has no case.
     */
    private fun createChildDocument(
        tx: Database.Transaction,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        childId: ChildId,
        template: DocumentTemplate,
    ): ChildDocumentId {
        val now = clock.now()
        val process =
            template.process
                ?: return tx.insertChildDocument(
                    childId = childId,
                    templateId = template.id,
                    now = now,
                    userId = user.evakaUserId,
                    processId = null,
                    casePrimary = false,
                )

        tx.lockChildDocumentCases(childId)
        val openCase = tx.getOpenChildDocumentCase(childId, process.id)
        if (openCase != null && !openCase.acceptsDocuments)
            throw Conflict("The child's open case of the process doesn't accept documents now")
        val caseProcessId =
            openCase?.id
                ?: tx.insertCaseProcess(
                        processDefinitionNumber = template.processDefinitionNumber!!,
                        year = now.year,
                        organization = featureConfig.archiveMetadataOrganization,
                        archiveDurationMonths = template.archiveDurationMonths!!,
                        documentProcessId = process.id,
                    )
                    .id
                    .also { processId ->
                        tx.insertCaseProcessHistoryRow(
                            processId = processId,
                            state = CaseProcessState.INITIAL,
                            now = now,
                            userId = user.evakaUserId,
                        )
                    }

        return tx.insertChildDocument(
            childId = childId,
            templateId = template.id,
            now = now,
            userId = user.evakaUserId,
            processId = caseProcessId,
            casePrimary = tx.isCasePrimaryType(process.id, template.type, now.toLocalDate()),
        )
    }

    @GetMapping("/cases")
    fun getCases(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam childId: PersonId,
    ): List<ChildDocumentCase> {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.READ_CHILD_DOCUMENT,
                        childId,
                    )
                    val duplicates =
                        tx.listPersonByDuplicateOf(childId).also { duplicates ->
                            audit.add(duplicates.map { it.id })
                        }
                    tx.getChildDocumentCases(
                            listOf(ChildId(childId.raw)) + duplicates.map { ChildId(it.id.raw) },
                        )
                        .also { cases -> audit.add(cases.map { it.id }) }
                }
            }
            .also { audit.log(Audit.ChildDocumentCasesRead, clock) }
    }

    /**
     * Process templates the user can create a document from for the child now, each with the open
     * case that the document would join
     */
    @GetMapping("/case-document-templates")
    fun getCaseDocumentTemplateOptions(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam childId: ChildId,
    ): List<CaseDocumentTemplateOption> {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.READ_CHILD_DOCUMENT,
                        childId,
                    )
                    val permittedActions =
                        accessControl.getPermittedActions<ChildId, Action.Child>(
                            tx,
                            user,
                            clock,
                            childId,
                        )
                    val placement =
                        tx.getCurrentOrNextPlacement(
                            childId,
                            clock.today(),
                            CITIZEN_DOCUMENT_CREATION_DAYS_BEFORE_PLACEMENT,
                        )
                    tx.getCaseDocumentTemplateOptions(childId, placement, clock.today()).filter {
                        if (it.type.decision)
                            Action.Child.CREATE_CHILD_DECISION_DOCUMENT in permittedActions
                        else Action.Child.CREATE_CHILD_DOCUMENT in permittedActions
                    }
                }
            }
            .also { options ->
                audit.addMeta("count", options.size)
                audit.log(Audit.ChildDocumentCaseTemplatesRead, clock)
            }
    }

    @PostMapping("/cases/{caseId}/close")
    fun closeCase(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable caseId: CaseProcessId,
    ) {
        val audit = AuditContext().add(caseId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    val case =
                        tx.getChildDocumentCase(caseId) ?: throw NotFound("Case $caseId not found")
                    audit.add(case.childId)
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.CLOSE_CHILD_DOCUMENT_CASE,
                        case.childId,
                    )
                    if (!case.canClose) throw BadRequest("The case can't be closed by hand now")
                    tx.insertCaseProcessHistoryRow(
                        processId = caseId,
                        state = CaseProcessState.COMPLETED,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentCaseClose, clock) }
    }

    @PutMapping
    fun createDocuments(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: ChildDocumentsCreateRequest,
    ) {
        val audit = AuditContext().add(body.childIds)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.CREATE_CHILD_DOCUMENT,
                        body.childIds,
                    )
                    val template =
                        tx.getTemplate(body.templateId)
                            ?: throw NotFound("Template ${body.templateId} not found")
                    if (template.type != ChildDocumentType.CITIZEN_BASIC)
                        throw BadRequest("Template ${body.templateId} not supported")
                    if (!template.validity.includes(clock.today()))
                        throw BadRequest("Template ${body.templateId} not active")
                    if (!template.published)
                        throw BadRequest("Template ${body.templateId} not published")
                    val alreadyStarted =
                        template.process?.let { tx.getChildrenWithOpenCase(it.id, body.childIds) }
                            ?: tx.getNonCompletedChildDocumentChildIds(template.id, body.childIds)
                    if (alreadyStarted.isNotEmpty()) {
                        throw Conflict(
                            "Children $alreadyStarted already have an unfinished document or an open case of the same template",
                        )
                    }
                    body.childIds.map { childId ->
                        createChildDocument(tx, user, clock, childId, template).also {
                            audit.add(it)
                            updateChildDocumentStatusForward(
                                tx,
                                user,
                                clock,
                                it,
                                DocumentStatus.CITIZEN_DRAFT,
                                audit,
                            )
                        }
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentsCreate, clock) }
    }

    @GetMapping
    fun getDocuments(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam childId: PersonId,
    ): List<ChildDocumentSummaryWithPermittedActions> {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.READ_CHILD_DOCUMENT,
                        childId,
                    )
                    val duplicates =
                        tx.listPersonByDuplicateOf(childId).also { duplicates ->
                            audit.add(duplicates.map { it.id })
                        }
                    val documents =
                        tx.getChildDocuments(childId) +
                            duplicates.flatMap { duplicate -> tx.getChildDocuments(duplicate.id) }

                    val permittedActions =
                        accessControl.getPermittedActions<ChildDocumentId, Action.ChildDocument>(
                            tx,
                            user,
                            clock,
                            documents.map { it.id },
                        )
                    val readableDocuments = documents.filter {
                        permittedActions[it.id]?.contains(Action.ChildDocument.READ) == true
                    }
                    val attachments =
                        getAttachmentsWithPermissions(
                            tx,
                            user,
                            clock,
                            readableDocuments.map { it.id },
                        )
                    readableDocuments
                        .map { document ->
                            ChildDocumentSummaryWithPermittedActions(
                                document,
                                permittedActions.getValue(document.id),
                                attachments[document.id].orEmpty(),
                            )
                        }
                        .onEach {
                            audit
                                .add(it.data.id)
                                .add(it.attachments.map { attachment -> attachment.data.versionId })
                                .observeDate(
                                    (it.data.publishedAt ?: it.data.modifiedAt).toLocalDate(),
                                )
                        }
                }
            }
            .also { audit.log(Audit.ChildDocumentRead, clock) }
    }

    data class ChildDocumentSummaryWithPermittedActions(
        val data: ChildDocumentSummary,
        val permittedActions: Set<Action.ChildDocument>,
        val attachments: List<ChildDocumentAttachmentWithPermission>,
    )

    private fun getAttachmentsWithPermissions(
        tx: Database.Read,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        documentIds: Collection<ChildDocumentId>,
    ): Map<ChildDocumentId, List<ChildDocumentAttachmentWithPermission>> {
        val attachments = tx.getChildDocumentAttachments(documentIds)
        val permittedActions =
            accessControl.getPermittedActions<ChildDocumentId, Action.ChildDocument>(
                tx,
                user,
                clock,
                attachments.values.flatten().map { it.attachedDocumentId }.distinct(),
            )
        return attachments.mapValues { (_, documentAttachments) ->
            documentAttachments.map {
                ChildDocumentAttachmentWithPermission(
                    data = it,
                    canDownload =
                        permittedActions[it.attachedDocumentId]?.contains(
                            Action.ChildDocument.DOWNLOAD,
                        ) == true,
                )
            }
        }
    }

    @GetMapping("/{documentId}")
    fun getDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): ChildDocumentWithPermittedActions {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit
                        .add(document.child.id)
                        .observeDate((document.publishedAt ?: document.modifiedAt).toLocalDate())

                    val permittedActions =
                        accessControl.getPermittedActions<ChildDocumentId, Action.ChildDocument>(
                            tx,
                            user,
                            clock,
                            documentId,
                        )

                    val caseProcess =
                        tx.getCaseProcessByChildDocumentId(documentId)?.let {
                            ChildDocumentCaseProcess(
                                caseIdentifier = it.caseIdentifier,
                                closed =
                                    it.history.lastOrNull()?.state == CaseProcessState.COMPLETED,
                            )
                        }

                    ChildDocumentWithPermittedActions(
                        data = document,
                        permittedActions = permittedActions,
                        caseProcess = caseProcess,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentRead, clock) }
    }

    @GetMapping("/{documentId}/decision-makers")
    fun getChildDocumentDecisionMakers(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): List<Employee> {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ,
                        documentId,
                    )

                    tx.getChildDocumentDecisionMakers(documentId)
                }
            }
            .also { audit.log(Audit.ChildDocumentReadDecisionMakers, clock) }
    }

    data class UpdateChildDocumentContentRequest(
        val content: DocumentContent,
        val expectedContentVersion: Int,
    )

    data class UpdateChildDocumentContentResponse(val contentVersion: Int)

    @PutMapping("/{documentId}/content")
    fun updateDocumentContent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: UpdateChildDocumentContentRequest,
    ): UpdateChildDocumentContentResponse {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)

                    if (!document.status.employeeEditable)
                        throw BadRequest("Cannot update contents of document in this status")

                    assertTemplateValidityNotEnded(document, clock.today())

                    validateContentAgainstTemplate(body.content, document.template.content)

                    tx.getCurrentWriteLock(documentId, clock.now())?.also { lock ->
                        if (lock.lockedBy != user.id) {
                            throw Conflict(
                                message = "Did not own the lock on the document",
                                errorCode = "invalid-lock",
                            )
                        }
                    }

                    UpdateChildDocumentContentResponse(
                        contentVersion =
                            tx.updateChildDocumentContent(
                                documentId,
                                document.status,
                                body.content,
                                body.expectedContentVersion,
                                clock.now(),
                                user.evakaUserId,
                            ),
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentUpdateContent, clock) }
    }

    data class DocumentLockResponse(
        val lockTakenSuccessfully: Boolean,
        val currentLock: DocumentWriteLock,
    )

    data class DocumentEditStatus(
        val activeLockByOther: DocumentWriteLock?,
        val contentVersion: Int,
    )

    @GetMapping("/{documentId}/edit-status")
    fun getDocumentEditStatus(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): DocumentEditStatus {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    audit.add(
                        tx.getChildDocumentChildId(documentId)
                            ?: throw NotFound("Document $documentId not found"),
                    )
                    DocumentEditStatus(
                        activeLockByOther =
                            tx.getCurrentWriteLock(documentId, clock.now())?.takeIf {
                                it.lockedBy != user.evakaUserId
                            },
                        contentVersion = tx.getChildDocumentContentVersion(documentId),
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentReadEditStatus, clock) }
    }

    @PutMapping("/{documentId}/lock")
    fun takeDocumentWriteLock(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): DocumentLockResponse {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    assertTemplateValidityNotEnded(document, clock.today())
                    val success = tx.tryTakeWriteLock(documentId, clock.now(), user.evakaUserId)
                    val currentLock =
                        tx.getCurrentWriteLock(documentId, clock.now())
                            ?: throw IllegalStateException("lock should exist now")
                    DocumentLockResponse(
                            lockTakenSuccessfully = success && currentLock.lockedBy == user.id,
                            currentLock = currentLock,
                        )
                        .also { audit.addMeta("lockTaken", it.lockTakenSuccessfully) }
                }
            }
            .also { audit.log(Audit.ChildDocumentTryTakeLockOnContent, clock) }
    }

    @PutMapping("/{documentId}/publish")
    fun publishDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ) {
        val audit = AuditContext().add(documentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.PUBLISH,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.manuallyPublishable)
                        throw BadRequest("Document type is not publishable")
                    assertTemplateValidityNotEnded(document, clock.today())

                    childDocumentService.publishAndScheduleNotifications(
                        tx,
                        user,
                        documentId,
                        clock.now(),
                        emailPolicy = EmailNotificationPolicy.ON_NEW_VERSION,
                        audit,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentPublish, clock) }
    }

    data class StatusChangeRequest(
        // needed to ensure idempotency
        val newStatus: DocumentStatus,
    )

    @PutMapping("/{documentId}/next-status")
    fun nextDocumentStatus(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: StatusChangeRequest,
    ) {
        val audit = AuditContext().add(documentId).addMeta("newStatus", body.newStatus)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.NEXT_STATUS,
                        documentId,
                    )

                    updateChildDocumentStatusForward(
                        tx,
                        user,
                        clock,
                        documentId,
                        body.newStatus,
                        audit,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentNextStatus, clock) }
    }

    private fun updateChildDocumentStatusForward(
        tx: Database.Transaction,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        documentId: ChildDocumentId,
        newStatus: DocumentStatus,
        audit: AuditContext,
    ) {
        val document = tx.getChildDocument(documentId) ?: throw NotFound()
        audit.add(document.child.id)
        assertTemplateValidityNotEnded(document, clock.today())
        val statusTransition =
            validateStatusTransition(
                document = document,
                requestedStatus = newStatus,
                goingForward = true,
            )

        tx.updateChildDocumentStatus(
            id = documentId,
            statusTransition = statusTransition,
            now = clock.now(),
            answeredBy =
                user.evakaUserId.takeIf {
                    document.template.type == ChildDocumentType.CITIZEN_BASIC &&
                        statusTransition.newStatus == DocumentStatus.COMPLETED
                },
            userId = user.evakaUserId,
        )

        // decisions are published when accepted/rejected, not on status change
        if (!document.template.type.decision) {
            childDocumentService.publishAndScheduleNotifications(
                tx,
                user,
                documentId,
                clock.now(),
                emailPolicy =
                    if (statusTransition.newStatus == DocumentStatus.CITIZEN_DRAFT) {
                        EmailNotificationPolicy.ALWAYS
                    } else {
                        EmailNotificationPolicy.ON_NEW_VERSION
                    },
                audit,
            )
        }

        updateDocumentCaseProcessHistory(
            tx = tx,
            document = document,
            newStatus = statusTransition.newStatus,
            now = clock.now(),
            userId = user.evakaUserId,
        )
    }

    @PutMapping("/{documentId}/prev-status")
    fun prevDocumentStatus(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: StatusChangeRequest,
    ) {
        val audit = AuditContext().add(documentId).addMeta("newStatus", body.newStatus)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.PREV_STATUS,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)

                    if (document.archivedAt != null) {
                        throw BadRequest(
                            "Archived document cannot be moved to previous status",
                            errorCode = "document-archived",
                        )
                    }
                    assertTemplateValidityNotEnded(document, clock.today())

                    if (tx.caseHasDocumentsCreatedAfter(documentId)) {
                        throw BadRequest("A later document of the case already exists")
                    }

                    val statusTransition =
                        validateStatusTransition(
                            document = document,
                            requestedStatus = body.newStatus,
                            goingForward = false,
                        )

                    tx.updateChildDocumentStatus(
                        documentId,
                        statusTransition,
                        clock.now(),
                        userId = user.evakaUserId,
                    )

                    updateDocumentCaseProcessHistory(
                        tx = tx,
                        document = document,
                        newStatus = statusTransition.newStatus,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentPrevStatus, clock) }
    }

    @DeleteMapping("/{documentId}")
    fun deleteDraftDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ) {
        val audit = AuditContext().add(documentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.DELETE,
                        documentId,
                    )
                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id).addMeta("templateName", document.template.name)

                    val processId = tx.getChildDocumentCaseProcessId(documentId)
                    if (tx.caseHasDocumentsCreatedAfter(documentId)) {
                        throw BadRequest("A later document of the case already exists")
                    }
                    if (tx.isAttachedToOtherDocument(documentId)) {
                        throw BadRequest("The document is attached to another document")
                    }

                    val publishedVersions = tx.getChildDocumentPublishedVersions(documentId)

                    val documentKeysToDelete = publishedVersions.mapNotNull { it.documentKey }
                    if (documentKeysToDelete.isNotEmpty()) {
                        asyncJobRunner.plan(
                            tx = tx,
                            payloads =
                                documentKeysToDelete.map { AsyncJob.DeleteChildDocumentPdf(it) },
                            runAt = clock.now(),
                        )
                    }

                    tx.deleteChildDocumentDraft(documentId)
                    tx.deleteOrphanedCaseProcesses(listOfNotNull(processId))
                }
            }
            .also { audit.log(Audit.ChildDocumentDelete, clock) }
    }

    @PostMapping("/{documentId}/archive")
    fun planArchiveChildDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        archivalEnabled: Boolean = evakaEnv.archivalEnabled,
    ) {
        if (!archivalEnabled) {
            throw BadRequest("Document archival is not enabled")
        }

        val audit = AuditContext().add(documentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.ARCHIVE,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")

                    audit.add(document.child.id)

                    if (!document.template.archiveExternally) {
                        throw BadRequest("Document template is not marked for external archiving")
                    }
                    if (document.status != DocumentStatus.COMPLETED) {
                        throw BadRequest("Document must be in COMPLETED status to be archived")
                    }
                    if (document.archivedAt != null) {
                        throw BadRequest(
                            "Document is already archived",
                            errorCode = "document-archived",
                        )
                    }

                    asyncJobRunner.plan(
                        tx = tx,
                        payloads = listOf(AsyncJob.ArchiveChildDocument(documentId, user)),
                        runAt = clock.now(),
                        retryCount = 1,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentArchive, clock) }
    }

    @GetMapping("/non-completed")
    fun getNonCompletedChildDocumentChildIds(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam templateId: DocumentTemplateId,
        @RequestParam groupId: GroupId,
    ): Set<ChildId> {
        val audit = AuditContext().add(templateId).add(groupId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Group.CREATE_CHILD_DOCUMENTS,
                        groupId,
                    )
                    tx.getNonCompletedChildDocumentChildIds(templateId, groupId, clock.today())
                        .also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.ChildDocumentsNonCompletedRead, clock) }
    }

    @GetMapping("/accepted-decisions")
    fun getAcceptedChildDocumentDecisions(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam documentId: ChildDocumentId,
    ): List<AcceptedChildDecisions> {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ_ACCEPTED_DECISIONS,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    tx.getAcceptedChildDocumentDecisions(documentId).onEach {
                        audit.add(it.id).observeDate(it.validity.start)
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentReadAcceptedDecisions, clock) }
    }

    @GetMapping("/{documentId}/pdf")
    fun downloadChildDocument(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestParam(required = false) version: Int?,
    ): ResponseEntity<Any> {
        val audit = AuditContext().add(documentId)
        version?.let { audit.addMeta("version", it) }
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        if (version != null) Action.ChildDocument.DOWNLOAD_VERSION
                        else Action.ChildDocument.DOWNLOAD,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    childDocumentService.getPdfResponse(tx, documentId, version)
                }
            }
            .also { audit.log(Audit.ChildDocumentDownload, clock) }
    }

    @GetMapping("/{documentId}/attachments")
    fun getChildDocumentAttachments(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): List<ChildDocumentAttachmentWithPermission> {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    getAttachmentsWithPermissions(tx, user, clock, listOf(documentId))[documentId]
                        .orEmpty()
                        .also { attachments -> audit.add(attachments.map { it.data.versionId }) }
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentsRead, clock) }
    }

    @GetMapping("/{documentId}/attachment-candidates")
    fun getChildDocumentAttachmentCandidates(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): List<ChildDocumentAttachmentCandidate> {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.attachmentsAllowed)
                        throw BadRequest("The document's template doesn't allow attachments")

                    val candidates = tx.getChildDocumentAttachmentCandidates(documentId)
                    val permittedActions =
                        accessControl.getPermittedActions<ChildDocumentId, Action.ChildDocument>(
                            tx,
                            user,
                            clock,
                            candidates.map { it.id },
                        )
                    candidates
                        .filter {
                            permittedActions[it.id]?.contains(Action.ChildDocument.READ) == true
                        }
                        .also { readable -> audit.add(readable.map { it.id }) }
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentCandidatesRead, clock) }
    }

    data class ChildDocumentAttachmentRequest(val attachedDocumentId: ChildDocumentId)

    @PostMapping("/{documentId}/attachments")
    fun createChildDocumentAttachment(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: ChildDocumentAttachmentRequest,
    ) {
        val audit =
            AuditContext().add(documentId).addMeta("attachedDocumentId", body.attachedDocumentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ,
                        body.attachedDocumentId,
                    )
                    val document = getDocumentForAttachmentChange(tx, user, clock, documentId)
                    audit.add(document.child.id)
                    if (
                        tx.getChildDocumentAttachmentCandidates(documentId).none {
                            it.id == body.attachedDocumentId
                        }
                    )
                        throw BadRequest(
                            "Document ${body.attachedDocumentId} can't be attached to document $documentId",
                        )
                    tx.insertChildDocumentAttachment(
                        documentId = documentId,
                        attachedDocumentId = body.attachedDocumentId,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentCreate, clock) }
    }

    @DeleteMapping("/{documentId}/attachments/{attachedDocumentId}")
    fun deleteChildDocumentAttachment(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @PathVariable attachedDocumentId: ChildDocumentId,
    ) {
        val audit = AuditContext().add(documentId).addMeta("attachedDocumentId", attachedDocumentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE,
                        documentId,
                    )
                    val document = getDocumentForAttachmentChange(tx, user, clock, documentId)
                    audit.add(document.child.id)
                    tx.deleteChildDocumentAttachment(documentId, attachedDocumentId)
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentDelete, clock) }
    }

    /**
     * Attachments can be changed while the document's content can, and its published versions keep
     * the attachments they had
     */
    private fun getDocumentForAttachmentChange(
        tx: Database.Read,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        documentId: ChildDocumentId,
    ): ChildDocumentDetails {
        val document =
            tx.getChildDocument(documentId) ?: throw NotFound("Document $documentId not found")
        if (!document.template.attachmentsAllowed)
            throw BadRequest("The document's template doesn't allow attachments")
        if (!document.status.employeeEditable)
            throw BadRequest("Cannot change the attachments of a document in this status")
        assertTemplateValidityNotEnded(document, clock.today())
        tx.getCurrentWriteLock(documentId, clock.now())?.also { lock ->
            if (lock.lockedBy != user.id) {
                throw Conflict(
                    message = "Did not own the lock on the document",
                    errorCode = "invalid-lock",
                )
            }
        }
        return document
    }

    @GetMapping("/{documentId}/attachments/{versionId}/pdf")
    fun downloadChildDocumentAttachment(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @PathVariable versionId: ChildDocumentPublishedVersionId,
    ): ResponseEntity<Any> {
        val audit = AuditContext().add(documentId).add(versionId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.READ,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    val attachment =
                        tx.getChildDocumentAttachments(documentId).find {
                            it.versionId == versionId
                        } ?: throw NotFound("Document $documentId has no attachment $versionId")
                    audit.addMeta("attachedDocumentId", attachment.attachedDocumentId)
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.DOWNLOAD,
                        attachment.attachedDocumentId,
                    )
                    childDocumentService.getPdfResponse(
                        tx,
                        attachment.attachedDocumentId,
                        attachment.versionNumber,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentDownload, clock) }
    }

    data class ProposeChildDocumentDecisionRequest(val decisionMaker: EmployeeId)

    @PostMapping("/{documentId}/propose-decision")
    fun proposeChildDocumentDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: ProposeChildDocumentDecisionRequest,
    ) {
        val audit = AuditContext().add(documentId).add(body.decisionMaker)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.PROPOSE_DECISION,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.decision)
                        throw BadRequest("Document is not a decision")
                    if (document.status != DocumentStatus.DRAFT)
                        throw BadRequest("Document is not in correct status")
                    assertTemplateValidityNotEnded(document, clock.today())

                    val validDecisionMakers = tx.getChildDocumentDecisionMakers(documentId)
                    if (validDecisionMakers.none { it.id == body.decisionMaker }) {
                        throw BadRequest("Decision maker is not valid")
                    }

                    tx.setChildDocumentDecisionMaker(documentId, body.decisionMaker)
                    tx.updateChildDocumentStatus(
                        documentId,
                        StatusTransition(
                            currentStatus = DocumentStatus.DRAFT,
                            newStatus = DocumentStatus.DECISION_PROPOSAL,
                        ),
                        clock.now(),
                        userId = user.evakaUserId,
                    )

                    updateDocumentCaseProcessHistory(
                        tx = tx,
                        document = document,
                        newStatus = DocumentStatus.DECISION_PROPOSAL,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentProposeDecision, clock) }
    }

    data class AcceptChildDocumentDecisionRequest(
        val validity: DateRange,
        val endingDecisionIds: List<ChildDocumentDecisionId>? = emptyList(),
    )

    @PostMapping("/{documentId}/accept")
    fun acceptChildDocumentDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: AcceptChildDocumentDecisionRequest,
    ) {
        val audit = AuditContext().add(documentId).observeDate(body.validity.start)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.ACCEPT_DECISION,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.decision)
                        throw BadRequest("Document is not a decision")
                    if (document.status != DocumentStatus.DECISION_PROPOSAL)
                        throw BadRequest("Document is not in decision proposal status")
                    assertTemplateValidityNotEnded(document, clock.today())

                    val placementDaycareId =
                        tx.getPlacementsForChildDuring(
                                childId = document.child.id,
                                start = body.validity.start,
                                end = body.validity.start,
                            )
                            .firstOrNull()
                            ?.unitId

                    val decisionId =
                        tx.insertChildDocumentDecision(
                                status = ChildDocumentDecisionStatus.ACCEPTED,
                                userId = user.evakaUserId,
                                validity = body.validity,
                                daycareId = placementDaycareId,
                            )
                            .also { audit.add(it) }

                    tx.setChildDocumentDecisionAndComplete(
                        documentId,
                        decisionId,
                        clock.now(),
                        user.evakaUserId,
                    )

                    childDocumentService.publishAndScheduleNotifications(
                        tx,
                        user,
                        documentId,
                        clock.now(),
                        emailPolicy = EmailNotificationPolicy.ALWAYS,
                        audit,
                    )

                    updateDocumentCaseProcessHistory(
                        tx = tx,
                        document = document,
                        newStatus = DocumentStatus.COMPLETED,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )

                    if (!body.endingDecisionIds.isNullOrEmpty()) {
                        try {
                            val ended =
                                tx.endChildDocumentDecisionsWithSubstitutiveDecision(
                                        childId = document.child.id,
                                        endingDecisionIds = body.endingDecisionIds,
                                        endDate = body.validity.start.minusDays(1),
                                    )
                                    .onEach { audit.add(it.id).observeDate(it.validFrom) }
                            val notEnded = body.endingDecisionIds - ended.map { it.id }.toSet()
                            if (notEnded.isNotEmpty()) {
                                audit.addMeta("notEndedDecisionIds", notEnded)
                            }
                        } catch (e: JdbiException) {
                            when (e.psqlCause()?.sqlState) {
                                PSQLState.CHECK_VIOLATION.state -> {
                                    val constraintName =
                                        e.psqlCause()?.serverErrorMessage?.constraint
                                    throw Conflict(
                                        "Cannot end decisions: check constraint violation (constraint: $constraintName).",
                                        "end-child-document-decision",
                                    )
                                }

                                else -> {
                                    throw e
                                }
                            }
                        }
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentAcceptDecision, clock) }
    }

    @PostMapping("/{documentId}/reject")
    fun rejectChildDocumentDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ) {
        val audit = AuditContext().add(documentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.REJECT_DECISION,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.decision)
                        throw BadRequest("Document is not a decision")
                    if (document.status != DocumentStatus.DECISION_PROPOSAL)
                        throw BadRequest("Document is not in decision proposal status")
                    assertTemplateValidityNotEnded(document, clock.today())

                    val decisionId =
                        tx.insertChildDocumentDecision(
                                status = ChildDocumentDecisionStatus.REJECTED,
                                userId = user.evakaUserId,
                                validity = null,
                                daycareId = null,
                            )
                            .also { audit.add(it) }

                    tx.setChildDocumentDecisionAndComplete(
                        documentId,
                        decisionId,
                        clock.now(),
                        user.evakaUserId,
                    )

                    childDocumentService.publishAndScheduleNotifications(
                        tx,
                        user,
                        documentId,
                        clock.now(),
                        emailPolicy = EmailNotificationPolicy.ALWAYS,
                        audit,
                    )

                    updateDocumentCaseProcessHistory(
                        tx = tx,
                        document = document,
                        newStatus = DocumentStatus.COMPLETED,
                        now = clock.now(),
                        userId = user.evakaUserId,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentRejectDecision, clock) }
    }

    data class AnnulChildDocumentDecisionRequest(val reason: String)

    @PostMapping("/{documentId}/annul")
    fun annulChildDocumentDecision(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: AnnulChildDocumentDecisionRequest,
    ) {
        val audit = AuditContext().add(documentId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.ANNUL_DECISION,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.decision)
                        throw BadRequest("Document is not a decision")
                    if (
                        document.status != DocumentStatus.COMPLETED ||
                            document.decision == null ||
                            document.decision.status != ChildDocumentDecisionStatus.ACCEPTED
                    )
                        throw BadRequest("Only accepted decision can be annulled")

                    audit.add(document.decision.id).observeDate(document.decision.validity?.start)

                    tx.annulChildDocumentDecision(
                        decisionId = document.decision.id,
                        userId = user.evakaUserId,
                        annulmentReason = body.reason,
                        now = clock.now(),
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentAnnulDecision, clock) }
    }

    data class UpdateChildDocumentDecisionValidityRequest(val newValidity: DateRange)

    @PostMapping("/{documentId}/validity")
    fun updateChildDocumentDecisionValidity(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: UpdateChildDocumentDecisionValidityRequest,
    ) {
        val audit = AuditContext().add(documentId).observeDate(body.newValidity.start)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.ChildDocument.UPDATE_DECISION_VALIDITY,
                        documentId,
                    )

                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)
                    if (!document.template.type.decision)
                        throw BadRequest("Document is not a decision")
                    if (
                        document.status != DocumentStatus.COMPLETED ||
                            document.decision?.status != ChildDocumentDecisionStatus.ACCEPTED
                    )
                        throw BadRequest("Only accepted decision can have validity updated")

                    audit.add(document.decision.id).observeDate(document.decision.validity?.start)

                    tx.setChildDocumentDecisionValidity(
                        decisionId = document.decision.id,
                        validity = body.newValidity,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentUpdateDecisionValidity, clock) }
    }
}

/**
 * The template of a new document for the child. A document that opens a new case, or has no case,
 * needs a template that fits the child's placement. A document that joins an open case doesn't.
 */
private fun getTemplateForNewDocument(
    tx: Database.Transaction,
    childId: ChildId,
    templateId: DocumentTemplateId,
    clock: EvakaClock,
): DocumentTemplate {
    val template =
        tx.getTemplate(templateId)?.also {
            if (!it.published || !it.validity.includes(clock.today())) {
                throw BadRequest("Invalid template")
            }
        } ?: throw NotFound()

    val process = template.process
    if (process != null && tx.getOpenChildDocumentCase(childId, process.id) != null) return template

    val placement =
        tx.getCurrentOrNextPlacement(
            childId,
            clock.today(),
            CITIZEN_DOCUMENT_CREATION_DAYS_BEFORE_PLACEMENT,
        ) ?: throw BadRequest("Child has no current or upcoming placement for the template")
    if (
        !isTemplateApplicableToPlacement(
            template.type,
            template.language,
            template.placementTypes,
            placement,
            clock.today(),
        )
    ) {
        throw BadRequest("Template $templateId is not applicable to the child's placement")
    }

    if (
        process == null &&
            tx.getNonCompletedChildDocumentChildIds(template.id, setOf(childId)).contains(childId)
    ) {
        throw Conflict("Child already has incomplete document of the same template")
    }
    return template
}

fun validateContentAgainstTemplate(
    documentContent: DocumentContent,
    templateContent: DocumentTemplateContent,
) {
    val questions = templateContent.sections.flatMap { it.questions }
    val valid =
        documentContent.answers.all { answeredQuestion ->
            questions.any { question ->
                question.id == answeredQuestion.questionId &&
                    question.type == answeredQuestion.type &&
                    answeredQuestion.isStructurallyValid(question)
            }
        }
    if (!valid) {
        throw BadRequest("Answered questions and template do not match")
    }
}

fun assertTemplateValidityNotEnded(document: ChildDocumentDetails, today: LocalDate) {
    if (document.template.validity.end?.isBefore(today) == true) {
        throw BadRequest(
            "Document cannot be modified as template validity period has ended",
            errorCode = "template-validity-ended",
        )
    }
}

fun validateStatusTransition(
    document: ChildDocumentDetails,
    requestedStatus: DocumentStatus,
    goingForward: Boolean, // false = backwards
): StatusTransition {
    val statusList = document.template.type.statuses
    val currentIndex = statusList.indexOf(document.status)
    if (currentIndex < 0) {
        throw IllegalStateException("document ${document.id} is in invalid status")
    }
    val newStatus =
        statusList.getOrNull(if (goingForward) currentIndex + 1 else currentIndex - 1)
            ?: throw BadRequest("Already in the ${if (goingForward) "final" else "first"} status")
    if (newStatus != requestedStatus) {
        throw Conflict("Idempotency issue: statuses do not match")
    }

    if (document.template.type == ChildDocumentType.HEARING_INVITATION) {
        if (!goingForward && document.status == DocumentStatus.COMPLETED) {
            throw BadRequest("A hearing invitation cannot be reverted once it has been sent")
        }
    }

    if (document.template.type.decision) {
        if (goingForward && newStatus == DocumentStatus.DECISION_PROPOSAL)
            throw BadRequest(
                "Decision document cannot be moved to DECISION_PROPOSAL using normal status transitions. Please use the separate propose-decision endpoint.",
            )
        if (goingForward && newStatus == DocumentStatus.COMPLETED)
            throw BadRequest(
                "Decision document cannot be marked as completed using normal status transitions. Please use the separate accept/reject endpoints.",
            )

        if (!goingForward && document.status == DocumentStatus.COMPLETED)
            throw BadRequest(
                "Decision can not be reverted using normal status transitions. Please use the separate annul endpoint.",
            )
    }

    return StatusTransition(currentStatus = document.status, newStatus = newStatus)
}
