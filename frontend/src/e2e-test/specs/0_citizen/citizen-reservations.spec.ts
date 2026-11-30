// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import zip from 'lodash/zip'

import type { FeatureFlags } from 'lib-common/feature-flags'
import FiniteDateRange from 'lib-common/finite-date-range'
import type { PlacementType } from 'lib-common/generated/api-types/placement'
import type {
  DaycareId,
  PlacementId
} from 'lib-common/generated/api-types/shared'
import type HelsinkiDateTime from 'lib-common/helsinki-date-time'
import { evakaUserId } from 'lib-common/id-type'
import LocalDate from 'lib-common/local-date'
import LocalTime from 'lib-common/local-time'
import TimeRange from 'lib-common/time-range'
import type { DeepPartial } from 'lib-customizations/types'

import {
  testCareArea2,
  testCareArea,
  testDaycare2,
  testDaycare,
  testChild2,
  testAdult,
  Fixture,
  systemInternalUser,
  testChild,
  testChildRestricted,
  preschoolTerm2021
} from '../../dev-api/fixtures'
import {
  createDefaultServiceNeedOptions,
  getAbsences,
  resetServiceState,
  terminatePlacement
} from '../../generated/api-clients'
import type { DevPerson } from '../../generated/api-types'
import CitizenNotificationsPage from '../../pages/citizen/citizen-app-notifications'
import CitizenCalendarPage from '../../pages/citizen/citizen-calendar'
import { test, expect } from '../../playwright'
import type { NewEvakaPage } from '../../playwright'
import type { Page } from '../../utils/page'
import type { EnvType } from '../../utils/page'
import { enduserLogin } from '../../utils/user'

const today = LocalDate.of(2022, 1, 5)

async function openCalendarPage(
  newEvakaPage: NewEvakaPage,
  envType: EnvType,
  options?: {
    featureFlags?: DeepPartial<FeatureFlags>
    mockedTime?: HelsinkiDateTime
  }
) {
  const viewport =
    envType === 'mobile'
      ? { width: 375, height: 812 }
      : { width: 1920, height: 1080 }

  const page = await newEvakaPage({
    viewport,
    mockedTime:
      options?.mockedTime ?? today.toHelsinkiDateTime(LocalTime.of(12, 0)),
    citizenCustomizations: {
      featureFlags: options?.featureFlags
    }
  })
  await enduserLogin(page, testAdult, '/calendar')
  return new CitizenCalendarPage(page, envType)
}

