// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.dataremoval

import evaka.core.PureJdbiTest
import evaka.core.caseprocess.CaseProcessState
import evaka.core.caseprocess.insertCaseProcess
import evaka.core.caseprocess.insertCaseProcessHistoryRow
import evaka.core.shared.EvakaUserId
import evaka.core.shared.PersonId
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class EvakaUsersOfDeletedPersonsIntegrationTest : PureJdbiTest(resetDbBeforeEach = true) {
    private val clock =
        MockEvakaClock(HelsinkiDateTime.of(LocalDate.of(2026, 12, 7), LocalTime.of(3, 0)))

    private val deletedWithHistory = DevPerson()
    private val deletedWithoutReferences = DevPerson()
    private val kept = DevPerson()

    private data class CitizenUser(val id: UUID, val name: String, val citizenId: UUID?)

    private fun citizenUsers(): Set<CitizenUser> = db.read { tx ->
        tx.createQuery { sql("SELECT id, name, citizen_id FROM evaka_user WHERE type = 'CITIZEN'") }
            .toSet<CitizenUser>()
    }

    @Test
    fun `the evaka_user row of a deleted person is deleted, or anonymised once while something still references it`() {
        db.transaction { tx ->
            listOf(deletedWithHistory, deletedWithoutReferences, kept).forEach {
                tx.insert(it, DevPersonType.ADULT)
            }
            // The history of an application the citizen sent stays after the application is gone
            val process =
                tx.insertCaseProcess(
                    processDefinitionNumber = "123.456.789",
                    year = 2015,
                    organization = "Espoon kaupunki",
                    archiveDurationMonths = 120,
                )
            tx.insertCaseProcessHistoryRow(
                processId = process.id,
                state = CaseProcessState.INITIAL,
                now = HelsinkiDateTime.of(LocalDate.of(2015, 3, 1), LocalTime.NOON),
                userId = EvakaUserId(deletedWithHistory.id.raw),
            )
            tx.execute {
                sql(
                    "DELETE FROM person WHERE id = ANY(${bind(listOf<PersonId>(deletedWithHistory.id, deletedWithoutReferences.id))})",
                )
            }
        }

        assertEquals(
            mapOf(
                EvakaUserId(deletedWithoutReferences.id.raw) to EvakaUserRemoval.DELETED,
                EvakaUserId(deletedWithHistory.id.raw) to EvakaUserRemoval.ANONYMISED,
            ),
            deleteOrAnonymiseEvakaUsersOfDeletedPersons(db, clock),
        )
        assertEquals(
            setOf(
                CitizenUser(deletedWithHistory.id.raw, "-", citizenId = null),
                CitizenUser(kept.id.raw, "${kept.lastName} ${kept.firstName}", kept.id.raw),
            ),
            citizenUsers(),
        )

        // The anonymised row is not handled again
        assertEquals(emptyMap(), deleteOrAnonymiseEvakaUsersOfDeletedPersons(db, clock))
    }
}
