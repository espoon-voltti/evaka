// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.reservations

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.AuditId
import evaka.core.CitizenCalendarEnv
import evaka.core.EvakaEnv
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.AbsenceType
import evaka.core.absence.ChildServiceNeedInfo
import evaka.core.absence.getAbsencesOfChildByRange
import evaka.core.assistance.getAssistanceFactorsForChildrenOverRange
import evaka.core.attendance.OngoingAttendanceWithUnit
import evaka.core.attendance.deleteAbsencesByDate
import evaka.core.attendance.getOngoingAttendanceInAnyUnitForChild
import evaka.core.dailyservicetimes.DailyServiceTimesValue
import evaka.core.dailyservicetimes.getChildDailyServiceTimes
import evaka.core.dailyservicetimes.getDailyServiceTimesForChildren
import evaka.core.daycare.CareType
import evaka.core.daycare.Daycare
import evaka.core.daycare.getClubTerm
import evaka.core.daycare.getClubTerms
import evaka.core.daycare.getDaycare
import evaka.core.daycare.getDaycareGroupSummaries
import evaka.core.daycare.getPreschoolTerm
import evaka.core.daycare.getPreschoolTerms
import evaka.core.holidayperiod.HolidayPeriod
import evaka.core.holidayperiod.getHolidayPeriods
import evaka.core.holidayperiod.getHolidayPeriodsInRange
import evaka.core.holidayperiod.getNotYetReservableHolidayPeriods
import evaka.core.occupancy.familyUnitPlacementCoefficient
import evaka.core.placement.PlacementType
import evaka.core.placement.ScheduleType
import evaka.core.placement.getPlacementsForChildDuring
import evaka.core.serviceneed.ShiftCareType
import evaka.core.serviceneed.getChildServiceNeedInfos
import evaka.core.serviceneed.getServiceNeedOptions
import evaka.core.shared.ChildAttendanceId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.GroupId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.data.DateMap
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.TimeInterval
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.domain.getHolidays
import evaka.core.shared.domain.getOperationalDatesForChild
import evaka.core.shared.domain.getOperationalDatesForChildren
import evaka.core.shared.domain.toFiniteDateRange
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import evaka.core.user.EvakaUser
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import org.jdbi.v3.core.mapper.Nested
import org.jdbi.v3.core.mapper.PropagateNull
import org.jdbi.v3.json.Json
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class AttendanceReservationController(
    private val ac: AccessControl,
    private val featureConfig: FeatureConfig,
    private val env: EvakaEnv,
    private val citizenCalendarEnv: CitizenCalendarEnv,
) {
    @GetMapping("/employee/attendance-reservations")
    fun getAttendanceReservations(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam includeNonOperationalDays: Boolean = false,
    ): UnitAttendanceReservations {
        if (to < from || from.plusMonths(1) < to) throw BadRequest("Invalid query dates")
        val period = FiniteDateRange(from, to)

        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_ATTENDANCE_RESERVATIONS,
                        unitId,
                    )
                    val range = FiniteDateRange(from, to)
                    val clubTerms = tx.getClubTerms(range)
                    val preschoolTerms = tx.getPreschoolTerms(range)

                    val unit = tx.getDaycare(unitId) ?: throw NotFound("Unit $unitId not found")
                    val familyUnitPlacement =
                        unit.type.any {
                            listOf(CareType.FAMILY, CareType.GROUP_FAMILY).contains(it)
                        }
                    val groups =
                        tx.getDaycareGroupSummaries(unitId)
                            .filter { it.endDate == null || it.endDate.isAfter(clock.today()) }
                            .map {
                                UnitAttendanceReservations.ReservationGroup(
                                    id = it.id,
                                    name = it.name,
                                )
                            }

                    val holidays = getHolidays(period)
                    val holidayPeriods = tx.getHolidayPeriodsInRange(period)
                    val unitOperationalDays =
                        getUnitOperationalDayData(
                            period,
                            unit,
                            holidays,
                            holidayPeriods,
                            includeNonOperationalDays,
                        )

                    val placementInfo = createDateMaps(tx, unitId, period)
                    val childIds = placementInfo.keys
                    val serviceTimes = tx.getDailyServiceTimesForChildren(childIds)
                    val childData = tx.getChildData(unitId, childIds, period)
                    val serviceNeedOptions = tx.getServiceNeedOptions().associateBy { it.id }
                    val defaultServiceNeedOptions =
                        serviceNeedOptions.values
                            .filter { it.defaultOption }
                            .associateBy { it.validPlacementType }
                    val assistanceFactors =
                        tx.getAssistanceFactorsForChildrenOverRange(childIds, period)

                    UnitAttendanceReservations(
                        unit = unit.name,
                        groups = groups,
                        children = childData.values.map { it.child },
                        notYetReservableHolidayPeriods =
                            tx.getNotYetReservableHolidayPeriods(
                                clock.today(),
                                childIds,
                                citizenCalendarEnv.calendarOpenBeforePlacementDays,
                            ),
                        days =
                            unitOperationalDays.map { day ->
                                val date = day.date
                                day.copy(
                                    children =
                                        childData.values.mapNotNull { childData ->
                                            val intermittentShiftCare =
                                                childData.child.serviceNeeds.any {
                                                    it.validDuring.includes(date) &&
                                                        it.shiftCare == ShiftCareType.INTERMITTENT
                                                }
                                            if (
                                                !intermittentShiftCare &&
                                                    !childData.operationalDays.contains(date)
                                            ) {
                                                return@mapNotNull null
                                            }
                                            val childId = childData.child.id
                                            val placementStatus =
                                                placementInfo[childId]?.getValue(date)
                                                    ?: return@mapNotNull null
                                            val age =
                                                ChronoUnit.YEARS.between(
                                                    childData.child.dateOfBirth,
                                                    date,
                                                )
                                            val coefficient =
                                                if (familyUnitPlacement)
                                                    BigDecimal(familyUnitPlacementCoefficient)
                                                else
                                                    childData.child.serviceNeeds
                                                        .find { sn ->
                                                            sn.validDuring.includes(date)
                                                        }
                                                        ?.let { sn ->
                                                            val option =
                                                                serviceNeedOptions[sn.optionId]
                                                            if (age < 3)
                                                                option
                                                                    ?.realizedOccupancyCoefficientUnder3y
                                                            else
                                                                option?.realizedOccupancyCoefficient
                                                        }
                                                        ?: run {
                                                            val option =
                                                                defaultServiceNeedOptions[
                                                                    placementStatus.placementType]
                                                            if (age < 3)
                                                                option
                                                                    ?.realizedOccupancyCoefficientUnder3y
                                                            else
                                                                option?.realizedOccupancyCoefficient
                                                        }
                                                        ?: BigDecimal.ONE
                                            val factor =
                                                assistanceFactors
                                                    .find {
                                                        it.childId == childId &&
                                                            it.validDuring.includes(date)
                                                    }
                                                    ?.capacityFactor
                                                    ?.toBigDecimal() ?: BigDecimal.ONE

                                            UnitAttendanceReservations.ChildRecordOfDay(
                                                childId = childData.child.id,
                                                reservations =
                                                    childData.reservations[date]
                                                        ?.takeIf {
                                                            !placementStatus.backupOtherUnit
                                                        }
                                                        ?.sorted() ?: emptyList(),
                                                attendances =
                                                    childData.attendances[date]
                                                        ?.takeIf {
                                                            !placementStatus.backupOtherUnit
                                                        }
                                                        ?.sortedBy { it.interval.start }
                                                        ?: emptyList(),
                                                absenceBillable =
                                                    childData.absences[date]
                                                        ?.get(AbsenceCategory.BILLABLE)
                                                        ?.takeIf {
                                                            !placementStatus.backupOtherUnit
                                                        },
                                                absenceNonbillable =
                                                    childData.absences[date]
                                                        ?.get(AbsenceCategory.NONBILLABLE)
                                                        ?.takeIf {
                                                            !placementStatus.backupOtherUnit
                                                        },
                                                possibleAbsenceCategories =
                                                    placementStatus.placementType
                                                        .absenceCategories(),
                                                shiftCare =
                                                    childData.child.serviceNeeds
                                                        .find { it.validDuring.includes(date) }
                                                        ?.shiftCare,
                                                dailyServiceTimes =
                                                    serviceTimes[childId]?.find {
                                                        it.validityPeriod.includes(day.date)
                                                    },
                                                groupId = placementStatus.groupId,
                                                backupGroupId =
                                                    placementStatus.backupGroupId?.takeIf {
                                                        !placementStatus.backupOtherUnit
                                                    },
                                                inOtherUnit = placementStatus.backupOtherUnit,
                                                scheduleType =
                                                    placementStatus.placementType.scheduleType(
                                                        date,
                                                        clubTerms,
                                                        preschoolTerms,
                                                    ),
                                                occupancy = coefficient * factor,
                                            )
                                        },
                                )
                            },
                    )
                }
            }
            .also {
                Audit.UnitAttendanceReservationsRead.log(
                    targetId = AuditId(unitId),
                    meta = mapOf("from" to from, "to" to to),
                )
            }
    }

    data class OngoingAttendanceResponse(val ongoingAttendance: OngoingAttendanceWithUnit?)

    @GetMapping("/employee/attendance-reservations/ongoing")
    fun getOngoingChildAttendance(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam childId: ChildId,
    ): OngoingAttendanceResponse {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.READ_ONGOING_ATTENDANCE,
                        childId,
                    )
                    val attendance = tx.getOngoingAttendanceInAnyUnitForChild(childId)
                    attendance?.let { audit.add(it.id).add(it.unitId) }
                    OngoingAttendanceResponse(attendance)
                }
            }
            .also { audit.log(Audit.ChildAttendanceOngoingRead, clock) }
    }

    @PostMapping("/employee/attendance-reservations")
    fun postReservations(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: List<DailyReservationRequest>,
    ) {
        val children = body.map { it.childId }.toSet()
        val audit = AuditContext().add(children).observeDate(body.minOfOrNull { it.date })

        db.connect { dbc ->
                dbc.transaction {
                    ac.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.CREATE_ATTENDANCE_RESERVATION,
                        children,
                    )
                    createReservationsAndAbsences(
                        it,
                        clock.now(),
                        user,
                        audit,
                        body,
                        featureConfig.citizenReservationThresholdHours,
                        citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        env.plannedAbsenceEnabledForHourBasedServiceNeeds,
                    )
                }
            }
            .also { audit.log(Audit.AttendanceReservationEmployeeCreate, clock) }
    }

    @PostMapping("/employee/attendance-reservations/child-date")
    fun postChildDatePresence(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: ChildDatePresence,
    ) {
        val audit = AuditContext().add(body.childId).observeDate(body.date)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.UPSERT_CHILD_DATE_PRESENCE,
                        body.childId,
                    )

                    upsertChildDatePresence(
                        tx,
                        user.evakaUserId,
                        clock.now(),
                        body,
                        audit,
                        citizenCalendarEnv.calendarOpenBeforePlacementDays,
                    )
                }
            }
            .also { audit.log(Audit.ChildDatePresenceUpsert, clock) }
    }

    data class ExpectedAbsencesRequest(
        val childId: ChildId,
        val date: LocalDate,
        val attendances: List<TimeRange>,
    )

    data class ExpectedAbsencesResponse(val categories: Set<AbsenceCategory>?)

    @PostMapping("/employee/attendance-reservations/child-date/expected-absences")
    fun getExpectedAbsences(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: ExpectedAbsencesRequest,
    ): ExpectedAbsencesResponse {
        if (!body.date.isBefore(clock.today())) {
            return ExpectedAbsencesResponse(categories = null)
        }

        return db.connect { dbc ->
                dbc.transaction { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.UPSERT_CHILD_DATE_PRESENCE,
                        body.childId,
                    )

                    ExpectedAbsencesResponse(
                        categories =
                            getExpectedAbsenceCategories(
                                tx = tx,
                                date = body.date,
                                childId = body.childId,
                                attendanceTimes = body.attendances,
                            ),
                    )
                }
            }
            .also {
                Audit.ChildDatePresenceExpectedAbsencesCheck.log(
                    targetId = AuditId(body.childId),
                    meta = mapOf("date" to body.date),
                )
            }
    }

    @GetMapping("/employee-mobile/attendance-reservations/by-child/{childId}/confirmed-range")
    fun getConfirmedRangeData(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
    ): List<ConfirmedRangeDate> {
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.READ_NON_RESERVABLE_RESERVATIONS,
                        childId,
                    )
                    getConfirmedRangeDates(
                        tx,
                        clock,
                        childId,
                        featureConfig.citizenReservationThresholdHours,
                    )
                }
            }
            .also { Audit.ChildConfirmedRangeReservationsRead.log(targetId = AuditId(childId)) }
    }

    @PutMapping("/employee-mobile/attendance-reservations/by-child/{childId}/confirmed-range")
    fun setConfirmedRangeReservations(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody body: List<ConfirmedRangeDateUpdate>,
    ) {
        db.connect { dbc ->
                dbc.transaction { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.UPDATE_NON_RESERVABLE_RESERVATIONS,
                        childId,
                    )

                    val range =
                        getConfirmedRange(
                            clock.now(),
                            featureConfig.citizenReservationThresholdHours,
                        )
                    if (!body.all { range.includes(it.date) }) {
                        throw BadRequest("Request contains reservable day")
                    }

                    val holidayPeriods = tx.getHolidayPeriodsInRange(range)
                    body
                        .filter { it.reservations.any { res -> res is Reservation.NoTimes } }
                        .forEach { update ->
                            if (update.reservations.size > 1) {
                                throw BadRequest(
                                    "NO_TIMES reservation must be the only reservation of the day",
                                )
                            }
                            if (holidayPeriods.none { it.period.includes(update.date) }) {
                                throw BadRequest(
                                    "NO_TIMES reservation is only allowed on holiday period days",
                                )
                            }
                        }

                    // Remove rows from absence on dates that will have a reservation
                    body
                        .filter { it.absenceType == null }
                        .forEach { tx.deleteAbsencesByDate(childId, it.date) }

                    val previousReservations =
                        getConfirmedRangeDates(
                                tx,
                                clock,
                                childId,
                                featureConfig.citizenReservationThresholdHours,
                            )
                            .associateBy { it.date }

                    val changedReservations = body.filter { new ->
                        new.reservations.toSet() !=
                            (previousReservations[new.date]?.reservations ?: emptyList())
                                .map { it.toReservation() }
                                .toSet()
                    }

                    // Remove rows from attendance_reservation on dates that get updated
                    changedReservations
                        .map { DateRange(it.date, it.date) }
                        .forEach { tx.deleteReservationsInRange(childId, it) }

                    tx.insertValidReservations(
                        user.evakaUserId,
                        clock.now(),
                        changedReservations.flatMap {
                            it.reservations.map { reservation ->
                                ReservationInsert(
                                    childId = childId,
                                    date = it.date,
                                    reservation.asTimeRange(),
                                )
                            }
                        },
                    )
                }
            }
            .also { Audit.ChildConfirmedRangeReservationsUpdate.log(targetId = AuditId(childId)) }
    }

    data class ReservationChildInfo(
        val id: ChildId,
        val firstName: String,
        val lastName: String,
        val preferredName: String,
        val dateOfBirth: LocalDate,
    )

    data class ChildReservationInfo(
        val childId: ChildId,
        val reservations: List<ReservationResponse>,
        val groupId: GroupId?,
        val absent: Boolean,
        val backupPlacement: BackupPlacementType?,
        val dailyServiceTimes: DailyServiceTimesValue?,
        val scheduleType: ScheduleType,
        val isInHolidayPeriod: Boolean,
    )

    enum class BackupPlacementType {
        OUT_ON_BACKUP_PLACEMENT,
        IN_BACKUP_PLACEMENT,
    }

    data class DailyChildReservationResult(
        val children: Map<ChildId, ReservationChildInfo>,
        val childReservations: List<ChildReservationInfo>,
    )

    @GetMapping("/employee-mobile/attendance-reservations/confirmed-days/daily")
    fun getChildReservationsForDay(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) examinationDate: LocalDate,
        @RequestParam shiftCare: Boolean = false,
    ): DailyChildReservationResult {
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CHILD_RESERVATIONS,
                        unitId,
                    )

                    val rowsByDate =
                        tx.getChildReservationsOfUnitForDay(
                            unitId = unitId,
                            day = examinationDate,
                            shiftCare = shiftCare,
                        )

                    val clubTerm = tx.getClubTerm(examinationDate)
                    val preschoolTerm = tx.getPreschoolTerm(examinationDate)
                    val holidayPeriods = tx.getHolidayPeriods()
                    val dateRowsByChild = rowsByDate.associateBy { it.childId }
                    val childIds = dateRowsByChild.keys
                    val dailyServiceTimes = tx.getDailyServiceTimesForChildren(childIds)
                    val childMap = mutableMapOf<ChildId, ReservationChildInfo>()

                    val isOperationalDateByChild =
                        tx.getOperationalDatesForChildren(
                                range = examinationDate.toFiniteDateRange(),
                                children = childIds,
                            )
                            .mapValues { it.value.contains(examinationDate) }

                    val isHolidayPeriod = holidayPeriods.any { it.period.includes(examinationDate) }
                    val childReservationInfos = dateRowsByChild.map { row ->
                        // every row duplicates full basic info for child
                        val childRow = row.value
                        childMap.putIfAbsent(
                            row.key,
                            ReservationChildInfo(
                                id = childRow.childId,
                                firstName = childRow.firstName,
                                lastName = childRow.lastName,
                                preferredName = childRow.preferredName,
                                dateOfBirth = childRow.dateOfBirth,
                            ),
                        )

                        val scheduleType =
                            childRow.placementType.scheduleType(
                                examinationDate,
                                clubTerm,
                                preschoolTerm,
                            )

                        val reservations =
                            row.value.reservations
                                .sortedBy { it.start }
                                .map {
                                    ReservationTimesForDate(
                                            startTime = it.start,
                                            endTime = it.end,
                                            date = examinationDate,
                                            modifiedAt = it.createdAt,
                                            modifiedBy = it.createdBy,
                                            staffCreated = it.staffCreated,
                                        )
                                        .toReservationTimes()
                                }

                        val absences = row.value.absences.map { it.category }.toSet()
                        // TODO relay absence's staff created info to ChildReservationInfo

                        ChildReservationInfo(
                            reservations = reservations,
                            absent =
                                absences.containsAll(childRow.placementType.absenceCategories()) ||
                                    (isOperationalDateByChild[row.key] != true &&
                                        reservations.isEmpty()),
                            groupId = childRow.groupId,
                            childId = childRow.childId,
                            backupPlacement =
                                if (childRow.unitId != childRow.placementUnitId)
                                    if (childRow.placementUnitId == unitId)
                                        BackupPlacementType.OUT_ON_BACKUP_PLACEMENT
                                    else BackupPlacementType.IN_BACKUP_PLACEMENT
                                else null,
                            dailyServiceTimes =
                                dailyServiceTimes[row.key]?.find {
                                    it.validityPeriod.includes(examinationDate)
                                },
                            scheduleType = scheduleType,
                            isInHolidayPeriod = isHolidayPeriod,
                        )
                    }

                    DailyChildReservationResult(
                        children = childMap,
                        childReservations = childReservationInfos,
                    )
                }
            }
            .also {
                Audit.ChildReservationStatusRead.log(
                    targetId = AuditId(unitId),
                    meta = mapOf("childCount" to it.children.size),
                )
            }
    }

    data class GroupReservationStatisticResult(
        val calculatedPresent: BigDecimal,
        val presentCount: Int,
        val absentCount: Int,
        val groupId: GroupId?,
    )

    data class DayReservationStatisticsResult(
        val date: LocalDate,
        val groupStatistics: List<GroupReservationStatisticResult>,
    )

    @GetMapping("/employee-mobile/attendance-reservations/confirmed-days/stats")
    fun getReservationStatisticsForConfirmedDays(
        db: Database,
        user: AuthenticatedUser.MobileDevice,
        clock: EvakaClock,
        @RequestParam unitId: DaycareId,
        @RequestParam shiftCare: Boolean = false,
    ): List<DayReservationStatisticsResult> {
        return db.connect { dbc ->
                dbc.read { tx ->
                    ac.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_UNIT_RESERVATION_STATISTICS,
                        unitId,
                    )

                    val unitData =
                        tx.getDaycare(unitId) ?: throw BadRequest("Invalid unit id $unitId")

                    val confirmedRange =
                        getConfirmedRange(
                            clock.now(),
                            featureConfig.citizenReservationThresholdHours,
                        )
                    val holidays = getHolidays(confirmedRange)
                    val operationalDays =
                        getUnitOperationalDayData(
                            confirmedRange,
                            unitData,
                            holidays,
                            emptyList(),
                            false,
                        )

                    val nextConfirmedUnitDays =
                        operationalDays
                            .filter { !it.dateInfo.isHoliday || it.dateInfo.shiftCareOpenOnHoliday }
                            .map { it.date }
                            .sorted()

                    val rowsByDate =
                        tx.getReservationStatisticsForUnit(
                            unitId = unitId,
                            confirmedDays = nextConfirmedUnitDays,
                            shiftCare = shiftCare,
                        )

                    nextConfirmedUnitDays.map { date ->
                        val groupResults =
                            rowsByDate[date]?.map {
                                GroupReservationStatisticResult(
                                    presentCount = it.present,
                                    calculatedPresent = it.calculatedPresent,
                                    absentCount = it.absent,
                                    groupId = it.groupId,
                                )
                            }
                        DayReservationStatisticsResult(
                            date = date,
                            groupStatistics =
                                groupResults
                                    ?: listOf(
                                        GroupReservationStatisticResult(
                                            presentCount = 0,
                                            calculatedPresent = BigDecimal.ZERO,
                                            absentCount = 0,
                                            groupId = null,
                                        ),
                                    ),
                        )
                    }
                }
            }
            .also {
                Audit.UnitDailyReservationStatistics.log(
                    targetId = AuditId(unitId),
                    meta = mapOf("dayCount" to it.size),
                )
            }
    }
}

