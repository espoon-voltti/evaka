// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.note.child.sticky

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.shared.ChildId
import evaka.core.shared.ChildStickyNoteId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import java.time.LocalDate
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class ChildStickyNoteController(private val ac: AccessControl) {
    @PostMapping("/employee/children/{childId}/child-sticky-notes")
    fun createChildStickyNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNoteId =
        createChildStickyNote(db, user as AuthenticatedUser, clock, childId, body)

    @PostMapping("/employee-mobile/children/{childId}/child-sticky-notes")
    fun createChildStickyNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNoteId =
        createChildStickyNote(db, user as AuthenticatedUser, clock, childId, body)

    private fun createChildStickyNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNoteId {
        val audit = AuditContext().add(childId)
        validateExpiration(clock, body.expires)

        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.CREATE_STICKY_NOTE,
                        childId,
                    )
                    it.createChildStickyNote(childId, body).also { id -> audit.add(id) }
                }
            }
            .also { audit.log(Audit.ChildStickyNoteCreate, clock) }
    }

    @PutMapping("/employee/child-sticky-notes/{noteId}")
    fun updateChildStickyNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNote = updateChildStickyNote(db, user as AuthenticatedUser, clock, noteId, body)

    @PutMapping("/employee-mobile/child-sticky-notes/{noteId}")
    fun updateChildStickyNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNote = updateChildStickyNote(db, user as AuthenticatedUser, clock, noteId, body)

    private fun updateChildStickyNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
        @RequestBody body: ChildStickyNoteBody,
    ): ChildStickyNote {
        val audit = AuditContext().add(noteId)
        validateExpiration(clock, body.expires)

        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.ChildStickyNote.UPDATE, noteId)
                    it.updateChildStickyNote(clock, noteId, body).also { note ->
                        audit.add(note.childId)
                    }
                }
            }
            .also { audit.log(Audit.ChildStickyNoteUpdate, clock) }
    }

    @DeleteMapping("/employee/child-sticky-notes/{noteId}")
    fun deleteChildStickyNote(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
    ) = deleteChildStickyNote(db, user as AuthenticatedUser, clock, noteId)

    @DeleteMapping("/employee-mobile/child-sticky-notes/{noteId}")
    fun deleteChildStickyNote(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
    ) = deleteChildStickyNote(db, user as AuthenticatedUser, clock, noteId)

    private fun deleteChildStickyNote(
        db: Database,
        user: AuthenticatedUser,
        clock: EvakaClock,
        @PathVariable noteId: ChildStickyNoteId,
    ) {
        val audit = AuditContext().add(noteId)
        db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(it, user, clock, Action.ChildStickyNote.DELETE, noteId)
                    it.deleteChildStickyNote(noteId)?.also { childId -> audit.add(childId) }
                }
            }
            .also { audit.log(Audit.ChildStickyNoteDelete, clock) }
    }

    private fun validateExpiration(evakaClock: EvakaClock, expires: LocalDate) {
        val validRange = FiniteDateRange(evakaClock.today(), evakaClock.today().plusDays(7))
        if (!validRange.includes(expires)) {
            throw BadRequest("Expiration date was invalid")
        }
    }
}
