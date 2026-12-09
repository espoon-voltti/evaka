// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.reservations

import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName
import evaka.core.AuditContext
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.AbsenceType
import evaka.core.absence.AbsenceUpsert
import evaka.core.absence.FullDayAbsenseUpsert
import evaka.core.absence.absenceExists
import evaka.core.absence.clearOldAbsences
import evaka.core.absence.clearOldCitizenEditableAbsences
import evaka.core.absence.getAbsenceDatesForChildrenInRange
import evaka.core.absence.setChildDateAbsences
import evaka.core.absence.upsertAbsences
import evaka.core.absence.upsertFullDayAbsences
import evaka.core.attendance.deleteAttendancesOnDate
import evaka.core.attendance.getChildPlacementTypes
import evaka.core.attendance.insertAttendance
import evaka.core.attendance.reinsertAttendance
import evaka.core.daycare.getClubTerms
import evaka.core.daycare.getPreschoolTerms
import evaka.core.holidayperiod.HolidayPeriodEffect
import evaka.core.holidayperiod.getHolidayPeriodsInRange
import evaka.core.holidayperiod.getNotYetReservableHolidayPeriods
import evaka.core.holidayperiod.isNotYetReservable
import evaka.core.placement.PlacementType
import evaka.core.placement.ScheduleType
import evaka.core.serviceneed.ShiftCareType
import evaka.core.shared.AttendanceReservationId
import evaka.core.shared.ChildAttendanceId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.data.TimeSet
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeInterval
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.utils.mapOfNotNullValues
import evaka.core.user.EvakaUser
import java.time.LocalDate
import java.time.LocalTime
import kotlin.ranges.contains
import kotlin.text.get

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface DailyReservationRequest {
    val childId: ChildId
    val date: LocalDate

    @JsonTypeName("RESERVATIONS")
    data class Reservations(
        override val childId: ChildId,
        override val date: LocalDate,
        val reservation: TimeRange,
        val secondReservation: TimeRange? = null,
    ) : DailyReservationRequest

    @JsonTypeName("PRESENT")
    data class Present(override val childId: ChildId, override val date: LocalDate) :
        DailyReservationRequest

    @JsonTypeName("ABSENT")
    data class Absent(override val childId: ChildId, override val date: LocalDate) :
        DailyReservationRequest

    @JsonTypeName("NOTHING")
    data class Nothing(override val childId: ChildId, override val date: LocalDate) :
        DailyReservationRequest
}

