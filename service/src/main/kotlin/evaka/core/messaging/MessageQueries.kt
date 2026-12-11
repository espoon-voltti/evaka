// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.messaging

import evaka.core.application.ApplicationStatus
import evaka.core.application.ApplicationType
import evaka.core.application.getCitizenChildren
import evaka.core.attachment.Attachment
import evaka.core.invoicing.controller.SortDirection
import evaka.core.messaging.MessageController.MessageThreadFolder
import evaka.core.placement.PlacementType
import evaka.core.shared.*
import evaka.core.shared.auth.UserRole
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.db.PredicateSql
import evaka.core.shared.db.QuerySql
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.formatName
import evaka.core.shared.security.actionrule.AccessControlFilter
import evaka.core.shared.security.actionrule.forTable
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDate
import org.jdbi.v3.json.Json

private val logger = KotlinLogging.logger {}

sealed class AccountAccessLimit {
    data object NoFurtherLimit : AccountAccessLimit()

    data class AvailableFrom(val date: LocalDate) : AccountAccessLimit()
}

fun Database.Read.getFolders(filter: AccessControlFilter<MessageAccountId>) = createQuery {
    sql(
        """
            SELECT mtf.id, mtf.name, mtf.owner_id
            FROM message_thread_folder mtf
            JOIN message_account acc ON mtf.owner_id = acc.id
            WHERE ${predicate(filter.forTable("acc"))} AND mtf.name != 'ARCHIVE'
        """,
    )
}
    .toList<MessageThreadFolder>()

fun Database.Read.getFolder(id: MessageThreadFolderId) = createQuery {
    sql(
        """
            SELECT mtf.id, mtf.name, mtf.owner_id
            FROM message_thread_folder mtf
            WHERE mtf.id = ${bind(id)} AND mtf.name != 'ARCHIVE'
        """,
    )
}
    .exactlyOneOrNull<MessageThreadFolder>()

fun Database.Read.getUnreadMessagesCountsEmployee(
    idFilter: AccessControlFilter<MessageAccountId>,
    employeeId: EmployeeId,
): Set<UnreadCountByAccount> {
    data class RawData(
        val accountId: MessageAccountId,
        val isCopy: Boolean,
        val folderId: MessageThreadFolderId?,
        val count: Int,
    )

    val data = createQuery {
        sql(
            // NOTE:
            // This SQL is very fragile performance-wise. Always measure performance after
            // making changes!
            """
        WITH limits AS (
            SELECT
                daycare_group_id,
                (created - interval '1 week')::date AS access_limit
            FROM daycare_group_acl 
            WHERE employee_id = ${bind(employeeId)}
        ),
        accounts AS (
            SELECT id, daycare_group_id 
            FROM message_account 
            WHERE ${predicate(idFilter.forTable("message_account"))}
        )
        SELECT 
            acc.id as account_id, 
            mt.is_copy as is_copy, 
            mtp.folder_id, 
            count(mt.id) AS count
        FROM accounts acc
            LEFT JOIN limits l ON l.daycare_group_id = acc.daycare_group_id
            LEFT JOIN daycare_group dg ON dg.id = acc.daycare_group_id
            LEFT JOIN daycare_acl da ON da.employee_id = ${bind(employeeId)} AND da.daycare_id = dg.daycare_id
            JOIN message_recipients mr ON mr.recipient_id = acc.id
            JOIN message m ON mr.message_id = m.id AND m.sent_at IS NOT NULL
            JOIN message_thread_participant mtp ON m.thread_id = mtp.thread_id AND mtp.participant_id = acc.id 
            JOIN message_thread mt ON m.thread_id = mt.id
            LEFT JOIN message_thread_folder mtf ON mtp.folder_id = mtf.id
        WHERE
            mr.read_at IS NULL AND
            (
                mtp.folder_id IS NOT NULL OR
                da.role = 'UNIT_SUPERVISOR' OR
                mtp.last_message_timestamp >= l.access_limit OR
                m.sent_at >= l.access_limit OR 
                dg.id IS NULL
            ) AND
            (mtp.folder_id IS NULL OR mtf.name != 'ARCHIVE')
        GROUP BY acc.id, mt.is_copy, mtp.folder_id
        """,
        )
    }
        .toList<RawData>()

    return data
        .groupBy { it.accountId }
        .map { (accountId, counts) ->
            UnreadCountByAccount(
                accountId = accountId,
                unreadCount = counts.find { !it.isCopy && it.folderId == null }?.count ?: 0,
                unreadCopyCount = counts.find { it.isCopy && it.folderId == null }?.count ?: 0,
                unreadCountByFolder =
                    counts.filter { it.folderId != null }.associate { it.folderId!! to it.count },
            )
        }
        .toSet()
}

fun Database.Read.getUnreadMessagesCountsCitizen(
    idFilter: AccessControlFilter<MessageAccountId>,
): Set<UnreadCountByAccount> {
    data class RawData(
        val accountId: MessageAccountId,
        val isCopy: Boolean,
        val folderId: MessageThreadFolderId?,
        val count: Int,
    )

    val data = createQuery {
        sql(
            """
        SELECT 
            acc.id as account_id, 
            coalesce(mt.is_copy, false) as is_copy, 
            mtp.folder_id, 
            count(mt.id) AS count
        FROM message_account acc
        LEFT JOIN message_recipients mr ON mr.recipient_id = acc.id AND mr.read_at IS NULL
        LEFT JOIN message m ON mr.message_id = m.id AND m.sent_at IS NOT NULL
        LEFT JOIN message_thread mt ON m.thread_id = mt.id
        LEFT JOIN message_thread_participant mtp ON m.thread_id = mtp.thread_id AND mtp.participant_id = acc.id
        LEFT JOIN message_thread_folder mtf ON mtp.folder_id = mtf.id
        WHERE ${predicate(idFilter.forTable("acc"))} AND (mtp.folder_id IS NULL OR mtf.name != 'ARCHIVE')
        GROUP BY acc.id, mt.is_copy, mtp.folder_id
        """,
        )
    }
        .toList<RawData>()

    return data
        .groupBy { it.accountId }
        .map { (accountId, counts) ->
            UnreadCountByAccount(
                accountId = accountId,
                unreadCount = counts.find { !it.isCopy && it.folderId == null }?.count ?: 0,
                unreadCopyCount = counts.find { it.isCopy && it.folderId == null }?.count ?: 0,
                unreadCountByFolder =
                    counts.filter { it.folderId != null }.associate { it.folderId!! to it.count },
            )
        }
        .toSet()
}

fun Database.Read.getUnreadMessagesCountsByDaycare(
    daycareId: DaycareId,
): Set<UnreadCountByAccountAndGroup> {

    return createQuery {
        sql(
            """
WITH target_accounts AS (
    SELECT acc.id, acc.daycare_group_id
    FROM message_account acc
    JOIN daycare_group dg ON acc.daycare_group_id = dg.id
    WHERE acc.active = true
      AND dg.daycare_id = ${bind(daycareId)}
)
SELECT
    ta.id as account_id,
    ta.daycare_group_id as group_id,
    COUNT(*) FILTER (WHERE mr.read_at IS NULL AND NOT mt.is_copy) as unread_count,
    COUNT(*) FILTER (WHERE mr.read_at IS NULL AND mt.is_copy) as unread_copy_count
FROM target_accounts ta
LEFT JOIN message_recipients mr ON mr.recipient_id = ta.id AND mr.read_at IS NULL
LEFT JOIN message m ON mr.message_id = m.id AND m.sent_at IS NOT NULL
LEFT JOIN message_thread mt ON m.thread_id = mt.id
GROUP BY ta.id, ta.daycare_group_id
""",
        )
    }
        .toSet<UnreadCountByAccountAndGroup>()
}

@IgnorableReturnValue
fun Database.Transaction.markThreadRead(
    now: HelsinkiDateTime,
    accountId: MessageAccountId,
    threadId: MessageThreadId,
): Int {
    return createUpdate {
        sql(
            """
UPDATE message_recipients rec
SET read_at = ${bind(now)}
FROM message msg
WHERE rec.message_id = msg.id
  AND msg.thread_id = ${bind(threadId)}
  AND rec.recipient_id = ${bind(accountId)}
  AND read_at IS NULL
""",
        )
    }
        .executeAndReturnCount()
}

fun Database.Transaction.markLastReceivedMessageUnread(
    accountId: MessageAccountId,
    threadId: MessageThreadId,
) = executeAndReturnCount {
    sql(
        """
    UPDATE message_recipients
    SET read_at = NULL
    FROM (
        SELECT mr.id
        FROM message_recipients mr
        JOIN message m ON mr.message_id = m.id
        WHERE mr.recipient_id = ${bind(accountId)} AND m.thread_id = ${bind(threadId)}
        ORDER BY m.sent_at DESC
        LIMIT 1
    ) AS to_unread
    WHERE message_recipients.id = to_unread.id
""",
    )
}

fun Database.Transaction.moveThreadToFolder(
    accountId: MessageAccountId,
    threadId: MessageThreadId,
    folderId: MessageThreadFolderId,
) = createUpdate {
    sql(
        """
            UPDATE message_thread_participant 
            SET folder_id = ${bind(folderId)} 
            WHERE thread_id = ${bind(threadId)} AND participant_id = ${bind(accountId)}
                AND EXISTS (
                    SELECT FROM message_thread_folder mtf 
                    WHERE mtf.id = ${bind(folderId)} AND mtf.owner_id = ${bind(accountId)}
                )
        """,
    )
}
    .updateExactlyOne()

fun Database.Transaction.archiveThread(accountId: MessageAccountId, threadId: MessageThreadId) {
    val archiveFolderId =
        getArchiveFolderId(accountId)
            ?: createUpdate {
                sql(
                    """
                            INSERT INTO message_thread_folder (owner_id, name) 
                            VALUES (${bind(accountId)}, 'ARCHIVE') 
                            ON CONFLICT DO NOTHING 
                            RETURNING id
                        """,
                )
            }
                .executeAndReturnGeneratedKeys()
                .exactlyOne<MessageThreadFolderId>()

    return moveThreadToFolder(accountId, threadId, archiveFolderId)
}

fun Database.Transaction.insertMessage(
    now: HelsinkiDateTime,
    contentId: MessageContentId,
    threadId: MessageThreadId,
    sender: MessageAccountId,
    recipientNames: List<String>,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    sentAt: HelsinkiDateTime? =
        null, // Only needed because some tests bypass the message service and controllers
): MessageId {
    return createQuery {
        sql(
            """
INSERT INTO message (created, content_id, thread_id, sender_id, sender_name, sent_at, recipient_names)
SELECT
    ${bind(now)},
    ${bind(contentId)},
    ${bind(threadId)},
    ${bind(sender)},
    CASE 
        WHEN name_view.type = 'MUNICIPAL' THEN ${bind(municipalAccountName)} 
        WHEN name_view.type = 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)} 
        WHEN name_view.type = 'FINANCE' THEN ${bind(financeAccountName)}
        ELSE name_view.name 
    END,
    ${bind(sentAt)},
    ${bind(recipientNames)}
FROM message_account_view name_view
WHERE name_view.id = ${bind(sender)}
RETURNING id
""",
        )
    }
        .exactlyOne<MessageId>()
}

