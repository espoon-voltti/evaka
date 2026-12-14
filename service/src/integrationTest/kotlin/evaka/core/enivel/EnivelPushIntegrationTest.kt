// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.FullApplicationTest
import evaka.core.Sensitive
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.childdocument.DocumentContent
import evaka.core.document.childdocument.DocumentStatus
import evaka.core.document.childdocument.StatusTransition
import evaka.core.document.childdocument.updateChildDocumentStatus
import evaka.core.placement.PlacementType
import evaka.core.s3.Document
import evaka.core.s3.DocumentKey
import evaka.core.s3.DocumentLocation
import evaka.core.s3.DocumentService
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevChildDocument
import evaka.core.shared.dev.DevChildDocumentPublishedVersion
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDocumentTemplate
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.insert
import evaka.core.shared.dev.seed.generateSsn
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class EnivelPushIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired private lateinit var jdbi: Jdbi
    @Autowired private lateinit var documentClient: DocumentService
    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>
    @Autowired private lateinit var enivelService: EnivelService

    private val preschoolPeriod =
        FiniteDateRange(LocalDate.of(2025, 8, 1), LocalDate.of(2026, 5, 31))
    private val dateOfBirth = LocalDate.of(2020, 3, 4)
    private val completedAt = HelsinkiDateTime.of(LocalDate.of(2026, 5, 29), LocalTime.of(12, 0))
    private val firstNight = HelsinkiDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(2, 0))
    private val secondNight = firstNight.plusDays(1)
    private val templateName = "Esiopetuksen oppimissuunnitelma"
    private val systemUser = AuthenticatedUser.SystemInternalUser.evakaUserId

    private val area = DevCareArea()
    private val unit = DevDaycare(areaId = area.id, name = "Esiopetusyksikkö")
    private val template =
        DevDocumentTemplate(
            name = templateName,
            validity = DateRange(LocalDate.of(2025, 8, 1), null),
            content = DocumentTemplateContent(sections = emptyList()),
            enivelPush = true,
        )

    @BeforeEach
    fun beforeEach() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(unit)
            tx.insert(template)
        }
    }

    @Test
    fun `known children get their student record and due documents, unknown children get nothing`() {
        val knownChild = insertChild("040320A1234", firstName = "Anni Maria", lastName = "Esikas")
        val unknownChild = insertChild("040320A456V")
        val knownDocument = insertDocument(knownChild)
        insertDocument(unknownChild)
        val client = FakeEnivelClient(known = setOf("040320A1234"))

        runNight(client, firstNight)

        assertEquals(
            listOf(
                knownChild to
                    EnivelStudent(
                        socialSecurityNumber = Sensitive("040320A1234"),
                        firstNames = "Anni Maria",
                        lastName = "Esikas",
                        dateOfBirth = dateOfBirth,
                        prePrimaryPlacements =
                            listOf(
                                EnivelPlacement(
                                    unitName = "Esiopetusyksikkö",
                                    groupName = null,
                                    startDate = preschoolPeriod.start,
                                    endDate = preschoolPeriod.end,
                                ),
                            ),
                        supportLevels = emptyList(),
                        supportMeasures = emptyList(),
                    ),
            ),
            client.students,
        )
        assertEquals(
            listOf(
                FakeEnivelClient.PutDocumentCall(
                    knownDocument,
                    EnivelDocumentMetadata(
                        socialSecurityNumber = Sensitive("040320A1234"),
                        title = templateName,
                        documentDate = completedAt.toLocalDate(),
                    ),
                    pdfContent(knownDocument),
                ),
            ),
            client.documents,
        )
        assertEquals(mapOf(knownDocument to (1 to firstNight)), pushRows())
    }

    @Test
    fun `a second night sends the student record again but not the document`() {
        val child = insertChild("040320A1234")
        val document = insertDocument(child)
        val client = FakeEnivelClient(known = setOf("040320A1234"))

        runNight(client, firstNight)
        runNight(client, secondNight)

        assertEquals(listOf(child, child), client.students.map { it.first })
        assertEquals(listOf(document), client.documents.map { it.id })
        assertEquals(mapOf(document to (1 to firstNight)), pushRows())
    }

    @Test
    fun `a reopened and re-completed document is sent again the next night`() {
        val child = insertChild("040320A1234")
        val document = insertDocument(child)
        val client = FakeEnivelClient(known = setOf("040320A1234"))

        runNight(client, firstNight)
        val recompletedAt = firstNight.plusHours(10)
        reopenAndComplete(document, recompletedAt)
        runNight(client, secondNight)

        assertEquals(
            listOf(
                document to completedAt.toLocalDate(),
                document to recompletedAt.toLocalDate(),
            ),
            client.documents.map { it.id to it.metadata.documentDate },
        )
        assertEquals(mapOf(document to (1 to secondNight)), pushRows())
    }

    @Test
    fun `candidates are asked about in chunks of 1000`() {
        insertChildren(1001)
        val client = FakeEnivelClient(known = emptySet())

        planEnivelPush(db, MockEvakaClock(firstNight), client, asyncJobRunner)

        assertEquals(listOf(1000, 1), client.knownChildrenCalls.map { it.size })
        assertEquals(1001, client.knownChildrenCalls.flatten().toSet().size)
    }

    @Test
    fun `a failed known-students question fails the planning after the children of the other questions are planned`() {
        val ssns = insertChildren(1001)
        val client =
            FakeEnivelClient(
                known = ssns.toSet(),
                knownChildrenFailures = mapOf(0 to EnivelClientException(500, null, null)),
            )

        assertThrows<EnivelClientException> {
            planEnivelPush(db, MockEvakaClock(firstNight), client, asyncJobRunner)
        }

        assertEquals(listOf(1000, 1), client.knownChildrenCalls.map { it.size })
        assertEquals(1, plannedPushJobCount())
    }

    @Test
    fun `candidates with an invalid SSN are left out of the known-students question`() {
        insertChild("040320A1234")
        // The check character of 040320A123 is 4, not B
        insertChild("040320A123B")
        // Valid in eVaka, but eNivel accepts individual numbers only from 002
        insertChild("040320A0016")
        val client = FakeEnivelClient(known = setOf("040320A1234", "040320A123B", "040320A0016"))

        planEnivelPush(db, MockEvakaClock(firstNight), client, asyncJobRunner)

        assertEquals(listOf(listOf(Sensitive("040320A1234"))), client.knownChildrenCalls)
        assertEquals(1, plannedPushJobCount())
    }

    @Test
    fun `student not known during the push sends no documents and the job succeeds`() {
        val child = insertChild("040320A1234")
        insertDocument(child)
        val client = FakeEnivelClient(studentResult = EnivelPutResult.STUDENT_NOT_KNOWN)

        pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)

        assertEquals(1, client.students.size)
        assertEquals(emptyList(), client.documents)
        assertEquals(emptyMap(), pushRows())
    }

    @Test
    fun `a child with an empty last name still gets documents pushed and the job succeeds`() {
        val child = insertChild("040320A1234", lastName = "")
        val document = insertDocument(child)
        val client = FakeEnivelClient()

        pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)

        // The record cannot be sent at all, so it is not attempted
        assertEquals(emptyList(), client.students)
        assertEquals(listOf(document), client.documents.map { it.id })
        assertEquals(mapOf(document to (1 to firstNight)), pushRows())
    }

    @Test
    fun `identifier in use is a warning and documents are still pushed`() {
        val child = insertChild("040320A1234")
        val document = insertDocument(child)
        val client = FakeEnivelClient(studentResult = EnivelPutResult.IDENTIFIER_IN_USE)

        pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)

        assertEquals(1, client.students.size)
        assertEquals(listOf(document), client.documents.map { it.id })
        assertEquals(mapOf(document to (1 to firstNight)), pushRows())
    }

    @Test
    fun `identifier in use on a document fails that document and the job`() {
        val child = insertChild("040320A1234")
        val inUse = insertDocument(child, completedAt = completedAt)
        val other = insertDocument(child, completedAt = completedAt.plusHours(1))
        val client =
            FakeEnivelClient(documentResults = mapOf(inUse to EnivelPutResult.IDENTIFIER_IN_USE))

        val exception =
            assertThrows<EnivelPushFailedException> {
                pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)
            }

        assertTrue(exception.message.orEmpty().contains(inUse.toString()))
        assertEquals(listOf(inUse, other), client.documents.map { it.id })
        assertEquals(mapOf(other to (1 to firstNight)), pushRows())
    }

    @Test
    fun `a failing document does not stop the others, records no push for itself and fails the job`() {
        val child = insertChild("040320A1234")
        // A is completed first, so it is attempted before B
        val documentA = insertDocument(child, completedAt = completedAt)
        val documentB = insertDocument(child, completedAt = completedAt.plusHours(1))
        val client =
            FakeEnivelClient(
                documentFailures =
                    mutableMapOf(documentA to EnivelClientException(503, null, null)),
            )

        assertThrows<EnivelPushFailedException> {
            pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)
        }

        assertEquals(listOf(documentA, documentB), client.documents.map { it.id })
        assertEquals(mapOf(documentB to (1 to firstNight)), pushRows())

        client.documentFailures.clear()
        client.documents.clear()
        pushChildToEnivel(db, MockEvakaClock(secondNight), client, documentClient, child)

        assertEquals(listOf(documentA), client.documents.map { it.id })
        assertEquals(
            mapOf(documentA to (1 to secondNight), documentB to (1 to firstNight)),
            pushRows(),
        )
    }

    @Test
    fun `a document whose PDF is missing from storage fails alone`() {
        val child = insertChild("040320A1234")
        val withoutPdf = insertDocument(child, completedAt = completedAt, uploadPdf = false)
        val withPdf = insertDocument(child, completedAt = completedAt.plusHours(1))
        val client = FakeEnivelClient()

        val exception =
            assertThrows<EnivelPushFailedException> {
                pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)
            }

        assertTrue(exception.message.orEmpty().contains(withoutPdf.toString()))
        assertEquals(listOf(child), client.students.map { it.first })
        assertEquals(listOf(withPdf), client.documents.map { it.id })
        assertEquals(mapOf(withPdf to (1 to firstNight)), pushRows())
    }

    @Test
    fun `a PDF over 20 MB fails alone`() {
        val child = insertChild("040320A1234")
        val oversized = insertDocument(child, completedAt = completedAt)
        val normal = insertDocument(child, completedAt = completedAt.plusHours(1))
        val oversizedKey = DocumentKey.ChildDocument(oversized, 1).value
        val storage =
            object : DocumentService by documentClient {
                override fun get(location: DocumentLocation): Document =
                    if (location.key == oversizedKey) {
                        Document(location.key, ByteArray(20 * 1024 * 1024 + 1), "application/pdf")
                    } else documentClient.get(location)
            }
        val client = FakeEnivelClient()

        assertThrows<EnivelPushFailedException> {
            pushChildToEnivel(db, MockEvakaClock(firstNight), client, storage, child)
        }

        assertEquals(listOf(normal), client.documents.map { it.id })
        assertEquals(mapOf(normal to (1 to firstNight)), pushRows())
    }

    @Test
    fun `the failure message has ids only`() {
        val child = insertChild("040320A1234", firstName = "Ainutlaatu", lastName = "Sukunimelä")
        val document = insertDocument(child)
        val client =
            FakeEnivelClient(
                studentFailure = EnivelClientException(500, null, null),
                documentFailures = mutableMapOf(document to EnivelClientException(503, null, null)),
            )

        val exception =
            assertThrows<EnivelPushFailedException> {
                pushChildToEnivel(db, MockEvakaClock(firstNight), client, documentClient, child)
            }

        val message = exception.message.orEmpty()
        assertTrue(message.contains(child.toString()), message)
        assertTrue(message.contains(document.toString()), message)
        assertFalse(message.contains("Ainutlaatu"), message)
        assertFalse(message.contains("Sukunimelä"), message)
        assertFalse(message.contains("040320A1234"), message)
        assertFalse(message.contains(templateName), message)
    }

    @Test
    fun `a document title is sent without control characters and cut to 500 characters`() {
        val longNamed =
            DevDocumentTemplate(
                name = "Leops\t2026\n" + "x".repeat(600),
                validity = DateRange(LocalDate.of(2025, 8, 1), null),
                content = DocumentTemplateContent(sections = emptyList()),
                enivelPush = true,
            )
        db.transaction { tx -> tx.insert(longNamed) }
        insertDocument(insertChild("040320A1234"), templateId = longNamed.id)
        val client = FakeEnivelClient(known = setOf("040320A1234"))

        runNight(client, firstNight)

        assertEquals("Leops 2026 " + "x".repeat(489), client.documents.single().metadata.title)
    }

    @Test
    fun `planning does nothing when the integration is not enabled`() {
        insertChild("040320A1234")

        enivelService.planPush(db, MockEvakaClock(firstNight))

        assertEquals(0, plannedPushJobCount())
    }

    private fun plannedPushJobCount(): Int = db.read { tx ->
        tx.createQuery { sql("SELECT count(*) FROM async_job WHERE type = 'PushChildToEnivel'") }
            .exactlyOne<Int>()
    }

    /**
     * Plans the night's jobs and runs them with [client]. The application's own handler would use
     * the real client, which does not exist when the integration is not configured.
     */
    private fun runNight(client: EnivelClient, at: HelsinkiDateTime) {
        val clock = MockEvakaClock(at)
        AsyncJobRunner(AsyncJob::class, listOf(AsyncJob.enivel), jdbi, tracer).use { runner ->
            runner.registerHandler<AsyncJob.PushChildToEnivel> { db, clock, job ->
                pushChildToEnivel(db, clock, client, documentClient, job.childId)
            }
            planEnivelPush(db, clock, client, runner)
            runner.runPendingJobsSync(clock)
        }
    }

    private fun insertChild(
        ssn: String,
        firstName: String = "Anni",
        lastName: String = "Esikas",
    ): ChildId = db.transaction { tx ->
        val childId =
            tx.insert(
                DevPerson(
                    ssn = ssn,
                    firstName = firstName,
                    lastName = lastName,
                    dateOfBirth = dateOfBirth,
                ),
                DevPersonType.CHILD,
            )
        tx.insert(
            DevPlacement(
                childId = childId,
                unitId = unit.id,
                type = PlacementType.PRESCHOOL,
                startDate = preschoolPeriod.start,
                endDate = preschoolPeriod.end,
            ),
        )
        childId
    }

    /** Inserts [count] children with a pre-primary placement and returns their identifiers. */
    private fun insertChildren(count: Int): List<String> = db.transaction { tx ->
        (0 until count).map { index ->
            val ssn = generateSsn(dateOfBirth.plusDays(index.toLong()), 2)
            val childId =
                tx.insert(DevPerson(ssn = ssn, dateOfBirth = dateOfBirth), DevPersonType.CHILD)
            tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = unit.id,
                    type = PlacementType.PRESCHOOL,
                    startDate = preschoolPeriod.start,
                    endDate = preschoolPeriod.end,
                ),
            )
            ssn
        }
    }

    /** A completed document with one published version, whose PDF is in storage if [uploadPdf]. */
    private fun insertDocument(
        childId: ChildId,
        completedAt: HelsinkiDateTime = this.completedAt,
        uploadPdf: Boolean = true,
        templateId: DocumentTemplateId = template.id,
    ): ChildDocumentId {
        val id = ChildDocumentId(UUID.randomUUID())
        val key = DocumentKey.ChildDocument(id, 1)
        db.transaction { tx ->
            tx.insert(
                DevChildDocument(
                    id = id,
                    status = DocumentStatus.COMPLETED,
                    childId = childId,
                    templateId = templateId,
                    content = DocumentContent(answers = emptyList()),
                    modifiedAt = completedAt,
                    modifiedBy = systemUser,
                    statusModifiedAt = completedAt,
                    contentLockedAt = completedAt,
                    contentLockedBy = null,
                    publishedVersions =
                        listOf(
                            DevChildDocumentPublishedVersion(
                                versionNumber = 1,
                                createdAt = completedAt,
                                createdBy = systemUser,
                                publishedContent = DocumentContent(answers = emptyList()),
                                documentKey = key.value,
                            ),
                        ),
                ),
            )
        }
        if (uploadPdf) {
            documentClient.upload(key, pdfContent(id).toByteArray(), "application/pdf")
        }
        return id
    }

    private fun pdfContent(id: ChildDocumentId) = "%PDF-1.7 $id"

    /** Status changes as the employee's prev-status and next-status endpoints make them. */
    private fun reopenAndComplete(id: ChildDocumentId, at: HelsinkiDateTime) {
        db.transaction { tx ->
            tx.updateChildDocumentStatus(
                id = id,
                statusTransition = StatusTransition(DocumentStatus.COMPLETED, DocumentStatus.DRAFT),
                now = at,
                userId = systemUser,
            )
        }
        db.transaction { tx ->
            tx.updateChildDocumentStatus(
                id = id,
                statusTransition = StatusTransition(DocumentStatus.DRAFT, DocumentStatus.COMPLETED),
                now = at,
                userId = systemUser,
            )
        }
    }

    private fun pushRows(): Map<ChildDocumentId, Pair<Int, HelsinkiDateTime>> = db.read { tx ->
        tx.createQuery {
                sql(
                    """
SELECT child_document_id, published_version_number, pushed_at
FROM enivel_child_document_push
""",
                )
            }
            .toMap {
                column<ChildDocumentId>("child_document_id") to
                    (column<Int>("published_version_number") to
                        column<HelsinkiDateTime>("pushed_at"))
            }
    }

    /**
     * Knows the children in [known]; the known-students questions whose index is in
     * [knownChildrenFailures] fail. Every put returns its scripted result or failure.
     */
    private class FakeEnivelClient(
        private val known: Set<String> = emptySet(),
        private val knownChildrenFailures: Map<Int, Exception> = emptyMap(),
        private val studentResult: EnivelPutResult = EnivelPutResult.STORED,
        private val studentFailure: Exception? = null,
        private val documentResults: Map<ChildDocumentId, EnivelPutResult> = emptyMap(),
        val documentFailures: MutableMap<ChildDocumentId, Exception> = mutableMapOf(),
    ) : EnivelClient {
        data class PutDocumentCall(
            val id: ChildDocumentId,
            val metadata: EnivelDocumentMetadata,
            val pdf: String,
        )

        val knownChildrenCalls = mutableListOf<List<Sensitive<String>>>()
        val students = mutableListOf<Pair<PersonId, EnivelStudent>>()
        val documents = mutableListOf<PutDocumentCall>()

        override fun getKnownChildren(ssns: List<Sensitive<String>>): Set<Sensitive<String>> {
            knownChildrenCalls += ssns
            knownChildrenFailures[knownChildrenCalls.lastIndex]?.let { throw it }
            return ssns.filter { it.value in known }.toSet()
        }

        override fun putStudent(
            sourceStudentId: PersonId,
            student: EnivelStudent,
        ): EnivelPutResult {
            students += sourceStudentId to student
            studentFailure?.let { throw it }
            return studentResult
        }

        override fun putDocument(
            sourceDocumentId: ChildDocumentId,
            metadata: EnivelDocumentMetadata,
            pdf: ByteArray,
        ): EnivelPutResult {
            documents += PutDocumentCall(sourceDocumentId, metadata, pdf.decodeToString())
            documentFailures[sourceDocumentId]?.let { throw it }
            return documentResults[sourceDocumentId] ?: EnivelPutResult.STORED
        }
    }
}
