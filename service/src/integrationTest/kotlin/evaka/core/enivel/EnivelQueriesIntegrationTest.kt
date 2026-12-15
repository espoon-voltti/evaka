// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.PureJdbiTest
import evaka.core.Sensitive
import evaka.core.assistance.PreschoolAssistanceLevel
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.childdocument.DocumentContent
import evaka.core.document.childdocument.DocumentStatus
import evaka.core.document.childdocument.StatusTransition
import evaka.core.document.childdocument.createPublishedVersionIfNeeded
import evaka.core.document.childdocument.updateChildDocumentStatus
import evaka.core.document.updateTemplateEnivelPush
import evaka.core.placement.PlacementType
import evaka.core.shared.AssistanceActionOptionId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.dev.DevAssistanceAction
import evaka.core.shared.dev.DevAssistanceActionOption
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevChildDocument
import evaka.core.shared.dev.DevChildDocumentPublishedVersion
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevDocumentTemplate
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.DevPreschoolAssistance
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

class EnivelQueriesIntegrationTest : PureJdbiTest(resetDbBeforeEach = true) {
    private val preschoolPeriod =
        FiniteDateRange(LocalDate.of(2025, 8, 1), LocalDate.of(2026, 5, 31))

    // 00:30 in Helsinki is the previous day in UTC, so the document date shows the Helsinki date
    private val completedAt = HelsinkiDateTime.of(LocalDate.of(2026, 5, 29), LocalTime.of(0, 30))
    private val pushedAt = HelsinkiDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(2, 0))
    private val templateName = "Esiopetuksen oppimissuunnitelma"
    private val systemUser = AuthenticatedUser.SystemInternalUser.evakaUserId

    private fun insertChild(ssn: String?): ChildId = db.transaction { tx ->
        tx.insert(DevPerson(ssn = ssn, dateOfBirth = LocalDate.of(2020, 3, 4)), DevPersonType.CHILD)
    }

    @Test
    fun `student source has the pre-primary placements with unit and group names and not the daycare placement`() {
        val childId = insertChild("040320A123B")
        db.transaction { tx ->
            val areaId = tx.insert(DevCareArea())
            val daycareUnitId = tx.insert(DevDaycare(areaId = areaId, name = "Päiväkoti"))
            val preschoolUnitId = tx.insert(DevDaycare(areaId = areaId, name = "Esikoulu"))
            tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = daycareUnitId,
                    type = PlacementType.DAYCARE,
                    startDate = LocalDate.of(2023, 8, 1),
                    endDate = LocalDate.of(2025, 7, 31),
                ),
            )
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = childId,
                        unitId = preschoolUnitId,
                        type = PlacementType.PRESCHOOL_DAYCARE,
                        startDate = preschoolPeriod.start,
                        endDate = preschoolPeriod.end,
                    ),
                )
            val groupId = tx.insert(DevDaycareGroup(daycareId = preschoolUnitId, name = "Tiikerit"))
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = groupId,
                    startDate = LocalDate.of(2025, 8, 11),
                    endDate = preschoolPeriod.end,
                ),
            )
        }

        val source = assertNotNull(db.read { it.getEnivelStudentSource(childId) })

        assertEquals("040320A123B", source.ssn.value)
        assertEquals(LocalDate.of(2020, 3, 4), source.dateOfBirth)
        assertEquals(
            listOf(
                EnivelStudentSource.Placement(
                    unitName = "Esikoulu",
                    period = preschoolPeriod,
                    groups =
                        listOf(
                            EnivelStudentSource.Group(
                                "Tiikerit",
                                FiniteDateRange(LocalDate.of(2025, 8, 11), preschoolPeriod.end),
                            ),
                        ),
                ),
            ),
            source.placements,
        )
    }

    @Test
    fun `support before the first pre-primary placement is left out and support during it is included`() {
        val childId = insertChild("040320A123B")
        val duringPreschool = FiniteDateRange(LocalDate.of(2025, 7, 1), LocalDate.of(2025, 9, 30))
        val beforePreschool = FiniteDateRange(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))
        db.transaction { tx ->
            val areaId = tx.insert(DevCareArea())
            val unitId = tx.insert(DevDaycare(areaId = areaId))
            tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = unitId,
                    type = PlacementType.PRESCHOOL,
                    startDate = preschoolPeriod.start,
                    endDate = preschoolPeriod.end,
                ),
            )
            tx.insert(
                DevPreschoolAssistance(
                    childId = childId,
                    validDuring = beforePreschool,
                    level = PreschoolAssistanceLevel.INTENSIFIED_SUPPORT,
                ),
            )
            tx.insert(
                DevPreschoolAssistance(
                    childId = childId,
                    validDuring = duringPreschool,
                    level = PreschoolAssistanceLevel.CHILD_SUPPORT,
                ),
            )
            tx.insert(
                DevAssistanceActionOption(
                    id = AssistanceActionOptionId(UUID.randomUUID()),
                    value = "ENIVEL_TEST_OPTION",
                    nameFi = "Avustaja",
                ),
            )
            tx.insert(
                DevAssistanceAction(
                    childId = childId,
                    startDate = beforePreschool.start,
                    endDate = beforePreschool.end,
                    actions = setOf("ENIVEL_TEST_OPTION"),
                ),
            )
            tx.insert(
                DevAssistanceAction(
                    childId = childId,
                    startDate = duringPreschool.start,
                    endDate = duringPreschool.end,
                    actions = setOf("ENIVEL_TEST_OPTION"),
                    otherAction = "Ei lueta",
                ),
            )
        }

        val source = assertNotNull(db.read { it.getEnivelStudentSource(childId) })

        assertEquals(
            listOf(
                EnivelStudentSource.SupportLevel(
                    PreschoolAssistanceLevel.CHILD_SUPPORT,
                    duringPreschool,
                ),
            ),
            source.supportLevels,
        )
        assertEquals(
            listOf(EnivelStudentSource.SupportMeasure(listOf("Avustaja"), duringPreschool)),
            source.supportMeasures,
        )
    }

    @Test
    fun `a pre-primary placement without a group placement has no groups`() {
        val childId = insertChild("040320A123B")
        db.transaction { tx ->
            val areaId = tx.insert(DevCareArea())
            val unitId = tx.insert(DevDaycare(areaId = areaId, name = "Esikoulu"))
            tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = unitId,
                    type = PlacementType.PRESCHOOL,
                    startDate = preschoolPeriod.start,
                    endDate = preschoolPeriod.end,
                ),
            )
        }

        val source = assertNotNull(db.read { it.getEnivelStudentSource(childId) })

        assertEquals(emptyList(), source.placements.single().groups)
    }

    @Test
    fun `a child without a henkilötunnus has no source`() {
        val childId = insertChild(ssn = null)

        assertNull(db.read { it.getEnivelStudentSource(childId) })
    }

    @Test
    fun `a child with a non-disclosure order and a deceased child are not candidates and have no source`() {
        val today = LocalDate.of(2026, 6, 1)
        val (withNonDisclosure, deceased) =
            db.transaction { tx ->
                val areaId = tx.insert(DevCareArea())
                val unitId = tx.insert(DevDaycare(areaId = areaId))
                listOf(
                        DevPerson(ssn = "010120A111A", restrictedDetailsEnabled = true),
                        DevPerson(ssn = "010120A222B", dateOfDeath = today.minusDays(1)),
                    )
                    .map { person ->
                        val childId = tx.insert(person, DevPersonType.CHILD)
                        tx.insert(
                            DevPlacement(
                                childId = childId,
                                unitId = unitId,
                                type = PlacementType.PRESCHOOL,
                                startDate = preschoolPeriod.start,
                                endDate = preschoolPeriod.end,
                            ),
                        )
                        childId
                    }
            }

        assertEquals(emptyList(), db.read { it.getEnivelCandidates(today) })
        assertNull(db.read { it.getEnivelStudentSource(withNonDisclosure) })
        assertNull(db.read { it.getEnivelStudentSource(deceased) })
    }

    @Test
    fun `candidates are children with a henkilötunnus and a recent pre-primary placement`() {
        val today = LocalDate.of(2026, 6, 1)
        val inPreschoolNow = insertChild("010120A111A")
        val preschoolEnded11MonthsAgo = insertChild("010120A222B")
        val preschoolEnded13MonthsAgo = insertChild("010120A333C")
        val daycareOnly = insertChild("010120A444D")
        val withoutSsn = insertChild(ssn = null)
        db.transaction { tx ->
            val areaId = tx.insert(DevCareArea())
            val unitId = tx.insert(DevDaycare(areaId = areaId))
            fun placement(childId: ChildId, type: PlacementType, start: LocalDate, end: LocalDate) =
                tx.insert(
                    DevPlacement(
                        childId = childId,
                        unitId = unitId,
                        type = type,
                        startDate = start,
                        endDate = end,
                    ),
                )
            placement(
                inPreschoolNow,
                PlacementType.PRESCHOOL_DAYCARE,
                LocalDate.of(2025, 8, 1),
                LocalDate.of(2026, 7, 31),
            )
            placement(
                preschoolEnded11MonthsAgo,
                PlacementType.PRESCHOOL,
                LocalDate.of(2024, 8, 1),
                today.minusMonths(11),
            )
            placement(
                preschoolEnded13MonthsAgo,
                PlacementType.PRESCHOOL,
                LocalDate.of(2024, 3, 1),
                today.minusMonths(13),
            )
            placement(
                daycareOnly,
                PlacementType.DAYCARE,
                LocalDate.of(2025, 8, 1),
                LocalDate.of(2026, 7, 31),
            )
            placement(
                withoutSsn,
                PlacementType.PRESCHOOL,
                LocalDate.of(2025, 8, 1),
                LocalDate.of(2026, 7, 31),
            )
        }

        val candidates = db.read { it.getEnivelCandidates(today) }

        assertEquals(
            setOf(
                EnivelCandidate(inPreschoolNow, Sensitive("010120A111A")),
                EnivelCandidate(preschoolEnded11MonthsAgo, Sensitive("010120A222B")),
            ),
            candidates.toSet(),
        )
    }

    private fun insertTemplate(enivelPush: Boolean): DocumentTemplateId = db.transaction { tx ->
        tx.insert(
            DevDocumentTemplate(
                name = templateName,
                validity = DateRange(LocalDate.of(2025, 8, 1), null),
                content = DocumentTemplateContent(sections = emptyList()),
                enivelPush = enivelPush,
            ),
        )
    }

    /** [documentKeys] gives one published version per key, numbered from 1. */
    private fun insertDocument(
        childId: ChildId,
        templateId: DocumentTemplateId,
        status: DocumentStatus = DocumentStatus.COMPLETED,
        documentKeys: List<String?> = listOf("child-documents/v1"),
    ): ChildDocumentId = db.transaction { tx ->
        tx.insert(
            DevChildDocument(
                status = status,
                childId = childId,
                templateId = templateId,
                content = DocumentContent(answers = emptyList()),
                modifiedAt = completedAt,
                modifiedBy = systemUser,
                statusModifiedAt = completedAt,
                contentLockedAt = completedAt,
                contentLockedBy = null,
                publishedVersions =
                    documentKeys.mapIndexed { index, key ->
                        DevChildDocumentPublishedVersion(
                            versionNumber = index + 1,
                            createdAt = completedAt,
                            createdBy = systemUser,
                            publishedContent = DocumentContent(answers = emptyList()),
                            documentKey = key,
                        )
                    },
            ),
        )
    }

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
            // The content did not change, so completing again creates no new published version
            assertNull(tx.createPublishedVersionIfNeeded(id, at, systemUser))
        }
    }

    @Test
    fun `a completed document of a flagged template is due`() {
        val childId = insertChild("040320A123B")
        val otherChildId = insertChild("040320A456C")
        val templateId = insertTemplate(enivelPush = true)
        val documentId =
            insertDocument(
                childId,
                templateId,
                documentKeys = listOf("child-documents/v1", "child-documents/v2"),
            )
        insertDocument(otherChildId, templateId)

        assertEquals(
            listOf(
                EnivelDueDocument(
                    id = documentId,
                    title = templateName,
                    documentDate = LocalDate.of(2026, 5, 29),
                    versionNumber = 2,
                    documentKey = "child-documents/v2",
                ),
            ),
            db.read { it.getChildDocumentsDueForEnivel(childId) },
        )
    }

    @Test
    fun `a draft, a document of an unflagged template and a document without a PDF are not due`() {
        val childId = insertChild("040320A123B")
        val flaggedTemplateId = insertTemplate(enivelPush = true)
        val unflaggedTemplateId = insertTemplate(enivelPush = false)
        insertDocument(childId, flaggedTemplateId, status = DocumentStatus.DRAFT)
        insertDocument(childId, unflaggedTemplateId)
        // An older version has a PDF, but the latest one's PDF has not been generated yet
        insertDocument(
            childId,
            flaggedTemplateId,
            documentKeys = listOf("child-documents/v1", null),
        )

        assertEquals(emptyList(), db.read { it.getChildDocumentsDueForEnivel(childId) })
    }

    @Test
    fun `a pushed document is not due again`() {
        val childId = insertChild("040320A123B")
        val documentId = insertDocument(childId, insertTemplate(enivelPush = true))
        db.transaction { it.markChildDocumentPushedToEnivel(documentId, 1, pushedAt) }

        assertEquals(emptyList(), db.read { it.getChildDocumentsDueForEnivel(childId) })
    }

    @Test
    fun `a pushed document is due again after it is reopened and completed again`() {
        val childId = insertChild("040320A123B")
        val documentId = insertDocument(childId, insertTemplate(enivelPush = true))
        db.transaction { it.markChildDocumentPushedToEnivel(documentId, 1, pushedAt) }

        reopenAndComplete(documentId, pushedAt.plusDays(1))

        assertEquals(
            listOf(
                EnivelDueDocument(
                    id = documentId,
                    title = templateName,
                    documentDate = LocalDate.of(2026, 6, 2),
                    versionNumber = 1,
                    documentKey = "child-documents/v1",
                ),
            ),
            db.read { it.getChildDocumentsDueForEnivel(childId) },
        )

        // Pushing it again replaces the earlier push record
        db.transaction { it.markChildDocumentPushedToEnivel(documentId, 1, pushedAt.plusDays(2)) }
        assertEquals(emptyList(), db.read { it.getChildDocumentsDueForEnivel(childId) })
    }

    @Test
    fun `a pushed document with a newer published version is due again`() {
        val childId = insertChild("040320A123B")
        // Completed before the push, so only the version number shows the change
        val documentId =
            insertDocument(
                childId,
                insertTemplate(enivelPush = true),
                documentKeys = listOf("child-documents/v1", "child-documents/v2"),
            )
        db.transaction { it.markChildDocumentPushedToEnivel(documentId, 1, pushedAt) }

        assertEquals(
            listOf(2 to "child-documents/v2"),
            db.read { it.getChildDocumentsDueForEnivel(childId) }
                .map { it.versionNumber to it.documentKey },
        )
    }

    @Test
    fun `turning the flag off stops a re-completed document from being due and leaves the push record`() {
        val childId = insertChild("040320A123B")
        val templateId = insertTemplate(enivelPush = true)
        val documentId = insertDocument(childId, templateId)
        db.transaction { it.markChildDocumentPushedToEnivel(documentId, 1, pushedAt) }

        db.transaction { it.updateTemplateEnivelPush(templateId, enabled = false) }
        reopenAndComplete(documentId, pushedAt.plusDays(1))

        assertEquals(emptyList(), db.read { it.getChildDocumentsDueForEnivel(childId) })
        assertEquals(
            1 to pushedAt,
            db.read { tx ->
                tx.createQuery {
                        sql(
                            """
SELECT published_version_number, pushed_at
FROM enivel_child_document_push
WHERE child_document_id = ${bind(documentId)}
""",
                        )
                    }
                    .exactlyOne {
                        column<Int>("published_version_number") to
                            column<HelsinkiDateTime>("pushed_at")
                    }
            },
        )
    }
}
