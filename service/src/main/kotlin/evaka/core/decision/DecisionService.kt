// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.decision

import evaka.core.EmailEnv
import evaka.core.EvakaEnv
import evaka.core.application.ApplicationOrigin
import evaka.core.application.ServiceNeed
import evaka.core.application.fetchApplicationDetails
import evaka.core.application.getApplicationOtherGuardians
import evaka.core.daycare.UnitManager
import evaka.core.daycare.domain.Language
import evaka.core.daycare.domain.ProviderType
import evaka.core.daycare.getDaycare
import evaka.core.decision.reasoning.DecisionPdfReasoningSource
import evaka.core.decision.reasoning.GenericReasoningText
import evaka.core.decision.reasoning.getDecisionPdfReasoningSource
import evaka.core.decision.reasoning.getPlannedUnsentDecisions
import evaka.core.decision.reasoning.hasLinkedGenericReasoning
import evaka.core.decision.reasoning.resolveApplicableGenericReasoning
import evaka.core.decision.reasoning.updateGenericReasoningToDecision
import evaka.core.decision.reasoning.validateResolvedGenericReasoning
import evaka.core.emailclient.Email
import evaka.core.emailclient.EmailClient
import evaka.core.emailclient.IEmailMessageProvider
import evaka.core.pdfgen.Page
import evaka.core.pdfgen.PdfGenerator
import evaka.core.pdfgen.Template
import evaka.core.pdfgen.stampText
import evaka.core.person.NotificationCategory
import evaka.core.person.Person
import evaka.core.person.getChildGuardiansAndFosterParents
import evaka.core.person.getPersonById
import evaka.core.s3.Document
import evaka.core.s3.DocumentKey
import evaka.core.s3.DocumentLocation
import evaka.core.s3.DocumentService
import evaka.core.setting.SettingType
import evaka.core.setting.getSettings
import evaka.core.sficlient.SentSfiMessage
import evaka.core.sficlient.SfiMessage
import evaka.core.sficlient.storeSentSfiMessage
import evaka.core.shared.ApplicationId
import evaka.core.shared.DaycareId
import evaka.core.shared.DecisionId
import evaka.core.shared.DecisionIndividualReasoningId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.PermanentAsyncJobFailure
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.OfficialLanguage
import evaka.core.shared.message.IMessageProvider
import evaka.core.shared.template.ITemplateProvider
import evaka.core.webpush.ApplicationDecision
import evaka.core.webpush.CitizenPushNotification
import evaka.core.webpush.CitizenPushNotifications
import evaka.core.webpush.pushChildName
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDate
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import org.thymeleaf.context.Context

val logger = KotlinLogging.logger {}

