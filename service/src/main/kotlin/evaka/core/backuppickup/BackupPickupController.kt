// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.backuppickup

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.shared.BackupPickupId
import evaka.core.shared.ChildId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class BackupPickupController(private val accessControl: AccessControl) {
    @PostMapping("/employee/children/{childId}/backup-pickups")
    fun createBackupPickup(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody body: ChildBackupPickupContent,
    ): ChildBackupPickupCreateResponse {
        val audit = AuditContext().add(childId)
        return ChildBackupPickupCreateResponse(
            db.connect { dbc ->
                    dbc.transaction { tx ->
                        accessControl.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Child.CREATE_BACKUP_PICKUP,
                            childId,
                        )
                        tx.createBackupPickup(childId, body).also { audit.add(it) }
                    }
                }
                .also { audit.log(Audit.ChildBackupPickupCreate, clock) },
        )
    }

    @GetMapping("/employee/children/{childId}/backup-pickups")
    fun getBackupPickups(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
    ): ChildBackupPickupsResponse {
        val audit = AuditContext().add(childId)
        return ChildBackupPickupsResponse(
            db.connect { dbc ->
                    dbc.read { tx ->
                        accessControl.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Child.READ_BACKUP_PICKUP,
                            childId,
                        )
                        val backupPickups = tx.getBackupPickupsForChild(childId)
                        audit.add(backupPickups.map { it.id })
                        val permittedActions =
                            accessControl.getPermittedActions<BackupPickupId, Action.BackupPickup>(
                                tx,
                                user,
                                clock,
                                backupPickups.map { it.id },
                            )
                        backupPickups.map { bp ->
                            ChildBackupPickupResponse(bp, permittedActions[bp.id] ?: emptySet())
                        }
                    }
                }
                .also { audit.log(Audit.ChildBackupPickupRead, clock) },
        )
    }

    @PutMapping("/employee/backup-pickups/{id}")
    fun updateBackupPickup(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: BackupPickupId,
        @RequestBody body: ChildBackupPickupContent,
    ) {
        val audit = AuditContext().add(id)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.BackupPickup.UPDATE,
                        id,
                    )
                    tx.updateBackupPickup(id, body).also { audit.add(it.childId) }
                }
            }
            .also { audit.log(Audit.ChildBackupPickupUpdate, clock) }
    }

    @DeleteMapping("/employee/backup-pickups/{id}")
    fun deleteBackupPickup(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: BackupPickupId,
    ) {
        val audit = AuditContext().add(id)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.BackupPickup.DELETE,
                        id,
                    )
                    tx.deleteBackupPickup(id).also { audit.add(it.childId) }
                }
            }
            .also { audit.log(Audit.ChildBackupPickupDelete, clock) }
    }
}

fun Database.Transaction.createBackupPickup(
    childId: ChildId,
    data: ChildBackupPickupContent,
): BackupPickupId = createQuery {
    sql(
        """
INSERT INTO backup_pickup (child_id, name, phone)
VALUES (${bind(childId)}, ${bind(data.name)}, ${bind(data.phone)})
RETURNING id
""",
    )
}
    .exactlyOne()

fun Database.Read.getBackupPickupsForChild(childId: ChildId): List<ChildBackupPickup> =
    createQuery {
        sql("SELECT id, child_id, name, phone FROM backup_pickup WHERE child_Id = ${bind(childId)}")
    }
    .toList()

data class UpdatedBackupPickup(val childId: ChildId)

fun Database.Transaction.updateBackupPickup(
    id: BackupPickupId,
    data: ChildBackupPickupContent,
): UpdatedBackupPickup =
    createQuery {
        sql(
            """
UPDATE backup_pickup
SET name = ${bind(data.name)}, phone = ${bind(data.phone)}
WHERE id  = ${bind(id)}
RETURNING child_id
""",
        )
    }
        .exactlyOneOrNull<UpdatedBackupPickup>() ?: throw NotFound("Backup pickup $id not found")

data class DeletedBackupPickup(val childId: ChildId)

fun Database.Transaction.deleteBackupPickup(id: BackupPickupId): DeletedBackupPickup =
    createQuery {
        sql("DELETE FROM backup_pickup WHERE id = ${bind(id)} RETURNING child_id")
    }
        .exactlyOneOrNull<DeletedBackupPickup>() ?: throw NotFound("Backup pickup $id not found")

data class ChildBackupPickupContent(val name: String, val phone: String)

data class ChildBackupPickup(
    val id: BackupPickupId,
    val childId: ChildId,
    val name: String,
    val phone: String,
)

data class ChildBackupPickupCreateResponse(val id: BackupPickupId)

data class ChildBackupPickupResponse(
    val backupPickup: ChildBackupPickup,
    val permittedActions: Set<Action.BackupPickup>,
)

data class ChildBackupPickupsResponse(val backupPickups: List<ChildBackupPickupResponse>)