for (const env of ['desktop', 'mobile'] as const) {
  test.describe(`Citizen attendance reservations (${env})`, () => {
    let children: DevPerson[]
    let placementIds: PlacementId[]

    test.beforeEach(async () => {
      await resetServiceState()
      await preschoolTerm2021.save()
      await testCareArea.save()
      await testDaycare.save()

      children = [testChild, testChild2, testChildRestricted]
      await Fixture.family({ guardian: testAdult, children }).save()
      const placementTypes = [
        'DAYCARE',
        'PRESCHOOL_DAYCARE',
        'DAYCARE'
      ] as const

      await createDefaultServiceNeedOptions()

      const group = await Fixture.daycareGroup({
        daycareId: testDaycare.id
      }).save()

      placementIds = []
      for (const [child, placementType] of zip(children, placementTypes)) {
        const placement = await Fixture.placement({
          childId: child!.id,
          unitId: testDaycare.id,
          startDate: today,
          endDate: today.addYears(1),
          type: placementType
        }).save()
        placementIds.push(placement.id)
        await Fixture.groupPlacement({
          daycareGroupId: group.id,
          daycarePlacementId: placement.id,
          startDate: placement.startDate,
          endDate: placement.endDate
        }).save()
      }
    })

    test('Citizen creates a repeating reservation for all children', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        '08:00',
        '16:00'
      )

      await calendarPage.assertDay(firstReservationDay, [
        {
          childIds: children.map(({ id }) => id),
          text: '08:00–16:00'
        }
      ])
    })

    test('Citizen creates a repeating weekly reservation for all children', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a monday
      const firstReservationDay = today
        .addDays(14)
        .subDays(today.getIsoDayOfWeek() - 1)
      const weekdays = [0, 1, 2, 3, 4]
      const reservations = weekdays.map((index) => ({
        startTime: `08:0${index}`,
        endTime: `16:0${index}`,
        childIds: children.map(({ id }) => id)
      }))

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingWeeklyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        reservations
      )

      for (const index of weekdays) {
        await calendarPage.assertDay(firstReservationDay.addDays(index), [
          {
            childIds: children.map(({ id }) => id),
            text: `08:0${index}–16:0${index}`
          }
        ])
      }
    })

    test('Citizen cannot create reservation on day where staff has marked an absence', async ({
      newEvakaPage
    }) => {
      const employee = await Fixture.employee().staff(testDaycare.id).save()
      await Fixture.absence({
        childId: testChildRestricted.id,
        absenceType: 'UNKNOWN_ABSENCE',
        date: today.addDays(35),
        absenceCategory: 'BILLABLE',
        modifiedBy: evakaUserId(employee.id)
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a monday
      const firstReservationDay = today
        .addDays(35)
        .subDays(today.getIsoDayOfWeek() - 1)

      const reservationsModal = await calendarPage.openReservationModal()
      await expect(reservationsModal).toBeVisible()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChildRestricted.id)
      await reservationsModal.startDate.fill(firstReservationDay)
      await reservationsModal.endDate.fill(firstReservationDay.addDays(6))
      await reservationsModal.selectRepetition('WEEKLY')

      await reservationsModal.assertReadOnlyWeeklyDay(2, 'absentNotEditable')
    })

    test('Citizen cannot create reservation on not-yet-open holiday period', async ({
      newEvakaPage
    }) => {
      const start = today.addDays(35)
      const end = start.addDays(6)
      const opens = today.addDays(1)

      await Fixture.holidayPeriod({
        period: new FiniteDateRange(start, end),
        reservationsOpenOn: opens,
        reservationDeadline: opens
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChildRestricted.id)
      await reservationsModal.startDate.fill(start)
      await reservationsModal.endDate.fill(end)
      await reservationsModal.selectRepetition('IRREGULAR')

      let date = start
      while (date.isEqualOrBefore(end)) {
        if (!date.isWeekend()) {
          await reservationsModal.assertReadOnlyIrregularDay(
            date,
            'notYetReservable'
          )
        }
        date = date.addDays(1)
      }
      await expect(
        reservationsModal.notYetReservableHolidayPeriodsInfo
      ).toBeVisible()
    })

    test('Citizen is informed that absences are not saved on not-yet-open holiday periods', async ({
      newEvakaPage
    }) => {
      const periodForAllChildren = new FiniteDateRange(
        today.addDays(35),
        today.addDays(41)
      )
      await Fixture.holidayPeriod({
        period: periodForAllChildren,
        reservationsOpenOn: today.addDays(1),
        reservationDeadline: today.addDays(1)
      }).save()

      // The placement of one child ends before the reservations of the second period open
      const periodForSomeChildren = new FiniteDateRange(
        today.addDays(70),
        today.addDays(76)
      )
      await Fixture.holidayPeriod({
        period: periodForSomeChildren,
        reservationsOpenOn: today.addDays(60),
        reservationDeadline: today.addDays(60)
      }).save()
      await terminatePlacement({
        body: {
          placementId: placementIds[children.indexOf(testChild2)],
          endDate: today.addDays(50),
          terminationRequestedDate: null,
          terminatedBy: null
        }
      })

      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const absencesModal = await calendarPage.openAbsencesModal()
      await absencesModal.toggleChildren([testChild])
      await absencesModal.selectDates(
        new FiniteDateRange(
          periodForAllChildren.start.subDays(7),
          periodForAllChildren.start.subDays(1)
        )
      )
      await expect(
        absencesModal.notYetReservableHolidayPeriodsInfo
      ).toBeHidden()

      // Both periods are listed, the second one only with the child it affects
      await absencesModal.selectDates(
        new FiniteDateRange(
          periodForAllChildren.start,
          periodForSomeChildren.start
        )
      )
      await expect(
        absencesModal.notYetReservableHolidayPeriodsInfo
      ).toContainText(`${periodForAllChildren.format()} –`)
      await expect(
        absencesModal.notYetReservableHolidayPeriodsInfo
      ).toContainText(`${periodForSomeChildren.format()} (Jari-Petteri) –`)
    })

    test('Absence marked by staff is shown on not-yet-open holiday period', async ({
      newEvakaPage
    }) => {
      const absenceDate = today.addDays(7)
      const opens = today.addDays(1)
      await Fixture.holidayPeriod({
        period: new FiniteDateRange(absenceDate, absenceDate),
        reservationsOpenOn: opens,
        reservationDeadline: opens
      }).save()
      const employee = await Fixture.employee().staff(testDaycare.id).save()
      await Fixture.absence({
        childId: testChild.id,
        date: absenceDate,
        modifiedBy: evakaUserId(employee.id)
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      // Only the child with the absence differs from the not-yet-open day
      await calendarPage.assertDay(absenceDate, [
        {
          childIds: [testChild2.id, testChildRestricted.id],
          text: `Ilmoittautuminen avataan ${opens.format()}`
        },
        { childIds: [testChild.id], text: 'Poissa' }
      ])
    })

    test('Citizen creates a repeating reservation and then marks an absence for one child', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)
      const reservation = {
        startTime: '08:00',
        endTime: '16:00',
        absence: true,
        childIds: [children[0].id]
      }

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        reservation.startTime,
        reservation.endTime
      )

      const absencesModal = await calendarPage.openAbsencesModal()
      await absencesModal.toggleChildren(children)
      await absencesModal.markAbsence(
        children[0],
        children.length,
        new FiniteDateRange(firstReservationDay, firstReservationDay),
        'SICKLEAVE'
      )

      await calendarPage.assertDay(firstReservationDay, [
        { childIds: [children[1].id, children[2].id], text: '08:00–16:00' },
        { childIds: [children[0].id], text: 'Poissa' }
      ])
    })

    test('Citizen creates a repeating reservation and then overwrites it', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)

      let reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        '08:00',
        '16:00'
      )

      await calendarPage.assertDay(firstReservationDay, [
        { childIds: children.map(({ id }) => id), text: '08:00–16:00' }
      ])

      reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        '09:00',
        '17:00'
      )

      await calendarPage.assertDay(firstReservationDay, [
        { childIds: children.map(({ id }) => id), text: '09:00–17:00' }
      ])
    })

    test('Citizen creates a reservation from day view', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationDay = today.addDays(14)

      const dayView = await calendarPage.openDayView(reservationDay)

      const reservation1 = {
        startTime: '08:00',
        endTime: '16:00'
      }

      expect(children.length).toEqual(3)
      await dayView.assertNoReservation(children[0].id)
      await dayView.assertNoReservation(children[1].id)
      await dayView.assertNoReservation(children[2].id)

      const editor = await dayView.edit()
      const child = editor.childSection(children[1].id)
      await child.reservationStart.fill(reservation1.startTime)
      await child.reservationEnd.fill(reservation1.endTime)
      await editor.saveButton.click()

      await dayView.assertNoReservation(children[0].id)
      await dayView.assertReservations(children[1].id, '08:00–16:00')
      await dayView.assertNoReservation(children[2].id)
    })

    test('Citizen creates a part-day reservation for a preschooler from day view', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationDay = today.addDays(14)

      const reservation1 = {
        startTime: '09:00',
        endTime: '13:00'
      }
      const childIds = children.map((child) => child.id)

      await calendarPage.assertDay(reservationDay, [
        { childIds, text: 'Ilmoitus puuttuu' }
      ])

      const dayView = await calendarPage.openDayView(reservationDay)

      expect(children.length).toEqual(3)
      await dayView.assertNoReservation(children[0].id)
      await dayView.assertNoReservation(children[1].id)
      await dayView.assertNoReservation(children[2].id)

      const editor = await dayView.edit()
      const child = editor.childSection(children[1].id)
      await child.reservationStart.fill(reservation1.startTime)
      await child.reservationEnd.fill(reservation1.endTime)
      await editor.saveButton.click()

      await dayView.assertNoReservation(children[0].id)
      await dayView.assertReservations(children[1].id, '09:00–13:00')
      await dayView.assertNoReservation(children[2].id)

      // There's no way for the citizen to see that an absence was created, so use DevApi for that
      const absences = await getAbsences({
        childId: children[1].id,
        date: reservationDay
      })
      expect(absences.map((a) => a.category)).toEqual(['BILLABLE'])

      await calendarPage.closeTimedToasts()
      await dayView.close()
      await calendarPage.assertDay(reservationDay, [
        {
          childIds: [children[0].id, children[2].id],
          text: 'Ilmoitus puuttuu'
        },
        { childIds: [children[1].id], text: '09:00–13:00' }
      ])

      // When the day with a part-day absence is in the past and the child has no attendances,
      // it should be shown as an absence
      const calendarPageInFuture = await openCalendarPage(newEvakaPage, env, {
        mockedTime: reservationDay
          .addDays(1)
          .toHelsinkiDateTime(LocalTime.of(12, 0))
      })

      await calendarPageInFuture.assertDay(reservationDay, [
        {
          childIds: [children[0].id, children[2].id],
          text: 'Ilmoitus puuttuu'
        },
        { childIds: [children[1].id], text: 'Poissa' }
      ])

      const dayViewInFuture =
        await calendarPageInFuture.openDayView(reservationDay)
      await dayViewInFuture.assertNoReservation(children[0].id)
      await dayViewInFuture.assertAbsence(children[1].id, 'Poissa')
      await dayViewInFuture.assertNoReservation(children[2].id)
    })

    test('If absence modal is opened from day view, that day is filled by default', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationDay = today.addDays(14)

      const dayView = await calendarPage.openDayView(reservationDay)
      const absencesModal = await dayView.createAbsence()

      await expect(absencesModal.startDateInput).toHaveValue(
        reservationDay.format()
      )
      await expect(absencesModal.endDateInput).toHaveValue(
        reservationDay.format()
      )
    })

    test('Children are grouped correctly in calendar', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        '08:00',
        '16:00',
        [children[0].id],
        3
      )

      const reservationsModal2 = await calendarPage.openReservationModal()
      await reservationsModal2.createRepeatingDailyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        '09:00',
        '17:30',
        [children[1].id, children[2].id],
        3
      )

      await calendarPage.assertDay(firstReservationDay, [
        { childIds: [children[1].id, children[2].id], text: '09:00–17:30' },
        { childIds: [children[0].id], text: '08:00–16:00' }
      ])
    })

    test('Citizen creates a repeating weekly reservation for all children with absent day', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a monday
      const firstReservationDay = today
        .addDays(14)
        .subDays(today.getIsoDayOfWeek() - 1)
      const weekdays = [0, 1, 2, 3, 4]

      const reservations: (
        | { startTime: string; endTime: string }
        | { absence: true }
      )[] = weekdays.map((index) => ({
        startTime: `08:0${index}`,
        endTime: `16:0${index}`
      }))
      reservations[1] = { absence: true }

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.createRepeatingWeeklyReservation(
        new FiniteDateRange(
          firstReservationDay,
          firstReservationDay.addDays(6)
        ),
        reservations
      )

      for (const index of weekdays) {
        await calendarPage.assertDay(firstReservationDay.addDays(index), [
          {
            childIds: children.map(({ id }) => id),
            text: index === 1 ? 'Poissa' : `08:0${index}–16:0${index}`
          }
        ])
      }
    })

    test('Citizen cannot create daily reservation outside unit opening hours, validation errors shown', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a friday
      const reservationDay = today.addDays(16)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChildRestricted.id)

      const reservation1 = {
        startTime: '00:00',
        endTime: '23:59',
        childIds: [testChildRestricted.id]
      }

      await reservationsModal.fillDailyReservationInfo(
        new FiniteDateRange(reservationDay, reservationDay),
        reservation1.startTime,
        reservation1.endTime,
        reservation1.childIds
      )

      await reservationsModal.assertSendButtonDisabled(true)
      await reservationsModal.assertDailyInputValidationWarningVisible(
        'start',
        0
      )
      await reservationsModal.assertDailyInputValidationWarningVisible('end', 0)
    })

    test('Citizen cannot create weekly reservation outside unit opening hours, validation errors shown', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a monday
      const reservationDay = today.addDays(19)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChildRestricted.id)

      //Reservations should cover entire work week from monday to friday
      const reservations = [0, 1, 2, 3, 4].map(() => ({
        startTime: '00:00',
        endTime: '23:59',
        childIds: [testChildRestricted.id]
      }))

      await reservationsModal.fillWeeklyReservationInfo(
        new FiniteDateRange(reservationDay, reservationDay.addDays(4)),
        reservations
      )

      await reservationsModal.assertSendButtonDisabled(true)
      await reservationsModal.assertWeeklyInputValidationWarningVisible(
        'start',
        4,
        0
      )
      await reservationsModal.assertWeeklyInputValidationWarningVisible(
        'end',
        4,
        0
      )
    })

    test('Citizen cannot create irregular reservation outside unit opening hours, validation errors shown', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a friday
      const reservationDay = today.addDays(16)

      const reservationsModal = await calendarPage.openReservationModal()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChildRestricted.id)

      const reservation1 = {
        startTime: '00:00',
        endTime: '23:59',
        childIds: [testChildRestricted.id]
      }

      await reservationsModal.fillIrregularReservationInfo(
        new FiniteDateRange(reservationDay, reservationDay),
        [
          {
            date: reservationDay,
            startTime: reservation1.startTime,
            endTime: reservation1.endTime
          }
        ]
      )

      await reservationsModal.assertSendButtonDisabled(true)
      await reservationsModal.assertIrregularInputValidationWarningVisible(
        'start',
        0,
        reservationDay
      )
      await reservationsModal.assertIrregularInputValidationWarningVisible(
        'end',
        0,
        reservationDay
      )
    })

    test('Citizen cannot edit calendar reservation from day view to end up outside unit opening hours, validation errors shown', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      // This should be a friday
      const reservationDay = today.addDays(16)

      const dayView = await calendarPage.openDayView(reservationDay)

      const editor = await dayView.edit()
      const child = editor.childSection(testChildRestricted.id)
      await child.reservationStart.fill('00:00')
      await child.reservationEnd.fill('23:59')
      await child.reservationEnd.blur()

      await editor.saveButton.assertDisabled(true)
      await expect(
        editor.findByDataQa('edit-reservation-time-0-start-info')
      ).toBeVisible()
      await expect(
        editor.findByDataQa('edit-reservation-time-0-end-info')
      ).toBeVisible()
    })

    test('Citizen creates an absence and turns it back to a reservation', async ({
      newEvakaPage
    }) => {
      const reservationDay = today.addWeeks(2)

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      let dayView = await calendarPage.openDayView(reservationDay)

      let editor = await dayView.edit()
      let childSection = editor.childSection(testChild.id)
      await childSection.absentButton.click()
      await editor.saveButton.click()

      await dayView.assertAbsence(testChild.id, 'Poissa')
      await calendarPage.closeTimedToasts()
      await dayView.close()

      dayView = await calendarPage.openDayView(reservationDay)
      editor = await dayView.edit()
      childSection = editor.childSection(testChild.id)
      await childSection.absentButton.click()
      await childSection.reservationStart.fill('08:00')
      await childSection.reservationEnd.fill('16:00')
      await editor.saveButton.click()

      await dayView.assertReservations(testChild.id, '08:00–16:00')
    })

    test('Citizen creates a weekly reservation that spans a holiday', async ({
      newEvakaPage
    }) => {
      // Monday
      const reservationDay = LocalDate.of(2022, 4, 4)
      const reservationRange = new FiniteDateRange(
        reservationDay,
        reservationDay.addWeeks(2).subDays(1)
      )

      // Pitkäperjantai
      const holiday = LocalDate.of(2022, 4, 15)

      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationsModal = await calendarPage.openReservationModal()

      // Reservations should cover entire work week from monday to friday
      const reservations = [0, 1, 2, 3, 4].map(() => ({
        startTime: '08:00',
        endTime: '16:00',
        childIds: [testChild.id]
      }))

      await reservationsModal.fillWeeklyReservationInfo(
        reservationRange,
        reservations
      )
      await reservationsModal.save()

      if (env === 'desktop') {
        await calendarPage.navigateToNextMonths(3)
        await calendarPage.assertMonthTitle('Huhtikuu 2022')
      }

      for (const date of reservationRange.dates()) {
        if (date.isWeekend()) {
          // nothing
        } else if (date.isEqual(holiday)) {
          await calendarPage.assertHoliday(date)
          await calendarPage.assertDay(date, [])
        } else {
          await calendarPage.assertDay(date, [
            {
              childIds: [testChild.id, testChild2.id, testChildRestricted.id],
              text: '08:00–16:00'
            }
          ])
        }
      }
    })

    test('Screen reader text is set for removing 2nd reservation', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)
      const reservationsModal = await calendarPage.openReservationModal()

      await reservationsModal.endDate.fill(firstReservationDay.addDays(6))
      await reservationsModal.selectRepetition('DAILY')
      await reservationsModal.fillDaily2ndReservationInfo('09:00', '17:00')
      await reservationsModal.dailyAddReservationButton.assertDisabled(true)
      await reservationsModal.dailySecondRangeDeleteButton.click()
      await reservationsModal.dailyAddReservationButton.assertDisabled(false)
      await reservationsModal.dailyAddReservationButton.assertFocused(true)
      await expect(reservationsModal.dailyScreenReaderMessage).toHaveText(
        'Toinen aikaväli poistettu'
      )
    })
    test('Screen reader text is set for marking absence', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const firstReservationDay = today.addDays(14)
      const reservationsModal = await calendarPage.openReservationModal()

      await reservationsModal.endDate.fill(firstReservationDay.addDays(6))
      await reservationsModal.selectRepetition('DAILY')
      await reservationsModal.dailyAbsentButton.click()
      await expect(reservationsModal.dailyScreenReaderMessage).toHaveText(
        'Merkitty poissaolevaksi'
      )
      await reservationsModal.dailyAbsentButton.assertFocused(true)
    })
  })

  test.describe(`Citizen attendance reservation modal infoboxes (${env})`, () => {
    let notificationsPage: CitizenNotificationsPage
    let children: DevPerson[]

    test.beforeEach(async () => {
      await resetServiceState()
      await preschoolTerm2021.save()
      await testCareArea.save()
      await testDaycare.save()

      children = [testChild, testChild2, testChildRestricted]
      await Fixture.family({ guardian: testAdult, children }).save()
    })

    test('Citizen sees an info box about a child starting later than the selected range end date', async ({
      newEvakaPage
    }) => {
      const child2StartDate = today.addDays(25)
      await Fixture.placement({
        childId: testChild.id,
        unitId: testDaycare.id,
        startDate: today,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()
      await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare.id,
        startDate: child2StartDate,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()

      const viewport =
        env === 'mobile'
          ? { width: 375, height: 812 }
          : { width: 1920, height: 1080 }
      const page = await newEvakaPage({
        viewport,
        mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      await enduserLogin(page, testAdult, '/calendar')
      const calendarPage = new CitizenCalendarPage(page, env)
      notificationsPage = new CitizenNotificationsPage(page)

      const firstReservationDay = today.addDays(14)

      const reservationsModal = await calendarPage.openReservationModal()
      await expect(reservationsModal).toBeVisible()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChild.id)
      await reservationsModal.selectChild(testChild2.id)
      await reservationsModal.startDate.fill(firstReservationDay)
      // Set end date earlier than child2 start date
      await reservationsModal.endDate.fill(firstReservationDay.addDays(6))

      await reservationsModal.assertChildrenChipDisabled(false, [testChild.id])
      await reservationsModal.assertChildrenChipDisabled(true, [testChild2.id])

      const infoBoxChild2 = reservationsModal.getInfoBox(testChild2.id)
      await notificationsPage.assertStartingInfoContent(
        infoBoxChild2,
        testChild2,
        testDaycare.name,
        child2StartDate
      )
    })
    test('Citizen sees an info box about more than one child starting later than the selected range end date', async ({
      newEvakaPage
    }) => {
      const child2StartDate = today.addDays(25)
      const child3StartDate = today.addDays(26)
      await Fixture.placement({
        childId: testChild.id,
        unitId: testDaycare.id,
        startDate: today,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()
      await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare.id,
        startDate: child2StartDate,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()
      await Fixture.placement({
        childId: testChildRestricted.id,
        unitId: testDaycare.id,
        startDate: child3StartDate,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()

      const viewport =
        env === 'mobile'
          ? { width: 375, height: 812 }
          : { width: 1920, height: 1080 }
      const page = await newEvakaPage({
        viewport,
        mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      await enduserLogin(page, testAdult, '/calendar')
      const calendarPage = new CitizenCalendarPage(page, env)
      notificationsPage = new CitizenNotificationsPage(page)

      const firstReservationDay = today.addDays(14)

      const reservationsModal = await calendarPage.openReservationModal()
      await expect(reservationsModal).toBeVisible()
      await reservationsModal.deselectAllChildren()
      await reservationsModal.selectChild(testChild.id)
      await reservationsModal.selectChild(testChild2.id)
      await reservationsModal.selectChild(testChildRestricted.id)
      await reservationsModal.startDate.fill(firstReservationDay)
      await reservationsModal.endDate.fill(firstReservationDay.addDays(6))

      await reservationsModal.assertChildrenChipDisabled(false, [testChild.id])
      await reservationsModal.assertChildrenChipDisabled(true, [
        testChild2.id,
        testChildRestricted.id
      ])

      const infoBoxChild2 = reservationsModal.getInfoBox(testChild2.id)
      await notificationsPage.assertStartingInfoContent(
        infoBoxChild2,
        testChild2,
        testDaycare.name,
        child2StartDate
      )

      const infoBoxChild3 = reservationsModal.getInfoBox(testChildRestricted.id)
      await notificationsPage.assertStartingInfoContent(
        infoBoxChild3,
        testChildRestricted,
        testDaycare.name,
        child3StartDate
      )
    })

    test('Absences - citizen sees an info box about a child starting later than the selected range end date', async ({
      newEvakaPage
    }) => {
      const child2StartDate = today.addDays(25) // Less than 30 which is the limit for calendar being open for a child
      const selectedAbsencesEndDate = child2StartDate.subDays(1)
      await Fixture.placement({
        childId: testChild.id,
        unitId: testDaycare.id,
        startDate: today,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()
      await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare.id,
        startDate: child2StartDate,
        endDate: today.addYears(1),
        type: 'DAYCARE'
      }).save()

      const viewport =
        env === 'mobile'
          ? { width: 375, height: 812 }
          : { width: 1920, height: 1080 }
      const page = await newEvakaPage({
        viewport,
        mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      await enduserLogin(page, testAdult, '/calendar')
      const calendarPage = new CitizenCalendarPage(page, env)
      notificationsPage = new CitizenNotificationsPage(page)

      const absencesModal = await calendarPage.openAbsencesModal()
      await absencesModal.toggleChildren([testChild, testChild2])

      await absencesModal.selectDates(
        new FiniteDateRange(today, selectedAbsencesEndDate)
      )

      await absencesModal.selectAbsenceType('SICKLEAVE')
      await absencesModal.assertChildrenChipDisabled(false, [testChild.id])
      await absencesModal.assertChildrenChipDisabled(true, [testChild2.id])

      const infoBoxChild1 = absencesModal.getInfoBox(testChild.id)
      await expect(infoBoxChild1).toBeHidden()
      const infoBoxChild2 = absencesModal.getInfoBox(testChild2.id)
      await notificationsPage.assertStartingInfoContent(
        infoBoxChild2,
        testChild2,
        testDaycare.name,
        child2StartDate
      )
    })
  })

  test.describe(`Calendar day content (${env})`, () => {
    async function init(options?: { placementType?: PlacementType }) {
      await resetServiceState()

      await testCareArea.save()
      await testDaycare.save()
      const child = await testChild2.saveChild({
        updateMockVtj: true
      })
      const guardian = await testAdult.saveAdult({
        updateMockVtjWithDependants: [child]
      })
      await Fixture.guardian(child, guardian).save()

      await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare.id,
        startDate: today,
        endDate: today.addYears(1),
        type: options?.placementType ?? 'DAYCARE'
      }).save()
    }

    test('No placements', async ({ newEvakaPage }) => {
      await init()
      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today.subDays(1), [])

      const day = await calendarPage.openDayView(today.subDays(1))
      await day.assertNoActivePlacementsMsgVisible()
    })

    test('Holiday', async ({ newEvakaPage }) => {
      await init()
      const holiday = LocalDate.of(2022, 1, 6)

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertHoliday(holiday)
      await calendarPage.assertDay(holiday, [])

      const day = await calendarPage.openDayView(holiday)
      await day.assertNoActivePlacementsMsgVisible()
    })

    test('Missing reservation', async ({ newEvakaPage }) => {
      await init()
      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        { childIds: [testChild2.id], text: 'Ilmoitus puuttuu' }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertNoReservation(testChild2.id)
    })

    test('Reservation', async ({ newEvakaPage }) => {
      await init()
      await Fixture.attendanceReservation({
        type: 'RESERVATIONS',
        date: today,
        childId: testChild2.id,
        reservation: new TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
        secondReservation: null
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '08:00–16:00'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertReservations(testChild2.id, '08:00–16:00')
    })

    test('Two reservations', async ({ newEvakaPage }) => {
      await init()
      await Fixture.attendanceReservation({
        type: 'RESERVATIONS',
        date: today,
        childId: testChild2.id,
        reservation: new TimeRange(LocalTime.of(8, 0), LocalTime.of(12, 0)),
        secondReservation: new TimeRange(
          LocalTime.of(18, 0),
          LocalTime.of(23, 59)
        )
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '08:00–12:00, 18:00–23:59'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertReservations(testChild2.id, '08:00–12:00, 18:00–23:59')
    })

    test('Holiday period highlight', async ({ newEvakaPage }) => {
      await init()
      await Fixture.holidayPeriod({
        period: new FiniteDateRange(today, today),
        reservationsOpenOn: today,
        reservationDeadline: today
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDayHighlight(today, 'holidayPeriod')

      const day = await calendarPage.openDayView(today)
      await day.assertNoReservation(testChild2.id)
    })

    test('Holiday period not yet open', async ({ newEvakaPage }) => {
      await init()
      await Fixture.holidayPeriod({
        period: new FiniteDateRange(today, today),
        reservationsOpenOn: today.addDays(1),
        reservationDeadline: today.addDays(1)
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: `Ilmoittautuminen avataan ${today.addDays(1).format()}`
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertNotYetReservable(testChild2.id)
    })

    test('Reservation without times', async ({ newEvakaPage }) => {
      await init()
      await Fixture.holidayPeriod({
        period: new FiniteDateRange(today, today),
        reservationsOpenOn: today,
        reservationDeadline: today
      }).save()

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: null
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        { childIds: [testChild2.id], text: 'Läsnä' }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertReservationNoTimes(testChild2.id)
    })

    test('Fixed schedule', async ({ newEvakaPage }) => {
      await init({ placementType: 'PRESCHOOL' })

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        { childIds: [testChild2.id], text: 'Läsnä' }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertReservationNotRequired(testChild2.id)
    })

    test('Ongoing attendance', async ({ newEvakaPage }) => {
      await init()

      await Fixture.childAttendance({
        childId: testChild2.id,
        unitId: testDaycare.id,
        date: today,
        arrived: LocalTime.of(8, 0),
        departed: null
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '08:00–'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertNoReservation(testChild2.id)
      await day.assertAttendances(testChild2.id, ['08:00–'])
    })

    test('Attendance', async ({ newEvakaPage }) => {
      await init()

      await Fixture.childAttendance({
        childId: testChild2.id,
        unitId: testDaycare.id,
        date: today,
        arrived: LocalTime.of(8, 0),
        departed: LocalTime.of(15, 30)
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '08:00–15:30'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertNoReservation(testChild2.id)
      await day.assertAttendances(testChild2.id, ['08:00–15:30'])
    })

    test('Three attendances', async ({ newEvakaPage }) => {
      await init()

      const attendanceHours: [number, number][] = [
        [8, 12],
        [14, 18],
        [20, 23]
      ]
      for (const [start, end] of attendanceHours) {
        await Fixture.childAttendance({
          childId: testChild2.id,
          unitId: testDaycare.id,
          date: today,
          arrived: LocalTime.of(start, 0),
          departed: LocalTime.of(end, 0)
        }).save()
      }

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '08:00–12:00, 14:00–18:00, 20:00–23:00'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertNoReservation(testChild2.id)
      await day.assertAttendances(testChild2.id, [
        '08:00–12:00',
        '14:00–18:00',
        '20:00–23:00'
      ])
    })

    test('Absent', async ({ newEvakaPage }) => {
      await init()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id)
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDayHighlight(today, 'none')
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Poissa'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Poissa')
    })

    test('Absent (marked by staff)', async ({ newEvakaPage }) => {
      await init()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: systemInternalUser.id
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDayHighlight(today, 'nonEditableAbsence')
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Poissa'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(
        testChild2.id,
        'Henkilökunnan merkitsemä poissaolo'
      )
    })

    test('Free absence', async ({ newEvakaPage }) => {
      await init()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: systemInternalUser.id,
        absenceType: 'FREE_ABSENCE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDayHighlight(today, 'nonEditableAbsence')
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Maksuton poissaolo'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(
        testChild2.id,
        'Henkilökunnan merkitsemä poissaolo'
      )
    })

    test('Planned absence', async ({ newEvakaPage }) => {
      await init()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceType: 'PLANNED_ABSENCE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env, {
        featureFlags: {
          citizenAttendanceSummary: true
        }
      })
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Vuorotyöpoissaolo'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Vuorotyöpoissaolo')
    })

    test('Reservation + full day absence (daycare)', async ({
      newEvakaPage
    }) => {
      await init()

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: new TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0))
      }).save()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceType: 'SICKLEAVE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Poissa'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Sairauspoissaolo')
    })

    test('Reservation + full day absence (preschool + daycare)', async ({
      newEvakaPage
    }) => {
      await init({ placementType: 'PRESCHOOL_DAYCARE' })

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: new TimeRange(LocalTime.of(9, 0), LocalTime.of(13, 0))
      }).save()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceCategory: 'BILLABLE'
      }).save()
      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceCategory: 'NONBILLABLE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Poissa'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Poissa')
    })

    test('Reservation + part-day planned absence', async ({ newEvakaPage }) => {
      await init({ placementType: 'PRESCHOOL_DAYCARE' })

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: new TimeRange(LocalTime.of(9, 0), LocalTime.of(13, 0))
      }).save()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceCategory: 'BILLABLE',
        absenceType: 'PLANNED_ABSENCE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env)
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: '09:00–13:00'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertReservations(testChild2.id, '09:00–13:00')
    })

    test('Reservation + part-day planned absence (in the past)', async ({
      newEvakaPage
    }) => {
      await init({ placementType: 'PRESCHOOL_DAYCARE' })

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: new TimeRange(LocalTime.of(9, 0), LocalTime.of(13, 0))
      }).save()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceCategory: 'BILLABLE',
        absenceType: 'PLANNED_ABSENCE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env, {
        mockedTime: today.addDays(1).toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Poissa'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Poissa')
    })

    test('Reservation + part-day planned absence (in the past) with citizenAttendanceSummary feature flag', async ({
      newEvakaPage
    }) => {
      await init({ placementType: 'PRESCHOOL_DAYCARE' })

      await Fixture.attendanceReservationRaw({
        childId: testChild2.id,
        date: today,
        range: new TimeRange(LocalTime.of(9, 0), LocalTime.of(13, 0))
      }).save()

      await Fixture.absence({
        childId: testChild2.id,
        date: today,
        modifiedBy: evakaUserId(testAdult.id),
        absenceCategory: 'BILLABLE',
        absenceType: 'PLANNED_ABSENCE'
      }).save()

      const calendarPage = await openCalendarPage(newEvakaPage, env, {
        mockedTime: today.addDays(1).toHelsinkiDateTime(LocalTime.of(12, 0)),
        featureFlags: { citizenAttendanceSummary: true }
      })
      await calendarPage.assertDay(today, [
        {
          childIds: [testChild2.id],
          text: 'Vuorotyöpoissaolo'
        }
      ])

      const day = await calendarPage.openDayView(today)
      await day.assertAbsence(testChild2.id, 'Vuorotyöpoissaolo')
    })
  })

  test.describe(`Citizen calendar previous month contents on (${env})`, () => {
    const attendanceDateInPast = LocalDate.of(2021, 10, 4)
    test.beforeEach(async () => {
      const startDate = today.subMonths(4)
      await resetServiceState()
      await testCareArea.save()
      await testDaycare.save()
      await Fixture.family({
        guardian: testAdult,
        children: [testChild]
      }).save()
      await Fixture.placement({
        childId: testChild.id,
        unitId: testDaycare.id,
        startDate,
        endDate: startDate.addYears(1),
        type: 'DAYCARE'
      }).save()

      await Fixture.childAttendance({
        childId: testChild.id,
        unitId: testDaycare.id,
        date: attendanceDateInPast,
        arrived: LocalTime.of(8, 0),
        departed: LocalTime.of(15, 30)
      }).save()
      await Fixture.absence({
        childId: testChild.id,
        date: attendanceDateInPast.addDays(1)
      }).save()
    })

    test('Citizen can browse calendar history and view attendances', async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      await calendarPage.assertHasNoDate(attendanceDateInPast)

      if (env === 'desktop') {
        await calendarPage.assertMonthTitle('Tammikuu 2022')
        await calendarPage.navigateToPreviousMonths(3)
        await calendarPage.assertMonthTitle('Lokakuu 2021')
      } else {
        // Mobile calendar can have the "load previous" button
        // on the "side" of the previous month already,
        // thus less clicks needed in this case compared to desktop
        await calendarPage.navigateToPreviousMonths(2)
      }

      await calendarPage.assertDay(attendanceDateInPast, [
        {
          childIds: [testChild.id],
          text: '08:00–15:30'
        }
      ])
      await calendarPage.assertDay(attendanceDateInPast.addDays(1), [
        {
          childIds: [testChild.id],
          text: 'Poissa'
        }
      ])
    })
  })
}

