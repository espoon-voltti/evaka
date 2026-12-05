// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.backuppickup

import evaka.core.Audit
import evaka.core.AuditLogCapture
import evaka.core.FullApplicationTest
import evaka.core.shared.ChildId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.RealEvakaClock
import kotlin.test.assertEquals
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class BackupPickupIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired lateinit var backupPickupController: BackupPickupController

    private val clock = RealEvakaClock()
    private val employee = DevEmployee()
    private val admin = AuthenticatedUser.Employee(employee.id, setOf(UserRole.ADMIN))
    private val child = DevPerson()

    private val auditLogCapture = AuditLogCapture()

    @BeforeEach
    fun beforeEach() {
        auditLogCapture.attach()
        db.transaction { tx ->
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
        }
    }

    @AfterEach
    fun afterEach() {
        auditLogCapture.detach()
    }

    @Test
    fun `updating and deleting a backup pickup logs its child`() {
        val id =
            backupPickupController
                .createBackupPickup(
                    dbInstance(),
                    admin,
                    clock,
                    child.id,
                    ChildBackupPickupContent(name = "Matti Meikäläinen", phone = "0401234567"),
                )
                .id

        backupPickupController.updateBackupPickup(
            dbInstance(),
            admin,
            clock,
            id,
            ChildBackupPickupContent(name = "Maija Meikäläinen", phone = "0407654321"),
        )
        assertEquals(listOf("Maija Meikäläinen"), getBackupPickupNames(child.id))
        auditLogCapture.event(Audit.ChildBackupPickupUpdate).assertContext { add(id).add(child.id) }

        backupPickupController.deleteBackupPickup(dbInstance(), admin, clock, id)
        assertEquals(emptyList(), getBackupPickupNames(child.id))
        auditLogCapture.event(Audit.ChildBackupPickupDelete).assertContext { add(id).add(child.id) }
    }

    private fun getBackupPickupNames(childId: ChildId) =
        backupPickupController
            .getBackupPickups(dbInstance(), admin, clock, childId)
            .backupPickups
            .map { it.backupPickup.name }
}
