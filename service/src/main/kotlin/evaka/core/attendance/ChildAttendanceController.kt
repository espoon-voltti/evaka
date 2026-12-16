// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.attendance

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.CitizenCalendarEnv
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.AbsenceType
import evaka.core.absence.AbsenceUpsert
import evaka.core.absence.Presence
import evaka.core.absence.batchDeleteAbsences
import evaka.core.absence.deleteChildAbsences
import evaka.core.absence.getAbsencesOfChildByDate
import evaka.core.absence.setChildDateAbsences
import evaka.core.absence.upsertAbsences
import evaka.core.daycare.getClubTerm
import evaka.core.daycare.getPreschoolTerm
import evaka.core.holidayperiod.getNotYetReservableHolidayPeriods
import evaka.core.holidayperiod.isNotYetReservable
import evaka.core.note.child.daily.getChildDailyNotesForChildren
import evaka.core.note.child.sticky.getChildStickyNotesForChildren
import evaka.core.person.getFosterParentsForChildren
import evaka.core.person.getGuardiansForChildren
import evaka.core.placement.PlacementType
import evaka.core.reservations.clearOldReservations
import evaka.core.reservations.getExpectedAbsenceCategories
import evaka.core.reservations.getReservableRange
import evaka.core.reservations.getUnitReservations
import evaka.core.shared.AbsenceId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.mapPSQLException
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeInterval
import evaka.core.shared.domain.getOperationalDatesForChildren
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import evaka.core.shared.utils.mapOfNotNullValues
import java.time.LocalDate
import java.time.LocalTime
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class ChildAttendanceController(
    private val accessControl: AccessControl,
    private val featureConfig: FeatureConfig,
    private val citizenCalendarEnv: CitizenCalendarEnv,
) {
    @GetMapping("/employee-mobile/attendances/units/{unitId}/children")
    fun getChildren(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
    ): List<AttendanceChild> {
        val audit = AuditContext().add(unitId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CHILD_ATTENDANCES,
                        unitId,
                    )
                    val now = clock.now()
                    val today = now.toLocalDate()

                    val clubTerm = tx.getClubTerm(today)
                    val preschoolTerm = tx.getPreschoolTerm(today)

                    val childrenBasics = tx.fetchChildrenBasics(unitId, now)
                    val childIds = childrenBasics.asSequence().map { it.id }.toSet()
                    val operationalDatesByChild =
                        tx.getOperationalDatesForChildren(
                            range = FiniteDateRange(today, today.plusDays(7)),
                            children = childIds,
                        )

                    val dailyNotes =
                        tx.getChildDailyNotesForChildren(childIds).associateBy { it.childId }
                    val stickyNotes =
                        tx.getChildStickyNotesForChildren(childIds).groupBy { it.childId }
                    val reservations = tx.getUnitReservations(unitId, today)

                    val childHasGuardian =
                        tx.getGuardiansForChildren(childIds)
                            .map { it.key to it.value.isNotEmpty() }
                            .toMap()

                    val childHasFosterParent =
                        tx.getFosterParentsForChildren(childIds)
                            .map { it.key to it.value.isNotEmpty() }
                            .toMap()

                    childrenBasics.map { child ->
                        AttendanceChild(
                            id = child.id,
                            firstName = child.firstName,
                            lastName = child.lastName,
                            preferredName = child.preferredName,
                            dateOfBirth = child.dateOfBirth,
                            placementType = child.placementType,
                            scheduleType =
                                child.placementType.scheduleType(today, clubTerm, preschoolTerm),
                            operationalDates = operationalDatesByChild[child.id] ?: emptySet(),
                            groupId = child.groupId,
                            backup = child.backup,
                            dailyServiceTimes = child.dailyServiceTimes?.times,
                            dailyNote = dailyNotes[child.id],
                            stickyNotes = stickyNotes[child.id] ?: emptyList(),
                            imageUrl = child.imageUrl,
                            reservations = reservations[child.id] ?: emptyList(),
                            hasGuardian =
                                childHasGuardian[child.id] ?: false ||
                                    childHasFosterParent[child.id] ?: false,
                            shiftCare = child.shiftCare,
                        )
                    }
                }
            }
            .also { children ->
                audit.addMeta("childCount", children.size)
                audit.log(Audit.ChildAttendanceChildrenRead, clock)
            }
    }

    data class ChildAttendanceStatusResponse(
        val absences: List<ChildAbsence>,
        val attendances: List<AttendanceTimes>,
        val status: AttendanceStatus,
    )

    @GetMapping("/employee-mobile/attendances/units/{unitId}/attendances")
    fun getAttendanceStatuses(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
    ): Map<ChildId, ChildAttendanceStatusResponse> {
        val audit = AuditContext().add(unitId)
        val now = clock.now()
        val today = now.toLocalDate()

        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CHILD_ATTENDANCES,
                        unitId,
                    )

                    // Do not return anything for children that have no placement, attendances or
                    // absences; the implicit attendance status is COMING for children returned
                    // by the getChildren() endpoint
                    val childrenAttendances = tx.getUnitChildAttendances(unitId, now)
                    val childrenAbsences = tx.getUnitChildAbsences(unitId, today)
                    val childIds = childrenAttendances.keys + childrenAbsences.keys
                    val childPlacementTypes = tx.getChildPlacementTypes(childIds, today)
                    childIds
                        .asSequence()
                        .map { childId ->
                            val placementType = childPlacementTypes[childId]
                            if (placementType == null) {
                                null
                            } else {
                                val absences = childrenAbsences[childId] ?: emptyList()
                                val attendances = childrenAttendances[childId] ?: emptyList()
                                childId to
                                    ChildAttendanceStatusResponse(
                                        absences,
                                        attendances,
                                        getChildAttendanceStatus(
                                            clock.now(),
                                            placementType,
                                            attendances,
                                            absences,
                                        ),
                                    )
                            }
                        }
                        .filterNotNull()
                        .toMap()
                }
            }
            .also { statuses ->
                audit.addMeta("childCount", statuses.size)
                audit.log(Audit.ChildAttendanceStatusesRead, clock)
            }
    }

    data class ArrivalsRequest(
        val children: Set<ChildId>,
        @DateTimeFormat(pattern = "HH:mm") val arrived: LocalTime,
    )

    @PostMapping("/employee-mobile/attendances/units/{unitId}/arrivals")
    fun postArrivals(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @RequestBody body: ArrivalsRequest,
    ) {
        val today = clock.today()
        val audit = AuditContext().add(unitId).add(body.children).observeDate(today)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_CHILD_ATTENDANCES,
                        unitId,
                    )
                    // Insert in a deterministic order so that two concurrent requests can't
                    // cause a Postgres deadlock while checking the no-overlap exclusion
                    // constraint
                    body.children.sorted().forEach { childId ->
                        // Validate that the child is placed in the unit
                        val _ = tx.fetchChildPlacementBasics(childId, unitId, today)
                        try {
                            tx.insertAttendance(
                                    childId = childId,
                                    unitId = unitId,
                                    date = today,
                                    range = TimeInterval(body.arrived, null),
                                    now = clock.now(),
                                    createdById = user.evakaUserId,
                                )
                                .also { audit.add(it) }
                        } catch (e: Exception) {
                            throw mapPSQLException(e)
                        }
                    }
                }
            }
            .also { audit.log(Audit.ChildAttendancesArrivalCreate, clock) }
    }

    @PostMapping("/employee-mobile/attendances/units/{unitId}/children/{childId}/return-to-coming")
    fun returnToComing(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
    ) {
        val audit = AuditContext().add(unitId).add(childId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_CHILD_ATTENDANCES,
                        unitId,
                    )
                    // Validate that the child is placed in the unit
                    val _ = tx.fetchChildPlacementBasics(childId, unitId, clock.today())

                    val attendance = tx.getOngoingAttendanceForChild(childId, unitId)
                    if (attendance != null) {
                        audit
                            .add(attendance.id)
                            .observeDate(attendance.date)
                            .addMeta("startTime", attendance.startTime)
                        tx.deleteAttendance(attendance.id)
                    }
                }
            }
            .also { audit.log(Audit.ChildAttendancesReturnToComing, clock) }
    }

    data class ExpectedAbsencesOnDeparturesRequest(
        val childIds: Set<ChildId>,
        @DateTimeFormat(pattern = "HH:mm") val departed: LocalTime,
    )

    data class ExpectedAbsencesOnDeparturesResponse(
        val categoriesByChild: Map<ChildId, Set<AbsenceCategory>?>,
    )

    @PostMapping("/employee-mobile/attendances/units/{unitId}/departure/expected-absences")
    fun getExpectedAbsencesOnDepartures(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @RequestBody body: ExpectedAbsencesOnDeparturesRequest,
    ): ExpectedAbsencesOnDeparturesResponse {
        val audit = AuditContext().add(unitId).add(body.childIds)
        val today = clock.today()
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CHILD_ATTENDANCES,
                        unitId,
                    )

                    val ongoingAttendances =
                        tx.getOngoingAttendanceForChildren(body.childIds, unitId)
                    val attendanceTimesToday =
                        tx.getCompletedAttendanceTimesForChildren(body.childIds, unitId, today)

                    val attendanceTimesByChild =
                        body.childIds.associateWith { childId ->
                            val ongoingAttendance =
                                ongoingAttendances[childId]
                                    ?: throw BadRequest("Cannot depart, has not yet arrived")

                            attendanceTimesToday.getOrDefault(childId, emptyList()) +
                                ongoingAttendance.toTimeRange(
                                    HelsinkiDateTime.of(today, body.departed),
                                )
                        }

                    ExpectedAbsencesOnDeparturesResponse(
                        categoriesByChild =
                            getExpectedAbsenceCategories(
                                tx = tx,
                                date = today,
                                attendanceTimesByChild = attendanceTimesByChild,
                            ),
                    )
                }
            }
            .also { audit.log(Audit.ChildAttendancesDepartureRead, clock) }
    }

    data class ChildDeparture(
        val childId: ChildId,
        val absenceTypeNonbillable: AbsenceType?,
        val absenceTypeBillable: AbsenceType?,
    )

    data class DeparturesRequest(
        val departures: List<ChildDeparture>,
        @DateTimeFormat(pattern = "HH:mm") val departed: LocalTime,
    )

    @PostMapping("/employee-mobile/attendances/units/{unitId}/departures")
    fun postDepartures(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @RequestBody body: DeparturesRequest,
    ) {
        val childIds = body.departures.map { it.childId }.toSet()
        val audit = AuditContext().add(unitId).add(childIds)
        db.connect { dbc ->
            dbc.transaction { tx ->
                accessControl.requirePermissionFor(
                    tx,
                    user,
                    clock,
                    Action.Unit.UPDATE_CHILD_ATTENDANCES,
                    unitId,
                )
                val now = clock.now()
                val today = clock.today()

                val ongoingAttendances = tx.getOngoingAttendanceForChildren(childIds, unitId)

                body.departures.forEach { departure ->
                    val childId = departure.childId
                    val ongoingAttendance =
                        ongoingAttendances[childId]
                            ?: throw BadRequest("Cannot depart, child $childId has not yet arrived")
                    audit.add(ongoingAttendance.id).observeDate(ongoingAttendance.date)

                    validateAndSetAbsences(
                        tx = tx,
                        now = now,
                        user = user,
                        unitId = unitId,
                        childId = childId,
                        ongoingAttendance = ongoingAttendance,
                        departed = body.departed,
                        absences =
                            mapOfNotNullValues(
                                AbsenceCategory.NONBILLABLE to departure.absenceTypeNonbillable,
                                AbsenceCategory.BILLABLE to departure.absenceTypeBillable,
                            ),
                        audit = audit,
                    )

                    try {
                        if (ongoingAttendance.date == today) {
                            tx.updateAttendanceEnd(
                                attendanceId = ongoingAttendance.id,
                                endTime = body.departed,
                                now,
                                user.evakaUserId,
                            )
                        } else {
                            tx.updateAttendanceEnd(
                                attendanceId = ongoingAttendance.id,
                                endTime = LocalTime.of(23, 59),
                                now,
                                user.evakaUserId,
                            )
                            generateSequence(ongoingAttendance.date.plusDays(1)) { it.plusDays(1) }
                                .takeWhile { it <= today }
                                .map { date ->
                                    Triple(
                                        date,
                                        LocalTime.of(0, 0),
                                        if (date < today) LocalTime.of(23, 59) else body.departed,
                                    )
                                }
                                .filter { (_, startTime, endTime) -> startTime != endTime }
                                .forEach { (date, startTime, endTime) ->
                                    tx.insertAttendance(
                                            childId,
                                            unitId,
                                            date,
                                            TimeInterval(startTime, endTime),
                                            now,
                                            user.evakaUserId,
                                        )
                                        .also { audit.add(it) }
                                }
                        }
                    } catch (e: Exception) {
                        throw mapPSQLException(e)
                    }
                }
            }
        }

        audit.log(Audit.ChildAttendancesDepartureCreate, clock)
    }

    private fun validateAndSetAbsences(
        tx: Database.Transaction,
        now: HelsinkiDateTime,
        user: AuthenticatedUser,
        unitId: DaycareId,
        childId: ChildId,
        ongoingAttendance: OngoingAttendance,
        departed: LocalTime,
        absences: Map<AbsenceCategory, AbsenceType>,
        audit: AuditContext,
    ) {
        val today = now.toLocalDate()
        val attendanceTimesToday =
            tx.getCompletedAttendanceTimesForChild(childId, unitId, today) +
                ongoingAttendance.toTimeRange(HelsinkiDateTime.of(today, departed))
        val expectedAbsences =
            getExpectedAbsenceCategories(
                tx = tx,
                date = today,
                childId = childId,
                attendanceTimes = attendanceTimesToday,
            )

        // TODO: once calculation works properly for Tampere special cases this could be
        //  changed to `expectedAbsences != null && absences.keys != expectedAbsences`
        if (expectedAbsences != null && absences.keys.any { !expectedAbsences.contains(it) }) {
            throw BadRequest("Absences in request do not match expected absences")
        }

        setChildDateAbsences(
            tx,
            now,
            user.evakaUserId,
            childId,
            now.toLocalDate(),
            absences,
            audit,
        )
    }

    @PostMapping("/employee-mobile/attendances/units/{unitId}/children/{childId}/return-to-present")
    fun returnToPresent(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
    ) {
        val audit = AuditContext().add(unitId).add(childId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_CHILD_ATTENDANCES,
                        unitId,
                    )
                    val now = clock.now()

                    // Validate that the child is placed in the unit
                    val _ = tx.fetchChildPlacementBasics(childId, unitId, clock.today())

                    tx.getChildAttendanceId(childId, unitId, now)?.also {
                        audit.add(it)
                        tx.updateAttendanceEnd(it, endTime = null, now, user.evakaUserId)
                    }
                }
            }
            .also { audit.log(Audit.ChildAttendancesReturnToPresent, clock) }
    }

    data class FullDayAbsenceRequest(val absenceType: AbsenceType)

    @PostMapping("/employee-mobile/attendances/units/{unitId}/children/{childId}/full-day-absence")
    fun postFullDayAbsence(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
        @RequestBody body: FullDayAbsenceRequest,
    ) {
        val now = clock.now()
        val today = now.toLocalDate()
        val audit = AuditContext().add(unitId).add(childId).observeDate(today)

        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_CHILD_ATTENDANCES,
                        unitId,
                    )
                    val placementBasics =
                        tx.fetchChildPlacementBasics(childId, unitId, clock.today())

                    val ongoingAttendance = tx.getOngoingAttendanceForChild(childId, unitId)
                    val completedAttendances =
                        tx.getCompletedAttendanceTimesForChild(childId, unitId, today)
                    if (ongoingAttendance != null || completedAttendances.isNotEmpty()) {
                        throw Conflict("Cannot add full day absence, child already has attendance")
                    }

                    tx.replaceChildAbsences(
                            now,
                            user.evakaUserId,
                            childId,
                            listOf(PlacementTypeDate(today, placementBasics.placementType)),
                            body.absenceType,
                        )
                        .also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.ChildAttendancesFullDayAbsenceCreate, clock) }
    }

    @DeleteMapping(
        "/employee-mobile/attendances/units/{unitId}/children/{childId}/full-day-absence",
    )
    fun cancelFullDayAbsence(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
    ) {
        val today = clock.today()
        val audit = AuditContext().add(unitId).add(childId).observeDate(today)

        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.DELETE_ABSENCE,
                        childId,
                    )
                    val placementType =
                        tx.fetchChildPlacementBasics(childId, unitId, clock.today()).placementType
                    val absenceCategories =
                        tx.getAbsencesOfChildByDate(childId, today).map { it.category }.toSet()
                    val hasFullDayAbsence = placementType.absenceCategories() == absenceCategories
                    if (hasFullDayAbsence) {
                        tx.deleteChildAbsences(childId, today).also { audit.add(it) }
                    } else {
                        throw Conflict("Cannot cancel full day absence, child is not fully absent")
                    }
                }
            }
            .also { audit.log(Audit.ChildAttendancesFullDayAbsenceDelete, clock) }
    }

    data class AbsenceRangeRequest(val absenceType: AbsenceType, val range: FiniteDateRange)

    @PostMapping("/employee-mobile/attendances/units/{unitId}/children/{childId}/absence-range")
    fun postAbsenceRange(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
        @RequestBody body: AbsenceRangeRequest,
    ) {
        val now = clock.now()
        val audit = AuditContext().add(unitId).add(childId).observeDate(body.range.start)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_CHILD_ATTENDANCES,
                        unitId,
                    )
                    val notYetReservableHolidayPeriods =
                        tx.getNotYetReservableHolidayPeriods(
                            clock.today(),
                            setOf(childId),
                            citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        )
                    val typeOnDates =
                        tx.fetchChildPlacementTypeDates(
                                childId,
                                unitId,
                                body.range.start,
                                body.range.end,
                            )
                            .filter { (date, _) ->
                                !notYetReservableHolidayPeriods.isNotYetReservable(childId, date)
                            }

                    // Delete reservations from unconfirmed range
                    val reservableRange =
                        getReservableRange(
                            clock.now(),
                            featureConfig.citizenReservationThresholdHours,
                        )
                    body.range.intersection(reservableRange)?.let { unconfirmedRange ->
                        tx.clearOldReservations(
                                unconfirmedRange
                                    .dates()
                                    .filter {
                                        !notYetReservableHolidayPeriods.isNotYetReservable(
                                            childId,
                                            it,
                                        )
                                    }
                                    .map { childId to it }
                                    .toList(),
                            )
                            .also { audit.add(it) }
                    }
                    tx.replaceChildAbsences(
                            now,
                            user.evakaUserId,
                            childId,
                            typeOnDates,
                            body.absenceType,
                        )
                        .also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.ChildAttendancesAbsenceRangeCreate, clock) }
    }

    @DeleteMapping("/employee-mobile/attendances/units/{unitId}/children/{childId}/absence-range")
    fun deleteAbsenceRange(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable childId: ChildId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
    ) {
        val audit =
            AuditContext()
                .add(unitId)
                .add(childId)
                .observeDate(from)
                .addMeta("from", from)
                .addMeta("to", to)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.DELETE_ABSENCE_RANGE,
                        childId,
                    )
                    tx.deleteAbsencesByFiniteDateRange(childId, FiniteDateRange(from, to)).also {
                        audit.add(it)
                    }
                }
            }
            .also { audit.log(Audit.AbsenceDeleteRange, clock) }
    }
}

