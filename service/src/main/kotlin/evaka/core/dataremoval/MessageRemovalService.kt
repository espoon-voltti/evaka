// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.dataremoval

import evaka.core.Audit
import evaka.core.AuditId
import evaka.core.MessageRemovalEnv
import evaka.core.messaging.DeletedMessageThreadBatch
import evaka.core.messaging.deleteExpiredBulletinThreads
import evaka.core.messaging.deleteExpiredFinanceThreads
import evaka.core.messaging.deleteExpiredMessageDrafts
import evaka.core.messaging.deleteExpiredRegularThreads
import evaka.core.messaging.deleteExpiredServiceWorkerThreads
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.AsyncJobType
import evaka.core.shared.async.removeUnclaimedJobs
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.Duration
import java.time.LocalDate
import org.springframework.stereotype.Service

private val logger = KotlinLogging.logger {}

private fun auditExpiredDelete(
    entity: String,
    targetId: AuditId,
    meta: Map<String, Any?> = emptyMap(),
) = Audit.DataRemovalExpiredDelete.log(targetId = targetId, meta = meta + ("entity" to entity))

@Service
class MessageRemovalService(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val messageRemovalEnv: MessageRemovalEnv,
) {
    init {
        asyncJobRunner.registerHandler(::deleteExpiredMessages)
    }

    fun planMessageRemoval(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            tx.removeUnclaimedJobs(setOf(AsyncJobType.ofPayload(AsyncJob.DeleteExpiredMessages)))
            asyncJobRunner.plan(
                tx,
                listOf(AsyncJob.DeleteExpiredMessages),
                retryCount = 1,
                runAt = clock.now(),
            )
        }
        logger.info { "Planned message removal job" }
    }

    fun deleteExpiredMessages(
        dbc: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.DeleteExpiredMessages,
    ) {
        val now = clock.now()
        val today = now.toLocalDate()
        val limit = messageRemovalEnv.limit

        if (limit == 0) {
            logger.warn { "Message removal limit is set to 0, not deleting anything" }
            return
        }

        deleteExpiredRegularThreads(
            dbc,
            now,
            placementExpireDate = today.minusYears(5),
            expiresBefore = now.minusYears(10),
            limit = limit,
        )

        deleteExpiredBulletinThreads(
            dbc,
            now,
            placementExpireDate = today.minusYears(5),
            expiresBefore = now.minusYears(5),
            limit = limit,
        )

        deleteExpiredServiceWorkerThreads(dbc, now, limit = limit)

        deleteExpiredMessageDrafts(dbc, now, expiresBefore = now.minusMonths(6), limit = limit)

        deleteExpiredFinanceThreads(
            dbc,
            now,
            placementExpireDate = today.minus(FINANCE_THREAD_PLACEMENT_PERIOD),
            expiresBefore = now.minusYears(5),
            limit = limit,
        )
    }

    fun deleteExpiredBulletinThreads(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        placementExpireDate: LocalDate,
        expiresBefore: HelsinkiDateTime,
        limit: Int,
    ) {
        logger.info { "Deleting at most $limit expired bulletin threads" }
        val deletedCount =
            deleteMessageThreads(
                dbc,
                now,
                auditMeta =
                    mapOf(
                        "expireDate" to expiresBefore.toLocalDate(),
                        "placementExpireDate" to placementExpireDate,
                    ),
            ) { tx ->
                tx.deleteExpiredBulletinThreads(placementExpireDate, expiresBefore, limit)
            }
        logger.info { "Deleted $deletedCount expired bulletin thread(s)" }
    }

    fun deleteExpiredRegularThreads(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        placementExpireDate: LocalDate,
        expiresBefore: HelsinkiDateTime,
        limit: Int,
    ) {
        logger.info { "Deleting at most $limit expired regular message threads" }
        val deletedCount =
            deleteMessageThreads(
                dbc,
                now,
                auditMeta =
                    mapOf(
                        "expireDate" to expiresBefore.toLocalDate(),
                        "placementExpireDate" to placementExpireDate,
                    ),
            ) { tx ->
                tx.deleteExpiredRegularThreads(placementExpireDate, expiresBefore, limit)
            }
        logger.info { "Deleted $deletedCount expired regular message thread(s)" }
    }

    fun deleteExpiredServiceWorkerThreads(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        limit: Int,
    ) {
        logger.info { "Deleting at most $limit expired service worker threads" }
        val deletedCount =
            deleteMessageThreads(dbc, now, auditMeta = mapOf("reason" to "APPLICATION_REMOVED")) {
                tx ->
                tx.deleteExpiredServiceWorkerThreads(limit)
            }
        logger.info { "Deleted $deletedCount expired service worker thread(s)" }
    }

    fun deleteExpiredFinanceThreads(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        placementExpireDate: LocalDate,
        expiresBefore: HelsinkiDateTime,
        limit: Int,
    ) {
        logger.info { "Deleting at most $limit expired finance threads" }
        val auditMeta =
            mapOf("expiresBefore" to expiresBefore, "placementExpireDate" to placementExpireDate)
        val deletedCount =
            deleteMessageThreads(dbc, now, auditMeta = auditMeta) { tx ->
                tx.deleteExpiredFinanceThreads(
                    financeConnectedChildren,
                    placementExpireDate,
                    expiresBefore,
                    limit,
                )
            }
        logger.info { "Deleted $deletedCount expired finance thread(s)" }
    }

    private fun deleteMessageThreads(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        auditMeta: Map<String, Any?> = emptyMap(),
        deleteBatch: (Database.Transaction) -> DeletedMessageThreadBatch,
    ): Int {
        val deleted = dbc.transaction { tx ->
            tx.setStatementTimeout(Duration.ofMinutes(10))
            val batch = deleteBatch(tx)
            asyncJobRunner.plan(
                tx = tx,
                payloads =
                    batch.contents
                        .flatMap { it.attachmentIds }
                        .map { AsyncJob.DeleteAttachment(it) },
                runAt = now,
            )
            batch
        }
        deleted.threads.forEach { thread ->
            auditExpiredDelete(
                entity = "message_thread",
                targetId = AuditId(thread.threadId),
                meta = auditMeta + ("childIds" to thread.childIds),
            )
        }
        deleted.contents.forEach { content ->
            auditExpiredDelete(
                entity = "message_content",
                targetId = AuditId(content.contentId),
                meta = auditMeta + ("attachmentIds" to content.attachmentIds),
            )
        }
        return deleted.threads.size
    }

    fun deleteExpiredMessageDrafts(
        dbc: Database.Connection,
        now: HelsinkiDateTime,
        expiresBefore: HelsinkiDateTime,
        limit: Int,
    ) {
        logger.info { "Deleting at most $limit expired message drafts" }
        val deleted = dbc.transaction { tx ->
            val drafts = tx.deleteExpiredMessageDrafts(expiresBefore, limit)
            asyncJobRunner.plan(
                tx = tx,
                payloads =
                    drafts.flatMap { it.attachmentIds }.map { AsyncJob.DeleteAttachment(it) },
                runAt = now,
            )
            drafts
        }
        logger.info { "Deleted ${deleted.size} expired message draft(s)" }
        val expireDate = expiresBefore.toLocalDate()
        deleted.forEach { draft ->
            auditExpiredDelete(
                entity = "message_draft",
                targetId = AuditId(draft.draftId),
                meta = mapOf("attachmentIds" to draft.attachmentIds, "expireDate" to expireDate),
            )
        }
    }
}
