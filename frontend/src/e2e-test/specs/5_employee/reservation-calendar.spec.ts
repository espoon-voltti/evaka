// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import DateRange from 'lib-common/date-range'
import FiniteDateRange from 'lib-common/finite-date-range'
import type { ShiftCareType } from 'lib-common/generated/api-types/serviceneed'
import type {
  BackupCareId,
  GroupId,
  PlacementId
} from 'lib-common/generated/api-types/shared'
import { evakaUserId, randomId } from 'lib-common/id-type'
import LocalDate from 'lib-common/local-date'
import LocalTime from 'lib-common/local-time'
import TimeRange from 'lib-common/time-range'

import {
  testCareArea2,
  testDaycare2,
  testDaycare,
  Fixture,
  familyWithTwoGuardians,
  testCareArea,
  fullDayTimeRange
} from '../../dev-api/fixtures'
import {
  createDefaultServiceNeedOptions,
  resetServiceState
} from '../../generated/api-clients'
import type {
  DevDaycare,
  DevEmployee,
  DevPerson
} from '../../generated/api-types'
import { UnitPage } from '../../pages/employee/units/unit'
import { UnitWeekCalendarPage } from '../../pages/employee/units/unit-week-calendar-page'
import { expect, test } from '../../playwright'
import type { Page } from '../../utils/page'
import { employeeLogin } from '../../utils/user'

let page: Page
let child1Fixture: DevPerson
let child1DaycarePlacementId: PlacementId
let daycare: DevDaycare
let unitSupervisor: DevEmployee

const mockedToday = LocalDate.of(2023, 2, 15) // wed
const placementStartDate = mockedToday.subWeeks(4)
const placementEndDate = mockedToday.addWeeks(8)
const backupCareStartDate = mockedToday.startOfWeek().addWeeks(2)
const backupCareEndDate = backupCareStartDate.addDays(8)
const groupId = randomId<GroupId>()

test.use({
  evakaOptions: {
    mockedTime: mockedToday.toHelsinkiDateTime(LocalTime.of(12, 0))
  }
})

test.beforeEach(async () => {
  await resetServiceState()
})

const insertTestDataAndLogin = async (
  evaka: Page,
  {
    childShiftCare = 'NONE'
  }: {
    childShiftCare?: ShiftCareType
  } = {}
) => {
  await testCareArea.save()
  await testDaycare.save()
  await familyWithTwoGuardians.save()
  const careArea = await testCareArea2.save()
  daycare = await Fixture.daycare({
    ...testDaycare2,
    areaId: careArea.id
  }).save()

  unitSupervisor = await Fixture.employee().unitSupervisor(daycare.id).save()

  await createDefaultServiceNeedOptions()

  await Fixture.daycareGroup({
    id: groupId,
    daycareId: daycare.id,
    name: 'Testailijat'
  }).save()

  const groupId2 = randomId<GroupId>()
  await Fixture.daycareGroup({
    id: groupId2,
    daycareId: testDaycare.id,
    name: 'Testailijat Toisessa'
  }).save()

  child1Fixture = familyWithTwoGuardians.children[0]
  child1DaycarePlacementId = randomId()
  const placementBuilder = await Fixture.placement({
    id: child1DaycarePlacementId,
    childId: child1Fixture.id,
    unitId: daycare.id,
    startDate: placementStartDate,
    endDate: placementEndDate
  }).save()
  const serviceNeedOption = await Fixture.serviceNeedOption().save()
  await Fixture.serviceNeed({
    placementId: placementBuilder.id,
    startDate: placementStartDate,
    endDate: placementEndDate,
    optionId: serviceNeedOption.id,
    confirmedBy: evakaUserId(unitSupervisor.id),
    shiftCare: childShiftCare
  }).save()
  await Fixture.backupCare({
    id: randomId<BackupCareId>(),
    childId: child1Fixture.id,
    unitId: testDaycare.id,
    groupId: groupId2,
    period: new FiniteDateRange(backupCareStartDate, backupCareEndDate)
  }).save()

  await Fixture.groupPlacement({
    daycareGroupId: groupId,
    daycarePlacementId: child1DaycarePlacementId,
    startDate: placementStartDate,
    endDate: placementEndDate
  }).save()

  page = evaka
  await employeeLogin(page, unitSupervisor)
}

async function openWeekCalendar(): Promise<UnitWeekCalendarPage> {
  const unitPage = new UnitPage(page)
  await unitPage.navigateToUnit(daycare.id)
  return await unitPage.openWeekCalendar(groupId)
}

