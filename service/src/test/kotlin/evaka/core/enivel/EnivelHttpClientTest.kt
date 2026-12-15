// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.EnivelEnv
import evaka.core.Sensitive
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.PersonId
import evaka.core.shared.config.defaultJsonMapperBuilder
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.module.kotlin.jacksonMapperBuilder

class EnivelHttpClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: EnivelHttpClient

    private val hetu1 = Sensitive("010118A9996")
    private val hetu2 = Sensitive("020218A998H")

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        client =
            EnivelHttpClient(
                server.url("/api/").toUri(),
                defaultJsonMapperBuilder().build(),
                enivelOkHttpClientBuilder().build(),
            )
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    private fun student() =
        EnivelStudent(
            socialSecurityNumber = hetu1,
            firstNames = "Test Child",
            lastName = "Testilä",
            dateOfBirth = LocalDate.of(2018, 1, 1),
            prePrimaryPlacements =
                listOf(EnivelPlacement("Unit", "Group", LocalDate.of(2025, 8, 1), null)),
            supportLevels = emptyList(),
            supportMeasures = emptyList(),
        )

    private fun putStudent(client: EnivelClient = this.client) =
        client.putStudent(PersonId(UUID.randomUUID()), student())

    private fun putDocument(client: EnivelClient = this.client) =
        client.putDocument(
            ChildDocumentId(UUID.randomUUID()),
            EnivelDocumentMetadata(hetu1, "Leops 2026", LocalDate.of(2026, 1, 2)),
            "%PDF-1.7 content".toByteArray(),
        )

    @Test
    fun `dev source mode sends the dev header on every request`() {
        val devSourceClient =
            EnivelHttpClient(
                EnivelEnv(
                    url = server.url("/api/").toUri(),
                    clientCertificatePem = null,
                    clientKeyPem = null,
                    devSource = "evaka-local",
                ),
                jacksonMapperBuilder().build(),
            )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"known":[]}"""))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(201))

        assertEquals(emptySet(), devSourceClient.getKnownChildren(listOf(hetu1)))
        assertEquals(EnivelPutResult.STORED, putStudent(devSourceClient))
        assertEquals(EnivelPutResult.STORED, putDocument(devSourceClient))

        repeat(3) {
            assertEquals("evaka-local", server.takeRequest().getHeader("X-Enivel-Dev-Source"))
        }
    }

    @Test
    fun `known students request names the children and returns the known subset`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"known":["010118A9996"]}"""))

        val known = client.getKnownChildren(listOf(hetu1, hetu2))

        assertEquals(setOf(hetu1), known)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertTrue(request.path!!.endsWith("/known-students"))
        assertEquals(
            """{"socialSecurityNumbers":["010118A9996","020218A998H"]}""",
            request.body.readUtf8(),
        )
    }

    @Test
    fun `entries of the known list that are not texts are ignored`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"known":[5,null,{"a":"020218A998H"},"010118A9996"]}"""),
        )

        assertEquals(setOf(hetu1), client.getKnownChildren(listOf(hetu1, hetu2)))
    }

    @Test
    fun `a known students response without the known list throws without the body`() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"unknown":["010118A9996"]}"""),
        )

        val exception =
            assertThrows<IllegalStateException> {
                val _ = client.getKnownChildren(listOf(hetu1))
            }

        assertFalse(exception.message!!.contains("010118A9996"))
    }

    @Test
    fun `a known students response that is not JSON throws without the body`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("010118A9996"))

        val exception =
            assertThrows<IllegalStateException> {
                val _ = client.getKnownChildren(listOf(hetu1))
            }

        assertFalse(exception.message!!.contains("010118A9996"))
        assertNull(exception.cause)
    }

    @Test
    fun `student record is sent as JSON with the identifier field`() {
        server.enqueue(MockResponse().setResponseCode(201))

        assertEquals(EnivelPutResult.STORED, putStudent())

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertTrue(Regex("^/api/students/[0-9a-f-]{36}$").matches(request.path!!))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = request.body.readUtf8()
        val json = jacksonMapperBuilder().build().readTree(body)
        assertEquals("010118A9996", json["socialSecurityNumber"].asString())
        assertEquals("Test Child", json["firstNames"].asString())
        assertEquals("2018-01-01", json["dateOfBirth"].asString())
        assertEquals("Unit", json["prePrimaryPlacements"][0]["unitName"].asString())
        assertEquals("2025-08-01", json["prePrimaryPlacements"][0]["startDate"].asString())
        assertFalse(body.contains("oppijaOid"))
    }

    @Test
    fun `document is sent as multipart with metadata and file`() {
        server.enqueue(MockResponse().setResponseCode(201))

        assertEquals(EnivelPutResult.STORED, putDocument())

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertTrue(Regex("^/api/documents/[0-9a-f-]{36}$").matches(request.path!!))
        val body = request.body.readUtf8()
        assertTrue(body.contains("""name="metadata""""))
        assertTrue(body.contains(""""title":"Leops 2026""""))
        assertTrue(body.contains(""""documentDate":"2026-01-02""""))
        assertTrue(body.contains(""""socialSecurityNumber":"010118A9996""""))
        assertTrue(body.contains("""name="file""""))
        assertTrue(body.contains("%PDF-"))
    }

    @ParameterizedTest
    @ValueSource(ints = [200, 201, 204])
    fun `success statuses are stored`(status: Int) {
        server.enqueue(MockResponse().setResponseCode(status))

        assertEquals(EnivelPutResult.STORED, putStudent())
    }

    @Test
    fun `409 student-not-known is returned as a value`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"type":"https://example.com/problems/student-not-known"}"""),
        )

        assertEquals(EnivelPutResult.STUDENT_NOT_KNOWN, putDocument())
    }

    @Test
    fun `409 social-security-number-in-use is identifier in use`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"type":"https://enivel.fi/problems/social-security-number-in-use"}"""),
        )

        assertEquals(EnivelPutResult.IDENTIFIER_IN_USE, putDocument())
    }

    @Test
    fun `409 with an unknown problem type throws`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"type":"https://enivel.fi/problems/something-else"}"""),
        )

        val exception =
            assertThrows<EnivelClientException> {
                val _ = putDocument()
            }

        assertEquals(409, exception.status)
        assertEquals("https://enivel.fi/problems/something-else", exception.problemType)
    }

    @Test
    fun `identifiers are sent trimmed and upper-cased and matched to the caller's values`() {
        val sloppy = Sensitive("  010118a9996 ")
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"known":["010118A9996"]}"""))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(201))

        assertEquals(setOf(sloppy), client.getKnownChildren(listOf(sloppy, hetu2)))
        assertEquals(
            EnivelPutResult.STORED,
            client.putStudent(
                PersonId(UUID.randomUUID()),
                student().copy(socialSecurityNumber = sloppy),
            ),
        )
        assertEquals(
            EnivelPutResult.STORED,
            client.putDocument(
                ChildDocumentId(UUID.randomUUID()),
                EnivelDocumentMetadata(sloppy, "Leops 2026", LocalDate.of(2026, 1, 2)),
                "%PDF-1.7 content".toByteArray(),
            ),
        )

        assertEquals(
            """{"socialSecurityNumbers":["010118A9996","020218A998H"]}""",
            server.takeRequest().body.readUtf8(),
        )
        val studentJson =
            jacksonMapperBuilder().build().readTree(server.takeRequest().body.readUtf8())
        assertEquals("010118A9996", studentJson["socialSecurityNumber"].asString())
        assertTrue(
            server
                .takeRequest()
                .body
                .readUtf8()
                .contains(""""socialSecurityNumber":"010118A9996""""),
        )
    }

    @Test
    fun `409 with a body that is not JSON throws`() {
        server.enqueue(MockResponse().setResponseCode(409).setBody("Conflict"))

        val exception =
            assertThrows<EnivelClientException> {
                val _ = putDocument()
            }

        assertEquals(409, exception.status)
        assertNull(exception.problemType)
    }

    @Test
    fun `409 without a problem type throws`() {
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"title":"Conflict"}"""))

        val exception =
            assertThrows<EnivelClientException> {
                val _ = putDocument()
            }

        assertEquals(409, exception.status)
        assertNull(exception.problemType)
    }

    @Test
    fun `an error status throws with status and problem type but not the body`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody(
                    """{"type":"https://example.com/problems/oops","title":"Oops","detail":"secret detail 010118A9996"}""",
                ),
        )

        val exception =
            assertThrows<EnivelClientException> {
                val _ = putStudent()
            }

        assertEquals(500, exception.status)
        assertEquals("https://example.com/problems/oops", exception.problemType)
        assertFalse(exception.message!!.contains("secret detail"))
        assertFalse(exception.message!!.contains("010118A9996"))
    }

    @Test
    fun `a redirect is an error and is not followed`() {
        server.enqueue(
            MockResponse().setResponseCode(302).setHeader("Location", server.url("/elsewhere")),
        )
        server.enqueue(MockResponse().setResponseCode(200))

        val exception =
            assertThrows<EnivelClientException> {
                val _ = putStudent()
            }

        assertEquals(302, exception.status)
        assertEquals(1, server.requestCount)
    }
}