data class ConfirmedRangeDate(
    val date: LocalDate,
    val scheduleType: ScheduleType,
    val reservations: List<ReservationResponse>,
    val absenceType: AbsenceType?,
    val dailyServiceTimes: DailyServiceTimesValue?,
)

data class UnitAttendanceReservations(
    val unit: String,
    val groups: List<ReservationGroup>,
    val children: List<Child>,
    val days: List<OperationalDay>,
    val notYetReservableHolidayPeriods: Map<ChildId, List<HolidayPeriod>>,
) {
    data class ReservationGroup(@PropagateNull val id: GroupId, val name: String)

    data class OperationalDay(
        val date: LocalDate,
        val dateInfo: UnitDateInfo,
        val children: List<ChildRecordOfDay>,
    )

    data class UnitDateInfo(
        val normalOperatingTimes: TimeRange?,
        val shiftCareOperatingTimes: TimeRange?,
        val shiftCareOpenOnHoliday: Boolean,
        val isHoliday: Boolean,
        val isInHolidayPeriod: Boolean,
    )

    data class ChildRecordOfDay(
        val childId: ChildId,
        val reservations: List<ReservationResponse>,
        val attendances: List<AttendanceTimesForDate>,
        val absenceBillable: AbsenceTypeResponse?,
        val absenceNonbillable: AbsenceTypeResponse?,
        val possibleAbsenceCategories: Set<AbsenceCategory>,
        val shiftCare: ShiftCareType?,
        val dailyServiceTimes: DailyServiceTimesValue?,
        val groupId: GroupId?,
        val backupGroupId: GroupId?,
        val inOtherUnit: Boolean,
        val scheduleType: ScheduleType,
        val occupancy: BigDecimal,
    )

    data class Child(
        val id: ChildId,
        val firstName: String,
        val lastName: String,
        val preferredName: String,
        val dateOfBirth: LocalDate,
        @Json val serviceNeeds: List<ChildServiceNeedInfo>,
    )
}