test.describe('Citizen calendar child visibility', () => {
  let calendarPage: CitizenCalendarPage
  const placement1start = today
  const placement1end = today.addMonths(6)
  const placement2start = today.addMonths(8)
  const placement2end = today.addMonths(12)
  let child: DevPerson
  let child2: DevPerson

  test.beforeEach(async () => {
    await resetServiceState()
    await testCareArea.save()
    await testDaycare.save()
    await Fixture.family({
      guardian: testAdult,
      children: [testChild, testChild2]
    }).save()
    child = testChild
    child2 = testChild2

    await Fixture.placement({
      childId: child.id,
      unitId: testDaycare.id,
      startDate: placement1start,
      endDate: placement1end
    }).save()
    await Fixture.placement({
      childId: child.id,
      unitId: testDaycare.id,
      startDate: placement2start,
      endDate: placement2end
    }).save()
    await Fixture.placement({
      childId: child2.id,
      unitId: testDaycare.id,
      startDate: placement1start.subYears(1),
      endDate: placement1start.subDays(2)
    }).save()
  })

  test('Child visible only while placement is active', async ({
    newEvakaPage
  }) => {
    const page = await newEvakaPage({
      mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    calendarPage = new CitizenCalendarPage(page, 'desktop')
    await enduserLogin(page, testAdult, '/calendar')

    await calendarPage.assertChildCountOnDay(placement1start.subDays(1), 0)
    await calendarPage.assertChildCountOnDay(placement1start, 1)

    await calendarPage.navigateToNextMonths(6)
    await calendarPage.assertMonthTitle('Heinäkuu 2022')

    await calendarPage.assertChildCountOnDay(placement1end, 1)
    await calendarPage.assertChildCountOnDay(placement1end.addDays(1), 0)

    await calendarPage.navigateToNextMonths(2)
    await calendarPage.assertMonthTitle('Syyskuu 2022')

    await calendarPage.assertChildCountOnDay(placement2start.subDays(1), 0)
    await calendarPage.assertChildCountOnDay(placement2start, 1)
    await calendarPage.assertChildCountOnDay(placement2start.addDays(1), 1)

    await calendarPage.navigateToNextMonths(4)
    await calendarPage.assertMonthTitle('Tammikuu 2023')

    await calendarPage.assertChildCountOnDay(placement2end, 1)
    await calendarPage.assertChildCountOnDay(placement2end.addDays(1), 0)

    const absencesModal = await calendarPage.openAbsencesModal()
    await absencesModal.assertChildrenSelectable([child.id])
  })

  test('Day popup contains message if no children placements on that date', async ({
    newEvakaPage
  }) => {
    const page = await newEvakaPage({
      mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    calendarPage = new CitizenCalendarPage(page, 'desktop')
    await enduserLogin(page, testAdult, '/calendar')

    let dayView = await calendarPage.openDayView(today.subDays(1))
    await dayView.assertNoActivePlacementsMsgVisible()
    await dayView.close()

    await calendarPage.navigateToNextMonths(12)
    await calendarPage.assertMonthTitle('Tammikuu 2023')

    dayView = await calendarPage.openDayView(today.addYears(1).addDays(1))
    await dayView.assertNoActivePlacementsMsgVisible()
  })

  test('If other child is in round the clock daycare, the other child is not required to fill in weekends', async ({
    newEvakaPage
  }) => {
    const careArea = await testCareArea2.save()
    const daycare = await Fixture.daycare({
      ...testDaycare2,
      areaId: careArea.id
    }).save()

    // Sibling is in 24/7 daycare with shift care
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare2.id,
      startDate: placement1start,
      endDate: placement1end
    }).save()
    const serviceNeedOption = await Fixture.serviceNeedOption().save()
    const unitSupervisor = await Fixture.employee()
      .unitSupervisor(daycare.id)
      .save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate,
      optionId: serviceNeedOption.id,
      confirmedBy: evakaUserId(unitSupervisor.id),
      shiftCare: 'FULL'
    }).save()

    const page = await newEvakaPage({
      mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    calendarPage = new CitizenCalendarPage(page, 'desktop')
    await enduserLogin(page, testAdult, '/calendar')

    // Saturday
    await calendarPage.assertChildCountOnDay(today.addDays(3), 1)
  })

  test('Citizen sees only children with ongoing placements', async ({
    newEvakaPage
  }) => {
    const calendarPage = await openCalendarPage(newEvakaPage, 'desktop')
    const reservationsModal = await calendarPage.openReservationModal()
    await reservationsModal.assertChildrenSelectable([child.id])
  })

  test('Citizen creates a reservation for a child in round the clock daycare for holidays', async ({
    newEvakaPage
  }) => {
    const careArea = await testCareArea2.save()
    const daycare = await Fixture.daycare({
      ...testDaycare2,
      areaId: careArea.id
    }).save()
    const child = testChild2

    // Child is in 24/7 daycare with shift care
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare2.id,
      startDate: placement1start,
      endDate: placement1end
    }).save()
    const serviceNeedOption = await Fixture.serviceNeedOption().save()
    const unitSupervisor = await Fixture.employee()
      .unitSupervisor(daycare.id)
      .save()
    await Fixture.serviceNeed({
      placementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate,
      optionId: serviceNeedOption.id,
      confirmedBy: evakaUserId(unitSupervisor.id),
      shiftCare: 'FULL'
    }).save()

    // Pitkäperjantai
    const firstReservationDay = LocalDate.of(2022, 4, 15)

    const calendarPage = await openCalendarPage(newEvakaPage, 'desktop')

    await calendarPage.navigateToNextMonths(3)
    await calendarPage.assertMonthTitle('Huhtikuu 2022')

    await calendarPage.assertChildCountOnDay(firstReservationDay, 1)

    const holidayDayModal = await calendarPage.openDayView(firstReservationDay)
    await expect(holidayDayModal.childNames).toHaveCount(1)
    await holidayDayModal.close()

    const reservationsModal = await calendarPage.openReservationModal()
    await reservationsModal.createIrregularReservation(
      new FiniteDateRange(firstReservationDay, firstReservationDay.addDays(1)),
      [
        {
          date: firstReservationDay,
          startTime: '08:00',
          endTime: '16:00'
        },
        {
          date: firstReservationDay.addDays(1),
          startTime: '10:00',
          endTime: '14:00'
        }
      ]
    )

    await calendarPage.assertDay(firstReservationDay, [
      { childIds: [child.id], text: '08:00–16:00' }
    ])
  })
})

