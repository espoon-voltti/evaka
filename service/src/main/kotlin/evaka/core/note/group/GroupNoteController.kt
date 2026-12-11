// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.note.group

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.shared.GroupId
import evaka.core.shared.GroupNoteId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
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
class GroupNoteController(private val ac: AccessControl) {
    @GetMapping("/employee-mobile/daycare-groups/{groupId}/group-notes")
    fun getGroupNotes(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
    ): List<GroupNote> {
        val audit = AuditContext().add(groupId)
        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.Group.READ_NOTES, groupId)
                    it.getGroupNotesForGroup(groupId).also { notes ->
                        audit.add(notes.map { note -> note.id })
                    }
                }
            }
            .also { audit.log(Audit.GroupNoteRead, clock) }
    }

    @PostMapping("/employee/daycare-groups/{groupId}/group-notes")
    fun createGroupNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
        @RequestBody body: GroupNoteBody,
    ): GroupNoteId = createGroupNote(db, user as AuthenticatedUser, clock, groupId, body)

    @PostMapping("/employee-mobile/daycare-groups/{groupId}/group-notes")
    fun createGroupNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
        @RequestBody body: GroupNoteBody,
    ): GroupNoteId = createGroupNote(db, user as AuthenticatedUser, clock, groupId, body)

    private fun createGroupNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
        @RequestBody body: GroupNoteBody,
    ): GroupNoteId {
        val audit = AuditContext().add(groupId)
        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.Group.CREATE_NOTE, groupId)

                    it.createGroupNote(groupId, body).also { id -> audit.add(id) }
                }
            }
            .also { audit.log(Audit.GroupNoteCreate, clock) }
    }

    @PutMapping("/employee/group-notes/{noteId}")
    fun updateGroupNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
        @RequestBody body: GroupNoteBody,
    ): GroupNote = updateGroupNote(db, user as AuthenticatedUser, clock, noteId, body)

    @PutMapping("/employee-mobile/group-notes/{noteId}")
    fun updateGroupNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
        @RequestBody body: GroupNoteBody,
    ): GroupNote = updateGroupNote(db, user as AuthenticatedUser, clock, noteId, body)

    private fun updateGroupNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
        @RequestBody body: GroupNoteBody,
    ): GroupNote {
        val audit = AuditContext().add(noteId)
        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.GroupNote.UPDATE, noteId)
                    it.updateGroupNote(clock, noteId, body).also { note -> audit.add(note.groupId) }
                }
            }
            .also { audit.log(Audit.GroupNoteUpdate, clock) }
    }

    @DeleteMapping("/employee/group-notes/{noteId}")
    fun deleteGroupNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
    ) = deleteGroupNote(db, user as AuthenticatedUser, clock, noteId)

    @DeleteMapping("/employee-mobile/group-notes/{noteId}")
    fun deleteGroupNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
    ) = deleteGroupNote(db, user as AuthenticatedUser, clock, noteId)

    private fun deleteGroupNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable noteId: GroupNoteId,
    ) {
        val audit = AuditContext().add(noteId)
        db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.GroupNote.DELETE, noteId)
                    it.deleteGroupNote(noteId)?.also { groupId -> audit.add(groupId) }
                }
            }
            .also { audit.log(Audit.GroupNoteDelete, clock) }
    }
}