data class ChildPlacementBasics(val placementType: PlacementType, val dateOfBirth: LocalDate)

private fun Database.Read.fetchChildPlacementBasics(
    childId: ChildId,
    unitId: DaycareId,
    today: LocalDate,
): ChildPlacementBasics =
    createQuery {
        sql(
            """
SELECT rp.placement_type, c.date_of_birth
FROM person c 
JOIN realized_placement_all(${bind(today)}) rp
ON c.id = rp.child_id
WHERE c.id = ${bind(childId)} AND rp.unit_id = ${bind(unitId)}
LIMIT 1
""",
        )
    }
        .exactlyOneOrNull<ChildPlacementBasics>()
        ?: throw BadRequest("Child $childId has no placement in unit $unitId on date $today")

data class PlacementTypeDate(val date: LocalDate, val placementType: PlacementType)

private fun Database.Read.fetchChildPlacementTypeDates(
    childId: ChildId,
    unitId: DaycareId,
    startDate: LocalDate,
    endDate: LocalDate,
): List<PlacementTypeDate> = createQuery {
    sql(
        """
SELECT DISTINCT d::date AS date, placement_type
FROM generate_series(${bind(startDate)}, ${bind(endDate)}, '1 day') d
JOIN realized_placement_all(d::date) rp ON true
WHERE rp.child_id = ${bind(childId)} AND rp.unit_id = ${bind(unitId)}
""",
    )
}
    .toList()