test.describe('Citizen calendar visibility', () => {
  let child: DevPerson
  let daycareId: DaycareId

  test.beforeEach(async () => {
    await resetServiceState()
    await testCareArea.save()
    await testDaycare.save()
    await Fixture.family({ guardian: testAdult, children: [testChild] }).save()
    child = testChild
    daycareId = testDaycare.id
  })

  test('Child is visible when placement starts within 1 month (30 days)', async ({
    newEvakaPage
  }) => {
    const visibilityToday = LocalDate.todayInSystemTz()
    await Fixture.placement({
      childId: child.id,
      unitId: daycareId,
      startDate: visibilityToday.addDays(30),
      endDate: visibilityToday.addYears(1),
      type: 'DAYCARE'
    }).save()

    const page = await newEvakaPage({
      mockedTime: visibilityToday.toHelsinkiDateTime(LocalTime.of(12, 0))
    })
    await enduserLogin(page, testAdult, '/')

    await expect(page.findByDataQa('nav-calendar-desktop')).toBeVisible()
  })

  test('Child is not visible when placement starts later than 1 month (30 + 1) days', async ({
    newEvakaPage
  }) => {
    const visibilityToday = LocalDate.todayInSystemTz()
    await Fixture.placement({
      childId: child.id,
      unitId: daycareId,
      startDate: visibilityToday.addDays(31),
      endDate: visibilityToday.addYears(1),
      type: 'DAYCARE'
    }).save()

    const page = await newEvakaPage({
      mockedTime: visibilityToday.toHelsinkiDateTime(LocalTime.of(12, 0))
    })

    await enduserLogin(page, testAdult, '/')

    // Ensure page has loaded
    await expect(page.findByDataQa('nav-children-desktop')).toBeVisible()
    await expect(page.findByDataQa('nav-calendar-desktop')).toBeHidden()
  })

  test('Child is not visible when placement is in the past', async ({
    newEvakaPage
  }) => {
    const visibilityToday = LocalDate.todayInSystemTz()
    await Fixture.placement({
      childId: child.id,
      unitId: daycareId,
      startDate: visibilityToday.subYears(1),
      endDate: visibilityToday.subDays(1)
    }).save()

    const page = await newEvakaPage({
      mockedTime: visibilityToday.toHelsinkiDateTime(LocalTime.of(12, 0))
    })

    await enduserLogin(page, testAdult, '/')

    // Ensure page has loaded
    await expect(page.findByDataQa('applications-list')).toBeVisible()
    await expect(page.findByDataQa('nav-children-desktop')).toBeHidden()
  })
})

