// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type LocalDate from 'lib-common/local-date'
import type { UUID } from 'lib-common/types'

import { expect } from '../../../playwright'
import type { ElementCollection, Page } from '../../../utils/page'
import { Element, Modal, Select, TextInput } from '../../../utils/page'

import { UnitCalendarPageBase } from './unit-calendar-page-base'
import { UnitMonthCalendarPage } from './unit-month-calendar-page'

export class UnitWeekCalendarPage extends UnitCalendarPageBase {
  async openMonthCalendar(): Promise<UnitMonthCalendarPage> {
    await this.monthModeButton.click()
    return new UnitMonthCalendarPage(this.page)
  }

  childReservations = new UnitChildReservationsTable(
    this.page,
    this.page.findByDataQa('child-reservations-table')
  )
}

export class UnitChildReservationsTable extends Element {
  constructor(
    public page: Page,
    element: Element
  ) {
    super(element)
  }

  #reservationCell = (date: LocalDate, row: number) =>
    this.findByDataQa(`reservation-${date.formatIso()}-${row}`)
  #attendanceCell = (date: LocalDate, row: number) =>
    this.findByDataQa(`attendance-${date.formatIso()}-${row}`)

  #ellipsisMenu = (childId: UUID) =>
    this.findByDataQa(`ellipsis-menu-${childId}`)

  childReservationRows(childId: UUID) {
    return this.findAllByDataQa(`reservation-row-child-${childId}`)
  }

  childAttendanceRows(childId: UUID) {
    return this.findAllByDataQa(`attendance-row-child-${childId}`)
  }

  reservationCells = (childId: UUID, date: LocalDate) =>
    this.childReservationRows(childId).findAllByDataQa(`td-${date.formatIso()}`)

  attendanceCells = (childId: UUID, date: LocalDate) =>
    this.childAttendanceRows(childId).findAllByDataQa(`td-${date.formatIso()}`)

  childAbsenceCells(childId: UUID) {
    return this.findAllByDataQa(
      `reservation-row-child-${childId}`
    ).findAllByDataQa('absence')
  }

  outsideOpeningHoursWarning = (childId: UUID, date: LocalDate, n: number) =>
    this.reservationCells(childId, date)
      .nth(n)
      .findByDataQa('reservation-end')
      .findByDataQa('outside-opening-times')

  childInOtherUnit(childId: UUID) {
    return this.findAllByDataQa(
      `reservation-row-child-${childId}`
    ).findAllByDataQa('in-other-unit')
  }

  childInOtherGroup(childId: UUID) {
    return this.findAllByDataQa(
      `reservation-row-child-${childId}`
    ).findAllByDataQa('in-other-group')
  }

  missingHolidayReservations(childId: UUID) {
    return this.findAllByDataQa(
      `reservation-row-child-${childId}`
    ).findAllByDataQa('holiday-reservation-missing')
  }

  getReservation(date: LocalDate, row: number): Promise<[string, string]> {
    const cell = this.#reservationCell(date, row)
    return Promise.all([
      cell.findByDataQa('reservation-start').text,
      cell.findByDataQa('reservation-end').text
    ])
  }

  getAttendance(date: LocalDate, row: number): Promise<[string, string]> {
    const cell = this.#attendanceCell(date, row)
    return Promise.all([
      cell.findByDataQa('attendance-start').text,
      cell.findByDataQa('attendance-end').text
    ])
  }

  getTotalCounts(): ElementCollection {
    return this.findByDataQa('totals-row').findAll(
      'td:not(:first-child):not(:last-child)'
    )
  }

  async openReservationModal(childId: UUID): Promise<ReservationModal> {
    await this.#ellipsisMenu(childId).click()
    await this.findByDataQa('menu-item-reservation-modal').click()

    return new ReservationModal(this.page.findByDataQa('modal'))
  }

  async assertReservationTooltipContains(
    childId: UUID,
    date: LocalDate,
    nth: number,
    expectedText: string
  ): Promise<void> {
    await this.reservationCells(childId, date)
      .nth(nth)
      .findByDataQa('reservation-start')
      .hover()
    await expect(this.page.findByDataQa('reservation-tooltip')).toContainText(
      expectedText
    )
  }

  async assertAttendanceStartTooltip(
    childId: UUID,
    date: LocalDate,
    nth: number,
    expectedTooltipText: string
  ): Promise<void> {
    await this.attendanceCells(childId, date)
      .nth(nth)
      .findByDataQa('attendance-start')
      .hover()
    await expect(this.page.findByDataQa('attendance-start-tooltip')).toHaveText(
      expectedTooltipText
    )
  }

  async assertCannotOpenChildDateModal(
    childId: UUID,
    date: LocalDate
  ): Promise<void> {
    const cell = this.reservationCells(childId, date).nth(0)
    await cell.hover()
    await expect(cell.findByDataQa('open-details')).toBeHidden()
  }

  async openChildDateModal(
    childId: UUID,
    date: LocalDate
  ): Promise<ChildDatePresenceModal> {
    const cell = this.reservationCells(childId, date).nth(0)
    await cell.hover()
    const editBtn = cell.findByDataQa('open-details')
    await editBtn.click()

    return new ChildDatePresenceModal(this.page.findByDataQa('modal'))
  }
}

