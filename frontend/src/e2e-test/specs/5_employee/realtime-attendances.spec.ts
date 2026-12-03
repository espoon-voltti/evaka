// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type {
  GroupId,
  PlacementId
} from 'lib-common/generated/api-types/shared'
import type HelsinkiDateTime from 'lib-common/helsinki-date-time'
import { evakaUserId, randomId } from 'lib-common/id-type'
import type { JsonOf } from 'lib-common/json'
import LocalDate from 'lib-common/local-date'
import LocalTime from 'lib-common/local-time'
import type {
  DeepPartial,
  EmployeeCustomizations
} from 'lib-customizations/types'

import {
  testCareArea2,
  testDaycare2,
  Fixture,
  familyWithTwoGuardians,
  testDaycare
} from '../../dev-api/fixtures'
import {
  createDefaultServiceNeedOptions,
  resetServiceState
} from '../../generated/api-clients'
import type {
  DevCareArea,
  DevDaycare,
  DevEmployee,
  DevPerson,
  StaffAttendancePlanId
} from '../../generated/api-types'
import type { UnitCalendarPage } from '../../pages/employee/units/unit'
import { UnitPage } from '../../pages/employee/units/unit'
import type { UnitStaffAttendancesTable } from '../../pages/employee/units/unit-calendar-page-base'
import { expect, test, type NewEvakaPage } from '../../playwright'
import type { Page } from '../../utils/page'
import { employeeLogin } from '../../utils/user'

let unitPage: UnitPage
let calendarPage: UnitCalendarPage
let child1Fixture: DevPerson
let child1DaycarePlacementId: PlacementId
let careArea: DevCareArea
let daycare: DevDaycare
let unitSupervisor: DevEmployee
let nonGroupStaff: DevEmployee
let groupStaff: DevEmployee

const mockedToday = LocalDate.of(2022, 3, 30)
const placementStartDate = mockedToday.subWeeks(4)
const placementEndDate = mockedToday.addWeeks(4)
const groupId = randomId<GroupId>()
const groupId2 = randomId<GroupId>()

test.use({
  viewport: { width: 1440, height: 720 },
  evakaOptions: {
    mockedTime: mockedToday.toHelsinkiDateTime(LocalTime.of(18, 0))
  }
})

test.beforeEach(async () => {
  await resetServiceState()

  await familyWithTwoGuardians.save()
  careArea = await testCareArea2.save()
  daycare = await Fixture.daycare({
    ...testDaycare2,
    areaId: careArea.id,
    enabledPilotFeatures: ['REALTIME_STAFF_ATTENDANCE']
  }).save()

  unitSupervisor = await Fixture.employee({
    email: 'essi.esimies@evaka.test',
    firstName: 'Essi',
    lastName: 'Esimies'
  })
    .unitSupervisor(daycare.id)
    .save()

  await createDefaultServiceNeedOptions()

  await Fixture.daycareGroup({
    id: groupId,
    daycareId: daycare.id,
    name: 'Testailijat'
  }).save()

  await Fixture.daycareGroup({
    id: groupId2,
    daycareId: daycare.id,
    name: 'Testailijat 2'
  }).save()

  child1Fixture = familyWithTwoGuardians.children[0]
  child1DaycarePlacementId = randomId()
  await Fixture.placement({
    id: child1DaycarePlacementId,
    childId: child1Fixture.id,
    unitId: daycare.id,
    startDate: placementStartDate,
    endDate: placementEndDate
  }).save()

  await Fixture.groupPlacement({
    daycareGroupId: groupId,
    daycarePlacementId: child1DaycarePlacementId,
    startDate: placementStartDate,
    endDate: placementEndDate
  }).save()

  groupStaff = await Fixture.employee({
    email: 'kalle.kasvattaja@evaka.test',
    firstName: 'Kalle',
    lastName: 'Kasvattaja'
  })
    .staff(daycare.id)
    .groupAcl(groupId)
    .groupAcl(groupId2)
    .save()
  nonGroupStaff = await Fixture.employee({
    email: 'kaisa.kasvattaja@evaka.test',
    firstName: 'Kaisa',
    lastName: 'Kasvattaja'
  })
    .staff(daycare.id)
    .save()

  await Fixture.staffOccupancyCoefficient(daycare.id, groupStaff.id).save()
})

