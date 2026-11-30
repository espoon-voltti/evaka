// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.holidayperiod

import evaka.core.reservations.getReservationEnabledPlacementRangesByChild
import evaka.core.shared.ChildId
import evaka.core.shared.HolidayPeriodId
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.domain.FiniteDateRange
import java.time.LocalDate

private fun Database.Read.getHolidayPeriods(where: Predicate): Database.Result<HolidayPeriod> =
    createQuery {
        sql(
            """
SELECT id, period, reservations_open_on, reservation_deadline
FROM holiday_period h
WHERE ${predicate(where.forTable("h"))}
""",
        )
    }
    .mapTo<HolidayPeriod>()

fun Database.Read.getHolidayPeriodsInRange(range: FiniteDateRange): List<HolidayPeriod> =
    getHolidayPeriods(Predicate { where("$it.period && ${bind(range)}") }).toList()

fun Database.Read.getHolidayPeriodsWithReservationDeadline(
    reservationDeadline: LocalDate,
): List<HolidayPeriod> =
    getHolidayPeriods(
            Predicate { where("$it.reservation_deadline = ${bind(reservationDeadline)}") },
        )
        .toList()

fun Database.Read.getHolidayPeriods(): List<HolidayPeriod> =
    getHolidayPeriods(Predicate.alwaysTrue()).toList().sortedBy { it.period.start }

/** Holiday periods whose reservations have not opened yet, for the children they affect */
fun Database.Read.getNotYetReservableHolidayPeriods(
    today: LocalDate,
    childIds: Set<ChildId>,
    calendarOpenBeforePlacementDays: Int,
): Map<ChildId, List<HolidayPeriod>> {
    val holidayPeriods = getHolidayPeriods().filter { today < it.reservationsOpenOn }
    if (holidayPeriods.isEmpty()) return emptyMap()
    return getReservationEnabledPlacementRangesByChild(childIds)
        .mapValues { (_, placementRanges) ->
            holidayPeriods.filter {
                val effect = it.effect(today, placementRanges, calendarOpenBeforePlacementDays)
                effect is HolidayPeriodEffect.NotYetReservable
            }
        }
        .filterValues { it.isNotEmpty() }
}

fun Map<ChildId, List<HolidayPeriod>>.isNotYetReservable(
    childId: ChildId,
    date: LocalDate,
): Boolean = this[childId]?.any { it.period.includes(date) } ?: false

fun Database.Read.getHolidayPeriod(id: HolidayPeriodId): HolidayPeriod? =
    getHolidayPeriods(Predicate { where("$it.id = ${bind(id)}") }).exactlyOneOrNull()

fun Database.Transaction.insertHolidayPeriod(
    period: FiniteDateRange,
    reservationsOpenOn: LocalDate,
    reservationDeadline: LocalDate,
): HolidayPeriod = createQuery {
    sql(
        """
INSERT INTO holiday_period (period, reservations_open_on, reservation_deadline)
VALUES (${bind(period)}, ${bind(reservationsOpenOn)}, ${bind(reservationDeadline)})
RETURNING *
        """,
    )
}
    .exactlyOne<HolidayPeriod>()

fun Database.Transaction.updateHolidayPeriod(
    id: HolidayPeriodId,
    reservationsOpenOn: LocalDate,
    reservationDeadline: LocalDate,
) = createUpdate {
    sql(
        """
UPDATE holiday_period
SET
    reservations_open_on = ${bind(reservationsOpenOn)},
    reservation_deadline = ${bind(reservationDeadline)}
WHERE id = ${bind(id)}
        """,
    )
}
    .updateExactlyOne()

fun Database.Transaction.deleteHolidayPeriod(id: HolidayPeriodId) = createUpdate {
    sql("DELETE FROM holiday_period WHERE id = ${bind(id)}")
}
    .execute()
