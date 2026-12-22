// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.caseprocess.updateDocumentCaseProcessHistory
import evaka.core.children.getCitizenChildIds
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildDocumentPublishedVersionId
import evaka.core.shared.ChildId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/citizen/child-documents")
class ChildDocumentControllerCitizen(
    private val accessControl: AccessControl,
    private val childDocumentService: ChildDocumentService,
) {
    @GetMapping
    fun getDocuments(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @RequestParam childId: ChildId,
    ): List<ChildDocumentCitizenSummary> {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.Child.READ_CHILD_DOCUMENTS,
                        childId,
                    )
                    tx.getChildDocumentCitizenSummaries(user, childId).onEach {
                        audit.add(it.id).observeDate(it.publishedAt.toLocalDate())
                    }
                }
            }
            .also { audit.log(Audit.ChildDocumentRead, clock) }
    }

    @GetMapping("/{documentId}")
    fun getDocument(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): ChildDocumentCitizenDetails {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.ChildDocument.READ,
                        documentId,
                    )

                    (tx.getCitizenChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found"))
                        .copy(attachments = tx.getChildDocumentCitizenAttachments(documentId))
                        .also {
                            audit
                                .add(it.child.id)
                                .add(it.attachments.map { attachment -> attachment.versionId })
                                .observeDate(it.publishedAt?.toLocalDate())
                        }
                }
            }
            .also { audit.log(Audit.ChildDocumentRead, clock) }
    }

    @GetMapping("/{documentId}/pdf")
    fun downloadChildDocument(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ): ResponseEntity<Any> {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.ChildDocument.DOWNLOAD,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    childDocumentService.getPdfResponse(tx, documentId)
                }
            }
            .also { audit.log(Audit.ChildDocumentDownload, clock) }
    }

    @GetMapping("/{documentId}/attachments/{versionId}/pdf")
    fun downloadChildDocumentAttachment(
        db: Database,
        user: AuthenticatedUser.Citizen,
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
                        Action.Citizen.ChildDocument.DOWNLOAD,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }
                    val attachment =
                        tx.getChildDocumentCitizenAttachments(documentId).find {
                            it.versionId == versionId
                        } ?: throw NotFound("Document $documentId has no attachment $versionId")
                    audit.addMeta("attachedDocumentId", attachment.attachedDocumentId)
                    childDocumentService.getPdfResponse(
                        tx,
                        attachment.attachedDocumentId,
                        attachment.versionNumber,
                    )
                }
            }
            .also { audit.log(Audit.ChildDocumentAttachmentDownload, clock) }
    }

    @PutMapping("/{documentId}/read")
    fun putDocumentRead(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
    ) {
        val audit = AuditContext().add(documentId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.ChildDocument.READ,
                        documentId,
                    )
                    tx.getChildDocumentChildId(documentId)?.let { audit.add(it) }

                    tx.markChildDocumentAsRead(user, documentId, clock.now())
                }
            }
            .also { audit.log(Audit.ChildDocumentMarkRead, clock) }
    }

    @GetMapping("/unread-count")
    fun getUnreadDocumentsCount(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
    ): Map<ChildId, Int> {
        val audit = AuditContext()
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.Person.READ_CHILD_DOCUMENTS_UNREAD_COUNT,
                        user.id,
                    )
                    val children =
                        tx.getCitizenChildIds(clock.today(), user.id).also { audit.add(it) }

                    val unreadCounts = tx.getUnreadChildDocumentCounts(user.id, children)
                    children.associateWith { unreadCounts[it] ?: 0 }
                }
            }
            .also { audit.log(Audit.ChildDocumentUnreadCount, clock) }
    }

    @GetMapping("/unanswered")
    fun getUnansweredChildDocuments(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
    ): List<ChildDocumentCitizenSummary> {
        val audit = AuditContext()
        return db.connect { dbc ->
                dbc.read { tx ->
                    val filter =
                        accessControl.getAuthorizationFilter(
                            tx,
                            user,
                            clock,
                            Action.Citizen.ChildDocument.NOTIFY_UPDATE,
                        )
                    (filter?.let { tx.getUnansweredChildDocuments(user, it) } ?: emptyList())
                        .onEach {
                            audit
                                .add(it.id)
                                .add(it.child.id)
                                .observeDate(it.publishedAt.toLocalDate())
                        }
                }
            }
            .also { audit.log(Audit.ChildDocumentsUnansweredRead, clock) }
    }

    data class UpdateChildDocumentRequest(val status: DocumentStatus, val content: DocumentContent)

    @PutMapping("/{documentId}")
    fun updateChildDocument(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable documentId: ChildDocumentId,
        @RequestBody body: UpdateChildDocumentRequest,
    ) {
        val audit = AuditContext().add(documentId).addMeta("newStatus", body.status)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.ChildDocument.UPDATE,
                        documentId,
                    )
                    val document =
                        tx.getChildDocument(documentId)
                            ?: throw NotFound("Document $documentId not found")
                    audit.add(document.child.id)

                    val statusTransition =
                        validateStatusTransition(
                            document = document,
                            requestedStatus = body.status,
                            goingForward = true,
                        )

                    validateContentAgainstTemplate(body.content, document.template.content)

                    tx.updateChildDocument(
                        documentId,
                        statusTransition,
                        body.content,
                        clock.now(),
                        user.evakaUserId,
                    )

                    childDocumentService.publishAndScheduleNotifications(
                        tx,
                        user,
                        documentId,
                        clock.now(),
                        emailPolicy = EmailNotificationPolicy.NEVER,
                        audit,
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
            .also { audit.log(Audit.ChildDocumentUpdate, clock) }
    }
}
