// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.AsyncJobType
import evaka.core.shared.async.removeUnclaimedJobs
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

private val logger = KotlinLogging.logger {}

@Service
class MutpaModificationsBatchRefreshService(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val mutpaModificationsService: MutpaModificationsService,
) {
    init {
        asyncJobRunner.registerHandler(::doMutpaModificationsRefresh)
        asyncJobRunner.registerHandler { db, clock, _: AsyncJob.DvvModificationsRefresh ->
            doMutpaModificationsRefresh(db, clock, AsyncJob.MutpaModificationsRefresh)
        }
    }

    fun doMutpaModificationsRefresh(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.MutpaModificationsRefresh,
    ) {
        val ssns = db.read { it.getPersonSsnsToUpdate() }
        logger.info { "DvvModificationsRefresh: starting to process ${ssns.size} ssns" }
        val modificationCount = mutpaModificationsService.updatePersonsFromMutpa(db, clock, ssns)
        logger.info {
            "DvvModificationsRefresh: finished processing $modificationCount DVV person modifications for ${ssns.size} ssns"
        }
    }

    fun scheduleBatch(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            tx.removeUnclaimedJobs(
                setOf(
                    AsyncJobType(AsyncJob.DvvModificationsRefresh::class),
                    AsyncJobType(AsyncJob.MutpaModificationsRefresh::class),
                ),
            )
            asyncJobRunner.plan(
                tx,
                payloads = listOf(AsyncJob.MutpaModificationsRefresh),
                runAt = clock.now(),
                retryCount = 10,
            )
        }
    }
}

private fun Database.Read.getPersonSsnsToUpdate(): List<String> = createQuery {
    sql(
        "SELECT DISTINCT(social_security_number) FROM person WHERE social_security_number IS NOT NULL",
    )
}
    .toList<String>()