data class ConfirmedRangeDateUpdate(
    val date: LocalDate,
    val reservations: List<Reservation>,
    val absenceType: AbsenceType?,
)

private fun getConfirmedRangeDates(
    tx: Database.Read,
    clock: EvakaClock,
    childId: ChildId,
    citizenReservationThresholdHours: Long,
): List<ConfirmedRangeDate> {
    val range = getConfirmedRange(clock.now(), citizenReservationThresholdHours)
    val operationalDays = tx.getOperationalDatesForChild(range, childId)
    val clubTerms = tx.getClubTerms(range)
    val preschoolTerms = tx.getPreschoolTerms(range)
    val placements = tx.getPlacementsForChildDuring(childId, range.start, range.end)
    val reservations = tx.getReservationsForChildInRange(childId, range)
    val absences = tx.getAbsencesOfChildByRange(childId, range.asDateRange())
    val dailyServiceTimes = tx.getChildDailyServiceTimes(childId)
    return operationalDays
        .sorted()
        .mapNotNull { date ->
            val placement =
                placements.firstOrNull { FiniteDateRange(it.startDate, it.endDate).includes(date) }
                    ?: return@mapNotNull null
            val reservationTimes = reservations[date] ?: emptyList()
            val daysAbsences = absences.filter { it.date == date }
            val dailyServiceTime = dailyServiceTimes.firstOrNull {
                it.times.validityPeriod.includes(date)
            }
            val absenceCategories = placement.type.absenceCategories()
            val isFullDayAbsent = daysAbsences.map { it.category }.toSet() == absenceCategories

            ConfirmedRangeDate(
                date = date,
                scheduleType = placement.type.scheduleType(date, clubTerms, preschoolTerms),
                reservations =
                    reservationTimes.sortedWith(
                        compareBy(
                            { it is ReservationResponse.Times },
                            { (it as? ReservationResponse.Times)?.range?.start },
                        ),
                    ),
                absenceType =
                    if (isFullDayAbsent)
                        (daysAbsences.firstOrNull { it.category == AbsenceCategory.BILLABLE }
                                ?: absences.firstOrNull())
                            ?.absenceType
                    else null,
                dailyServiceTimes = dailyServiceTime?.times,
            )
        }
        .toList()
}

