// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.attendance

import evaka.core.dailyservicetimes.DailyServiceTimeRow
import evaka.core.dailyservicetimes.DailyServiceTimes
import evaka.core.dailyservicetimes.toDailyServiceTimes
import evaka.core.placement.PlacementType
import evaka.core.serviceneed.ShiftCareType
import evaka.core.shared.AbsenceId
import evaka.core.shared.ChildAttendanceId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.GroupId
import evaka.core.shared.PersonId
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeInterval
import evaka.core.shared.domain.TimeRange
import evaka.core.user.EvakaUser
import java.time.LocalDate
import java.time.LocalTime
import org.jdbi.v3.core.mapper.Nested

@IgnorableReturnValue
fun Database.Transaction.insertAttendance(
    childId: ChildId,
    unitId: DaycareId,
    date: LocalDate,
    range: TimeInterval,
    now: HelsinkiDateTime,
    createdById: EvakaUserId,
): ChildAttendanceId {
    return createUpdate {
        sql(
            """
                INSERT INTO child_attendance (child_id, unit_id, date, start_time, end_time, modified_at, modified_by, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by)
                VALUES (
                    ${bind(childId)},
                    ${bind(unitId)},
                    ${bind(date)},
                    ${bind(range.start)},
                    ${bind(range.end)},
                    ${bind(now)},
                    ${bind(createdById)},
                    ${bind(now)},
                    ${bind(createdById)},
                    ${bind(now)},
                    ${bind(createdById)},
                    ${bind(now.takeIf { range.end != null })},
                    ${bind(createdById.takeIf { range.end != null })},
                    ${bind(now.takeIf { range.end != null })},
                    ${bind(createdById.takeIf { range.end != null })}
                )
                RETURNING id
                """,
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne()
}

fun Database.Read.getChildAttendanceId(
    childId: ChildId,
    unitId: DaycareId,
    now: HelsinkiDateTime,
): ChildAttendanceId? {
    val today = now.toLocalDate()
    val departedThreshold = now.toLocalTime().minusMinutes(30)
    return createQuery {
        sql(
            """
SELECT id
FROM child_attendance
WHERE child_id = ${bind(childId)} AND unit_id = ${bind(unitId)}
AND (end_time IS NULL OR (date = ${bind(today)} AND (start_time != '00:00'::time OR (start_time = '00:00'::time AND ${bind(departedThreshold)} < end_time))))
ORDER BY date, start_time DESC
LIMIT 1
""",
        )
    }
        .exactlyOneOrNull()
}

fun Database.Read.getCompletedAttendanceTimesForChild(
    childId: ChildId,
    unitId: DaycareId,
    date: LocalDate,
): List<TimeRange> {
    return createQuery {
        sql(
            """
        SELECT (start_time, end_time)::timerange
        FROM child_attendance
        WHERE child_id = ${bind(childId)} AND unit_id = ${bind(unitId)} AND date = ${bind(date)} AND end_time IS NOT NULL 
    """,
        )
    }
        .toList()
}

fun Database.Read.getCompletedAttendanceTimesForChildren(
    childIds: Set<ChildId>,
    unitId: DaycareId,
    date: LocalDate,
): Map<ChildId, List<TimeRange>> {
    data class ChildAttendance(val childId: ChildId, val timeRange: TimeRange)
    return createQuery {
            sql(
                """
        SELECT child_id, (start_time, end_time)::timerange as time_range
        FROM child_attendance
        WHERE child_id = ANY (${bind(childIds)}) AND unit_id = ${bind(unitId)} AND date = ${bind(date)} AND end_time IS NOT NULL 
    """,
            )
        }
        .toList<ChildAttendance>()
        .groupBy(keySelector = { it.childId }, valueTransform = { it.timeRange })
}

data class OngoingAttendance(
    val id: ChildAttendanceId,
    val date: LocalDate,
    val startTime: LocalTime,
) {
    fun toTimeRange(departed: HelsinkiDateTime) =
        TimeRange(
            if (date.isBefore(departed.toLocalDate())) LocalTime.of(0, 0) else startTime,
            departed.toLocalTime(),
        )
}

fun Database.Read.getOngoingAttendanceForChild(
    childId: ChildId,
    unitId: DaycareId,
): OngoingAttendance? = createQuery {
    sql(
        "SELECT id, date, start_time FROM child_attendance WHERE child_id = ${bind(childId)} AND unit_id = ${bind(unitId)} AND end_time IS NULL",
    )
}
    .exactlyOneOrNull()

fun Database.Read.getOngoingAttendanceForChildren(
    children: Set<ChildId>,
    unitId: DaycareId,
): Map<ChildId, OngoingAttendance> = createQuery {
    sql(
        "SELECT id, child_id, date, start_time FROM child_attendance WHERE child_id = ANY (${bind(children)}) AND unit_id = ${bind(unitId)} AND end_time IS NULL",
    )
}
    .toMap { column<ChildId>("child_id") to row<OngoingAttendance>() }

data class OngoingAttendanceWithUnit(
    val id: ChildAttendanceId,
    val date: LocalDate,
    val startTime: LocalTime,
    val unitId: DaycareId,
)

fun Database.Read.getOngoingAttendanceInAnyUnitForChild(
    childId: ChildId,
): OngoingAttendanceWithUnit? = createQuery {
    sql(
        "SELECT id, date, start_time, unit_id FROM child_attendance WHERE child_id = ${bind(childId)} AND end_time IS NULL",
    )
}
    .exactlyOneOrNull()

data class ChildBasics(
    val id: ChildId,
    val firstName: String,
    val lastName: String,
    val preferredName: String,
    val dateOfBirth: LocalDate,
    val dailyServiceTimes: DailyServiceTimes?,
    val placementType: PlacementType,
    val groupId: GroupId?,
    val backup: Boolean,
    val imageUrl: String?,
    val shiftCare: ShiftCareType?,
)

data class ChildBasicsRow(
    val id: ChildId,
    val firstName: String,
    val lastName: String,
    val preferredName: String,
    val dateOfBirth: LocalDate,
    @Nested("dst") val dailyServiceTimes: DailyServiceTimeRow?,
    val placementType: PlacementType,
    val groupId: GroupId?,
    val backup: Boolean,
    val imageId: String?,
    val shiftCare: ShiftCareType?,
) {
    fun toChildBasics() =
        ChildBasics(
            id,
            firstName,
            lastName,
            preferredName,
            dateOfBirth,
            dailyServiceTimes = dailyServiceTimes?.let { toDailyServiceTimes(it) },
            placementType,
            groupId,
            backup,
            imageUrl = imageId?.let { id -> "/api/employee-mobile/child-images/$id" },
            shiftCare,
        )
}

fun Database.Read.fetchChildrenBasics(unitId: DaycareId, now: HelsinkiDateTime): List<ChildBasics> {
    val date = now.toLocalDate()
    return createQuery {
        sql(
            """
WITH child_group_placement AS (
    -- Placed to unit
    SELECT
        gp.daycare_group_id as group_id,
        p.child_id,
        p.type as placement_type,
        p.id as placement_id,
        false AS backup
    FROM daycare_group_placement gp
    JOIN placement p ON p.id = gp.daycare_placement_id
    WHERE
        p.unit_id = ${bind(unitId)} AND 
        daterange(p.start_date, p.end_date, '[]') * daterange(gp.start_date, gp.end_date, '[]') @> ${bind(date)} AND
        NOT EXISTS (
            SELECT 1
            FROM backup_care bc
            WHERE
                bc.child_id = p.child_id AND
                daterange(bc.start_date, bc.end_date, '[]') @> ${bind(date)}
        ) AND
        NOT EXISTS (
            SELECT 1 FROM child_attendance ca
            WHERE ca.child_id = p.child_id AND ca.end_time IS NULL
        )

    UNION ALL

    -- Placed to unit as backup
    SELECT
        bc.group_id,
        p.child_id,
        p.type as placement_type,
        p.id as placement_id,
        true AS backup
    FROM backup_care bc
    JOIN placement p ON (
        p.child_id = bc.child_id AND
        daterange(p.start_date, p.end_date, '[]') @> ${bind(date)}
    )
    WHERE
        bc.unit_id = ${bind(unitId)} AND
        bc.group_id IS NOT NULL AND
        daterange(bc.start_date, bc.end_date, '[]') @> ${bind(date)} AND
        NOT EXISTS (
            SELECT 1 FROM child_attendance ca
            WHERE ca.child_id = p.child_id AND ca.end_time IS NULL
        )

    UNION ALL

    -- Attendance in the unit
    SELECT
        (CASE WHEN bc.id IS NOT NULL THEN bc.group_id ELSE gp.daycare_group_id END) as group_id,
        ca.child_id,
        p.type as placement_type,
        p.id as placement_id,
        bc.id IS NOT NULL as backup
    FROM child_attendance ca
    JOIN placement p
        ON ca.child_id = p.child_id
        AND daterange(p.start_date, p.end_date, '[]') @> ca.date
    LEFT JOIN daycare_group_placement gp
        ON gp.daycare_placement_id = p.id
        AND daterange(gp.start_date, gp.end_date, '[]') @> ca.date
    LEFT JOIN backup_care bc
        ON ca.child_id = bc.child_id
        AND daterange(bc.start_date, bc.end_date, '[]') @> ca.date
        AND bc.unit_id = ca.unit_id
    WHERE ca.end_time IS NULL AND ca.unit_id = ${bind(unitId)}
)
SELECT
    pe.id,
    pe.first_name,
    pe.last_name,
    pe.preferred_name,
    pe.date_of_birth,
    dst.id AS dst_id,
    dst.child_id AS dst_child_id,
    dst.type AS dst_type,
    dst.regular_times AS dst_regular_times,
    dst.monday_times AS dst_monday_times,
    dst.tuesday_times AS dst_tuesday_times,
    dst.wednesday_times AS dst_wednesday_times,
    dst.thursday_times AS dst_thursday_times,
    dst.friday_times AS dst_friday_times,
    dst.saturday_times AS dst_saturday_times,
    dst.sunday_times AS dst_sunday_times,
    dst.validity_period AS dst_validity_period,
    cimg.id AS image_id,
    sn.shift_care,
    c.group_id,
    c.placement_type,
    c.backup
FROM child_group_placement c
JOIN person pe ON pe.id = c.child_id
LEFT JOIN daily_service_time dst ON dst.child_id = c.child_id AND dst.validity_period @> ${bind(date)}
LEFT JOIN child_images cimg ON pe.id = cimg.child_id
LEFT JOIN service_need sn ON sn.placement_id = c.placement_id
    AND daterange(sn.start_date, sn.end_date, '[]') @> ${bind(date)}
""",
        )
    }
        .toList { row<ChildBasicsRow>().toChildBasics() }
}

private data class UnitChildAttendancesRow(
    val childId: ChildId,
    val arrived: HelsinkiDateTime,
    var departed: HelsinkiDateTime?,
    val modifiedAt: HelsinkiDateTime,
    @Nested("modified_by") val modifiedBy: EvakaUser,
)

fun Database.Read.getUnitChildAttendances(
    unitId: DaycareId,
    now: HelsinkiDateTime,
): Map<ChildId, List<AttendanceTimes>> {
    // get attendances for last week to include possible overnight stays
    val range =
        FiniteDateRange(now.toLocalDate().minusWeeks(1), now.toLocalDate()).asFiniteDateTimeRange()
    return createQuery {
            sql(
                """
SELECT child_id, ca.arrived, ca.departed, ca.modified_at, e.id AS modified_by_id, e.name AS modified_by_name, e.type AS modified_by_type
FROM child_attendance ca
JOIN evaka_user e ON ca.modified_by = e.id
WHERE ca.unit_id = ${bind(unitId)} AND tstzrange(arrived, departed) && ${bind(range)}
""",
            )
        }
        .toList<UnitChildAttendancesRow>()
        .groupBy(
            keySelector = { it.childId },
            valueTransform = {
                AttendanceTimes(it.arrived, it.departed, it.modifiedAt, it.modifiedBy)
            },
        )
        .mapValues {
            mergeOverNightRanges(it.value)
                // filter out attendances not overlapping current day
                .filter { it.departed?.toLocalDate()?.isBefore(now.toLocalDate()) != true }
                .sortedByDescending { it.arrived }
        }
        .filter { it.value.isNotEmpty() }
}

private fun mergeOverNightRanges(attendances: List<AttendanceTimes>): List<AttendanceTimes> {
    return attendances
        .sortedBy { it.arrived }
        .fold(emptyList()) { acc, attendance ->
            val previous = acc.lastOrNull()
            if (
                previous?.departed != null &&
                    previous.departed.toLocalDate() ==
                        attendance.arrived.toLocalDate().minusDays(1) &&
                    previous.departed.toLocalTime() == LocalTime.of(23, 59) &&
                    attendance.arrived.toLocalTime() == LocalTime.of(0, 0)
            ) {
                if (previous.modifiedAt > attendance.modifiedAt) {
                    acc.dropLast(1) +
                        AttendanceTimes(
                            previous.arrived,
                            attendance.departed,
                            previous.modifiedAt,
                            previous.modifiedBy,
                        )
                } else {
                    acc.dropLast(1) +
                        AttendanceTimes(
                            previous.arrived,
                            attendance.departed,
                            attendance.modifiedAt,
                            attendance.modifiedBy,
                        )
                }
            } else {
                acc + attendance
            }
        }
}

fun Database.Read.getUnitChildAbsences(
    unitId: DaycareId,
    date: LocalDate,
): Map<ChildId, List<ChildAbsence>> = createQuery {
    sql(
        """
WITH placed_children AS (
    SELECT child_id FROM placement WHERE unit_id = ${bind(unitId)} AND ${bind(date)} BETWEEN start_date AND end_date
    UNION
    SELECT child_id FROM backup_care WHERE unit_id = ${bind(unitId)} AND ${bind(date)} BETWEEN start_date AND end_date
)
SELECT 
    a.child_id, 
    jsonb_agg(jsonb_build_object('category', a.category, 'type', a.absence_type)) AS absences
FROM absence a
WHERE a.child_id = ANY (SELECT child_id FROM placed_children) AND a.date = ${bind(date)}
GROUP BY a.child_id
""",
    )
}
    .toMap { column<ChildId>("child_id") to jsonColumn<List<ChildAbsence>>("absences") }

fun Database.Read.getChildPlacementTypes(
    childIds: Set<ChildId>,
    today: LocalDate,
): Map<ChildId, PlacementType> = createQuery {
    sql(
        """
SELECT child_id, type AS placement_type
FROM placement p
WHERE p.child_id = ANY(${bind(childIds)}) AND ${bind(today)} BETWEEN p.start_date AND p.end_date
""",
    )
}
    .toMap { columnPair("child_id", "placement_type") }

fun Database.Transaction.updateAttendanceEnd(
    attendanceId: ChildAttendanceId,
    endTime: LocalTime?,
    now: HelsinkiDateTime,
    updatedById: EvakaUserId,
) {
    execute {
        sql(
            """
UPDATE child_attendance
SET end_time = ${bind(endTime)},
    modified_at = ${bind(now)},
    modified_by = ${bind(updatedById)},
    departed_added_at = ${bind(now)},
    departed_added_by = ${bind(updatedById)},
    departed_modified_at = ${bind(now)},
    departed_modified_by = ${bind(updatedById)}
WHERE id = ${bind(attendanceId)}
""",
        )
    }
}

fun Database.Transaction.deleteAttendance(id: ChildAttendanceId) {
    execute {
        sql(
            """
        DELETE FROM child_attendance
        WHERE id = ${bind(id)}
        """,
        )
    }
}

@IgnorableReturnValue
fun Database.Transaction.deleteAbsencesByDate(childId: ChildId, date: LocalDate): List<AbsenceId> =
    createUpdate {
        sql(
            """
        DELETE FROM absence
        WHERE child_id = ${bind(childId)} AND date = ${bind(date)}
        RETURNING id
        """,
        )
    }
    .executeAndReturnGeneratedKeys()
    .toList()

data class ChildAttendanceTableRow(
    val id: ChildAttendanceId,
    val childId: ChildId,
    val createdAt: HelsinkiDateTime,
    val unitId: DaycareId,
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime?,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: EvakaUserId,
    val arrivedAddedAt: HelsinkiDateTime?,
    val arrivedAddedBy: EvakaUserId?,
    val arrivedModifiedAt: HelsinkiDateTime?,
    val arrivedModifiedBy: EvakaUserId?,
    val departedAddedAt: HelsinkiDateTime?,
    val departedAddedBy: EvakaUserId?,
    val departedModifiedAt: HelsinkiDateTime?,
    val departedModifiedBy: EvakaUserId?,
) {
    fun withTimes(
        range: TimeInterval,
        now: HelsinkiDateTime,
        modifiedById: EvakaUserId,
    ): ChildAttendanceTableRow {
        val arrivedChanged = startTime != range.start.inner
        val departedChanged = endTime != range.end?.inner
        if (!arrivedChanged && !departedChanged) return this
        val departedAdded = endTime == null && departedChanged
        return copy(
            startTime = range.start.inner,
            endTime = range.end?.inner,
            modifiedAt = now,
            modifiedBy = modifiedById,
            arrivedModifiedAt = if (arrivedChanged) now else arrivedModifiedAt,
            arrivedModifiedBy = if (arrivedChanged) modifiedById else arrivedModifiedBy,
            departedAddedAt = if (departedAdded) now else departedAddedAt,
            departedAddedBy = if (departedAdded) modifiedById else departedAddedBy,
            departedModifiedAt = if (departedChanged) now else departedModifiedAt,
            departedModifiedBy = if (departedChanged) modifiedById else departedModifiedBy,
        )
    }
}

fun Database.Transaction.deleteAttendancesOnDate(
    childId: ChildId,
    date: LocalDate,
): List<ChildAttendanceTableRow> {
    // A concurrent save waiting on the delete would not see the rows the first save reinserts
    execute {
        sql(
            "SELECT pg_advisory_xact_lock(hashtext('child_attendance'), hashtext(${bind(childId)}::text))",
        )
    }
    return createUpdate {
        sql(
            """
DELETE FROM child_attendance
WHERE child_id = ${bind(childId)} AND date = ${bind(date)}
RETURNING id, child_id, created_at, unit_id, date, start_time, end_time, modified_at, modified_by, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .toList()
}

/**
 * Inserts a row removed by [deleteAttendancesOnDate] again with the given times, keeping its id,
 * creation time and the metadata of unchanged times. Returns null if the times did not change.
 */
fun Database.Transaction.reinsertAttendance(
    old: ChildAttendanceTableRow,
    range: TimeInterval,
    now: HelsinkiDateTime,
    modifiedById: EvakaUserId,
): ChildAttendanceId? {
    val new = old.withTimes(range, now, modifiedById)
    val changed = new != old
    createUpdate {
        sql(
            """
INSERT INTO child_attendance (id, child_id, created_at, unit_id, date, start_time, end_time, modified_at, modified_by, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by)
VALUES (
    ${bind(new.id)},
    ${bind(new.childId)},
    ${bind(new.createdAt)},
    ${bind(new.unitId)},
    ${bind(new.date)},
    ${bind(new.startTime)},
    ${bind(new.endTime)},
    ${bind(new.modifiedAt)},
    ${bind(new.modifiedBy)},
    ${bind(new.arrivedAddedAt)},
    ${bind(new.arrivedAddedBy)},
    ${bind(new.arrivedModifiedAt)},
    ${bind(new.arrivedModifiedBy)},
    ${bind(new.departedAddedAt)},
    ${bind(new.departedAddedBy)},
    ${bind(new.departedModifiedAt)},
    ${bind(new.departedModifiedBy)}
)
""",
        )
    }
        .execute()
    return new.id.takeIf { changed }
}

@IgnorableReturnValue
fun Database.Transaction.deleteAbsencesByFiniteDateRange(
    childId: ChildId,
    dateRange: FiniteDateRange,
): List<AbsenceId> = createUpdate {
    sql(
        """
DELETE FROM absence
WHERE child_id = ${bind(childId)} AND between_start_and_end(${bind(dateRange)}, date)
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .toList()

fun Database.Read.childrenHaveAttendanceInRange(
    childIds: Set<PersonId>,
    range: FiniteDateRange,
): Boolean {
    return createQuery {
        sql(
            """
            SELECT EXISTS(SELECT FROM child_attendance WHERE child_id = any(${bind(childIds)}) AND between_start_and_end(${bind(range)}, date))
            """,
        )
    }
        .exactlyOne()
}

fun Database.Read.getChildAttendances(where: Predicate): List<ChildAttendanceRow> = createQuery {
    sql(
        """
SELECT
    ca.child_id,
    ca.unit_id,
    ca.date,
    ca.start_time,
    ca.end_time,
    ca.modified_at,
    e.id AS modified_by_id,
    e.name AS modified_by_name,
    e.type AS modified_by_type
FROM child_attendance ca
JOIN evaka_user e ON ca.modified_by = e.id
WHERE ${predicate(where.forTable("ca"))}
""",
    )
}
    .toList()

fun Database.Read.getChildAttendancesCitizen(
    today: LocalDate,
    guardianId: PersonId,
    range: FiniteDateRange,
): List<ChildAttendanceRow> =
    getChildAttendances(
        Predicate {
            where(
                """
between_start_and_end(${bind(range)}, $it.date) AND
$it.child_id IN (
    SELECT child_id FROM guardian WHERE guardian_id = ${bind(guardianId)}
    UNION ALL
    SELECT child_id FROM foster_parent WHERE parent_id = ${bind(guardianId)} AND valid_during @> ${bind(today)}
)
""",
            )
        },
    )