/**
 * Sets the absence type of every absence category of the placement type on each date, and deletes
 * the absences of the other categories on those dates. Returns the ids of the absences that it
 * deleted, inserted or updated.
 */
private fun Database.Transaction.replaceChildAbsences(
    now: HelsinkiDateTime,
    userId: EvakaUserId,
    childId: ChildId,
    placementTypeDates: List<PlacementTypeDate>,
    absenceType: AbsenceType,
): List<AbsenceId> {
    // Concurrent requests must lock the rows in the same order, or they can deadlock
    val sortedDates = placementTypeDates.sortedBy { it.date }
    val deleted =
        batchDeleteAbsences(
            sortedDates.flatMap { (date, placementType) ->
                (AbsenceCategory.entries.toSet() - placementType.absenceCategories()).map {
                    Presence(childId, date, it)
                }
            },
        )
    val upserted =
        upsertAbsences(
            now,
            userId,
            sortedDates.flatMap { (date, placementType) ->
                placementType.absenceCategories().map { category ->
                    AbsenceUpsert(childId, date, category, absenceType)
                }
            },
        )
    return deleted + upserted
}

private fun getChildAttendanceStatus(
    now: HelsinkiDateTime,
    placementType: PlacementType,
    attendances: List<AttendanceTimes>,
    absences: List<ChildAbsence>,
): AttendanceStatus {
    if (attendances.any { it.departed == null }) {
        return AttendanceStatus.PRESENT
    }

    val hasArrivedToday = attendances.any { it.arrived.toLocalDate() == now.toLocalDate() }
    val hasDepartedRecently = attendances.any {
        it.departed != null && it.departed > now.minusMinutes(30)
    }
    if (hasArrivedToday || hasDepartedRecently) {
        return AttendanceStatus.DEPARTED
    }

    if (isFullyAbsent(placementType, absences)) {
        return AttendanceStatus.ABSENT
    }

    return AttendanceStatus.COMING
}

private fun isFullyAbsent(placementType: PlacementType, absences: List<ChildAbsence>): Boolean {
    val absenceCategories = absences.asSequence().map { it.category }.toSet()
    return placementType.absenceCategories() == absenceCategories
}