private fun getUnitOperationalDayData(
    period: FiniteDateRange,
    unit: Daycare,
    holidays: Set<LocalDate>,
    holidayPeriods: List<HolidayPeriod>,
    includeNonOperationalDays: Boolean,
): List<UnitAttendanceReservations.OperationalDay> {
    val holidayPeriodDates = holidayPeriods.flatMap { it.period.dates() }.toSet()
    return period
        .dates()
        .map { date ->
            UnitAttendanceReservations.OperationalDay(
                date = date,
                dateInfo =
                    UnitAttendanceReservations.UnitDateInfo(
                        normalOperatingTimes = unit.operationTimes[date.dayOfWeek.value - 1],
                        shiftCareOperatingTimes =
                            (unit.shiftCareOperationTimes ?: unit.operationTimes)[
                                date.dayOfWeek.value - 1],
                        shiftCareOpenOnHoliday = unit.shiftCareOpenOnHolidays,
                        isHoliday = holidays.contains(date),
                        isInHolidayPeriod = holidayPeriodDates.contains(date),
                    ),
                children = emptyList(),
            )
        }
        .filter {
            includeNonOperationalDays ||
                it.dateInfo.normalOperatingTimes != null ||
                it.dateInfo.shiftCareOperatingTimes != null
        }
        .toList()
}