fun Database.Transaction.insertMessageContent(
    content: String,
    sender: MessageAccountId,
    contentAnnotations: List<MessageContentAnnotation> = emptyList(),
): MessageContentId {
    validateContentAnnotations(content, contentAnnotations)
    return createQuery {
        sql(
            """
INSERT INTO message_content (content, content_annotations, author_id)
VALUES (${bind(content)}, ${bindJson(contentAnnotations.takeIf { it.isNotEmpty() })}, ${bind(sender)})
RETURNING id
""",
        )
    }
        .exactlyOne<MessageContentId>()
}

fun Database.Transaction.insertRecipients(
    messageRecipientsPairs: List<Pair<MessageId, Set<MessageAccountId>>>,
) {
    val rows = messageRecipientsPairs.flatMap { (messageId, recipients) ->
        recipients.map { recipient -> messageId to recipient }
    }
    if (rows.isEmpty()) return

    rows.chunked(500).forEach { chunk ->
        val messageIds = chunk.map { it.first }
        val recipientIds = chunk.map { it.second }

        createUpdate {
            sql(
                """
INSERT INTO message_recipients (message_id, recipient_id)
SELECT * FROM UNNEST(
    ${bind(messageIds)}::uuid[],
    ${bind(recipientIds)}::uuid[]
)
""",
            )
        }
            .execute()
    }
}

fun Database.Transaction.insertMessageThreadChildren(
    childrenThreadPairs: List<Pair<MessageThreadId, Set<ChildId>>>,
) {
    val rows: List<Pair<MessageThreadId, ChildId>> =
        childrenThreadPairs.flatMap { (threadId, children) ->
            children.map { childId -> threadId to childId }
        }
    if (rows.isEmpty()) return

    rows.chunked(500).forEach { chunk ->
        val threadIds = chunk.map { it.first }
        val childIds = chunk.map { it.second }

        createUpdate {
            sql(
                """
INSERT INTO message_thread_children (thread_id, child_id)
SELECT * FROM UNNEST(
    ${bind(threadIds)}::uuid[],
    ${bind(childIds)}::uuid[]
)
""",
            )
        }
            .execute()
    }
}

fun Database.Transaction.upsertSenderThreadParticipants(
    senderId: MessageAccountId,
    threadIds: List<MessageThreadId>,
    now: HelsinkiDateTime,
    initialFolder: MessageThreadFolderId? = null,
) {
    executeBatch(threadIds) {
        sql(
            """
INSERT INTO message_thread_participant as tp (thread_id, participant_id, last_message_timestamp, last_sent_timestamp, folder_id)
VALUES (${bind { threadId -> threadId }}, ${bind(senderId)}, ${bind(now)}, ${bind(now)}, ${bind(initialFolder)})
ON CONFLICT (thread_id, participant_id) DO UPDATE SET last_message_timestamp = ${bind(now)}, last_sent_timestamp = ${bind(now)}
""",
        )
    }
}

fun Database.Transaction.upsertRecipientThreadParticipants(
    contentId: MessageContentId,
    now: HelsinkiDateTime,
) {
    createUpdate {
        sql(
            """
INSERT INTO message_thread_participant as tp (thread_id, participant_id, last_message_timestamp, last_received_timestamp)
SELECT m.thread_id, mr.recipient_id, ${bind(now)}, ${bind(now)}
FROM message m
JOIN message_recipients mr ON mr.message_id = m.id
WHERE m.content_id = ${bind(contentId)}
ON CONFLICT (thread_id, participant_id) DO UPDATE SET last_message_timestamp = ${bind(now)}, last_received_timestamp = ${bind(now)}
""",
        )
    }
        .execute()

    // If the recipient has archived the thread, move it back to inbox
    createUpdate {
        sql(
            """
UPDATE message_thread_participant mtp
SET folder_id = NULL
WHERE
    (thread_id, participant_id) = ANY(
        SELECT m.thread_id, mr.recipient_id
        FROM message m
        JOIN message_recipients mr ON mr.message_id = m.id
        WHERE m.content_id = ${bind(contentId)}
    )
    AND folder_id = (
        SELECT id FROM message_thread_folder mtf
        WHERE mtf.owner_id = mtp.participant_id
        AND mtf.name = 'ARCHIVE'
    )
""",
        )
    }
        .execute()
}

fun Database.Transaction.markMessagesAsSent(
    contentId: MessageContentId,
    sentAt: HelsinkiDateTime,
): List<MessageId> = createUpdate {
    sql(
        """
UPDATE message SET sent_at = ${bind(sentAt)}
WHERE content_id = ${bind(contentId)}
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .toList<MessageId>()

fun Database.Transaction.insertThreadsWithMessages(
    count: Int,
    now: HelsinkiDateTime,
    type: MessageType,
    title: String,
    urgent: Boolean,
    sensitive: Boolean,
    isCopy: Boolean,
    contentId: MessageContentId,
    senderId: MessageAccountId,
    recipientNames: List<String>,
    applicationId: ApplicationId?,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
): List<Pair<MessageThreadId, MessageId>> =
    if (count == 0) emptyList()
    else {
        createQuery {
            sql(
                """
WITH new_threads AS (
    INSERT INTO message_thread (message_type, title, urgent, sensitive, is_copy, application_id)
    SELECT
        ${bind(type)},
        ${bind(title)},
        ${bind(urgent)},
        ${bind(sensitive)},
        ${bind(isCopy)},
        ${bind(applicationId)}
    FROM generate_series(1, ${bind(count)})
    RETURNING id
)
INSERT INTO message (created, content_id, thread_id, sender_id, sender_name, recipient_names)
SELECT
    ${bind(now)},
    ${bind(contentId)},
    new_threads.id,
    ${bind(senderId)},
    CASE
        WHEN name_view.type = 'MUNICIPAL' THEN ${bind(municipalAccountName)}
        WHEN name_view.type = 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)}
        WHEN name_view.type = 'FINANCE' THEN ${bind(financeAccountName)}
        ELSE name_view.name
    END,
    ${bind(recipientNames)}
FROM new_threads
JOIN message_account_view name_view ON name_view.id = ${bind(senderId)}
RETURNING id, thread_id
""",
            )
        }
            .toList { columnPair("thread_id", "id") }
    }

fun Database.Transaction.insertThread(
    type: MessageType,
    title: String,
    urgent: Boolean,
    sensitive: Boolean,
    isCopy: Boolean,
): MessageThreadId {
    return createQuery {
        sql(
            "INSERT INTO message_thread (message_type, title, urgent, sensitive, is_copy) VALUES (${bind(type)}, ${bind(title)}, ${bind(urgent)}, ${bind(sensitive)}, ${bind(isCopy)}) RETURNING id",
        )
    }
        .exactlyOne<MessageThreadId>()
}

fun Database.Transaction.reAssociateMessageAttachments(
    attachmentIds: Set<AttachmentId>,
    messageContentId: MessageContentId,
) = createUpdate {
    sql(
        """
UPDATE attachment
SET
    message_content_id = ${bind(messageContentId)},
    message_draft_id = NULL
WHERE
    id = ANY(${bind(attachmentIds)})
""",
    )
}
    .execute()

private data class ReceivedThread(
    val id: MessageThreadId,
    val title: String,
    val type: MessageType,
    val urgent: Boolean,
    val sensitive: Boolean,
    val isCopy: Boolean,
    val applicationId: ApplicationId?,
    val applicationType: ApplicationType?,
    val applicationStatus: ApplicationStatus?,
    @Json val children: List<MessageChild>,
)

data class PagedMessageThreads(val data: List<MessageThread>, val total: Int, val pages: Int) {
    fun <T, R> mapTo(f: PagedFactory<T, R>, mapper: (MessageThread) -> T): R =
        f(data.map(mapper), total, pages)
}

data class PagedCitizenMessageThreads(
    val data: List<CitizenMessageThread>,
    val total: Int,
    val pages: Int,
)

private data class PagedReceivedThreads(
    val data: List<ReceivedThread>,
    val total: Int,
    val pages: Int,
)

/** Return all threads that are visible to the account through sent and received messages */
fun Database.Read.getThreads(
    accountId: MessageAccountId,
    pageSize: Int,
    page: Int,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    folderId: MessageThreadFolderId? = null,
    personAccountId: MessageAccountId? = null,
    messagesSortDirection: SortDirection = SortDirection.ASC,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): PagedMessageThreads {
    val personAccountPredicate =
        if (personAccountId != null) {
            Predicate {
                where(
                    """
EXISTS (
    SELECT 1
    FROM message_thread_participant tp2
    WHERE tp2.participant_id = ${bind(personAccountId)}
    AND tp2.thread_id = $it.thread_id
)
                    """
                        .trimIndent(),
                )
            }
        } else {
            Predicate.alwaysTrue()
        }
    val threads = createQuery {
        sql(
            """
SELECT
    COUNT(*) OVER () AS count,
    t.id,
    CASE
        WHEN first_msg.content_deleted_at IS NOT NULL
        THEN ${bind(deletedMessageTitle)}
        ELSE t.title
    END AS title,
    t.message_type AS type,
    t.urgent,
    t.sensitive,
    t.is_copy,
    a.status as application_status,
    coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'childId', mtc.child_id,
            'firstName', p.first_name,
            'lastName', p.last_name,
            'preferredName', p.preferred_name
        ))
        FROM message_thread_children mtc
        JOIN person p ON p.id = mtc.child_id
        WHERE mtc.thread_id = t.id
    ), '[]'::jsonb) AS children
FROM message_thread_participant tp
JOIN message_thread t on t.id = tp.thread_id
LEFT JOIN application a ON t.application_id = a.id
LEFT JOIN LATERAL (
    SELECT m.sender_id, m.content_deleted_at
    FROM message m
    WHERE m.thread_id = t.id
    ORDER BY m.sent_at, m.created
    LIMIT 1
) first_msg ON TRUE
WHERE tp.participant_id = ${bind(accountId)}
AND ${predicate(personAccountPredicate.forTable("tp"))}
AND tp.folder_id IS NOT DISTINCT FROM ${bind(folderId)}
AND EXISTS (SELECT 1 FROM message m WHERE m.thread_id = t.id AND (m.sender_id = ${bind(accountId)} OR m.sent_at IS NOT NULL))
ORDER BY tp.last_message_timestamp DESC
LIMIT ${bind(pageSize)} OFFSET ${bind((page - 1) * pageSize)}
""",
        )
    }
        .mapToPaged(::PagedReceivedThreads, pageSize)

    val messagesByThread =
        getThreadMessages(
            accountId,
            threads.data.map { it.id },
            municipalAccountName,
            serviceWorkerAccountName,
            financeAccountName,
            messagesSortDirection,
            deletedMessageBody,
        )
    return combineThreadsAndMessages(accountId, threads, messagesByThread)
}

fun Database.Read.getAccountAccessLimit(
    groupAccountId: MessageAccountId,
    employeeId: EmployeeId,
): AccountAccessLimit {
    return createQuery {
        sql(
            """
