// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.AuditContext
import evaka.core.EmailEnv
import evaka.core.caseprocess.CaseProcessState
import evaka.core.caseprocess.autoCompleteDocumentCaseProcessHistory
import evaka.core.caseprocess.getCaseProcessByChildDocumentId
import evaka.core.caseprocess.insertCaseProcessHistoryRow
import evaka.core.daycare.domain.Language
import evaka.core.decision.getSendAddress
import evaka.core.document.ChildDocumentType
import evaka.core.emailclient.Email
import evaka.core.emailclient.EmailClient
import evaka.core.emailclient.IEmailMessageProvider
import evaka.core.pdfgen.PdfGenerator
import evaka.core.person.NotificationCategory
import evaka.core.person.getChildGuardiansAndFosterParents
import evaka.core.person.getPersonById
import evaka.core.placement.getPlacementsForChild
import evaka.core.s3.DocumentKey
import evaka.core.s3.DocumentService
import evaka.core.sficlient.SentSfiMessage
import evaka.core.sficlient.SfiMessage
import evaka.core.sficlient.SfiMessageAttachment
import evaka.core.sficlient.hasChildDocumentSfiMessageBeenSent
import evaka.core.sficlient.storeSentSfiMessage
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.OfficialLanguage
import evaka.core.shared.domain.UiLanguage
import evaka.core.shared.domain.toFiniteDateRange
import evaka.core.shared.message.IMessageProvider
import evaka.core.webpush.CitizenPushNotification
import evaka.core.webpush.CitizenPushNotifications
import evaka.core.webpush.getPushChildNames
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDate
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service

private val logger = KotlinLogging.logger {}

enum class EmailNotificationPolicy {
    NEVER,
    ON_NEW_VERSION,
    ALWAYS,
}

/**
 * Decisions are delivered once they have actually been decided, which is exactly when the decision
 * row appears. Hearing invitations are delivered as soon as they are published.
 */
private fun isSentViaSfi(document: ChildDocumentDetails) =
    document.decision != null || document.template.type == ChildDocumentType.HEARING_INVITATION

