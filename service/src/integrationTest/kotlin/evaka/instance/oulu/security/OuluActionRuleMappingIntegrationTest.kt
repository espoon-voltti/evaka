// SPDX-FileCopyrightText: 2023-2026 City of Oulu
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.instance.oulu.security

import evaka.core.FullApplicationTest
import evaka.core.daycare.controllers.DaycareController
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.noopTracer
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import evaka.core.shared.security.actionrule.ActionRuleMapping
import evaka.core.shared.security.actionrule.DefaultActionRuleMapping
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class OuluActionRuleMappingIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    private val clock =
        MockEvakaClock(HelsinkiDateTime.of(LocalDate.of(2026, 12, 1), LocalTime.of(12, 0)))

    private val area = DevCareArea()
    private val daycare = DevDaycare(areaId = area.id)
    private val otherDaycare = DevDaycare(areaId = area.id)
    private val admin = DevEmployee(roles = setOf(UserRole.ADMIN))
    private val supervisor = DevEmployee()
    private val staffMember = DevEmployee()

    @BeforeEach
    fun beforeEach() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(otherDaycare)
            tx.insert(admin)
            tx.insert(supervisor, mapOf(daycare.id to UserRole.UNIT_SUPERVISOR))
            tx.insert(
                staffMember,
                mapOf(daycare.id to UserRole.STAFF, otherDaycare.id to UserRole.UNIT_SUPERVISOR),
            )
        }
    }

    @Test
    fun `meal order settings are readable by admin and the supervisor of the unit in Oulu`() {
        val mapping = OuluActionRuleMapping()

        assertEquals(true, canReadMealOrderSettings(mapping, admin))
        assertEquals(true, canReadMealOrderSettings(mapping, supervisor))
        // Supervisor role in another unit must not grant access to this unit
        assertEquals(false, canReadMealOrderSettings(mapping, staffMember))
    }

    @Test
    fun `meal order settings are not readable by anyone by default`() {
        val mapping = DefaultActionRuleMapping()

        assertEquals(false, canReadMealOrderSettings(mapping, admin))
        assertEquals(false, canReadMealOrderSettings(mapping, supervisor))
    }

    private fun canReadMealOrderSettings(mapping: ActionRuleMapping, employee: DevEmployee) =
        DaycareController(AccessControl(mapping, noopTracer()))
            .getDaycare(dbInstance(), employee.user, clock, daycare.id)
            .permittedActions
            .contains(Action.Unit.READ_MEAL_ORDER_SETTINGS)
}
