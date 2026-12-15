// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.Sensitive
import evaka.core.assistance.PreschoolAssistanceLevel
import evaka.core.placement.PlacementType
import evaka.core.shared.data.DateSet
import evaka.core.shared.domain.FiniteDateRange
import java.time.LocalDate

val enivelPrePrimaryPlacementTypes: Set<PlacementType> =
    setOf(
        PlacementType.PRESCHOOL,
        PlacementType.PRESCHOOL_DAYCARE,
        PlacementType.PRESCHOOL_CLUB,
        PlacementType.PREPARATORY,
        PlacementType.PREPARATORY_DAYCARE,
    )

private const val MAX_LIST_SIZE = 50
private const val MAX_TEXT_LENGTH = 200

data class EnivelPlacement(
    val unitName: String,
    val groupName: String?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
)

data class EnivelSupportEntry(val name: String, val startDate: LocalDate, val endDate: LocalDate?)

data class EnivelStudent(
    val socialSecurityNumber: Sensitive<String>,
    val firstNames: String,
    val lastName: String,
    val dateOfBirth: LocalDate,
    val prePrimaryPlacements: List<EnivelPlacement>,
    val supportLevels: List<EnivelSupportEntry>,
    val supportMeasures: List<EnivelSupportEntry>,
)

fun PreschoolAssistanceLevel.enivelName(): String =
    when (this) {
        PreschoolAssistanceLevel.INTENSIFIED_SUPPORT -> "Tehostettu tuki"
        PreschoolAssistanceLevel.SPECIAL_SUPPORT ->
            "Erityinen tuki ilman pidennettyä oppivelvollisuutta"
        PreschoolAssistanceLevel.SPECIAL_SUPPORT_WITH_DECISION_LEVEL_1 ->
            "Erityinen tuki ja pidennetty oppivelvollisuus - muu"
        PreschoolAssistanceLevel.SPECIAL_SUPPORT_WITH_DECISION_LEVEL_2 ->
            "Erityinen tuki ja pidennetty oppivelvollisuus - kehitysvamma 2"
        PreschoolAssistanceLevel.CHILD_SUPPORT ->
            "Lapsikohtainen tuki ilman varhennettua oppivelvollisuutta"
        PreschoolAssistanceLevel.CHILD_SUPPORT_AND_EXTENDED_COMPULSORY_EDUCATION ->
            "Lapsikohtainen tuki ja varhennettu oppivelvollisuus"
        PreschoolAssistanceLevel.CHILD_SUPPORT_AND_OLD_EXTENDED_COMPULSORY_EDUCATION ->
            "Lapsikohtainen tuki ja vanhan mallinen pidennetty oppivelvollisuus - muu"
        PreschoolAssistanceLevel.CHILD_SUPPORT_2_AND_OLD_EXTENDED_COMPULSORY_EDUCATION ->
            "Lapsikohtainen tuki ja vanhan mallinen pidennetty oppivelvollisuus - kehitysvamma 2"
        PreschoolAssistanceLevel.GROUP_SUPPORT -> "Ryhmäkohtaiset tukimuodot"
    }

data class EnivelStudentSource(
    val ssn: Sensitive<String>,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: LocalDate,
    val placements: List<Placement>,
    val supportLevels: List<SupportLevel>,
    val supportMeasures: List<SupportMeasure>,
) {
    data class Placement(val unitName: String, val period: FiniteDateRange, val groups: List<Group>)

    data class Group(val name: String, val period: FiniteDateRange)

    data class SupportLevel(val level: PreschoolAssistanceLevel, val period: FiniteDateRange)

    data class SupportMeasure(val optionNames: List<String>, val period: FiniteDateRange)
}

sealed interface EnivelStudentResult {
    /** [truncated] names the fields that were cut to fit eNivel's limits; it never holds values. */
    data class Ok(val student: EnivelStudent, val truncated: List<String>) : EnivelStudentResult

    /** [reason] is a fixed code, never personal data. */
    data class Unsendable(val reason: String) : EnivelStudentResult
}

private val controlCharacters = Regex("[\\u0000-\\u001f\\u007f]")

/** The text trimmed, with a space in place of each control character, which eNivel refuses. */
internal fun String.withoutControlCharacters(): String = replace(controlCharacters, " ").trim()

fun buildEnivelStudent(source: EnivelStudentSource): EnivelStudentResult {
    val firstNames = source.firstName.withoutControlCharacters()
    val lastName = source.lastName.withoutControlCharacters()
    if (firstNames.isEmpty() || lastName.isEmpty()) {
        return EnivelStudentResult.Unsendable("empty-name")
    }

    val truncated = LinkedHashSet<String>()

    fun text(field: String, value: String): String {
        val text = value.withoutControlCharacters()
        if (text.length > MAX_TEXT_LENGTH) truncated.add(field)
        return text.take(MAX_TEXT_LENGTH)
    }

    fun <T> limited(field: String, entries: List<T>, startDate: (T) -> LocalDate): List<T> =
        if (entries.size > MAX_LIST_SIZE) {
            truncated.add(field)
            entries.sortedByDescending(startDate).take(MAX_LIST_SIZE).sortedBy(startDate)
        } else entries

    val placements =
        source.placements
            .flatMap { placement ->
                val groupEntries =
                    placement.groups.mapNotNull { group ->
                        group.period.intersection(placement.period)?.let { group.name to it }
                    }
                val gaps = placement.period.complement(groupEntries.map { it.second })
                (groupEntries + gaps.map { null to it }).map { (groupName, period) ->
                    EnivelPlacement(
                        unitName = placement.unitName,
                        groupName = groupName,
                        startDate = period.start,
                        endDate = period.end,
                    )
                }
            }
            .sortedBy { it.startDate }
    // Support is sent for the pre-primary time only: a period that began in the daycare years
    // is cut to the placements
    val prePrimaryTime = DateSet.of(source.placements.map { it.period })
    fun supportEntries(name: String, period: FiniteDateRange): List<EnivelSupportEntry> =
        prePrimaryTime
            .intersection(listOf(period))
            .ranges()
            .map { EnivelSupportEntry(name, it.start, it.end) }
            .toList()
    val supportLevels =
        source.supportLevels.flatMap { supportEntries(it.level.enivelName(), it.period) }
    val supportMeasures =
        source.supportMeasures.flatMap { measure ->
            measure.optionNames.flatMap { supportEntries(it, measure.period) }
        }

    val student =
        EnivelStudent(
            socialSecurityNumber = source.ssn,
            firstNames = text("firstNames", firstNames),
            lastName = text("lastName", lastName),
            dateOfBirth = source.dateOfBirth,
            prePrimaryPlacements =
                limited("prePrimaryPlacements", placements) { it.startDate }
                    .map {
                        it.copy(
                            unitName = text("unitName", it.unitName),
                            groupName =
                                it.groupName
                                    ?.let { name -> text("groupName", name) }
                                    ?.ifEmpty { null },
                        )
                    },
            supportLevels = limited("supportLevels", supportLevels) { it.startDate },
            supportMeasures =
                limited("supportMeasures", supportMeasures) { it.startDate }
                    .map { it.copy(name = text("supportMeasureName", it.name)) },
        )
    return EnivelStudentResult.Ok(student, truncated.toList())
}