@Service
class ChildDocumentService(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val documentClient: DocumentService,
    private val messageProvider: IMessageProvider,
    private val emailClient: EmailClient,
    private val citizenPushNotifications: CitizenPushNotifications,
    private val emailMessageProvider: IEmailMessageProvider,
    private val emailEnv: EmailEnv,
    private val pdfGenerator: PdfGenerator,
) {
    init {
        asyncJobRunner.registerHandler(::createAndUploadPdf)
        asyncJobRunner.registerHandler(::sendSfiDecision)
        asyncJobRunner.registerHandler(::sendChildDocumentNotificationEmail)
        asyncJobRunner.registerHandler<AsyncJob.DeleteChildDocumentPdf> { _, _, msg ->
            documentClient.delete(DocumentKey.ChildDocument(msg.key))
        }
    }

    fun createAndUploadPdf(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.CreateChildDocumentPdf,
    ) {
        val documentId = msg.documentId
        val requestedVersion = msg.versionNumber ?: 1

        val document =
            db.read { tx -> tx.getChildDocument(documentId) }
                ?: throw NotFound("document $documentId not found")

        // Fetch version-specific content
        val versionContent =
            db.read { tx ->
                tx.getChildDocumentPublishedVersionContent(documentId, requestedVersion)
            }
                ?: throw NotFound(
                    "Published version $requestedVersion not found for document $documentId",
                )

        // Create document with version-specific content for HTML generation
        val html =
            generateChildDocumentHtml(
                document.copy(content = versionContent, publishedContent = versionContent),
            )
        val pdfBytes = pdfGenerator.render(html)

        db.transaction { tx ->
            val versionedKey = DocumentKey.ChildDocument(documentId, requestedVersion)
            val location = documentClient.upload(versionedKey, pdfBytes, "application/pdf")

            tx.updateChildDocumentPublishedVersionKey(documentId, requestedVersion, location.key)

            // Delete old read markers now that new a PDF is ready to download
            tx.deleteChildDocumentReadMarkers(documentId)

            if (isSentViaSfi(document)) {
                if (tx.hasChildDocumentSfiMessageBeenSent(documentId)) {
                    logger.info {
                        "Child document $documentId SFI message already sent to at least one guardian"
                    }
                    return@transaction
                }

                asyncJobRunner.plan(
                    tx,
                    listOf(
                        AsyncJob.SendChildDocumentDecisionSfiMessage(documentId, requestedVersion),
                    ),
                    runAt = clock.now(),
                )

                // Other primary documents closed their case already when they were completed
                if (document.casePrimary && document.decision != null) {
                    tx.getCaseProcessByChildDocumentId(documentId)?.also {
                        tx.insertCaseProcessHistoryRow(
                            processId = it.id,
                            state = CaseProcessState.COMPLETED,
                            now = clock.now(),
                            userId = AuthenticatedUser.SystemInternalUser.evakaUserId,
                        )
                    }
                }
            }
        }
    }

    fun sendSfiDecision(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendChildDocumentDecisionSfiMessage,
    ) {
        val documentId = msg.documentId

        db.transaction { tx ->
            val document =
                tx.getChildDocument(documentId)?.also {
                    if (!isSentViaSfi(it))
                        throw IllegalStateException("document $documentId is not sent via Sfi")
                } ?: throw NotFound("document $documentId not found")

            val publishedVersion =
                tx.getChildDocumentPublishedVersion(documentId, msg.versionNumber)

            if (publishedVersion?.documentKey == null) {
                throw IllegalStateException(
                    "Pdf version ${msg.versionNumber} does not have a document key yet for document $documentId",
                )
            }

            val documentLocation =
                documentClient.locate(DocumentKey.ChildDocument(publishedVersion.documentKey))
            val attachments =
                tx.getPublishedVersionAttachmentFiles(documentId, msg.versionNumber).map {
                    if (it.documentKey == null) {
                        throw IllegalStateException(
                            "An attachment of version ${msg.versionNumber} of document $documentId does not have a pdf yet",
                        )
                    }
                    val location = documentClient.locate(DocumentKey.ChildDocument(it.documentKey))
                    SfiMessageAttachment(
                        bucket = location.bucket,
                        key = location.key,
                        displayName = it.templateName,
                    )
                }

            val lang =
                if (document.template.language == UiLanguage.SV) OfficialLanguage.SV
                else OfficialLanguage.FI
            val isHearingInvitation = document.template.type == ChildDocumentType.HEARING_INVITATION

            tx.getChildGuardiansAndFosterParents(document.child.id, clock.today())
                .mapNotNull { tx.getPersonById(it) }
                .forEach { guardian ->
                    if (guardian.ssn == null) {
                        logger.info {
                            "Cannot deliver child document decision $documentId to guardian via Sfi. SSN is missing."
                        }
                        return@forEach
                    }

                    val sendAddress = getSendAddress(messageProvider, guardian, lang)

                    val messageId =
                        tx.storeSentSfiMessage(
                            SentSfiMessage(guardianId = guardian.id, documentId = document.id),
                        )

                    // SFI expects unique string for each message, so document.id is not suitable as
                    // it is NOT
                    // string and NOT unique
                    val uniqueId = "${document.id}|${guardian.id}"

                    val message =
                        SfiMessage(
                            messageId = messageId,
                            documentId = uniqueId,
                            documentDisplayName = document.template.name,
                            documentBucket = documentLocation.bucket,
                            documentKey = documentLocation.key,
                            firstName = guardian.firstName,
                            lastName = guardian.lastName,
                            streetAddress = sendAddress.street,
                            postalCode = sendAddress.postalCode,
                            postOffice = sendAddress.postOffice,
                            ssn = guardian.ssn.value,
                            messageHeader =
                                if (isHearingInvitation)
                                    messageProvider.getHearingInvitationHeader(lang)
                                else messageProvider.getChildDocumentDecisionHeader(lang),
                            messageContent =
                                if (isHearingInvitation)
                                    messageProvider.getHearingInvitationContent(lang)
                                else messageProvider.getChildDocumentDecisionContent(lang),
                            attachments = attachments,
                        )

                    asyncJobRunner.plan(
                        tx,
                        listOf(AsyncJob.SendMessage(message)),
                        runAt = clock.now(),
                    )
                }

            logger.info {
                "Successfully scheduled child document pdf for Suomi.fi sending (id: $documentId)."
            }
        }
    }

    fun getPdfResponse(
        tx: Database.Read,
        documentId: ChildDocumentId,
        versionNumber: Int? = null,
    ): ResponseEntity<Any> {
        val publishedVersion = tx.getChildDocumentPublishedVersion(documentId, versionNumber)

        if (publishedVersion?.documentKey == null) {
            throw NotFound(
                if (versionNumber != null) {
                    "Document $documentId version $versionNumber pdf not ready"
                } else {
                    "Document $documentId pdf not ready"
                },
            )
        }

        val documentLocation =
            documentClient.locate(DocumentKey.ChildDocument(publishedVersion.documentKey))

        return documentClient.responseAttachment(documentLocation, null)
    }

    fun completeAndPublishChildDocumentsAtEndOfTerm(
        tx: Database.Transaction,
        now: HelsinkiDateTime,
    ) {
        val documents =
            tx.createQuery {
                    sql(
                        """
                SELECT cd.id, cd.case_primary
                FROM child_document cd
                JOIN document_template dt on dt.id = cd.template_id
                WHERE dt.validity << ${bind(now.toLocalDate().toFiniteDateRange())} 
                    AND dt.type = ANY (${bind(
                        ChildDocumentType.entries.filter { it.autoCompleteAtEndOfValidity },
                    )})
                    AND cd.status <> 'COMPLETED'
                    AND EXISTS (
                        SELECT 1 FROM child_document_published_version v
                        WHERE v.child_document_id = cd.id
                    )
            """,
                    )
                }
                .toList<AutoCompletedDocument>()
        val documentIds = documents.map { it.id }

        if (documentIds.isNotEmpty()) {
            val versionMap = tx.markCompletedAndPublish(documentIds, now)

            if (versionMap.isNotEmpty()) {
                schedulePdfGeneration(tx, AuthenticatedUser.SystemInternalUser, versionMap, now)
                scheduleEmailNotification(tx, versionMap.keys.toList(), now)
            }

            documents
                .filter { it.casePrimary }
                .forEach {
                    autoCompleteDocumentCaseProcessHistory(tx = tx, documentId = it.id, now = now)
                }
        }
    }

    fun scheduleEmailNotification(
        tx: Database.Transaction,
        ids: List<ChildDocumentId>,
        now: HelsinkiDateTime,
    ) {
        val payloads: List<AsyncJob.SendChildDocumentNotificationEmail> = ids.flatMap {
            getChildDocumentNotifications(tx, it, now.toLocalDate())
        }

        logger.info { "Scheduling sending of ${payloads.size} child document notification emails" }
        asyncJobRunner.plan(tx, payloads = payloads, runAt = now, retryCount = 10)
    }

    fun schedulePdfGeneration(
        tx: Database.Transaction,
        user: AuthenticatedUser,
        documentVersions: Map<ChildDocumentId, Int>,
        now: HelsinkiDateTime,
    ) {
        logger.info { "Scheduling generation of ${documentVersions.size} child document pdfs" }

        asyncJobRunner.plan(
            tx,
            payloads =
                documentVersions.map { (documentId, versionNumber) ->
                    AsyncJob.CreateChildDocumentPdf(documentId, versionNumber, user)
                },
            runAt = now,
            retryCount = 10,
        )
    }

    /**
     * Publishes document if content has changed, and schedules PDF generation and email
     * notification.
     *
     * @param emailPolicy Controls when to schedule email notifications
     * @param audit Receives the created version number as `newPublishedVersion` meta (null when no
     *   new version was created)
     * @return The created version number, or null if content was already up to date
     */
    @IgnorableReturnValue
    fun publishAndScheduleNotifications(
        tx: Database.Transaction,
        user: AuthenticatedUser,
        documentId: ChildDocumentId,
        now: HelsinkiDateTime,
        emailPolicy: EmailNotificationPolicy,
        audit: AuditContext,
    ): Int? {
        val versionNumber = tx.createPublishedVersionIfNeeded(documentId, now, user.evakaUserId)
        audit.addMeta("newPublishedVersion", versionNumber)

        if (versionNumber != null) {
            schedulePdfGeneration(tx, user, mapOf(documentId to versionNumber), now)
        }

        val shouldScheduleEmail =
            when (emailPolicy) {
                EmailNotificationPolicy.NEVER -> false
                EmailNotificationPolicy.ON_NEW_VERSION -> versionNumber != null
                EmailNotificationPolicy.ALWAYS -> true
            }

        if (shouldScheduleEmail) {
            scheduleEmailNotification(tx, listOf(documentId), now)
        }

        return versionNumber
    }

    private fun getLanguage(languageStr: String?): Language {
        return when (languageStr?.lowercase()) {
            "sv" -> Language.sv
            "en" -> Language.en
            else -> Language.fi
        }
    }

    private fun getChildDocumentNotifications(
        tx: Database.Read,
        documentId: ChildDocumentId,
        today: LocalDate,
    ): List<AsyncJob.SendChildDocumentNotificationEmail> {
        return tx.createQuery {
                sql(
                    """
WITH child_document AS (
    SELECT child_id, type, status
    FROM child_document
    WHERE id = ${bind(documentId)}
), parents AS (
    SELECT g.guardian_id AS parent_id, child_document.child_id, child_document.type, child_document.status
    FROM guardian g
    JOIN child_document ON child_document.child_id = g.child_id
    
    UNION DISTINCT 
    
    SELECT fp.parent_id, child_document.child_id, child_document.type, child_document.status
    FROM foster_parent fp
    JOIN child_document ON child_document.child_id = fp.child_id AND fp.valid_during @> ${bind(today)}
)
SELECT parents.child_id, parents.type AS document_type, parents.status AS document_status, person.id AS recipient_id, person.language
FROM parents 
JOIN person ON person.id = parents.parent_id
WHERE (person.email IS NOT NULL AND person.email != '')
   OR EXISTS (SELECT FROM citizen_push_subscription cps WHERE cps.person_id = person.id)
""",
                )
            }
            .toList {
                val documentType = column<ChildDocumentType>("document_type")
                val documentStatus = column<DocumentStatus>("document_status")
                val notificationType =
                    when {
                        documentType.decision -> {
                            ChildDocumentNotificationType.DECISION_DOCUMENT
                        }

                        documentStatus.citizenEditable -> {
                            ChildDocumentNotificationType.EDITABLE_DOCUMENT
                        }

                        else -> {
                            ChildDocumentNotificationType.BASIC_DOCUMENT
                        }
                    }

                AsyncJob.SendChildDocumentNotificationEmail(
                    documentId = documentId,
                    childId = column("child_id"),
                    recipientId = column("recipient_id"),
                    language = getLanguage(column("language")),
                    notificationType = notificationType,
                )
            }
    }

    fun sendChildDocumentNotificationEmail(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendChildDocumentNotificationEmail,
    ) {
        val childHasPlacement = db.read { tx ->
            tx.getPlacementsForChild(msg.childId).any {
                FiniteDateRange(it.startDate, it.endDate).includes(clock.today())
            }
        }
        if (!childHasPlacement) {
            logger.info {
                "Child ${msg.childId} has no active placement, skipping notification email for document ${msg.documentId}"
            }
            return
        }

        logger.info {
            "Sending child document notification email for document ${msg.documentId} to person ${msg.recipientId}"
        }
        Email.create(
                dbc = db,
                personId = msg.recipientId,
                category = NotificationCategory.DOCUMENT_NOTIFICATION,
                fromAddress = emailEnv.sender(msg.language),
                content =
                    emailMessageProvider.childDocumentNotification(
                        msg.language,
                        msg.childId,
                        msg.notificationType,
                    ),
                traceId = msg.documentId.toString(),
            )
            ?.also { emailClient.send(it) }
        db.transaction { tx ->
            citizenPushNotifications.plan(
                tx,
                clock.now(),
                msg.recipientId,
                CitizenPushNotification.Document(
                    documentId = msg.documentId,
                    notificationType = msg.notificationType,
                    childName = tx.getPushChildNames(listOf(msg.childId)).getValue(msg.childId),
                ),
            )
        }
    }
}

private data class AutoCompletedDocument(val id: ChildDocumentId, val casePrimary: Boolean)
