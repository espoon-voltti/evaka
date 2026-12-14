// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.Sensitive
import evaka.core.assistance.PreschoolAssistanceLevel
import evaka.core.shared.domain.FiniteDateRange
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import org.junit.jupiter.api.Test

class EnivelStudentTest {
    private val placementPeriod =
        FiniteDateRange(LocalDate.of(2025, 8, 1), LocalDate.of(2026, 5, 31))

    private fun source(
        firstName: String = "Testi",
        lastName: String = "Lapsi",
        placements: List<EnivelStudentSource.Placement> = emptyList(),
        supportLevels: List<EnivelStudentSource.SupportLevel> = emptyList(),
        supportMeasures: List<EnivelStudentSource.SupportMeasure> = emptyList(),
    ) =
        EnivelStudentSource(
            ssn = Sensitive("010120A123B"),
            firstName = firstName,
            lastName = lastName,
            dateOfBirth = LocalDate.of(2020, 1, 1),
            placements = placements,
            supportLevels = supportLevels,
            supportMeasures = supportMeasures,
        )

    private val placement = EnivelStudentSource.Placement("Yksikkö", placementPeriod, emptyList())

    private fun supportLevel(period: FiniteDateRange) =
        EnivelStudentSource.SupportLevel(PreschoolAssistanceLevel.CHILD_SUPPORT, period)

    private fun buildOk(source: EnivelStudentSource): EnivelStudentResult.Ok =
        assertIs<EnivelStudentResult.Ok>(buildEnivelStudent(source))

    @Test
    fun `a placement without groups is one entry with no group name`() {
        val result =
            buildOk(
                source(
                    placements =
                        listOf(
                            EnivelStudentSource.Placement(
                                "Päiväkoti",
                                placementPeriod,
                                emptyList(),
                            ),
                        ),
                ),
            )

        assertEquals(
            listOf(
                EnivelPlacement("Päiväkoti", null, placementPeriod.start, placementPeriod.end),
            ),
            result.student.prePrimaryPlacements,
        )
        assertEquals(emptyList(), result.truncated)
    }

