// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import FiniteDateRange from 'lib-common/finite-date-range'
import HelsinkiDateTime from 'lib-common/helsinki-date-time'
import { evakaUserId } from 'lib-common/id-type'
import LocalDate from 'lib-common/local-date'
import LocalTime from 'lib-common/local-time'
import TimeRange from 'lib-common/time-range'

import {
  systemInternalUser,
  testAdult,
  testCareArea,
  testDaycare,
  testDaycareGroup,
  testChild,
  testChild2,
  Fixture
} from '../../dev-api/fixtures'
import {
  createDefaultServiceNeedOptions,
  postAttendances,
  postReservations,
  resetServiceState
} from '../../generated/api-clients'
import type { DevDaycareGroup, DevEmployee } from '../../generated/api-types'
import { UnitPage } from '../../pages/employee/units/unit'
import { test, expect } from '../../playwright'
import type { Page } from '../../utils/page'
import { employeeLogin } from '../../utils/user'

const today = LocalDate.of(2023, 3, 1)

test.describe('Employee - Unit month calendar', () => {
  test.use({
    evakaOptions: {
      mockedTime: today.toHelsinkiDateTime(LocalTime.of(8, 0)),
      employeeCustomizations: {
        featureFlags: { missingQuestionnaireAnswerMarkerEnabled: true }
      }
    }
  })

  let page: Page
  let unitPage: UnitPage
  let group: DevDaycareGroup
  let unitSupervisor: DevEmployee

  test.beforeEach(async ({ evaka }) => {
    await resetServiceState()

    await createDefaultServiceNeedOptions()
    const careArea = await testCareArea.save()
    await Fixture.daycare({ ...testDaycare, areaId: careArea.id }).save()
    await testChild2.saveChild()
    group = await testDaycareGroup.save()

    unitSupervisor = await Fixture.employee()
      .unitSupervisor(testDaycare.id)
      .save()

    page = evaka
    await employeeLogin(page, unitSupervisor)
    unitPage = new UnitPage(page)
  })

  test('Child is not shown in calendar for term break days', async () => {
    const term = new FiniteDateRange(today, today.addYears(1))
    const monday = LocalDate.of(2023, 3, 6)
    const termBreak = new FiniteDateRange(monday.addDays(1), monday.addDays(3))
    await Fixture.preschoolTerm({
      finnishPreschool: term,
      swedishPreschool: term,
      applicationPeriod: term,
      extendedTerm: term,
      termBreaks: [termBreak]
    }).save()

    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      type: 'PRESCHOOL',
      startDate: today,
      endDate: today.addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: placement.id,
      daycareGroupId: group.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()

    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    // Monday is visible
    await expect(
      monthCalendarPage.absenceCell(testChild2.id, monday)
    ).toBeVisible()

    // Tue-Thu are term break days
    for (const date of termBreak.dates()) {
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, date)
      ).toBeHidden()
    }

    // Fri is visible
    await expect(
      monthCalendarPage.absenceCell(testChild2.id, monday.addDays(4))
    ).toBeVisible()
  })

  test('User can open the month calendar and add an absence for a child with only one absence category', async () => {
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      startDate: today,
      endDate: today.addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: placement.id,
      daycareGroupId: group.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()

    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    // Can add an absence
    await monthCalendarPage.addAbsenceToChild(testChild2.id, today, 'SICKLEAVE')
    await monthCalendarPage.childHasAbsence(
      testChild2.id,
      today,
      'SICKLEAVE',
      'BILLABLE'
    )

    // Can change the absence type
    await monthCalendarPage.addAbsenceToChild(
      testChild2.id,
      today,
      'UNKNOWN_ABSENCE'
    )
    await monthCalendarPage.childHasAbsence(
      testChild2.id,
      today,
      'UNKNOWN_ABSENCE',
      'BILLABLE'
    )

    // Hover shows type and who is the absence maker
    await monthCalendarPage.assertTooltipContains(testChild2.id, today, [
      'Varhaiskasvatus (maksullinen): Ilmoittamaton poissaolo',
      `${today.toHelsinkiDateTime(LocalTime.of(8, 0)).format()} Henkilökunta`
    ])

    // Can clear an absence
    await monthCalendarPage.addAbsenceToChild(
      testChild2.id,
      today,
      'NO_ABSENCE'
    )
    await monthCalendarPage.childHasNoAbsence(testChild2.id, today, 'BILLABLE')
  })

  test('User is informed about not-yet-open holiday period when adding absences', async () => {
    const holidayPeriodDate = today.addDays(2)
    await Fixture.holidayPeriod({
      period: new FiniteDateRange(holidayPeriodDate, holidayPeriodDate),
      reservationsOpenOn: today.addDays(1),
      reservationDeadline: today.addDays(1)
    }).save()
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      startDate: today,
      endDate: today.addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: placement.id,
      daycareGroupId: group.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()
    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    const modal = await monthCalendarPage.openAbsenceModal(testChild2.id, today)
    await expect(modal).toBeVisible()
    await expect(modal.notYetReservableHolidayPeriodsInfo).toBeHidden()
    await modal.findByDataQa('modal-cancelBtn').click()

    const holidayPeriodModal = await monthCalendarPage.openAbsenceModal(
      testChild2.id,
      holidayPeriodDate
    )
    await expect(
      holidayPeriodModal.notYetReservableHolidayPeriodsInfo
    ).toContainText(holidayPeriodDate.format())
  })

  test('User can open the month calendar and add an absence for a child with two absence categories', async () => {
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      type: 'PRESCHOOL_DAYCARE',
      startDate: today,
      endDate: today.addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: placement.id,
      daycareGroupId: group.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()
    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    // Can add an absence
    await monthCalendarPage.addAbsenceToChild(
      testChild2.id,
      today,
      'SICKLEAVE',
      ['BILLABLE']
    )
    await monthCalendarPage.childHasAbsence(
      testChild2.id,
      today,
      'SICKLEAVE',
      'BILLABLE'
    )

    // Can change the absence type
    await monthCalendarPage.addAbsenceToChild(
      testChild2.id,
      today,
      'UNKNOWN_ABSENCE',
      ['NONBILLABLE']
    )
    await monthCalendarPage.childHasAbsence(
      testChild2.id,
      today,
      'UNKNOWN_ABSENCE',
      'NONBILLABLE'
    )

    // Hover shows type and who is the absence maker
    await monthCalendarPage.assertTooltipContains(testChild2.id, today, [
      'Varhaiskasvatus (maksullinen): Sairaus',
      'Esiopetus, valmistava, 5-vuotiaiden varhaiskasvatus tai kerhotoiminta: Ilmoittamaton poissaolo',
      `${today.toHelsinkiDateTime(LocalTime.of(8, 0)).format()} Henkilökunta`
    ])

    // Can clear an absence
    await monthCalendarPage.addAbsenceToChild(
      testChild2.id,
      today,
      'NO_ABSENCE',
      ['BILLABLE', 'NONBILLABLE']
    )
    await monthCalendarPage.childHasNoAbsence(testChild2.id, today, 'BILLABLE')
    await monthCalendarPage.childHasNoAbsence(
      testChild2.id,
      today,
      'NONBILLABLE'
    )
  })

  test('Absence tooltip shows the name of the guardian who made the absence', async () => {
    const placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      startDate: today,
      endDate: today.addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: placement.id,
      daycareGroupId: group.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    const guardian = await testAdult.saveAdult()
    const modifiedAt = today.toHelsinkiDateTime(LocalTime.of(7, 0))
    await Fixture.absence({
      childId: testChild2.id,
      date: today,
      absenceType: 'SICKLEAVE',
      absenceCategory: 'BILLABLE',
      modifiedBy: evakaUserId(guardian.id),
      modifiedAt
    }).save()

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()
    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    await monthCalendarPage.assertTooltipContains(testChild2.id, today, [
      'Varhaiskasvatus (maksullinen): Sairaus',
      `${modifiedAt.format()} ${guardian.lastName} ${guardian.firstName} (huoltaja)`
    ])
  })

  test('User can edit staff attendances', async () => {
    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()

    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()

    // Add new attendance
    await monthCalendarPage.fillStaffAttendance(0, '3')

    // Change to another page and back to reload data
    await unitPage.openGroupsPage()
    await groupSection.openMonthCalendar()

    await monthCalendarPage.assertStaffAttendance(0, '3')

    // Clear attendance
    await monthCalendarPage.fillStaffAttendance(0, '')
    await unitPage.openGroupsPage()
    await groupSection.openMonthCalendar()
    await monthCalendarPage.assertStaffAttendance(0, '')

    // 0 is preserved
    await monthCalendarPage.fillStaffAttendance(0, '0')
    await unitPage.openGroupsPage()
    await groupSection.openMonthCalendar()
    await monthCalendarPage.assertStaffAttendance(0, '0')
  })

  test.describe('Holiday period reservations', () => {
    const holidayStart = today.addMonths(1).addDays(16) // Monday
    const holidayEnd = holidayStart.addDays(4) // Friday
    const holidayRange = new FiniteDateRange(holidayStart, holidayEnd)

    test.beforeEach(async () => {
      const kaarinaPlacement = await Fixture.placement({
        childId: testChild2.id,
        unitId: testDaycare.id,
        type: 'PRESCHOOL_DAYCARE',
        startDate: today,
        endDate: today.addYears(1)
      }).save()
      await Fixture.groupPlacement({
        daycarePlacementId: kaarinaPlacement.id,
        daycareGroupId: group.id,
        startDate: kaarinaPlacement.startDate,
        endDate: kaarinaPlacement.endDate
      }).save()
    })

    test('Missing holiday reservations are shown for holiday period dates that have no reservation or absence', async () => {
      await Fixture.holidayPeriod({
        period: holidayRange,
        reservationDeadline: today.addWeeks(2)
      }).save()

      await unitPage.navigateToUnit(testDaycare.id)
      const groupsPage = await unitPage.openGroupsPage()
      const groupSection = await groupsPage.openGroupCollapsible(
        testDaycareGroup.id
      )
      const monthCalendarPage = await groupSection.openMonthCalendar()

      // Today is not in a holiday period
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
      ).toBeVisible()
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
          .missingHolidayReservation
      ).toBeHidden()

      // Missing holiday reservation is shown for holiday period dates
      await monthCalendarPage.nextWeekButton.click()
      let date = holidayStart
      while (date <= holidayEnd) {
        await expect(
          monthCalendarPage.absenceCell(testChild2.id, date)
            .missingHolidayReservation
        ).toBeVisible()
        date = date.addDays(1)
      }

      // Adding an absence hides the missing holiday reservation marker
      await monthCalendarPage.addAbsenceToChild(
        testChild2.id,
        holidayStart,
        'UNKNOWN_ABSENCE',
        ['NONBILLABLE']
      )
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, holidayStart)
      ).toBeVisible()
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, holidayStart)
          .missingHolidayReservation
      ).toBeHidden()
    })

    test('Missing holiday questionnaire answer indicators are shown for questionnaire dates that have no answer', async () => {
      await Fixture.holidayQuestionnaire({
        active: new FiniteDateRange(today, today.addWeeks(2)),
        periodOptions: [holidayRange]
      }).save()

      await unitPage.navigateToUnit(testDaycare.id)
      const groupsPage = await unitPage.openGroupsPage()
      const groupSection = await groupsPage.openGroupCollapsible(
        testDaycareGroup.id
      )
      const monthCalendarPage = await groupSection.openMonthCalendar()

      // Today is not in a holiday period
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
      ).toBeVisible()
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
          .missingQuestionnaireAnswer
      ).toBeHidden()

      // Missing questionnaire answers are shown for holiday period dates
      await monthCalendarPage.nextWeekButton.click()
      let date = holidayStart
      while (date <= holidayEnd) {
        await expect(
          monthCalendarPage.absenceCell(testChild2.id, date)
            .missingQuestionnaireAnswer
        ).toBeVisible()
        date = date.addDays(1)
      }
    })

    test('Missing holiday questionnaire answer indicators are not shown if placement started after questionnaire active period', async () => {
      await Fixture.holidayQuestionnaire({
        active: new FiniteDateRange(today.addWeeks(-8), today.addWeeks(-6)),
        periodOptions: [holidayRange]
      }).save()

      await unitPage.navigateToUnit(testDaycare.id)
      const groupsPage = await unitPage.openGroupsPage()
      const groupSection = await groupsPage.openGroupCollapsible(
        testDaycareGroup.id
      )
      const monthCalendarPage = await groupSection.openMonthCalendar()

      // Today is not in a holiday period
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
      ).toBeVisible()
      await expect(
        monthCalendarPage.absenceCell(testChild2.id, today)
          .missingQuestionnaireAnswer
      ).toBeHidden()

      // Missing questionnaire answers are not shown for holiday period dates
      await monthCalendarPage.nextWeekButton.click()
      let date = holidayStart
      while (date <= holidayEnd) {
        await expect(
          monthCalendarPage.absenceCell(testChild2.id, date)
            .missingQuestionnaireAnswer
        ).toBeHidden()
        date = date.addDays(1)
      }
    })
  })

  test('Total reservations and attendances/used service', async () => {
    const serviceNeedOption140h = await Fixture.serviceNeedOption({
      daycareHoursPerMonth: 140
    }).save()
    const serviceNeedOptionDaycare35 = await Fixture.serviceNeedOption({
      daycareHoursPerWeek: 35
    }).save()

    const placementStart = today.addMonths(-1)
    const placementEnd = today.addMonths(1)

    const kaarinaPlacement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      type: 'DAYCARE',
      startDate: placementStart,
      endDate: placementEnd
    }).save()
    await Fixture.serviceNeed({
      placementId: kaarinaPlacement.id,
      optionId: serviceNeedOption140h.id,
      startDate: placementStart,
      endDate: placementEnd,
      confirmedBy: evakaUserId(unitSupervisor.id)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: kaarinaPlacement.id,
      daycareGroupId: group.id,
      startDate: kaarinaPlacement.startDate,
      endDate: kaarinaPlacement.endDate
    }).save()

    await testChild.saveChild()
    const jariPlacement = await Fixture.placement({
      childId: testChild.id,
      unitId: testDaycare.id,
      type: 'DAYCARE',
      startDate: placementStart,
      endDate: placementEnd
    }).save()
    await Fixture.serviceNeed({
      placementId: jariPlacement.id,
      optionId: serviceNeedOptionDaycare35.id,
      startDate: placementStart,
      endDate: placementEnd,
      confirmedBy: evakaUserId(unitSupervisor.id)
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: jariPlacement.id,
      daycareGroupId: group.id,
      startDate: jariPlacement.startDate,
      endDate: jariPlacement.endDate
    }).save()

    const lastMonthWeekdays = [
      ...new FiniteDateRange(today.addMonths(-1), today.addDays(-1)).dates()
    ].filter((date) => !date.isWeekend())
    await postReservations({
      body: lastMonthWeekdays.flatMap((date) =>
        [testChild2.id, testChild.id].map((childId) => ({
          childId,
          date,
          type: 'RESERVATIONS',
          reservation: new TimeRange(LocalTime.of(8, 0), LocalTime.of(16, 0)),
          secondReservation: null
        }))
      )
    })
    await postAttendances({
      body: lastMonthWeekdays.flatMap((date) =>
        date.isWeekend()
          ? []
          : [testChild2.id, testChild.id].map((childId) => ({
              childId,
              unitId: testDaycare.id,
              date,
              arrived: LocalTime.of(8, 15),
              departed: LocalTime.of(16, 30),
              modifiedAt: HelsinkiDateTime.now(),
              modifiedBy: systemInternalUser.id,
              arrivedAddedAt: null,
              arrivedAddedBy: null,
              arrivedModifiedAt: null,
              arrivedModifiedBy: null,
              departedAddedAt: null,
              departedAddedBy: null,
              departedModifiedAt: null,
              departedModifiedBy: null
            }))
      )
    })

    await unitPage.navigateToUnit(testDaycare.id)
    const groupsPage = await unitPage.openGroupsPage()
    const groupSection = await groupsPage.openGroupCollapsible(
      testDaycareGroup.id
    )
    const monthCalendarPage = await groupSection.openMonthCalendar()
    await monthCalendarPage.previousWeekButton.click()
    await monthCalendarPage.assertChildTotalHours(testChild2.id, {
      reservedHours: 160,
      reservedHoursWarning: true,
      usedHours: 170,
      usedHoursWarning: true
    })
    await monthCalendarPage.assertChildTotalHours(testChild.id, {
      reservedHours: 160,
      reservedHoursWarning: false,
      usedHours: 165,
      usedHoursWarning: true
    })
  })
})
