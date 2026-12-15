// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.EnivelEnv
import evaka.core.FullApplicationTest
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Forbidden
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.security.AccessControl
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class EnivelControllerIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired private lateinit var enivelController: EnivelController
    @Autowired private lateinit var accessControl: AccessControl
    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>

    private val clock =
        MockEvakaClock(HelsinkiDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0)))

    /** The application's own controller has no eNivel environment in tests. */
    private fun enabledController() =
        EnivelController(
            accessControl,
            asyncJobRunner,
            EnivelEnv(
                url = URI.create("http://localhost/push/v1"),
                clientCertificatePem = null,
                clientKeyPem = null,
                devSource = "test",
            ),
        )

    @Test
    fun `an admin cannot plan a push when the integration is not enabled`() {
        val admin = DevEmployee(roles = setOf(UserRole.ADMIN))
        db.transaction { tx -> tx.insert(admin) }

        assertThrows<BadRequest> {
            enivelController.planEnivelPush(dbInstance(), admin.user, clock)
        }
        assertEquals(0, plannedPushCount())
    }

    @Test
    fun `a unit supervisor may not plan a push`() {
        val area = DevCareArea()
        val unit = DevDaycare(areaId = area.id)
        val supervisor = DevEmployee()
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(unit)
            tx.insert(supervisor, unitRoles = mapOf(unit.id to UserRole.UNIT_SUPERVISOR))
        }

        assertThrows<Forbidden> {
            enabledController().planEnivelPush(dbInstance(), supervisor.user, clock)
        }
        assertEquals(0, plannedPushCount())
    }

    @Test
    fun `an admin plans the push, and asking again before it starts does not plan a second one`() {
        val admin = DevEmployee(roles = setOf(UserRole.ADMIN))
        db.transaction { tx -> tx.insert(admin) }
        val controller = enabledController()

        controller.planEnivelPush(dbInstance(), admin.user, clock)
        controller.planEnivelPush(dbInstance(), admin.user, clock)

        assertEquals(1, plannedPushCount())
    }

    private fun plannedPushCount(): Int = db.read { tx ->
        tx.createQuery {
                sql(
                    "SELECT count(*) FROM async_job WHERE type = 'PlanEnivelPush' AND completed_at IS NULL",
                )
            }
            .exactlyOne<Int>()
    }
}