SELECT
    (dga.created - interval '1 week')::date
FROM daycare_group_acl dga
JOIN message_account ma ON ma.daycare_group_id = dga.daycare_group_id
JOIN daycare_group dg ON dga.daycare_group_id = dg.id
JOIN daycare_acl da ON da.employee_id = dga.employee_id AND da.daycare_id = dg.daycare_id
WHERE ma.id = ${bind(groupAccountId)} AND dga.employee_id = ${bind(employeeId)} AND da.role != 'UNIT_SUPERVISOR'
""",
        )
    }
        .mapTo<LocalDate>()
        .exactlyOneOrNull()
        .let {
            it?.let { AccountAccessLimit.AvailableFrom(it) } ?: AccountAccessLimit.NoFurtherLimit
        }
}

/** Return all threads in which the account has received messages */
fun Database.Read.getReceivedThreads(
    accountId: MessageAccountId,
    pageSize: Int,
    page: Int,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    folderId: MessageThreadFolderId? = null,
    accountAccessLimit: AccountAccessLimit = AccountAccessLimit.NoFurtherLimit,
    childId: ChildId? = null,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): PagedMessageThreads {
    val accountAccessPredicate =
        if (accountAccessLimit is AccountAccessLimit.AvailableFrom)
            Predicate { where("$it.last_message_timestamp >= ${bind(accountAccessLimit.date)}") }
        else Predicate.alwaysTrue()

    val childPredicate =
        if (childId != null)
            Predicate {
                where(
                    """
            EXISTS(
                SELECT FROM message_thread_children mtc 
                WHERE mtc.thread_id = $it.id AND mtc.child_id = ${bind(childId)}
            )
        """,
                )
            }
        else Predicate.alwaysTrue()

    val threads = createQuery {
        sql(
            """
SELECT
    COUNT(*) OVER () AS count,
    t.id,
    CASE
        WHEN first_msg.content_deleted_at IS NOT NULL
        THEN ${bind(deletedMessageTitle)}
        ELSE t.title
    END AS title,
    t.message_type AS type,
    t.urgent,
    t.sensitive,
    t.is_copy,
    t.application_id,
    a.type as application_type,
    coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'childId', mtc.child_id,
            'firstName', p.first_name,
            'lastName', p.last_name,
            'preferredName', p.preferred_name
        ))
        FROM message_thread_children mtc
        JOIN person p ON p.id = mtc.child_id
        WHERE mtc.thread_id = t.id
    ), '[]'::jsonb) AS children
FROM message_thread_participant tp
JOIN message_thread t on t.id = tp.thread_id
LEFT JOIN application a on a.id = t.application_id
LEFT JOIN LATERAL (
    SELECT m.sender_id, m.content_deleted_at
    FROM message m
    WHERE m.thread_id = t.id
    ORDER BY m.sent_at, m.created
    LIMIT 1
) first_msg ON TRUE
WHERE
    tp.participant_id = ${bind(accountId)} AND
    tp.last_received_timestamp IS NOT NULL AND
    NOT t.is_copy AND
    tp.folder_id IS NOT DISTINCT FROM ${bind(folderId)} AND 
    EXISTS (SELECT 1 FROM message m WHERE m.thread_id = t.id AND m.sent_at IS NOT NULL) AND
    ${predicate(accountAccessPredicate.forTable("tp").and(childPredicate.forTable("t")))}
ORDER BY tp.last_message_timestamp DESC
LIMIT ${bind(pageSize)} OFFSET ${bind((page - 1) * pageSize)}
        """,
        )
    }
        .mapToPaged(::PagedReceivedThreads, pageSize)

    val messagesByThread =
        getThreadMessages(
            accountId,
            threads.data.map { it.id },
            municipalAccountName,
            serviceWorkerAccountName,
            financeAccountName,
            deletedMessageBody = deletedMessageBody,
        )
    return combineThreadsAndMessages(accountId, threads, messagesByThread)
}

private fun Database.Read.getThreadMessages(
    accountId: MessageAccountId,
    threadIds: List<MessageThreadId>,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    sortDirection: SortDirection = SortDirection.ASC,
    deletedMessageBody: String,
): Map<MessageThreadId, List<Message>> {
    if (threadIds.isEmpty()) return mapOf()
    val sortDir = sortDirection.name
    return createQuery {
        sql(
            """
SELECT
    m.id,
    m.thread_id,
    m.content_id,
    COALESCE(m.sent_at, m.created) AS sent_at,
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN ${bind(deletedMessageBody)}
        ELSE mc.content
    END AS content,
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN '[]'::jsonb
        ELSE coalesce(mc.content_annotations, '[]'::jsonb)
    END AS content_annotations,
    m.content_deleted_at,
    mr_self.read_at,
    jsonb_build_object(
        'id', sender.id,
        'name', CASE
            WHEN sender.type = 'MUNICIPAL' THEN ${bind(municipalAccountName)}
            WHEN sender.type = 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)}
            WHEN sender.type = 'FINANCE' THEN ${bind(financeAccountName)}
            ELSE sender.name
        END,
        'type', sender.type,
        'personId', sender.person_id
    ) AS sender,
    CASE
        WHEN sender.type = 'MUNICIPAL' THEN '[]'::jsonb -- do not leak recipients for municipal messages
        ELSE (
            SELECT jsonb_agg(
                jsonb_build_object(
                    'id', mav.id,
                    'name', CASE
                        WHEN mav.type = 'MUNICIPAL' THEN ${bind(municipalAccountName)}
                        WHEN mav.type = 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)}
                        WHEN mav.type = 'FINANCE' THEN ${bind(financeAccountName)}
                        ELSE mav.name
                    END,
                    'type', mav.type,
                    'personId', mav.person_id
                )
            )
            FROM message_recipients mr
            JOIN message_account_view mav ON mav.id = mr.recipient_id
            WHERE mr.message_id = m.id
        )
    END AS recipients,
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN '[]'::jsonb
        ELSE coalesce((
            SELECT jsonb_agg(jsonb_build_object('id', a.id, 'name', a.name, 'contentType', a.content_type))
            FROM attachment a
            WHERE a.message_content_id = mc.id
        ), '[]'::jsonb)
    END AS attachments
FROM message m
JOIN message_content mc ON mc.id = m.content_id
JOIN message_account_view sender ON sender.id = m.sender_id
LEFT JOIN message_recipients mr_self ON mr_self.message_id = m.id AND mr_self.recipient_id = ${bind(accountId)}
WHERE
    m.thread_id = ANY(${bind(threadIds)}) AND
    (m.sender_id = ${bind(accountId)} OR EXISTS (
        SELECT 1
        FROM message_recipients mr
        WHERE mr.message_id = m.id AND mr.recipient_id = ${bind(accountId)}
    )) AND
    (m.sender_id = ${bind(accountId)} OR m.sent_at IS NOT NULL)
ORDER BY m.sent_at $sortDir
""",
        )
    }
        .toList<Message>()
        .groupBy { it.threadId }
}

private fun combineThreadsAndMessages(
    accountId: MessageAccountId,
    threads: PagedReceivedThreads,
    messagesByThread: Map<MessageThreadId, List<Message>>,
): PagedMessageThreads {
    val messageThreads =
        threads.data.flatMap { thread ->
            val messages = messagesByThread[thread.id]
            if (messages == null) {
                logger.warn { "Thread ${thread.id} has no messages for account $accountId" }
                listOf()
            } else {
                listOf(
                    MessageThread(
                        id = thread.id,
                        type = thread.type,
                        title = thread.title,
                        urgent = thread.urgent,
                        sensitive = thread.sensitive,
                        isCopy = thread.isCopy,
                        applicationStatus = thread.applicationStatus,
                        children = thread.children,
                        messages = messages,
                        applicationId = thread.applicationId,
                        applicationType = thread.applicationType,
                    ),
                )
            }
        }
    return PagedMessageThreads(messageThreads, threads.total, threads.pages)
}

data class MessageCopy(
    val threadId: MessageThreadId,
    val messageId: MessageId,
    val contentId: MessageContentId,
    val title: String,
    val type: MessageType,
    val urgent: Boolean,
    val sensitive: Boolean,
    val sentAt: HelsinkiDateTime,
    val content: String,
    @Json val contentAnnotations: List<MessageContentAnnotation>,
    val contentDeletedAt: HelsinkiDateTime? = null,
    val senderId: MessageAccountId,
    val senderName: String,
    val senderAccountType: AccountType,
    val readAt: HelsinkiDateTime? = null,
    val recipientId: MessageAccountId,
    val recipientName: String,
    val recipientAccountType: AccountType,
    val recipientNames: List<String>,
    @Json val attachments: List<Attachment>,
)

data class PagedMessageCopies(val data: List<MessageCopy>, val total: Int, val pages: Int)

fun Database.Read.getMessageCopiesByAccount(
    accountId: MessageAccountId,
    pageSize: Int,
    page: Int,
    accountAccessLimit: AccountAccessLimit = AccountAccessLimit.NoFurtherLimit,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): PagedMessageCopies {
    val accountAccessPredicate =
        if (accountAccessLimit is AccountAccessLimit.AvailableFrom)
            Predicate { where("$it.sent_at >= ${bind(accountAccessLimit.date)}") }
        else Predicate.alwaysTrue()

    val accountContext = getMessageAccountContext(accountId)

    return createQuery {
            sql(
                """
    SELECT
        COUNT(*) OVER () AS count,
        t.id AS thread_id,
        m.id AS message_id,
        CASE
            WHEN m.content_deleted_at IS NOT NULL
            THEN ${bind(deletedMessageTitle)}
            ELSE t.title
        END AS title,
        t.message_type AS type,
        t.urgent,
        t.sensitive,
        m.sent_at,
        m.sender_name,
        m.sender_id,
        sender_acc.type AS sender_account_type,
        m.content_id,
        CASE
            WHEN m.content_deleted_at IS NOT NULL
            THEN ${bind(deletedMessageBody)}
            ELSE c.content
        END AS content,
        CASE
            WHEN m.content_deleted_at IS NOT NULL
            THEN '[]'::jsonb
            ELSE coalesce(c.content_annotations, '[]'::jsonb)
        END AS content_annotations,
        m.content_deleted_at,
        rec.read_at,
        rec.recipient_id,
        acc.name recipient_name,
        recipient_acc.type AS recipient_account_type,
        m.recipient_names,
        CASE
            WHEN m.content_deleted_at IS NOT NULL
            THEN '[]'::jsonb
            ELSE (
                SELECT coalesce(jsonb_agg(jsonb_build_object(
                   'id', att.id,
                   'name', att.name,
                   'contentType', att.content_type
                )), '[]'::jsonb)
                FROM attachment att WHERE att.message_content_id = m.content_id
            )
        END AS attachments
    FROM message_recipients rec
    JOIN message m ON rec.message_id = m.id
    JOIN message_content c ON m.content_id = c.id
    JOIN message_account_view acc ON rec.recipient_id = acc.id
    JOIN message_account sender_acc ON sender_acc.id = m.sender_id
    JOIN message_account recipient_acc ON recipient_acc.id = rec.recipient_id
    JOIN message_thread t ON m.thread_id = t.id
    WHERE rec.recipient_id = ${bind(accountId)} AND t.is_copy AND m.sent_at IS NOT NULL AND
        ${predicate(accountAccessPredicate.forTable("m"))}
    ORDER BY m.sent_at DESC
    LIMIT ${bind(pageSize)} OFFSET ${bind((page - 1) * pageSize)}
