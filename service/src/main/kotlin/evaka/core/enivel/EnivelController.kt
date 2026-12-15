// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.EnivelEnv
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.AsyncJobType
import evaka.core.shared.async.removeUnclaimedJobs
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/employee/enivel")
class EnivelController(
    private val accessControl: AccessControl,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val enivelEnv: EnivelEnv?,
) {
    @PostMapping("/push")
    fun planEnivelPush(db: Database, user: AuthenticatedUser.Employee, clock: EvakaClock) {
        db.connect { dbc ->
            dbc.read { tx ->
                accessControl.requirePermissionFor(tx, user, clock, Action.Global.PLAN_ENIVEL_PUSH)
            }
            if (enivelEnv == null) {
                throw BadRequest(
                    "eNivel integration is not enabled",
                    errorCode = "enivel-not-enabled",
                )
            }
            dbc.transaction { tx -> planEnivelPushJob(tx, clock, asyncJobRunner) }
        }
        AuditContext().log(Audit.EnivelPushPlan, clock)
    }
}

/** Plans the eNivel push to run now, in place of an earlier request that has not started yet. */
fun planEnivelPushJob(
    tx: Database.Transaction,
    clock: EvakaClock,
    asyncJobRunner: AsyncJobRunner<AsyncJob>,
) {
    tx.removeUnclaimedJobs(setOf(AsyncJobType(AsyncJob.PlanEnivelPush::class)))
    asyncJobRunner.plan(
        tx,
        listOf(AsyncJob.PlanEnivelPush()),
        retryCount = 1,
        runAt = clock.now(),
    )
}
