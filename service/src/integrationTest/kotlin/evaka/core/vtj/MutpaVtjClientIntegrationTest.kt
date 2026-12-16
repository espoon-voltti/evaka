// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj

import evaka.core.identity.Ssn
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.vtj.mutpa.MockMutpaService
import evaka.core.vtj.mutpa.MutpaModificationsServiceIntegrationTestBase
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MutpaVtjClientIntegrationTest :
    MutpaModificationsServiceIntegrationTestBase(resetDbBeforeEach = false) {
    private val user = AuthenticatedUser.SystemInternalUser.evakaUserId
    private val activeSsn = Ssn.from("010192-921W")
    private val correctedSsn = Ssn.from("010192-912L")
    private val unknownSsn = Ssn.from("070644-937X")

    private fun client() = MutpaVtjClient(mutpaClient)

    @Test
    fun `a person that muutosrajapinta does not find has no key`() {
        val persons = client().fetchPersons(user, setOf(activeSsn, unknownSsn))

        assertEquals(setOf(activeSsn), persons.keys)
        val person = persons.getValue(activeSsn)
        assertEquals("Hanna", person.firstNames)
        assertEquals("Mikkolantie 30 F 28", person.residentialAddress?.streetAddress)
        assertEquals("Helsinki", person.municipalityOfResidence)
    }

    @Test
    fun `a corrected SSN gives the person of the active SSN`() {
        val persons = client().fetchPersons(user, setOf(correctedSsn))

        assertEquals(setOf(correctedSsn), persons.keys)
        assertEquals(activeSsn, persons.getValue(correctedSsn).ssn)
        assertEquals("Hanna", persons.getValue(correctedSsn).firstNames)
    }

    @Test
    fun `dependants come only from the query with the dependants`() {
        assertEquals(
            listOf(Ssn.from("120514A9501")),
            client().fetchWithDependants(user, setOf(activeSsn)).getValue(activeSsn).dependants,
        )
        assertEquals(
            emptyList(),
            client().fetchWithGuardians(user, setOf(activeSsn)).getValue(activeSsn).guardians,
        )
    }

    @Test
    fun `the rate limit of muutosrajapinta fails the call`() {
        assertThrows<IllegalStateException> {
            client().fetchPersons(user, setOf(Ssn.from(MockMutpaService.RATE_LIMITED_SSN)))
        }
    }
}