""",
            )
        }
        .mapToPaged(::PagedMessageCopies, pageSize) {
            val messageCopy = row<MessageCopy>()
            val allRecipientNames = messageCopy.recipientNames.toSet()
            val areaRecipients = allRecipientNames.intersect(accountContext.careAreaNames)
            val unitRecipients =
                allRecipientNames.intersect(
                    accountContext.daycareNames +
                        accountContext.daycareNames.map { "$it (aloittavat lapset)" },
                )
            val groupRecipients =
                allRecipientNames.intersect(
                    accountContext.daycareGroupNames +
                        accountContext.daycareGroupNames.map { "$it (aloittavat lapset)" },
                )
            val filteredRecipients = areaRecipients.ifEmpty {
                unitRecipients.ifEmpty { groupRecipients }
            }
            messageCopy.copy(recipientNames = filteredRecipients.toList())
        }
}

data class MessageAccountContext(
    val daycareGroupNames: Set<String>,
    val daycareNames: Set<String>,
    val careAreaNames: Set<String>,
)

fun Database.Read.getMessageAccountContext(accountId: MessageAccountId): MessageAccountContext {
    data class ContextRow(
        val daycareGroupName: String,
        val daycareName: String,
        val careAreaName: String,
    )

    val rows = createQuery {
        sql(
            """
SELECT
    dg.name AS daycare_group_name,
    d.name AS daycare_name,
    ca.name AS care_area_name
FROM message_account a
JOIN daycare_group dg on a.daycare_group_id = dg.id
JOIN daycare d on dg.daycare_id = d.id
JOIN care_area ca on d.care_area_id = ca.id
WHERE a.id = ${bind(accountId)}

UNION ALL

SELECT
    dg.name AS daycare_group_name,
    d.name AS daycare_name,
    ca.name AS care_area_name
FROM message_account a
    JOIN daycare_acl da ON da.employee_id = a.employee_id AND da.role = ANY('{UNIT_SUPERVISOR,SPECIAL_EDUCATION_TEACHER}'::user_role[])
    JOIN daycare_group dg on dg.daycare_id = da.daycare_id
    JOIN daycare d on da.daycare_id = d.id
    JOIN public.care_area ca on d.care_area_id = ca.id
WHERE a.id = ${bind(accountId)}
""",
        )
    }
        .toList<ContextRow>()

    return MessageAccountContext(
        daycareGroupNames = rows.map { it.daycareGroupName }.toSet(),
        daycareNames = rows.map { it.daycareName }.toSet(),
        careAreaNames = rows.map { it.careAreaName }.toSet(),
    )
}

fun Database.Read.getSentMessage(
    senderId: MessageAccountId,
    messageId: MessageId,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    deletedMessageBody: String,
): Message {
    return createQuery {
        sql(
            """
SELECT
    m.id,
    m.thread_id,
    m.content_id,
    COALESCE(m.sent_at, m.created) AS sent_at,  -- use the created timestamp until the asyncjob marks the message as sent
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN ${bind(deletedMessageBody)}
        ELSE mc.content
    END AS content,
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN '[]'::jsonb
        ELSE coalesce(mc.content_annotations, '[]'::jsonb)
    END AS content_annotations,
    m.content_deleted_at,
    (
        SELECT jsonb_build_object('id', mav.id, 'name', CASE mav.type WHEN 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)} WHEN 'FINANCE' THEN ${bind(financeAccountName)} ELSE mav.name END, 'type', mav.type)
        FROM message_account_view mav
        WHERE mav.id = m.sender_id
    ) AS sender,
    (
        SELECT jsonb_agg(jsonb_build_object('id', mav.id, 'name', CASE mav.type WHEN 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)} WHEN 'FINANCE' THEN ${bind(financeAccountName)} ELSE mav.name END, 'type', mav.type))
        FROM message_recipients mr
        JOIN message_account_view mav ON mav.id = mr.recipient_id
        WHERE mr.message_id = m.id
    ) AS recipients,
    CASE
        WHEN m.content_deleted_at IS NOT NULL THEN '[]'::jsonb
        ELSE coalesce((
            SELECT jsonb_agg(jsonb_build_object('id', a.id, 'name', a.name, 'contentType', a.content_type))
            FROM attachment a
            WHERE a.message_content_id = mc.id
        ), '[]'::jsonb)
    END AS attachments
FROM message m
JOIN message_content mc ON mc.id = m.content_id
WHERE m.id = ${bind(messageId)} AND m.sender_id = ${bind(senderId)}
""",
        )
    }
        .exactlyOne<Message>()
}

data class MessageAccountAccess(
    val newMessage: Set<MessageAccountWithPresence>,
    val reply: Set<MessageAccountWithPresence>,
)

fun Database.Read.getCitizenRecipients(
    today: LocalDate,
    accountId: MessageAccountId,
): Map<ChildId, MessageAccountAccess> {
    data class MessageAccountWithChildId(
        val id: MessageAccountId,
        val name: String,
        val type: AccountType,
        val personId: PersonId?,
        val childId: ChildId,
        val replyOnly: Boolean,
        val oooPeriod: FiniteDateRange?,
    )

    val sendNewMessageWeeksBefore = 2L

    return createQuery {
        sql(
            """
WITH user_account AS (
    SELECT * FROM message_account WHERE id = ${bind(accountId)}
), children AS (
    SELECT g.child_id
    FROM user_account acc
    JOIN guardian g ON acc.person_id = g.guardian_id

    UNION ALL

    SELECT fp.child_id
    FROM user_account acc
    JOIN foster_parent fp ON acc.person_id = fp.parent_id AND valid_during @> ${bind(today)}
), backup_care_placements AS (
    SELECT p.id, p.unit_id, p.child_id, p.group_id, p.start_date
    FROM children c
    JOIN backup_care p ON p.child_id = c.child_id AND p.end_date >= ${bind(today)}
    WHERE EXISTS (
        SELECT 1 FROM daycare u
        WHERE p.unit_id = u.id AND 'MESSAGING' = ANY(u.enabled_pilot_features)
    )
), placements AS (
    SELECT p.id, p.unit_id, p.child_id, p.start_date
    FROM children c
    JOIN placement p ON p.child_id = c.child_id AND p.end_date >= ${bind(today)}
    AND EXISTS (
        SELECT 1 FROM daycare u
        WHERE p.unit_id = u.id AND 'MESSAGING' = ANY(u.enabled_pilot_features)
    )
),
relevant_placements AS (
    SELECT p.id, p.unit_id, p.child_id, p.start_date
    FROM placements p

    UNION

    SELECT bc.id, bc.unit_id, bc.child_id, bc.start_date
    FROM backup_care_placements bc
),
personal_accounts AS (
    SELECT
        acc.id,
        acc_name.name,
        'PERSONAL' AS type, 
        p.child_id, 
        (acl.role != 'UNIT_SUPERVISOR' OR ${bind(today.plusWeeks(sendNewMessageWeeksBefore))} < p.start_date) AS reply_only,
        ooo.period AS ooo_period
    FROM (
        SELECT unit_id, child_id, min(start_date) AS start_date 
        FROM relevant_placements 
        GROUP BY unit_id, child_id
    ) p
    JOIN daycare_acl acl ON acl.daycare_id = p.unit_id
    JOIN message_account acc ON acc.employee_id = acl.employee_id
    JOIN message_account_view acc_name ON acc_name.id = acc.id
    LEFT JOIN LATERAL (
        SELECT ooo.period
        FROM out_of_office ooo
        WHERE ooo.employee_id = acc.employee_id AND period && DATERANGE(${bind(today)}, NULL)
        LIMIT 1
    ) ooo ON TRUE
    WHERE active IS TRUE
),
group_accounts AS (
    SELECT acc.id, g.name, 'GROUP' AS type, p.child_id, ${bind(today.plusWeeks(sendNewMessageWeeksBefore))} < dgp.start_date AS reply_only
    FROM placements p
    JOIN daycare_group_placement dgp ON dgp.daycare_placement_id = p.id AND dgp.end_date >= ${bind(today)}
    JOIN daycare_group g ON g.id = dgp.daycare_group_id
    JOIN message_account acc on g.id = acc.daycare_group_id

    UNION ALL

    SELECT acc.id, g.name, 'GROUP' AS type, p.child_id, ${bind(today.plusWeeks(sendNewMessageWeeksBefore))} < p.start_date AS reply_only
    FROM backup_care_placements p
    JOIN daycare_group g ON g.id = p.group_id
    JOIN message_account acc on g.id = acc.daycare_group_id
),
citizen_accounts AS (
    SELECT acc.id, acc_name.name, 'CITIZEN' AS type, acc.person_id, c.child_id
    FROM children c
    JOIN guardian g ON c.child_id = g.child_id
    JOIN message_account acc ON g.guardian_id = acc.person_id
    JOIN message_account_view acc_name ON acc_name.id = acc.id
    WHERE acc.id != ${bind(accountId)}

    UNION ALL

    SELECT acc.id, acc_name.name, 'CITIZEN' AS type, acc.person_id, c.child_id
    FROM children c
    JOIN foster_parent fp ON c.child_id = fp.child_id AND valid_during @> ${bind(today)}
    JOIN message_account acc ON fp.parent_id = acc.person_id
    JOIN message_account_view acc_name ON acc_name.id = acc.id
    WHERE acc.id != ${bind(accountId)}
),
mixed_accounts AS (
    SELECT id, name, type, null::uuid as person_id, child_id, reply_only, ooo_period FROM personal_accounts
    UNION ALL
    SELECT id, name, type, null::uuid as person_id, child_id, reply_only, null as ooo_period FROM group_accounts
    UNION ALL
    SELECT id, name, type, person_id, child_id, FALSE AS reply_only, null as ooo_period FROM citizen_accounts
)
SELECT id, name, type, person_id, child_id, reply_only, ooo_period FROM mixed_accounts
ORDER BY type, name  -- groups first
""",
        )
    }
        .toList<MessageAccountWithChildId>()
        .groupBy { it.childId }
        .mapValues { (_, accounts) ->
            val newMessage =
                accounts
                    .filter { !it.replyOnly }
                    .map {
                        MessageAccountWithPresence(
                            account =
                                MessageAccount(
                                    id = it.id,
                                    name = it.name,
                                    type = it.type,
                                    personId = it.personId,
                                ),
                            outOfOffice = it.oooPeriod,
                        )
                    }
            val reply = accounts.map {
                MessageAccountWithPresence(
                    account =
                        MessageAccount(
                            id = it.id,
                            name = it.name,
                            type = it.type,
                            personId = it.personId,
                        ),
                    outOfOffice = it.oooPeriod,
                )
            }
            MessageAccountAccess(newMessage.toSet(), reply.toSet())
        }
        .filterValues { accounts ->
            (accounts.newMessage + accounts.reply).any {
                it.account.type.isPrimaryRecipientForCitizenMessage()
            }
        }
}

data class PagedSentMessages(val data: List<SentMessage>, val total: Int, val pages: Int)

fun Database.Read.getMessagesSentByAccount(
    accountId: MessageAccountId,
    pageSize: Int,
    page: Int,
    accountAccessLimit: AccountAccessLimit = AccountAccessLimit.NoFurtherLimit,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): PagedSentMessages {
    val accountAccessPredicate =
        if (accountAccessLimit is AccountAccessLimit.AvailableFrom)
            Predicate { where("$it.sent_at >= ${bind(accountAccessLimit.date)}") }
        else Predicate.alwaysTrue()

    return createQuery {
            sql(
                """