test.describe('Realtime staff attendances', () => {
  let page: Page

  test.beforeEach(async ({ evaka }) => {
    page = evaka
    await employeeLogin(page, unitSupervisor)
  })

  const openCalendar = async (): Promise<UnitCalendarPage> => {
    unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    return await unitPage.openCalendarPage()
  }

  test('Occupancy graph', async () => {
    await Fixture.realtimeStaffAttendance({
      employeeId: groupStaff.id,
      groupId,
      arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
      departed: null
    }).save()

    calendarPage = await openCalendar()
    await calendarPage.occupancies.assertGraphIsVisible()
    await calendarPage.selectGraphMode('REALIZED')
    await calendarPage.setFilterStartDate(LocalDate.of(2022, 3, 1))
    await calendarPage.occupancies.assertGraphHasNoData()
  })

  test.describe('Group selection: staff', () => {
    let staffAttendances: UnitStaffAttendancesTable

    test.beforeEach(async () => {
      calendarPage = await openCalendar()
      await calendarPage.selectGroup('staff')
      staffAttendances = calendarPage.staffAttendances
    })

    test('The staff attendances table shows all unit staff', async () => {
      await expect(staffAttendances.staffNames).toHaveText(
        [nonGroupStaff, groupStaff].map(staffName)
      )
    })

    test('The icon tells whether a staff member is counted in occupancy or not', async () => {
      await staffAttendances.assertPositiveOccupancyCoefficientCount(1)
      await staffAttendances.assertZeroOccupancyCoefficientCount(1)
    })

    test('Sunday entries are shown in the calendar', async () => {
      await Fixture.realtimeStaffAttendance({
        employeeId: nonGroupStaff.id,
        groupId,
        arrived: mockedToday.subDays(3).toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.subDays(3).toHelsinkiDateTime(LocalTime.of(15, 0))
      }).save()

      await calendarPage.changeWeekToDate(mockedToday.subWeeks(1))
      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 6,
        attendances: [['07:00', '15:00']]
      })
    })

    test('The automatic-departures banner is hidden when there are no automatic departures', async () => {
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(15, 0)),
        departedAutomatically: false
      }).save()

      await expect(staffAttendances.automaticDeparturesBanner).toBeHidden()
    })
  })

  test.describe('Group staff attendances', () => {
    test('Attendance is shown on week view and day modal', async () => {
      await Fixture.staffAttendancePlan({
        id: randomId<StaffAttendancePlanId>(),
        employeeId: groupStaff.id,
        startTime: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        endTime: mockedToday.toHelsinkiDateTime(LocalTime.of(12, 0))
      }).save()

      await Fixture.staffAttendancePlan({
        id: randomId<StaffAttendancePlanId>(),
        employeeId: groupStaff.id,
        startTime: mockedToday.toHelsinkiDateTime(LocalTime.of(14, 0)),
        endTime: mockedToday.toHelsinkiDateTime(LocalTime.of(15, 0)),
        description: 'Iltavuoro'
      }).save()

      // Starts after the current time, so it is not counted in the planned hours
      await Fixture.staffAttendancePlan({
        id: randomId<StaffAttendancePlanId>(),
        employeeId: groupStaff.id,
        startTime: mockedToday.toHelsinkiDateTime(LocalTime.of(19, 0)),
        endTime: mockedToday.toHelsinkiDateTime(LocalTime.of(21, 0))
      }).save()

      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        type: 'OVERTIME',
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 3)),
        departed: null
      }).save()

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 2,
        name: staffName(groupStaff),
        plannedAttendances: [
          ['07:00', '12:00'],
          ['14:00', '15:00'],
          ['19:00', '21:00']
        ],
        attendances: [['07:03', '–']]
      })

      const modal = await staffAttendances.openDetails(0, mockedToday)

      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '07:00 – 12:00\n14:00 – 15:00 (Iltavuoro)\n19:00 – 21:00',
          realized: '07:03 –',
          hours: '10:57 (+4:57)'
        })
    })

    test('An attendance and a plan that end at midnight are shown only on their start date', async () => {
      const monday = mockedToday.subDays(2)
      await Fixture.staffAttendancePlan({
        id: randomId<StaffAttendancePlanId>(),
        employeeId: groupStaff.id,
        startTime: monday.toHelsinkiDateTime(LocalTime.of(16, 0)),
        endTime: monday.addDays(1).startOfDay()
      }).save()

      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: monday.toHelsinkiDateTime(LocalTime.of(17, 0)),
        departed: monday.addDays(1).startOfDay()
      }).save()

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 0,
        plannedAttendances: [['16:00', '00:00']],
        attendances: [['17:00', '00:00']]
      })
      const tuesdayCell = staffAttendances.findByDataQa(
        `attendance-${monday.addDays(1).formatIso()}-0`
      )
      await expect(
        tuesdayCell.findAllByDataQa('planned-attendance-start')
      ).toHaveCount(0)
      await expect(tuesdayCell.findAllByDataQa('arrival-time')).toHaveCount(0)

      const modal = await staffAttendances.openDetails(0, monday)
      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '16:00 – 00:00',
          realized: '17:00 – 00:00',
          hours: '7:00 (-1:00)'
        })
    })

    test('Employee without group ACL is shown if they have attendances', async () => {
      await Fixture.realtimeStaffAttendance({
        employeeId: nonGroupStaff.id,
        groupId,
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(12, 15))
      }).save()

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 2,
        name: staffName(nonGroupStaff),
        attendances: [['07:00', '12:15']]
      })
    })

    test('Staff can edit only own attendances', async () => {
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(8, 0)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(15, 30))
      }).save()

      await Fixture.realtimeStaffAttendance({
        employeeId: nonGroupStaff.id,
        groupId,
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(12, 15))
      }).save()

      await employeeLogin(page, groupStaff)

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 2,
        name: staffName(nonGroupStaff),
        attendances: [['07:00', '12:15']]
      })
      await staffAttendances.assertOpenDetailsVisible(0, mockedToday, false)

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        name: staffName(groupStaff),
        attendances: [['08:00', '15:30']]
      })

      await staffAttendances.assertOpenDetailsVisible(1, mockedToday, true)
    })

    test('Automatically closed attendance is indicated and cleared on edit', async () => {
      const yesterday = mockedToday.subDays(1)

      const otherGroupStaff = await Fixture.employee({
        email: 'raija.raivo@evaka.test',
        firstName: 'Raija',
        lastName: 'Raivo',
        roles: []
      })
        .staff(daycare.id)
        .groupAcl(groupId)
        .groupAcl(groupId2)
        .save()

      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        type: 'OVERTIME',
        arrived: yesterday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: yesterday.toHelsinkiDateTime(LocalTime.of(20, 0)),
        departedAutomatically: true,
        modifiedAt: null,
        modifiedBy: null
      }).save()

      const markedTodayBySupervisor = {
        modifiedAt: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        modifiedBy: evakaUserId(unitSupervisor.id)
      }

      await Fixture.realtimeStaffAttendance({
        employeeId: otherGroupStaff.id,
        groupId,
        type: 'OVERTIME',
        arrived: yesterday.toHelsinkiDateTime(LocalTime.of(8, 0)),
        departed: yesterday.toHelsinkiDateTime(LocalTime.of(16, 0)),
        departedAutomatically: false,
        ...markedTodayBySupervisor
      }).save()

      await Fixture.realtimeStaffAttendance({
        employeeId: otherGroupStaff.id,
        groupId,
        type: 'OVERTIME',
        arrived: yesterday.subDays(1).toHelsinkiDateTime(LocalTime.of(20, 0)),
        departed: yesterday.toHelsinkiDateTime(LocalTime.of(6, 0)),
        departedAutomatically: false,
        ...markedTodayBySupervisor
      }).save()

      await Fixture.realtimeStaffAttendance({
        employeeId: otherGroupStaff.id,
        groupId,
        type: 'OVERTIME',
        arrived: yesterday.subDays(1).toHelsinkiDateTime(LocalTime.of(9, 0)),
        departed: yesterday.subDays(1).toHelsinkiDateTime(LocalTime.of(15, 0)),
        departedAutomatically: false,
        modifiedAt: null,
        modifiedBy: null
      }).save()

      await Fixture.staffAttendancePlan({
        id: randomId<StaffAttendancePlanId>(),
        employeeId: otherGroupStaff.id,
        startTime: yesterday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        endTime: yesterday.toHelsinkiDateTime(LocalTime.of(15, 0))
      }).save()

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 1,
        name: staffName(otherGroupStaff),
        attendances: [
          ['→', '06:00*'],
          ['08:00*', '16:00*']
        ]
      })
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 0,
        name: staffName(otherGroupStaff),
        attendances: [
          ['09:00', '15:00'],
          ['20:00*', '→']
        ]
      })
      await staffAttendances.assertArrivalTimeTooltip(
        1,
        yesterday,
        '*Merkintä luotu 30.03.2022 07:00, Esimies Essi',
        1
      )

      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 1,
        name: staffName(groupStaff),
        attendances: [['07:00', '20:00']]
      })

      await expect(staffAttendances.automaticDeparturesBanner).toHaveText(
        '1 läsnäolojen automaattikatkaisua tällä viikolla.'
      )
      await expect(
        staffAttendances.departedAutomaticallyIcon(0, yesterday)
      ).toBeVisible()

      await staffAttendances.assertDepartureTimeTooltip(
        0,
        yesterday,
        'Automaattikatkaistu'
      )

      const modal = await staffAttendances.openDetails(0, yesterday)
      await expect(modal.departedAutomaticallyTime(0)).toHaveText('20:00')
      await expect(modal.departedAutomaticallyLabel(0)).toHaveText(
        'Automaattikatkaistu'
      )
      await modal.setDepartureTime(0, '15:00')
      await modal.save()
      await staffAttendances.assertTableRow({
        rowIx: 0,
        nth: 1,
        name: staffName(groupStaff),
        attendances: [['07:00', '15:00*']]
      })
      await staffAttendances.assertDepartureTimeTooltip(
        0,
        yesterday,
        '*Muokattu 30.03.2022 18:00, Esimies Essi'
      )
    })

    test('The banner in group view counts only attendances of the selected group', async () => {
      const yesterday = mockedToday.subDays(1)

      const group2Staff = await Fixture.employee({
        email: 'gerda.group2@evaka.test',
        firstName: 'Gerda',
        lastName: 'Group2',
        roles: []
      })
        .staff(daycare.id)
        .groupAcl(groupId2)
        .save()

      // Auto-departure in groupId — should be counted.
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        type: 'PRESENT',
        arrived: yesterday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: yesterday.toHelsinkiDateTime(LocalTime.of(20, 0)),
        departedAutomatically: true,
        modifiedAt: null,
        modifiedBy: null
      }).save()

      // Auto-departure in groupId2 — should NOT be counted when groupId is selected.
      await Fixture.realtimeStaffAttendance({
        employeeId: group2Staff.id,
        groupId: groupId2,
        type: 'PRESENT',
        arrived: yesterday.toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: yesterday.toHelsinkiDateTime(LocalTime.of(20, 0)),
        departedAutomatically: true,
        modifiedAt: null,
        modifiedBy: null
      }).save()

      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      const staffAttendances = calendarPage.staffAttendances

      await expect(staffAttendances.automaticDeparturesBanner).toHaveText(
        '1 läsnäolojen automaattikatkaisua tällä viikolla.'
      )

      await calendarPage.selectGroup('staff')
      await expect(staffAttendances.automaticDeparturesBanner).toHaveText(
        '2 läsnäolojen automaattikatkaisua tällä viikolla.'
      )
    })
  })

  test.describe('Details modal', () => {
    let staffAttendances: UnitStaffAttendancesTable

    async function prepareTest({
      arrived,
      attendedGroupId = groupId,
      markedAt
    }: {
      arrived: HelsinkiDateTime
      attendedGroupId?: GroupId
      markedAt?: HelsinkiDateTime
    }) {
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId: attendedGroupId,
        arrived,
        departed: null,
        ...(markedAt
          ? { modifiedAt: markedAt, modifiedBy: evakaUserId(unitSupervisor.id) }
          : {})
      }).save()
      calendarPage = await openCalendar()
      await calendarPage.selectGroup('staff')
      staffAttendances = calendarPage.staffAttendances
    }

    test('An existing entry can be edited', async () => {
      await prepareTest({
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      let modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.setDepartureTime(0, '15:00')
      await modal.assertHasStaffOccupancyEffectChecked(true)
      await modal.checkHasStaffOccupancyEffect(false)
      await modal.save()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        attendances: [['07:00', '15:00']]
      })

      modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.assertHasStaffOccupancyEffectChecked(false)

      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '–',
          realized: '07:00 – 15:00',
          hours: '8:00'
        })
    })

    test('An existing overnight entry can only be edited through arrival date', async () => {
      // Arrival recorded on the date the attendance ends, so it is not a late marking
      await prepareTest({
        arrived: mockedToday.subDays(1).toHelsinkiDateTime(LocalTime.of(21, 0)),
        markedAt: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      let modal = await staffAttendances.openDetails(1, mockedToday.subDays(1))
      await modal.setDepartureTime(0, '09:00')
      await modal.save()

      modal = await staffAttendances.openDetails(1, mockedToday.subDays(1))
      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '–',
          realized: '21:00 – →',
          hours: '3:00'
        })
      await expect(modal.continuationAttendance).toBeHidden()
      await modal.close()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 1,
        attendances: [['21:00', '→']]
      })
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        attendances: [['→', '09:00']]
      })
      await staffAttendances.assertArrivalTimeTooltip(
        1,
        mockedToday,
        `Merkintä luotu 30.03.2022 18:00, ${staffName(unitSupervisor)}`
      )

      modal = await staffAttendances.openDetails(1, mockedToday)
      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '–',
          realized: '→ – 09:00',
          hours: '9:00'
        })
      await expect(modal.continuationAttendance).toHaveText(
        '21:00\n–\n09:00*',
        { useInnerText: true }
      )
    })

    test('If departure is earlier than arrival, departure is on the next day', async () => {
      const arrivalDate = mockedToday.subDays(1)
      await prepareTest({
        arrived: arrivalDate.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      let modal = await staffAttendances.openDetails(1, arrivalDate)
      await modal.setDepartureTime(0, '06:00')
      await modal.save()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 1,
        attendances: [['07:00', '→']]
      })
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        attendances: [['→', '06:00']]
      })

      modal = await staffAttendances.openDetails(1, arrivalDate)
      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '–',
          realized: '07:00 – →',
          hours: '17:00'
        })
    })

    test('Multiple new entries can be added', async () => {
      await prepareTest({
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      let modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.setDepartureTime(0, '12:00')
      await modal.addNewAttendance()
      await modal.setType(1, 'TRAINING')

      // Bug check: reset group if type does not require one
      await modal.setType(1, 'PRESENT')
      await modal.setGroup(1, groupId)
      await modal.setType(1, 'TRAINING')

      await modal.setArrivalTime(1, '12:00')
      await modal.setDepartureTime(1, '13:00')
      await modal.addNewAttendance()
      await modal.setGroup(2, groupId)
      await modal.setType(2, 'PRESENT')
      await modal.setArrivalTime(2, '13:00')
      await modal.setDepartureTime(2, '14:30')
      await modal.addNewAttendance()
      await modal.setType(3, 'OTHER_WORK')
      await modal.setArrivalTime(3, '14:30')
      await modal.setDepartureTime(3, '15:00')
      await modal.save()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        attendances: [
          ['07:00', '12:00'],
          ['12:00', '13:00'],
          ['13:00', '14:30'],
          ['14:30', '15:00']
        ]
      })

      modal = await staffAttendances.openDetails(1, mockedToday)
      await expect
        .poll(() => modal.summary())
        .toEqual({
          plan: '–',
          realized: '07:00 – 15:00',
          hours: '8:00'
        })
    })

    test('Gaps in attendances are warned about', async () => {
      await prepareTest({
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      const modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.setDepartureTime(0, '12:00')
      await modal.addNewAttendance()
      await modal.setGroup(1, groupId)
      await modal.setType(1, 'TRAINING')
      await modal.setArrivalTime(1, '12:30')
      await modal.setDepartureTime(1, '13:00')
      await modal.addNewAttendance()
      await modal.setGroup(2, groupId)
      await modal.setType(2, 'PRESENT')
      await modal.setArrivalTime(2, '13:20')
      await modal.setDepartureTime(2, '14:30')

      await expect(modal.gapWarning(1)).toHaveText(
        'Kirjaus puuttuu välillä 12:00 – 12:30'
      )
      await expect(modal.gapWarning(2)).toHaveText(
        'Kirjaus puuttuu välillä 13:00 – 13:20'
      )
    })

    test('Departure time is required when editing days that are not today', async () => {
      await prepareTest({
        arrived: mockedToday.subDays(1).toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      const modal = await staffAttendances.openDetails(
        1,
        mockedToday.subDays(1)
      )
      await modal.setArrivalTime(0, '08:00')
      await expect(modal.departureTimeInfo(0)).toHaveText('Pakollinen tieto')
    })

    test('Departure time is NOT required when editing today', async () => {
      await prepareTest({
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      })

      const modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.setArrivalTime(0, '')
      await expect(modal.arrivalTimeInfo(0)).toHaveText('Pakollinen tieto')
      await modal.assertDepartureTimeInfoHidden(0)
    })

    test('If there is an open arrival on earlier day, new arrival cannot be marked', async () => {
      await prepareTest({
        arrived: mockedToday.subDays(2).toHelsinkiDateTime(LocalTime.of(21, 0))
      })

      const modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.newAttendanceButton.assertDisabled(true)
      await expect(modal.openAttendanceWarning).toBeVisible()
    })

    test('If there is open attendance entry for yesterday in another unit, warning is visible', async () => {
      const anotherDaycare = await Fixture.daycare({
        ...testDaycare,
        areaId: careArea.id,
        enabledPilotFeatures: ['REALTIME_STAFF_ATTENDANCE']
      }).save()

      const anotherGroupId = randomId<GroupId>()
      await Fixture.daycareGroup({
        id: anotherGroupId,
        daycareId: anotherDaycare.id,
        name: 'Toiset testailijat'
      }).save()
      await prepareTest({
        arrived: mockedToday.subDays(1).toHelsinkiDateTime(LocalTime.of(21, 0)),
        attendedGroupId: anotherGroupId
      })

      const modal = await staffAttendances.openDetails(1, mockedToday)
      await expect(modal.openAttendanceInAnotherUnitWarning).toBeVisible()
    })

    test('Overnight entry overlapping with next day attendance in the same unit is warned about', async () => {
      const date = mockedToday.subDays(1)
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(6, 45)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0))
      }).save()
      calendarPage = await openCalendar()
      await calendarPage.selectGroup('staff')
      staffAttendances = calendarPage.staffAttendances

      const modal = await staffAttendances.openDetails(1, date)
      await modal.addNewAttendance()
      await modal.setGroup(0, groupId2)
      await modal.setArrivalTime(0, '23:00')
      await modal.setDepartureTime(0, '06:50')
      await expect(modal.departureTimeInfo(0)).toHaveText('Tarkista')
      await expect(modal.overlappingAttendanceWarning).toContainText(
        'Testailijat: 06:45 – 07:00'
      )
      await modal.saveButton.assertDisabled(true)

      await modal.setDepartureTime(0, '06:45')
      await modal.save()
    })

    test('Overlap not visible in the modal is reported when saving', async () => {
      const sunday = mockedToday.subDays(3)
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: sunday.toHelsinkiDateTime(LocalTime.of(10, 0)),
        departed: sunday.toHelsinkiDateTime(LocalTime.of(12, 0))
      }).save()
      await Fixture.realtimeStaffAttendance({
        employeeId: groupStaff.id,
        groupId,
        arrived: mockedToday.subDays(2).toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.subDays(2).toHelsinkiDateTime(LocalTime.of(9, 0))
      }).save()
      calendarPage = await openCalendar()
      await calendarPage.selectGroup('staff')
      await calendarPage.changeWeekToDate(sunday)
      staffAttendances = calendarPage.staffAttendances

      const modal = await staffAttendances.openDetails(1, sunday)
      await modal.addNewAttendance()
      await modal.setGroup(1, groupId)
      await modal.setArrivalTime(1, '22:00')
      await modal.setDepartureTime(1, '08:00')
      await expect(modal.overlappingAttendanceSaveError).toBeHidden()
      await modal.saveButton.click()
      await expect(modal.overlappingAttendanceSaveError).toBeVisible()

      await modal.setDepartureTime(1, '07:00')
      await expect(modal.overlappingAttendanceSaveError).toBeHidden()
      await modal.save()
    })

    test.describe('Attendances in another unit', () => {
      let anotherDaycare: DevDaycare
      const anotherGroupId = randomId<GroupId>()

      test.beforeEach(async () => {
        anotherDaycare = await Fixture.daycare({
          ...testDaycare,
          areaId: careArea.id,
          enabledPilotFeatures: ['REALTIME_STAFF_ATTENDANCE']
        }).save()
        await Fixture.daycareGroup({
          id: anotherGroupId,
          daycareId: anotherDaycare.id,
          name: 'Toiset testailijat'
        }).save()
      })

      test('Attendances in another unit are shown and overlapping entry cannot be saved', async () => {
        const date = mockedToday.subWeeks(1)
        await Fixture.realtimeStaffAttendance({
          employeeId: groupStaff.id,
          groupId: anotherGroupId,
          arrived: date.toHelsinkiDateTime(LocalTime.of(7, 0)),
          departed: date.toHelsinkiDateTime(LocalTime.of(9, 0))
        }).save()
        calendarPage = await openCalendar()
        await calendarPage.selectGroup('staff')
        await calendarPage.changeWeekToDate(date)
        staffAttendances = calendarPage.staffAttendances

        const modal = await staffAttendances.openDetails(1, date)
        await expect(modal.attendancesInOtherUnits).toContainText(
          `${anotherDaycare.name}: 07:00 – 09:00`
        )

        await modal.addNewAttendance()
        await modal.setGroup(0, groupId)
        await modal.setArrivalTime(0, '08:00')
        await modal.setDepartureTime(0, '12:00')
        await expect(modal.arrivalTimeInfo(0)).toHaveText('Tarkista')
        await modal.saveButton.assertDisabled(true)
        await expect(modal.overlappingAttendanceWarning).toBeHidden()

        await modal.setArrivalTime(0, '09:00')
        await modal.save()

        await staffAttendances.assertTableRow({
          rowIx: 1,
          nth: 2,
          attendances: [['09:00*', '12:00*']]
        })
      })

      test('Overnight entry overlapping with next day attendance in another unit is warned about', async () => {
        const date = mockedToday.subDays(1)
        await Fixture.realtimeStaffAttendance({
          employeeId: groupStaff.id,
          groupId: anotherGroupId,
          arrived: mockedToday.toHelsinkiDateTime(LocalTime.of(7, 0)),
          departed: mockedToday.toHelsinkiDateTime(LocalTime.of(9, 0))
        }).save()
        calendarPage = await openCalendar()
        await calendarPage.selectGroup('staff')
        staffAttendances = calendarPage.staffAttendances

        const modal = await staffAttendances.openDetails(1, date)
        await expect(modal.attendancesInOtherUnits).toBeHidden()

        await modal.addNewAttendance()
        await modal.setGroup(0, groupId)
        await modal.setArrivalTime(0, '22:00')
        await modal.setDepartureTime(0, '08:00')
        await expect(modal.departureTimeInfo(0)).toHaveText('Tarkista')
        await expect(modal.overlappingAttendanceWarning).toContainText(
          `${anotherDaycare.name}: 07:00 – 09:00`
        )
        await modal.saveButton.assertDisabled(true)
      })
    })
  })

  test.describe('Staff count sums in the table', () => {
    let staffAttendances: UnitStaffAttendancesTable

    test.beforeEach(async () => {
      const times: [number, number, number][] = [
        [0, 12, 15],
        [4, 9, 10],
        [5, 10, 13]
      ]
      for (const [day, arrivalHour, departureHour] of times) {
        await Fixture.realtimeStaffAttendance({
          employeeId: groupStaff.id,
          groupId,
          arrived: mockedToday
            .addDays(day)
            .toHelsinkiDateTime(LocalTime.of(arrivalHour, 0)),
          departed: mockedToday
            .addDays(day)
            .toHelsinkiDateTime(LocalTime.of(departureHour, 0))
        }).save()
      }

      // This employee has no group ACLs, but should still be included in totals
      await Fixture.realtimeStaffAttendance({
        employeeId: nonGroupStaff.id,
        groupId,
        arrived: mockedToday.subDays(1).toHelsinkiDateTime(LocalTime.of(7, 0)),
        departed: mockedToday.toHelsinkiDateTime(LocalTime.of(15, 0))
      }).save()

      calendarPage = await openCalendar()
      staffAttendances = calendarPage.staffAttendances
    })

    test('Total staff counts', async () => {
      await calendarPage.selectGroup(groupId2)
      await expect(staffAttendances.personCountSum(0)).toHaveText('– hlö')

      await calendarPage.selectGroup(groupId)
      await expect(staffAttendances.personCountSum(0)).toHaveText('– hlö')
      await expect(staffAttendances.personCountSum(1)).toHaveText('1 hlö')
      await expect(staffAttendances.personCountSum(2)).toHaveText('2 hlö')
      await expect(staffAttendances.personCountSum(3)).toHaveText('– hlö')
      await expect(staffAttendances.personCountSum(4)).toHaveText('– hlö')
      await expect(staffAttendances.personCountSum(5)).toHaveText('– hlö')
    })
  })

  test.describe('External staff members', () => {
    let staffAttendances: UnitStaffAttendancesTable

    test.beforeEach(async () => {
      calendarPage = await openCalendar()
      await calendarPage.selectGroup(groupId)
      staffAttendances = calendarPage.staffAttendances
    })

    test('Can an add and modify an external', async () => {
      const addPersonModal = await calendarPage.clickAddPersonButton()
      await addPersonModal.setArrivalDate(mockedToday.format())
      await addPersonModal.setArrivalTime('11:00')
      await addPersonModal.typeName('Sijainen Saija')
      await addPersonModal.selectGroup(groupId)
      await addPersonModal.setStaffOccupancyEffect(false)

      await addPersonModal.save()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        name: 'Sijainen Saija',
        attendances: [['11:00', '–']],
        hasStaffOccupancyEffect: false
      })

      let modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.setDepartureTime(0, '13:00')
      await modal.save()

      await expect(staffAttendances.rows).toHaveCount(2)
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        name: 'Sijainen Saija',
        attendances: [['11:00', '13:00']],
        hasStaffOccupancyEffect: false
      })

      modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.removeAttendance(0)
      await modal.save()

      await expect(staffAttendances.rows).toHaveCount(1)
    })

    test('Can an add multiple entries to an external', async () => {
      const addPersonModal = await calendarPage.clickAddPersonButton()
      await addPersonModal.setArrivalDate(mockedToday.subDays(2).format())
      await addPersonModal.setArrivalTime('11:00')
      await addPersonModal.setDepartureTime('13:00')
      await addPersonModal.typeName('Sijainen Saija')
      await addPersonModal.setStaffOccupancyEffect(false)
      await addPersonModal.selectGroup(groupId)

      await addPersonModal.save()

      let modal = await staffAttendances.openDetails(1, mockedToday.subDays(1))
      await modal.addNewAttendance()
      await modal.setArrivalTime(0, '08:00')
      await modal.setDepartureTime(0, '12:30')
      await modal.save()

      modal = await staffAttendances.openDetails(1, mockedToday)
      await modal.addNewAttendance()
      await modal.setArrivalTime(0, '09:00')
      await modal.setDepartureTime(0, '17:30')
      await modal.save()

      await expect(staffAttendances.rows).toHaveCount(2)
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 0,
        name: 'Sijainen Saija',
        attendances: [['11:00*', '13:00*']],
        hasStaffOccupancyEffect: false
      })
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 1,
        attendances: [['08:00*', '12:30*']]
      })
      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        attendances: [['09:00', '17:30']]
      })
    })

    test('Can an add new external with arrival and departure times', async () => {
      const addPersonModal = await calendarPage.clickAddPersonButton()
      await addPersonModal.setArrivalDate(mockedToday.format())
      await addPersonModal.setArrivalTime('11:00')
      await addPersonModal.setDepartureTime('16:00')
      await addPersonModal.typeName('Sijainen Saija')
      await addPersonModal.selectGroup(groupId)
      await addPersonModal.setStaffOccupancyEffect(true)
      await addPersonModal.save()

      await staffAttendances.assertTableRow({
        rowIx: 1,
        nth: 2,
        name: 'Sijainen Saija',
        attendances: [['11:00', '16:00']],
        hasStaffOccupancyEffect: true
      })
    })

    test('Cannot add new external with invalid data', async () => {
      const addPersonModal = await calendarPage.clickAddPersonButton()
      await addPersonModal.setArrivalDate(mockedToday.format())
      await addPersonModal.setArrivalTime('9:99')
      await addPersonModal.typeName('S')
      await addPersonModal.selectGroup(groupId)

      await addPersonModal.timeErrorVisible()
      await addPersonModal.nameErrorVisible()
    })
  })
})

test.describe('Realtime staff attendance customizations', () => {
  const openStaffAttendanceDetailsModal = async (
    newEvakaPage: NewEvakaPage,
    employeeCustomizations?: DeepPartial<JsonOf<EmployeeCustomizations>>
  ) => {
    const page = await newEvakaPage({
      viewport: { width: 1440, height: 720 },
      employeeCustomizations
    })
    await employeeLogin(page, unitSupervisor)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(daycare.id)
    const calendarPage = await unitPage.openCalendarPage()
    await calendarPage.selectGroup('staff')
    const staffAttendances = calendarPage.staffAttendances
    return await staffAttendances.openDetails(1, mockedToday)
  }

  test('staff attendance types can be customized', async ({ newEvakaPage }) => {
    const modal = await openStaffAttendanceDetailsModal(newEvakaPage, {
      additionalStaffAttendanceTypes: ['TRAINING', 'SICKNESS']
    })
    await modal.addNewAttendance()
    const typeSelect = await modal.typeSelect(0)
    await typeSelect.assertOptions(['Läsnä', 'Koulutus', 'Muu syy (oma)'])
  })
})

function staffName(employeeDetail: DevEmployee): string {
  return `${employeeDetail.lastName} ${employeeDetail.firstName}`
}
