// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.note

import evaka.core.Audit
import evaka.core.AuditLogCapture
import evaka.core.FullApplicationTest
import evaka.core.note.child.daily.ChildDailyNoteBody
import evaka.core.note.child.daily.ChildDailyNoteController
import evaka.core.note.child.daily.createChildDailyNote
import evaka.core.note.child.daily.getChildDailyNoteForChild
import evaka.core.note.child.sticky.ChildStickyNoteBody
import evaka.core.note.child.sticky.ChildStickyNoteController
import evaka.core.note.child.sticky.createChildStickyNote
import evaka.core.note.child.sticky.getChildStickyNotesForChild
import evaka.core.note.group.GroupNoteBody
import evaka.core.note.group.GroupNoteController
import evaka.core.note.group.createGroupNote
import evaka.core.note.group.getGroupNotesForGroup
import evaka.core.shared.auth.UserRole
import evaka.core.shared.auth.insertDaycareAclRow
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.MockEvakaClock
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class NoteDeletionIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired private lateinit var childDailyNoteController: ChildDailyNoteController
    @Autowired private lateinit var childStickyNoteController: ChildStickyNoteController
    @Autowired private lateinit var groupNoteController: GroupNoteController

    private val auditLogCapture = AuditLogCapture()

    private val clock = MockEvakaClock(2024, 1, 15, 12, 0)
    private val today = clock.today()

    private val area = DevCareArea()
    private val daycare = DevDaycare(areaId = area.id)
    private val group = DevDaycareGroup(daycareId = daycare.id)
    private val employee = DevEmployee()
    private val child = DevPerson()

    @BeforeEach
    fun beforeEach() {
        auditLogCapture.attach()
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insertDaycareAclRow(daycare.id, employee.id, UserRole.STAFF)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = today,
                    endDate = today.plusMonths(6),
                ),
            )
        }
    }

    @AfterEach
    fun afterEach() {
        auditLogCapture.detach()
    }

    @Test
    fun `deleting a child daily note removes it and logs the child`() {
        val noteId = db.transaction { tx ->
            tx.createChildDailyNote(
                child.id,
                ChildDailyNoteBody(
                    note = "test",
                    feedingNote = null,
                    sleepingNote = null,
                    sleepingMinutes = null,
                    reminders = emptyList(),
                    reminderNote = "",
                ),
            )
        }

        childDailyNoteController.deleteChildDailyNote(dbInstance(), employee.user, clock, noteId)

        assertNull(db.read { it.getChildDailyNoteForChild(child.id) })
        auditLogCapture.event(Audit.ChildDailyNoteDelete).assertContext {
            add(noteId).add(child.id)
        }
    }

    @Test
    fun `deleting a child sticky note removes it and logs the child`() {
        val noteId = db.transaction { tx ->
            tx.createChildStickyNote(child.id, ChildStickyNoteBody(note = "test", expires = today))
        }

        childStickyNoteController.deleteChildStickyNote(dbInstance(), employee.user, clock, noteId)

        assertEquals(emptyList(), db.read { it.getChildStickyNotesForChild(child.id) })
        auditLogCapture.event(Audit.ChildStickyNoteDelete).assertContext {
            add(noteId).add(child.id)
        }
    }

    @Test
    fun `deleting a group note removes it and logs the group`() {
        val noteId = db.transaction { tx ->
            tx.createGroupNote(group.id, GroupNoteBody(note = "test", expires = today))
        }

        groupNoteController.deleteGroupNote(dbInstance(), employee.user, clock, noteId)

        assertEquals(emptyList(), db.read { it.getGroupNotesForGroup(group.id) })
        auditLogCapture.event(Audit.GroupNoteDelete).assertContext { add(noteId).add(group.id) }
    }
}