private fun createDateMaps(
    tx: Database.Read,
    unitId: DaycareId,
    period: FiniteDateRange,
): Map<ChildId, DateMap<ChildPlacementStatus>> {
    val placements = tx.getPlacements(unitId, period)
    val groupPlacements = tx.getGroupPlacements(unitId, period)
    val backupPlacements = tx.getBackupPlacements(unitId, period)
    val childIds = placements.keys + groupPlacements.keys + backupPlacements.keys
    return childIds.associateWith { childId ->
        createDateMapForChild(
            unitId = unitId,
            placements = placements[childId] ?: emptyList(),
            groupPlacements = groupPlacements[childId] ?: emptyList(),
            backupPlacements = backupPlacements[childId] ?: emptyList(),
        )
    }
}

private fun createDateMapForChild(
    unitId: DaycareId,
    placements: List<ChildPlacement>,
    groupPlacements: List<ChildGroupPlacement>,
    backupPlacements: List<ChildBackupPlacement>,
): DateMap<ChildPlacementStatus> {
    return DateMap.of(
            placements.map { p ->
                p.period to
                    ChildPlacementStatus(
                        placementType = p.placementType,
                        groupId = null,
                        backupGroupId = null,
                        backupOtherUnit = false,
                    )
            },
        )
        .update(
            entries =
                groupPlacements.map { gp ->
                    gp.period to
                        ChildPlacementStatus(
                            placementType = gp.placementType,
                            groupId = gp.groupId,
                            backupGroupId = null,
                            backupOtherUnit = false,
                        )
                },
            resolve = { _, _, new -> new },
        )
        .update(
            entries =
                backupPlacements.map { bc ->
                    bc.period to
                        ChildPlacementStatus(
                            placementType = bc.placementType,
                            groupId = null,
                            backupGroupId = bc.groupId,
                            backupOtherUnit = bc.unitId != unitId,
                        )
                },
            resolve = { _, old, new -> new.copy(groupId = old.groupId) },
        )
}

