// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.attendance

import evaka.core.Audit
import evaka.core.AuditId
import evaka.core.absence.getDaycareIdByGroup
import evaka.core.attendance.RealtimeStaffAttendanceController.OpenGroupAttendanceResponse
import evaka.core.changes
import evaka.core.daycare.DaycareInfo
import evaka.core.daycare.getDaycare
import evaka.core.shared.DaycareId
import evaka.core.shared.EmployeeId
import evaka.core.shared.GroupId
import evaka.core.shared.StaffAttendanceExternalId
import evaka.core.shared.StaffAttendanceRealtimeId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.mapPSQLException
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.DateTimeRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.FiniteDateTimeRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import org.jdbi.v3.core.JdbiException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/employee-mobile/realtime-staff-attendances")
class MobileRealtimeStaffAttendanceController(private val ac: AccessControl) {
    @GetMapping
    fun getAttendancesByUnit(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestParam startDate: LocalDate? = null,
        @RequestParam endDate: LocalDate? = null,
    ): CurrentDayStaffAttendanceResponse {
        val today = clock.today()
        val dateRange = FiniteDateRange(startDate ?: today, endDate ?: today)
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_REALTIME_STAFF_ATTENDANCES,
                        unitId,
                    )
                    val unit = tx.getDaycare(unitId) ?: throw NotFound("Unit $unitId not found")
                    val unitOperationalDays =
                        dateRange.dates().filter { date -> isOperationalDay(date, unit) }.toList()