@Service
class DecisionService(
    private val documentClient: DocumentService,
    private val templateProvider: ITemplateProvider,
    private val pdfGenerator: PdfGenerator,
    private val messageProvider: IMessageProvider,
    private val emailEnv: EmailEnv,
    private val emailMessageProvider: IEmailMessageProvider,
    private val emailClient: EmailClient,
    private val citizenPushNotifications: CitizenPushNotifications,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val evakaEnv: EvakaEnv,
    private val featureConfig: FeatureConfig,
) {
    fun finalizeDecisions(
        tx: Database.Transaction,
        user: AuthenticatedUser,
        clock: EvakaClock,
        applicationId: ApplicationId,
        sendAsMessage: Boolean,
        skipGuardianApproval: Boolean,
    ): List<DecisionId> {
        val now = clock.now()
        val decisionIds = tx.finalizeDecisions(applicationId, now)
        val decisions = decisionIds.map { tx.getDecision(it)!! }

        if (evakaEnv.decisionReasoningEnabled) {
            decisions
                .filterNot { it.type in featureConfig.decisionsWithoutReasonings }
                .forEach { setGenericReasoningIfMissing(tx, it) }
        }

        asyncJobRunner.plan(
            tx,
            decisions.map { decision ->
                AsyncJob.NotifyDecisionCreated(
                    decision.id,
                    user,
                    sendAsMessage,
                    skipGuardianApproval && decision.type == DecisionType.PRESCHOOL,
                )
            },
            runAt = now,
        )
        return decisionIds
    }

    fun freezeGenericDecisionReasonings(tx: Database.Transaction, applicationId: ApplicationId) {
        if (!evakaEnv.decisionReasoningEnabled) return
        tx.getPlannedUnsentDecisions(applicationId)
            .filterNot { it.type in featureConfig.decisionsWithoutReasonings }
            .forEach { decision ->
                val genericReasoning =
                    validateResolvedGenericReasoning(
                        tx,
                        decision.id,
                        decision.type,
                        decision.startDate,
                    )
                tx.updateGenericReasoningToDecision(decision.id, genericReasoning.id)
            }
    }

    private fun setGenericReasoningIfMissing(tx: Database.Transaction, decision: Decision) {
        // Generic reasonings are frozen when the service worker sends the decisions onward
        // (sendDecisionsWithoutProposal / sendPlacementProposal). The reasoning is only missing
        // here for placement proposals that were already waiting for unit confirmation when
        // decision reasoning was enabled.
        if (tx.hasLinkedGenericReasoning(decision.id)) return
        logger.warn {
            "Decision ${decision.id} had no frozen generic reasoning at finalization, resolving it now"
        }
        val genericReasoning =
            validateResolvedGenericReasoning(tx, decision.id, decision.type, decision.startDate)
        tx.updateGenericReasoningToDecision(decision.id, genericReasoning.id)
    }

    fun createDecisionPdf(tx: Database.Transaction, decisionId: DecisionId) {
        val decision =
            tx.getDecision(decisionId) ?: throw NotFound("No decision with id: $decisionId")
        val decisionLanguage = tx.getDecisionLanguage(decision.id)
        val reasoning =
            if (hasReasoning(decision.type)) {
                buildPdfReasoning(decisionLanguage, tx.getDecisionPdfReasoningSource(decisionId))
            } else {
                null
            }
        val pdf = renderDecisionPdf(tx, decision, decisionLanguage, reasoning)
        val guardianDecisionLocation =
            uploadPdfToS3(DocumentKey.Decision(decision.id, decision.type, decisionLanguage), pdf)

        tx.updateDecisionGuardianDocumentKey(decisionId, guardianDecisionLocation.key)
    }

    fun previewDecisionPdf(
        tx: Database.Read,
        clock: EvakaClock,
        decision: Decision,
        unitId: DaycareId,
        startDate: LocalDate,
        endDate: LocalDate,
        individualReasoningIds: Set<DecisionIndividualReasoningId>,
    ): Document {
        val unit = getDecisionUnit(tx, unitId)
        val decisionLanguage =
            when (unit.language) {
                Language.sv -> OfficialLanguage.SV
                Language.fi,
                Language.en -> OfficialLanguage.FI
            }
        val reasoning =
            if (hasReasoning(decision.type)) {
                val genericReasoning =
                    resolveApplicableGenericReasoning(tx, decision.type, startDate)
                        ?: throw Conflict("No generic reasoning applies to decision ${decision.id}")
                val individualReasonings =
                    validateIndividualReasoningSelection(
                        tx,
                        decision.id,
                        decision.type,
                        decisionLanguage,
                        individualReasoningIds,
                    )
                buildPdfReasoning(
                    decisionLanguage,
                    DecisionPdfReasoningSource(
                        generic =
                            GenericReasoningText(
                                textFi = genericReasoning.textFi,
                                textSv = genericReasoning.textSv,
                            ),
                        individual = individualReasonings.sortedByDescending { it.createdAt },
                    ),
                )
            } else {
                null
            }
        val senderPlaceholder =
            when (decisionLanguage) {
                OfficialLanguage.FI -> "<Päätöksen lähettäjän nimi>"
                OfficialLanguage.SV -> "<Namnet på beslutets avsändare>"
            }
        val previewedDecision =
            decision.copy(
                unit = unit,
                startDate = startDate,
                endDate = endDate,
                sentDate = clock.today(),
                decidedByName = senderPlaceholder,
            )
        val stamp =
            when (decisionLanguage) {
                OfficialLanguage.FI -> "LUONNOS"
                OfficialLanguage.SV -> "UTKAST"
            }
        val pdf = renderDecisionPdf(tx, previewedDecision, decisionLanguage, reasoning)
        return Document(
            name = "${stamp}_${calculateDecisionFileName(previewedDecision, decisionLanguage)}",
            bytes = stampText(pdf, stamp),
            contentType = "application/pdf",
        )
    }

    private fun hasReasoning(type: DecisionType): Boolean =
        evakaEnv.decisionReasoningEnabled && type !in featureConfig.decisionsWithoutReasonings

    private fun renderDecisionPdf(
        tx: Database.Read,
        decision: Decision,
        decisionLanguage: OfficialLanguage,
        reasoning: PdfReasoning?,
    ): ByteArray {
        val settings = tx.getSettings()
        val application =
            tx.fetchApplicationDetails(decision.applicationId)
                ?: throw NotFound("Application ${decision.applicationId} was not found")
        val child =
            tx.getPersonById(application.childId)
                ?: error("Child not found with id: ${application.childId}")
        val unit = tx.getDaycare(decision.unit.id) ?: error("No unit with id: ${decision.unit.id}")
        return createDecisionPdf(
            templateProvider,
            pdfGenerator,
            settings,
            decision,
            child,
            application.transferApplication,
            isPaperApplication = application.origin == ApplicationOrigin.PAPER,
            application.form.preferences.serviceNeed,
            decisionLanguage,
            unit.unitManager,
            unit.preschoolManager,
            reasoning,
        )
    }

    private fun uploadPdfToS3(document: DocumentKey, bytes: ByteArray): DocumentLocation =
        documentClient.upload(document, bytes, "application/pdf").also {
            logger.debug { "PDF (object name: ${it.key}) uploaded to S3" }
        }

    fun deliverDecisionToGuardians(
        tx: Database.Transaction,
        clock: EvakaClock,
        decisionId: DecisionId,
        skipGuardianApproval: Boolean?,
    ) {
        val now = clock.now()
        val decision =
            tx.getDecision(decisionId) ?: throw NotFound("No decision with id: $decisionId")

        val applicationId = decision.applicationId
        val application =
            tx.fetchApplicationDetails(applicationId)
                ?: throw NotFound("Application $applicationId was not found")

        requireNotNull(decision.documentKey) {
            "Decision ${decision.id} PDF has not been generated"
        }

        val documentLocation = documentClient.locate(DocumentKey.Decision(decision.documentKey))
        val currentGuardians =
            tx.getChildGuardiansAndFosterParents(decision.childId, now.toLocalDate()).toSet()

        val applicationGuardian =
            tx.getPersonById(application.guardianId)
                ?: error("Guardian not found with id: ${application.guardianId}")
        if (currentGuardians.contains(applicationGuardian.id)) {
            deliverDecisionToGuardian(
                tx,
                now,
                decision,
                applicationGuardian,
                documentLocation,
                skipGuardianApproval,
            )
        } else {
            logger.warn {
                "Skipping sending decision $decisionId to application guardian ${applicationGuardian.id} - not a current guardian or foster parent"
            }
        }

        if (
            !applicationGuardian.restrictedDetailsEnabled &&
                !decision.documentContainsContactInfo &&
                decision.type != DecisionType.CLUB
        ) {
            val otherGuardians = tx.getApplicationOtherGuardians(applicationId)
            for (guardianId in otherGuardians) {
                val otherGuardian =
                    tx.getPersonById(guardianId)
                        ?: error("Other guardian not found with id: $guardianId")

                if (currentGuardians.contains(guardianId)) {
                    deliverDecisionToGuardian(
                        tx,
                        now,
                        decision,
                        otherGuardian,
                        documentLocation,
                        skipGuardianApproval,
                    )
                } else {
                    logger.warn {
                        "Skipping sending decision $decisionId to application other guardian $guardianId - not a current guardian or foster parent"
                    }
                }
            }
        }
        tx.markDecisionSent(decisionId, now)
    }

    fun deliverDecisionToGuardian(
        tx: Database.Transaction,
        now: HelsinkiDateTime,
        decision: Decision,
        guardian: Person,
        documentLocation: DocumentLocation,
        skipGuardianApproval: Boolean?,
    ) {
        if (guardian.ssn == null) {
            logger.info {
                "Cannot deliver daycare decision ${decision.id} to guardian. SSN is missing."
            }
            return
        }

        val lang = tx.getDecisionLanguage(decision.id)
        val sendAddress = getSendAddress(messageProvider, guardian, lang)
        // SFI expects unique string for each message so document.id is not suitable as it is NOT
        // string and NOT unique
        val uniqueId = "${decision.id}|${guardian.id}"

        val messageId =
            tx.storeSentSfiMessage(
                SentSfiMessage(guardianId = guardian.id, decisionId = decision.id),
            )

        val message =
            SfiMessage(
                messageId = messageId,
                documentId = uniqueId,
                documentDisplayName = calculateDecisionFileName(decision, lang),
                documentBucket = documentLocation.bucket,
                documentKey = documentLocation.key,
                firstName = guardian.firstName,
                lastName = guardian.lastName,
                streetAddress = sendAddress.street,
                postalCode = sendAddress.postalCode,
                postOffice = sendAddress.postOffice,
                ssn = guardian.ssn.value,
                messageHeader = messageProvider.getDecisionHeader(lang),
                messageContent = messageProvider.getDecisionContent(lang, skipGuardianApproval),
            )

        asyncJobRunner.plan(tx, listOf(AsyncJob.SendMessage(message)), runAt = now)
    }

    fun sendNewDecisionEmail(
        db: Database.Connection,
        clock: EvakaClock,
        applicationId: ApplicationId,
    ) {
        val now = clock.now()
        val today = now.toLocalDate()

        val guardianId = db.transaction { tx ->
            val application =
                tx.fetchApplicationDetails(applicationId)
                    ?: throw NotFound("Application $applicationId was not found")
            val childId = application.childId

            val currentGuardians = tx.getChildGuardiansAndFosterParents(childId, today)

            application.guardianId.takeIf { currentGuardians.contains(it) }
        }

        if (guardianId != null) {
            // simplified to get rid of superfluous language requirement
            val fromAddress = emailEnv.sender(Language.fi)
            val content = emailMessageProvider.decisionNotification()
            Email.create(
                    db,
                    guardianId,
                    NotificationCategory.DECISION_NOTIFICATION,
                    fromAddress,
                    content,
                    "$applicationId - $guardianId",
                )
                ?.also { emailClient.send(it) }
            db.transaction { tx ->
                citizenPushNotifications.plan(
                    tx,
                    now,
                    guardianId,
                    tx.getApplicationDecisionsForPush(applicationId),
                )
            }
        } else {
            logger.warn {
                "Skipping sending decision for application $applicationId guardian - not a current guardian or foster parent"
            }
        }
    }

    fun getDecisionPdf(dbc: Database.Connection, decision: Decision): ResponseEntity<Any> {
        val (documentLocation, fileName) =
            dbc.read { tx ->
                val documentLocation =
                    documentClient.locate(
                        DocumentKey.Decision(
                            decision.documentKey
                                ?: throw NotFound(
                                    "Document generation for ${decision.id} in progress",
                                ),
                        ),
                    )
                val lang = tx.getDecisionLanguage(decision.id)
                val fileName = calculateDecisionFileName(decision, lang)
                documentLocation to fileName
            }
        return documentClient.responseAttachment(documentLocation, fileName)
    }

    private fun calculateDecisionFileName(decision: Decision, lang: OfficialLanguage): String {
        val prefix = templateProvider.getLocalizedFilename(decision.type, lang).replace(" ", "_")
        return "${prefix}_${decision.decisionNumber}_${decision.startDate}.pdf"
    }
}