WITH pageable_messages AS (
    SELECT
        m.content_id,
        COALESCE(m.sent_at, m.created) AS sent_at,  -- use the created timestamp until the asyncjob marks the message as sent
        m.recipient_names,
        t.title,
        t.message_type,
        t.urgent,
        t.sensitive,
        bool_or(m.content_deleted_at IS NOT NULL) AS is_content_deleted,
        first_msg.content_deleted_at AS first_message_content_deleted_at,
        max(m.content_deleted_at) AS content_deleted_at,
        COUNT(*) OVER () AS count
    FROM message m
    JOIN message_thread t ON m.thread_id = t.id
    LEFT JOIN LATERAL (
        SELECT m2.content_deleted_at
        FROM message m2
        WHERE m2.thread_id = t.id
        ORDER BY m2.sent_at, m2.created
        LIMIT 1
    ) first_msg ON TRUE
    WHERE sender_id = ${bind(accountId)} AND
        ${predicate(accountAccessPredicate.forTable("m"))}
    GROUP BY m.content_id, m.sent_at, m.created, m.recipient_names, t.title, t.message_type, t.urgent, t.sensitive, first_msg.content_deleted_at
    ORDER BY sent_at DESC
    LIMIT ${bind(pageSize)} OFFSET ${bind((page - 1) * pageSize)}
)
SELECT
    msg.count,
    msg.content_id,
    msg.sent_at,
    msg.recipient_names,
    CASE
        WHEN msg.first_message_content_deleted_at IS NOT NULL
        THEN ${bind(deletedMessageTitle)}
        ELSE msg.title
    END AS thread_title,
    msg.first_message_content_deleted_at,
    msg.message_type AS type,
    msg.urgent,
    msg.sensitive,
    msg.content_deleted_at,
    CASE
        WHEN msg.is_content_deleted THEN ${bind(deletedMessageBody)}
        ELSE mc.content
    END AS content,
    CASE
        WHEN msg.is_content_deleted THEN '[]'::jsonb
        ELSE coalesce(mc.content_annotations, '[]'::jsonb)
    END AS content_annotations,
    CASE
        WHEN msg.is_content_deleted THEN '[]'::jsonb
        ELSE (SELECT coalesce(jsonb_agg(jsonb_build_object(
               'id', att.id,
               'name', att.name,
               'contentType', att.content_type
            )), '[]'::jsonb)
            FROM attachment att WHERE att.message_content_id = msg.content_id
        )
    END AS attachments
FROM pageable_messages msg
JOIN message_content mc ON msg.content_id = mc.id
GROUP BY msg.count, msg.content_id, msg.sent_at, msg.recipient_names, mc.content, mc.content_annotations, msg.message_type, msg.urgent, msg.sensitive, msg.title, msg.is_content_deleted, msg.first_message_content_deleted_at, msg.content_deleted_at
ORDER BY msg.sent_at DESC
""",
            )
        }
        .mapToPaged(::PagedSentMessages, pageSize)
}

data class ThreadWithParticipants(
    val id: MessageThreadId,
    val type: MessageType,
    val isCopy: Boolean,
    val sensitive: Boolean,
    val senders: Set<MessageAccountId>,
    val recipients: Set<MessageAccountId>,
    val applicationId: ApplicationId?,
    val applicationStatus: ApplicationStatus?,
    val children: Set<ChildId>,
)

fun Database.Read.getThreadWithParticipants(threadId: MessageThreadId): ThreadWithParticipants? {
    return createQuery {
        sql(
            """
SELECT
    t.id,
    t.message_type AS type,
    t.is_copy,
    t.sensitive,
    t.application_id,
    a.status AS application_status,
    (SELECT array_agg(m.sender_id)) as senders,
    (SELECT array_agg(rec.recipient_id)) as recipients,
    (SELECT coalesce(array_agg(mtc.child_id) FILTER (WHERE mtc.child_id IS NOT NULL), '{}')) as children
    FROM message_thread t
    JOIN message m ON m.thread_id = t.id
    JOIN message_recipients rec ON rec.message_id = m.id
    LEFT JOIN message_thread_children mtc ON mtc.thread_id = t.id
    LEFT JOIN application a ON t.application_id = a.id
    WHERE t.id = ${bind(threadId)}
    GROUP BY t.id, t.message_type, t.sensitive, a.status
""",
        )
    }
        .exactlyOneOrNull<ThreadWithParticipants>()
}

fun Database.Read.getMessageThread(
    accountId: MessageAccountId,
    threadId: MessageThreadId,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): MessageThread {
    val thread =
        createQuery {
            sql(
                """
SELECT
    t.id,
    CASE
        WHEN first_msg.content_deleted_at IS NOT NULL
        THEN ${bind(deletedMessageTitle)}
        ELSE t.title
    END AS title,
    t.message_type AS type,
    t.urgent,
    t.sensitive,
    t.is_copy,
    coalesce((
         SELECT jsonb_agg(jsonb_build_object(
             'childId', mtc.child_id,
             'firstName', p.first_name,
             'lastName', p.last_name,
             'preferredName', p.preferred_name
         ))
         FROM message_thread_children mtc
         JOIN person p ON p.id = mtc.child_id
         WHERE mtc.thread_id = t.id
     ), '[]'::jsonb) AS children
FROM message_thread t
JOIN message_thread_participant tp on t.id = tp.thread_id
LEFT JOIN LATERAL (
    SELECT m.sender_id, m.content_deleted_at
    FROM message m
    WHERE m.thread_id = t.id
    ORDER BY m.sent_at, m.created
    LIMIT 1
) first_msg ON TRUE
WHERE t.id = ${bind(threadId)} AND tp.participant_id = ${bind(accountId)}
  AND EXISTS (SELECT 1 FROM message m WHERE m.thread_id = t.id AND (m.sender_id = ${bind(accountId)} OR m.sent_at IS NOT NULL))
""",
            )
        }
            .exactlyOneOrNull<ReceivedThread>() ?: throw NotFound()

    val messagesByThread =
        getThreadMessages(
            accountId,
            listOf(thread.id),
            municipalAccountName,
            serviceWorkerAccountName,
            financeAccountName,
            deletedMessageBody = deletedMessageBody,
        )
    return combineThreadsAndMessages(
            accountId,
            PagedReceivedThreads(listOf(thread), 1, 1),
            messagesByThread,
        )
        .data
        .firstOrNull() ?: throw NotFound("Thread $threadId not found")
}

fun Database.Read.getMessageThreadByApplicationId(
    accountId: MessageAccountId,
    applicationId: ApplicationId,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
    deletedMessageBody: String,
    deletedMessageTitle: String,
): MessageThread? {
    val thread = createQuery {
        sql(
            """
SELECT
    t.id,
    CASE
        WHEN first_msg.content_deleted_at IS NOT NULL
        THEN ${bind(deletedMessageTitle)}
        ELSE t.title
    END AS title,
    t.message_type AS type,
    t.urgent,
    t.sensitive,
    t.is_copy,
    coalesce((
         SELECT jsonb_agg(jsonb_build_object(
             'childId', mtc.child_id,
             'firstName', p.first_name,
             'lastName', p.last_name,
             'preferredName', p.preferred_name
         ))
         FROM message_thread_children mtc
         JOIN person p ON p.id = mtc.child_id
         WHERE mtc.thread_id = t.id
     ), '[]'::jsonb) AS children
FROM message_thread t
LEFT JOIN LATERAL (
    SELECT m.sender_id, m.content_deleted_at
    FROM message m
    WHERE m.thread_id = t.id
    ORDER BY m.sent_at, m.created
    LIMIT 1
) first_msg ON TRUE
WHERE t.application_id = ${bind(applicationId)}
  AND EXISTS (SELECT 1 FROM message m WHERE m.thread_id = t.id AND (m.sender_id = ${bind(accountId)} OR m.sent_at IS NOT NULL))
