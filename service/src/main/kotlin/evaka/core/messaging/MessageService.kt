// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.messaging

import evaka.core.CitizenCalendarEnv
import evaka.core.application.ApplicationStatus
import evaka.core.application.notes.createApplicationNote
import evaka.core.children.getChildrenByParent
import evaka.core.incomestatement.citizenHasUnhandledIncomeStatements
import evaka.core.shared.ApplicationId
import evaka.core.shared.AttachmentId
import evaka.core.shared.ChildId
import evaka.core.shared.EmployeeId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.MessageAccountId
import evaka.core.shared.MessageContentId
import evaka.core.shared.MessageId
import evaka.core.shared.MessageThreadFolderId
import evaka.core.shared.MessageThreadId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.CitizenAuthLevel
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.Forbidden
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.utils.assertNotNull
import evaka.core.webpush.CITIZEN_PUSH_RETRY_COUNT
import org.springframework.stereotype.Component

private const val DELETION_WINDOW_DAYS = 8L

@Component
class MessageService(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val notificationEmailService: MessageNotificationEmailService,
    private val messagePushNotifications: MessagePushNotifications,
    private val citizenMessagePushNotifications: CitizenMessagePushNotifications,
    private val messageDeletionEmailService: MessageDeletionEmailService,
    private val featureConfig: FeatureConfig,
    private val citizenCalendarEnv: CitizenCalendarEnv,
) {
    init {
        asyncJobRunner.registerHandler(::handleMarkMessageAsSent)
    }

    fun handleMarkMessageAsSent(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.MarkMessagesAsSent,
    ) {
        db.transaction { tx ->
            tx.lockMessageContentForUpdate(msg.messageContentId)
            tx.upsertRecipientThreadParticipants(msg.messageContentId, msg.sentAt)
            val messages = tx.markMessagesAsSent(msg.messageContentId, msg.sentAt)
            notificationEmailService.scheduleSendingMessageNotifications(tx, messages, clock.now())
            asyncJobRunner.plan(
                tx,
                messagePushNotifications.getAsyncJobs(tx, messages),
                runAt = clock.now(),
            )
            asyncJobRunner.plan(
                tx,
                citizenMessagePushNotifications.getAsyncJobs(tx, messages),
                retryCount = CITIZEN_PUSH_RETRY_COUNT,
                runAt = clock.now(),
            )
        }
    }

    data class CitizenMessageSent(
        val messageId: MessageId,
        val threadId: MessageThreadId,
        val contentId: MessageContentId,
    )

    fun sendMessageAsCitizen(
        tx: Database.Transaction,
        now: HelsinkiDateTime,
        sender: MessageAccountId,
        msg: NewMessageStub,
        recipients: Set<MessageAccountId>,
        children: Set<ChildId>,
    ): CitizenMessageSent {
        val contentId = tx.insertMessageContent(msg.content, sender)
        val threadId =
            tx.insertThread(
                MessageType.MESSAGE,
                msg.title,
                msg.urgent,
                sensitive = false,
                isCopy = false,
            )
        tx.upsertSenderThreadParticipants(sender, listOf(threadId), now)
        val recipientNames =
            tx.getAccountNames(
                recipients,
                featureConfig.serviceWorkerMessageAccountName,
                featureConfig.financeMessageAccountName,
            )
        val messageId =
            tx.insertMessage(
                now = now,
                contentId = contentId,
                threadId = threadId,
                sender = sender,
                recipientNames = recipientNames,
                municipalAccountName = featureConfig.municipalMessageAccountName,
                serviceWorkerAccountName = featureConfig.serviceWorkerMessageAccountName,
                financeAccountName = featureConfig.financeMessageAccountName,
            )
        tx.insertMessageThreadChildren(listOf(threadId to children))
        tx.insertRecipients(listOf(messageId to recipients))
        asyncJobRunner.scheduleMarkMessagesAsSent(tx, contentId, now)
        return CitizenMessageSent(messageId, threadId, contentId)
    }

    @IgnorableReturnValue
    fun sendMessageAsEmployee(
        tx: Database.Transaction,
        user: AuthenticatedUser,
        now: HelsinkiDateTime,
        sender: MessageAccountId,
        type: MessageType,
        msg: NewMessageStub,
        recipients: Set<MessageRecipient>,
        recipientNames: List<String>,
        attachments: Set<AttachmentId>,
        relatedApplication: ApplicationId?,
        filters: MessageController.PostMessageFilters?,
        initialFolder: MessageThreadFolderId? = null,
    ): Pair<MessageContentId?, Int> {
        if (initialFolder != null) {
            tx.getFolder(initialFolder)
                ?.takeIf { it.ownerId == sender }
                .assertNotNull(msg = "Folder not found")
        }

        val senderAccount = tx.getSenderAccount(sender)
        val messageRecipients =
            tx.getMessageAccountsForRecipients(
                senderAccount,
                recipients,
                filters,
                now.toLocalDate(),
            )
        if (messageRecipients.isEmpty()) return null to 0

        val recipientCount = messageRecipients.map { pair -> pair.first }.toSet().size

        // Child set can be empty, and in that case the message thread will not be associated with
        // any children
        val recipientGroups: List<Pair<Set<MessageAccountId>, Set<ChildId>>> =
            if (type == MessageType.BULLETIN && senderAccount.type == AccountType.MUNICIPAL) {
                // Bulletins from municipal accounts get a single thread with no associated
                // children. This is a performance optimization: Creating a single thread avoids
                // creating
                // duplicate message_thread and message, as well as all message_thread_children
                // rows.
                listOf(messageRecipients.map { it.first }.toSet() to emptySet())
            } else if (type == MessageType.BULLETIN) {
                // Bulletins cannot be replied to so there is no need to group threads for families
                messageRecipients
                    .groupBy { (accountId, _) -> accountId }
                    .map { (accountId, pairs) ->
                        setOf(accountId) to pairs.mapNotNull { (_, childId) -> childId }.toSet()
                    }
            } else {
                // Groupings where all the parents can read the messages of all the children
                messageRecipients
                    .groupBy { (_, childId) -> childId }
                    .mapValues { (_, accountChildPairs) ->
                        accountChildPairs.map { it.first }.toSet()
                    }
                    .toList()
                    .groupBy { (_, accounts) -> accounts }
                    .mapValues { (_, childAccountPairs) ->
                        childAccountPairs.mapNotNull { it.first }.toSet()
                    }
                    .toList()
            }
        // For each recipient group, create a thread, message and message_recipients while re-using
        // content
        val contentId =
            tx.insertMessageContent(
                content = msg.content,
                sender = sender,
                contentAnnotations = msg.contentAnnotations,
            )
        tx.reAssociateMessageAttachments(attachmentIds = attachments, messageContentId = contentId)
        val threadAndMessageIds =
            tx.insertThreadsWithMessages(
                recipientGroups.size,
                now,
                type = type,
                title = msg.title,
                urgent = msg.urgent,
                sensitive = msg.sensitive,
                isCopy = false,
                contentId = contentId,
                senderId = sender,
                recipientNames = recipientNames,
                applicationId = relatedApplication,
                municipalAccountName = featureConfig.municipalMessageAccountName,
                serviceWorkerAccountName = featureConfig.serviceWorkerMessageAccountName,
                financeAccountName = featureConfig.financeMessageAccountName,
            )
        val recipientGroupsWithMessageIds = threadAndMessageIds.zip(recipientGroups)

        tx.insertMessageThreadChildren(
            recipientGroupsWithMessageIds.map { (ids, recipients) ->
                ids.first to recipients.second
            },
        )
        tx.upsertSenderThreadParticipants(
            senderId = sender,
            threadIds = threadAndMessageIds.map { (threadId, _) -> threadId },
            now = now,
            initialFolder = initialFolder,
        )
        tx.insertRecipients(
            recipientGroupsWithMessageIds.map { (ids, recipients) ->
                ids.second to recipients.first
            },
        )

        val staffCopyRecipients =
            if (type == MessageType.BULLETIN) {
                tx.getStaffCopyRecipients(sender, recipients, now.toLocalDate())
            } else emptySet()

        if (staffCopyRecipients.isNotEmpty()) {
            // Create one thread and message, and set all matching staff accounts as recipients
            val (staffThreadId, staffMessageId) =
                tx.insertThreadsWithMessages(
                        1,
                        now,
                        type = type,
                        title = msg.title,
                        urgent = msg.urgent,
                        sensitive = false,
                        isCopy = true,
                        contentId = contentId,
                        senderId = sender,
                        recipientNames = recipientNames,
                        applicationId = relatedApplication,
                        municipalAccountName = featureConfig.municipalMessageAccountName,
                        serviceWorkerAccountName = featureConfig.serviceWorkerMessageAccountName,
                        financeAccountName = featureConfig.financeMessageAccountName,
                    )
                    .first()
            tx.upsertSenderThreadParticipants(
                senderId = sender,
                threadIds = listOf(staffThreadId),
                now = now,
            )
            tx.insertRecipients(listOf(staffMessageId to staffCopyRecipients))
        }

        asyncJobRunner.scheduleMarkMessagesAsSent(tx, contentId, now)
        if (relatedApplication != null) {
            tx.createApplicationNote(
                now = now,
                applicationId = relatedApplication,
                content = msg.content,
                createdBy = user.evakaUserId,
                messageContentId = contentId,
            )
        }
        return contentId to recipientCount
    }

    data class ThreadReply(val threadId: MessageThreadId, val message: Message)

    fun replyToThread(
        db: Database.Connection,
        now: HelsinkiDateTime,
        threadId: MessageThreadId,
        senderAccount: MessageAccountId,
        recipientAccountIds: Set<MessageAccountId>,
        content: String,
        municipalAccountName: String,
        serviceWorkerAccountName: String,
        financeAccountName: String,
        user: AuthenticatedUser,
        deletedMessageBody: String,
    ): ThreadReply {
        val today = now.toLocalDate()
        val thread =
            db.read { it.getThreadWithParticipants(threadId) } ?: throw NotFound("Thread not found")

        if (thread.isCopy) throw BadRequest("Message copies cannot be replied to")
        if (thread.type == MessageType.BULLETIN && !thread.senders.contains(senderAccount))
            throw Forbidden("Only the author can reply to bulletin")

        val previousParticipants = thread.recipients + thread.senders
        if (!previousParticipants.contains(senderAccount))
            throw Forbidden("Not authorized to post to message")
        if (!previousParticipants.containsAll(recipientAccountIds))
            throw Forbidden("Not authorized to widen the audience")
        if (user is AuthenticatedUser.Citizen) {
            if (thread.sensitive && user.authLevel == CitizenAuthLevel.WEAK)
                throw Forbidden(
                    "Weak authentication insufficient for replying to sensitive messages",
                )
            val isApplication = thread.applicationId != null
            if (
                thread.applicationStatus in
                    setOf(
                        ApplicationStatus.REJECTED,
                        ApplicationStatus.ACTIVE,
                        ApplicationStatus.CANCELLED,
                    )
            )
                throw Forbidden(
                    "Cannot reply to application message in status ${thread.applicationStatus}",
                )
            val financeAccountId = db.read { it.getFinanceAccountId() }
            val validRecipients =
                db.read { it.getCitizenRecipients(today, senderAccount) }
                    .mapValues { entry -> entry.value.reply.map { it.account.id }.toSet() }
            val allRecipientsValid = recipientAccountIds.all { recipient ->
                thread.children.any { child ->
                    validRecipients[child]?.contains(recipient) ?: false
                } ||
                    (recipient == financeAccountId &&
                        db.read { it.citizenHasUnhandledIncomeStatements(user.id) })
            }
            if (!isApplication && !allRecipientsValid)
                throw Forbidden("Not authorized to send to all recipients")
            val selectedChildren =
                db.read {
                        it.getChildrenByParent(
                            user.id,
                            today,
                            citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        )
                    }
                    .filter { thread.children.contains(it.id) }
            val selectedChildrenInSameUnit = selectedChildren.map { it.unit?.id }.toSet().size <= 1
            if (!isApplication && !selectedChildrenInSameUnit)
                throw Forbidden("Selected children not in same unit")
        }
        val message = db.transaction { tx ->
            tx.upsertSenderThreadParticipants(senderAccount, listOf(threadId), now)
            val recipientNames =
                tx.getAccountNames(
                    recipientAccountIds,
                    serviceWorkerAccountName,
                    financeAccountName,
                )
            val contentId = tx.insertMessageContent(content, senderAccount)
            val messageId =
                tx.insertMessage(
                    now = now,
                    contentId = contentId,
                    threadId = threadId,
                    sender = senderAccount,
                    recipientNames = recipientNames,
                    municipalAccountName = municipalAccountName,
                    serviceWorkerAccountName = serviceWorkerAccountName,
                    financeAccountName = financeAccountName,
                )
            tx.insertRecipients(listOf(messageId to recipientAccountIds))
            asyncJobRunner.scheduleMarkMessagesAsSent(tx, contentId, now)
            tx.markThreadRead(now, senderAccount, threadId)
            if (thread.applicationId != null) {
                tx.createApplicationNote(
                    now = now,
                    applicationId = thread.applicationId,
                    content = content,
                    createdBy = user.evakaUserId,
                    messageContentId = contentId,
                )
            }
            tx.getSentMessage(
                senderAccount,
                messageId,
                serviceWorkerAccountName,
                financeAccountName,
                deletedMessageBody = deletedMessageBody,
            )
        }
        return ThreadReply(threadId, message)
    }

    fun deleteSentMessageContent(
        tx: Database.Transaction,
        clock: EvakaClock,
        deletingEmployeeId: EmployeeId,
        accountId: MessageAccountId,
        contentId: MessageContentId,
    ): MessageContentDeletionResult {
        val target =
            tx.getMessageDeletionTarget(contentId) ?: throw NotFound("Message $contentId not found")
        if (target.senderId != accountId) throw Forbidden("Message was not sent from this account")
        if (target.senderAccountType == AccountType.MUNICIPAL)
            throw Forbidden("Messages sent by the municipal account cannot be deleted")
        val now = clock.now()
        val windowEnd =
            HelsinkiDateTime.atStartOfDay(
                target.sentAt.toLocalDate().plusDays(DELETION_WINDOW_DAYS),
            )
        if (!now.isBefore(windowEnd)) throw Forbidden("The deletion window has ended")

        val rows =
            tx.createUpdate {
                    sql(
                        """
                        UPDATE message
                        SET content_deleted_at = ${bind(now)},
                            content_deleted_by_employee_id = ${bind(deletingEmployeeId)}
                        WHERE content_id = ${bind(contentId)}
                          AND sender_id = ${bind(accountId)}
                          AND content_deleted_at IS NULL
                    """,
                    )
                }
                .executeAndReturnCount()

        if (rows == 0) throw Conflict("Message already deleted")

        messageDeletionEmailService.planDeletionEmails(tx, contentId, now)
        return MessageContentDeletionResult(
            recipientCount = tx.getContentRecipientCount(contentId),
            sentAt = target.sentAt,
            deletedAt = now,
        )
    }
}

data class MessageContentDeletionResult(
    val recipientCount: Int,
    val sentAt: HelsinkiDateTime,
    val deletedAt: HelsinkiDateTime,
)

fun AsyncJobRunner<AsyncJob>.scheduleMarkMessagesAsSent(
    tx: Database.Transaction,
    messageContentId: MessageContentId,
    now: HelsinkiDateTime,
) = this.plan(tx, listOf(AsyncJob.MarkMessagesAsSent(messageContentId, now)), runAt = now)