data class PdfReasoning(val generic: String, val individual: List<String>)

internal fun buildPdfReasoning(
    lang: OfficialLanguage,
    source: DecisionPdfReasoningSource,
): PdfReasoning {
    val swedish = lang == OfficialLanguage.SV
    val generic =
        source.generic?.let { if (swedish) it.textSv else it.textFi }?.takeIf { it.isNotBlank() }
            ?: throw PermanentAsyncJobFailure(
                "Cannot render decision reasoning: generic reasoning text is missing or blank",
            )
    val individual =
        source.individual.map { reasoning ->
            reasoning.text.takeIf { it.isNotBlank() }
                ?: throw PermanentAsyncJobFailure(
                    "Cannot render decision reasoning: individual reasoning ${reasoning.id} has blank text",
                )
        }
    return PdfReasoning(generic, individual)
}

fun createDecisionPdf(
    templateProvider: ITemplateProvider,
    pdfService: PdfGenerator,
    settings: Map<SettingType, String>,
    decision: Decision,
    child: Person,
    isTransferApplication: Boolean,
    isPaperApplication: Boolean,
    serviceNeed: ServiceNeed?,
    lang: OfficialLanguage,
    unitManager: UnitManager,
    preschoolManager: UnitManager,
    reasoning: PdfReasoning? = null,
): ByteArray {
    val template = createTemplate(templateProvider, decision, isTransferApplication)
    val isPartTimeDecision: Boolean = decision.type == DecisionType.DAYCARE_PART_TIME

    val pages =
        generateDecisionPages(
            template,
            lang,
            settings,
            decision,
            child,
            unitManager,
            preschoolManager,
            isPartTimeDecision,
            isPaperApplication,
            serviceNeed,
            reasoning,
        )

    return pdfService.render(pages)
}