GROUP BY t.id, first_msg.sender_id, first_msg.content_deleted_at
LIMIT 1
        """,
        )
    }
        .exactlyOneOrNull<ReceivedThread>()

    if (thread != null) {
        val messagesByThread =
            getThreadMessages(
                accountId,
                listOf(thread.id),
                municipalAccountName,
                serviceWorkerAccountName,
                financeAccountName,
                deletedMessageBody = deletedMessageBody,
            )
        return combineThreadsAndMessages(
                accountId,
                PagedReceivedThreads(listOf(thread), 1, 1),
                messagesByThread,
            )
            .data
            .firstOrNull()
    }
    return null
}

/**
 * Group placements and backup cares with a group that start after [today], as rows of `child_id`,
 * `unit_id`, `group_id`, `placement_type` and `start_date`. A row is left out when a group
 * placement or backup care of the child in the same group starts before it and ends on or after
 * [today], because then the child is not new in the group.
 *
 * [groupIds] is a subquery of group ids that limits the rows to those groups, or null for all
 * groups.
 */
private fun startingPlacements(today: LocalDate, groupIds: QuerySql?) = QuerySql {
    // Why = ANY(ARRAY(...)), not IN (...) or a join:
    // - Documented: the subquery runs once, and = ANY can be an index condition.
    // - Observed: used in both UNION parts; IN or a join read every starting placement first.
    val inGroups =
        groupIds?.let { PredicateSql { where("sp.group_id = ANY(ARRAY(${subquery(it)}))") } }
            ?: PredicateSql.alwaysTrue()
    sql(
        """
SELECT sp.child_id, sp.unit_id, sp.group_id, sp.placement_type, sp.start_date
FROM (
    SELECT p.child_id, p.unit_id, dgp.daycare_group_id AS group_id, p.type AS placement_type, dgp.start_date
    FROM daycare_group_placement dgp
    JOIN placement p ON p.id = dgp.daycare_placement_id
    WHERE dgp.start_date > ${bind(today)}

    UNION ALL

    SELECT bc.child_id, bc.unit_id, bc.group_id, p.type AS placement_type, bc.start_date
    FROM backup_care bc
    JOIN placement p ON p.child_id = bc.child_id AND daterange(p.start_date, p.end_date, '[]') @> bc.start_date
    WHERE bc.start_date > ${bind(today)} AND bc.group_id IS NOT NULL
) sp
WHERE
    ${predicate(inGroups)} AND
    NOT EXISTS (
        SELECT
        FROM daycare_group_placement earlier_dgp
        JOIN placement earlier_p ON earlier_p.id = earlier_dgp.daycare_placement_id
        WHERE
            earlier_p.child_id = sp.child_id AND
            earlier_dgp.daycare_group_id = sp.group_id AND
            earlier_dgp.start_date < sp.start_date AND
            earlier_dgp.end_date >= ${bind(today)}
    ) AND
    NOT EXISTS (
        SELECT
        FROM backup_care earlier_bc
        WHERE
            earlier_bc.child_id = sp.child_id AND
            earlier_bc.group_id = sp.group_id AND
            earlier_bc.start_date < sp.start_date AND
            earlier_bc.end_date >= ${bind(today)}
    )
""",
    )
}

fun Database.Read.getSelectableRecipients(
    idFilter: AccessControlFilter<MessageAccountId>,
    today: LocalDate,
): List<SelectableRecipientsResponse> {
    data class GroupAccountRecipientRow(
        val accountId: MessageAccountId,
        override val groupId: GroupId,
        override val groupName: String,
        override val childId: ChildId,
        override val firstName: String,
        override val lastName: String,
        override val startDate: LocalDate?,
    ) : SelectableRecipientRow

    val groupRecipients = createQuery {
        sql(
            """
WITH group_accounts AS (
    SELECT a.id, a.daycare_group_id AS group_id, dg.name AS group_name
    FROM message_account a
    JOIN daycare_group dg ON a.daycare_group_id = dg.id
    JOIN daycare d ON dg.daycare_id = d.id
    WHERE
        ${predicate(idFilter.forTable("a"))} AND
        'MESSAGING' = ANY(d.enabled_pilot_features)
), children AS (
    -- normal placements
    SELECT a.id AS account_id, p.child_id, a.group_id, a.group_name, NULL::date AS start_date
    FROM group_accounts a
    JOIN daycare_group_placement dgp ON dgp.daycare_group_id = a.group_id
    JOIN placement p ON p.id = dgp.daycare_placement_id
    WHERE
        daterange(p.start_date, p.end_date, '[]') @> ${bind(today)} AND
        daterange(dgp.start_date, dgp.end_date, '[]') @> ${bind(today)}

    UNION ALL

    -- backup placements
    SELECT a.id AS account_id, bc.child_id, a.group_id, a.group_name, NULL::date AS start_date
    FROM group_accounts a
    JOIN backup_care bc ON bc.group_id = a.group_id
    WHERE daterange(bc.start_date, bc.end_date, '[]') @> ${bind(today)}

    UNION ALL

    -- starting children
    SELECT a.id AS account_id, sp.child_id, a.group_id, a.group_name, sp.start_date
    FROM group_accounts a
    JOIN (${subquery(startingPlacements(today, QuerySql { sql("SELECT group_id FROM group_accounts") }))}) sp ON sp.group_id = a.group_id
)
SELECT DISTINCT
    c.account_id,
    c.group_id,
    c.group_name,
    c.child_id,
    c.start_date,
    p.first_name,
    p.last_name
FROM children c
JOIN person p ON c.child_id = p.id
WHERE EXISTS (
    SELECT 1
    FROM guardian g
    WHERE g.child_id = c.child_id)
OR EXISTS (
    SELECT 1
    FROM foster_parent fp
    WHERE fp.child_id = c.child_id AND fp.valid_during @> ${bind(today)}
)
ORDER BY c.group_name
""",
        )
    }
        .toList<GroupAccountRecipientRow>()
        .groupBy { it.accountId }
        .map { (groupKey, recipients) ->
            SelectableRecipientsResponse(
                accountId = groupKey,
                receivers =
                    recipients
                        .groupBy { it.startDate != null }
                        .flatMap { (hasStarters, groups) ->
                            getRecipientGroups(hasStarters, groups)
                        },
            )
        }

    data class UnitAccountRecipientRow(
        val accountId: MessageAccountId,
        val unitId: DaycareId,
        val unitName: String,
        override val groupId: GroupId,
        override val groupName: String,
        override val childId: ChildId,
        override val firstName: String,
        override val lastName: String,
        override val startDate: LocalDate?,
    ) : SelectableRecipientRow

    val personalRecipients = createQuery {
        sql(
            """
WITH personal_accounts AS (
    SELECT a.id, acl.daycare_id AS unit_id, d.name AS unit_name
    FROM message_account a
    JOIN daycare_acl_view acl ON acl.employee_id = a.employee_id
    JOIN daycare d ON d.id = acl.daycare_id
    WHERE
        ${predicate(idFilter.forTable("a"))} AND
        'MESSAGING' = ANY(d.enabled_pilot_features)
), children AS (
    -- normal placements
    SELECT a.id AS account_id, p.child_id, a.unit_id, a.unit_name, dgp.daycare_group_id AS group_id, g.name AS group_name, NULL::date AS start_date
    FROM personal_accounts a
    JOIN placement p ON p.unit_id = a.unit_id
    JOIN daycare_group_placement dgp ON dgp.daycare_placement_id = p.id
    JOIN daycare_group g ON g.id = dgp.daycare_group_id
    WHERE
        daterange(p.start_date, p.end_date, '[]') @> ${bind(today)} AND
        daterange(dgp.start_date, dgp.end_date, '[]') @> ${bind(today)}

    UNION ALL

    -- backup placements
    SELECT a.id AS account_id, bc.child_id, a.unit_id, a.unit_name, bc.group_id, g.name AS group_name, NULL::date AS start_date
    FROM personal_accounts a
    JOIN backup_care bc ON bc.unit_id = a.unit_id
    JOIN daycare_group g ON g.id = bc.group_id
    WHERE daterange(bc.start_date, bc.end_date, '[]') @> ${bind(today)}

    UNION ALL

    -- starting children
    SELECT a.id AS account_id, sp.child_id, a.unit_id, a.unit_name, sp.group_id, g.name AS group_name, sp.start_date
    FROM personal_accounts a
    JOIN (${subquery(startingPlacements(today, QuerySql { sql("SELECT dg.id FROM personal_accounts pa JOIN daycare_group dg ON dg.daycare_id = pa.unit_id") }))}) sp ON sp.unit_id = a.unit_id
    JOIN daycare_group g ON g.id = sp.group_id
)
SELECT DISTINCT
    c.account_id,
    c.unit_id,
    c.unit_name,
    c.group_id,
    c.group_name,
    c.child_id,
    c.start_date,
    p.first_name,
    p.last_name
FROM children c
JOIN person p ON c.child_id = p.id
WHERE EXISTS (
    SELECT 1
    FROM guardian g
    WHERE g.child_id = c.child_id)
