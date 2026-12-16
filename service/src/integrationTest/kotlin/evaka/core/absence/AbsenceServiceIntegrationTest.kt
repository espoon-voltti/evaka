// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.absence

import evaka.core.FullApplicationTest
import evaka.core.allWeekOpTimes
import evaka.core.dailyservicetimes.DailyServiceTimesValue
import evaka.core.dailyservicetimes.ServiceTimesPresenceStatus
import evaka.core.dailyservicetimes.createChildDailyServiceTimes
import evaka.core.daycare.CareType
import evaka.core.daycare.insertPreschoolTerm
import evaka.core.holidayperiod.QuestionnaireType
import evaka.core.holidayperiod.insertHolidayPeriod
import evaka.core.insertServiceNeedOptions
import evaka.core.placement.PlacementType
import evaka.core.placement.ScheduleType
import evaka.core.reservations.Reservation
import evaka.core.serviceneed.ShiftCareType
import evaka.core.serviceneed.insertServiceNeed
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.GroupId
import evaka.core.shared.ServiceNeedOptionId
import evaka.core.shared.config.testFeatureConfig
import evaka.core.shared.data.DateSet
import evaka.core.shared.dev.DevAbsence
import evaka.core.shared.dev.DevBackupCare
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDailyServiceTimes
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevHolidayQuestionnaire
import evaka.core.shared.dev.DevHolidayQuestionnaireAnswer
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.DevReservation
import evaka.core.shared.dev.DevServiceNeed
import evaka.core.shared.dev.insert
import evaka.core.shared.dev.insertServiceNeedOption
import evaka.core.shared.dev.insertTestChildAttendance
import evaka.core.shared.dev.updateDaycareOperationTimes
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.domain.isHoliday
import evaka.core.shared.domain.isWeekend
import evaka.core.shared.security.PilotFeature
import evaka.core.snDaycareContractDays15
import evaka.core.snDaycareFullDay35
import evaka.core.snDaycareHours120
import evaka.core.snDefaultDaycare
import evaka.core.user.EvakaUserType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AbsenceServiceIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    private val placementStart: LocalDate = LocalDate.of(2019, 8, 1)
    private val placementEnd: LocalDate = LocalDate.of(2019, 12, 31)
    private val now = HelsinkiDateTime.of(LocalDate.of(2024, 12, 28), LocalTime.of(15, 30))

    private val area = DevCareArea()
    private val daycare =
        DevDaycare(
            areaId = area.id,
            enabledPilotFeatures =
                setOf(
                    PilotFeature.MESSAGING,
                    PilotFeature.MOBILE,
                    PilotFeature.RESERVATIONS,
                    PilotFeature.PLACEMENT_TERMINATION,
                ),
        )
    private val daycare2 = DevDaycare(name = "Test Daycare 2", areaId = area.id)
    private val roundTheClockDaycare =
        DevDaycare(
            name = "Round the Clock Daycare",
            areaId = area.id,
            type = setOf(CareType.CENTRE),
            shiftCareOperationTimes = allWeekOpTimes,
            shiftCareOpenOnHolidays = true,
        )
    private val group = DevDaycareGroup(daycareId = daycare.id, startDate = placementStart)
    private val employee = DevEmployee()

    // Children sorted by lastName, firstName: child2 (Micky Doe) < child1 (Ricky Doe) < child3
    // (Hillary Foo)
    private val child1 =
        DevPerson(firstName = "Ricky", lastName = "Doe", dateOfBirth = LocalDate.of(2017, 6, 1))
    private val child2 =
        DevPerson(firstName = "Micky", lastName = "Doe", dateOfBirth = LocalDate.of(2016, 3, 1))
    private val child3 =
        DevPerson(firstName = "Hillary", lastName = "Foo", dateOfBirth = LocalDate.of(2018, 9, 1))

    private fun child(person: DevPerson) =
        GroupMonthCalendarChild(
            id = person.id,
            firstName = person.firstName,
            lastName = person.lastName,
            dateOfBirth = person.dateOfBirth,
            actualServiceNeeds = listOf(),
            reservationTotalHours = 0,
            attendanceTotalHours = 0,
            usedService = null,
        )

    private val emptyDayChild =
        GroupMonthCalendarDayChild(
            childId = child1.id,
            absenceCategories = setOf(AbsenceCategory.BILLABLE),
            backupCare = false,
            scheduleType = ScheduleType.RESERVATION_REQUIRED,
            shiftCare = ShiftCareType.NONE,
            missingHolidayReservation = false,
            missingHolidayQuestionnaireAnswer = false,
            absences = listOf(),
            reservations = listOf(),
            dailyServiceTimes = ServiceTimesPresenceStatus.Unknown,
        )

    @BeforeEach
    fun prepare() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(daycare2)
            tx.insert(roundTheClockDaycare)
            listOf(child1, child2, child3).forEach { tx.insert(it, DevPersonType.CHILD) }
            tx.insertServiceNeedOptions()
            tx.insert(employee)
            tx.insert(group)
        }
    }

    @Test
    fun `calendar without placements`() {
        val today = now.toLocalDate()
        val result = db.read {
            getGroupMonthCalendar(
                it,
                today,
                group.id,
                today.year,
                today.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            GroupMonthCalendar(
                groupId = group.id,
                groupName = group.name,
                daycareName = daycare.name,
                daycareOperationTimes = daycare.operationTimes,
                shiftCareOperationTimes = daycare.shiftCareOperationTimes,
                notYetReservableHolidayPeriods = emptyMap(),
                children = listOf(),
                days =
                    FiniteDateRange.ofMonth(today.year, today.month)
                        .dates()
                        .map {
                            GroupMonthCalendarDay(
                                date = it,
                                isOperationDay = !it.isWeekend() && !it.isHoliday(),
                                isInHolidayPeriod = false,
                                children = emptyList(),
                            )
                        }
                        .toList(),
            ),
            result,
        )
    }

    @Test
    fun `calendar has correct actual service needs`() {
        insertGroupPlacement(
            child1.id,
            serviceNeedOptionId = snDefaultDaycare.id,
            placementPeriod =
                FiniteDateRange(placementStart, placementStart.plusWeeks(2).minusDays(1)),
        )
        insertGroupPlacement(
            child1.id,
            serviceNeedOptionId = snDaycareContractDays15.id,
            placementPeriod = FiniteDateRange(placementStart.plusWeeks(2), placementEnd),
        )
        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            listOf(
                child(child1)
                    .copy(
                        actualServiceNeeds =
                            listOf(
                                ChildServiceNeedInfo(
                                    childId = child1.id,
                                    optionId = snDefaultDaycare.id,
                                    validDuring =
                                        FiniteDateRange(
                                            placementStart,
                                            placementStart.plusWeeks(2).minusDays(1),
                                        ),
                                    shiftCare = ShiftCareType.NONE,
                                    partWeek = false,
                                    optionNameFi = snDefaultDaycare.nameFi,
                                    optionNameSv = snDefaultDaycare.nameSv,
                                    hasContractDays = false,
                                    daycareHoursPerMonth = null,
                                ),
                                ChildServiceNeedInfo(
                                    childId = child1.id,
                                    optionId = snDaycareContractDays15.id,
                                    validDuring =
                                        FiniteDateRange(placementStart.plusWeeks(2), placementEnd),
                                    shiftCare = ShiftCareType.NONE,
                                    partWeek = false,
                                    optionNameFi = snDaycareContractDays15.nameFi,
                                    optionNameSv = snDaycareContractDays15.nameSv,
                                    hasContractDays = true,
                                    daycareHoursPerMonth = null,
                                ),
                            ),
                    ),
            ),
            result.children,
        )
    }

    @Test
    fun `calendar has correct reservation and attendance hours`() {
        insertGroupPlacement(child1.id)
        val firstOfMonth = placementStart
        val lastOfMonth = placementStart.plusMonths(1).minusDays(1)

        db.transaction { tx ->
            // 5 weekdays * 5 hours = 25 hours
            tx.insert(
                DevDailyServiceTimes(
                    childId = child1.id,
                    regularTimes = TimeRange(LocalTime.of(10, 0), LocalTime.of(15, 0)),
                    validityPeriod =
                        DateRange(firstOfMonth, firstOfMonth.plusWeeks(1).minusDays(1)),
                ),
            )

            // 5 hours from daily service times replaced by a 9-hour actual reservation => +4 hours
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = firstOfMonth,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(17, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
            // 7 hours
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = lastOfMonth,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
            // total reservation: 25 + 4 + 7 = 36 hours

            // 4 hours
            tx.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(firstOfMonth, LocalTime.of(8, 0)),
                departed = HelsinkiDateTime.of(firstOfMonth, LocalTime.of(12, 0)),
            )
            // 3 hours
            tx.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(lastOfMonth, LocalTime.of(9, 15)),
                departed = HelsinkiDateTime.of(lastOfMonth, LocalTime.of(12, 15)),
            )
            // total attendance: 4 + 3 = 7 hours
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                firstOfMonth,
                group.id,
                firstOfMonth.year,
                firstOfMonth.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            listOf(child(child1).copy(reservationTotalHours = 36, attendanceTotalHours = 7)),
            result.children,
        )
    }

    @Test
    fun `calendar has correct absence categories`() {
        val roundTheClockGroupId = db.transaction { tx ->
            tx.insertPreschoolTerm(
                finnishPreschool = FiniteDateRange(placementStart, placementEnd),
                swedishPreschool = FiniteDateRange(placementStart, placementEnd),
                extendedTerm = FiniteDateRange(placementStart, placementEnd),
                applicationPeriod = FiniteDateRange(placementStart, placementEnd),
                termBreaks = DateSet.empty(),
            )
            tx.insert(
                DevDaycareGroup(
                    daycareId = roundTheClockDaycare.id,
                    startDate = placementStart,
                    name = "testiryhmä",
                ),
            )
        }
        insertGroupPlacement(
            childId = child1.id,
            placementType = PlacementType.PRESCHOOL,
            unitId = roundTheClockDaycare.id,
            groupId = roundTheClockGroupId,
        )
        insertGroupPlacement(
            childId = child2.id,
            placementType = PlacementType.PRESCHOOL_DAYCARE,
            unitId = roundTheClockDaycare.id,
            groupId = roundTheClockGroupId,
        )
        insertGroupPlacement(
            child3.id,
            PlacementType.DAYCARE,
            unitId = roundTheClockDaycare.id,
            groupId = roundTheClockGroupId,
            serviceNeedOptionId = snDaycareFullDay35.id,
            shiftCareType = ShiftCareType.FULL,
        )

        val placementDate = placementStart
        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementDate,
                roundTheClockGroupId,
                placementDate.year,
                placementDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            GroupMonthCalendar(
                groupId = roundTheClockGroupId,
                groupName = "testiryhmä",
                daycareName = roundTheClockDaycare.name,
                daycareOperationTimes = roundTheClockDaycare.operationTimes,
                shiftCareOperationTimes = roundTheClockDaycare.shiftCareOperationTimes,
                notYetReservableHolidayPeriods = emptyMap(),
                children =
                    listOf(
                        // Sorted by lastName firstName
                        child(child2),
                        child(child1),
                        child(child3)
                            .copy(
                                actualServiceNeeds =
                                    listOf(
                                        ChildServiceNeedInfo(
                                            childId = child3.id,
                                            optionId = snDaycareFullDay35.id,
                                            hasContractDays = false,
                                            daycareHoursPerMonth = null,
                                            optionNameFi = snDaycareFullDay35.nameFi,
                                            optionNameSv = snDaycareFullDay35.nameSv,
                                            validDuring =
                                                FiniteDateRange(placementStart, placementEnd),
                                            shiftCare = ShiftCareType.FULL,
                                            partWeek = false,
                                        ),
                                    ),
                            ),
                    ),
                days =
                    FiniteDateRange.ofMonth(placementDate.year, placementDate.month)
                        .dates()
                        .map { date ->
                            GroupMonthCalendarDay(
                                date = date,
                                isOperationDay = true,
                                isInHolidayPeriod = false,
                                children =
                                    listOfNotNull(
                                            emptyDayChild
                                                .copy(
                                                    childId = child1.id,
                                                    scheduleType = ScheduleType.FIXED_SCHEDULE,
                                                    absenceCategories =
                                                        setOf(AbsenceCategory.NONBILLABLE),
                                                )
                                                .takeIf { !date.isWeekend() },
                                            emptyDayChild
                                                .copy(
                                                    childId = child2.id,
                                                    absenceCategories =
                                                        setOf(
                                                            AbsenceCategory.BILLABLE,
                                                            AbsenceCategory.NONBILLABLE,
                                                        ),
                                                )
                                                .takeIf { !date.isWeekend() },
                                            emptyDayChild.copy(
                                                childId = child3.id,
                                                absenceCategories = setOf(AbsenceCategory.BILLABLE),
                                                shiftCare = ShiftCareType.FULL,
                                            ), // shift care child, include weekends
                                        )
                                        .sortedBy { it.childId },
                            )
                        }
                        .toList(),
            ),
            result,
        )
    }

    @Test
    fun `calendar has correct schedule types`() {
        db.transaction { tx ->
            tx.insertPreschoolTerm(
                finnishPreschool = FiniteDateRange(placementStart, placementEnd),
                swedishPreschool = FiniteDateRange(placementStart, placementEnd),
                extendedTerm = FiniteDateRange(placementStart, placementEnd),
                applicationPeriod = FiniteDateRange(placementStart, placementEnd),

                // First day is in a term break
                termBreaks = DateSet.of(FiniteDateRange(placementStart, placementStart)),
            )
        }
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            GroupMonthCalendar(
                groupId = group.id,
                groupName = group.name,
                daycareName = daycare.name,
                daycareOperationTimes = daycare.operationTimes,
                shiftCareOperationTimes = daycare.shiftCareOperationTimes,
                notYetReservableHolidayPeriods = emptyMap(),
                children = listOf(child(child1)),
                days =
                    FiniteDateRange.ofMonth(placementStart.year, placementStart.month)
                        .dates()
                        .map { date ->
                            GroupMonthCalendarDay(
                                date = date,
                                isOperationDay = !date.isWeekend(),
                                isInHolidayPeriod = false,
                                children =
                                    listOfNotNull(
                                        emptyDayChild
                                            .copy(
                                                childId = child1.id,
                                                scheduleType =
                                                    if (date == placementStart)
                                                        ScheduleType.TERM_BREAK
                                                    else ScheduleType.FIXED_SCHEDULE,
                                                absenceCategories =
                                                    setOf(AbsenceCategory.NONBILLABLE),
                                            )
                                            .takeIf { !date.isWeekend() },
                                    ),
                            )
                        }
                        .toList(),
            ),
            result,
        )
    }

    @Test
    fun `calendar has correct backup care days`() {
        insertGroupPlacement(child1.id)
        val backupCarePeriod =
            FiniteDateRange(placementStart, placementStart.plusWeeks(2).minusDays(1))
        val normalPeriod =
            FiniteDateRange(placementStart.plusWeeks(2), placementStart.plusMonths(1).minusDays(1))

        db.transaction { tx ->
            tx.insert(
                DevBackupCare(childId = child1.id, period = backupCarePeriod, unitId = daycare2.id),
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            (backupCarePeriod.dates().map { date ->
                    GroupMonthCalendarDay(
                        date = date,
                        isOperationDay = !date.isWeekend(),
                        isInHolidayPeriod = false,
                        children =
                            listOfNotNull(
                                emptyDayChild.copy(childId = child1.id, backupCare = true).takeIf {
                                    !date.isWeekend()
                                },
                            ),
                    )
                } +
                    normalPeriod.dates().map { date ->
                        GroupMonthCalendarDay(
                            date = date,
                            isOperationDay = !date.isWeekend(),
                            isInHolidayPeriod = false,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(childId = child1.id, backupCare = false)
                                        .takeIf { !date.isWeekend() },
                                ),
                        )
                    })
                .toList(),
            result.days,
        )
    }

    @Test
    fun `calendar has correct missing holiday reservation days, reservations and absences`() {
        insertGroupPlacement(child1.id)
        val holidayPeriod =
            FiniteDateRange(placementStart, placementStart.plusWeeks(2).minusDays(1))

        db.transaction { tx ->
            tx.insertHolidayPeriod(
                period = holidayPeriod,
                reservationsOpenOn = placementStart,
                reservationDeadline = placementStart, // doesn't matter for group month calendar
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = holidayPeriod.end.minusDays(2),
                    startTime = null,
                    endTime = null,
                    createdAt = HelsinkiDateTime.of(placementStart, LocalTime.of(8, 0)),
                    createdBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = holidayPeriod.end.minusDays(1),
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdAt = HelsinkiDateTime.of(placementStart, LocalTime.of(9, 0)),
                    createdBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevAbsence(
                    childId = child1.id,
                    date = holidayPeriod.end,
                    absenceCategory = AbsenceCategory.BILLABLE,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedBy = employee.evakaUserId,
                    modifiedAt = HelsinkiDateTime.of(placementStart, LocalTime.of(10, 0)),
                ),
            )
        }

        val missingReservationsPeriod =
            FiniteDateRange(holidayPeriod.start, holidayPeriod.end.minusDays(3))
        val normalPeriod =
            FiniteDateRange(
                holidayPeriod.end.plusDays(1),
                placementStart.plusMonths(1).minusDays(1),
            )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            // missing reservations
            (missingReservationsPeriod.dates().map { date ->
                    GroupMonthCalendarDay(
                        date = date,
                        isOperationDay = !date.isWeekend(),
                        isInHolidayPeriod = true,
                        children =
                            listOfNotNull(
                                emptyDayChild
                                    .copy(childId = child1.id, missingHolidayReservation = true)
                                    .takeIf { !date.isWeekend() },
                            ),
                    )
                } +
                    // reservations and absences
                    sequenceOf(
                        GroupMonthCalendarDay(
                            date = holidayPeriod.end.minusDays(2),
                            isOperationDay = !holidayPeriod.end.minusDays(2).isWeekend(),
                            isInHolidayPeriod = true,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(
                                            childId = child1.id,
                                            missingHolidayReservation = false,
                                            reservations =
                                                listOf(
                                                    ChildReservation(
                                                        reservation = Reservation.NoTimes,
                                                        created =
                                                            HelsinkiDateTime.of(
                                                                placementStart,
                                                                LocalTime.of(8, 0),
                                                            ),
                                                        createdByEvakaUserType =
                                                            EvakaUserType.EMPLOYEE,
                                                        createdByName = employee.evakaUser.name,
                                                    ),
                                                ),
                                        )
                                        .takeIf { !holidayPeriod.end.minusDays(2).isWeekend() },
                                ),
                        ),
                        GroupMonthCalendarDay(
                            date = holidayPeriod.end.minusDays(1),
                            isOperationDay = !holidayPeriod.end.minusDays(1).isWeekend(),
                            isInHolidayPeriod = true,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(
                                            childId = child1.id,
                                            missingHolidayReservation = false,
                                            reservations =
                                                listOf(
                                                    ChildReservation(
                                                        reservation =
                                                            Reservation.Times(
                                                                TimeRange(
                                                                    LocalTime.of(8, 0),
                                                                    LocalTime.of(16, 0),
                                                                ),
                                                            ),
                                                        created =
                                                            HelsinkiDateTime.of(
                                                                placementStart,
                                                                LocalTime.of(9, 0),
                                                            ),
                                                        createdByEvakaUserType =
                                                            EvakaUserType.EMPLOYEE,
                                                        createdByName = employee.evakaUser.name,
                                                    ),
                                                ),
                                        )
                                        .takeIf { !holidayPeriod.end.minusDays(1).isWeekend() },
                                ),
                        ),
                        GroupMonthCalendarDay(
                            date = holidayPeriod.end,
                            isOperationDay = !holidayPeriod.end.isWeekend(),
                            isInHolidayPeriod = true,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(
                                            childId = child1.id,
                                            missingHolidayReservation = false,
                                            absences =
                                                listOf(
                                                    AbsenceWithModifierInfo(
                                                        category = AbsenceCategory.BILLABLE,
                                                        absenceType = AbsenceType.OTHER_ABSENCE,
                                                        modifiedByStaff = true,
                                                        modifiedByName = employee.evakaUser.name,
                                                        modifiedAt =
                                                            HelsinkiDateTime.of(
                                                                placementStart,
                                                                LocalTime.of(10, 0),
                                                            ),
                                                    ),
                                                ),
                                        )
                                        .takeIf { !holidayPeriod.end.isWeekend() },
                                ),
                        ),
                    ) +
                    // empty days
                    normalPeriod.dates().map { date ->
                        GroupMonthCalendarDay(
                            date = date,
                            isOperationDay = !date.isWeekend(),
                            isInHolidayPeriod = false,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(
                                            childId = child1.id,
                                            missingHolidayReservation = false,
                                        )
                                        .takeIf { !date.isWeekend() },
                                ),
                        )
                    })
                .toList(),
            result.days,
        )
    }

    @Test
    fun `calendar does not show missing holiday reservations for placement in a unit with reservations not in use`() {
        db.transaction { tx ->
            tx.createUpdate {
                    sql(
                        "UPDATE daycare SET enabled_pilot_features='{}' WHERE id = ${bind(daycare.id)}",
                    )
                }
                .execute()
        }
        insertGroupPlacement(child1.id, placementType = PlacementType.DAYCARE)
        val isInHolidayPeriod =
            FiniteDateRange(placementStart, placementStart.plusMonths(1).minusDays(1))

        db.transaction { tx ->
            tx.insertHolidayPeriod(
                period = isInHolidayPeriod,
                reservationsOpenOn = placementStart,
                reservationDeadline = placementStart, // doesn't matter for group month calendar
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            FiniteDateRange(placementStart, placementStart.plusMonths(1).minusDays(1))
                .dates()
                .map { date ->
                    GroupMonthCalendarDay(
                        date = date,
                        isOperationDay = !date.isWeekend(),
                        isInHolidayPeriod = true,
                        children =
                            listOfNotNull(
                                emptyDayChild
                                    .copy(
                                        childId = child1.id,
                                        missingHolidayReservation = false,
                                        absenceCategories = setOf(AbsenceCategory.BILLABLE),
                                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                                    )
                                    .takeIf { !date.isWeekend() },
                            ),
                    )
                }
                .toList(),
            result.days,
        )
    }

    @Test
    fun `calendar does not show missing holiday reservations for placement type that does not need reservations`() {
        insertGroupPlacement(child1.id, placementType = PlacementType.CLUB)
        val isInHolidayPeriod =
            FiniteDateRange(placementStart, placementStart.plusMonths(1).minusDays(1))

        db.transaction { tx ->
            tx.insertHolidayPeriod(
                period = isInHolidayPeriod,
                reservationsOpenOn = placementStart,
                reservationDeadline = placementStart, // doesn't matter for group month calendar
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            FiniteDateRange(placementStart, placementStart.plusMonths(1).minusDays(1))
                .dates()
                .map { date ->
                    GroupMonthCalendarDay(
                        date = date,
                        isOperationDay = !date.isWeekend(),
                        isInHolidayPeriod = true,
                        children =
                            listOfNotNull(
                                emptyDayChild
                                    .copy(
                                        childId = child1.id,
                                        missingHolidayReservation = false,
                                        absenceCategories = setOf(AbsenceCategory.NONBILLABLE),
                                        scheduleType = ScheduleType.TERM_BREAK,
                                    )
                                    .takeIf { !date.isWeekend() },
                            ),
                    )
                }
                .toList(),
            result.days,
        )
    }

    @Test
    fun `calendar has correct daily service times`() {
        insertGroupPlacement(child1.id)
        val dailyServiceTimesPeriod1 =
            FiniteDateRange(placementStart, placementStart.plusWeeks(2).minusDays(1))
        val dailyServiceTimesPeriod2 =
            FiniteDateRange(placementStart.plusWeeks(2), placementStart.plusMonths(1).minusDays(1))

        db.transaction { tx ->
            tx.insert(
                DevDailyServiceTimes(
                    childId = child1.id,
                    validityPeriod = dailyServiceTimesPeriod1.asDateRange(),
                    regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                ),
            )
            tx.insert(
                DevDailyServiceTimes(
                    childId = child1.id,
                    validityPeriod = dailyServiceTimesPeriod2.asDateRange(),
                    regularTimes = TimeRange(LocalTime.of(9, 0), LocalTime.of(15, 0)),
                ),
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(
            (dailyServiceTimesPeriod1.dates().map { date ->
                    GroupMonthCalendarDay(
                        date = date,
                        isOperationDay = !date.isWeekend(),
                        isInHolidayPeriod = false,
                        children =
                            listOfNotNull(
                                emptyDayChild
                                    .copy(
                                        childId = child1.id,
                                        dailyServiceTimes =
                                            ServiceTimesPresenceStatus.Present(
                                                TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                                            ),
                                    )
                                    .takeIf { !date.isWeekend() },
                            ),
                    )
                } +
                    dailyServiceTimesPeriod2.dates().map { date ->
                        GroupMonthCalendarDay(
                            date = date,
                            isOperationDay = !date.isWeekend(),
                            isInHolidayPeriod = false,
                            children =
                                listOfNotNull(
                                    emptyDayChild
                                        .copy(
                                            childId = child1.id,
                                            dailyServiceTimes =
                                                ServiceTimesPresenceStatus.Present(
                                                    TimeRange(
                                                        LocalTime.of(9, 0),
                                                        LocalTime.of(15, 0),
                                                    ),
                                                ),
                                        )
                                        .takeIf { !date.isWeekend() },
                                ),
                        )
                    })
                .toList(),
            result.days,
        )
    }

    @Test
    fun `upsert absences`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(
                child1.id,
                absenceDate,
                AbsenceCategory.NONBILLABLE,
                AbsenceType.SICKLEAVE,
            )
        val initialAbsenceList = listOf(initialAbsence)

        val result = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getGroupMonthCalendar(
                tx,
                absenceDate,
                group.id,
                absenceDate.year,
                absenceDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        val child =
            result.days.find { it.date == absenceDate }?.children?.find { it.childId == child1.id }
                ?: error("Day or child not found")

        assertEquals(
            listOf(
                AbsenceWithModifierInfo(
                    category = initialAbsence.category,
                    absenceType = initialAbsence.absenceType,
                    modifiedByStaff = true,
                    modifiedByName = employee.evakaUser.name,
                    modifiedAt = now,
                ),
            ),
            child.absences,
        )
    }

    @Test
    fun `citizen-marked absence and reservation include the citizen's name`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val citizen = DevPerson(firstName = "Johannes", lastName = "Karhula")
        val absenceDate = placementEnd
        val result = db.transaction { tx ->
            tx.insert(citizen, DevPersonType.ADULT)
            tx.insert(
                DevAbsence(
                    childId = child1.id,
                    date = absenceDate,
                    absenceType = AbsenceType.SICKLEAVE,
                    modifiedAt = now,
                    modifiedBy = citizen.evakaUserId(),
                    absenceCategory = AbsenceCategory.NONBILLABLE,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = absenceDate,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdAt = now,
                    createdBy = citizen.evakaUserId(),
                ),
            )
            getGroupMonthCalendar(
                tx,
                absenceDate,
                group.id,
                absenceDate.year,
                absenceDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        val child =
            result.days.find { it.date == absenceDate }?.children?.find { it.childId == child1.id }
                ?: error("Day or child not found")

        assertEquals(
            listOf(
                AbsenceWithModifierInfo(
                    category = AbsenceCategory.NONBILLABLE,
                    absenceType = AbsenceType.SICKLEAVE,
                    modifiedByStaff = false,
                    modifiedByName = citizen.evakaUser().name,
                    modifiedAt = now,
                ),
            ),
            child.absences,
        )
        assertEquals(
            listOf(
                ChildReservation(
                    reservation =
                        Reservation.Times(TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))),
                    createdByEvakaUserType = EvakaUserType.CITIZEN,
                    createdByName = citizen.evakaUser().name,
                    created = now,
                ),
            ),
            child.reservations,
        )
    }

    @Test
    fun `cannot create multiple absences for same placement type and same date`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(child1.id, absenceDate, AbsenceCategory.BILLABLE, AbsenceType.SICKLEAVE)
        val initialAbsence2 =
            AbsenceUpsert(child1.id, absenceDate, AbsenceCategory.BILLABLE, AbsenceType.SICKLEAVE)
        val initialAbsenceList = listOf(initialAbsence, initialAbsence2)

        val result = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getGroupMonthCalendar(
                tx,
                absenceDate,
                group.id,
                absenceDate.year,
                absenceDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val child =
            result.days.find { it.date == absenceDate }?.children?.find { it.childId == child1.id }
                ?: error("Day or child not found")

        assertEquals(1, child.absences.size)
    }

    @Test
    fun `modify absence`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(child1.id, absenceDate, AbsenceCategory.BILLABLE, AbsenceType.SICKLEAVE)
        val initialAbsenceList = listOf(initialAbsence)

        var result = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getGroupMonthCalendar(
                tx,
                absenceDate,
                group.id,
                absenceDate.year,
                absenceDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        var child =
            result.days.find { it.date == absenceDate }?.children?.find { it.childId == child1.id }
                ?: error("Day or child not found")
        var absence = child.absences.single()

        val newAbsenceType = AbsenceType.UNKNOWN_ABSENCE
        val updatedAbsence =
            AbsenceUpsert(
                childId = child1.id,
                date = absenceDate,
                category = absence.category,
                absenceType = newAbsenceType,
            )

        result = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, listOf(updatedAbsence))
            getGroupMonthCalendar(
                tx,
                absenceDate,
                group.id,
                absenceDate.year,
                absenceDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        child =
            result.days.find { it.date == absenceDate }?.children?.find { it.childId == child1.id }
                ?: error("Day or child not found")
        absence = child.absences.single()

        assertEquals(newAbsenceType, absence.absenceType)
    }

    @Test
    fun `get absence by childId`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(child1.id, absenceDate, AbsenceCategory.BILLABLE, AbsenceType.SICKLEAVE)
        val initialAbsence2 =
            AbsenceUpsert(
                child1.id,
                absenceDate,
                AbsenceCategory.NONBILLABLE,
                AbsenceType.SICKLEAVE,
            )
        val initialAbsenceList = listOf(initialAbsence, initialAbsence2)

        val absences = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getAbsencesOfChildByMonth(tx, child1.id, absenceDate.year, absenceDate.monthValue)
        }
        assertEquals(initialAbsenceList.size, absences.size)
    }

    @Test
    fun `get absence by childId should not find anything with a wrong childId`() {
        val otherChild = DevPerson(dateOfBirth = LocalDate.of(2013, 1, 1))
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)
        db.transaction { it.insert(otherChild, DevPersonType.CHILD) }

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(child1.id, absenceDate, AbsenceCategory.BILLABLE, AbsenceType.SICKLEAVE)
        val initialAbsence2 =
            AbsenceUpsert(
                child1.id,
                absenceDate,
                AbsenceCategory.NONBILLABLE,
                AbsenceType.SICKLEAVE,
            )
        val initialAbsenceList = listOf(initialAbsence, initialAbsence2)

        val absences = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getAbsencesOfChildByMonth(tx, otherChild.id, absenceDate.year, absenceDate.monthValue)
        }
        assertEquals(0, absences.size)
    }

    @Test
    fun `get absence by childId find the absences within the date range`() {
        insertGroupPlacement(child1.id, PlacementType.PRESCHOOL_DAYCARE)

        val absenceDate = placementEnd
        val initialAbsence =
            AbsenceUpsert(
                child1.id,
                LocalDate.of(2019, 9, 1),
                AbsenceCategory.BILLABLE,
                AbsenceType.SICKLEAVE,
            )
        val initialAbsence2 =
            AbsenceUpsert(
                child1.id,
                absenceDate,
                AbsenceCategory.NONBILLABLE,
                AbsenceType.SICKLEAVE,
            )
        val initialAbsenceList = listOf(initialAbsence, initialAbsence2)

        val absences = db.transaction { tx ->
            tx.upsertAbsences(now, employee.evakaUserId, initialAbsenceList)
            getAbsencesOfChildByMonth(tx, child1.id, 2019, 9)
        }
        assertEquals(1, absences.size)
    }

    @Test
    fun `group operational days do not include holidays`() {
        val firstOfJanuary2020 = LocalDate.of(2020, 1, 1)
        val epiphany2020 = LocalDate.of(2020, 1, 6)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                firstOfJanuary2020,
                group.id,
                firstOfJanuary2020.year,
                firstOfJanuary2020.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val operationDays = result.days.filter { it.isOperationDay }.map { it.date }
        assertFalse(operationDays.contains(epiphany2020))
    }

    @Test
    fun `group operational days include holidays if the unit is operational on every weekday`() {
        val firstOfJanuary2020 = LocalDate.of(2020, 1, 1)
        val epiphany2020 = LocalDate.of(2020, 1, 6)

        db.transaction { it.updateDaycareOperationTimes(daycare.id, allWeekOpTimes) }
        val result = db.read {
            getGroupMonthCalendar(
                it,
                firstOfJanuary2020,
                group.id,
                firstOfJanuary2020.year,
                firstOfJanuary2020.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val operationDays = result.days.map { it.date }
        assertTrue(operationDays.contains(epiphany2020))
    }

    @Test
    fun `reservation sums - basic case`() {
        insertGroupPlacement(child1.id)
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        insertReservations(child1.id, reservations)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(40), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - placement changes mid reservation`() {
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart, placementStart.plusDays(1)),
        )
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart.plusDays(2), placementEnd),
        )
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(21, 0)) to
                        HelsinkiDateTime.of(it.plusDays(1), LocalTime.of(9, 0))
                }
                .take(5)
                .toList()
        insertReservations(child1.id, reservations)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(60), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservations continuing over the end of month are cut at midnight`() {
        insertGroupPlacement(child1.id)
        val lastDayOfMonth = LocalDate.of(2019, 8, 31)
        insertReservations(
            child1.id,
            listOf(
                HelsinkiDateTime.of(lastDayOfMonth, LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(lastDayOfMonth.plusDays(1), LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservations continuing from last month are included from midnight`() {
        insertGroupPlacement(child1.id)
        val firstDayOfMonth = LocalDate.of(2019, 8, 1)
        insertReservations(
            child1.id,
            listOf(
                HelsinkiDateTime.of(firstDayOfMonth.minusDays(1), LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(firstDayOfMonth, LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservations longer than placements are cut at placement start`() {
        val placementDate = LocalDate.of(2019, 8, 15)
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementDate, placementDate),
        )
        insertReservations(
            child1.id,
            listOf(
                HelsinkiDateTime.of(placementDate.minusDays(1), LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(placementDate, LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservations longer than placements are cut at placement end`() {
        val placementDate = LocalDate.of(2019, 8, 15)
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementDate, placementDate),
        )
        insertReservations(
            child1.id,
            listOf(
                HelsinkiDateTime.of(placementDate, LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(placementDate.plusDays(1), LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservations during back up placements are included in placement unit sum`() {
        insertGroupPlacement(child1.id)
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        insertReservations(child1.id, reservations)
        val (backupUnit, backupGroup) = createNewUnitAndGroup()
        val backupPeriod = FiniteDateRange(placementStart.plusDays(1), placementStart.plusDays(2))
        insertBackupPlacement(child1.id, backupUnit, backupGroup, backupPeriod)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(40), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - only reservations during back up placements are included in backup unit sum`() {
        insertGroupPlacement(child1.id)
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        insertReservations(child1.id, reservations)
        val (backupUnit, backupGroup) = createNewUnitAndGroup()
        val backupPeriod = FiniteDateRange(placementStart.plusDays(1), placementStart.plusDays(2))
        insertBackupPlacement(child1.id, backupUnit, backupGroup, backupPeriod)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                backupGroup,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(16), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - reservation without times are not included`() {
        insertGroupPlacement(child1.id)
        db.transaction { tx ->
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = placementStart,
                    startTime = null,
                    endTime = null,
                    createdBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = placementStart.plusDays(1),
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        // 1 operational day * 0 h + 1 operational day * 8 h
        assertEquals(listOf(8), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - daily service times are used to generate missing reservations and reservations with no times`() {
        insertGroupPlacement(child1.id)
        val dailyServiceTimes =
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(placementStart, null),
                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
            )
        insertDailyServiceTimes(child1.id, dailyServiceTimes)

        db.transaction { tx ->
            // Daily service times are used because this reservation has no times
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = placementStart.plusDays(1),
                    startTime = null,
                    endTime = null,
                    createdBy = employee.evakaUserId,
                ),
            )
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        // 22 operational days * 8h
        assertEquals(listOf(176), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - irregular daily service times are applied according to operational days`() {
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 11)),
        )
        val dailyServiceTimes =
            DailyServiceTimesValue.IrregularTimes(
                monday = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                tuesday = TimeRange(LocalTime.of(8, 0), LocalTime.of(14, 0)),
                wednesday = null,
                thursday = null,
                friday = null,
                saturday = TimeRange(LocalTime.of(8, 0), LocalTime.of(20, 0)),
                sunday = null,
                validityPeriod = DateRange(placementStart, null),
            )
        insertDailyServiceTimes(child1.id, dailyServiceTimes)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        // 8-16 + 8-14 (saturday is not included because the unit is not operational on saturdays)
        assertEquals(listOf(14), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - daily service times are used only when there is no reservation`() {
        insertGroupPlacement(child1.id)
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .takeWhile { it < LocalDate.of(2019, 8, 30) } // last operational day
                .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .toList()
        insertReservations(child1.id, reservations)
        val dailyServiceTimes =
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(placementStart, null),
                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            )
        insertDailyServiceTimes(child1.id, dailyServiceTimes)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        // 21 operational days * 8h + 12h
        assertEquals(listOf(180), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - daily service times are cut when they partially overlap with a reservation`() {
        val placementPeriod = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 6))
        insertGroupPlacement(child1.id, placementPeriod = placementPeriod)
        val reservations =
            listOf(
                HelsinkiDateTime.of(placementPeriod.start, LocalTime.of(21, 0)) to
                    HelsinkiDateTime.of(placementPeriod.end, LocalTime.of(9, 0)),
            )
        insertReservations(child1.id, reservations)
        val dailyServiceTimes =
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(placementStart, null),
                regularTimes = TimeRange(LocalTime.of(7, 0), LocalTime.of(15, 0)),
            )
        insertDailyServiceTimes(child1.id, dailyServiceTimes)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        // 21-9 + 9-15 (overlapping 2 hours are left out)
        assertEquals(listOf(18), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - absences leave out reserved times according to their start time`() {
        insertGroupPlacement(child1.id)
        val reservations =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(20, 0)) to
                        HelsinkiDateTime.of(it.plusDays(1), LocalTime.of(8, 0))
                }
                .take(5)
                .toList()
        insertReservations(child1.id, reservations)
        db.transaction {
            // the start and end of absence date overlaps with two reservations
            val absence =
                AbsenceUpsert(
                    child1.id,
                    placementStart.plusDays(1),
                    AbsenceCategory.BILLABLE,
                    AbsenceType.OTHER_ABSENCE,
                )
            it.upsertAbsences(now, employee.evakaUserId, listOf(absence))
        }

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        // the start and end of absence date overlaps with two reservations but only one reservation
        // is left out
        assertEquals(listOf(4 * 12), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - daily service time is within another reservation`() {
        insertGroupPlacement(child1.id)
        val reservations =
            listOf(
                HelsinkiDateTime.of(placementStart, LocalTime.of(20, 0)) to
                    HelsinkiDateTime.of(placementStart.plusDays(1), LocalTime.of(17, 0)),
            )
        insertReservations(child1.id, reservations)
        val dailyServiceTimes =
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(placementStart, null),
                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
            )
        insertDailyServiceTimes(child1.id, dailyServiceTimes)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(21 + 20 * 8), result.children.map { it.reservationTotalHours })
    }

    @Test
    fun `reservation sums - multiple daily service times are accounted for`() {
        insertGroupPlacement(child1.id)
        val ninthOfAugust = LocalDate.of(2019, 8, 9)
        insertReservations(
            child1.id,
            listOf(
                HelsinkiDateTime.of(ninthOfAugust, LocalTime.of(10, 0)) to
                    HelsinkiDateTime.of(ninthOfAugust, LocalTime.of(12, 0)),
            ),
        )

        insertDailyServiceTimes(
            child1.id,
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(placementStart, LocalDate.of(2019, 8, 10)),
                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
            ),
        )
        insertDailyServiceTimes(
            child1.id,
            DailyServiceTimesValue.RegularTimes(
                validityPeriod = DateRange(LocalDate.of(2019, 8, 13), LocalDate.of(2019, 8, 20)),
                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(18, 0)),
            ),
        )
        insertDailyServiceTimes(
            child1.id,
            DailyServiceTimesValue.IrregularTimes(
                monday = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                tuesday = TimeRange(LocalTime.of(8, 0), LocalTime.of(14, 0)),
                wednesday = TimeRange(LocalTime.of(9, 0), LocalTime.of(16, 0)),
                thursday = TimeRange(LocalTime.of(10, 0), LocalTime.of(17, 0)),
                friday = TimeRange(LocalTime.of(10, 0), LocalTime.of(12, 0)),
                saturday = TimeRange(LocalTime.of(8, 0), LocalTime.of(20, 0)),
                sunday = null,
                validityPeriod = DateRange(LocalDate.of(2019, 8, 21), LocalDate.of(2019, 8, 29)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(
            listOf(
                2 + // reservation
                    6 * 8 + // first regular times (8 h), excluding the reservation
                    6 * 10 + // second regular times (10 h)
                    7 +
                    7 +
                    2 +
                    8 +
                    6 +
                    7 +
                    7, // irregular times
            ),
            result.children.map { it.reservationTotalHours },
        )
    }

    @Test
    fun `attendance sums - basic case`() {
        insertGroupPlacement(child1.id)
        val attendances =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        insertAttendances(child1.id, daycare.id, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(40), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - placement changes mid attendance`() {
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart, placementStart.plusDays(1)),
        )
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart.plusDays(2), placementEnd),
        )
        val attendances =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(21, 0)) to
                        HelsinkiDateTime.of(it.plusDays(1), LocalTime.of(9, 0))
                }
                .take(5)
                .toList()
        insertAttendances(child1.id, daycare.id, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(60), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances continuing over the end of month are cut at midnight`() {
        insertGroupPlacement(child1.id)
        val lastDayOfMonth = LocalDate.of(2019, 8, 31)
        insertAttendances(
            child1.id,
            daycare.id,
            listOf(
                HelsinkiDateTime.of(lastDayOfMonth, LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(lastDayOfMonth.plusDays(1), LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances continuing from last month are included from midnight`() {
        insertGroupPlacement(child1.id)
        val firstDayOfMonth = LocalDate.of(2019, 8, 1)
        insertAttendances(
            child1.id,
            daycare.id,
            listOf(
                HelsinkiDateTime.of(firstDayOfMonth.minusDays(1), LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(firstDayOfMonth, LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(12), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances longer than placements are cut at placement start and end`() {
        val placementDate = LocalDate.of(2019, 8, 15)
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementDate, placementDate),
        )
        insertAttendances(
            child1.id,
            daycare.id,
            listOf(
                HelsinkiDateTime.of(placementDate.minusDays(5), LocalTime.of(12, 0)) to
                    HelsinkiDateTime.of(placementDate.plusDays(5), LocalTime.of(12, 0)),
            ),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(24), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances during back up placements are included in placement unit sum`() {
        insertGroupPlacement(child1.id)
        val attendances =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        val (backupUnit, backupGroup) = createNewUnitAndGroup()
        val backupPeriod = FiniteDateRange(placementStart.plusDays(1), placementStart.plusDays(2))
        insertBackupPlacement(child1.id, backupUnit, backupGroup, backupPeriod)
        insertAttendances(child1.id, backupUnit, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(40), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - only attendances during back up placements are included in backup unit sum`() {
        insertGroupPlacement(child1.id)
        val attendances =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(5)
                .toList()
        val (backupUnit, backupGroup) = createNewUnitAndGroup()
        val backupPeriod = FiniteDateRange(placementStart.plusDays(1), placementStart.plusDays(2))
        insertBackupPlacement(child1.id, backupUnit, backupGroup, backupPeriod)
        insertAttendances(child1.id, backupUnit, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                backupGroup,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(16), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances without a departure time are not included`() {
        insertGroupPlacement(child1.id)
        val attendances = listOf(HelsinkiDateTime.of(placementStart, LocalTime.of(9, 0)) to null)
        insertAttendances(child1.id, daycare.id, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(0), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `attendance sums - attendances included only for days with reservation requirement`() {
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart, placementStart),
            placementType = PlacementType.PRESCHOOL,
        )
        insertGroupPlacement(
            child1.id,
            placementPeriod = FiniteDateRange(placementStart.plusDays(1), placementEnd),
            placementType = PlacementType.PRESCHOOL_DAYCARE,
        )
        val attendances =
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(14, 0))
                }
                .take(2)
                .toList()
        insertAttendances(child1.id, daycare.id, attendances)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 1),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(listOf(6), result.children.map { it.attendanceTotalHours })
    }

    @Test
    fun `used service totals`() {
        db.transaction { tx -> tx.insertServiceNeedOption(snDaycareHours120) }
        insertGroupPlacement(child1.id, serviceNeedOptionId = snDaycareHours120.id)
        insertReservations(
            child1.id,
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(16, 0))
                }
                .take(31)
                .toList(),
        )
        insertAttendances(
            child1.id,
            daycare.id,
            generateSequence(placementStart) { it.plusDays(1) }
                .map {
                    HelsinkiDateTime.of(it, LocalTime.of(8, 0)) to
                        HelsinkiDateTime.of(it, LocalTime.of(17, 0))
                }
                .take(31)
                .toList(),
        )

        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 31),
                group.id,
                2019,
                8,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }
        assertEquals(1, result.children.size)
        assertEquals(
            // 22 operation days
            UsedServiceTotals(
                serviceNeedHours = 120,
                reservedHours = 22 * 8,
                usedServiceHours = 22 * 9,
            ),
            result.children.first().usedService,
        )
    }

    @Test
    fun `backup care children have correct service needs`() {
        db.transaction { tx ->
            val placementId =
                tx.insert(
                    DevPlacement(
                        type = PlacementType.DAYCARE,
                        childId = child1.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevBackupCare(
                    childId = child1.id,
                    unitId = daycare.id,
                    groupId = group.id,
                    period = FiniteDateRange(placementStart, placementEnd),
                ),
            )

            tx.insertServiceNeed(
                placementId = placementId,
                startDate = placementStart,
                endDate = placementEnd,
                optionId = snDaycareContractDays15.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
        }

        val placementDate = placementStart
        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementDate,
                group.id,
                placementDate.year,
                placementDate.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        assertEquals(group.id, result.groupId)
        assertEquals(daycare.name, result.daycareName)
        assertEquals(group.name, result.groupName)
        assertEquals(1, result.children.size)
        assertEquals(
            listOf(
                ChildServiceNeedInfo(
                    childId = child1.id,
                    optionId = snDaycareContractDays15.id,
                    hasContractDays = true,
                    daycareHoursPerMonth = null,
                    optionNameFi = snDaycareContractDays15.nameFi,
                    optionNameSv = snDaycareContractDays15.nameSv,
                    validDuring = FiniteDateRange(placementStart, placementEnd),
                    shiftCare = ShiftCareType.NONE,
                    partWeek = false,
                ),
            ),
            result.children.find { it.id == child1.id }?.actualServiceNeeds!!,
        )
    }

    @Test
    fun `actual service needs include Swedish service need names`() {
        val option =
            snDaycareFullDay35.copy(
                id = ServiceNeedOptionId(UUID.randomUUID()),
                nameFi = "Kokopäiväinen, vähintään 35h",
                nameSv = "Heldag, minst 35h",
            )
        db.transaction { tx -> tx.insert(option) }
        insertGroupPlacement(childId = child1.id, serviceNeedOptionId = option.id)

        val result = db.read {
            getGroupMonthCalendar(
                it,
                placementStart,
                group.id,
                placementStart.year,
                placementStart.monthValue,
                testFeatureConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val serviceNeed = result.children.single().actualServiceNeeds.single()
        assertEquals("Kokopäiväinen, vähintään 35h", serviceNeed.optionNameFi)
        assertEquals("Heldag, minst 35h", serviceNeed.optionNameSv)
    }

    private fun insertGroupPlacement(
        childId: ChildId,
        placementType: PlacementType = PlacementType.DAYCARE,
        placementPeriod: FiniteDateRange = FiniteDateRange(placementStart, placementEnd),
        serviceNeedOptionId: ServiceNeedOptionId? = null,
        shiftCareType: ShiftCareType = ShiftCareType.NONE,
        unitId: DaycareId = daycare.id,
        groupId: GroupId = group.id,
    ) {
        db.transaction { tx ->
            tx.insert(
                    DevPlacement(
                        childId = childId,
                        unitId = unitId,
                        type = placementType,
                        startDate = placementPeriod.start,
                        endDate = placementPeriod.end,
                    ),
                )
                .let { placementId ->
                    if (serviceNeedOptionId != null) {
                        tx.insert(
                            DevServiceNeed(
                                placementId = placementId,
                                startDate = placementPeriod.start,
                                endDate = placementPeriod.end,
                                optionId = serviceNeedOptionId,
                                shiftCare = shiftCareType,
                                confirmedBy = employee.evakaUserId,
                                confirmedAt = now,
                            ),
                        )
                    }
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = groupId,
                            startDate = placementPeriod.start,
                            endDate = placementPeriod.end,
                        ),
                    )
                }
        }
    }

    private fun createNewUnitAndGroup(): Pair<DaycareId, GroupId> {
        return db.transaction {
            val unitId = it.insert(DevDaycare(name = "Backup Daycare", areaId = area.id))
            unitId to it.insert(DevDaycareGroup(daycareId = unitId))
        }
    }

    private fun insertBackupPlacement(
        childId: ChildId,
        unitId: DaycareId,
        groupId: GroupId,
        placementPeriod: FiniteDateRange = FiniteDateRange(placementStart, placementEnd),
    ) {
        db.transaction {
            it.insert(
                DevBackupCare(
                    childId = childId,
                    unitId = unitId,
                    groupId = groupId,
                    period = placementPeriod,
                ),
            )
        }
    }

    private fun insertReservations(
        childId: ChildId,
        reservations: List<Pair<HelsinkiDateTime, HelsinkiDateTime>>,
    ) {
        db.transaction { tx ->
            reservations
                .flatMap { (start, end) ->
                    if (start.toLocalDate().plusDays(1) == end.toLocalDate()) {
                        listOf(
                            start to HelsinkiDateTime.of(start.toLocalDate(), LocalTime.of(23, 59)),
                            HelsinkiDateTime.of(end.toLocalDate(), LocalTime.of(0, 0)) to end,
                        )
                    } else {
                        listOf(start to end)
                    }
                }
                .forEach { (start, end) ->
                    tx.insert(
                        DevReservation(
                            childId = childId,
                            date = start.toLocalDate(),
                            startTime = start.toLocalTime(),
                            endTime = end.toLocalTime(),
                            createdBy = employee.evakaUserId,
                        ),
                    )
                }
        }
    }

    private fun insertAttendances(
        childId: ChildId,
        unitId: DaycareId,
        attendances: List<Pair<HelsinkiDateTime, HelsinkiDateTime?>>,
    ) {
        db.transaction { tx ->
            attendances.forEach {
                tx.insertTestChildAttendance(
                    childId = childId,
                    unitId = unitId,
                    arrived = it.first,
                    departed = it.second,
                )
            }
        }
    }

    @Test
    fun `missingHolidayQuestionnaireAnswer is true when child had placement during questionnaire active period but different placement on calendar day`() {
        val questionnaireActive =
            FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 15))
        val holidayWeek = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 9))
        val questionnaire =
            DevHolidayQuestionnaire(
                type = QuestionnaireType.OPEN_RANGES,
                active = questionnaireActive,
                periodOptions = null,
                periodOptionLabel = null,
                period = holidayWeek,
                absenceTypeThreshold = 30,
            )

        val julyPlacement = FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 31))
        val augustPlacement = FiniteDateRange(LocalDate.of(2019, 8, 1), LocalDate.of(2019, 8, 31))

        db.transaction { tx ->
            tx.insert(questionnaire)
            val julyPlacementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = julyPlacement.start,
                        endDate = julyPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = julyPlacementId,
                    daycareGroupId = group.id,
                    startDate = julyPlacement.start,
                    endDate = julyPlacement.end,
                ),
            )
            val augustPlacementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = augustPlacement.start,
                        endDate = augustPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = augustPlacementId,
                    daycareGroupId = group.id,
                    startDate = augustPlacement.start,
                    endDate = augustPlacement.end,
                ),
            )
        }

        val openRangesConfig =
            testFeatureConfig.copy(holidayQuestionnaireType = QuestionnaireType.OPEN_RANGES)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 15),
                group.id,
                2019,
                8,
                openRangesConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val holidayDays = result.days.filter { holidayWeek.includes(it.date) }
        holidayDays.forEach { day ->
            val childDay = day.children.find { it.childId == child1.id }
            assertTrue(
                childDay?.missingHolidayQuestionnaireAnswer ?: false,
                "Expected missingHolidayQuestionnaireAnswer=true on ${day.date}",
            )
        }
    }

    @Test
    fun `missingHolidayQuestionnaireAnswer is false when child has no placement during questionnaire active period`() {
        val questionnaireActive =
            FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 15))
        val holidayWeek = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 9))
        val questionnaire =
            DevHolidayQuestionnaire(
                type = QuestionnaireType.OPEN_RANGES,
                active = questionnaireActive,
                periodOptions = null,
                periodOptionLabel = null,
                period = holidayWeek,
                absenceTypeThreshold = 30,
            )

        val augustPlacement = FiniteDateRange(LocalDate.of(2019, 8, 1), LocalDate.of(2019, 8, 31))

        db.transaction { tx ->
            tx.insert(questionnaire)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = augustPlacement.start,
                        endDate = augustPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group.id,
                    startDate = augustPlacement.start,
                    endDate = augustPlacement.end,
                ),
            )
        }

        val openRangesConfig =
            testFeatureConfig.copy(holidayQuestionnaireType = QuestionnaireType.OPEN_RANGES)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 15),
                group.id,
                2019,
                8,
                openRangesConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val holidayDays = result.days.filter { holidayWeek.includes(it.date) }
        holidayDays.forEach { day ->
            val childDay = day.children.find { it.childId == child1.id }
            assertFalse(
                childDay?.missingHolidayQuestionnaireAnswer ?: false,
                "Expected missingHolidayQuestionnaireAnswer=false on ${day.date}",
            )
        }
    }

    @Test
    fun `missingHolidayQuestionnaireAnswer is false when child has placement during active period and has answered`() {
        val questionnaireActive =
            FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 15))
        val holidayWeek = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 9))
        val questionnaire =
            DevHolidayQuestionnaire(
                type = QuestionnaireType.OPEN_RANGES,
                active = questionnaireActive,
                periodOptions = null,
                periodOptionLabel = null,
                period = holidayWeek,
                absenceTypeThreshold = 30,
            )

        val julyPlacement = FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 31))
        val augustPlacement = FiniteDateRange(LocalDate.of(2019, 8, 1), LocalDate.of(2019, 8, 31))

        db.transaction { tx ->
            tx.insert(questionnaire)
            val julyPlacementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = julyPlacement.start,
                        endDate = julyPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = julyPlacementId,
                    daycareGroupId = group.id,
                    startDate = julyPlacement.start,
                    endDate = julyPlacement.end,
                ),
            )
            val augustPlacementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = augustPlacement.start,
                        endDate = augustPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = augustPlacementId,
                    daycareGroupId = group.id,
                    startDate = augustPlacement.start,
                    endDate = augustPlacement.end,
                ),
            )
            tx.insert(
                DevHolidayQuestionnaireAnswer(
                    modifiedBy = employee.evakaUserId,
                    questionnaireId = questionnaire.id,
                    childId = child1.id,
                    fixedPeriod = holidayWeek,
                ),
            )
        }

        val openRangesConfig =
            testFeatureConfig.copy(holidayQuestionnaireType = QuestionnaireType.OPEN_RANGES)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 15),
                group.id,
                2019,
                8,
                openRangesConfig,
                calendarOpenBeforePlacementDays = 0,
            )
        }

        val holidayDays = result.days.filter { holidayWeek.includes(it.date) }
        holidayDays.forEach { day ->
            val childDay = day.children.find { it.childId == child1.id }
            assertFalse(
                childDay?.missingHolidayQuestionnaireAnswer ?: false,
                "Expected missingHolidayQuestionnaireAnswer=false on ${day.date} (child answered)",
            )
        }
    }

    @Test
    fun `missingHolidayQuestionnaireAnswer is true when questionnaire active period falls within pre-placement window`() {
        val questionnaireActive =
            FiniteDateRange(LocalDate.of(2019, 7, 5), LocalDate.of(2019, 7, 15))
        val holidayWeek = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 9))
        val questionnaire =
            DevHolidayQuestionnaire(
                type = QuestionnaireType.OPEN_RANGES,
                active = questionnaireActive,
                periodOptions = null,
                periodOptionLabel = null,
                period = holidayWeek,
                absenceTypeThreshold = 30,
            )

        val augustPlacement = FiniteDateRange(LocalDate.of(2019, 8, 1), LocalDate.of(2019, 8, 31))

        db.transaction { tx ->
            tx.insert(questionnaire)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = augustPlacement.start,
                        endDate = augustPlacement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group.id,
                    startDate = augustPlacement.start,
                    endDate = augustPlacement.end,
                ),
            )
        }

        val openRangesConfig =
            testFeatureConfig.copy(holidayQuestionnaireType = QuestionnaireType.OPEN_RANGES)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 15),
                group.id,
                2019,
                8,
                openRangesConfig,
                calendarOpenBeforePlacementDays = 30,
            )
        }

        val holidayDays = result.days.filter { holidayWeek.includes(it.date) }
        holidayDays.forEach { day ->
            val childDay = day.children.find { it.childId == child1.id }
            assertTrue(
                childDay?.missingHolidayQuestionnaireAnswer ?: false,
                "Expected missingHolidayQuestionnaireAnswer=true on ${day.date} (pre-placement window)",
            )
        }
    }

    @Test
    fun `missingHolidayQuestionnaireAnswer is false when child calendar has not opened yet during questionnaire active period`() {
        val questionnaireActive =
            FiniteDateRange(LocalDate.of(2019, 7, 1), LocalDate.of(2019, 7, 15))
        val holidayWeek = FiniteDateRange(LocalDate.of(2019, 8, 5), LocalDate.of(2019, 8, 9))
        val questionnaire =
            DevHolidayQuestionnaire(
                type = QuestionnaireType.OPEN_RANGES,
                active = questionnaireActive,
                periodOptions = null,
                periodOptionLabel = null,
                period = holidayWeek,
                absenceTypeThreshold = 30,
            )

        val placement = FiniteDateRange(LocalDate.of(2019, 8, 1), LocalDate.of(2019, 8, 31))

        db.transaction { tx ->
            tx.insert(questionnaire)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        type = PlacementType.DAYCARE,
                        startDate = placement.start,
                        endDate = placement.end,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group.id,
                    startDate = placement.start,
                    endDate = placement.end,
                ),
            )
        }

        val openRangesConfig =
            testFeatureConfig.copy(holidayQuestionnaireType = QuestionnaireType.OPEN_RANGES)
        val result = db.read {
            getGroupMonthCalendar(
                it,
                LocalDate.of(2019, 8, 15),
                group.id,
                2019,
                8,
                openRangesConfig,
                calendarOpenBeforePlacementDays = 14,
            )
        }

        val holidayDays = result.days.filter { holidayWeek.includes(it.date) }
        holidayDays.forEach { day ->
            val childDay = day.children.find { it.childId == child1.id }
            assertFalse(
                childDay?.missingHolidayQuestionnaireAnswer ?: false,
                "Expected missingHolidayQuestionnaireAnswer=false on ${day.date} (child calendar not open during questionnaire)",
            )
        }
    }

    private fun insertDailyServiceTimes(
        childId: ChildId,
        dailyServiceTimes: DailyServiceTimesValue,
    ) {
        db.transaction { tx -> tx.createChildDailyServiceTimes(childId, dailyServiceTimes) }
    }
}
