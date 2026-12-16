// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.reservations

import evaka.core.FullApplicationTest
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.AbsenceType
import evaka.core.absence.ChildServiceNeedInfo
import evaka.core.absence.getAbsencesOfChildByRange
import evaka.core.assistance.AssistanceFactorUpdate
import evaka.core.assistance.insertAssistanceFactor
import evaka.core.clubTerms
import evaka.core.dailyservicetimes.DailyServiceTimesType
import evaka.core.dailyservicetimes.DailyServiceTimesValue
import evaka.core.daycare.insertPreschoolTerm
import evaka.core.holidayperiod.insertHolidayPeriod
import evaka.core.insertServiceNeedOptions
import evaka.core.person.insertGuardian
import evaka.core.placement.PlacementType
import evaka.core.placement.ScheduleType
import evaka.core.preschoolTerm2020
import evaka.core.preschoolTerm2021
import evaka.core.serviceneed.ShiftCareType
import evaka.core.serviceneed.insertServiceNeed
import evaka.core.shared.AttendanceReservationId
import evaka.core.shared.ChildAttendanceId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EmployeeId
import evaka.core.shared.GroupId
import evaka.core.shared.MobileDeviceId
import evaka.core.shared.ServiceNeedOptionId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.UserRole
import evaka.core.shared.auth.insertDaycareAclRow
import evaka.core.shared.data.DateSet
import evaka.core.shared.db.Database
import evaka.core.shared.dev.DevAbsence
import evaka.core.shared.dev.DevBackupCare
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDailyServiceTimes
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevHolidayPeriod
import evaka.core.shared.dev.DevMobileDevice
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.DevPreschoolTerm
import evaka.core.shared.dev.DevReservation
import evaka.core.shared.dev.DevServiceNeed
import evaka.core.shared.dev.insert
import evaka.core.shared.dev.insertTestChildAttendance
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.Forbidden
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.domain.TimeInterval
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.security.PilotFeature
import evaka.core.snDaycareContractDays10
import evaka.core.snDaycareContractDays15
import evaka.core.snDaycareFullDay35
import evaka.core.snDefaultPreschool
import evaka.core.user.EvakaUser
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired

class AttendanceReservationsControllerIntegrationTest :
    FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired lateinit var attendanceReservationController: AttendanceReservationController

    private val area = DevCareArea()
    private val daycare =
        DevDaycare(areaId = area.id, enabledPilotFeatures = setOf(PilotFeature.RESERVATIONS))
    private val daycare2 = DevDaycare(name = "Test Daycare 2", areaId = area.id)

    // DOB chosen so child is 3+ in March 2021 → occupancy factor 1.00
    private val child1 = DevPerson(dateOfBirth = LocalDate.of(2017, 6, 1))
    // DOB chosen so child is 5 in March 2021 → occupancy factor 1.00
    private val child2 = DevPerson(dateOfBirth = LocalDate.of(2016, 3, 1))
    // DOB chosen so child is under 3 in March 2021 → occupancy factor 1.75
    private val child4 = DevPerson(dateOfBirth = LocalDate.of(2019, 3, 2))
    private val child5 = DevPerson(dateOfBirth = LocalDate.of(2018, 11, 13))
    private val child6 = DevPerson(dateOfBirth = LocalDate.of(2018, 11, 13))

    private val adult = DevPerson(ssn = "010180-1232")

    private val employee = DevEmployee()
    private val employee2 = DevEmployee()

    private val mon = LocalDate.of(2021, 3, 1)
    private val tue = LocalDate.of(2021, 3, 2)
    private val wed = LocalDate.of(2021, 3, 3)
    private val thu = LocalDate.of(2021, 3, 4)
    private val fri = LocalDate.of(2021, 3, 5)
    private val monFri = FiniteDateRange(mon, fri)

    private val now = HelsinkiDateTime.of(mon, LocalTime.of(10, 0))
    private lateinit var clock: MockEvakaClock

    private val testGroup1 = DevDaycareGroup(daycareId = daycare.id, name = "Test group 1")
    private val testGroup2 = DevDaycareGroup(daycareId = daycare.id, name = "Test group 2")
    private val testGroupInDaycare2 =
        DevDaycareGroup(daycareId = daycare2.id, name = "Test group 3")

    private val fullDay = TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59"))

    @BeforeEach
    fun beforeEach() {
        clock = MockEvakaClock(now)
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(daycare2)
            listOf(child1, child2, child4, child5, child6).forEach {
                tx.insert(it, DevPersonType.CHILD)
            }
            clubTerms.forEach { tx.insert(it) }
            tx.insertServiceNeedOptions()
            tx.insert(testGroup1)
            tx.insert(testGroup2)
            tx.insert(testGroupInDaycare2)

            tx.insert(employee)
            tx.insertDaycareAclRow(daycare.id, employee.id, UserRole.STAFF)
            tx.insert(employee2)
            tx.insertDaycareAclRow(daycare.id, employee2.id, UserRole.STAFF)
        }
    }

    @Test
    fun `generates the correct result in all cases`() {
        db.transaction {
            val child1PlacementId =
                it.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        startDate = mon,
                        endDate = fri,
                    ),
                )
            it.insertServiceNeed(
                placementId = child1PlacementId,
                startDate = mon,
                endDate = thu,
                optionId = snDaycareContractDays15.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insertServiceNeed(
                placementId = child1PlacementId,
                startDate = fri,
                endDate = fri,
                optionId = snDaycareFullDay35.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = child1PlacementId,
                    daycareGroupId = testGroup1.id,
                    startDate = mon,
                    endDate = thu,
                ),
            )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = child1PlacementId,
                    daycareGroupId = testGroup2.id,
                    startDate = fri,
                    endDate = fri,
                ),
            )
            it.insert(
                DevReservation(
                    childId = child1.id,
                    date = mon,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdAt = now,
                    createdBy = employee.evakaUserId,
                ),
            )
            it.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(mon, LocalTime.of(8, 15)),
                departed = HelsinkiDateTime.of(mon, LocalTime.of(16, 5)),
                modifiedAt = now,
                modifiedBy = employee.evakaUserId,
            )
            it.insert(
                DevAbsence(
                    childId = child1.id,
                    date = tue,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = now,
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
            // Reservation with no times
            it.insert(
                DevReservation(
                    childId = child1.id,
                    date = wed,
                    startTime = null,
                    endTime = null,
                    createdAt = now,
                    createdBy = employee.evakaUserId,
                ),
            )

            // No group placement -> ungrouped
            // Placement doesn't cover the whole period
            it.insert(
                DevPlacement(
                    childId = child4.id,
                    unitId = daycare.id,
                    startDate = wed,
                    endDate = thu,
                ),
            )

            // Placement in other unit, backup in this unit's group 2
            val testChild5PlacementId =
                it.insert(
                    DevPlacement(
                        type = PlacementType.CLUB, // <- reservations not needed
                        childId = child5.id,
                        unitId = daycare2.id,
                        startDate = mon,
                        endDate = fri,
                    ),
                )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = testChild5PlacementId,
                    daycareGroupId = testGroupInDaycare2.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            it.insert(
                DevBackupCare(
                    childId = child5.id,
                    unitId = daycare.id,
                    groupId = testGroup2.id,
                    period = FiniteDateRange(fri, fri),
                ),
            )
            it.insertServiceNeed(
                placementId = testChild5PlacementId,
                startDate = mon,
                endDate = fri,
                optionId = snDaycareContractDays15.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insert(
                DevDailyServiceTimes(
                    childId = child5.id,
                    validityPeriod = monFri.asDateRange(),
                    type = DailyServiceTimesType.REGULAR,
                    regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                ),
            )

            // Placed to this unit's group 1...
            val child6PlacementId =
                it.insert(
                    DevPlacement(
                        childId = child6.id,
                        unitId = daycare.id,
                        startDate = wed,
                        endDate = fri,
                    ),
                )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = child6PlacementId,
                    daycareGroupId = testGroup1.id,
                    startDate = wed,
                    endDate = fri,
                ),
            )
            // ... and has a backup in another group in this unit
            it.insert(
                DevBackupCare(
                    childId = child6.id,
                    unitId = daycare.id,
                    groupId = testGroup2.id,
                    period = FiniteDateRange(thu, thu),
                ),
            )
            // ... and has a backup in another unit
            it.insert(
                DevBackupCare(
                    childId = child6.id,
                    unitId = daycare2.id,
                    groupId = testGroupInDaycare2.id,
                    period = FiniteDateRange(fri, fri),
                ),
            )
            // Reservation is shown in the result because the child is in this unit
            it.insert(
                DevReservation(
                    childId = child6.id,
                    date = thu,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(15, 0),
                    createdAt = now,
                    createdBy = employee.evakaUserId,
                ),
            )
            // Reservation is NOT shown in the result because the child is in another unit
            it.insert(
                DevReservation(
                    childId = child6.id,
                    date = fri,
                    startTime = LocalTime.of(7, 0),
                    endTime = LocalTime.of(17, 0),
                    createdAt = now,
                    createdBy = employee.evakaUserId,
                ),
            )
        }

        val response = getAttendanceReservations()
        assertEquals(daycare.name, response.unit)

        assertEquals(
            setOf(child1.id, child4.id, child5.id, child6.id),
            response.children.map { it.id }.toSet(),
        )
        response.children
            .first { it.id == child1.id }
            .also { child1 ->
                assertEquals(
                    listOf(
                        ChildServiceNeedInfo(
                            childId = child1.id,
                            optionId = snDaycareContractDays15.id,
                            hasContractDays = true,
                            daycareHoursPerMonth = null,
                            optionNameFi = snDaycareContractDays15.nameFi,
                            optionNameSv = snDaycareContractDays15.nameSv,
                            validDuring = FiniteDateRange(mon, thu),
                            shiftCare = ShiftCareType.NONE,
                            partWeek = false,
                        ),
                        ChildServiceNeedInfo(
                            childId = child1.id,
                            optionId = snDaycareFullDay35.id,
                            hasContractDays = false,
                            daycareHoursPerMonth = null,
                            optionNameFi = snDaycareFullDay35.nameFi,
                            optionNameSv = snDaycareFullDay35.nameSv,
                            validDuring = FiniteDateRange(fri, fri),
                            shiftCare = ShiftCareType.NONE,
                            partWeek = false,
                        ),
                    ),
                    child1.serviceNeeds,
                )
            }
        response.children
            .first { it.id == child4.id }
            .also { child4 -> assertEquals(emptyList(), child4.serviceNeeds) }
        response.children
            .first { it.id == child5.id }
            .also { child5 ->
                assertEquals(
                    listOf(
                        ChildServiceNeedInfo(
                            childId = child5.id,
                            optionId = snDaycareContractDays15.id,
                            hasContractDays = true,
                            daycareHoursPerMonth = null,
                            optionNameFi = snDaycareContractDays15.nameFi,
                            optionNameSv = snDaycareContractDays15.nameSv,
                            validDuring = monFri,
                            shiftCare = ShiftCareType.NONE,
                            partWeek = false,
                        ),
                    ),
                    child5.serviceNeeds,
                )
            }
        response.children
            .first { it.id == child6.id }
            .also { child6 -> assertEquals(emptyList(), child6.serviceNeeds) }

        assertEquals(
            listOf(
                UnitAttendanceReservations.ReservationGroup(testGroup1.id, testGroup1.name),
                UnitAttendanceReservations.ReservationGroup(testGroup2.id, testGroup2.name),
            ),
            response.groups,
        )

        assertEquals(5, response.days.size)
        assertTrue(
            response.days.all {
                it.dateInfo ==
                    UnitAttendanceReservations.UnitDateInfo(
                        normalOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                        shiftCareOperatingTimes =
                            TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                        shiftCareOpenOnHoliday = false,
                        isHoliday = false,
                        isInHolidayPeriod = false,
                    )
            },
        )

        response.days
            .first { it.date == mon }
            .children
            .also { monChildren ->
                assertEquals(
                    listOf(
                        UnitAttendanceReservations.ChildRecordOfDay(
                            childId = child1.id,
                            reservations =
                                listOf(
                                    ReservationResponse.Times(
                                        TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                                        true,
                                        now,
                                        employee.evakaUser,
                                    ),
                                ),
                            attendances =
                                listOf(
                                    attendanceTimes(
                                        childId = child1.id,
                                        date = mon, // TODO not sure
                                        interval =
                                            TimeInterval(
                                                start = LocalTime.of(8, 15),
                                                end = LocalTime.of(16, 5),
                                            ),
                                        modifiedAt = now,
                                        modifiedBy = employee.evakaUser,
                                    ),
                                ),
                            absenceBillable = null,
                            absenceNonbillable = null,
                            possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                            shiftCare = ShiftCareType.NONE,
                            dailyServiceTimes = null,
                            groupId = testGroup1.id,
                            backupGroupId = null,
                            inOtherUnit = false,
                            scheduleType = ScheduleType.RESERVATION_REQUIRED,
                            occupancy = BigDecimal("1.00"),
                        ),
                    ),
                    monChildren,
                )
            }

        response.days
            .first { it.date == tue }
            .children
            .also { tueChildren ->
                assertEquals(
                    listOf(
                        UnitAttendanceReservations.ChildRecordOfDay(
                            childId = child1.id,
                            reservations = emptyList(),
                            attendances = emptyList(),
                            absenceBillable =
                                AbsenceTypeResponse(
                                    AbsenceType.OTHER_ABSENCE,
                                    true,
                                    employee.evakaUser.name,
                                    now,
                                ),
                            absenceNonbillable = null,
                            possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                            shiftCare = ShiftCareType.NONE,
                            dailyServiceTimes = null,
                            groupId = testGroup1.id,
                            backupGroupId = null,
                            inOtherUnit = false,
                            scheduleType = ScheduleType.RESERVATION_REQUIRED,
                            occupancy = BigDecimal("1.00"),
                        ),
                    ),
                    tueChildren,
                )
            }

        response.days
            .first { it.date == wed }
            .children
            .also { wedChildren ->
                assertEquals(3, wedChildren.size)
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child1.id,
                        reservations =
                            listOf(ReservationResponse.NoTimes(true, now, employee.evakaUser)),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = ShiftCareType.NONE,
                        dailyServiceTimes = null,
                        groupId = testGroup1.id,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.00"),
                    ),
                    wedChildren.first { it.childId == child1.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child4.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = null,
                        dailyServiceTimes = null,
                        groupId = null,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.75"),
                    ),
                    wedChildren.first { it.childId == child4.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child6.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = null,
                        dailyServiceTimes = null,
                        groupId = testGroup1.id,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.75"),
                    ),
                    wedChildren.first { it.childId == child6.id },
                )
            }

        response.days
            .first { it.date == thu }
            .children
            .also { thuChildren ->
                assertEquals(3, thuChildren.size)
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child1.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = ShiftCareType.NONE,
                        dailyServiceTimes = null,
                        groupId = testGroup1.id,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.00"),
                    ),
                    thuChildren.first { it.childId == child1.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child4.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = null,
                        dailyServiceTimes = null,
                        groupId = null,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.75"),
                    ),
                    thuChildren.first { it.childId == child4.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child6.id,
                        reservations =
                            listOf(
                                ReservationResponse.Times(
                                    TimeRange(LocalTime.of(9, 0), LocalTime.of(15, 0)),
                                    true,
                                    now,
                                    employee.evakaUser,
                                ),
                            ),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = null,
                        dailyServiceTimes = null,
                        groupId = testGroup1.id,
                        backupGroupId = testGroup2.id,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.75"),
                    ),
                    thuChildren.first { it.childId == child6.id },
                )
            }

        response.days
            .first { it.date == fri }
            .children
            .also { friChildren ->
                assertEquals(3, friChildren.size)
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child1.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = ShiftCareType.NONE,
                        dailyServiceTimes = null,
                        groupId = testGroup2.id,
                        backupGroupId = null,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.00"),
                    ),
                    friChildren.first { it.childId == child1.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child5.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.NONBILLABLE),
                        shiftCare = ShiftCareType.NONE,
                        dailyServiceTimes =
                            DailyServiceTimesValue.RegularTimes(
                                validityPeriod = monFri.asDateRange(),
                                regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                            ),
                        groupId = null,
                        backupGroupId = testGroup2.id,
                        inOtherUnit = false,
                        scheduleType = ScheduleType.FIXED_SCHEDULE,
                        occupancy = BigDecimal("1.75"),
                    ),
                    friChildren.first { it.childId == child5.id },
                )
                assertEquals(
                    UnitAttendanceReservations.ChildRecordOfDay(
                        childId = child6.id,
                        reservations = emptyList(),
                        attendances = emptyList(),
                        absenceBillable = null,
                        absenceNonbillable = null,
                        possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                        shiftCare = null,
                        dailyServiceTimes = null,
                        groupId = testGroup1.id,
                        backupGroupId = null,
                        inOtherUnit = true,
                        scheduleType = ScheduleType.RESERVATION_REQUIRED,
                        occupancy = BigDecimal("1.75"),
                    ),
                    friChildren.first { it.childId == child6.id },
                )
            }
    }

    @Test
    fun `service needs include Swedish service need names`() {
        val option =
            snDaycareFullDay35.copy(
                id = ServiceNeedOptionId(UUID.randomUUID()),
                nameFi = "Kokopäiväinen, vähintään 35h",
                nameSv = "Heldag, minst 35h",
            )
        db.transaction { tx ->
            tx.insert(option)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        startDate = mon,
                        endDate = fri,
                    ),
                )
            tx.insert(
                DevServiceNeed(
                    placementId = placementId,
                    startDate = mon,
                    endDate = fri,
                    optionId = option.id,
                    confirmedBy = employee.evakaUserId,
                ),
            )
        }

        val serviceNeed = getAttendanceReservations().children.single().serviceNeeds.single()
        assertEquals("Kokopäiväinen, vähintään 35h", serviceNeed.optionNameFi)
        assertEquals("Heldag, minst 35h", serviceNeed.optionNameSv)
    }

    @Test
    fun `two reservations or attendances in the same day`() {
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            listOf(
                    DevReservation(
                        childId = child1.id,
                        date = mon,
                        startTime = LocalTime.of(19, 0),
                        endTime = LocalTime.of(23, 59),
                        createdAt = now,
                        createdBy = employee.evakaUserId,
                    ),
                    DevReservation(
                        childId = child1.id,
                        date = tue,
                        startTime = LocalTime.of(0, 0),
                        endTime = LocalTime.of(8, 0),
                        createdAt = now,
                        createdBy = employee.evakaUserId,
                    ),
                    DevReservation(
                        childId = child1.id,
                        date = tue,
                        startTime = LocalTime.of(17, 30),
                        endTime = LocalTime.of(23, 59),
                        createdAt = now,
                        createdBy = employee.evakaUserId,
                    ),
                    DevReservation(
                        childId = child1.id,
                        date = wed,
                        startTime = LocalTime.of(0, 0),
                        endTime = LocalTime.of(9, 30),
                        createdAt = now,
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }

            listOf(
                    Pair(
                        HelsinkiDateTime.of(mon, LocalTime.of(19, 10)),
                        HelsinkiDateTime.of(mon, LocalTime.of(23, 59)),
                    ),
                    Pair(
                        HelsinkiDateTime.of(tue, LocalTime.of(0, 0)),
                        HelsinkiDateTime.of(tue, LocalTime.of(10, 30)),
                    ),
                    Pair(HelsinkiDateTime.of(tue, LocalTime.of(17, 0)), null),
                )
                .forEach {
                    tx.insertTestChildAttendance(
                        childId = child1.id,
                        unitId = daycare.id,
                        arrived = it.first,
                        departed = it.second,
                        modifiedAt = now,
                        modifiedBy = employee.evakaUserId,
                    )
                }
        }

        val response = getAttendanceReservations()

        assertEquals(
            listOf(
                UnitAttendanceReservations.ChildRecordOfDay(
                    childId = child1.id,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(19, 0), LocalTime.of(23, 59)),
                                true,
                                now,
                                employee.evakaUser,
                            ),
                        ),
                    attendances =
                        listOf(
                            attendanceTimes(
                                    child1.id,
                                    mon,
                                    TimeInterval(LocalTime.of(19, 10), LocalTime.of(23, 59)),
                                    now,
                                    employee.evakaUser,
                                )
                                .copy(endDate = tue),
                        ),
                    absenceBillable = null,
                    absenceNonbillable = null,
                    possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                    shiftCare = null,
                    dailyServiceTimes = null,
                    groupId = null,
                    backupGroupId = null,
                    inOtherUnit = false,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    occupancy = BigDecimal("1.00"),
                ),
            ),
            response.days.first { it.date == mon }.children,
        )

        assertEquals(
            listOf(
                UnitAttendanceReservations.ChildRecordOfDay(
                    childId = child1.id,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(0, 0), LocalTime.of(8, 0)),
                                true,
                                now,
                                employee.evakaUser,
                            ),
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(17, 30), LocalTime.of(23, 59)),
                                true,
                                now,
                                employee.evakaUser,
                            ),
                        ),
                    attendances =
                        listOf(
                            attendanceTimes(
                                child1.id,
                                tue,
                                TimeInterval(LocalTime.of(0, 0), LocalTime.of(10, 30)),
                                now,
                                employee.evakaUser,
                            ),
                            attendanceTimes(
                                child1.id,
                                tue,
                                TimeInterval(LocalTime.of(17, 0), null),
                                now,
                                employee.evakaUser,
                            ),
                        ),
                    absenceBillable = null,
                    absenceNonbillable = null,
                    possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                    shiftCare = null,
                    dailyServiceTimes = null,
                    groupId = null,
                    backupGroupId = null,
                    inOtherUnit = false,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    occupancy = BigDecimal("1.00"),
                ),
            ),
            response.days.first { it.date == tue }.children,
        )

        assertEquals(
            listOf(
                UnitAttendanceReservations.ChildRecordOfDay(
                    childId = child1.id,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(0, 0), LocalTime.of(9, 30)),
                                true,
                                now,
                                employee.evakaUser,
                            ),
                        ),
                    attendances = emptyList(),
                    absenceBillable = null,
                    absenceNonbillable = null,
                    possibleAbsenceCategories = setOf(AbsenceCategory.BILLABLE),
                    shiftCare = null,
                    dailyServiceTimes = null,
                    groupId = null,
                    backupGroupId = null,
                    inOtherUnit = false,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    occupancy = BigDecimal("1.00"),
                ),
            ),
            response.days.first { it.date == wed }.children,
        )
    }

    @Test
    fun `operational days for holiday period with upcoming deadline`() {
        db.transaction { tx -> tx.insertHolidayPeriod(monFri, mon, mon) }

        val result = getAttendanceReservations()
        assertEquals(5, result.days.size)
        result.days.forEach { day ->
            assertEquals(
                UnitAttendanceReservations.UnitDateInfo(
                    normalOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                    shiftCareOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                    shiftCareOpenOnHoliday = false,
                    isHoliday = false,
                    isInHolidayPeriod = true,
                ),
                day.dateInfo,
            )
        }
    }

    @Test
    fun `operational days for holiday period with past deadline`() {
        db.transaction { tx -> tx.insertHolidayPeriod(monFri, mon, mon) }

        val result =
            getAttendanceReservations(
                clock = MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(10, 0))),
            )
        assertEquals(5, result.days.size)
        result.days.forEach { day ->
            assertEquals(
                UnitAttendanceReservations.UnitDateInfo(
                    normalOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                    shiftCareOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                    shiftCareOpenOnHoliday = false,
                    isHoliday = false,
                    isInHolidayPeriod = true,
                ),
                day.dateInfo,
            )
        }
    }

    @Test
    fun `operational day for holiday`() {
        val easterMonday = LocalDate.of(2021, 4, 5)
        val result =
            getAttendanceReservations(
                clock = MockEvakaClock(HelsinkiDateTime.of(easterMonday, LocalTime.of(12, 0))),
                range = FiniteDateRange(easterMonday, easterMonday.plusDays(4)),
            )
        assertEquals(
            UnitAttendanceReservations.UnitDateInfo(
                normalOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                shiftCareOperatingTimes = TimeRange(LocalTime.of(0, 0), LocalTime.of(23, 59)),
                shiftCareOpenOnHoliday = false,
                isHoliday = true,
                isInHolidayPeriod = false,
            ),
            result.days.first().dateInfo,
        )
    }

    @Test
    fun `get confirmed range reservations returns correct data`() {
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = tue,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(11, 0),
                    createdBy = employee.evakaUserId,
                    createdAt = clock.now(),
                ),
            )
            tx.insert(
                DevAbsence(
                    childId = child1.id,
                    date = tue,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
            tx.insert(DevMobileDevice(unitId = daycare.id))
        }
        val reservations =
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        assertEquals(
            listOf(
                ConfirmedRangeDate(
                    date = tue,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                                true,
                                modifiedBy = employee.evakaUser,
                                modifiedAt = clock.now(),
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = wed,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations = emptyList(),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = thu,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations = emptyList(),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = fri,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations = emptyList(),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
            ),
            reservations,
        )
    }

    @Test
    fun `citizen-marked absence includes the citizen's name`() {
        db.transaction { tx ->
            tx.insert(adult, DevPersonType.ADULT)
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insert(
                DevAbsence(
                    childId = child1.id,
                    date = tue,
                    absenceType = AbsenceType.SICKLEAVE,
                    modifiedAt = now,
                    modifiedBy = adult.evakaUserId(),
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
        }

        val child =
            getAttendanceReservations()
                .days
                .first { it.date == tue }
                .children
                .single { it.childId == child1.id }
        assertEquals(
            AbsenceTypeResponse(
                absenceType = AbsenceType.SICKLEAVE,
                staffCreated = false,
                modifiedByName = adult.evakaUser().name,
                modifiedAt = now,
            ),
            child.absenceBillable,
        )
    }

    @Test
    fun `set confirmed range reservation does not update any fields when form values remain the same`() {
        val initialCreatedAt = clock.now()
        val mobileDevice = DevMobileDevice(unitId = daycare.id)
        val mobileDeviceEvakaUser = mobileDevice.evakaUser
        val parent = adult
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(adult, DevPersonType.ADULT)
            tx.insertGuardian(parent.id, child1.id)
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = wed,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(11, 0),
                    createdBy = parent.evakaUserId(),
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = thu,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(mobileDevice)
        }

        clock.tick(Duration.ofDays(1))

        attendanceReservationController.setConfirmedRangeReservations(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            child1.id,
            listOf(
                ConfirmedRangeDateUpdate(
                    date = wed,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0))),
                        ),
                    absenceType = null,
                ),
                ConfirmedRangeDateUpdate(
                    date = thu,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))),
                        ),
                    absenceType = null,
                ),
            ),
        )

        val reservations =
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        assertEquals(
            listOf(
                ConfirmedRangeDate(
                    date = wed,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                                false,
                                modifiedBy = parent.evakaUser(),
                                modifiedAt = initialCreatedAt,
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = thu,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                                true,
                                modifiedBy = employee.evakaUser,
                                modifiedAt = initialCreatedAt,
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = fri,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations = emptyList(),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
            ),
            reservations,
        )
    }

    @Test
    fun `set confirmed range reservation updates new reservations and leaves previous as they were`() {
        val initialCreatedAt = clock.now()
        val mobileDevice = DevMobileDevice(unitId = daycare.id)
        val mobileDeviceEvakaUser = mobileDevice.evakaUser
        val parent = adult
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(adult, DevPersonType.ADULT)
            tx.insertGuardian(parent.id, child1.id)
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = wed,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(11, 0),
                    createdBy = parent.evakaUserId(),
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = thu,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(mobileDevice)
        }

        clock.tick(Duration.ofDays(1))

        attendanceReservationController.setConfirmedRangeReservations(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            child1.id,
            listOf(
                ConfirmedRangeDateUpdate(
                    date = wed,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0))),
                        ),
                    absenceType = null,
                ),
                ConfirmedRangeDateUpdate(
                    date = thu,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))),
                        ),
                    absenceType = null,
                ),
                ConfirmedRangeDateUpdate(
                    date = fri,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(10, 0), LocalTime.of(14, 0))),
                        ),
                    absenceType = null,
                ),
            ),
        )

        val reservations =
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        assertEquals(
            listOf(
                ConfirmedRangeDate(
                    date = wed,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                                false,
                                modifiedBy = parent.evakaUser(),
                                modifiedAt = initialCreatedAt,
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = thu,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                                true,
                                modifiedBy = employee.evakaUser,
                                modifiedAt = initialCreatedAt,
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = fri,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(10, 0), LocalTime.of(14, 0)),
                                true,
                                modifiedBy = mobileDeviceEvakaUser,
                                modifiedAt = clock.now(),
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
            ),
            reservations,
        )
    }

    @Test
    fun `set confirmed range reservation updates all reservations on a day that is modified`() {
        val initialCreatedAt = clock.now()
        val mobileDevice = DevMobileDevice(unitId = daycare.id)
        val mobileDeviceEvakaUser = mobileDevice.evakaUser
        val parent = adult
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(adult, DevPersonType.ADULT)
            tx.insertGuardian(parent.id, child1.id)
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = wed,
                    startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(11, 0),
                    createdBy = parent.evakaUserId(),
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child1.id,
                    date = thu,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(12, 0),
                    createdBy = employee.evakaUserId,
                    createdAt = initialCreatedAt,
                ),
            )
            tx.insert(mobileDevice)
        }

        clock.tick(Duration.ofDays(1))

        attendanceReservationController.setConfirmedRangeReservations(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            child1.id,
            listOf(
                ConfirmedRangeDateUpdate(
                    date = wed,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0))),
                        ),
                    absenceType = null,
                ),
                ConfirmedRangeDateUpdate(
                    date = thu,
                    reservations =
                        listOf(
                            Reservation.Times(TimeRange(LocalTime.of(8, 0), LocalTime.of(12, 0))),
                            Reservation.Times(TimeRange(LocalTime.of(13, 0), LocalTime.of(16, 0))),
                        ),
                    absenceType = null,
                ),
            ),
        )

        val reservations =
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        assertEquals(
            listOf(
                ConfirmedRangeDate(
                    date = wed,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                                false,
                                modifiedBy = parent.evakaUser(),
                                modifiedAt = initialCreatedAt,
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = thu,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations =
                        listOf(
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(8, 0), LocalTime.of(12, 0)),
                                true,
                                modifiedBy = mobileDeviceEvakaUser,
                                modifiedAt = clock.now(),
                            ),
                            ReservationResponse.Times(
                                TimeRange(LocalTime.of(13, 0), LocalTime.of(16, 0)),
                                true,
                                modifiedBy = mobileDeviceEvakaUser,
                                modifiedAt = clock.now(),
                            ),
                        ),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
                ConfirmedRangeDate(
                    date = fri,
                    scheduleType = ScheduleType.RESERVATION_REQUIRED,
                    reservations = emptyList(),
                    absenceType = null,
                    dailyServiceTimes = null,
                ),
            ),
            reservations,
        )
    }

    @Test
    fun `set confirmed range reservation accepts NO_TIMES reservation on a holiday period day`() {
        val mobileDevice = DevMobileDevice(unitId = daycare.id)
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(
                DevHolidayPeriod(
                    period = FiniteDateRange(wed, thu),
                    reservationsOpenOn = mon,
                    reservationDeadline = mon,
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(mobileDevice)
        }

        attendanceReservationController.setConfirmedRangeReservations(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            child1.id,
            listOf(
                ConfirmedRangeDateUpdate(
                    date = wed,
                    reservations = listOf(Reservation.NoTimes),
                    absenceType = null,
                ),
            ),
        )

        val reservations =
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        assertEquals(
            listOf(
                ReservationResponse.NoTimes(
                    staffCreated = true,
                    modifiedBy = mobileDevice.evakaUser,
                    modifiedAt = clock.now(),
                ),
            ),
            reservations.single { it.date == wed }.reservations,
        )
    }

    @Test
    fun `set confirmed range reservation rejects invalid NO_TIMES reservations`() {
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(
                DevHolidayPeriod(
                    period = FiniteDateRange(wed, thu),
                    reservationsOpenOn = mon,
                    reservationDeadline = mon,
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                    type = PlacementType.PRESCHOOL_DAYCARE,
                ),
            )
            tx.insert(DevMobileDevice(unitId = daycare.id))
        }
        val user = AuthenticatedUser.MobileDevice(id = mobileDeviceId)

        // NO_TIMES mixed with a timed reservation on a holiday period day
        assertThrows<BadRequest> {
            attendanceReservationController.setConfirmedRangeReservations(
                dbInstance(),
                user,
                clock,
                child1.id,
                listOf(
                    ConfirmedRangeDateUpdate(
                        date = wed,
                        reservations =
                            listOf(
                                Reservation.NoTimes,
                                Reservation.Times(
                                    TimeRange(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                                ),
                            ),
                        absenceType = null,
                    ),
                ),
            )
        }

        // NO_TIMES outside holiday periods
        assertThrows<BadRequest> {
            attendanceReservationController.setConfirmedRangeReservations(
                dbInstance(),
                user,
                clock,
                child1.id,
                listOf(
                    ConfirmedRangeDateUpdate(
                        date = fri,
                        reservations = listOf(Reservation.NoTimes),
                        absenceType = null,
                    ),
                ),
            )
        }
    }

    @Test
    fun `post child date presence - not-yet-reservable holiday period keeps the existing markings when something new is sent`() {
        val reservation =
            DevReservation(
                childId = child1.id,
                date = thu,
                startTime = LocalTime.of(9, 0),
                endTime = LocalTime.of(17, 0),
                createdBy = employee.evakaUserId,
            )
        val eveningReservation =
            reservation.copy(
                id = AttendanceReservationId(UUID.randomUUID()),
                startTime = LocalTime.of(18, 0),
                endTime = LocalTime.of(19, 0),
            )
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    type = PlacementType.PRESCHOOL_DAYCARE,
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insert(
                DevHolidayPeriod(
                    period = FiniteDateRange(thu, thu),
                    reservationsOpenOn = tue,
                    reservationDeadline = tue,
                ),
            )
            tx.insert(reservation)
            tx.insert(eveningReservation)
            tx.insert(
                DevAbsence(
                    childId = child1.id,
                    date = thu,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
        }
        val reservationIds = {
            db.read { tx ->
                tx.createQuery {
                        sql(
                            "SELECT id FROM attendance_reservation WHERE child_id = ${bind(child1.id)}",
                        )
                    }
                    .toSet<AttendanceReservationId>()
            }
        }
        val absences = {
            db.read { tx ->
                tx.getAbsencesOfChildByRange(child1.id, DateRange(thu, thu)).map {
                    it.category to it.absenceType
                }
            }
        }

        // Both reservations are removed and an absence is added in the other category
        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            clock,
            ChildDatePresence(
                date = thu,
                childId = child1.id,
                unitId = daycare.id,
                reservations = emptyList(),
                attendances = emptyList(),
                absenceBillable = AbsenceType.OTHER_ABSENCE,
                absenceNonbillable = AbsenceType.OTHER_ABSENCE,
            ),
        )

        assertEquals(setOf(reservation.id, eveningReservation.id), reservationIds())
        assertEquals(listOf(AbsenceCategory.BILLABLE to AbsenceType.OTHER_ABSENCE), absences())

        // The absence is removed and one reservation is changed
        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            clock,
            ChildDatePresence(
                date = thu,
                childId = child1.id,
                unitId = daycare.id,
                reservations =
                    listOf(Reservation.Times(TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)))),
                attendances = emptyList(),
                absenceBillable = null,
                absenceNonbillable = null,
            ),
        )

        assertEquals(setOf(reservation.id, eveningReservation.id), reservationIds())
        assertEquals(listOf(AbsenceCategory.BILLABLE to AbsenceType.OTHER_ABSENCE), absences())

        // Removing a reservation without adding anything is still allowed
        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            clock,
            ChildDatePresence(
                date = thu,
                childId = child1.id,
                unitId = daycare.id,
                reservations =
                    listOf(Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(17, 0)))),
                attendances = emptyList(),
                absenceBillable = AbsenceType.OTHER_ABSENCE,
                absenceNonbillable = null,
            ),
        )

        assertEquals(setOf(reservation.id), reservationIds())
        assertEquals(listOf(AbsenceCategory.BILLABLE to AbsenceType.OTHER_ABSENCE), absences())
    }

    @Test
    fun `post child date presence - insert, update and delete reservation, attendance and absence`() {
        val testNow = HelsinkiDateTime.of(wed, LocalTime.of(18, 0))
        val testClock = MockEvakaClock(testNow)

        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    type = PlacementType.PRESCHOOL_DAYCARE,
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
        }

        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            testClock,
            ChildDatePresence(
                date = testClock.today(),
                childId = child1.id,
                unitId = daycare.id,
                reservations =
                    listOf(
                        Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(17, 0))),
                        Reservation.Times(TimeRange(LocalTime.of(22, 0), LocalTime.of(23, 59))),
                    ),
                attendances =
                    listOf(
                        ChildAttendanceUpsert(
                            id = null,
                            TimeInterval(start = LocalTime.of(12, 30), null),
                        ),
                    ),
                absenceBillable = AbsenceType.OTHER_ABSENCE,
                absenceNonbillable = AbsenceType.OTHER_ABSENCE,
            ),
        )

        assertEquals(
            UnitAttendanceReservations.ChildRecordOfDay(
                childId = child1.id,
                reservations =
                    listOf(
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(9, 0), LocalTime.of(17, 0)),
                            true,
                            testNow,
                            employee.evakaUser,
                        ),
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(22, 0), LocalTime.of(23, 59)),
                            true,
                            testNow,
                            employee.evakaUser,
                        ),
                    ),
                attendances =
                    listOf(
                        attendanceTimes(
                            child1.id,
                            wed,
                            TimeInterval(start = LocalTime.of(12, 30), end = null),
                            testNow,
                            employee.evakaUser,
                        ),
                    ),
                absenceBillable =
                    AbsenceTypeResponse(
                        AbsenceType.OTHER_ABSENCE,
                        true,
                        employee.evakaUser.name,
                        testNow,
                    ),
                absenceNonbillable =
                    AbsenceTypeResponse(
                        AbsenceType.OTHER_ABSENCE,
                        true,
                        employee.evakaUser.name,
                        testNow,
                    ),
                possibleAbsenceCategories =
                    setOf(AbsenceCategory.NONBILLABLE, AbsenceCategory.BILLABLE),
                shiftCare = null,
                dailyServiceTimes = null,
                groupId = null,
                backupGroupId = null,
                inOtherUnit = false,
                scheduleType = ScheduleType.RESERVATION_REQUIRED,
                occupancy = BigDecimal("1.00"),
            ),
            getAttendanceReservations(testClock).days[2].children.first(),
        )

        val attendanceId =
            getAttendanceReservations(testClock).days[2].children.first().attendances.single().id

        // updating as a different user

        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee2.id, setOf(UserRole.STAFF)),
            testClock,
            ChildDatePresence(
                date = testClock.today(),
                childId = child1.id,
                unitId = daycare.id,
                reservations =
                    listOf(
                        Reservation.Times(TimeRange(LocalTime.of(9, 0), LocalTime.of(17, 0))),
                        Reservation.Times(TimeRange(LocalTime.of(21, 30), LocalTime.of(23, 59))),
                    ),
                attendances =
                    listOf(
                        ChildAttendanceUpsert(
                            attendanceId,
                            TimeInterval(start = LocalTime.of(12, 30), LocalTime.of(17, 0)),
                        ),
                    ),
                absenceBillable = AbsenceType.FORCE_MAJEURE,
                absenceNonbillable = AbsenceType.OTHER_ABSENCE,
            ),
        )

        assertEquals(
            UnitAttendanceReservations.ChildRecordOfDay(
                childId = child1.id,
                reservations =
                    listOf(
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(9, 0), LocalTime.of(17, 0)),
                            true,
                            testNow,
                            employee.evakaUser,
                        ),
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(21, 30), LocalTime.of(23, 59)),
                            true,
                            testNow,
                            employee2.evakaUser,
                        ),
                    ),
                attendances =
                    listOf(
                        attendanceTimes(
                                child1.id,
                                wed,
                                TimeInterval(
                                    start = LocalTime.of(12, 30),
                                    end = LocalTime.of(17, 0),
                                ),
                                testNow,
                                employee2.evakaUser,
                            )
                            .copy(
                                arrivedAddedBy = employee.evakaUser,
                                arrivedModifiedBy = employee.evakaUser,
                            ),
                    ),
                absenceBillable =
                    AbsenceTypeResponse(
                        AbsenceType.FORCE_MAJEURE,
                        true,
                        employee2.evakaUser.name,
                        testNow,
                    ),
                absenceNonbillable =
                    AbsenceTypeResponse(
                        AbsenceType.OTHER_ABSENCE,
                        true,
                        employee.evakaUser.name,
                        testNow,
                    ),
                possibleAbsenceCategories =
                    setOf(AbsenceCategory.NONBILLABLE, AbsenceCategory.BILLABLE),
                shiftCare = null,
                dailyServiceTimes = null,
                groupId = null,
                backupGroupId = null,
                inOtherUnit = false,
                scheduleType = ScheduleType.RESERVATION_REQUIRED,
                occupancy = BigDecimal("1.00"),
            ),
            getAttendanceReservations(testClock).days[2].children.first(),
        )
        db.read { tx ->
            val reservationCreators =
                tx.createQuery { sql("SELECT created_by FROM attendance_reservation") }
                    .toSet<EmployeeId>()
            val absenceCreators =
                tx.createQuery { sql("SELECT modified_by FROM absence") }.toSet<EmployeeId>()
            // original should be preserved when unchanged
            assertEquals(setOf(employee.id, employee2.id), reservationCreators)
            assertEquals(setOf(employee.id, employee2.id), absenceCreators)
        }

        // deleting

        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            testClock,
            ChildDatePresence(
                date = testClock.today(),
                childId = child1.id,
                unitId = daycare.id,
                reservations = emptyList(),
                attendances = emptyList(),
                absenceBillable = null,
                absenceNonbillable = null,
            ),
        )

        assertEquals(
            UnitAttendanceReservations.ChildRecordOfDay(
                childId = child1.id,
                reservations = emptyList(),
                attendances = emptyList(),
                absenceBillable = null,
                absenceNonbillable = null,
                possibleAbsenceCategories =
                    setOf(AbsenceCategory.NONBILLABLE, AbsenceCategory.BILLABLE),
                shiftCare = null,
                dailyServiceTimes = null,
                groupId = null,
                backupGroupId = null,
                inOtherUnit = false,
                scheduleType = ScheduleType.RESERVATION_REQUIRED,
                occupancy = BigDecimal("1.00"),
            ),
            getAttendanceReservations(testClock).days[2].children.first(),
        )
    }

    @Test
    fun `post child date presence - editing one time keeps the metadata of the other`() {
        val firstSave = HelsinkiDateTime.of(tue, LocalTime.of(18, 0))
        val edit = HelsinkiDateTime.of(wed, LocalTime.of(9, 0))
        val unchangedSave = HelsinkiDateTime.of(thu, LocalTime.of(9, 0))
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
        }
        postChildAttendances(
            employee,
            MockEvakaClock(firstSave),
            tue,
            listOf(
                ChildAttendanceUpsert(null, TimeInterval(LocalTime.of(8, 0), LocalTime.of(16, 0))),
            ),
        )
        val id = getChildAttendances(tue).single().id
        val editedAttendance =
            listOf(
                ChildAttendanceUpsert(id, TimeInterval(LocalTime.of(7, 45), LocalTime.of(16, 0))),
            )
        postChildAttendances(employee2, MockEvakaClock(edit), tue, editedAttendance)
        val expected =
            listOf(
                attendanceTimes(
                        child1.id,
                        tue,
                        TimeInterval(LocalTime.of(7, 45), LocalTime.of(16, 0)),
                        firstSave,
                        employee.evakaUser,
                    )
                    .copy(
                        modifiedAt = edit,
                        modifiedBy = employee2.evakaUser,
                        arrivedModifiedAt = edit,
                        arrivedModifiedBy = employee2.evakaUser,
                    ),
            )
        assertEquals(expected, getChildAttendances(tue))

        // saving again without changes writes nothing
        val row = getChildAttendanceRow(id)
        postChildAttendances(employee, MockEvakaClock(unchangedSave), tue, editedAttendance)
        assertEquals(expected, getChildAttendances(tue))
        assertEquals(row, getChildAttendanceRow(id))
    }

    @Test
    fun `post child date presence - the first departure of an attendance from before the metadata sets added`() {
        val departureSave = HelsinkiDateTime.of(wed, LocalTime.of(9, 0))
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
        }
        // an attendance without a departure, as saved before the metadata existed
        postChildAttendances(
            employee,
            MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(8, 0))),
            tue,
            listOf(ChildAttendanceUpsert(null, TimeInterval(LocalTime.of(8, 0), null))),
        )
        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE child_attendance SET arrived_added_at = NULL, arrived_added_by = NULL, arrived_modified_at = NULL, arrived_modified_by = NULL",
                )
            }
        }

        // another user adds the departure
        postChildAttendances(
            employee2,
            MockEvakaClock(departureSave),
            tue,
            listOf(
                ChildAttendanceUpsert(
                    getChildAttendances(tue).single().id,
                    TimeInterval(LocalTime.of(8, 0), LocalTime.of(16, 0)),
                ),
            ),
        )

        val attendance = getChildAttendances(tue).single()
        assertEquals(
            listOf(departureSave, employee2.evakaUser, departureSave, employee2.evakaUser),
            listOf(
                attendance.departedAddedAt,
                attendance.departedAddedBy,
                attendance.departedModifiedAt,
                attendance.departedModifiedBy,
            ),
        )
    }

    @Test
    fun `post child date presence - a departure entered again after removal is added anew`() {
        val reEntry = HelsinkiDateTime.of(wed, LocalTime.of(9, 0))
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
        }
        postChildAttendances(
            employee,
            MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(16, 0))),
            tue,
            listOf(
                ChildAttendanceUpsert(null, TimeInterval(LocalTime.of(8, 0), LocalTime.of(16, 0))),
            ),
        )
        val id = getChildAttendances(tue).single().id
        postChildAttendances(
            employee,
            MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(17, 0))),
            tue,
            listOf(ChildAttendanceUpsert(id, TimeInterval(LocalTime.of(8, 0), null))),
        )

        postChildAttendances(
            employee2,
            MockEvakaClock(reEntry),
            tue,
            listOf(
                ChildAttendanceUpsert(id, TimeInterval(LocalTime.of(8, 0), LocalTime.of(16, 0))),
            ),
        )

        val attendance = getChildAttendances(tue).single()
        assertEquals(
            listOf(reEntry, employee2.evakaUser),
            listOf(attendance.departedAddedAt, attendance.departedAddedBy),
        )
    }

    @Test
    fun `post child date presence - adjacent attendances can be shifted and swapped in one save`() {
        val testClock = MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(18, 0)))
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
        }
        // two attendances where the second starts when the first ends
        postChildAttendances(
            employee,
            testClock,
            tue,
            listOf(
                ChildAttendanceUpsert(null, TimeInterval(LocalTime.of(8, 0), LocalTime.of(10, 0))),
                ChildAttendanceUpsert(null, TimeInterval(LocalTime.of(10, 0), LocalTime.of(12, 0))),
            ),
        )
        val ids = getChildAttendances(tue).map { it.id }

        // shift both attendances an hour later
        postChildAttendances(
            employee,
            testClock,
            tue,
            listOf(
                ChildAttendanceUpsert(
                    ids[0],
                    TimeInterval(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                ),
                ChildAttendanceUpsert(
                    ids[1],
                    TimeInterval(LocalTime.of(11, 0), LocalTime.of(13, 0)),
                ),
            ),
        )

        assertEquals(
            listOf(
                ids[0] to TimeInterval(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                ids[1] to TimeInterval(LocalTime.of(11, 0), LocalTime.of(13, 0)),
            ),
            getChildAttendances(tue).map { it.id to it.interval },
        )

        // swap the times of the two attendances
        postChildAttendances(
            employee,
            testClock,
            tue,
            listOf(
                ChildAttendanceUpsert(
                    ids[1],
                    TimeInterval(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                ),
                ChildAttendanceUpsert(
                    ids[0],
                    TimeInterval(LocalTime.of(11, 0), LocalTime.of(13, 0)),
                ),
            ),
        )

        assertEquals(
            listOf(
                ids[1] to TimeInterval(LocalTime.of(9, 0), LocalTime.of(11, 0)),
                ids[0] to TimeInterval(LocalTime.of(11, 0), LocalTime.of(13, 0)),
            ),
            getChildAttendances(tue).map { it.id to it.interval },
        )
    }

    @Test
    fun `post child date presence - an attendance id of another child is rejected`() {
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insertTestChildAttendance(
                childId = child2.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(tue, LocalTime.of(8, 0)),
                departed = HelsinkiDateTime.of(tue, LocalTime.of(16, 0)),
            )
        }
        val otherChildAttendanceId = db.read { tx ->
            tx.createQuery {
                    sql("SELECT id FROM child_attendance WHERE child_id = ${bind(child2.id)}")
                }
                .exactlyOne<ChildAttendanceId>()
        }

        assertThrows<BadRequest> {
            postChildAttendances(
                employee,
                MockEvakaClock(HelsinkiDateTime.of(tue, LocalTime.of(18, 0))),
                tue,
                listOf(
                    ChildAttendanceUpsert(
                        otherChildAttendanceId,
                        TimeInterval(LocalTime.of(9, 0), LocalTime.of(16, 0)),
                    ),
                ),
            )
        }
    }

    @Test
    fun `attendance end date follows overnight rows past the requested range`() {
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(mon, LocalTime.of(8, 0)),
                departed = HelsinkiDateTime.of(mon, LocalTime.of(16, 0)),
            )
            // no row starting at 00:00 on thursday, so the chain ends on wednesday
            tx.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(wed, LocalTime.of(20, 0)),
                departed = HelsinkiDateTime.of(wed, LocalTime.of(23, 59)),
            )
            tx.insertTestChildAttendance(
                childId = child1.id,
                unitId = daycare.id,
                arrived = HelsinkiDateTime.of(fri, LocalTime.of(20, 0)),
                departed = HelsinkiDateTime.of(fri.plusDays(2), LocalTime.of(7, 0)),
            )
        }

        assertEquals(
            listOf(
                Triple(mon, LocalTime.of(8, 0), mon),
                Triple(wed, LocalTime.of(20, 0), wed),
                Triple(fri, LocalTime.of(20, 0), fri.plusDays(2)),
            ),
            getAttendanceReservations().days.flatMap { day ->
                day.children.flatMap { child ->
                    child.attendances.map { Triple(it.date, it.interval.start.inner, it.endDate) }
                }
            },
        )
    }

    @Test
    fun `get non-reservable reservations throws forbidden when child doesn't have placement`() {
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(DevMobileDevice(unitId = daycare.id))
        }
        assertThrows<Forbidden> {
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        }
    }

    @Test
    fun `get non-reservable reservations throws forbidden when child has placement to other unit`() {
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare2.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insert(DevMobileDevice(unitId = daycare.id))
        }
        assertThrows<Forbidden> {
            attendanceReservationController.getConfirmedRangeData(
                dbInstance(),
                AuthenticatedUser.MobileDevice(id = mobileDeviceId),
                clock,
                child1.id,
            )
        }
    }

    @Test
    fun `set non-reservable reservations updates correct data`() {
        val mobileDeviceId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child1.id,
                    unitId = daycare.id,
                    startDate = mon,
                    endDate = fri,
                ),
            )
            tx.insert(DevMobileDevice(unitId = daycare.id))
        }
        attendanceReservationController.setConfirmedRangeReservations(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            child1.id,
            listOf(
                ConfirmedRangeDateUpdate(
                    clock.today().plusDays(1),
                    reservations = emptyList(),
                    absenceType = null,
                ),
            ),
        )
    }

    @Test
    fun `daily confirmed reservation stats for unit`() {
        val baseMon = LocalDate.of(2021, 12, 27)
        val baseTue = baseMon.plusDays(1)
        val baseWed = baseMon.plusDays(2)
        val baseThu = baseMon.plusDays(3)
        val baseFri = baseMon.plusDays(4)
        insertConfirmedReservationTestData(baseMon = baseMon, preschoolTerm = preschoolTerm2021)
        val mobileDeviceId = insertMobileDevice(daycare.id)

        val expectation =
            listOf(
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = LocalDate.of(2021, 12, 22),
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 0,
                                groupId = null,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = LocalDate.of(2021, 12, 23),
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 0,
                                groupId = null,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = baseMon,
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal("1.0000"),
                                presentCount = 1,
                                absentCount = 0,
                                groupId = testGroup1.id,
                            ),
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 1,
                                groupId = testGroup2.id,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = baseTue,
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 1,
                                groupId = testGroup1.id,
                            ),
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 1,
                                groupId = testGroup2.id,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = baseWed,
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal.ZERO,
                                presentCount = 0,
                                absentCount = 1,
                                groupId = testGroup1.id,
                            ),
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal("0.5000"),
                                presentCount = 1,
                                absentCount = 0,
                                groupId = testGroup2.id,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = baseThu,
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal("1.5000"),
                                presentCount = 2,
                                absentCount = 0,
                                groupId = testGroup2.id,
                            ),
                        ),
                ),
                AttendanceReservationController.DayReservationStatisticsResult(
                    date = baseFri,
                    groupStatistics =
                        listOf(
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal("1.250"),
                                presentCount = 1,
                                absentCount = 0,
                                groupId = testGroup1.id,
                            ),
                            AttendanceReservationController.GroupReservationStatisticResult(
                                calculatedPresent = BigDecimal("0.5000"),
                                presentCount = 1,
                                absentCount = 0,
                                groupId = testGroup2.id,
                            ),
                        ),
                ),
            )

        val testClock =
            MockEvakaClock(HelsinkiDateTime.of(baseTue.minusWeeks(1), LocalTime.of(10, 0)))

        val result =
            getConfirmedDailyReservationStats(
                daycare.id,
                mobileDeviceId = mobileDeviceId,
                clock = testClock,
            )

        result.forEachIndexed { index, dayReservationStatisticsResult ->
            val expected = expectation[index]
            assertEquals(expected.date, dayReservationStatisticsResult.date)
            assertThat(dayReservationStatisticsResult.groupStatistics)
                .containsExactlyInAnyOrder(*expected.groupStatistics.toTypedArray())
        }
    }

    @Test
    fun `daily confirmed child reservation for unit`() {
        insertConfirmedReservationTestData()
        val mobileDeviceId = insertMobileDevice(daycare.id)

        val mondayResult =
            getConfirmedChildReservationsForDay(mon, daycare.id, mobileDeviceId = mobileDeviceId)

        val childMap =
            mapOf(
                Pair(
                    child1.id,
                    AttendanceReservationController.ReservationChildInfo(
                        id = child1.id,
                        firstName = child1.firstName,
                        lastName = child1.lastName,
                        preferredName = child1.preferredName,
                        dateOfBirth = child1.dateOfBirth,
                    ),
                ),
                Pair(
                    child2.id,
                    AttendanceReservationController.ReservationChildInfo(
                        id = child2.id,
                        firstName = child2.firstName,
                        lastName = child2.lastName,
                        preferredName = child2.preferredName,
                        dateOfBirth = child2.dateOfBirth,
                    ),
                ),
            )

        val child1Expectation =
            AttendanceReservationController.ChildReservationInfo(
                childId = child1.id,
                reservations =
                    listOf(
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(8, 0), LocalTime.of(12, 0)),
                            true,
                            now,
                            employee.evakaUser,
                        ),
                        ReservationResponse.Times(
                            TimeRange(LocalTime.of(13, 0), LocalTime.of(16, 0)),
                            true,
                            now,
                            employee.evakaUser,
                        ),
                    ),
                groupId = testGroup1.id,
                absent = false,
                backupPlacement = null,
                dailyServiceTimes = null,
                scheduleType = ScheduleType.RESERVATION_REQUIRED,
                isInHolidayPeriod = false,
            )

        val child2Expectation =
            child1Expectation.copy(
                childId = child2.id,
                groupId = testGroup2.id,
                scheduleType = ScheduleType.TERM_BREAK,
                reservations = listOf(),
            )

        val mondayExpectation =
            AttendanceReservationController.DailyChildReservationResult(
                children = childMap,
                childReservations = listOf(child1Expectation, child2Expectation),
            )

        val tuesdayResult =
            getConfirmedChildReservationsForDay(tue, daycare.id, mobileDeviceId = mobileDeviceId)

        val tuesdayExpectation =
            AttendanceReservationController.DailyChildReservationResult(
                children = childMap,
                childReservations =
                    listOf(
                        child1Expectation.copy(reservations = listOf(), absent = true),
                        child2Expectation,
                    ),
            )

        val fridayResult =
            getConfirmedChildReservationsForDay(fri, daycare.id, mobileDeviceId = mobileDeviceId)

        val fridayExpectation =
            AttendanceReservationController.DailyChildReservationResult(
                children = childMap,
                childReservations =
                    listOf(
                        child1Expectation.copy(
                            reservations = listOf(),
                            dailyServiceTimes =
                                DailyServiceTimesValue.RegularTimes(
                                    validityPeriod =
                                        DateRange(
                                            LocalDate.of(2021, 3, 5),
                                            LocalDate.of(2021, 3, 5),
                                        ),
                                    regularTimes =
                                        TimeRange(LocalTime.of(8, 0), LocalTime.of(15, 0)),
                                ),
                        ),
                        child2Expectation.copy(scheduleType = ScheduleType.FIXED_SCHEDULE),
                    ),
            )
        assertEquals(mondayExpectation.children, mondayResult.children)
        assertThat(mondayResult.childReservations)
            .containsExactlyInAnyOrderElementsOf(mondayExpectation.childReservations)
        assertEquals(tuesdayExpectation.children, tuesdayResult.children)
        assertThat(tuesdayResult.childReservations)
            .containsExactlyInAnyOrderElementsOf(tuesdayExpectation.childReservations)
        assertEquals(fridayExpectation.children, fridayResult.children)
        assertThat(fridayResult.childReservations)
            .containsExactlyInAnyOrderElementsOf(fridayExpectation.childReservations)
    }

    @Test
    fun `daily confirmed child reservation for unit works with shift care children`() {
        val range =
            FiniteDateRange(
                LocalDate.of(2024, 5, 20), // Mon
                LocalDate.of(2024, 5, 26), // Sun
            )
        val daycareId = db.transaction { tx ->
            val areaId = tx.insert(DevCareArea(name = "Shift Care Area", shortName = "area"))
            val daycareId =
                tx.insert(
                    DevDaycare(
                        areaId = areaId,
                        // mon-fri
                        operationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, null, null),
                        // mon-sat
                        shiftCareOperationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, fullDay, null),
                    ),
                )
            tx.insertDaycareAclRow(daycareId, employee.id, UserRole.STAFF)
            daycareId
        }
        val groupId = db.transaction { it.insert(DevDaycareGroup(daycareId = daycareId)) }
        val mobileDeviceId = insertMobileDevice(daycareId)
        val normalChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.NONE)
        }
        val shiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.FULL)
        }
        val intermittentShiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.INTERMITTENT)
        }

        range.dates().take(5).forEach { date ->
            getConfirmedChildReservationsForDay(date, daycareId, mobileDeviceId, clock).also { res
                ->
                assertEquals(
                    setOf(normalChild, shiftCareChild, intermittentShiftCareChild),
                    res.childReservations.filterNot { it.absent }.map { it.childId }.toSet(),
                )
            }
        }
        getConfirmedChildReservationsForDay(
                range.dates().toList()[5],
                daycareId,
                mobileDeviceId,
                clock,
            )
            .also { res ->
                assertEquals(
                    setOf(shiftCareChild, intermittentShiftCareChild),
                    res.childReservations.filterNot { it.absent }.map { it.childId }.toSet(),
                )
            }
        getConfirmedChildReservationsForDay(
                range.dates().toList()[6],
                daycareId,
                mobileDeviceId,
                clock,
            )
            .also { res ->
                assertEquals(
                    setOf(intermittentShiftCareChild),
                    res.childReservations.filterNot { it.absent }.map { it.childId }.toSet(),
                )
            }
    }

    @Test
    fun `shift care filter on getReservationStatisticsForConfirmedDays returns only shift care statistics`() {
        val daycareId = db.transaction { tx ->
            val areaId = tx.insert(DevCareArea(name = "Shift Care Stats Area", shortName = "area"))
            val daycareId =
                tx.insert(
                    DevDaycare(
                        areaId = areaId,
                        operationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, null, null),
                        shiftCareOperationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, fullDay, null),
                    ),
                )
            tx.insertDaycareAclRow(daycareId, employee.id, UserRole.STAFF)
            daycareId
        }
        val groupId = db.transaction { it.insert(DevDaycareGroup(daycareId = daycareId)) }
        val mobileDeviceId = insertMobileDevice(daycareId)
        val confirmedRangeStart =
            getConfirmedRange(clock.now(), featureConfig.citizenReservationThresholdHours).start
        val range = FiniteDateRange(confirmedRangeStart, confirmedRangeStart.plusDays(6))
        db.transaction { insertChildData(it, range, daycareId, groupId, ShiftCareType.NONE) }
        db.transaction { insertChildData(it, range, daycareId, groupId, ShiftCareType.FULL) }
        db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.INTERMITTENT)
        }
        db.transaction { tx ->
            val childId = tx.insert(DevPerson(), DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = childId,
                        unitId = daycareId,
                        startDate = range.start,
                        endDate = range.end,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = groupId,
                            startDate = range.start,
                            endDate = range.end,
                        ),
                    )
                }
        }

        val withoutFilter =
            getConfirmedDailyReservationStats(daycareId, mobileDeviceId, clock, shiftCare = false)
        val withFilter =
            getConfirmedDailyReservationStats(daycareId, mobileDeviceId, clock, shiftCare = true)

        withoutFilter.forEach { day ->
            val totalChildren = day.groupStatistics.sumOf { it.presentCount + it.absentCount }
            assertEquals(4, totalChildren, "Expected 4 children on ${day.date} without filter")
        }
        withFilter.forEach { day ->
            val totalChildren = day.groupStatistics.sumOf { it.presentCount + it.absentCount }
            assertEquals(
                2,
                totalChildren,
                "Expected 2 children on ${day.date} with shift care filter",
            )
        }
    }

    @ParameterizedTest
    @EnumSource(names = ["TEMPORARY_DAYCARE", "TEMPORARY_DAYCARE_PART_DAY"])
    fun `confirmed day statistics count temporary daycare children as present`(
        placementType: PlacementType,
    ) {
        val daycareId = db.transaction { tx ->
            val areaId = tx.insert(DevCareArea(name = "Temporary Stats Area", shortName = "area"))
            val daycareId =
                tx.insert(
                    DevDaycare(
                        areaId = areaId,
                        operationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, null, null),
                    ),
                )
            tx.insertDaycareAclRow(daycareId, employee.id, UserRole.STAFF)
            daycareId
        }
        val groupId = db.transaction { it.insert(DevDaycareGroup(daycareId = daycareId)) }
        val mobileDeviceId = insertMobileDevice(daycareId)
        val confirmedRangeStart =
            getConfirmedRange(clock.now(), featureConfig.citizenReservationThresholdHours).start
        val range = FiniteDateRange(confirmedRangeStart, confirmedRangeStart.plusDays(6))

        db.transaction { insertChildData(it, range, daycareId, groupId, ShiftCareType.NONE) }
        val temporaryChildId = db.transaction { tx ->
            insertTemporaryChildData(tx, range, daycareId, groupId, placementType)
        }

        getConfirmedDailyReservationStats(daycareId, mobileDeviceId, clock).forEach { day ->
            assertEquals(
                2,
                day.groupStatistics.sumOf { it.presentCount },
                "Expected 2 present children on ${day.date}",
            )
            assertEquals(
                0,
                day.groupStatistics.sumOf { it.absentCount },
                "Expected 0 absent children on ${day.date}",
            )
        }

        // a billable absence is the only thing that makes a temporary child absent
        db.transaction { tx ->
            tx.insert(
                DevAbsence(
                    childId = temporaryChildId,
                    date = range.start,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = HelsinkiDateTime.atStartOfDay(range.start),
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
        }

        getConfirmedDailyReservationStats(daycareId, mobileDeviceId, clock)
            .first { it.date == range.start }
            .also { day ->
                assertEquals(1, day.groupStatistics.sumOf { it.presentCount })
                assertEquals(1, day.groupStatistics.sumOf { it.absentCount })
            }
    }

    @Test
    fun `shift care filter on getChildReservationsForDay returns only shift care children`() {
        val range = FiniteDateRange(LocalDate.of(2024, 5, 20), LocalDate.of(2024, 5, 26))
        val daycareId = db.transaction { tx ->
            val areaId = tx.insert(DevCareArea(name = "Shift Care Filter Area", shortName = "area"))
            val daycareId =
                tx.insert(
                    DevDaycare(
                        areaId = areaId,
                        operationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, null, null),
                        shiftCareOperationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, fullDay, null),
                    ),
                )
            tx.insertDaycareAclRow(daycareId, employee.id, UserRole.STAFF)
            daycareId
        }
        val groupId = db.transaction { it.insert(DevDaycareGroup(daycareId = daycareId)) }
        val mobileDeviceId = insertMobileDevice(daycareId)
        val normalChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.NONE)
        }
        val shiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.FULL)
        }
        val intermittentShiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.INTERMITTENT)
        }
        val childWithoutServiceNeed = db.transaction { tx ->
            val childId = tx.insert(DevPerson(), DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = childId,
                        unitId = daycareId,
                        startDate = range.start,
                        endDate = range.end,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = groupId,
                            startDate = range.start,
                            endDate = range.end,
                        ),
                    )
                }
            childId
        }

        val weekday = range.start // Monday
        val withoutFilter =
            getConfirmedChildReservationsForDay(
                weekday,
                daycareId,
                mobileDeviceId,
                clock,
                shiftCare = false,
            )
        assertEquals(
            setOf(normalChild, shiftCareChild, intermittentShiftCareChild, childWithoutServiceNeed),
            withoutFilter.childReservations.map { it.childId }.toSet(),
        )

        val withFilter =
            getConfirmedChildReservationsForDay(
                weekday,
                daycareId,
                mobileDeviceId,
                clock,
                shiftCare = true,
            )
        assertEquals(
            setOf(shiftCareChild, intermittentShiftCareChild),
            withFilter.childReservations.map { it.childId }.toSet(),
        )
    }

    @Test
    fun `getAttendanceReservations should not include children on their non-operational days unless service need is intermittent`() {
        val range =
            FiniteDateRange(
                LocalDate.of(2024, 5, 20), // Mon
                LocalDate.of(2024, 5, 26), // Sun
            )
        val daycareId = db.transaction { tx ->
            val areaId = tx.insert(DevCareArea(name = "Shift Care Area", shortName = "area"))
            val daycareId =
                tx.insert(
                    DevDaycare(
                        areaId = areaId,
                        // mon-fri
                        operationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, null, null),
                        // mon-sat
                        shiftCareOperationTimes =
                            listOf(fullDay, fullDay, fullDay, fullDay, fullDay, fullDay, null),
                    ),
                )
            tx.insertDaycareAclRow(daycareId, employee.id, UserRole.STAFF)
            daycareId
        }
        val groupId = db.transaction { it.insert(DevDaycareGroup(daycareId = daycareId)) }
        val normalChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.NONE)
        }
        val shiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.FULL)
        }
        val intermittentShiftCareChild = db.transaction {
            insertChildData(it, range, daycareId, groupId, ShiftCareType.INTERMITTENT)
        }

        val result =
            getAttendanceReservations(
                range = range,
                daycareId = daycareId,
                includeNonOperationalDays = true,
            )
        assertEquals(7, result.days.size)
        result.days.take(5).forEach { monToFri ->
            assertEquals(
                setOf(normalChild, shiftCareChild, intermittentShiftCareChild),
                monToFri.children.map { it.childId }.toSet(),
            )
        }
        result.days[5].let { saturday ->
            assertEquals(
                setOf(shiftCareChild, intermittentShiftCareChild),
                saturday.children.map { it.childId }.toSet(),
            )
        }
        result.days[6].let { sunday ->
            assertEquals(
                setOf(intermittentShiftCareChild),
                sunday.children.map { it.childId }.toSet(),
            )
        }
    }

    private fun insertMobileDevice(unitId: DaycareId): MobileDeviceId {
        return db.transaction { tx -> tx.insert(DevMobileDevice(unitId = unitId)) }
    }

    private fun insertConfirmedReservationTestData(
        baseMon: LocalDate = this.mon,
        preschoolTerm: DevPreschoolTerm = preschoolTerm2020,
    ) {
        val baseTue = baseMon.plusDays(1)
        val baseWed = baseMon.plusDays(2)
        val baseThu = baseMon.plusDays(3)
        val baseFri = baseMon.plusDays(4)
        val baseNow = HelsinkiDateTime.of(baseMon, LocalTime.of(10, 0))
        db.transaction {
            // clear existing term that has no term breaks
            it.execute { sql("DELETE FROM preschool_term where extended_term @> ${bind(baseMon)}") }

            val previousFriday = baseMon.minusDays(3)
            it.insertPreschoolTerm(
                preschoolTerm.finnishPreschool,
                preschoolTerm.swedishPreschool,
                preschoolTerm.extendedTerm,
                preschoolTerm.applicationPeriod,
                DateSet.of(FiniteDateRange(baseMon, baseTue)),
            )

            val child1PlacementId =
                it.insert(
                    DevPlacement(
                        childId = child1.id,
                        unitId = daycare.id,
                        startDate = previousFriday,
                        endDate = baseFri,
                    ),
                )

            it.insertServiceNeed(
                placementId = child1PlacementId,
                startDate = previousFriday,
                endDate = baseThu,
                optionId = snDaycareContractDays15.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insertServiceNeed(
                placementId = child1PlacementId,
                startDate = baseFri,
                endDate = baseFri,
                optionId = snDaycareContractDays10.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = child1PlacementId,
                    daycareGroupId = testGroup1.id,
                    startDate = previousFriday,
                    endDate = baseFri,
                ),
            )

            val child2PlacementId =
                it.insert(
                    DevPlacement(
                        type = PlacementType.PRESCHOOL,
                        childId = child2.id,
                        unitId = daycare.id,
                        startDate = previousFriday,
                        endDate = baseFri,
                    ),
                )
            it.insertServiceNeed(
                placementId = child2PlacementId,
                startDate = previousFriday,
                endDate = baseFri,
                optionId = snDefaultPreschool.id,
                shiftCare = ShiftCareType.NONE,
                partWeek = false,
                confirmedBy = null,
                confirmedAt = null,
            )
            it.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = child2PlacementId,
                    daycareGroupId = testGroup2.id,
                    startDate = previousFriday,
                    endDate = baseFri,
                ),
            )

            it.insert(
                DevReservation(
                    childId = child1.id,
                    date = baseMon,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(12, 0),
                    createdAt = baseNow,
                    createdBy = employee.evakaUserId,
                ),
            )
            it.insert(
                DevReservation(
                    childId = child1.id,
                    date = baseMon,
                    startTime = LocalTime.of(13, 0),
                    endTime = LocalTime.of(16, 0),
                    createdAt = baseNow,
                    createdBy = employee.evakaUserId,
                ),
            )
            it.insert(
                DevAbsence(
                    childId = child1.id,
                    date = baseTue,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = baseNow,
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
            it.insert(
                DevAbsence(
                    childId = child1.id,
                    date = baseTue,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = baseNow,
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.NONBILLABLE,
                ),
            )
            it.insert(
                DevAbsence(
                    childId = child1.id,
                    date = baseFri,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = baseNow,
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.NONBILLABLE,
                ),
            )
            it.insert(
                DevAbsence(
                    childId = child2.id,
                    date = baseTue,
                    absenceType = AbsenceType.OTHER_ABSENCE,
                    modifiedAt = baseNow,
                    modifiedBy = employee.evakaUserId,
                    absenceCategory = AbsenceCategory.BILLABLE,
                ),
            )
            it.insert(
                DevBackupCare(
                    childId = child1.id,
                    unitId = daycare2.id,
                    groupId = null,
                    period = FiniteDateRange(baseWed, baseWed),
                ),
            )
            it.insert(
                DevBackupCare(
                    childId = child1.id,
                    unitId = daycare.id,
                    groupId = testGroup2.id,
                    period = FiniteDateRange(baseThu, baseThu),
                ),
            )
            it.insert(
                DevDailyServiceTimes(
                    childId = child1.id,
                    validityPeriod = DateRange(baseFri, baseFri),
                    regularTimes = TimeRange(LocalTime.of(8, 0), LocalTime.of(15, 0)),
                ),
            )
            it.insertAssistanceFactor(
                child = child1.id,
                user = AuthenticatedUser.Employee(employee.id, setOf(UserRole.ADMIN)),
                update =
                    AssistanceFactorUpdate(
                        validDuring = FiniteDateRange(start = baseFri, end = baseFri),
                        capacityFactor = 2.5,
                    ),
                now = HelsinkiDateTime.atStartOfDay(baseMon),
            )
        }
    }

    private fun getAttendanceReservations(
        clock: EvakaClock = this.clock,
        range: FiniteDateRange = monFri,
        daycareId: DaycareId = daycare.id,
        includeNonOperationalDays: Boolean = false,
    ): UnitAttendanceReservations =
        attendanceReservationController.getAttendanceReservations(
            dbInstance(),
            AuthenticatedUser.Employee(employee.id, setOf(UserRole.STAFF)),
            clock,
            daycareId,
            from = range.start,
            to = range.end,
            includeNonOperationalDays = includeNonOperationalDays,
        )

    private fun getConfirmedDailyReservationStats(
        daycareId: DaycareId,
        mobileDeviceId: MobileDeviceId,
        clock: EvakaClock = this.clock,
        shiftCare: Boolean = false,
    ): List<AttendanceReservationController.DayReservationStatisticsResult> =
        attendanceReservationController.getReservationStatisticsForConfirmedDays(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            daycareId,
            shiftCare,
        )

    private fun getConfirmedChildReservationsForDay(
        date: LocalDate,
        daycareId: DaycareId,
        mobileDeviceId: MobileDeviceId,
        clock: EvakaClock = this.clock,
        shiftCare: Boolean = false,
    ): AttendanceReservationController.DailyChildReservationResult =
        attendanceReservationController.getChildReservationsForDay(
            dbInstance(),
            AuthenticatedUser.MobileDevice(id = mobileDeviceId),
            clock,
            daycareId,
            date,
            shiftCare,
        )

    private fun insertChildData(
        tx: Database.Transaction,
        range: FiniteDateRange,
        daycareId: DaycareId,
        groupId: GroupId,
        shiftCareType: ShiftCareType,
    ): ChildId {
        val childId = tx.insert(DevPerson(), DevPersonType.CHILD)
        tx.insert(
                DevPlacement(
                    childId = childId,
                    unitId = daycareId,
                    startDate = range.start,
                    endDate = range.end,
                ),
            )
            .also { placementId ->
                tx.insert(
                    DevDaycareGroupPlacement(
                        daycarePlacementId = placementId,
                        daycareGroupId = groupId,
                        startDate = range.start,
                        endDate = range.end,
                    ),
                )
                tx.insert(
                    DevServiceNeed(
                        placementId = placementId,
                        startDate = range.start,
                        endDate = range.end,
                        optionId = snDaycareFullDay35.id,
                        shiftCare = shiftCareType,
                        confirmedBy = AuthenticatedUser.SystemInternalUser.evakaUserId,
                    ),
                )
            }
        return childId
    }

    private fun insertTemporaryChildData(
        tx: Database.Transaction,
        range: FiniteDateRange,
        daycareId: DaycareId,
        groupId: GroupId,
        placementType: PlacementType,
    ): ChildId {
        val childId = tx.insert(DevPerson(), DevPersonType.CHILD)
        tx.insert(
                DevPlacement(
                    type = placementType,
                    childId = childId,
                    unitId = daycareId,
                    startDate = range.start,
                    endDate = range.end,
                ),
            )
            .also { placementId ->
                tx.insert(
                    DevDaycareGroupPlacement(
                        daycarePlacementId = placementId,
                        daycareGroupId = groupId,
                        startDate = range.start,
                        endDate = range.end,
                    ),
                )
            }
        return childId
    }

    private fun postChildAttendances(
        user: DevEmployee,
        clock: EvakaClock,
        date: LocalDate,
        attendances: List<ChildAttendanceUpsert>,
    ) =
        attendanceReservationController.postChildDatePresence(
            dbInstance(),
            AuthenticatedUser.Employee(user.id, setOf(UserRole.STAFF)),
            clock,
            ChildDatePresence(
                date = date,
                childId = child1.id,
                unitId = daycare.id,
                reservations = emptyList(),
                attendances = attendances,
                absenceBillable = null,
                absenceNonbillable = null,
            ),
        )

    private fun getChildAttendanceRow(id: ChildAttendanceId): String = db.read { tx ->
        tx.createQuery {
                sql(
                    "SELECT (to_jsonb(ca) - 'updated_at')::text FROM child_attendance ca WHERE id = ${bind(id)}",
                )
            }
            .exactlyOne()
    }

    private fun getChildAttendances(date: LocalDate) =
        getAttendanceReservations().days.single { it.date == date }.children.single().attendances

    private fun attendanceTimes(
        childId: ChildId,
        date: LocalDate,
        interval: TimeInterval,
        modifiedAt: HelsinkiDateTime,
        modifiedBy: EvakaUser,
    ) =
        AttendanceTimesForDate(
            id =
                db.read { tx ->
                    tx.createQuery {
                            sql(
                                "SELECT id FROM child_attendance WHERE child_id = ${bind(childId)} AND date = ${bind(date)} AND start_time = ${bind(interval.start)}",
                            )
                        }
                        .exactlyOne<ChildAttendanceId>()
                },
            date = date,
            interval = interval,
            modifiedAt = modifiedAt,
            modifiedBy = modifiedBy,
            arrivedAddedAt = modifiedAt,
            arrivedAddedBy = modifiedBy,
            arrivedModifiedAt = modifiedAt,
            arrivedModifiedBy = modifiedBy,
            departedAddedAt = modifiedAt.takeIf { interval.end != null },
            departedAddedBy = modifiedBy.takeIf { interval.end != null },
            departedModifiedAt = modifiedAt.takeIf { interval.end != null },
            departedModifiedBy = modifiedBy.takeIf { interval.end != null },
            endDate = date,
        )
}