for (const env of ['desktop', 'mobile'] as const) {
  test.describe(`Citizen notification toasts about children starting (${env})`, () => {
    let page: Page
    let notificationsPage: CitizenNotificationsPage
    const notificationToday = LocalDate.todayInSystemTz()
    let child1: DevPerson
    let child2: DevPerson
    let child3: DevPerson
    let daycareId1: DaycareId
    let daycareId2: DaycareId

    test.beforeEach(async ({ newEvakaPage }) => {
      await resetServiceState()
      await testCareArea.save()
      await testCareArea2.save()
      await testDaycare.save()
      await testDaycare2.save()
      child1 = Fixture.person({
        ssn: '200818A952P',
        firstName: 'Yrjö Ykkös',
        lastName: 'Karhula',
        email: '',
        phone: '',
        language: 'fi',
        dateOfBirth: LocalDate.of(2018, 8, 20),
        streetAddress: testAdult.streetAddress,
        postalCode: testAdult.postalCode,
        postOffice: testAdult.postOffice,
        restrictedDetailsEnabled: false,
        restrictedDetailsEndDate: null
      })
      child2 = Fixture.person({
        ssn: '150619A966K',
        firstName: 'Kaija Kakkos',
        lastName: 'Karhula',
        email: '',
        phone: '',
        language: 'fi',
        dateOfBirth: LocalDate.of(2019, 6, 15),
        streetAddress: testAdult.streetAddress,
        postalCode: testAdult.postalCode,
        postOffice: testAdult.postOffice,
        restrictedDetailsEnabled: false,
        restrictedDetailsEndDate: null
      })
      child3 = Fixture.person({
        ssn: '010420A9633',
        firstName: 'Koitto Kolmos',
        lastName: 'Karhula',
        email: '',
        phone: '',
        language: 'fi',
        dateOfBirth: LocalDate.of(2020, 4, 1),
        streetAddress: testAdult.streetAddress,
        postalCode: testAdult.postalCode,
        postOffice: testAdult.postOffice,
        restrictedDetailsEnabled: false,
        restrictedDetailsEndDate: null
      })
      await Fixture.family({
        guardian: testAdult,
        children: [child1, child2, child3]
      }).save()
      daycareId1 = testDaycare.id
      daycareId2 = testDaycare2.id

      const viewport =
        env === 'mobile'
          ? { width: 375, height: 812 }
          : { width: 1920, height: 1080 }
      page = await newEvakaPage({
        viewport,
        screen: viewport,
        mockedTime: notificationToday.toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      notificationsPage = new CitizenNotificationsPage(page)
    })

    const addPlacement = async (
      child: DevPerson,
      daycareId: DaycareId,
      startDaysFromToday: number,
      type: 'DAYCARE' | 'PRESCHOOL'
    ) => {
      await Fixture.placement({
        childId: child.id,
        unitId: daycareId,
        startDate: notificationToday.addDays(startDaysFromToday),
        endDate: notificationToday.addYears(1),
        type
      }).save()
    }

    const startDateOffsetLimit = 30
    const startDateOffsetAfterLimit = startDateOffsetLimit + 1
    const startDateOffsetBeforeLimit = startDateOffsetLimit - 1

    test(`Notifications are shown for all children starting over 30 days from now`, async () => {
      await addPlacement(
        child1,
        daycareId1,
        startDateOffsetAfterLimit,
        'PRESCHOOL'
      )
      await addPlacement(
        child2,
        daycareId2,
        startDateOffsetAfterLimit,
        'DAYCARE'
      )
      await addPlacement(
        child3,
        daycareId2,
        startDateOffsetAfterLimit,
        'DAYCARE'
      )

      await enduserLogin(page, testAdult, '/')

      // Notifications are shown in child age order
      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child1,
        testDaycare.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
      await notificationsPage.assertStartingInfoNotificationContent(
        1,
        child2,
        testDaycare2.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
      await notificationsPage.assertStartingInfoNotificationContent(
        2,
        child3,
        testDaycare2.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
    })

    test('Notifications are shown for 2 children starting over 30 days from now', async () => {
      await addPlacement(child1, daycareId1, startDateOffsetLimit, 'PRESCHOOL')
      await addPlacement(
        child2,
        daycareId2,
        startDateOffsetAfterLimit,
        'DAYCARE'
      )
      await addPlacement(
        child3,
        daycareId2,
        startDateOffsetAfterLimit,
        'DAYCARE'
      )

      await enduserLogin(page, testAdult, '/')

      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child2,
        testDaycare2.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
      await notificationsPage.assertStartingInfoNotificationContent(
        1,
        child3,
        testDaycare2.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
      await notificationsPage.assertNotificationIndexHidden(2)
    })

    test('Notification is shown for 1 child starting over 30 days from now', async () => {
      await addPlacement(child1, daycareId1, startDateOffsetLimit, 'PRESCHOOL')
      await addPlacement(
        child2,
        daycareId2,
        startDateOffsetBeforeLimit,
        'DAYCARE'
      )
      await addPlacement(
        child3,
        daycareId2,
        startDateOffsetAfterLimit,
        'DAYCARE'
      )

      await enduserLogin(page, testAdult, '/')

      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child3,
        testDaycare2.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )

      await notificationsPage.assertNotificationIndexHidden(1)
      await notificationsPage.assertNotificationIndexHidden(2)
    })
    test('No notifications are shown for children starting within 30 days from now', async () => {
      await addPlacement(
        child1,
        daycareId1,
        startDateOffsetBeforeLimit,
        'PRESCHOOL'
      )
      await addPlacement(child2, daycareId2, startDateOffsetLimit, 'DAYCARE')
      await addPlacement(
        child3,
        daycareId2,
        startDateOffsetBeforeLimit,
        'DAYCARE'
      )

      await enduserLogin(page, testAdult, '/')

      await notificationsPage.assertNotificationIndexHidden(0)
      await notificationsPage.assertNotificationIndexHidden(1)
      await notificationsPage.assertNotificationIndexHidden(2)
    })
    test('Notification shows after page reload if not dismissed', async () => {
      await addPlacement(
        child1,
        daycareId1,
        startDateOffsetAfterLimit,
        'PRESCHOOL'
      )

      await enduserLogin(page, testAdult, '/')

      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child1,
        testDaycare.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )

      await page.reload()

      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child1,
        testDaycare.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )
    })
    test('A dismissed notification does not appear after page reload', async () => {
      await addPlacement(
        child1,
        daycareId1,
        startDateOffsetAfterLimit,
        'PRESCHOOL'
      )

      await enduserLogin(page, testAdult, '/')

      await notificationsPage.assertStartingInfoNotificationContent(
        0,
        child1,
        testDaycare.name,
        notificationToday.addDays(startDateOffsetAfterLimit)
      )

      const closeButton = notificationsPage.getNotificationCloseButton(0)
      await closeButton.click()

      await notificationsPage.assertNotificationIndexHidden(0)

      await page.reload()

      await notificationsPage.assertNotificationIndexHidden(0)
    })
  })
}

for (const env of ['desktop', 'mobile'] as const) {
  test.describe(`Citizen calendar shift care reservations (${env})`, () => {
    const placement1start = today
    const placement1end = today.addMonths(6)

    test.beforeEach(async ({ newEvakaPage }) => {
      await resetServiceState()
      await Fixture.family({
        guardian: testAdult,
        children: [testChild2]
      }).save()
      const careArea = await testCareArea2.save()
      await Fixture.daycare({ ...testDaycare2, areaId: careArea.id }).save()

      await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare2.id,
        startDate: placement1start,
        endDate: placement1end
      }).save()
      const page = await newEvakaPage({
        mockedTime: today.toHelsinkiDateTime(LocalTime.of(12, 0))
      })
      await enduserLogin(page, testAdult)
    })

    test(`Citizen creates 2 reservations from day view`, async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)

      const reservationDay = today.addDays(14)

      const reservation1 = {
        startTime: '08:00',
        endTime: '16:00'
      }

      const reservation2 = {
        startTime: '17:00',
        endTime: '19:00'
      }

      const dayView = await calendarPage.openDayView(reservationDay)

      await dayView.assertNoReservation(testChild2.id)

      let editor = await dayView.edit()
      let child = editor.childSection(testChild2.id)
      await child.reservationStart.fill(reservation1.startTime)
      await child.reservationEnd.fill(reservation1.endTime)
      await editor.saveButton.click()

      await dayView.assertReservations(testChild2.id, '08:00–16:00')

      editor = await dayView.edit()
      child = editor.childSection(testChild2.id)
      await child.addSecondReservationButton.click()
      await child.reservation2Start.fill(reservation2.startTime)
      await child.reservation2End.fill(reservation2.endTime)
      await editor.saveButton.click()

      await dayView.assertReservations(
        testChild2.id,
        '08:00–16:00, 17:00–19:00'
      )
    })

    test(`Citizen creates 2 reservations from reservation modal`, async ({
      newEvakaPage
    }) => {
      const calendarPage = await openCalendarPage(newEvakaPage, env)
      const reservationDay = today.addDays(14)

      const reservation1 = {
        startTime: '10:00',
        endTime: '16:00',
        childIds: [testChild2.id]
      }

      const reservation2 = {
        startTime: '17:00',
        endTime: '18:00'
      }
      const reservationsModal = await calendarPage.openReservationModal()

      await reservationsModal.fillDailyReservationInfo(
        new FiniteDateRange(reservationDay, reservationDay),
        reservation1.startTime,
        reservation1.endTime,
        reservation1.childIds,
        1
      )

      await reservationsModal.fillDaily2ndReservationInfo(
        reservation2.startTime,
        reservation2.endTime
      )

      await reservationsModal.save()

      const dayView = await calendarPage.openDayView(reservationDay)

      await dayView.assertReservations(
        testChild2.id,
        '10:00–16:00, 17:00–18:00'
      )
    })
  })
}