test.describe('Unit group calendar', () => {
  test('Employee sees row for child', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)
    const childReservations = (await openWeekCalendar()).childReservations
    await expect(
      childReservations.childReservationRows(child1Fixture.id)
    ).toHaveCount(1)
  })

  test('Select shiftcare virtual group - child has shiftcare', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'FULL' })
    const childReservations = (await openWeekCalendar()).childReservations
    const calendarPage = new UnitWeekCalendarPage(page)
    await calendarPage.selectGroup('shift-care')
    await expect(
      childReservations.childReservationRows(child1Fixture.id)
    ).toHaveCount(1)
  })

  test('Select shiftcare virtual group - child does not have shiftcare', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'NONE' })
    const childReservations = (await openWeekCalendar()).childReservations
    const calendarPage = new UnitWeekCalendarPage(page)
    await calendarPage.selectGroup('shift-care')
    await expect(
      childReservations.childReservationRows(child1Fixture.id)
    ).toHaveCount(0)
  })

  test('Child in backup care in other group for part of the week is shown', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka)
    const groupId3 = randomId<GroupId>()
    const backupCareSameUnitStartDate = backupCareStartDate.addWeeks(2)
    const backupCareSameUnitEndDate = backupCareSameUnitStartDate.addDays(3)
    await Fixture.daycareGroup({
      id: groupId3,
      daycareId: daycare.id,
      name: 'Varasijoitusryhmä samassa'
    }).save()
    await Fixture.backupCare({
      id: randomId<BackupCareId>(),
      childId: child1Fixture.id,
      unitId: daycare.id,
      groupId: groupId3,
      period: new FiniteDateRange(
        backupCareSameUnitStartDate,
        backupCareSameUnitEndDate
      )
    }).save()

    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations
    await weekCalendar.changeWeekToDate(backupCareSameUnitStartDate)
    await expect(
      childReservations.childInOtherGroup(child1Fixture.id)
    ).toHaveCount(4)
  })

  test('Reservations are shown in the backup group calendar when backup is within the same unit', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka)
    const groupId3 = randomId<GroupId>()
    const backupCareSameUnitStartDate = backupCareStartDate.addWeeks(2)
    const backupCareSameUnitEndDate = backupCareSameUnitStartDate.addDays(3)
    await Fixture.daycareGroup({
      id: groupId3,
      daycareId: daycare.id,
      name: 'Varasijoitusryhmä samassa'
    }).save()
    await Fixture.backupCare({
      id: randomId<BackupCareId>(),
      childId: child1Fixture.id,
      unitId: daycare.id,
      groupId: groupId3,
      period: new FiniteDateRange(
        backupCareSameUnitStartDate,
        backupCareSameUnitEndDate
      )
    }).save()

    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations

    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.selectRepetitionType('DAILY')

    const startDate = backupCareSameUnitStartDate.subWeeks(1)
    await reservationModal.startDate.fill(startDate.format())
    await reservationModal.endDate.fill(
      backupCareSameUnitStartDate.addWeeks(1).format()
    )
    await reservationModal.setStartTime('08:00', 0)
    await reservationModal.setEndTime('16:00', 0)
    await reservationModal.save()

    await weekCalendar.changeWeekToDate(backupCareSameUnitStartDate)
    await weekCalendar.selectGroup(groupId3)
    await expect(
      childReservations.childInOtherUnit(child1Fixture.id)
    ).toHaveCount(0)
  })

  test('Child in backup care for the entire week is shown', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka)
    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations
    await weekCalendar.changeWeekToDate(backupCareStartDate)
    await expect(
      childReservations.childInOtherUnit(child1Fixture.id)
    ).toHaveCount(5)
  })

  test('Child in backup care during the week is shown', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)
    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations
    await weekCalendar.changeWeekToDate(backupCareEndDate)
    await expect(
      childReservations.childInOtherUnit(child1Fixture.id)
    ).toHaveCount(2)
  })

  test('Missing holiday reservations are shown', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'FULL' })
    const holidayPeriodStart = LocalDate.of(2023, 3, 13)
    const holidayPeriodEnd = LocalDate.of(2023, 3, 19)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(holidayPeriodStart, holidayPeriodEnd),
      reservationDeadline: LocalDate.of(2023, 3, 1)
    }).save()

    await Fixture.dailyServiceTime({
      childId: child1Fixture.id,
      validityPeriod: new DateRange(holidayPeriodStart.subWeeks(1), null),
      type: 'REGULAR',
      regularTimes: new TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))
    }).save()

    await Fixture.attendanceReservationRaw({
      childId: child1Fixture.id,
      date: holidayPeriodStart.subDays(1),
      range: new TimeRange(LocalTime.of(11, 0), LocalTime.of(13, 0))
    }).save()

    // Reservation on the second day
    await Fixture.attendanceReservationRaw({
      childId: child1Fixture.id,
      date: holidayPeriodStart.addDays(1),
      range: new TimeRange(LocalTime.of(8, 0), LocalTime.of(14, 0))
    }).save()
    // Absence on the third day
    await Fixture.absence({
      childId: child1Fixture.id,
      date: holidayPeriodStart.addDays(2)
    }).save()

    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations
    await weekCalendar.changeWeekToDate(holidayPeriodStart)

    await expect(
      childReservations.missingHolidayReservations(child1Fixture.id)
    ).toHaveCount(5)
  })

  test('Missing holiday reservations are shown if reservation deadline has passed', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'FULL' })
    const holidayPeriodStart = LocalDate.of(2023, 3, 13)
    const holidayPeriodEnd = LocalDate.of(2023, 3, 19)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(holidayPeriodStart, holidayPeriodEnd),
      reservationDeadline: mockedToday.subDays(1)
    }).save()

    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations
    await weekCalendar.changeWeekToDate(holidayPeriodStart)

    await expect(
      childReservations.missingHolidayReservations(child1Fixture.id)
    ).toHaveCount(7)
  })

  test('Tooltip for attendance reservation is shown', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)
    const holidayPeriodStart = LocalDate.of(2023, 3, 14) // Tuesday
    const holidayPeriodEnd = LocalDate.of(2023, 3, 19)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(holidayPeriodStart, holidayPeriodEnd),
      reservationDeadline: LocalDate.of(2023, 3, 1)
    }).save()

    const dailyServiceTimeStart = holidayPeriodStart.subDays(5)
    await Fixture.dailyServiceTime({
      childId: child1Fixture.id,
      validityPeriod: new DateRange(dailyServiceTimeStart, null),
      type: 'REGULAR',
      regularTimes: new TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))
    }).save()

    const attendanceReservationBeforeHolidayDate = holidayPeriodStart.subDays(1) // Monday
    await Fixture.attendanceReservationRaw({
      childId: child1Fixture.id,
      date: attendanceReservationBeforeHolidayDate,
      range: new TimeRange(LocalTime.of(11, 0), LocalTime.of(13, 0))
    }).save()

    const attendanceReservationDuringHolidayDate = holidayPeriodStart.addDays(1)

    // Reservation on the second day
    await Fixture.attendanceReservationRaw({
      childId: child1Fixture.id,
      date: attendanceReservationDuringHolidayDate,
      range: new TimeRange(LocalTime.of(8, 0), LocalTime.of(14, 0))
    }).save()
    // Absence on the third day
    await Fixture.absence({
      childId: child1Fixture.id,
      date: holidayPeriodStart.addDays(2)
    }).save()

    const weekCalendar = await openWeekCalendar()
    await weekCalendar.changeWeekToDate(holidayPeriodStart)

    const monthCalendar = await weekCalendar.openMonthCalendar()
    await monthCalendar.assertTooltipContains(
      child1Fixture.id,
      dailyServiceTimeStart,
      ['Sopimusaika 08:00–16:00']
    )

    const todayStr = LocalDate.todayInHelsinkiTz().format('dd.MM.yyyy')

    await monthCalendar.assertTooltipContains(
      child1Fixture.id,
      attendanceReservationBeforeHolidayDate,
      [
        'Varaus 11:00–13:00',
        `${todayStr} Henkilökunta`,
        'Sopimusaika 08:00–16:00'
      ]
    )

    await monthCalendar.assertTooltipContains(
      child1Fixture.id,
      attendanceReservationDuringHolidayDate,
      [
        'Varaus 08:00–14:00',
        `${todayStr} Henkilökunta`,
        'Sopimusaika 08:00–16:00'
      ]
    )

    await monthCalendar.assertTooltipContains(
      child1Fixture.id,
      holidayPeriodStart,
      [
        'Huoltaja ei ole vahvistanut loma-ajan varausta',
        'Sopimusaika 08:00–16:00'
      ]
    )

    await monthCalendar.assertTooltipContains(
      child1Fixture.id,
      backupCareEndDate,
      ['Lapsi varasijoitettuna muualla']
    )

    await weekCalendar.nextWeekButton.click()
    await monthCalendar
      .absenceCell(child1Fixture.id, placementEndDate)
      .assertNoAbsence('BILLABLE')
    await expect(
      monthCalendar.absenceCell(child1Fixture.id, placementEndDate.addDays(1))
    ).toBeHidden()
  })

  test('Employee can add reservation', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)
    const childReservations = (await openWeekCalendar()).childReservations
    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.addReservation(mockedToday)
  })

  test('Employee is informed about not-yet-open holiday period when adding reservations', async ({
    evaka
  }) => {
    const holidayPeriodDate = mockedToday.addDays(2)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(holidayPeriodDate, holidayPeriodDate),
      reservationsOpenOn: mockedToday.addDays(1),
      reservationDeadline: mockedToday.addDays(1)
    }).save()
    const laterHolidayPeriodDate = mockedToday.addDays(4)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(
        laterHolidayPeriodDate,
        laterHolidayPeriodDate
      ),
      reservationsOpenOn: mockedToday.addDays(1),
      reservationDeadline: mockedToday.addDays(1)
    }).save()
    await insertTestDataAndLogin(evaka)
    const childReservations = (await openWeekCalendar()).childReservations

    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.startDate.fill(mockedToday.format())
    await reservationModal.endDate.fill(mockedToday.addDays(1).format())
    await expect(reservationModal.endDate).toHaveValue(
      mockedToday.addDays(1).format()
    )
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).toBeHidden()
    await reservationModal.endDate.fill(holidayPeriodDate.format())
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).toContainText(holidayPeriodDate.format())
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).not.toContainText(laterHolidayPeriodDate.format())

    // A range over both holiday periods lists both
    await reservationModal.endDate.fill(laterHolidayPeriodDate.format())
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).toContainText(holidayPeriodDate.format())
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).toContainText(laterHolidayPeriodDate.format())
    await expect(
      reservationModal.notYetReservableHolidayPeriodsInfo
    ).not.toContainText('Olemassa olevia merkintöjä voi poistaa')

    // Only rows whose every day is in a not-yet-open holiday period are read-only
    await expect(reservationModal.notYetReservableRows).toHaveCount(0)
    await reservationModal.selectRepetitionType('IRREGULAR')
    await expect(reservationModal.notYetReservableRows).toHaveCount(1)
    await reservationModal.startDate.fill(holidayPeriodDate.format())
    await reservationModal.endDate.fill(holidayPeriodDate.format())
    for (const repetition of ['DAILY', 'WEEKLY'] as const) {
      await reservationModal.selectRepetitionType(repetition)
      await expect(reservationModal.notYetReservableRows).toHaveCount(1)
    }
    await reservationModal.findByDataQa('modal-cancelBtn').click()

    const childDateModal = await childReservations.openChildDateModal(
      child1Fixture.id,
      holidayPeriodDate
    )
    await expect(
      childDateModal.notYetReservableHolidayPeriodsInfo
    ).toContainText(holidayPeriodDate.format())
    await expect(
      childDateModal.notYetReservableHolidayPeriodsInfo
    ).toContainText('Olemassa olevia merkintöjä voi poistaa')
  })

  test('Employee can change between calendar modes', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)

    const weekCalendar = await openWeekCalendar()
    await weekCalendar.waitForWeekLoaded()

    const monthCalendar = await weekCalendar.openMonthCalendar()
    await monthCalendar.waitUntilLoaded()
  })

  test('Employee can see the correct date range based on mode', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka)
    const weekCalendar = await openWeekCalendar()
    await weekCalendar.assertDateRange(
      new FiniteDateRange(
        mockedToday.startOfWeek(),
        mockedToday.startOfWeek().addDays(6)
      )
    )

    const monthCalendar = await weekCalendar.openMonthCalendar()
    await monthCalendar.assertDateRange(
      new FiniteDateRange(
        mockedToday.startOfMonth(),
        mockedToday.lastDayOfMonth()
      )
    )
  })

  test('Employee sees all attendances for a child during a day', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka)
    const attendances = [
      [LocalTime.of(8, 15), LocalTime.of(9, 30)],
      [LocalTime.of(10, 30), LocalTime.of(11, 45)],
      [LocalTime.of(13, 0), LocalTime.of(14, 30)],
      [LocalTime.of(15, 0), LocalTime.of(16, 0)]
    ]
    await Promise.all(
      attendances.map(async ([arrival, departure]) => {
        await Fixture.childAttendance({
          childId: child1Fixture.id,
          unitId: testDaycare2.id,
          date: mockedToday,
          arrived: arrival,
          departed: departure
        }).save()
      })
    )

    const childReservations = (await openWeekCalendar()).childReservations

    await expect(
      childReservations.childAttendanceRows(child1Fixture.id)
    ).toHaveCount(attendances.length)
  })

  test('Employee can add absence records', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka)
    const childReservations = (await openWeekCalendar()).childReservations
    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.addAbsence(mockedToday)
    await expect(
      childReservations.childAbsenceCells(child1Fixture.id)
    ).toHaveCount(1)
  })

  test('Totals row multiplies occupancy coefficients and capacity factors', async ({
    newEvakaPage
  }) => {
    const serviceNeedOption1 = await Fixture.serviceNeedOption({
      realizedOccupancyCoefficient: 1,
      realizedOccupancyCoefficientUnder3y: 1.75
    }).save()
    const serviceNeedOption2 = await Fixture.serviceNeedOption({
      realizedOccupancyCoefficient: 0.8,
      realizedOccupancyCoefficientUnder3y: 1.4
    }).save()
    const area = await Fixture.careArea().save()
    const daycare = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: ['RESERVATIONS']
    }).save()
    const group = await Fixture.daycareGroup({ daycareId: daycare.id }).save()
    const employee = await Fixture.employee().unitSupervisor(daycare.id).save()
    const placementRange = new FiniteDateRange(
      LocalDate.of(2025, 1, 13),
      LocalDate.of(2025, 1, 17)
    )
    const serviceNeedRange1 = placementRange.withEnd(LocalDate.of(2025, 1, 14))
    const serviceNeedRange2 = placementRange.withStart(
      LocalDate.of(2025, 1, 15)
    )
    const assistanceFactorRange = placementRange.withStart(
      LocalDate.of(2025, 1, 16)
    )
    const child = await Fixture.person({
      dateOfBirth: placementRange.end.withYear(2022),
      ssn: null
    }).saveChild()
    const placement = await Fixture.placement({
      childId: child.id,
      unitId: daycare.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: group.id,
      daycarePlacementId: placement.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: serviceNeedRange1.start,
      endDate: serviceNeedRange1.end,
      optionId: serviceNeedOption1.id,
      confirmedBy: evakaUserId(employee.id)
    }).save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: serviceNeedRange2.start,
      endDate: serviceNeedRange2.end,
      optionId: serviceNeedOption2.id,
      confirmedBy: evakaUserId(employee.id)
    }).save()
    await Fixture.assistanceFactor({
      childId: child.id,
      validDuring: assistanceFactorRange,
      capacityFactor: 2
    }).save()

    const page = await newEvakaPage({
      mockedTime: placementRange.end.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await employeeLogin(page, employee)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    await unitPage.openCalendarPage()
    const weekCalendar = await unitPage.openWeekCalendar(group.id)
    await expect(weekCalendar.childReservations.getTotalCounts()).toHaveText([
      '1 (1,75)', // serviceNeedOption1#realizedOccupancyCoefficientUnder3y
      '1 (1,75)', // serviceNeedOption1#realizedOccupancyCoefficientUnder3y
      '1 (1,40)', // serviceNeedOption2#realizedOccupancyCoefficientUnder3y
      '1 (2,80)', // serviceNeedOption2#realizedOccupancyCoefficientUnder3y * assistanceFactor
      '1 (1,60)' // serviceNeedOption2#realizedOccupancyCoefficient * assistanceFactor
    ])
  })

  test('Totals row sums child rows', async ({ newEvakaPage }) => {
    const serviceNeedOption = await Fixture.serviceNeedOption({
      realizedOccupancyCoefficient: 1,
      realizedOccupancyCoefficientUnder3y: 1.75
    }).save()
    const area = await Fixture.careArea().save()
    const daycare = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: ['RESERVATIONS']
    }).save()
    const group = await Fixture.daycareGroup({ daycareId: daycare.id }).save()
    const employee = await Fixture.employee().unitSupervisor(daycare.id).save()
    const placementRange = new FiniteDateRange(
      LocalDate.of(2025, 1, 13),
      LocalDate.of(2025, 1, 17)
    )
    const child1 = await Fixture.person({
      dateOfBirth: placementRange.start.withYear(2022),
      ssn: null
    }).saveChild()
    const child2 = await Fixture.person({
      dateOfBirth: placementRange.end.withYear(2022),
      ssn: null
    }).saveChild()
    for (const child of [child1, child2]) {
      const placement = await Fixture.placement({
        childId: child.id,
        unitId: daycare.id,
        startDate: placementRange.start,
        endDate: placementRange.end
      }).save()
      await Fixture.groupPlacement({
        daycareGroupId: group.id,
        daycarePlacementId: placement.id,
        startDate: placementRange.start,
        endDate: placementRange.end
      }).save()
      await Fixture.serviceNeed({
        placementId: placement.id,
        startDate: placementRange.start,
        endDate: placementRange.end,
        optionId: serviceNeedOption.id,
        confirmedBy: evakaUserId(employee.id)
      }).save()
    }

    const page = await newEvakaPage({
      mockedTime: placementRange.end.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await employeeLogin(page, employee)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    await unitPage.openCalendarPage()
    const weekCalendar = await unitPage.openWeekCalendar(group.id)
    await expect(weekCalendar.childReservations.getTotalCounts()).toHaveText([
      '2 (2,75)', // realizedOccupancyCoefficient + realizedOccupancyCoefficientUnder3y
      '2 (2,75)', // realizedOccupancyCoefficient + realizedOccupancyCoefficientUnder3y
      '2 (2,75)', // realizedOccupancyCoefficient + realizedOccupancyCoefficientUnder3y
      '2 (2,75)', // realizedOccupancyCoefficient + realizedOccupancyCoefficientUnder3y
      '2 (2,00)' // realizedOccupancyCoefficient + realizedOccupancyCoefficient
    ])
  })

  test('Totals row uses family unit placement coefficients', async ({
    newEvakaPage
  }) => {
    const serviceNeedOption = await Fixture.serviceNeedOption({
      realizedOccupancyCoefficient: 2.0,
      realizedOccupancyCoefficientUnder3y: 3.0
    }).save()
    const area = await Fixture.careArea().save()
    const daycare = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: ['RESERVATIONS'],
      type: ['FAMILY']
    }).save()
    const group = await Fixture.daycareGroup({ daycareId: daycare.id }).save()
    const employee = await Fixture.employee().unitSupervisor(daycare.id).save()
    const placementRange = new FiniteDateRange(
      LocalDate.of(2025, 1, 13),
      LocalDate.of(2025, 1, 17)
    )
    const child = await Fixture.person({
      dateOfBirth: placementRange.end.withYear(2022),
      ssn: null
    }).saveChild()
    const placement = await Fixture.placement({
      childId: child.id,
      unitId: daycare.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: group.id,
      daycarePlacementId: placement.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: placementRange.start,
      endDate: placementRange.end,
      optionId: serviceNeedOption.id,
      confirmedBy: evakaUserId(employee.id)
    }).save()

    const page = await newEvakaPage({
      mockedTime: placementRange.end.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await employeeLogin(page, employee)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    await unitPage.openCalendarPage()
    const weekCalendar = await unitPage.openWeekCalendar(group.id)
    await expect(weekCalendar.childReservations.getTotalCounts()).toHaveText([
      '1 (1,75)', // family unit placement coefficient under 3y
      '1 (1,75)', // family unit placement coefficient under 3y
      '1 (1,75)', // family unit placement coefficient under 3y
      '1 (1,75)', // family unit placement coefficient under 3y
      '1 (1,75)' // family unit placement coefficient
    ])
  })

  test('Totals row uses default service need option occupancy coefficients', async ({
    newEvakaPage
  }) => {
    await Fixture.serviceNeedOption({
      validPlacementType: 'DAYCARE',
      defaultOption: true,
      realizedOccupancyCoefficient: 2.0,
      realizedOccupancyCoefficientUnder3y: 3.0
    }).save()
    const area = await Fixture.careArea().save()
    const daycare = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: ['RESERVATIONS']
    }).save()
    const group = await Fixture.daycareGroup({ daycareId: daycare.id }).save()
    const employee = await Fixture.employee().unitSupervisor(daycare.id).save()
    const placementRange = new FiniteDateRange(
      LocalDate.of(2025, 1, 13),
      LocalDate.of(2025, 1, 17)
    )
    const child = await Fixture.person({
      dateOfBirth: placementRange.end.withYear(2022),
      ssn: null
    }).saveChild()
    const placement = await Fixture.placement({
      type: 'DAYCARE',
      childId: child.id,
      unitId: daycare.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: group.id,
      daycarePlacementId: placement.id,
      startDate: placementRange.start,
      endDate: placementRange.end
    }).save()

    const page = await newEvakaPage({
      mockedTime: placementRange.end.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await employeeLogin(page, employee)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    await unitPage.openCalendarPage()
    const weekCalendar = await unitPage.openWeekCalendar(group.id)
    await expect(weekCalendar.childReservations.getTotalCounts()).toHaveText([
      '1 (3,00)', // default service need option#realizedOccupancyCoefficientUnder3y
      '1 (3,00)', // default service need option#realizedOccupancyCoefficientUnder3y
      '1 (3,00)', // default service need option#realizedOccupancyCoefficientUnder3y
      '1 (3,00)', // default service need option#realizedOccupancyCoefficientUnder3y
      '1 (2,00)' // default service need option#realizedOccupancyCoefficient
    ])
  })
})