OR EXISTS (
    SELECT 1
    FROM foster_parent fp
    WHERE fp.child_id = c.child_id AND fp.valid_during @> ${bind(today)}
)
ORDER BY c.unit_name, c.group_name
""",
        )
    }
        .toList<UnitAccountRecipientRow>()
        .groupBy { it.accountId }
        .map { (groupKey, recipients) ->
            SelectableRecipientsResponse(
                accountId = groupKey,
                receivers =
                    recipients
                        .groupBy { Triple(it.unitId, it.unitName, it.startDate != null) }
                        .map { (unit, groups) ->
                            val (unitId, unitName, hasStarters) = unit
                            SelectableRecipient.Unit(
                                id = unitId,
                                name = unitName,
                                hasStarters = hasStarters,
                                receivers = getRecipientGroups(hasStarters, groups),
                            )
                        },
            )
        }

    data class MunicipalAccountRecipientRow(
        val accountId: MessageAccountId,
        val areaId: AreaId,
        val areaName: String,
        val unitId: DaycareId,
        val unitName: String,
    )

    val municipalRecipients = createQuery {
        sql(
            """
        WITH accounts AS (
            SELECT id, type, daycare_group_id, employee_id, person_id FROM message_account
            WHERE ${predicate(idFilter.forTable("message_account"))} AND type = 'MUNICIPAL'::message_account_type
        )
        SELECT acc.id AS account_id, a.id AS area_id, a.name AS area_name, d.id AS unit_id, d.name AS unit_name
        FROM accounts acc, care_area a
        JOIN daycare d ON a.id = d.care_area_id
        WHERE
            daterange(d.opening_date, d.closing_date, '[]') @> ${bind(today)} AND
            'MESSAGING' = ANY(d.enabled_pilot_features)
        ORDER BY area_name
        """,
        )
    }
        .toList<MunicipalAccountRecipientRow>()
        .groupBy { it.accountId }
        .map { (accountId, recipients) ->
            val accountRecipients =
                recipients
                    .groupBy { it.areaId to it.areaName }
                    .map { (area, units) ->
                        val (areaId, areaName) = area
                        SelectableRecipient.Area(
                            id = areaId,
                            name = areaName,
                            receivers =
                                units.map { unit ->
                                    SelectableRecipient.UnitInArea(
                                        id = unit.unitId,
                                        name = unit.unitName,
                                    )
                                },
                        )
                    }
            SelectableRecipientsResponse(accountId = accountId, receivers = accountRecipients)
        }

    return groupRecipients + personalRecipients + municipalRecipients
}

private interface SelectableRecipientRow {
    val groupId: GroupId
    val groupName: String
    val childId: ChildId
    val firstName: String
    val lastName: String
    val startDate: LocalDate?
}

private fun getRecipientGroups(
    hasStarters: Boolean,
    recipients: List<SelectableRecipientRow>,
): List<SelectableRecipient.Group> =
    recipients
        .groupBy { it.groupId to it.groupName }
        .map { (group, children) ->
            val (groupId, groupName) = group
            SelectableRecipient.Group(
                id = groupId,
                name = groupName,
                hasStarters = hasStarters,
                receivers =
                    children.map {
                        SelectableRecipient.Child(
                            id = it.childId,
                            name = formatName(it.firstName, it.lastName, true),
                            startDate = it.startDate,
                        )
                    },
            )
        }

private fun Iterable<MessageRecipient>.areaIds() =
    filterIsInstance<MessageRecipient.Area>().map { it.id }

private fun Iterable<MessageRecipient>.unitIds() =
    filterIsInstance<MessageRecipient.Unit>().map { it.id }

private fun Iterable<MessageRecipient>.groupIds() =
    filterIsInstance<MessageRecipient.Group>().map { it.id }

private fun Iterable<MessageRecipient>.childIds() =
    filterIsInstance<MessageRecipient.Child>().map { it.id }

private fun Iterable<MessageRecipient>.citizenIds() =
    filterIsInstance<MessageRecipient.Citizen>().map { it.id }

data class SenderAccount(
    val id: MessageAccountId,
    val type: AccountType,
    val daycareGroupId: GroupId?,
    val employeeId: EmployeeId?,
)

fun Database.Read.getSenderAccount(accountId: MessageAccountId): SenderAccount {
    return createQuery {
        sql(
            "SELECT id, type, daycare_group_id, employee_id FROM message_account WHERE id = ${bind(accountId)}",
        )
    }
        .mapTo<SenderAccount>()
        .exactlyOne()
}

fun Database.Read.getMessageAccountsForRecipients(
    senderAccount: SenderAccount,
    recipients: Set<MessageRecipient>,
    filters: MessageController.PostMessageFilters?,
    date: LocalDate,
): Set<Pair<MessageAccountId, ChildId?>> {
    val (starterRecipients, currentRecipients) = recipients.partition { it.isStarter() }

    if (
        senderAccount.type == AccountType.SERVICE_WORKER ||
            senderAccount.type == AccountType.FINANCE
    ) {
        return createQuery {
            sql(
                """
                    SELECT acc.id AS account_id
                    FROM person p
                    JOIN message_account acc ON p.id = acc.person_id
                    WHERE p.id = ANY(${bind(currentRecipients.citizenIds())})
                    """,
            )
        }
            .toSet { column<MessageAccountId>("account_id") to null }
    }

    fun recipientsPredicate(recipients: List<MessageRecipient>) =
        PredicateSql.anyNotNull(
            recipients
                .areaIds()
                .takeIf { it.isNotEmpty() }
                ?.let { PredicateSql { where("d.care_area_id = ANY(${bind(it)})") } },
            recipients
                .unitIds()
                .takeIf { it.isNotEmpty() }
                ?.let { PredicateSql { where("pl.unit_id = ANY(${bind(it)})") } },
            recipients
                .groupIds()
                .takeIf { it.isNotEmpty() }
                ?.let { PredicateSql { where("pl.group_id = ANY(${bind(it)})") } },
            recipients
                .childIds()
                .takeIf { it.isNotEmpty() }
                ?.let { PredicateSql { where("pl.child_id = ANY(${bind(it)})") } },
        )

    val currentRecipientsPredicate = recipientsPredicate(currentRecipients)
    val starterRecipientsPredicate = recipientsPredicate(starterRecipients)

    val yearOfBirthFilter =
        if (filters?.yearsOfBirth?.isNotEmpty() == true) {
            PredicateSql {
                where("date_part('year', p.date_of_birth) = ANY(${bind(filters.yearsOfBirth)})")
            }
        } else null

    val filterByShiftCare = filters?.shiftCare == true || filters?.intermittentShiftCare == true
    val shiftCareJoin = QuerySql {
        sql(
            """LEFT JOIN service_need sn ON sn.placement_id = pl.placement_id AND daterange(sn.start_date, sn.end_date, '[]') @> ${bind(date)}""",
        )
    }
        .takeIf { filterByShiftCare }
    val shiftCareFilter =
        if (filters?.shiftCare == true && filters.intermittentShiftCare) {
            PredicateSql { where("sn.shift_care = ANY('{FULL,INTERMITTENT}'::shift_care_type[])") }
        } else if (filters?.shiftCare == true) {
            PredicateSql { where("sn.shift_care = 'FULL'::shift_care_type") }
        } else if (filters?.intermittentShiftCare == true) {
            PredicateSql { where("sn.shift_care = 'INTERMITTENT'::shift_care_type") }
        } else null
    val familyDaycareFilter =
        if (filters?.familyDaycare == true) {
            PredicateSql { where("d.type && '{FAMILY,GROUP_FAMILY}'::care_types[]") }
        } else null

    val currentFilterPredicates =
        PredicateSql.allNotNull(yearOfBirthFilter, shiftCareFilter, familyDaycareFilter)
    val starterFilterPredicates = PredicateSql.allNotNull(yearOfBirthFilter, familyDaycareFilter)

    val placementTypePredicate =
        if (filters?.placementTypes?.isNotEmpty() == true) {
            val placementTypesInCategory =
                PlacementType.fromMessagingCategories(filters.placementTypes)
            PredicateSql { where("pl.placement_type = ANY(${bind(placementTypesInCategory)})") }
        } else PredicateSql.alwaysTrue()

    fun senderPredicate(personalAccountAccess: PredicateSql) =
        when (senderAccount.type) {
            AccountType.MUNICIPAL -> {
                PredicateSql.alwaysTrue()
            }

            AccountType.GROUP -> {
                PredicateSql { where("pl.group_id = ${bind(senderAccount.daycareGroupId)}") }
            }

            AccountType.PERSONAL -> {
                PredicateSql.all(
                    PredicateSql { where("pl.group_id IS NOT NULL") },
                    personalAccountAccess,
                )
            }

            else -> {
                PredicateSql.alwaysFalse()
            }
        }

    val currentSenderPredicate =
        senderPredicate(
            PredicateSql {
                where(
                    """
                    EXISTS (
                        SELECT FROM employee_child_daycare_acl(${bind(date)}) acl
                        WHERE acl.child_id = pl.child_id AND acl.employee_id = ${bind(senderAccount.employeeId)}
                    )
                    """,
                )
            },
        )

    val starterSenderPredicate =
        senderPredicate(
            PredicateSql {
                where(
                    """
                    EXISTS (
                        SELECT FROM daycare_acl acl
                        WHERE acl.daycare_id = pl.unit_id AND acl.employee_id = ${bind(senderAccount.employeeId)}
                    )
                    """,
                )
            },
        )

    // The sender predicate allows only these groups. Passing them to startingPlacements lets it
    // read the starting placements through the group indexes, which the recipient predicates
    // cannot do when they mix units, groups and children.
    val senderGroupIds =
        when (senderAccount.type) {
            AccountType.GROUP -> {
                QuerySql { sql("SELECT ${bind(senderAccount.daycareGroupId)}") }
            }

            AccountType.PERSONAL -> {
                QuerySql {
                    sql(
                        """
SELECT dg.id
FROM daycare_acl acl
JOIN daycare_group dg ON dg.daycare_id = acl.daycare_id
WHERE acl.employee_id = ${bind(senderAccount.employeeId)}
""",
                    )
                }
            }

            else -> {
                null
            }
        }

    return createQuery {
        sql(
            """
WITH current_children AS (
    SELECT DISTINCT pl.child_id
    FROM realized_placement_all(${bind(date)}) pl
    JOIN daycare d ON pl.unit_id = d.id
    LEFT JOIN person p ON p.id = pl.child_id
    ${subqueryNotNull(shiftCareJoin)}
    WHERE
        ${predicate(currentRecipientsPredicate)} AND
        ${predicate(currentFilterPredicates)} AND
        ${predicate(placementTypePredicate)} AND
        ${predicate(currentSenderPredicate)} AND
        'MESSAGING' = ANY(d.enabled_pilot_features)
), starting_placements AS (
    ${subquery(startingPlacements(date, senderGroupIds))}
), starting_children AS (
    SELECT DISTINCT pl.child_id
    FROM starting_placements pl
    JOIN daycare d ON pl.unit_id = d.id
    LEFT JOIN person p ON p.id = pl.child_id
    WHERE
        ${predicate(starterRecipientsPredicate)} AND
        ${predicate(starterFilterPredicates)} AND
        ${predicate(placementTypePredicate)} AND
        ${predicate(starterSenderPredicate)} AND
        'MESSAGING' = ANY(d.enabled_pilot_features)
), children AS (
    SELECT child_id FROM current_children
    UNION ALL
    SELECT child_id FROM starting_children
)
SELECT acc.id AS account_id, c.child_id
FROM children c
JOIN guardian g ON g.child_id = c.child_id
JOIN message_account acc ON g.guardian_id = acc.person_id

UNION ALL

SELECT acc.id AS account_id, c.child_id
FROM children c
JOIN foster_parent fp ON fp.child_id = c.child_id AND fp.valid_during @> ${bind(date)}
JOIN message_account acc ON fp.parent_id = acc.person_id
""",
        )
    }
        .toSet { column<MessageAccountId>("account_id") to column<ChildId?>("child_id") }
}

fun Database.Transaction.markEmailNotificationAsSent(
    id: MessageRecipientId,
    timestamp: HelsinkiDateTime,
) {
    createUpdate {
        sql(
            """
UPDATE message_recipients
SET email_notification_sent_at = ${bind(timestamp)}
WHERE id = ${bind(id)}
""",
        )
    }
        .execute()
}

fun Database.Read.getStaffCopyRecipients(
    senderId: MessageAccountId,
    recipients: Set<MessageRecipient>,
    date: LocalDate,
): Set<MessageAccountId> {
    val areaIds = recipients.areaIds()
    val unitIds = recipients.unitIds()
    val groupIds = recipients.groupIds()
    if (areaIds.isEmpty() && unitIds.isEmpty() && groupIds.isEmpty()) return emptySet()

    return createQuery {
        sql(
            """