private data class ChildPlacementStatus(
    val placementType: PlacementType,
    val groupId: GroupId?,
    val backupGroupId: GroupId?,
    val backupOtherUnit: Boolean,
)

private data class ChildPlacement(
    val period: FiniteDateRange,
    val childId: ChildId,
    val placementType: PlacementType,
)

private data class ChildGroupPlacement(
    val period: FiniteDateRange,
    val childId: ChildId,
    val groupId: GroupId?,
    val placementType: PlacementType,
)

private data class ChildBackupPlacement(
    val period: FiniteDateRange,
    val childId: ChildId,
    val unitId: DaycareId,
    val groupId: GroupId?,
    val placementType: PlacementType,
)

private fun Database.Read.getPlacements(
    unitId: DaycareId,
    dateRange: FiniteDateRange,
): Map<ChildId, List<ChildPlacement>> = createQuery {
    sql(
        """
SELECT
    daterange(p.start_date, p.end_date, '[]') AS period,
    p.child_id,
    p.type AS placement_type
FROM placement p
WHERE p.unit_id = ${bind(unitId)} AND daterange(p.start_date, p.end_date, '[]') && ${bind(dateRange)}
""",
    )
}
    .toList<ChildPlacement>()
    .groupBy { it.childId }

private fun Database.Read.getGroupPlacements(
    unitId: DaycareId,
    dateRange: FiniteDateRange,
): Map<ChildId, List<ChildGroupPlacement>> = createQuery {
    sql(
        """
SELECT
    daterange(dgp.start_date, dgp.end_date, '[]') AS period,
    p.child_id,
    dgp.daycare_group_id AS group_id,
    p.type AS placement_type
FROM daycare_group_placement dgp
JOIN placement p ON p.id = dgp.daycare_placement_id
WHERE p.unit_id = ${bind(unitId)} AND daterange(dgp.start_date, dgp.end_date, '[]') && ${bind(dateRange)}
""",
    )
}
    .toList<ChildGroupPlacement>()
    .groupBy { it.childId }

