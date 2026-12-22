// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.absence

import evaka.core.attendance.ChildAttendanceRow
import evaka.core.attendance.getChildAttendances
import evaka.core.dailyservicetimes.DailyServiceTimeRow
import evaka.core.dailyservicetimes.DailyServiceTimes
import evaka.core.dailyservicetimes.toDailyServiceTimes
import evaka.core.placement.PlacementType
import evaka.core.reservations.Reservation
import evaka.core.shared.AbsenceId
import evaka.core.shared.AttendanceReservationId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.GroupId
import evaka.core.shared.HolidayQuestionnaireId
import evaka.core.shared.PersonId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.db.QuerySql
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeRange
import evaka.core.user.EvakaUserType
import java.time.LocalDate
import org.jdbi.v3.core.mapper.Nested

data class AbsenceUpsert(
    val childId: ChildId,
    val date: LocalDate,
    val category: AbsenceCategory,
    val absenceType: AbsenceType,
)

/** Fails if any of the absences already exists */
@IgnorableReturnValue
fun Database.Transaction.insertAbsences(
    now: HelsinkiDateTime,
    userId: EvakaUserId,
    absences: List<AbsenceUpsert>,
): List<AbsenceId> =
    prepareBatch(absences) {
            sql(
                """
INSERT INTO absence (child_id, date, category, absence_type, modified_by, modified_at)
VALUES (${bind { it.childId }}, ${bind { it.date }}, ${bind { it.category }}, ${bind { it.absenceType }}, ${bind(userId)}, ${bind(now)})
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

/** Updates the details if an absence already exists */
fun Database.Transaction.upsertAbsences(
    now: HelsinkiDateTime,
    userId: EvakaUserId,
    absences: List<AbsenceUpsert>,
): List<AbsenceId> =
    prepareBatch(absences) {
            sql(
                """
INSERT INTO absence (child_id, date, category, absence_type, modified_by, modified_at)
VALUES (${bind { it.childId }}, ${bind { it.date }}, ${bind { it.category }}, ${bind { it.absenceType }}, ${bind(userId)}, ${bind(now)})
ON CONFLICT (child_id, date, category)
DO UPDATE SET absence_type = ${bind { it.absenceType }}, modified_by = ${bind(userId)}, modified_at = ${bind(now)}
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

/** If the absence already exists, updates only if was generated */
@IgnorableReturnValue
fun Database.Transaction.upsertGeneratedAbsences(
    now: HelsinkiDateTime,
    absences: List<AbsenceUpsert>,
): List<AbsenceId> {
    if (absences.isEmpty()) return emptyList()

    val childId = absences.map { it.childId }.toSet().also { assert(it.size == 1) }.first()

    // delete reservations
    execute {
        sql(
            """
        DELETE FROM attendance_reservation
        WHERE child_id = ${bind(childId)} AND date = ANY (${bind(absences.map { it.date }.distinct())})
    """,
        )
    }

    return prepareBatch(absences) {
            sql(
                """
INSERT INTO absence AS a (child_id, date, category, absence_type, modified_by, modified_at)
VALUES (${bind { it.childId }}, ${bind { it.date }}, ${bind { it.category }}, ${bind { it.absenceType }}, ${bind(AuthenticatedUser.SystemInternalUser.evakaUserId)}, ${bind(now)})
ON CONFLICT (child_id, date, category)
DO UPDATE SET absence_type = ${bind { it.absenceType }}, modified_at = ${bind(now)} WHERE a.modified_by = ${bind(AuthenticatedUser.SystemInternalUser.evakaUserId)}
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()
}

data class FullDayAbsenseUpsert(
    val childId: ChildId,
    val date: LocalDate,
    val absenceTypeBillable: AbsenceType,
    val absenceTypeNonbillable: AbsenceType,
    val questionnaireId: HolidayQuestionnaireId? = null,
)

/**
 * Creates absences for all absences categories of the child's placement on the given date ("full
 * day absence"). Does nothing if an absence already exists on the given date.
 */
@IgnorableReturnValue
fun Database.Transaction.upsertFullDayAbsences(
    userId: EvakaUserId,
    now: HelsinkiDateTime,
    absenceInserts: List<FullDayAbsenseUpsert>,
): List<AbsenceId> =
    prepareBatch(absenceInserts) {
            sql(
                """
INSERT INTO absence (child_id, date, category, absence_type, modified_at, modified_by, questionnaire_id)
SELECT
    ${bind { it.childId }},
    ${bind { it.date }},
    category,
    CASE category
        WHEN 'BILLABLE' THEN ${bind { it.absenceTypeBillable }}
        WHEN 'NONBILLABLE' THEN ${bind { it.absenceTypeNonbillable }}
    END,
    ${bind(now)},
    ${bind(userId)},
    ${bind { it.questionnaireId }}
FROM (
    SELECT unnest(absence_categories(type)) AS category
    FROM placement
    WHERE child_id = ${bind { it.childId }} AND ${bind { it.date }} BETWEEN start_date AND end_date
) care_type
ON CONFLICT DO NOTHING
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

data class Presence(val childId: ChildId, val date: LocalDate, val category: AbsenceCategory)

fun Database.Transaction.batchDeleteAbsences(deletions: List<Presence>): List<AbsenceId> =
    prepareBatch(deletions) {
            sql(
                """
DELETE FROM absence
WHERE category = ${bind { it.category }} AND date = ${bind { it.date }} AND child_id = ${bind { it.childId }}
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

fun Database.Transaction.deleteAbsencesFromHolidayPeriodDates(
    deletions: List<Pair<ChildId, LocalDate>>,
): List<AbsenceId> =
    prepareBatch(deletions) {
            sql(
                """
DELETE FROM absence
WHERE child_id = ${bind { (childId, _) -> childId }}
AND date = ${bind { (_, date) -> date }}
AND EXISTS (SELECT 1 FROM holiday_period WHERE period @> date)
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

data class HolidayReservationCreate(val childId: ChildId, val date: LocalDate)

fun Database.Transaction.addMissingHolidayReservations(
    createdBy: EvakaUserId,
    additions: List<HolidayReservationCreate>,
): List<AttendanceReservationId> =
    prepareBatch(additions) {
            sql(
                """
INSERT INTO attendance_reservation (child_id, date, start_time, end_time, created_by)
SELECT ${bind { it.childId }}, ${bind { it.date }}, NULL, NULL, ${bind(createdBy)}
WHERE
    EXISTS (SELECT 1 FROM holiday_period WHERE period @> ${bind { it.date }}) AND
    EXISTS (
        SELECT 1 FROM placement pl
        WHERE pl.child_id = ${bind { it.childId }}
        AND daterange(pl.start_date, pl.end_date, '[]') @> ${bind { it.date }}
        AND pl.type = ANY(${bind(PlacementType.requiringAttendanceReservations)})
    ) AND
    NOT EXISTS (SELECT 1 FROM attendance_reservation WHERE child_id = ${bind { it.childId }} AND date = ${bind { it.date }})
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

@IgnorableReturnValue
fun Database.Transaction.deleteChildAbsences(
    childId: ChildId,
    date: LocalDate,
    categories: Set<AbsenceCategory> = AbsenceCategory.entries.toSet(),
): List<AbsenceId> = createUpdate {
    sql(
        """
DELETE FROM absence
WHERE child_id = ${bind(childId)} AND date = ${bind(date)} AND category = ANY(${bind(categories)})
RETURNING id
    """,
    )
}
    .executeAndReturnGeneratedKeys()
    .toList()

@IgnorableReturnValue
fun Database.Transaction.deleteOldGeneratedAbsencesInRange(
    now: HelsinkiDateTime,
    childId: ChildId,
    range: DateRange,
): List<AbsenceId> = createQuery {
    sql(
        """
DELETE FROM absence
WHERE
    child_id = ${bind(childId)} AND
    between_start_and_end(${bind(range)}, date) AND
    modified_by = ${bind(AuthenticatedUser.SystemInternalUser.evakaUserId)} AND
    modified_at < ${bind(now)}
RETURNING id
""",
    )
}
    .toList()

/**
 * A citizen is allowed to edit:
 * - absences added by a citizen
 * - other than FREE_ABSENCE
 * - not generated by questionnaire
 */
fun Database.Transaction.clearOldCitizenEditableAbsences(
    childDatePairs: List<Pair<ChildId, LocalDate>>,
    reservableRange: FiniteDateRange,
): List<AbsenceId> =
    prepareBatch(childDatePairs) {
            sql(
                """
DELETE FROM absence a
WHERE child_id = ${bind { (childId, _) -> childId }}
AND date = ${bind { (_, date) -> date }}
AND absence_type <> 'FREE_ABSENCE'::absence_type
AND questionnaire_id IS NULL
-- Planned absences cannot be deleted from confirmed range
AND (${bind(reservableRange)} @> date OR absence_type <> 'PLANNED_ABSENCE'::absence_type)
AND modified_by IN (SELECT id FROM evaka_user where type = 'CITIZEN')
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

fun Database.Transaction.clearOldAbsences(
    childDatePairs: List<Pair<ChildId, LocalDate>>,
): List<AbsenceId> =
    prepareBatch(childDatePairs) {
            sql(
                """
DELETE FROM absence a
WHERE child_id = ${bind { (childId, _) -> childId }}
AND date = ${bind { (_, date) -> date }}
RETURNING id
""",
            )
        }
        .executeAndReturn()
        .toList()

fun Database.Transaction.deleteAllCitizenEditableAbsencesInRange(range: FiniteDateRange) {
    createUpdate {
        sql(
            """
DELETE FROM absence
WHERE between_start_and_end(${bind(range)}, date)
AND absence_type <> 'FREE_ABSENCE'::absence_type
AND questionnaire_id IS NULL
AND modified_by IN (SELECT id FROM evaka_user where type = 'CITIZEN')
""",
        )
    }
        .execute()
}

fun Database.Read.absenceExists(
    date: LocalDate,
    childId: ChildId,
    category: AbsenceCategory,
    type: AbsenceType,
): Boolean = createQuery {
    sql(
        """
SELECT exists(
    SELECT 1 FROM absence
    WHERE child_id = ${bind(childId)}
        AND date = ${bind(date)}
        AND category = ${bind(category)}
        AND absence_type = ${bind(type)}
)""",
    )
}
    .exactlyOne()

fun Database.Read.getGroupName(groupId: GroupId): String? = createQuery {
    sql(
        """
SELECT daycare_group.name
FROM daycare_group
WHERE id = ${bind(groupId)}
""",
    )
}
    .exactlyOneOrNull()

fun Database.Read.getDaycareIdByGroup(groupId: GroupId): DaycareId = createQuery {
    sql(
        """
SELECT daycare.id
FROM daycare_group
LEFT JOIN daycare ON daycare_group.daycare_id = daycare.id
WHERE daycare_group.id = ${bind(groupId)}
""",
    )
}
    .exactlyOne()

private fun placementsQuery(range: FiniteDateRange, groupId: GroupId) = QuerySql {
    sql(
        """
SELECT p.child_id, daterange(p.start_date, p.end_date, '[]') * daterange(gp.start_date, gp.end_date, '[]') AS date_range, p.type
FROM daycare_group_placement AS gp
JOIN placement p ON gp.daycare_placement_id = p.id AND daterange(p.start_date, p.end_date, '[]') && daterange(gp.start_date, gp.end_date, '[]')
WHERE daterange(p.start_date, p.end_date, '[]') && ${bind(range)}
AND daterange(gp.start_date, gp.end_date, '[]') && ${bind(range)}
AND gp.daycare_group_id = ${bind(groupId)}

UNION ALL

SELECT bc.child_id, daterange(p.start_date, p.end_date, '[]') * daterange(bc.start_date, bc.end_date, '[]') AS date_range, p.type
FROM backup_care bc
JOIN placement p ON bc.child_id = p.child_id AND daterange(bc.start_date, bc.end_date, '[]') && daterange(p.start_date, p.end_date, '[]')
WHERE daterange(p.start_date, p.end_date, '[]') && ${bind(range)}
AND daterange(bc.start_date, bc.end_date, '[]') && ${bind(range)}
AND group_id = ${bind(groupId)}
""",
    )
}

data class Child(
    val id: ChildId,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: LocalDate,
)

fun Database.Read.getPlacementsByRange(
    groupId: GroupId,
    range: FiniteDateRange,
): Map<Child, List<AbsencePlacement>> {
    data class QueryResult(
        @Nested("child") val child: Child,
        val range: FiniteDateRange,
        val placementType: PlacementType,
        val dailyPreschoolTime: TimeRange?,
        val dailyPreparatoryTime: TimeRange?,
    )
    return createQuery {
        sql(
            """
WITH all_placements AS (
  ${subquery(placementsQuery(range, groupId))}
)
SELECT
  all_placements.date_range AS range,
  all_placements.child_id,
  placement.type AS placement_type,
  daycare.daily_preschool_time,
  daycare.daily_preparatory_time,
  person.first_name AS child_first_name,
  person.last_name AS child_last_name,
  person.date_of_birth AS child_date_of_birth
FROM all_placements
JOIN person ON person.id = all_placements.child_id
JOIN placement ON placement.child_id = all_placements.child_id AND daterange(placement.start_date, placement.end_date, '[]') && all_placements.date_range
JOIN daycare ON daycare.id = placement.unit_id
""",
        )
    }
        .toList<QueryResult>()
        .groupBy { it.child }
        .map { (child, queryResults) ->
            child to
                queryResults.map {
                    AbsencePlacement(
                        it.range,
                        it.placementType,
                        it.dailyPreschoolTime,
                        it.dailyPreparatoryTime,
                    )
                }
        }
        .toMap()
}

fun Database.Read.getAbsences(where: Predicate): List<Absence> = createQuery {
    sql(
        """
SELECT
    a.child_id,
    a.date,
    a.absence_type,
    a.category,
    eu.type <> 'CITIZEN' AS modified_by_staff,
    eu.name AS modified_by_name,
    a.modified_at,
    a.questionnaire_id IS NOT NULL AS belongs_to_questionnaire
FROM absence a
JOIN evaka_user eu ON eu.id = a.modified_by
WHERE ${predicate(where.forTable("a"))}
""",
    )
}
    .toList()

fun Database.Read.getAbsencesInGroupByRange(
    groupId: GroupId,
    range: FiniteDateRange,
): Map<Pair<ChildId, LocalDate>, List<Absence>> =
    getAbsences(
            Predicate {
                where(
                    """
$it.child_id IN (SELECT child_id FROM (${subquery(placementsQuery(range, groupId))}) p) AND
between_start_and_end(${bind(range)}, $it.date)
""",
                )
            },
        )
        .groupBy { it.childId to it.date }

fun Database.Read.getAbsencesOfChildByRange(childId: ChildId, range: DateRange): List<Absence> =
    getAbsences(
        Predicate {
            where(
                "between_start_and_end(${bind(range)}, $it.date) AND $it.child_id = ${bind(childId)}",
            )
        },
    )

fun Database.Read.getAbsencesOfChildrenByRange(
    childIds: Set<ChildId>,
    range: DateRange,
): List<Absence> =
    getAbsences(
        Predicate {
            where(
                "between_start_and_end(${bind(range)}, $it.date) AND $it.child_id = ANY(${bind(childIds)})",
            )
        },
    )

fun Database.Read.getAbsencesOfChildByDate(childId: ChildId, date: LocalDate): List<Absence> =
    getAbsences(Predicate { where("$it.date = ${bind(date)} AND $it.child_id = ${bind(childId)}") })

fun Database.Read.getAbsencesCitizen(
    today: LocalDate,
    guardianId: PersonId,
    range: FiniteDateRange,
): List<Absence> =
    getAbsences(
        Predicate {
            where(
                """
between_start_and_end(${bind(range)}, $it.date) AND $it.child_id = ANY (
    SELECT child_id FROM guardian WHERE guardian_id = ${bind(guardianId)}
    UNION ALL
    SELECT child_id FROM foster_parent WHERE parent_id = ${bind(guardianId)} AND valid_during @> ${bind(today)}
)
""",
            )
        },
    )

fun Database.Read.getAbsenceDatesForChildrenInRange(
    childIds: Set<ChildId>,
    range: FiniteDateRange,
): Map<ChildId, Set<LocalDate>> = createQuery {
    sql(
        """
SELECT a.child_id, a.date
FROM absence a
WHERE between_start_and_end(${bind(range)}, date)
AND a.child_id = ANY(${bind(childIds)})
""",
    )
}
    .toList { column<ChildId>("child_id") to column<LocalDate>("date") }
    .groupBy({ it.first }, { it.second })
    .mapValues { (_, dates) -> dates.toSet() }

fun Database.Read.getBackupCaresAffectingGroup(
    groupId: GroupId,
    period: FiniteDateRange,
): Map<ChildId, List<FiniteDateRange>> = createQuery {
    sql(
        """
SELECT bc.child_id, daterange(bc.start_date, bc.end_date, '[]') AS period
FROM daycare_group_placement AS gp
JOIN placement ON daycare_placement_id = placement.id
JOIN backup_care AS bc ON bc.child_id = placement.child_id
WHERE daycare_group_id = ${bind(groupId)}
AND (bc.group_id IS NULL OR bc.group_id != gp.daycare_group_id)
AND daterange(gp.start_date, gp.end_date, '[]') && ${bind(period)}
AND daterange(bc.start_date, bc.end_date, '[]') && ${bind(period)}
""",
    )
}
    .toList { column<ChildId>("child_id") to column<FiniteDateRange>("period") }
    .groupBy({ it.first }, { it.second })

data class ChildReservation(
    val reservation: Reservation,
    val createdByEvakaUserType: EvakaUserType,
    val createdByName: String,
    val created: HelsinkiDateTime,
)

fun Database.Read.getGroupReservations(
    groupId: GroupId,
    dateRange: FiniteDateRange,
): Map<Pair<ChildId, LocalDate>, List<ChildReservation>> {
    return createQuery {
            sql(
                """
WITH all_placements AS (
  ${subquery(placementsQuery(dateRange, groupId))}
)
SELECT r.child_id, r.date, r.start_time, r.end_time, e.type AS created_by_evaka_user_type, e.name AS created_by_name, r.created_at AS created_date
FROM attendance_reservation r
JOIN evaka_user e ON r.created_by = e.id
WHERE between_start_and_end(${bind(dateRange)}, r.date)
AND EXISTS (
    SELECT 1 FROM all_placements p
    WHERE r.child_id = p.child_id
    AND between_start_and_end(p.date_range, r.date)
)
""",
            )
        }
        .toList {
            val childId: ChildId = column("child_id")
            val date: LocalDate = column("date")
            val reservation =
                ChildReservation(
                    Reservation.of(column("start_time"), column("end_time")),
                    column("created_by_evaka_user_type"),
                    column("created_by_name"),
                    column("created_date"),
                )
            Pair(childId, date) to reservation
        }
        .groupBy({ it.first }, { it.second })
}

fun Database.Read.getGroupAttendances(
    groupId: GroupId,
    dateRange: FiniteDateRange,
): List<ChildAttendanceRow> =
    getChildAttendances(
        Predicate {
            where(
                """
between_start_and_end(${bind(dateRange)}, $it.date)
AND EXISTS (
    SELECT FROM (${subquery(placementsQuery(dateRange, groupId))}) p
    WHERE $it.child_id = p.child_id AND between_start_and_end(p.date_range, $it.date)
        AND p.type = ANY(${bind(PlacementType.requiringAttendanceReservations)})
)
""",
            )
        },
    )

fun Database.Read.getGroupDailyServiceTimes(
    groupId: GroupId,
    dateRange: FiniteDateRange,
): Map<ChildId, List<DailyServiceTimes>> = createQuery {
    sql(
        """
WITH all_placements AS (
  ${subquery(placementsQuery(dateRange, groupId))}
)
SELECT
    id,
    child_id,
    validity_period,
    type,
    regular_times,
    monday_times,
    tuesday_times,
    wednesday_times,
    thursday_times,
    friday_times,
    saturday_times,
    sunday_times
FROM daily_service_time dst
WHERE EXISTS (SELECT 1 FROM all_placements p WHERE dst.child_id = p.child_id)
""",
    )
}
    .mapTo<DailyServiceTimeRow>()
    .useIterable { rows -> rows.map { toDailyServiceTimes(it) }.groupBy { it.childId } }