    @Test
    fun `group placements split a placement and gaps get an entry without a group`() {
        val tiikerit =
            EnivelStudentSource.Group(
                "Tiikerit",
                FiniteDateRange(LocalDate.of(2025, 8, 11), LocalDate.of(2025, 12, 31)),
            )
        val karhut =
            EnivelStudentSource.Group(
                "Karhut",
                FiniteDateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 5, 31)),
            )

        val result =
            buildOk(
                source(
                    placements =
                        listOf(
                            EnivelStudentSource.Placement(
                                "Päiväkoti",
                                placementPeriod,
                                listOf(karhut, tiikerit),
                            ),
                        ),
                ),
            )

        val entries = result.student.prePrimaryPlacements
        assertEquals(
            listOf(
                EnivelPlacement(
                    "Päiväkoti",
                    null,
                    LocalDate.of(2025, 8, 1),
                    LocalDate.of(2025, 8, 10),
                ),
                EnivelPlacement(
                    "Päiväkoti",
                    "Tiikerit",
                    LocalDate.of(2025, 8, 11),
                    LocalDate.of(2025, 12, 31),
                ),
                EnivelPlacement(
                    "Päiväkoti",
                    null,
                    LocalDate.of(2026, 1, 1),
                    LocalDate.of(2026, 1, 31),
                ),
                EnivelPlacement(
                    "Päiväkoti",
                    "Karhut",
                    LocalDate.of(2026, 2, 1),
                    LocalDate.of(2026, 5, 31),
                ),
            ),
            entries,
        )
        assertEquals(placementPeriod.start, entries.first().startDate)
        assertEquals(placementPeriod.end, entries.last().endDate)
        entries.zipWithNext().forEach { (previous, next) ->
            assertEquals(previous.endDate!!.plusDays(1), next.startDate)
        }
    }

    @Test
    fun `support level names`() {
        val expected =
            mapOf(
                PreschoolAssistanceLevel.INTENSIFIED_SUPPORT to "Tehostettu tuki",
                PreschoolAssistanceLevel.SPECIAL_SUPPORT to
                    "Erityinen tuki ilman pidennettyä oppivelvollisuutta",
                PreschoolAssistanceLevel.SPECIAL_SUPPORT_WITH_DECISION_LEVEL_1 to
                    "Erityinen tuki ja pidennetty oppivelvollisuus - muu",
                PreschoolAssistanceLevel.SPECIAL_SUPPORT_WITH_DECISION_LEVEL_2 to
                    "Erityinen tuki ja pidennetty oppivelvollisuus - kehitysvamma 2",
                PreschoolAssistanceLevel.CHILD_SUPPORT to
                    "Lapsikohtainen tuki ilman varhennettua oppivelvollisuutta",
                PreschoolAssistanceLevel.CHILD_SUPPORT_AND_EXTENDED_COMPULSORY_EDUCATION to
                    "Lapsikohtainen tuki ja varhennettu oppivelvollisuus",
                PreschoolAssistanceLevel.CHILD_SUPPORT_AND_OLD_EXTENDED_COMPULSORY_EDUCATION to
                    "Lapsikohtainen tuki ja vanhan mallinen pidennetty oppivelvollisuus - muu",
                PreschoolAssistanceLevel.CHILD_SUPPORT_2_AND_OLD_EXTENDED_COMPULSORY_EDUCATION to
                    "Lapsikohtainen tuki ja vanhan mallinen pidennetty oppivelvollisuus - kehitysvamma 2",
                PreschoolAssistanceLevel.GROUP_SUPPORT to "Ryhmäkohtaiset tukimuodot",
            )

        assertEquals(PreschoolAssistanceLevel.entries.toSet(), expected.keys)
        PreschoolAssistanceLevel.entries.forEach { level ->
            assertEquals(expected.getValue(level), level.enivelName())
            assertFalse(level.enivelName().contains("("))
        }
    }

    @Test
    fun `support that began before pre-primary is cut to start with the placement`() {
        val period = FiniteDateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 9, 30))

        val result =
            buildOk(
                source(
                    placements = listOf(placement),
                    supportLevels = listOf(supportLevel(period)),
                ),
            )

        assertEquals(
            listOf(
                EnivelSupportEntry(
                    PreschoolAssistanceLevel.CHILD_SUPPORT.enivelName(),
                    placementPeriod.start,
                    period.end,
                ),
            ),
            result.student.supportLevels,
        )
    }

    @Test
    fun `support is one entry over adjacent placements and is split by a gap between placements`() {
        val firstYear = FiniteDateRange(LocalDate.of(2024, 8, 1), LocalDate.of(2025, 5, 31))
        val autumn = FiniteDateRange(LocalDate.of(2025, 8, 1), LocalDate.of(2025, 12, 31))
        val spring = FiniteDateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 5, 31))
        val period = FiniteDateRange(LocalDate.of(2024, 1, 1), LocalDate.of(2026, 12, 31))

        val result =
            buildOk(
                source(
                    placements =
                        listOf(firstYear, autumn, spring).map {
                            EnivelStudentSource.Placement("Yksikkö", it, emptyList())
                        },
                    supportLevels = listOf(supportLevel(period)),
                    supportMeasures =
                        listOf(EnivelStudentSource.SupportMeasure(listOf("Avustaja"), period)),
                ),
            )

        val expectedPeriods = listOf(firstYear, FiniteDateRange(autumn.start, spring.end))
        assertEquals(
            expectedPeriods.map {
                EnivelSupportEntry(
                    PreschoolAssistanceLevel.CHILD_SUPPORT.enivelName(),
                    it.start,
                    it.end,
                )
            },
            result.student.supportLevels,
        )
        assertEquals(
            expectedPeriods.map { EnivelSupportEntry("Avustaja", it.start, it.end) },
            result.student.supportMeasures,
        )
    }

    @Test
    fun `support outside the pre-primary placements is not sent`() {
        val beforePlacement = FiniteDateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 7, 31))

        val result =
            buildOk(
                source(
                    placements = listOf(placement),
                    supportLevels = listOf(supportLevel(beforePlacement)),
                    supportMeasures =
                        listOf(
                            EnivelStudentSource.SupportMeasure(listOf("Avustaja"), beforePlacement),
                        ),
                ),
            )

        assertEquals(emptyList(), result.student.supportLevels)
        assertEquals(emptyList(), result.student.supportMeasures)
    }

    @Test
    fun `one support measure entry per option`() {
        val period = FiniteDateRange(LocalDate.of(2025, 9, 1), LocalDate.of(2025, 12, 31))

        val result =
            buildOk(
                source(
                    placements = listOf(placement),
                    supportMeasures =
                        listOf(
                            EnivelStudentSource.SupportMeasure(
                                listOf("Pienennetty ryhmä", "Avustaja"),
                                period,
                            ),
                        ),
                ),
            )

        assertEquals(
            listOf(
                EnivelSupportEntry("Pienennetty ryhmä", period.start, period.end),
                EnivelSupportEntry("Avustaja", period.start, period.end),
            ),
            result.student.supportMeasures,
        )
    }

    @Test
    fun `more than 50 measures are cut to the latest 50 and reported`() {
        val firstStart = placementPeriod.start
        val measures =
            (0L until 60L).map { i ->
                EnivelStudentSource.SupportMeasure(
                    listOf("Tukitoimi $i"),
                    FiniteDateRange(firstStart.plusDays(i), firstStart.plusDays(i)),
                )
            }

        val result = buildOk(source(placements = listOf(placement), supportMeasures = measures))

        assertEquals(50, result.student.supportMeasures.size)
        assertEquals(
            firstStart.plusDays(10),
            result.student.supportMeasures.minOf { it.startDate },
        )
        assertEquals(listOf("supportMeasures"), result.truncated)
    }

    @Test
    fun `a unit name over 200 characters is cut and reported`() {
        val result =
            buildOk(
                source(
                    placements =
                        listOf(
                            EnivelStudentSource.Placement(
                                "Y".repeat(250),
                                placementPeriod,
                                emptyList(),
                            ),
                        ),
                ),
            )

        assertEquals("Y".repeat(200), result.student.prePrimaryPlacements.single().unitName)
        assertEquals(listOf("unitName"), result.truncated)
    }

    @Test
    fun `texts are trimmed and their control characters become spaces`() {
        val result =
            buildOk(
                source(
                    firstName = " Anni\tMaria\n",
                    placements =
                        listOf(
                            EnivelStudentSource.Placement(
                                "Yksikkö\u007fA ",
                                placementPeriod,
                                listOf(EnivelStudentSource.Group(" \t ", placementPeriod)),
                            ),
                        ),
                    supportMeasures =
                        listOf(
                            EnivelStudentSource.SupportMeasure(
                                listOf("Pienennetty\r\nryhmä"),
                                placementPeriod,
                            ),
                        ),
                ),
            )

        assertEquals("Anni Maria", result.student.firstNames)
        assertEquals(
            EnivelPlacement("Yksikkö A", null, placementPeriod.start, placementPeriod.end),
            result.student.prePrimaryPlacements.single(),
        )
        assertEquals("Pienennetty  ryhmä", result.student.supportMeasures.single().name)
        assertEquals(emptyList(), result.truncated)
    }

    @Test
    fun `a blank last name is unsendable`() {
        assertEquals(
            EnivelStudentResult.Unsendable("empty-name"),
            buildEnivelStudent(source(lastName = " \t ")),
        )
    }
}