internal fun generateDecisionPages(
    template: String,
    lang: OfficialLanguage,
    settings: Map<SettingType, String>,
    decision: Decision,
    child: Person,
    unitManager: UnitManager,
    preschoolManager: UnitManager,
    isPartTimeDecision: Boolean,
    isPaperApplication: Boolean,
    serviceNeed: ServiceNeed?,
    reasoning: PdfReasoning? = null,
): Page {
    return Page(
        Template(template),
        Context().apply {
            locale = lang.isoLanguage.toLocale()
            setVariable("decision", decision)
            setVariable("child", child)
            setVariable(
                "manager",
                when (decision.type) {
                    DecisionType.PRESCHOOL,
                    DecisionType.PREPARATORY_EDUCATION -> {
                        preschoolManager.let { if (it.name.isBlank()) unitManager else it }
                    }

                    else -> {
                        unitManager
                    }
                },
            )
            setVariable("isPartTimeDecision", isPartTimeDecision)
            setVariable("isPaperApplication", isPaperApplication)
            setVariable("serviceNeed", serviceNeed)
            setVariable(
                "hideDaycareTime",
                decision.type == DecisionType.PRESCHOOL_DAYCARE ||
                    decision.type == DecisionType.PRESCHOOL_CLUB ||
                    decision.type == DecisionType.CLUB ||
                    decision.unit.providerType == ProviderType.PRIVATE_SERVICE_VOUCHER,
            )
            setVariable(
                "decisionUnitName",
                when (decision.type) {
                    DecisionType.DAYCARE,
                    DecisionType.DAYCARE_PART_TIME -> {
                        decision.unit.daycareDecisionName.takeUnless { it.isBlank() }
                    }

                    DecisionType.PRESCHOOL,
                    DecisionType.PRESCHOOL_DAYCARE,
                    DecisionType.PRESCHOOL_CLUB,
                    DecisionType.PREPARATORY_EDUCATION -> {
                        decision.unit.preschoolDecisionName.takeUnless { it.isBlank() }
                    }

                    else -> {
                        null
                    }
                } ?: decision.unit.name,
            )
            setVariable("decisionMakerName", settings[SettingType.DECISION_MAKER_NAME])
            setVariable("decisionMakerTitle", settings[SettingType.DECISION_MAKER_TITLE])
            setVariable("sentDate", decision.sentDate)
            setVariable("reasoning", reasoning)
        },
    )
}

