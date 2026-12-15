// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.archival

import evaka.core.FullApplicationTest
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.childdocument.ChildDocumentDecisionStatus
import evaka.core.document.childdocument.DocumentContent
import evaka.core.document.childdocument.DocumentStatus
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.EmployeeId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevChildDocument
import evaka.core.shared.dev.DevChildDocumentDecision
import evaka.core.shared.dev.DevChildDocumentPublishedVersion
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDocumentTemplate
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.domain.UiLanguage
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class ChildDocumentArchivalSchedulingIntegrationTest :
    FullApplicationTest(resetDbBeforeEach = true) {

    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>

    private val now = HelsinkiDateTime.of(LocalDateTime.of(2025, 11, 5, 12, 0))
    private val clock = MockEvakaClock(now)
    private val today = clock.today()
    private val userId = AuthenticatedUser.SystemInternalUser.evakaUserId

    private val childId = ChildId(UUID.randomUUID())
    private val templateId = DocumentTemplateId(UUID.randomUUID())
    private val documentId = ChildDocumentId(UUID.randomUUID())
    private val emptyContent = DocumentContent(answers = emptyList())

    @BeforeEach
    fun setUp() {
        db.transaction { tx ->
            tx.insert(
                DevPerson(id = childId, dateOfBirth = LocalDate.of(2020, 1, 1)),
                DevPersonType.CHILD,
            )
        }
    }

    @Test
    fun `schedules archival jobs for documents from expired templates`() {
        // Template validity ended 40 days ago
        val validityEnd = today.minusDays(40)
        insertTemplateAndDocument(validityEnd, archiveExternally = true)

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        val jobs = getScheduledArchivalJobs()
        assertEquals(1, jobs.size)
        assertEquals(documentId, jobs.first())
    }

    @Test
    fun `does not schedule jobs when template validity ended less than delay days ago`() {
        // Template validity ended 20 days ago, delay is 30 days
        val validityEnd = today.minusDays(20)
        insertTemplateAndDocument(validityEnd, archiveExternally = true)

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        val jobs = getScheduledArchivalJobs()
        assertEquals(0, jobs.size)
    }

    @Test
    fun `does not schedule jobs for templates not marked for external archival`() {
        val validityEnd = today.minusDays(40)
        insertTemplateAndDocument(validityEnd, archiveExternally = false)

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        val jobs = getScheduledArchivalJobs()
        assertEquals(0, jobs.size)
    }

    @Test
    fun `does not schedule jobs for already archived documents`() {
        val validityEnd = today.minusDays(40)
        insertTemplateAndDocument(validityEnd, archiveExternally = true)

        // Mark as archived
        db.transaction { tx ->
            tx.execute {
                sql(
                    """
                    UPDATE child_document
                    SET archived_at = ${bind(now)}
                    WHERE id = ${bind(documentId)}
                    """,
                )
            }
        }

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        val jobs = getScheduledArchivalJobs()
        assertEquals(0, jobs.size)
    }

    @Test
    fun `does not schedule jobs for documents that are not completed or whose latest version has no pdf`() {
        insertTemplateAndDocument(today.minusDays(40), archiveExternally = true)
        db.transaction { tx ->
            tx.insertDocument(
                ChildDocumentId(UUID.randomUUID()),
                childId,
                templateId,
                status = DocumentStatus.DRAFT,
            )
            tx.insertDocument(
                ChildDocumentId(UUID.randomUUID()),
                childId,
                templateId,
                documentKeys = listOf("key", null),
            )
        }

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        assertEquals(listOf(documentId), getScheduledArchivalJobs())
    }

    @Test
    fun `does not schedule jobs for document types that have no archive metadata`() {
        val employee = DevEmployee()
        val typesByDocument =
            ChildDocumentType.entries.associateBy { ChildDocumentId(UUID.randomUUID()) }
        db.transaction { tx ->
            tx.insert(employee)
            typesByDocument.forEach { (id, type) ->
                val template =
                    DevDocumentTemplate(
                        type = type,
                        validity = DateRange(LocalDate.of(2020, 1, 1), today.minusDays(40)),
                        content = DocumentTemplateContent(sections = emptyList()),
                        archiveExternally = true,
                        processDefinitionNumber = "12.06.01",
                        archiveDurationMonths = 120,
                        endDecisionWhenUnitChanges = if (type.decision) false else null,
                    )
                tx.insert(template)
                tx.insertDocument(
                    id,
                    childId,
                    template.id,
                    decisionMaker = if (type.decision) employee.id else null,
                )
            }
        }

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        val scheduledTypes = getScheduledArchivalJobs().map { typesByDocument.getValue(it) }
        assertEquals(
            setOf(
                ChildDocumentType.MIGRATED_DAYCARE_ASSISTANCE_NEED_DECISION,
                ChildDocumentType.MIGRATED_PRESCHOOL_ASSISTANCE_NEED_DECISION,
                ChildDocumentType.CITIZEN_BASIC,
                ChildDocumentType.OTHER_DECISION,
                ChildDocumentType.OTHER,
            ),
            ChildDocumentType.entries.toSet() - scheduledTypes.toSet(),
        )
    }

    @Test
    fun `documents of a template without an end date wait for the child's placements to end`() {
        val area = DevCareArea()
        val daycare = DevDaycare(areaId = area.id)
        val childWithRecentPlacement = DevPerson()
        val childWithoutPlacements = DevPerson()
        val documentWithoutPlacementsId = ChildDocumentId(UUID.randomUUID())
        insertTemplateAndDocument(validityEnd = null, archiveExternally = true)
        // The delay is 30 days: one child's placement ended 31 days ago, the other's 30 days ago
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(childWithRecentPlacement, DevPersonType.CHILD)
            tx.insert(childWithoutPlacements, DevPersonType.CHILD)
            tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = daycare.id,
                    startDate = today.minusDays(100),
                    endDate = today.minusDays(31),
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = childWithRecentPlacement.id,
                    unitId = daycare.id,
                    startDate = today.minusDays(100),
                    endDate = today.minusDays(30),
                ),
            )
            tx.insertDocument(
                ChildDocumentId(UUID.randomUUID()),
                childWithRecentPlacement.id,
                templateId,
            )
            tx.insertDocument(documentWithoutPlacementsId, childWithoutPlacements.id, templateId)
        }

        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30)

        assertEquals(
            setOf(documentId, documentWithoutPlacementsId),
            getScheduledArchivalJobs().toSet(),
        )
    }

    @Test
    fun `respects archival limit when specified`() {
        // Create 5 documents eligible for archival
        insertTemplateAndDocument(today.minusDays(40), archiveExternally = true)
        db.transaction { tx ->
            repeat(4) {
                tx.insertDocument(ChildDocumentId(UUID.randomUUID()), childId, templateId)
            }
        }

        // Plan with limit of 3
        planChildDocumentArchival(db, clock, asyncJobRunner, delayDays = 30, limit = 3)

        val jobs = getScheduledArchivalJobs()
        assertEquals(3, jobs.size)
    }

    private fun insertTemplateAndDocument(validityEnd: LocalDate?, archiveExternally: Boolean) {
        db.transaction { tx ->
            tx.insert(
                DevDocumentTemplate(
                    id = templateId,
                    name = "Test Template",
                    type = ChildDocumentType.PEDAGOGICAL_REPORT,
                    language = UiLanguage.FI,
                    validity = DateRange(LocalDate.of(2020, 1, 1), validityEnd),
                    content = DocumentTemplateContent(sections = emptyList()),
                    archiveExternally = archiveExternally,
                    processDefinitionNumber = if (archiveExternally) "12.06.01" else null,
                    archiveDurationMonths = if (archiveExternally) 120 else null,
                ),
            )
            tx.insertDocument(documentId, childId, templateId)
        }
    }

    private fun Database.Transaction.insertDocument(
        id: ChildDocumentId,
        childId: ChildId,
        templateId: DocumentTemplateId,
        status: DocumentStatus = DocumentStatus.COMPLETED,
        documentKeys: List<String?> = listOf("key"),
        decisionMaker: EmployeeId? = null,
    ) =
        insert(
            DevChildDocument(
                id = id,
                childId = childId,
                templateId = templateId,
                status = status,
                content = emptyContent,
                modifiedAt = now,
                modifiedBy = userId,
                contentLockedAt = now,
                contentLockedBy = null,
                decisionMaker = decisionMaker,
                decision =
                    decisionMaker?.let {
                        DevChildDocumentDecision(
                            createdBy = it,
                            modifiedBy = it,
                            status = ChildDocumentDecisionStatus.REJECTED,
                            validity = null,
                            daycareId = null,
                        )
                    },
                publishedVersions =
                    documentKeys.mapIndexed { index, documentKey ->
                        DevChildDocumentPublishedVersion(
                            versionNumber = index + 1,
                            createdAt = now,
                            createdBy = userId,
                            publishedContent = emptyContent,
                            documentKey = documentKey,
                        )
                    },
            ),
        )

    private fun getScheduledArchivalJobs(): List<ChildDocumentId> {
        return db.read { tx ->
            tx.createQuery {
                    sql(
                        """
                        SELECT payload->>'documentId' as document_id
                        FROM async_job
                        WHERE type = 'ArchiveChildDocument'
                        ORDER BY id
                        """,
                    )
                }
                .toList<String>()
                .map { ChildDocumentId(UUID.fromString(it)) }
        }
    }
}
