// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj

import evaka.core.identity.Ssn
import evaka.core.shared.EvakaUserId
import evaka.core.shared.domain.MockEvakaClock
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class ComparingVtjClientTest {
    private val user = EvakaUserId(UUID.randomUUID())
    private val ssn = Ssn.from("070644-937X")
    private val person =
        VtjPerson(
            firstNames = "Johannes",
            lastName = "Karhula",
            ssn = ssn,
            restrictedDetails = null,
        )
    private val soapClient = FixedVtjClient(person)
    private val mutpaClient = FixedVtjClient(person)
    private val clock = MockEvakaClock(2026, 1, 1, 12, 0)
    private val client =
        ComparingVtjClient(soapClient, mutpaClient, interval = Duration.ofHours(1), clock = clock)

    @AfterEach
    fun afterEach() {
        client.close()
    }

    @Test
    fun `the calls are compared with one muutosrajapinta query for each query type`() {
        assertEquals(mapOf(ssn to person), client.fetchPersons(user, setOf(ssn)))
        val _ = client.fetchPersons(user, setOf(ssn))
        val _ = client.fetchWithGuardians(user, setOf(ssn))
        client.compareQueued()

        assertEquals(listOf("fetchPersons", "fetchWithGuardians"), mutpaClient.calls)
    }

    @Test
    fun `a failed muutosrajapinta query pauses the comparison, and the calls of the round are tried again after the pause`() {
        mutpaClient.fails = true
        val _ = client.fetchPersons(user, setOf(ssn))
        val _ = client.fetchWithGuardians(user, setOf(ssn))
        client.compareQueued()
        mutpaClient.fails = false
        client.compareQueued()
        assertEquals(listOf("fetchPersons"), mutpaClient.calls)

        clock.tick(Duration.ofMinutes(1))
        client.compareQueued()

        assertEquals(
            listOf("fetchPersons", "fetchPersons", "fetchWithGuardians"),
            mutpaClient.calls,
        )
    }

    @Test
    fun `a call is tried at most three times`() {
        mutpaClient.fails = true
        val _ = client.fetchPersons(user, setOf(ssn))
        repeat(4) {
            client.compareQueued()
            clock.tick(Duration.ofMinutes(1))
        }

        assertEquals(listOf("fetchPersons", "fetchPersons", "fetchPersons"), mutpaClient.calls)
    }

    @Test
    fun `a call without comparison is not queued`() {
        val _ = ComparingVtjClient.withoutComparison { client.fetchPersons(user, setOf(ssn)) }
        client.compareQueued()

        assertEquals(emptyList(), mutpaClient.calls)
    }

    @Test
    fun `a full queue drops the new comparisons`() {
        ComparingVtjClient(soapClient, mutpaClient, interval = Duration.ofHours(1), queueSize = 2)
            .use { client ->
                val _ =
                    client.fetchPersons(
                        user,
                        setOf(ssn, Ssn.from("150385-9013"), Ssn.from("200687-903A")),
                    )
                client.compareQueued()
            }

        assertEquals(listOf(listOf(ssn, Ssn.from("150385-9013"))), mutpaClient.requestedSsns)
    }
}

private class FixedVtjClient(private val person: VtjPerson) : VtjClient {
    var fails = false
    val calls = mutableListOf<String>()
    val requestedSsns = mutableListOf<List<Ssn>>()

    override fun fetchPersons(requestingUser: EvakaUserId, ssns: Set<Ssn>) =
        fetch("fetchPersons", ssns) { person }

    override fun fetchWithGuardians(requestingUser: EvakaUserId, ssns: Set<Ssn>) =
        fetch("fetchWithGuardians", ssns) { VtjPersonAndGuardians(person, emptyList()) }

    override fun fetchWithDependants(requestingUser: EvakaUserId, ssns: Set<Ssn>) =
        fetch("fetchWithDependants", ssns) { VtjPersonAndDependants(person, emptyList()) }

    private fun <T> fetch(name: String, ssns: Set<Ssn>, result: () -> T): Map<Ssn, T> {
        calls += name
        requestedSsns += ssns.toList()
        if (fails) error("muutosrajapinta failed")
        return mapOf(person.ssn to result()).filterKeys { it in ssns }
    }
}