private fun createTemplate(
    templateProvider: ITemplateProvider,
    decision: Decision,
    isTransferApplication: Boolean,
): String {
    return when (decision.type) {
        DecisionType.CLUB -> {
            templateProvider.getClubDecisionPath()
        }

        DecisionType.DAYCARE,
        DecisionType.PRESCHOOL_DAYCARE,
        DecisionType.PRESCHOOL_CLUB,
        DecisionType.DAYCARE_PART_TIME -> {
            if (decision.unit.providerType == ProviderType.PRIVATE_SERVICE_VOUCHER) {
                templateProvider.getDaycareVoucherDecisionPath()
            } else {
                if (isTransferApplication) {
                    templateProvider.getDaycareTransferDecisionPath()
                } else {
                    templateProvider.getDaycareDecisionPath()
                }
            }
        }

        DecisionType.PRESCHOOL -> {
            templateProvider.getPreschoolDecisionPath()
        }

        DecisionType.PREPARATORY_EDUCATION -> {
            templateProvider.getPreparatoryDecisionPath()
        }
    }
}

private fun Database.Read.getApplicationDecisionsForPush(
    applicationId: ApplicationId,
): CitizenPushNotification.ApplicationDecisions {
    data class Row(
        val childFirstName: String,
        val childLastName: String,
        val type: DecisionType,
        val unitName: String,
        val startDate: LocalDate,
        val status: DecisionStatus,
    )
    val rows = createQuery {
        sql(
            """
SELECT
    p.first_name AS child_first_name,
    p.last_name AS child_last_name,
    d.type,
    u.name AS unit_name,
    d.start_date,
    d.status
FROM decision d
JOIN application a ON d.application_id = a.id
JOIN person p ON a.child_id = p.id
JOIN daycare u ON d.unit_id = u.id
WHERE d.application_id = ${bind(applicationId)} AND d.sent_date IS NOT NULL
ORDER BY d.start_date, d.type
""",
        )
    }
        .toList<Row>()
    return CitizenPushNotification.ApplicationDecisions(
        applicationId = applicationId,
        childName = rows.first().let { pushChildName(it.childFirstName, it.childLastName) },
        decisions = rows.map { ApplicationDecision(it.type, it.unitName, it.startDate) },
        answerRequired = rows.any { it.status == DecisionStatus.PENDING },
    )
}