WITH groups AS (
    SELECT u.id AS unit_id, g.id AS group_id
    FROM daycare u
    JOIN daycare_group g ON u.id = g.daycare_id
    JOIN LATERAL (
        SELECT ma.employee_id, ma.type
        FROM message_account ma
        WHERE ma.id = ${bind(senderId)}
    ) sender ON TRUE
    WHERE (u.care_area_id = ANY(${bind(areaIds)}) OR u.id = ANY(${bind(unitIds)}) OR g.id = ANY(${bind(groupIds)}))
      AND (sender.type = 'MUNICIPAL' OR EXISTS(
        SELECT FROM daycare_acl acl
        WHERE acl.daycare_id = u.id AND sender.employee_id = acl.employee_id
      ))
      AND daterange(u.opening_date, u.closing_date, '[]') @> ${bind(date)}
      AND daterange(g.start_date, g.end_date, '[]') @> ${bind(date)}
), units AS (
    SELECT DISTINCT unit_id
    FROM groups
), recipients AS (
    -- group accounts
    SELECT recipient_acc.id
    FROM groups g
    JOIN message_account recipient_acc ON recipient_acc.daycare_group_id = g.group_id

    UNION ALL

    -- unit supervisor and special education teacher accounts
    SELECT recipient_acc.id
    FROM units u
    JOIN daycare_acl unit_employee ON unit_employee.daycare_id = u.unit_id
      AND unit_employee.role = ANY('{UNIT_SUPERVISOR,SPECIAL_EDUCATION_TEACHER}'::user_role[])
    JOIN message_account recipient_acc ON recipient_acc.employee_id = unit_employee.employee_id
)
SELECT id
FROM recipients
WHERE id <> ${bind(senderId)}
""",
        )
    }
        .toSet<MessageAccountId>()
}

fun Database.Read.getArchiveFolderId(accountId: MessageAccountId): MessageThreadFolderId? =
    createQuery {
        sql(
            "SELECT id FROM message_thread_folder WHERE owner_id = ${bind(accountId)} AND name = 'ARCHIVE'",
        )
    }
    .exactlyOneOrNull<MessageThreadFolderId>()

fun Database.Read.unreadMessageForRecipientExists(
    messageId: MessageId,
    recipientId: MessageAccountId,
): Boolean {
    return createQuery {
        sql(
            """
SELECT EXISTS (
    SELECT 1
    FROM message_recipients mr
    JOIN message m ON m.id = mr.message_id
    WHERE mr.message_id = ${bind(messageId)}
      AND mr.recipient_id = ${bind(recipientId)}
      AND mr.read_at IS NULL
      AND m.content_deleted_at IS NULL
)
""",
        )
    }
        .exactlyOne<Boolean>()
}

fun Database.Read.getMessageThreadStub(id: MessageThreadId): MessageThreadStub = createQuery {
    sql(
        """
SELECT id, message_type AS type, title, urgent, sensitive, is_copy
FROM message_thread
WHERE id = ${bind(id)}
    """,
    )
}
    .exactlyOne<MessageThreadStub>()

fun Database.Read.lockMessageContentForUpdate(id: MessageContentId) {
    val _ = createQuery {
        sql("SELECT 1 FROM message_content WHERE id = ${bind(id)} FOR UPDATE ")
    }
        .exactlyOneOrNull<Int>()
}

// has a child in shift care during next two weeks
fun Database.Read.messageAttachmentsAllowedForCitizen(
    personId: PersonId,
    today: LocalDate,
): Boolean {
    val childIds = getCitizenChildren(today, personId).map { it.id }.toSet()
    val nearFuture = FiniteDateRange(today, today.plusWeeks(2))
    return createQuery {
        sql(
            """
        SELECT EXISTS(
            SELECT FROM service_need sn
            JOIN placement pl ON sn.placement_id = pl.id
            WHERE pl.child_id = ANY(${bind(childIds)})
                AND daterange(sn.start_date, sn.end_date, '[]') && ${bind(nearFuture)}
                AND sn.shift_care IN ('FULL', 'INTERMITTENT')
        )
    """,
        )
    }
        .exactlyOne()
}

data class MessageDeletionTarget(
    val contentId: MessageContentId,
    val senderId: MessageAccountId,
    val senderAccountType: AccountType,
    val sentAt: HelsinkiDateTime,
)

fun Database.Read.getMessageDeletionTarget(contentId: MessageContentId): MessageDeletionTarget? =
    createQuery {
        sql(
            """
                SELECT
                    m.content_id,
                    m.sender_id,
                    sender.type AS sender_account_type,
                    coalesce(m.sent_at, m.created) AS sent_at
                FROM message m
                JOIN message_account sender ON sender.id = m.sender_id
                WHERE m.content_id = ${bind(contentId)}
                LIMIT 1
            """,
        )
    }
    .exactlyOneOrNull()

fun Database.Read.fetchDeletedMessageContent(
    accountId: MessageAccountId,
    contentId: MessageContentId,
): DeletedMessageContent? = createQuery {
    sql(
        """
                SELECT
                    mc.content,
                    coalesce(mc.content_annotations, '[]'::jsonb) AS content_annotations,
                    coalesce(
                        jsonb_agg(
                            jsonb_build_object('id', att.id, 'name', att.name, 'contentType', att.content_type)
                            ORDER BY att.id
                        ) FILTER (WHERE att.id IS NOT NULL),
                        '[]'::jsonb
                    ) AS attachments,
                    (
                        SELECT t.title
                        FROM message m
                        JOIN message_thread t ON t.id = m.thread_id
                        WHERE m.content_id = mc.id
                          AND m.sender_id = ${bind(accountId)}
                          AND m.content_deleted_at IS NOT NULL
                          AND m.id = (
                              SELECT m2.id FROM message m2
                              WHERE m2.thread_id = m.thread_id
                              ORDER BY m2.sent_at, m2.created
                              LIMIT 1
                          )
                        LIMIT 1
                    ) AS title
                FROM message_content mc
                LEFT JOIN attachment att ON att.message_content_id = mc.id
                WHERE mc.id = ${bind(contentId)}
                  AND EXISTS (
                      SELECT 1 FROM message m
                      WHERE m.content_id = mc.id
                        AND m.sender_id = ${bind(accountId)}
                        AND m.content_deleted_at IS NOT NULL
                  )
                GROUP BY mc.id, mc.content
            """,
    )
}
    .exactlyOneOrNull()

data class MessageContentDeletionInfo(val senderId: MessageAccountId, val isContentDeleted: Boolean)

fun Database.Read.getMessageContentDeletionInfo(
    messageContentId: MessageContentId,
): MessageContentDeletionInfo? = createQuery {
    sql(
        """
                SELECT m.sender_id, bool_or(m.content_deleted_at IS NOT NULL) AS is_content_deleted
                FROM message m
                WHERE m.content_id = ${bind(messageContentId)}
                GROUP BY m.sender_id
            """,
    )
}
    .exactlyOneOrNull()

data class MessageDeletionSummary(
    val sentAt: HelsinkiDateTime,
    val deletedAt: HelsinkiDateTime,
    val recipientCount: Int,
    val deleterName: String,
    val deleterEmail: String?,
    val senderAccountName: String,
    val senderAccountType: AccountType,
)

fun Database.Read.getMessageDeletionSummary(
    contentId: MessageContentId,
    municipalAccountName: String,
    serviceWorkerAccountName: String,
    financeAccountName: String,
): MessageDeletionSummary = createQuery {
    sql(
        """
                SELECT
                    coalesce(m.sent_at, m.created) AS sent_at,
                    m.content_deleted_at AS deleted_at,
                    (
                        SELECT count(*)
                        FROM message_recipients mr
                        JOIN message copy ON copy.id = mr.message_id
                        WHERE copy.content_id = m.content_id
                    ) AS recipient_count,
                    e.first_name || ' ' || e.last_name AS deleter_name,
                    e.email AS deleter_email,
                    CASE sender.type
                        WHEN 'MUNICIPAL' THEN ${bind(municipalAccountName)}
                        WHEN 'SERVICE_WORKER' THEN ${bind(serviceWorkerAccountName)}
                        WHEN 'FINANCE' THEN ${bind(financeAccountName)}
                        ELSE sender.name
                    END AS sender_account_name,
                    sender.type AS sender_account_type
                FROM message m
                JOIN employee e ON e.id = m.content_deleted_by_employee_id
                JOIN message_account_view sender ON sender.id = m.sender_id
                WHERE m.content_id = ${bind(contentId)}
                LIMIT 1
            """,
    )
}
    .exactlyOne()

fun Database.Read.getContentRecipientCount(contentId: MessageContentId): Int = createQuery {
    sql(
        """
                SELECT count(*)
                FROM message_recipients mr
                JOIN message copy ON copy.id = mr.message_id
                WHERE copy.content_id = ${bind(contentId)}
            """,
    )
}
    .exactlyOne()

fun Database.Read.getUnitSupervisorEmailsForContent(contentId: MessageContentId): Set<String> =
    createQuery {
        sql(
            """
                WITH content AS (
                    SELECT
                        m.content_id,
                        m.sender_id,
                        m.content_deleted_by_employee_id,
                        coalesce(m.sent_at, m.created) AS sent_at
                    FROM message m
                    WHERE m.content_id = ${bind(contentId)}
                    LIMIT 1
                ), message_units AS (
                    SELECT dg.daycare_id AS unit_id
                    FROM content c
                    JOIN message_account sender ON sender.id = c.sender_id AND sender.type = 'GROUP'
                    JOIN daycare_group dg ON dg.id = sender.daycare_group_id

                    UNION

                    SELECT pl.unit_id
                    FROM content c
                    JOIN message_account sender ON sender.id = c.sender_id AND sender.type = 'PERSONAL'
                    JOIN message copy ON copy.content_id = c.content_id
                    JOIN message_thread_children mtc ON mtc.thread_id = copy.thread_id
                    JOIN placement pl ON pl.child_id = mtc.child_id
                        AND daterange(pl.start_date, pl.end_date, '[]') @> c.sent_at::date
                )
                SELECT DISTINCT e.email
                FROM content c
                JOIN message_units mu ON true
                JOIN daycare_acl acl ON acl.daycare_id = mu.unit_id AND acl.role = 'UNIT_SUPERVISOR'
                JOIN employee e ON e.id = acl.employee_id
                WHERE e.email IS NOT NULL
                  AND e.active
                  AND e.id IS DISTINCT FROM c.content_deleted_by_employee_id
            """,
        )
    }
    .toSet()

fun Database.Read.getAdminEmailsForContent(contentId: MessageContentId): Set<String> = createQuery {
    sql(
        """
                SELECT e.email
                FROM employee e
                WHERE e.roles && ${bind(setOf(UserRole.ADMIN))}
                  AND e.active
                  AND e.email IS NOT NULL
                  AND e.id IS DISTINCT FROM (
                      SELECT m.content_deleted_by_employee_id
                      FROM message m
                      WHERE m.content_id = ${bind(contentId)}
                      LIMIT 1
                  )
            """,
    )
}
    .toSet()