                    CurrentDayStaffAttendanceResponse(
                        staff =
                            tx.getStaffAttendances(
                                unitId = unitId,
                                dateRange = dateRange,
                                now = clock.now(),
                            ),
                        extraAttendances = tx.getExternalStaffAttendances(unitId),
                        operationalDays = unitOperationalDays,
                    )
                }
            }
            .also {
                Audit.UnitStaffAttendanceRead.log(
                    targetId = AuditId(unitId),
                    meta =
                        mapOf(
                            "staffCount" to it.staff.size,
                            "externalStaffCount" to it.extraAttendances.size,
                        ),
                )
            }
    }

    @GetMapping("/employee")
    fun getEmployeeAttendances(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestParam employeeId: EmployeeId,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
    ): StaffMemberWithOperationalDays {
        if (from.isAfter(to)) {
            throw BadRequest("Start must be before or equal to the end")
        }
        val range = FiniteDateRange(from, to)
        if (range.durationInDays() > 6 * 7) {
            throw BadRequest("Only 6 weeks of staff attendances may be fetched at once")
        }
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_REALTIME_STAFF_ATTENDANCES,
                        unitId,
                    )
                    val unit = tx.getDaycare(unitId) ?: throw NotFound("Unit $unitId not found")
                    val unitOperationalDays =
                        range.dates().filter { date -> isOperationalDay(date, unit) }.toList()

                    val staffMember =
                        tx.getStaffAttendances(
                                unitId = unitId,
                                dateRange = range,
                                now = clock.now(),
                                employeeId = employeeId,
                            )
                            .find { it.employeeId == employeeId } ?: throw NotFound()

                    StaffMemberWithOperationalDays(
                        staffMember = staffMember,
                        operationalDays = unitOperationalDays,
                        otherUnitAttendances =
                            tx.getStaffAttendancesInOtherUnits(
                                unitId,
                                setOf(employeeId),
                                range.asFiniteDateTimeRange(),
                                clock.today(),
                            ),
                    )
                }
            }
            .also {
                Audit.UnitStaffAttendanceRead.log(
                    targetId = AuditId(unitId),
                    objectId = AuditId(employeeId),
                )
            }
    }

    data class StaffArrivalRequest(
        val employeeId: EmployeeId,
        val pinCode: String,
        val groupId: GroupId,
        val time: LocalTime,
        val type: StaffAttendanceType?,
        val hasStaffOccupancyEffect: Boolean?,
    )

    @PostMapping("/arrival")
    fun markArrival(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestBody body: StaffArrivalRequest,
    ) {
        val (updates, changes) =
            try {
                db.connect { dbc ->
                    val unitId = dbc.transaction { tx ->
                        ac.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Group.MARK_ARRIVAL,
                            body.groupId,
                        )
                        tx.getDaycareIdByGroup(body.groupId)
                    }
                    ac.verifyPinCodeAndThrow(dbc, unitId, body.employeeId, body.pinCode, clock)

                    dbc.transaction { tx ->
                        val plannedAttendances =
                            tx.getPlannedStaffAttendances(body.employeeId, clock.now())
                        val ongoingAttendance = tx.getOngoingAttendance(body.employeeId)
                        val latestDepartureToday =
                            tx.getLatestDepartureToday(body.employeeId, clock.today())
                        val attendances =
                            createAttendancesFromArrival(
                                clock.now(),
                                plannedAttendances,
                                ongoingAttendance,
                                latestDepartureToday,
                                body,
                            )
                        val occupancyCoefficient =
                            body.hasStaffOccupancyEffect?.let {
                                if (it) occupancyCoefficientSeven else occupancyCoefficientZero
                            }
                                ?: tx.getOccupancyCoefficientForEmployee(
                                    body.employeeId,
                                    body.groupId,
                                )
                                ?: BigDecimal.ZERO
                        val updates = attendances.mapNotNull { attendance ->
                            tx.upsertStaffAttendance(
                                attendance.id,
                                attendance.employeeId,
                                attendance.groupId,
                                attendance.period,
                                occupancyCoefficient,
                                attendance.type,
                                false,
                                clock.now(),
                                user.evakaUserId,
                            )
                        }
                        updates to
                            updates.map {
                                changes(it.old, it.new, StaffAttendanceRealtimeAudit.fields)
                            }
                    }
                }
            } catch (e: JdbiException) {
                throw mapPSQLException(e)
            }
        Audit.StaffAttendanceArrivalCreate.log(
            targetId = AuditId(listOf(body.groupId, body.employeeId)),
            objectId = AuditId(updates.mapNotNull { it.new.id }),
            meta = mapOf("changes" to changes),
        )
    }

    data class StaffDepartureRequest(
        val employeeId: EmployeeId,
        val groupId: GroupId,
        val pinCode: String,
        val time: LocalTime,
        val type: StaffAttendanceType?,
    )

    @PostMapping("/departure")
    fun markDeparture(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestBody body: StaffDepartureRequest,
    ) {
        val (updates, changes) =
            db.connect { dbc ->
                val unitId = dbc.transaction { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Group.MARK_DEPARTURE,
                        body.groupId,
                    )
                    tx.getDaycareIdByGroup(body.groupId)
                }
                ac.verifyPinCodeAndThrow(dbc, unitId, body.employeeId, body.pinCode, clock)

                dbc.transaction { tx ->
                    val plannedAttendances =
                        tx.getPlannedStaffAttendances(body.employeeId, clock.now())
                    val ongoingAttendance =
                        tx.getOngoingAttendance(body.employeeId)
                            ?: throw BadRequest("No ongoing staff attendance found")
                    val attendances =
                        createAttendancesFromDeparture(
                            clock.now(),
                            plannedAttendances,
                            ongoingAttendance,
                            body,
                        )
                    val occupancyCoefficient = ongoingAttendance.occupancyCoefficient
                    val updates = attendances.mapNotNull { attendance ->
                        tx.upsertStaffAttendance(
                            attendance.id,
                            attendance.employeeId,
                            attendance.groupId,
                            attendance.period,
                            occupancyCoefficient,
                            attendance.type,
                            false,
                            clock.now(),
                            user.evakaUserId,
                        )
                    }
                    updates to
                        updates.map { changes(it.old, it.new, StaffAttendanceRealtimeAudit.fields) }
                }
            }
        Audit.StaffAttendanceDepartureCreate.log(
            targetId = AuditId(listOf(body.groupId, body.employeeId)),
            objectId = AuditId(updates.mapNotNull { it.new.id }),
            meta = mapOf("changes" to changes),
        )
    }

    data class StaffAttendanceUpdateRequest(
        val employeeId: EmployeeId,
        val pinCode: String,
        val date: LocalDate,
        val rows: List<RealtimeStaffAttendanceController.StaffAttendanceUpsert>,
    )

    data class StaffAttendanceUpdateResponse(
        val deleted: List<StaffAttendanceRealtimeId>,
        val inserted: List<StaffAttendanceRealtimeId>,
    )

    @PutMapping
    fun setAttendances(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestBody body: StaffAttendanceUpdateRequest,
    ): StaffAttendanceUpdateResponse {
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.UPDATE_STAFF_ATTENDANCES,
                        unitId,
                    )
                }
                ac.verifyPinCodeAndThrow(dbc, unitId, body.employeeId, body.pinCode, clock)

                if (body.rows.any { it.period.start.toLocalDate() != body.date })
                    throw BadRequest("Attendances outside given date")
                if (body.rows.any { !it.departsAfterArrival() })
                    throw BadRequest("Departure time must be after arrival time")
                requireNoOverlapsBetween(body.rows)

                try {
                    dbc.transaction { tx ->
                        val groupIds = body.rows.mapNotNull { it.groupId }.distinct()
                        if (
                            !groupIds.all { groupId -> tx.getDaycareIdByGroup(groupId) == unitId }
                        ) {
                            throw BadRequest("Group is not in unit")
                        }

                        val oldAttendances =
                            tx.deleteStaffAttendancesOnDate(unitId, body.employeeId, body.date)
                                .associateBy { it.id }
                        val ids = body.rows.mapNotNull { it.id }.toSet()
                        if (!oldAttendances.keys.containsAll(ids)) {
                            throw BadRequest("Unknown id was given")
                        }

                        requireNoOverlapsWithExistingStaffAttendances(
                            tx,
                            body.employeeId,
                            body.rows,
                        )

                        val updated =
                            body.rows.mapNotNull { row ->
                                val occupancyCoefficient =
                                    if (row.hasStaffOccupancyEffect) occupancyCoefficientSeven
                                    else occupancyCoefficientZero
                                val old = row.id?.let { oldAttendances.getValue(it) }
                                if (old == null) {
                                    tx.upsertStaffAttendance(
                                        attendanceId = null,
                                        employeeId = body.employeeId,
                                        groupId = row.groupId,
                                        period = row.period,
                                        occupancyCoefficient = occupancyCoefficient,
                                        type = row.type,
                                        departedAutomatically = false,
                                        modifiedAt = clock.now(),
                                        modifiedBy = user.evakaUserId,
                                    )
                                } else {
                                    tx.reinsertStaffAttendance(
                                        old = old,
                                        groupId = row.groupId,
                                        period = row.period,
                                        occupancyCoefficient = occupancyCoefficient,
                                        type = row.type,
                                        modifiedAt = clock.now(),
                                        modifiedBy = user.evakaUserId,
                                    )
                                }
                            }

                        val updates =
                            updated +
                                oldAttendances.values
                                    .filterNot { ids.contains(it.id) }
                                    .map { StaffAttendanceRealtimeChange(old = it.toAudit()) }
                        updates to
                            updates.map {
                                changes(it.old, it.new, StaffAttendanceRealtimeAudit.fields)
                            }
                    }
                } catch (e: JdbiException) {
                    throw mapStaffAttendanceWriteException(e)
                }
            }
            .also { (updates, changes) ->
                Audit.StaffAttendanceUpdate.log(
                    targetId = AuditId(body.employeeId),
                    objectId =
                        AuditId(
                            (updates.mapNotNull { it.new.id } + updates.mapNotNull { it.old.id })
                                .distinct(),
                        ),
                    meta = mapOf("date" to body.date, "changes" to changes),
                )
            }
            .let { (updates, _) ->
                StaffAttendanceUpdateResponse(
                    deleted =
                        updates.mapNotNull {
                            if (it.old.id != null && it.new.id == null) it.old.id else null
                        },
                    inserted =
                        updates.mapNotNull {
                            if (it.old.id != null && it.new.id == null) null else it.new.id
                        },
                )
            }
    }

    data class ExternalStaffArrivalRequest(
        val name: String,
        val groupId: GroupId,
        val arrived: LocalTime,
        val hasStaffOccupancyEffect: Boolean,
    )

    @PostMapping("/arrival-external")
    fun markExternalArrival(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestBody body: ExternalStaffArrivalRequest,
    ): StaffAttendanceExternalId {
        val arrivedTimeHDT = clock.now().withTime(body.arrived)
        val nowHDT = clock.now()
        val arrivedTimeOrDefault = if (arrivedTimeHDT.isBefore(nowHDT)) arrivedTimeHDT else nowHDT

        return db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Group.MARK_EXTERNAL_ARRIVAL,
                        body.groupId,
                    )

                    it.markExternalStaffArrival(
                        ExternalStaffArrival(
                            name = body.name,
                            groupId = body.groupId,
                            arrived = arrivedTimeOrDefault,
                            occupancyCoefficient =
                                if (body.hasStaffOccupancyEffect) occupancyCoefficientSeven
                                else occupancyCoefficientZero,
                            modifiedAt = nowHDT,
                            modifiedBy = user.evakaUserId,
                        ),
                    )
                }
            }
            .also { staffAttendanceExternalId ->
                Audit.StaffAttendanceArrivalExternalCreate.log(
                    targetId = AuditId(body.groupId),
                    objectId = AuditId(staffAttendanceExternalId),
                )
            }
    }

    data class ExternalStaffDepartureRequest(
        val attendanceId: StaffAttendanceExternalId,
        val time: LocalTime,
    )

    @PostMapping("/departure-external")
    fun markExternalDeparture(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestBody body: ExternalStaffDepartureRequest,
    ) {
        db.connect { dbc ->
            // todo: convert to action auth
            val attendance =
                dbc.read { it.getExternalStaffAttendance(body.attendanceId) }
                    ?: throw NotFound("attendance not found")
            dbc.read {
                ac.requirePermissionFor(
                    it,
                    user,
                    clock,
                    Action.Group.MARK_EXTERNAL_DEPARTURE,
                    attendance.groupId,
                )
            }

            val departedTimeHDT = clock.now().withTime(body.time)
            val nowHDT = clock.now()
            val departedTimeOrDefault =
                if (departedTimeHDT.isBefore(nowHDT)) departedTimeHDT else nowHDT

            dbc.transaction {
                it.markExternalStaffDeparture(
                    ExternalStaffDeparture(
                        id = body.attendanceId,
                        departed = departedTimeOrDefault,
                        modifiedAt = nowHDT,
                        modifiedBy = user.evakaUserId,
                    ),
                )
            }
        }
        Audit.StaffAttendanceDepartureExternalCreate.log(targetId = AuditId(body.attendanceId))
    }

    val ALLOWED_TIME_DRIFT_MINUTES = 1
    val ATTENDANCE_MARKING_ALLOWED_THRESHOLD_MINUTES = 30L + ALLOWED_TIME_DRIFT_MINUTES
    val ALLOWED_DIFF_FROM_PLAN_MINUTES = 5L

    fun createAttendancesFromArrival(
        now: HelsinkiDateTime,
        plans: List<PlannedStaffAttendance>,
        ongoingAttendance: StaffAttendance?,
        latestDepartureToday: StaffAttendance?,
        arrival: StaffArrivalRequest,
    ): List<StaffAttendance> {
        val arrivalTime =
            now.withTime(arrival.time).takeIf {
                it <= now.plusMinutes(ATTENDANCE_MARKING_ALLOWED_THRESHOLD_MINUTES) &&
                    it >= now.minusMinutes(ATTENDANCE_MARKING_ALLOWED_THRESHOLD_MINUTES)
            }
                ?: throw BadRequest(
                    "Arrival time is not allowed to differ from now for more than $ATTENDANCE_MARKING_ALLOWED_THRESHOLD_MINUTES minutes",
                )

        fun createNewAttendance(
            arrived: HelsinkiDateTime,
            departed: HelsinkiDateTime?,
            type: StaffAttendanceType,
        ) =
            StaffAttendance(
                id = null,
                employeeId = arrival.employeeId,
                groupId = if (type.presentInGroup()) arrival.groupId else null,
                period = DateTimeRange(arrived, departed),
                occupancyCoefficient = BigDecimal.ZERO,
                type = type,
            )

        if (plans.isEmpty()) {
            return listOf(createNewAttendance(arrivalTime, null, StaffAttendanceType.PRESENT))
        }

        if (ongoingAttendance != null && ongoingAttendance.type.presentInGroup()) {
            throw BadRequest("Trying to mark an arrival for an employee that is already present")
        }

        if (arrival.type == StaffAttendanceType.JUSTIFIED_CHANGE) {
            return listOf(
                createNewAttendance(arrivalTime, null, StaffAttendanceType.JUSTIFIED_CHANGE),
            )
        }

        val planStart = plans.minOf { it.period.start }
        if (arrivalTime < planStart.minusMinutes(ALLOWED_DIFF_FROM_PLAN_MINUTES)) {
            return when (arrival.type) {
                StaffAttendanceType.OVERTIME -> {
                    listOf(createNewAttendance(arrivalTime, null, arrival.type))
                }

                else -> {
                    throw BadRequest(
                        "Staff attendance type ${arrival.type} cannot be used when arrived $ALLOWED_DIFF_FROM_PLAN_MINUTES minutes before plan start",
                    )
                }
            }
        }

        if (arrivalTime > planStart.plusMinutes(ALLOWED_DIFF_FROM_PLAN_MINUTES)) {
            return when (arrival.type) {
                StaffAttendanceType.JUSTIFIED_CHANGE,
                StaffAttendanceType.TRAINING,
                StaffAttendanceType.OTHER_WORK,
                StaffAttendanceType.SICKNESS,
                StaffAttendanceType.CHILD_SICKNESS,
                null -> {
                    if (ongoingAttendance != null && ongoingAttendance.type != arrival.type) {
                        throw BadRequest(
                            "Arrival type ${arrival.type} does not match ongoing attendance type ${ongoingAttendance.type}",
                        )
                    }
                    if (
                        ongoingAttendance != null && arrivalTime <= ongoingAttendance.period.start
                    ) {
                        throw BadRequest(
                            "Arrival time must be after the start of the ongoing attendance",
                        )
                    }
                    listOfNotNull(
                        ongoingAttendance?.copy(
                            period = ongoingAttendance.period.copy(end = arrivalTime),
                        )
                            ?: if (arrival.type == null || latestDepartureToday != null) null
                            else createNewAttendance(planStart, arrivalTime, arrival.type),
                        createNewAttendance(arrivalTime, null, StaffAttendanceType.PRESENT),
                    )
                }

                else -> {
                    throw BadRequest(
                        "Staff attendance type ${arrival.type} cannot be used when arrived $ALLOWED_DIFF_FROM_PLAN_MINUTES minutes after plan start",
                    )
                }
            }
        }

        return if (arrival.type == null) {
            listOf(createNewAttendance(arrivalTime, null, StaffAttendanceType.PRESENT))
        } else {
            throw BadRequest(
                "Staff attendance type should not be used when arrived within $ALLOWED_DIFF_FROM_PLAN_MINUTES minutes of plan start",
            )
        }
    }

    fun createAttendancesFromDeparture(
        now: HelsinkiDateTime,
        plans: List<PlannedStaffAttendance>,
        ongoingAttendance: StaffAttendance,
        departure: StaffDepartureRequest,
    ): List<StaffAttendance> {
        val departureTime =
            now.withTime(departure.time).takeIf { it <= now }
                ?: throw BadRequest("Departure time cannot be in the future")

        val endedAttendance =
            ongoingAttendance.copy(
                period =
                    FiniteDateTimeRange.tryCreate(ongoingAttendance.period.start, departureTime)
                        ?.asDateTimeRange()
                        ?: throw BadRequest("Departure time must be after arrival time"),
            )

        fun createNewAttendance(
            arrived: HelsinkiDateTime,
            departed: HelsinkiDateTime?,
            type: StaffAttendanceType,
        ) =
            StaffAttendance(
                id = null,
                employeeId = departure.employeeId,
                groupId = null,
                period = DateTimeRange(arrived, departed),
                occupancyCoefficient = BigDecimal.ZERO,
                type = type,
            )

        if (plans.isEmpty()) {
            return listOf(endedAttendance)
        }

        if (!ongoingAttendance.type.presentInGroup()) {
            throw BadRequest(
                "Trying to mark a departure for an employee that is not present in group",
            )
        }

        // If no reason is given, just end whatever is going on
        if (departure.type == null) {
            return listOf(endedAttendance)
        }

        if (departure.type == StaffAttendanceType.JUSTIFIED_CHANGE) {
            return listOf(
                endedAttendance.copy(
                    type =
                        if (ongoingAttendance.type == StaffAttendanceType.PRESENT) {
                            StaffAttendanceType.JUSTIFIED_CHANGE
                        } else {
                            ongoingAttendance.type
                        },
                ),
            )
        }

        val planEnd = plans.maxOf { it.period.end }
        if (departureTime < planEnd.minusMinutes(ALLOWED_DIFF_FROM_PLAN_MINUTES)) {
            return when (departure.type) {
                StaffAttendanceType.TRAINING,
                StaffAttendanceType.OTHER_WORK,
                StaffAttendanceType.SICKNESS,
                StaffAttendanceType.CHILD_SICKNESS -> {
                    listOf(
                        endedAttendance,
                        createNewAttendance(departureTime, null, departure.type),
                    )
                }

                else -> {
                    throw BadRequest(
                        "Staff attendance type ${departure.type} cannot be used when departed $ALLOWED_DIFF_FROM_PLAN_MINUTES minutes or more before plan end",
                    )
                }
            }
        }

        if (departureTime > planEnd.plusMinutes(ALLOWED_DIFF_FROM_PLAN_MINUTES)) {
            return when (departure.type) {
                StaffAttendanceType.OVERTIME -> {
                    listOf(endedAttendance.copy(type = departure.type))
                }

                else -> {
                    throw BadRequest(
                        "Staff attendance type ${departure.type} cannot be used when departed $ALLOWED_DIFF_FROM_PLAN_MINUTES minutes after plan end",
                    )
                }
            }
        }

        return listOf(endedAttendance)
    }

    @GetMapping("open-attendance")
    fun getOpenGroupAttendance(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam userId: EmployeeId,
    ): OpenGroupAttendanceResponse {
        val openAttendance =
            db.connect { dbc ->
                    dbc.read { tx ->
                        ac.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Employee.READ_OPEN_GROUP_ATTENDANCE,
                            userId,
                        )
                        tx.getOpenGroupAttendancesForEmployee(userId)
                    }
                }
                .also { Audit.StaffOpenAttendanceRead.log(targetId = AuditId(userId)) }
        return OpenGroupAttendanceResponse(openAttendance)
    }
}

private fun isOperationalDay(date: LocalDate, unit: DaycareInfo) =
    unit.operationDays.contains(date.dayOfWeek.value) ||
        unit.shiftCareOperationDays?.contains(date.dayOfWeek.value) == true