private fun Database.Read.getBackupPlacements(
    unitId: DaycareId,
    dateRange: FiniteDateRange,
): Map<ChildId, List<ChildBackupPlacement>> = createQuery {
    sql(
        """
SELECT
    daterange(bc.start_date, bc.end_date, '[]') AS period,
    bc.child_id,
    bc.unit_id,
    bc.group_id,
    p.type AS placement_type
FROM backup_care bc
JOIN placement p ON p.child_id = bc.child_id AND daterange(p.start_date, p.end_date, '[]') && daterange(bc.start_date, bc.end_date, '[]')
WHERE (p.unit_id = ${bind(unitId)} OR bc.unit_id = ${bind(unitId)}) AND daterange(bc.start_date, bc.end_date, '[]') && ${bind(dateRange)}
""",
    )
}
    .toList<ChildBackupPlacement>()
    .groupBy { it.childId }

private fun Database.Read.getAttendanceTimes(
    childIds: Set<ChildId>,
    dateRange: FiniteDateRange,
): Map<ChildId, List<AttendanceTimesForDate>> = createQuery {
    sql(
        """
WITH RECURSIVE overnight AS (
    SELECT id AS first_id, child_id, date, end_time
    FROM child_attendance
    WHERE child_id = ANY(${bind(childIds)}) AND between_start_and_end(${bind(dateRange)}, date) AND end_time = '23:59'
    UNION ALL
    SELECT overnight.first_id, next.child_id, next.date, next.end_time
    FROM overnight
    JOIN child_attendance next ON next.child_id = overnight.child_id AND next.date = overnight.date + 1 AND next.start_time = '00:00'
    WHERE overnight.end_time = '23:59'
)
SELECT
    att.child_id,
    att.id,
    att.date,
    coalesce(chain.end_date, att.date) AS end_date,
    att.start_time,
    att.end_time,
    att.modified_at,
    modified_by.id AS modified_by_id,
    modified_by.name AS modified_by_name,
    modified_by.type AS modified_by_type,
    att.arrived_added_at,
    arrived_added_by.id AS arrived_added_by_id,
    arrived_added_by.name AS arrived_added_by_name,
    arrived_added_by.type AS arrived_added_by_type,
    att.arrived_modified_at,
    arrived_modified_by.id AS arrived_modified_by_id,
    arrived_modified_by.name AS arrived_modified_by_name,
    arrived_modified_by.type AS arrived_modified_by_type,
    att.departed_added_at,
    departed_added_by.id AS departed_added_by_id,
    departed_added_by.name AS departed_added_by_name,
    departed_added_by.type AS departed_added_by_type,
    att.departed_modified_at,
    departed_modified_by.id AS departed_modified_by_id,
    departed_modified_by.name AS departed_modified_by_name,
    departed_modified_by.type AS departed_modified_by_type
FROM child_attendance att
JOIN evaka_user modified_by ON modified_by.id = att.modified_by
LEFT JOIN evaka_user arrived_added_by ON arrived_added_by.id = att.arrived_added_by
LEFT JOIN evaka_user arrived_modified_by ON arrived_modified_by.id = att.arrived_modified_by
LEFT JOIN evaka_user departed_added_by ON departed_added_by.id = att.departed_added_by
LEFT JOIN evaka_user departed_modified_by ON departed_modified_by.id = att.departed_modified_by
LEFT JOIN (SELECT first_id, max(date) AS end_date FROM overnight GROUP BY first_id) chain ON chain.first_id = att.id
WHERE att.child_id = ANY(${bind(childIds)}) AND between_start_and_end(${bind(dateRange)}, att.date)
ORDER BY att.date, att.start_time
""",
    )
}
    .toList<ChildAttendanceForDateRow>()
    .groupBy({ it.childId }, { it.toAttendanceTimesForDate() })

data class ChildData(
    val child: UnitAttendanceReservations.Child,
    val reservations: Map<LocalDate, List<ReservationResponse>>,
    val attendances: Map<LocalDate, List<AttendanceTimesForDate>>,
    val absences: Map<LocalDate, Map<AbsenceCategory, AbsenceTypeResponse>>,
    val operationalDays: Set<LocalDate>,
)

private data class ChildDataQueryResult(
    val id: ChildId,
    val firstName: String,
    val lastName: String,
    val preferredName: String,
    val dateOfBirth: LocalDate,
    @Json val reservations: List<ReservationTimesForDate>,
    @Json val absences: List<AbsenceForDate>,
)

private data class ReservationTimesForDate(
    val date: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: EvakaUser,
    val staffCreated: Boolean,
) {
    fun toReservationTimes() =
        when {
            startTime == null || endTime == null -> {
                ReservationResponse.NoTimes(staffCreated, modifiedAt, modifiedBy)
            }

            else -> {
                ReservationResponse.Times(
                    TimeRange(startTime, endTime),
                    staffCreated,
                    modifiedAt,
                    modifiedBy,
                )
            }
        }
}