fun reservationRequestRange(body: List<DailyReservationRequest>): FiniteDateRange {
    val minDate = body.minOfOrNull { it.date } ?: throw BadRequest("No requests")
    val maxDate = body.maxOfOrNull { it.date } ?: throw BadRequest("No requests")
    return FiniteDateRange(minDate, maxDate)
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed class Reservation : Comparable<Reservation> {
    @JsonTypeName("NO_TIMES") data object NoTimes : Reservation()

    @JsonTypeName("TIMES") data class Times(val range: TimeRange) : Reservation()

    fun asTimeRange(): TimeRange? =
        when (this) {
            is NoTimes -> null
            is Times -> range
        }

    override fun compareTo(other: Reservation): Int {
        return when {
            this is Times && other is Times -> this.range.start.compareTo(other.range.start)
            this is NoTimes && other is NoTimes -> 0
            this is NoTimes && other is Times -> -1
            this is Times && other is NoTimes -> 1
            else -> throw IllegalStateException("Unknown reservation type")
        }
    }

    companion object {
        fun of(startTime: LocalTime?, endTime: LocalTime?) =
            if (startTime != null && endTime != null) {
                Times(TimeRange(startTime, endTime))
            } else if (startTime == null && endTime == null) {
                NoTimes
            } else {
                throw IllegalArgumentException("Both start and end times must be null or not null")
            }
    }
}

data class AbsenceTypeResponse(
    val absenceType: AbsenceType,
    val staffCreated: Boolean,
    val modifiedByName: String,
    val modifiedAt: HelsinkiDateTime,
)

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed class ReservationResponse : Comparable<ReservationResponse> {
    @JsonTypeName("NO_TIMES")
    data class NoTimes(
        val staffCreated: Boolean,
        val modifiedAt: HelsinkiDateTime?,
        val modifiedBy: EvakaUser?,
    ) : ReservationResponse()

    @JsonTypeName("TIMES")
    data class Times(
        val range: TimeRange,
        val staffCreated: Boolean,
        val modifiedAt: HelsinkiDateTime?,
        val modifiedBy: EvakaUser?,
    ) : ReservationResponse()

    override fun compareTo(other: ReservationResponse): Int {
        return when {
            this is Times && other is Times -> this.range.start.compareTo(other.range.start)
            this is NoTimes && other is NoTimes -> 0
            this is NoTimes && other is Times -> -1
            this is Times && other is NoTimes -> 1
            else -> throw IllegalStateException("Unknown reservation type")
        }
    }

    fun asTimeRange(): TimeRange? {
        return when (this) {
            is NoTimes -> null
            is Times -> range
        }
    }

    fun toReservation(): Reservation =
        when (this) {
            is NoTimes -> Reservation.NoTimes
            is Times -> Reservation.Times(range)
        }

    companion object {
        fun from(reservationRow: ReservationRow) =
            when (reservationRow.reservation) {
                is Reservation.NoTimes -> {
                    NoTimes(
                        reservationRow.staffCreated,
                        reservationRow.modifiedAt,
                        reservationRow.modifiedBy,
                    )
                }

                is Reservation.Times -> {
                    Times(
                        reservationRow.reservation.range,
                        reservationRow.staffCreated,
                        reservationRow.modifiedAt,
                        reservationRow.modifiedBy,
                    )
                }
            }
    }
}

data class ReservationRow(
    val date: LocalDate,
    val childId: ChildId,
    val reservation: Reservation,
    val staffCreated: Boolean,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: EvakaUser,
)

fun createReservationsAndAbsences(
    tx: Database.Transaction,
    now: HelsinkiDateTime,
    user: AuthenticatedUser,
    audit: AuditContext,
    requests: List<DailyReservationRequest>,
    citizenReservationThresholdHours: Long,
    calendarOpenBeforePlacementDays: Int,
    plannedAbsenceEnabledForHourBasedServiceNeeds: Boolean = false,
) {
    if (requests.isEmpty()) return

    val (userId, isCitizen) =
        when (user) {
            is AuthenticatedUser.Citizen -> Pair(user.evakaUserId, true)
            is AuthenticatedUser.Employee -> Pair(user.evakaUserId, false)
            else -> throw BadRequest("Invalid user type")
        }

    val reservableRange = getReservableRange(now, citizenReservationThresholdHours)
    if (isCitizen && !requests.all { request -> reservableRange.includes(request.date) }) {
        throw BadRequest("Some days are not reservable", "NON_RESERVABLE_DAYS")
    }

    val today = now.toLocalDate()
    val reservationsRange = reservationRequestRange(requests)
    val clubTerms = tx.getClubTerms(reservationsRange)
    val preschoolTerms = tx.getPreschoolTerms(reservationsRange)
    val holidayPeriods = tx.getHolidayPeriodsInRange(reservationsRange)

    val childIds = requests.map { it.childId }.toSet()
    val placements = tx.getReservationPlacements(childIds, reservationsRange.asDateRange())
    val plannedAbsenceEnabledRanges =
        tx.getPlannedAbsenceEnabledRanges(
            childIds,
            reservationsRange,
            plannedAbsenceEnabledForHourBasedServiceNeeds,
        )
    val childReservationDates =
        tx.getReservationDatesForChildrenInRange(childIds, reservationsRange)
    val childAbsenceDates = tx.getAbsenceDatesForChildrenInRange(childIds, reservationsRange)

    val isReservableChild = { req: DailyReservationRequest ->
        placements[req.childId]
            ?.find { it.range.includes(req.date) }
            ?.type
            ?.scheduleType(req.date, clubTerms, preschoolTerms) == ScheduleType.RESERVATION_REQUIRED
    }
    val reservationEnabledPlacementRangesByChild =
        tx.getReservationEnabledPlacementRangesByChild(childIds)

    val holidayPeriodEffect = { req: DailyReservationRequest ->
        val holidayPeriod = holidayPeriods.find { it.period.includes(req.date) }
        val reservationEnabledPlacementRanges =
            reservationEnabledPlacementRangesByChild[req.childId]
        if (holidayPeriod != null && reservationEnabledPlacementRanges != null) {
            holidayPeriod.effect(
                today,
                reservationEnabledPlacementRanges,
                calendarOpenBeforePlacementDays,
            )
        } else {
            null
        }
    }

    val validated =
        requests
            .asSequence()
            .mapNotNull { request ->
                val isReservable = isReservableChild(request)
                val effect = holidayPeriodEffect(request)
                if (effect is HolidayPeriodEffect.NotYetReservable) {
                    // Not allowed to make any changes
                    null
                } else if (effect is HolidayPeriodEffect.ReservationsOpen) {
                    // Everything is allowed on open holiday periods, but reservations with times
                    // are changed to reservations without times in a later step
                    request
                } else if (effect is HolidayPeriodEffect.ReservationsClosed) {
                    // Only reservations with times are allowed on closed holiday periods
                    if (isReservable && request is DailyReservationRequest.Present) {
                        throw BadRequest("Reservations in closed holiday periods must have times")
                    }
                    if (isCitizen) {
                        // Citizens cannot add reservations on days without existing
                        // reservations OR with absences on closed holiday periods
                        val hasReservation =
                            (childReservationDates[request.childId] ?: setOf()).contains(
                                request.date,
                            )
                        val hasAbsence =
                            (childAbsenceDates[request.childId] ?: setOf()).contains(request.date)

                        when (request) {
                            // if placement start date is after holiday period response deadline
                            // reservation is allowed
                            is DailyReservationRequest.Reservations,
                            is DailyReservationRequest.Present -> {
                                request.takeIf { hasReservation && !hasAbsence }
                            }

                            is DailyReservationRequest.Absent -> {
                                request
                            }

                            is DailyReservationRequest.Nothing -> {
                                null
                            }
                        }
                    } else {
                        request
                    }
                } else {
                    // Not a holiday period - only reservations with times are allowed
                    if (isReservable && request is DailyReservationRequest.Present) {
                        throw BadRequest("Reservations outside holiday periods must have times")
                    }
                    request
                }
            }
            // Don't create reservations for children whose placement type doesn't require them
            .map { request ->
                when (request) {
                    is DailyReservationRequest.Reservations,
                    is DailyReservationRequest.Present -> {
                        if (!isReservableChild(request)) {
                            DailyReservationRequest.Nothing(request.childId, request.date)
                        } else {
                            request
                        }
                    }

                    else -> {
                        request
                    }
                }
            }
            // Transform `Reservation` to `Present` on open holiday period days
            .map { request ->
                if (
                    request is DailyReservationRequest.Reservations &&
                        holidayPeriodEffect(request) is HolidayPeriodEffect.ReservationsOpen
                ) {
                    DailyReservationRequest.Present(request.childId, request.date)
                } else {
                    request
                }
            }
            .toList()

    val deletedAbsences =
        if (isCitizen) {
            tx.clearOldCitizenEditableAbsences(
                validated.map { it.childId to it.date },
                reservableRange,
            )
        } else {
            tx.clearOldAbsences(validated.map { it.childId to it.date })
        }

    // Keep old reservations in the confirmed range if absences are added on top of them
    val (absenceRequests, otherRequests) =
        validated.partition { it is DailyReservationRequest.Absent }
    val deletedReservations =
        tx.clearOldReservations(
            absenceRequests
                .filter { reservableRange.includes(it.date) }
                .map { it.childId to it.date } + otherRequests.map { it.childId to it.date },
        )

    val upsertedReservations =
        tx.insertValidReservations(
            user.evakaUserId,
            now,
            validated.filterIsInstance<DailyReservationRequest.Reservations>().flatMap { res ->
                listOfNotNull(res.reservation, res.secondReservation).map {
                    ReservationInsert(res.childId, res.date, it)
                }
            } +
                validated.filterIsInstance<DailyReservationRequest.Present>().map {
                    ReservationInsert(it.childId, it.date, null)
                },
        )

    val fullDayAbsences =
        validated.filterIsInstance<DailyReservationRequest.Absent>().map {
            val plannedAbsenceEnabled =
                plannedAbsenceEnabledRanges[it.childId]?.includes(it.date) ?: false
            FullDayAbsenseUpsert(
                it.childId,
                it.date,
                if (plannedAbsenceEnabled && reservableRange.includes(it.date))
                    AbsenceType.PLANNED_ABSENCE
                else AbsenceType.OTHER_ABSENCE,
                AbsenceType.OTHER_ABSENCE,
            )
        }
    val upsertedFullDayAbsences =
        if (fullDayAbsences.isNotEmpty()) {
            tx.upsertFullDayAbsences(userId, now, fullDayAbsences)
        } else {
            emptyList()
        }

    val fixedScheduleAbsences =
        validated.filterIsInstance<DailyReservationRequest.Reservations>().flatMap { req ->
            val placement =
                placements[req.childId]?.find { p -> p.range.includes(req.date) }
                    ?: return@flatMap emptyList()
            val plannedAbsenceEnabled =
                plannedAbsenceEnabledRanges[req.childId]?.includes(req.date) ?: false
            getExpectedAbsenceCategories(
                    req.date,
                    listOfNotNull(req.reservation, req.secondReservation),
                    placement.type,
                    placement.unitLanguage,
                    placement.dailyPreschoolTime,
                    placement.dailyPreparatoryTime,
                    preschoolTerms.find { it.extendedTerm.includes(req.date) },
                )
                ?.map {
                    AbsenceUpsert(
                        req.childId,
                        req.date,
                        it,
                        if (
                            plannedAbsenceEnabled &&
                                reservableRange.includes(req.date) &&
                                it == AbsenceCategory.BILLABLE
                        ) {
                            AbsenceType.PLANNED_ABSENCE
                        } else {
                            AbsenceType.OTHER_ABSENCE
                        },
                    )
                } ?: emptyList()
        }
    val upsertedFixedScheduleAbsences =
        if (fixedScheduleAbsences.isNotEmpty()) {
            tx.upsertAbsences(now, user.evakaUserId, fixedScheduleAbsences)
        } else {
            emptyList()
        }

    audit
        .add(deletedAbsences)
        .add(upsertedFullDayAbsences + upsertedFixedScheduleAbsences)
        .add(deletedReservations)
        .add(upsertedReservations)
}

data class ChildDatePresence(
    val date: LocalDate,
    val childId: ChildId,
    val unitId: DaycareId,
    val reservations: List<Reservation>,
    val attendances: List<ChildAttendanceUpsert>,
    val absenceBillable: AbsenceType?,
    val absenceNonbillable: AbsenceType?,
)

data class ChildAttendanceUpsert(val id: ChildAttendanceId?, val interval: TimeInterval)

fun upsertChildDatePresence(
    tx: Database.Transaction,
    userId: EvakaUserId,
    now: HelsinkiDateTime,
    input: ChildDatePresence,
    audit: AuditContext,
    calendarOpenBeforePlacementDays: Int,
) {
    val placementType =
        tx.getChildPlacementTypes(setOf(input.childId), input.date)[input.childId]
            ?: throw BadRequest("No placement")
    input.validate(now, placementType)

    // check which of the reservations already exist, so that they won't be unnecessarily replaced
    // and metadata lost
    val reservations =
        input.reservations.map { reservation ->
            val existingId =
                tx.createQuery {
                        sql(
                            """
            SELECT id 
            FROM attendance_reservation ar
            WHERE date = ${bind(input.date)} AND child_id = ${bind(input.childId)} AND
            ${when (reservation) {
                is Reservation.NoTimes -> "start_time IS NULL AND end_time IS NULL"
                is Reservation.Times -> "start_time = ${bind(reservation.range.start)} AND end_time = ${bind(reservation.range.end)}"
            }}
        """,
                        )
                    }
                    .exactlyOneOrNull<AttendanceReservationId>()
            reservation to existingId
        }

    val requestedAbsences =
        mapOfNotNullValues(
            AbsenceCategory.NONBILLABLE to input.absenceNonbillable,
            AbsenceCategory.BILLABLE to input.absenceBillable,
        )

    // New markings are not saved on a holiday period whose reservations have not opened yet. A
    // changed marking cannot be told apart from a removed and an added one, so when the request
    // has anything new, the existing reservations and absences are kept as they are
    val keepExisting =
        tx.getNotYetReservableHolidayPeriods(
                now.toLocalDate(),
                setOf(input.childId),
                calendarOpenBeforePlacementDays,
            )
            .isNotYetReservable(input.childId, input.date) &&
            (reservations.any { it.second == null } ||
                requestedAbsences.any { (category, type) ->
                    !tx.absenceExists(input.date, input.childId, category, type)
                })

    val deletedReservations =
        if (keepExisting) emptyList()
        else
            tx.deleteReservations(
                date = input.date,
                childId = input.childId,
                skip = reservations.mapNotNull { it.second },
            )

    val insertedReservations =
        if (keepExisting) emptyList()
        else
            reservations
                .filter { it.second == null }
                .map { tx.insertReservation(userId, now, input.date, input.childId, it.first) }

    // Not unit-scoped: the calendar shows and saves the child's rows of the date from all units
    val oldAttendances = tx.deleteAttendancesOnDate(input.childId, input.date).associateBy { it.id }
    val inputAttendanceIds = input.attendances.mapNotNull { it.id }.toSet()
    if (!oldAttendances.keys.containsAll(inputAttendanceIds)) {
        throw BadRequest("Unknown id was given")
    }
    val deletedAttendances = oldAttendances.keys - inputAttendanceIds
    val updatedAttendances =
        input.attendances.mapNotNull { attendance ->
            attendance.id?.let {
                tx.reinsertAttendance(oldAttendances.getValue(it), attendance.interval, now, userId)
            }
        }
    val insertedAttendances =
        input.attendances
            .filter { it.id == null }
            .map { attendance ->
                tx.insertAttendance(
                    input.childId,
                    input.unitId,
                    input.date,
                    attendance.interval,
                    now,
                    userId,
                )
            }

    val (insertedAbsences, deletedAbsences) =
        if (keepExisting) Pair(emptyList(), emptyList())
        else
            setChildDateAbsences(
                tx,
                now,
                userId,
                input.childId,
                input.date,
                requestedAbsences,
            )

    audit
        .add(insertedReservations)
        .add(deletedReservations)
        .add(insertedAttendances)
        .add(updatedAttendances)
        .add(deletedAttendances)
        .add(insertedAbsences)
        .add(deletedAbsences)
}

private fun ChildDatePresence.validate(now: HelsinkiDateTime, placementType: PlacementType) {
    if (reservations.size > 2) throw BadRequest("Too many reservations")
    if (reservations.map { it == Reservation.NoTimes }.distinct().size > 1)
        throw BadRequest("Mixed reservation types")
    reservations.filterIsInstance<Reservation.Times>().zipWithNext().forEach { (r1, r2) ->
        if (r2.range.overlaps(r1.range)) throw BadRequest("Overlapping reservation times")
    }

    attendances.zipWithNext().forEach { (a1, a2) ->
        if (a1.interval.overlaps(a2.interval)) throw BadRequest("Overlapping attendance times")
    }

    val threshold = now.toLocalTime().plusMinutes(30)
    attendances.forEach {
        if (
            date == now.toLocalDate() &&
                ((it.interval.end == null && it.interval.startsAfter(threshold)) ||
                    (it.interval.end != null &&
                        it.interval.overlaps(TimeInterval(threshold, null))))
        ) {
            throw BadRequest(
                "Cannot mark attendances into future",
                errorCode = "attendanceInFuture",
            )
        }
    }

    if (
        (absenceBillable != null &&
            !placementType.absenceCategories().contains(AbsenceCategory.BILLABLE)) ||
            (absenceNonbillable != null &&
                !placementType.absenceCategories().contains(AbsenceCategory.NONBILLABLE))
    ) {
        throw BadRequest("Invalid absence category")
    }
}

private fun Database.Transaction.deleteReservations(
    date: LocalDate,
    childId: ChildId,
    skip: List<AttendanceReservationId>,
): List<AttendanceReservationId> {
    return createQuery {
        sql(
            """
        DELETE FROM attendance_reservation
        WHERE date = ${bind(date)} AND child_id = ${bind(childId)} AND NOT (id = ANY (${bind(skip)}))
        RETURNING id
    """,
        )
    }
        .toList<AttendanceReservationId>()
}

private fun Database.Transaction.insertReservation(
    userId: EvakaUserId,
    now: HelsinkiDateTime,
    date: LocalDate,
    childId: ChildId,
    reservation: Reservation,
): AttendanceReservationId {
    return createQuery {
        sql(
            """
        INSERT INTO attendance_reservation (child_id, created_at, created_by, date, start_time, end_time) 
        VALUES (${bind(childId)}, ${bind(now)}, ${bind(userId)}, ${bind(date)}, ${bind(reservation.asTimeRange()?.start)}, ${bind(reservation.asTimeRange()?.end)})
        RETURNING id
    """,
        )
    }
        .exactlyOne<AttendanceReservationId>()
}

data class UsedServiceResult(
    val reservedMinutes: Long,
    val usedServiceMinutes: Long,
    val usedServiceRanges: List<TimeRange>,
)

fun computeUsedService(
    today: LocalDate,
    date: LocalDate,
    serviceNeedHours: Int,
    placementType: PlacementType,
    preschoolTime: TimeRange?,
    preparatoryTime: TimeRange?,
    operationDates: Set<LocalDate>,
    shiftCareType: ShiftCareType,
    absences: List<Pair<AbsenceType, AbsenceCategory>>,
    reservations: List<TimeRange>,
    attendances: List<TimeInterval>,
): UsedServiceResult {
    // Today's date is taken to be "in the future" if child has no attendances today or there's an
    // ongoing attendance
    val isDateInFuture =
        (date > today) ||
            (date == today && (attendances.isEmpty() || attendances.any { it.end == null }))

    val absenceTypes = absences.map { it.first }.toSet()
    val absenceCategories = absences.map { it.second }.toSet()
    val isFreeAbsence =
        absenceTypes == setOf(AbsenceType.FREE_ABSENCE) &&
            absenceCategories == placementType.absenceCategories()
    val isRefundedAbsence =
        absenceTypes.intersect(
            setOf(AbsenceType.FORCE_MAJEURE, AbsenceType.FREE_ABSENCE, AbsenceType.PARENTLEAVE),
        ) == absenceTypes && absenceCategories == placementType.absenceCategories()

    // days used in average calc
    val daysInMonth =
        if (isRefundedAbsence) {
            val range = FiniteDateRange.ofMonth(date)
            operationDates.count { range.includes(it) }
        } else {
            21
        }
    val dailyAverageRoundedDown = (serviceNeedHours.toDouble() * 60 / daysInMonth).toLong()

    // Five-year-olds get 4 hours for free
    val freeMinutes =
        when (placementType) {
            PlacementType.DAYCARE_FIVE_YEAR_OLDS -> 4 * 60
            else -> 0
        }

    if (operationDates.contains(date) && isFreeAbsence) {
        return if (isDateInFuture) {
            UsedServiceResult(
                reservedMinutes = dailyAverageRoundedDown,
                usedServiceMinutes = 0,
                usedServiceRanges = emptyList(),
            )
        } else
            UsedServiceResult(
                reservedMinutes = dailyAverageRoundedDown,
                usedServiceMinutes = maxOf(0, dailyAverageRoundedDown - freeMinutes),
                usedServiceRanges = emptyList(),
            )
    }

    val endedAttendances = attendances.mapNotNull { it.asTimeRange() }

    if (!operationDates.contains(date) && shiftCareType != ShiftCareType.INTERMITTENT) {
        return UsedServiceResult(
            reservedMinutes = 0,
            usedServiceMinutes = 0,
            usedServiceRanges = emptyList(),
        )
    }

    val fixedScheduleTimes =
        listOfNotNull(
            placementType.fixedScheduleRange(
                dailyPreschoolTime = preschoolTime,
                dailyPreparatoryTime = preparatoryTime,
            ),
        )
    val effectiveReservations = TimeSet.of(reservations).removeAll(fixedScheduleTimes)

    val minutesOf = { timeSet: TimeSet ->
        maxOf(0, timeSet.ranges().sumOf { it.duration.toMinutes() } - freeMinutes)
    }

    if (isDateInFuture) {
        return UsedServiceResult(
            reservedMinutes = minutesOf(effectiveReservations),
            usedServiceMinutes = 0,
            usedServiceRanges = emptyList(),
        )
    }

    val absenceCategoriesByType = absences.groupBy({ it.first }, { it.second })
    val isPlannedAbsence =
        (absenceTypes == setOf(AbsenceType.PLANNED_ABSENCE) &&
            absenceCategories == placementType.absenceCategories()) ||
            (absenceCategoriesByType[AbsenceType.PLANNED_ABSENCE]?.contains(
                AbsenceCategory.BILLABLE,
            ) == true)

    if (endedAttendances.isEmpty() && isPlannedAbsence) {
        return UsedServiceResult(
            reservedMinutes = 0,
            usedServiceMinutes = 0,
            usedServiceRanges = emptyList(),
        )
    }

    if (operationDates.contains(date) && reservations.isEmpty() && endedAttendances.isEmpty()) {
        return UsedServiceResult(
            reservedMinutes = 0,
            usedServiceMinutes = maxOf(0, dailyAverageRoundedDown - freeMinutes),
            usedServiceRanges = emptyList(),
        )
    }

    val effectiveAttendances = TimeSet.of(endedAttendances).removeAll(fixedScheduleTimes)
    val usedService = effectiveReservations + effectiveAttendances

    return UsedServiceResult(
        reservedMinutes = minutesOf(effectiveReservations),
        usedServiceMinutes = minutesOf(usedService),
        usedServiceRanges = usedService.ranges().toList(),
    )
}