export class ChildDatePresenceModal extends Modal {
  notYetReservableHolidayPeriodsInfo = this.findByDataQa(
    'not-yet-reservable-holiday-periods-info'
  )
  addReservationBtn = this.findByDataQa('add-reservation')
  #reservation = (n: number) => this.findByDataQa(`reservation-${n}`)
  reservationStart = (n: number) =>
    new TextInput(this.#reservation(n).findByDataQa('start'))
  reservationEnd = (n: number) =>
    new TextInput(this.#reservation(n).findByDataQa('end'))
  reservationRemove = (n: number) =>
    this.#reservation(n).findByDataQa('remove-btn')

  addAttendanceBtn = this.findByDataQa('add-attendance')
  #attendance = (n: number) => this.findByDataQa(`attendance-${n}`)
  attendanceStart = (n: number) =>
    new TextInput(this.#attendance(n).findByDataQa('start'))
  attendanceEnd = (n: number) =>
    new TextInput(this.#attendance(n).findByDataQa('end'))
  attendanceRemove = (n: number) =>
    this.#attendance(n).findByDataQa('remove-btn')

  addBillableAbsenceBtn = this.findByDataQa('add-billable-absence')
  billableAbsenceType = new Select(
    this.findByDataQa('billable-absence').findByDataQa('type-select')
  )

  addNonbillableAbsenceBtn = this.findByDataQa('add-nonbillable-absence')
  nonbillableAbsenceType = new Select(
    this.findByDataQa('nonbillable-absence').findByDataQa('type-select')
  )
  nonbillableAbsenceRemove = this.findByDataQa(
    'nonbillable-absence'
  ).findByDataQa('remove-btn')

  #absenceWarnings = this.findByDataQa('absence-warnings')
  #warningMissingNonbillableAbsence = this.findByDataQa(
    'missing-nonbillable-absence'
  )
  #warningExtraNonbillableAbsence = this.findByDataQa(
    'extra-nonbillable-absence'
  )
  #warningMissingBillableAbsence = this.findByDataQa('missing-billable-absence')
  #warningExtraBillableAbsence = this.findByDataQa('extra-billable-absence')

  async assertWarnings(
    expectedWarnings: (
      | 'missing-nonbillable-absence'
      | 'extra-nonbillable-absence'
      | 'missing-billable-absence'
      | 'extra-billable-absence'
    )[]
  ) {
    await expect(this.#absenceWarnings).toBeAttached()
    if (expectedWarnings.includes('missing-nonbillable-absence')) {
      await expect(this.#warningMissingNonbillableAbsence).toBeVisible()
    } else {
      await expect(this.#warningMissingNonbillableAbsence).toBeHidden()
    }
    if (expectedWarnings.includes('extra-nonbillable-absence')) {
      await expect(this.#warningExtraNonbillableAbsence).toBeVisible()
    } else {
      await expect(this.#warningExtraNonbillableAbsence).toBeHidden()
    }
    if (expectedWarnings.includes('missing-billable-absence')) {
      await expect(this.#warningMissingBillableAbsence).toBeVisible()
    } else {
      await expect(this.#warningMissingBillableAbsence).toBeHidden()
    }
    if (expectedWarnings.includes('extra-billable-absence')) {
      await expect(this.#warningExtraBillableAbsence).toBeVisible()
    } else {
      await expect(this.#warningExtraBillableAbsence).toBeHidden()
    }
  }
}

export class ReservationModal extends Modal {
  notYetReservableHolidayPeriodsInfo = this.findByDataQa(
    'not-yet-reservable-holiday-periods-info'
  )
  notYetReservableRows = this.findAllByDataQa('not-yet-reservable')
  #repetitionSelect = new Select(this.find('[data-qa="repetition"]'))
  startDate = new TextInput(
    this.findByDataQa('reservation-date-range').findByDataQa('start-date')
  )
  endDate = new TextInput(
    this.findByDataQa('reservation-date-range').findByDataQa('end-date')
  )

  async selectRepetitionType(value: 'DAILY' | 'WEEKLY' | 'IRREGULAR') {
    await this.#repetitionSelect.selectOption(value)
  }

  async setStartTime(time: string, index: number) {
    await new TextInput(
      this.findAll('[data-qa="reservation-start-time"]').nth(index)
    ).fill(time)
  }

  async setEndTime(time: string, index: number) {
    await new TextInput(
      this.findAll('[data-qa="reservation-end-time"]').nth(index)
    ).fill(time)
  }

  async addNewTimeRow(index: number) {
    await this.findAll(`[data-qa="add-new-reservation-timerange"]`)
      .nth(index)
      .click()
  }

  async save() {
    await this.submit()
  }

  async setAbsent() {
    const absentButton = this.find(`[data-qa="set-absent-button"]`)
    await absentButton.click()
  }

  async addReservation(endDate: LocalDate) {
    await this.selectRepetitionType('IRREGULAR')
    await this.endDate.fill(endDate.format())
    await this.setStartTime('10:00', 0)
    await this.setEndTime('16:00', 0)
    await this.save()
  }

  async addAbsence(date: LocalDate) {
    await this.selectRepetitionType('IRREGULAR')
    await this.endDate.fill(date.format())
    await this.setAbsent()
    await this.save()
  }
}
