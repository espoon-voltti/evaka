// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.holidayperiod

import com.fasterxml.jackson.annotation.JsonTypeInfo
import evaka.core.reservations.ReservationEnabledPlacementRange
import evaka.core.shared.HolidayPeriodId
import evaka.core.shared.config.SealedSubclassSimpleName
import evaka.core.shared.domain.FiniteDateRange
import java.time.LocalDate
import tools.jackson.databind.annotation.JsonTypeIdResolver

@JsonTypeInfo(use = JsonTypeInfo.Id.CUSTOM, property = "type")
@JsonTypeIdResolver(SealedSubclassSimpleName::class)
sealed interface HolidayPeriodEffect {
    /** Reservations cannot be made: the holiday period is not yet open for reservations */
    data class NotYetReservable(val period: FiniteDateRange, val reservationsOpenOn: LocalDate) :
        HolidayPeriodEffect

    /**
     * Reservations are open: Can make PRESENT/ABSENT reservations, i.e. reservations without time
     */
    data object ReservationsOpen : HolidayPeriodEffect

    /**
     * Deadline has passed: Reservations cannot be made, but PRESENT reservations can be changed to
     * reservations with time
     */
    data object ReservationsClosed : HolidayPeriodEffect
}

data class HolidayPeriod(
    val id: HolidayPeriodId,
    val period: FiniteDateRange,
    val reservationsOpenOn: LocalDate,
    val reservationDeadline: LocalDate,
) {
    /**
     * Returns the effect of the holiday period for all dates inside `period`, when the *current*
     * date is `today`. Returns `null` if the holiday period doesn't have an effect.
     */
    fun effect(
        today: LocalDate,
        reservationEnabledPlacementRanges: List<ReservationEnabledPlacementRange>,
        calendarOpenBeforePlacementDays: Int,
    ): HolidayPeriodEffect? {
        // No effect unless a placement was active during the reservation period. Before the
        // deadline, placements starting in the near future also count if the citizen calendar
        // is already open for them (it opens calendarOpenBeforePlacementDays before the
        // placement starts). After the deadline they no longer count, so a child who could not
        // answer in time is free to make normal reservations instead of being locked.
        val relevantPeriod =
            if (today <= reservationDeadline)
                FiniteDateRange.tryCreate(
                    reservationsOpenOn,
                    reservationDeadline.plusDays(calendarOpenBeforePlacementDays.toLong()),
                )
            else FiniteDateRange.tryCreate(reservationsOpenOn, reservationDeadline)

        return when {
            // Nothing checks that reservations open before the deadline, so the range may be empty
            relevantPeriod == null ||
                reservationEnabledPlacementRanges.none { it.range.overlaps(relevantPeriod) } -> {
                null
            }

            today < reservationsOpenOn -> {
                HolidayPeriodEffect.NotYetReservable(period, reservationsOpenOn)
            }

            today in reservationsOpenOn..reservationDeadline -> {
                HolidayPeriodEffect.ReservationsOpen
            }

            // Reservation period is over and a placement was active when it was still open
            else -> {
                val holidayPeriodPlacements =
                    reservationEnabledPlacementRanges
                        .filter { it.range.overlaps(period) }
                        .sortedBy { it.range.start }
                val hasRelevantGap =
                    holidayPeriodPlacements.zipWithNext().any { (first, second) ->
                        val hasGap = first.range.end.plusDays(1) != second.range.start
                        hasGap && second.created > reservationDeadline
                    }
                if (hasRelevantGap) {
                    // Gap between placements AND the later placement was created after reservation
                    // period => no effect
                    null
                } else {
                    HolidayPeriodEffect.ReservationsClosed
                }
            }
        }
    }
}

data class HolidayPeriodCreate(
    val period: FiniteDateRange,
    val reservationsOpenOn: LocalDate,
    val reservationDeadline: LocalDate,
)

data class HolidayPeriodUpdate(
    val reservationsOpenOn: LocalDate,
    val reservationDeadline: LocalDate,
)