data class AttendanceTimesForDate(
    val id: ChildAttendanceId,
    val date: LocalDate,
    val interval: TimeInterval,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: EvakaUser,
    val arrivedAddedAt: HelsinkiDateTime?,
    val arrivedAddedBy: EvakaUser?,
    val arrivedModifiedAt: HelsinkiDateTime?,
    val arrivedModifiedBy: EvakaUser?,
    val departedAddedAt: HelsinkiDateTime?,
    val departedAddedBy: EvakaUser?,
    val departedModifiedAt: HelsinkiDateTime?,
    val departedModifiedBy: EvakaUser?,
    val endDate: LocalDate,
)

private data class ChildAttendanceForDateRow(
    val childId: ChildId,
    val id: ChildAttendanceId,
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime?,
    val modifiedAt: HelsinkiDateTime,
    @Nested("modified_by") val modifiedBy: EvakaUser,
    val arrivedAddedAt: HelsinkiDateTime?,
    @Nested("arrived_added_by") val arrivedAddedBy: EvakaUser?,
    val arrivedModifiedAt: HelsinkiDateTime?,
    @Nested("arrived_modified_by") val arrivedModifiedBy: EvakaUser?,
    val departedAddedAt: HelsinkiDateTime?,
    @Nested("departed_added_by") val departedAddedBy: EvakaUser?,
    val departedModifiedAt: HelsinkiDateTime?,
    @Nested("departed_modified_by") val departedModifiedBy: EvakaUser?,
    val endDate: LocalDate,
) {
    fun toAttendanceTimesForDate() =
        AttendanceTimesForDate(
            id = id,
            date = date,
            interval = TimeInterval(startTime, endTime),
            modifiedAt = modifiedAt,
            modifiedBy = modifiedBy,
            arrivedAddedAt = arrivedAddedAt,
            arrivedAddedBy = arrivedAddedBy,
            arrivedModifiedAt = arrivedModifiedAt,
            arrivedModifiedBy = arrivedModifiedBy,
            departedAddedAt = departedAddedAt,
            departedAddedBy = departedAddedBy,
            departedModifiedAt = departedModifiedAt,
            departedModifiedBy = departedModifiedBy,
            endDate = endDate,
        )
}

private data class AbsenceForDate(
    val date: LocalDate,
    @Json val absenceTypeResponse: AbsenceTypeResponse,
    val category: AbsenceCategory,
)

fun Database.Read.getChildData(
    unitId: DaycareId,
    childIds: Set<ChildId>,
    dateRange: FiniteDateRange,
): Map<ChildId, ChildData> {
    val operationalDays = getOperationalDatesForChildren(dateRange, childIds)
    val serviceNeedInfos = getChildServiceNeedInfos(unitId, childIds, dateRange)
    val attendances = getAttendanceTimes(childIds, dateRange)

    return createQuery {
        sql(
            """
SELECT
    p.id,
    p.first_name,
    p.last_name,
    p.preferred_name,
    p.date_of_birth,
    coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'date', ar.date,
            'startTime', ar.start_time,
            'endTime', ar.end_time,
            'modifiedAt', ar.created_at,
            'modifiedBy', jsonb_build_object(
                'id', eu.id,
                'name', eu.name,
                'type', eu.type
            ),
            'staffCreated', eu.type <> 'CITIZEN'
        ) ORDER BY ar.date, ar.start_time)
        FROM attendance_reservation ar 
        JOIN evaka_user eu ON ar.created_by = eu.id
        WHERE ar.child_id = p.id AND between_start_and_end(${bind(dateRange)}, ar.date)
    ), '[]'::jsonb) AS reservations,
    coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'date', a.date,
            'category', a.category,
            'absenceTypeResponse', jsonb_build_object(
                'absenceType', a.absence_type,
                'staffCreated', eu.type <> 'CITIZEN',
                'modifiedByName', eu.name,
                'modifiedAt', a.modified_at
            )
        ) ORDER BY a.date)
        FROM absence a
        JOIN evaka_user eu ON a.modified_by = eu.id 
        WHERE a.child_id = p.id AND between_start_and_end(${bind(dateRange)}, a.date)
    ), '[]'::jsonb) AS absences
FROM person p
WHERE p.id = ANY(${bind(childIds)})
""",
        )
    }
        .toList<ChildDataQueryResult>()
        .map { row ->
            ChildData(
                child =
                    UnitAttendanceReservations.Child(
                        id = row.id,
                        firstName = row.firstName,
                        lastName = row.lastName,
                        preferredName = row.preferredName,
                        dateOfBirth = row.dateOfBirth,
                        serviceNeeds =
                            serviceNeedInfos
                                .filter { it.childId == row.id }
                                .sortedBy { it.validDuring.start },
                    ),
                reservations =
                    row.reservations.groupBy(
                        keySelector = { it.date },
                        valueTransform = { it.toReservationTimes() },
                    ),
                attendances = attendances[row.id].orEmpty().groupBy(keySelector = { it.date }),
                absences =
                    row.absences
                        .groupBy(
                            keySelector = { it.date },
                            valueTransform = { it.category to it.absenceTypeResponse },
                        )
                        .mapValues { it.value.toMap() },
                operationalDays = operationalDays.getOrDefault(row.id, emptySet()),
            )
        }
        .associateBy { it.child.id }
}