test.describe('Unit group calendar for shift care unit', () => {
  test('Employee can add two reservations for day and sees two rows', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'FULL' })
    const childReservations = (await openWeekCalendar()).childReservations

    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.selectRepetitionType('IRREGULAR')

    const startDate = mockedToday
    await reservationModal.startDate.fill(startDate.format())
    await reservationModal.endDate.fill(startDate.format())
    await reservationModal.setStartTime('00:00', 0)
    await reservationModal.setEndTime('12:00', 0)

    await reservationModal.addNewTimeRow(0)

    await reservationModal.setStartTime('20:00', 1)
    await reservationModal.setEndTime('23:59', 1)
    await reservationModal.save()

    await expect(
      childReservations.childReservationRows(child1Fixture.id)
    ).toHaveCount(2)
  })

  test('Irregular reservation over weekend without shift care', async ({
    evaka
  }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'NONE' })
    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations

    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.selectRepetitionType('IRREGULAR')

    const nextFriday = mockedToday.addDays(2)
    const nextWeekMonday = mockedToday.addDays(5)
    await reservationModal.startDate.fill(nextFriday.format())
    await reservationModal.endDate.fill(nextWeekMonday.format())
    await reservationModal.setStartTime('09:00', 0)
    await reservationModal.setEndTime('17:00', 0)
    await reservationModal.setStartTime('08:00', 1)
    await reservationModal.setEndTime('16:00', 1)
    await reservationModal.save()

    await expect(
      childReservations.reservationCells(child1Fixture.id, nextFriday).nth(0)
    ).toHaveText('09:00\n17:00', { useInnerText: true })
    await weekCalendar.nextWeekButton.click()
    await expect(
      childReservations
        .reservationCells(child1Fixture.id, nextWeekMonday)
        .nth(0)
    ).toHaveText('08:00\n16:00', { useInnerText: true })
  })

  test('Employee sees attendances along reservations', async ({ evaka }) => {
    await insertTestDataAndLogin(evaka, { childShiftCare: 'FULL' })
    const childReservations = (await openWeekCalendar()).childReservations

    const reservationModal = await childReservations.openReservationModal(
      child1Fixture.id
    )
    await reservationModal.selectRepetitionType('IRREGULAR')

    const startDate = mockedToday
    const arrived = LocalTime.of(8, 30)
    const departed = LocalTime.of(13, 30)

    await Fixture.childAttendance({
      childId: child1Fixture.id,
      unitId: testDaycare2.id,
      date: startDate,
      arrived,
      departed,
      modifiedAt: startDate.toHelsinkiDateTime(LocalTime.of(14, 0))
    }).save()

    await Fixture.childAttendance({
      childId: child1Fixture.id,
      unitId: testDaycare2.id,
      date: startDate,
      arrived: LocalTime.of(18, 15),
      departed: LocalTime.of(23, 59)
    }).save()
    await Fixture.childAttendance({
      childId: child1Fixture.id,
      unitId: testDaycare2.id,
      date: startDate.addDays(1),
      arrived: LocalTime.of(0, 0),
      departed: LocalTime.of(5, 30)
    }).save()

    await reservationModal.startDate.fill(startDate.format())
    await reservationModal.endDate.fill(startDate.format())
    await reservationModal.setStartTime('00:00', 0)
    await reservationModal.setEndTime('12:00', 0)

    await reservationModal.addNewTimeRow(0)

    await reservationModal.setStartTime('20:00', 1)
    await reservationModal.setEndTime('23:59', 1)

    await reservationModal.save()

    await expect(
      childReservations.childReservationRows(child1Fixture.id)
    ).toHaveCount(2)

    await expect
      .poll(() => childReservations.getReservation(startDate, 0))
      .toEqual(['00:00', '12:00'])
    await childReservations.assertReservationTooltipContains(
      child1Fixture.id,
      startDate,
      0,
      'Henkilökunnan tekemä merkintä'
    )
    await expect
      .poll(() => childReservations.getReservation(startDate, 1))
      .toEqual(['20:00', '23:59'])

    await expect
      .poll(() => childReservations.getAttendance(startDate, 0))
      .toEqual(['08:30', '13:30'])
    // an attendance from before the per-time markings shows its row-level modification
    await childReservations.assertAttendanceStartTooltip(
      child1Fixture.id,
      startDate,
      0,
      `Viimeksi muokattu ${startDate.format()} 14:00; muokkaaja: eVaka`
    )
    await expect
      .poll(() => childReservations.getAttendance(startDate, 1))
      .toEqual(['18:15', '23:59'])
    await expect
      .poll(() => childReservations.getAttendance(startDate.addDays(1), 0))
      .toEqual(['00:00', '05:30'])
    await expect
      .poll(() => childReservations.getAttendance(startDate.addDays(1), 1))
      .toEqual(['-', '-'])
  })

  test('Child with unknown presence on a holiday is counted into total if they have shift care', async ({
    newEvakaPage
  }) => {
    const serviceNeedOption = await Fixture.serviceNeedOption({
      realizedOccupancyCoefficient: 1,
      realizedOccupancyCoefficientUnder3y: 1.75
    }).save()
    const area = await Fixture.careArea().save()
    const daycare1 = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: ['RESERVATIONS'],
      shiftCareOperationTimes: [
        fullDayTimeRange,
        fullDayTimeRange,
        fullDayTimeRange,
        fullDayTimeRange,
        fullDayTimeRange,
        fullDayTimeRange,
        fullDayTimeRange
      ],
      shiftCareOpenOnHolidays: true
    }).save()
    const group1 = await Fixture.daycareGroup({
      daycareId: daycare1.id
    }).save()
    const employee = await Fixture.employee().unitSupervisor(daycare1.id).save()

    // mon-sun, fri is holiday
    const range = new FiniteDateRange(
      LocalDate.of(2024, 12, 2),
      LocalDate.of(2024, 12, 8)
    )

    // child1 in shift care, child2 not
    const child1 = await Fixture.person().saveChild()
    const child2 = await Fixture.person({ ssn: null }).saveChild()
    for (const child of [child1, child2]) {
      const placement = await Fixture.placement({
        childId: child.id,
        unitId: daycare1.id,
        startDate: range.start,
        endDate: range.end
      }).save()
      await Fixture.groupPlacement({
        daycareGroupId: group1.id,
        daycarePlacementId: placement.id,
        startDate: range.start,
        endDate: range.end
      }).save()
      await Fixture.serviceNeed({
        placementId: placement.id,
        startDate: range.start,
        endDate: range.end,
        optionId: serviceNeedOption.id,
        confirmedBy: evakaUserId(employee.id),
        shiftCare: child.id === child1.id ? 'FULL' : 'NONE'
      }).save()
    }

    const page = await newEvakaPage({
      mockedTime: range.start.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await employeeLogin(page, employee)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare1.id)
    await unitPage.openCalendarPage()
    const weekCalendar = await unitPage.openWeekCalendar(group1.id)
    await expect(weekCalendar.childReservations.getTotalCounts()).toHaveText([
      '2 (2,00)',
      '2 (2,00)',
      '2 (2,00)',
      '2 (2,00)',
      '1 (1,00)',
      '1 (1,00)',
      '1 (1,00)'
    ])
  })

  test('Can make reservations on weekend days when child has shift care', async ({
    evaka
  }) => {
    await testCareArea.save()
    await testDaycare.save()
    const careArea = await testCareArea2.save()
    daycare = await Fixture.daycare({
      ...testDaycare2,
      areaId: careArea.id
    }).save()

    unitSupervisor = await Fixture.employee().unitSupervisor(daycare.id).save()
    await createDefaultServiceNeedOptions()

    await Fixture.daycareGroup({
      id: groupId,
      daycareId: daycare.id,
      name: 'Testailijat'
    }).save()

    const child = await Fixture.person().saveChild()
    const placement = await Fixture.placement({
      childId: child.id,
      unitId: daycare.id,
      startDate: mockedToday,
      endDate: mockedToday.addWeeks(4)
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: groupId,
      daycarePlacementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    const serviceNeedOption = await Fixture.serviceNeedOption().save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate,
      optionId: serviceNeedOption.id,
      confirmedBy: evakaUserId(unitSupervisor.id),
      shiftCare: 'FULL'
    }).save()

    page = evaka
    await employeeLogin(page, unitSupervisor)

    const weekCalendar = await openWeekCalendar()
    const childReservations = weekCalendar.childReservations

    const saturday = mockedToday.addDays(3)
    const reservationModal = await childReservations.openReservationModal(
      child.id
    )
    await reservationModal.selectRepetitionType('IRREGULAR')
    await reservationModal.startDate.fill(saturday.format())
    await reservationModal.endDate.fill(saturday.format())
    await reservationModal.setStartTime('10:00', 0)
    await reservationModal.setEndTime('16:00', 0)
    await reservationModal.save()

    await weekCalendar.changeWeekToDate(saturday)
    await expect(
      childReservations.reservationCells(child.id, saturday).nth(0)
    ).toHaveText('10:00\n16:00', { useInnerText: true })
  })
})
