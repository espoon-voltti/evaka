// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type FiniteDateRange from 'lib-common/finite-date-range'
import type { DailyServiceTimesType } from 'lib-common/generated/api-types/dailyservicetimes'
import type { ShiftCareType } from 'lib-common/generated/api-types/serviceneed'
import { shiftCareType } from 'lib-common/generated/api-types/serviceneed'
import type HelsinkiDateTime from 'lib-common/helsinki-date-time'
import type LocalDate from 'lib-common/local-date'
import type { UUID } from 'lib-common/types'

import config from '../../config'
import { expect } from '../../playwright'
import type { Page } from '../../utils/page'
import {
  Checkbox,
  Combobox,
  DatePicker,
  DateRangePicker,
  Element,
  FileUpload,
  Modal,
  Radio,
  Select,
  TextInput
} from '../../utils/page'

import CreateApplicationModal from './applications/create-application-modal'
import { ChildDocumentPage } from './documents/child-document'
import { IncomeSection } from './guardian-information'

export default class ChildInformationPage {
  #deceased: Element
  restrictedWarning: Element
  noGuardianInfo: Element
  #ophPersonOidInput: TextInput
  #editButton: Element
  #toggleDetailsButton: Element
  #ssn: Element
  #streetAddress: Element
  #additionalInformation: Element
  confirmButton: Element

  constructor(private readonly page: Page) {
    this.#deceased = page.findByDataQa('deceased-label')
    this.restrictedWarning = page.findByDataQa('restricted-warning')
    this.noGuardianInfo = page.findByDataQa('no-guardians-info-box')
    this.#ophPersonOidInput = new TextInput(
      page.findByDataQa('person-oph-person-oid')
    )
    this.#editButton = page.findByDataQa('edit-person-settings-button')
    this.#toggleDetailsButton = page.findByDataQa(
      'toggle-person-details-button'
    )
    this.#ssn = page.findByDataQa('person-ssn')
    this.#streetAddress = page.findByDataQa('person-details-street-address')
    this.#additionalInformation = page.findByDataQa('additional-information')
    this.confirmButton = page.findByDataQa('confirm-edited-person-button')
  }

  async navigateToChild(id: UUID) {
    await this.page.goto(config.employeeUrl + '/child-information/' + id)
  }

  async waitUntilLoaded() {
    await expect(
      this.page.find(
        '[data-qa="person-details-section"][data-isloading="false"]'
      )
    ).toBeVisible()
  }

  async toggleSensitiveDetails() {
    await this.#toggleDetailsButton.click()
  }

  async assertSensitiveFieldsHidden() {
    await expect(this.#ssn).toBeHidden()
    await expect(this.#streetAddress).toBeHidden()
    await expect(this.#additionalInformation).toBeHidden()
    await expect(this.#editButton).toBeHidden()
  }

  async assertSensitiveFieldsVisible() {
    await expect(this.#ssn).toBeVisible()
    await expect(this.#streetAddress).toBeVisible()
    await expect(this.#additionalInformation).toBeVisible()
    await expect(this.#editButton).toBeVisible()
  }

  async assertName(lastName: string, firstName: string) {
    await expect(this.page.findByDataQa('person-last-name')).toHaveText(
      lastName
    )
    await expect(this.page.findByDataQa('person-first-names')).toHaveText(
      firstName
    )
  }

  async clickEdit() {
    await this.#editButton.click()
  }

  async deceasedIconIsShown() {
    await expect(this.#deceased).toBeVisible()
  }

  async assertOphPersonOid(expected: string) {
    await expect(this.#ophPersonOidInput).toHaveText(expected)
  }

  async setOphPersonOid(text: string) {
    await this.#ophPersonOidInput.click()
    await this.#ophPersonOidInput.type(text)
    await this.confirmButton.click()
  }

  private async getCollapsiblesVisibility(
    keys?: Collapsible[]
  ): Promise<Record<string, boolean>> {
    const collapsibleArray = Object.entries(collapsibles) as [
      Collapsible,
      { selector: string }
    ][]

    const filteredArray = keys
      ? collapsibleArray.filter(([key]) => keys.includes(key))
      : collapsibleArray

    const collapsibleStatus = filteredArray.map(async ([key, { selector }]) => {
      const isVisible = await this.page.find(selector).visible
      return [key, isVisible] as const
    })
    return Object.fromEntries(await Promise.all(collapsibleStatus))
  }

  async assertCollapsiblesVisible(params: Record<Collapsible, boolean>) {
    await expect.poll(() => this.getCollapsiblesVisibility()).toEqual(params)
  }

  async assertSomeCollapsiblesVisible(
    params: Partial<Record<Collapsible, boolean>>
  ) {
    const keys = Object.keys(params) as Collapsible[]
    await expect
      .poll(() => this.getCollapsiblesVisibility(keys))
      .toEqual(params)
  }

  async openCollapsible<C extends Collapsible>(
    collapsible: C
  ): Promise<SectionFor<C>> {
    const { selector, section } = collapsibles[collapsible]
    const element = this.page.find(selector)
    await element.click()
    return new section(this.page, element) as SectionFor<C>
  }

  additionalInformationSection() {
    return new AdditionalInformationSection(
      this.page,
      this.page.findByDataQa('additional-information-section')
    )
  }
}

class Section extends Element {
  constructor(
    protected page: Page,
    root: Element
  ) {
    super(root)
  }
}

export class AdditionalInformationSection extends Section {
  languageAtHome: Element
  languageAtHomeCombobox: Combobox
  languageAtHomeDetails: Element
  languageAtHomeDetailsInput: TextInput
  specialDietCombobox: Combobox
  participatesInBreakfastCheckbox: Checkbox
  nekkuDietSelect: Combobox

  constructor(page: Page, root: Element) {
    super(page, root)
    this.languageAtHome = page.findByDataQa('person-language-at-home')
    this.languageAtHomeCombobox = new Combobox(
      page.findByDataQa('input-language-at-home')
    )
    this.languageAtHomeDetails = page.findByDataQa(
      'person-language-at-home-details'
    )
    this.languageAtHomeDetailsInput = new TextInput(
      page.findByDataQa('input-language-at-home-details')
    )
    this.specialDietCombobox = new Combobox(page.findByDataQa('diet-input'))
    this.participatesInBreakfastCheckbox = new Checkbox(
      page.findByDataQa('participates-in-breakfast-checkbox')
    )
    this.nekkuDietSelect = new Combobox(page.findByDataQa('nekku-diet-input'))
  }

  medication = this.find('[data-qa="medication"]')
  editBtn = this.find('[data-qa="edit-child-settings-button"]')
  medicationInput = new TextInput(this.find('[data-qa="medication-input"]'))
  confirmBtn = this.find('[data-qa="confirm-edited-child-button"]')
  participatesInBreakfast = this.find(
    '[data-qa="participates-in-breakfast-display"]'
  )
  nekkuDiet = this.find('[data-qa="nekku-diet-display"]')

  readonly specialDiet = this.page.findByDataQa('diet-value-display')

  getNekkuSpecialDietEditor() {
    return new NekkuSpecialDietEditor(
      this.findByDataQa('nekku-special-diet-editor')
    )
  }
}

class DailyServiceTimeSectionBaseForm extends Section {
  async checkType(type: DailyServiceTimesType) {
    await this.findByDataQa(`radio-${type.toLowerCase()}`).click()
  }

  async fillRegularTimeRange(start: string, end: string) {
    await new TextInput(this.findByDataQa('regular-start')).fill(start)
    await new TextInput(this.findByDataQa('regular-end')).fill(end)
  }

  async assertRegularStartInfo(text: string) {
    await expect(this.findByDataQa('regular-start-info')).toHaveText(text)
  }

  async fillIrregularTimeRange(day: string, start: string, end: string) {
    await new TextInput(this.findByDataQa(`${day}-start`)).fill(start)
    await new TextInput(this.findByDataQa(`${day}-end`)).fill(end)
  }
}

class DailyServiceTimeSectionCreationForm extends DailyServiceTimeSectionBaseForm {
  readonly validityPeriodStart = new DatePicker(
    this.findByDataQa('daily-service-times-validity-period-start')
  )

  async submit() {
    await this.findByDataQa('create-times-btn').click()
  }
}

class DailyServiceTimeSectionEditForm extends DailyServiceTimeSectionBaseForm {
  async submit() {
    await this.findByDataQa('modify-times-btn').click()
  }
}

export class AbsenceApplicationsSection extends Section {
  async assertIncompleted(expected: string[]) {
    const table = this.page.findByDataQa('absence-applications-incompleted')
    const rows = table.findAllByDataQa('absence-applications-incompleted-row')
    await expect(rows).toHaveText(expected, { useInnerText: true })
  }

  async assertCompleted(expected: string[]) {
    const table = this.page.findByDataQa('absence-applications-completed')
    const rows = table.findAllByDataQa('absence-applications-completed-row')
    await expect(rows).toHaveText(expected, { useInnerText: true })
  }

  async openRejectModal(index: number) {
    const table = this.page.findByDataQa('absence-applications-incompleted')
    const rows = table.findAllByDataQa('absence-applications-incompleted-row')
    await rows.nth(index).findByDataQa('reject-absence-application').click()
    return new RejectAbsenceApplicationModal(
      this.page.findByDataQa('reject-absence-application-modal')
    )
  }

  async accept(index: number) {
    const table = this.page.findByDataQa('absence-applications-incompleted')
    const rows = table.findAllByDataQa('absence-applications-incompleted-row')
    await rows.nth(index).findByDataQa('accept-absence-application').click()
  }
}

class RejectAbsenceApplicationModal extends Modal {
  readonly reason: TextInput

  constructor(self: Element) {
    super(self)
    this.reason = new TextInput(self.findByDataQa('reason'))
  }
}

export class DailyServiceTimeSection extends Section {
  readonly #createButton = this.findByDataQa('create-daily-service-times')

  private getNthRow(nth: number) {
    return this.findAllByDataQa('daily-service-times-row').nth(nth)
  }

  async create() {
    await this.#createButton.click()

    return new DailyServiceTimeSectionCreationForm(this.page, this.find('form'))
  }

  async assertTableRow(nth: number, title: string, status: string) {
    const row = this.findAllByDataQa('daily-service-times-row').nth(nth)

    await expect(row.findByDataQa('daily-service-times-row-title')).toHaveText(
      title
    )
    await row
      .findByDataQa('status')
      .assertAttributeEquals('data-qa-status', status)
  }

  async toggleTableRowCollapsible(nth: number) {
    await this.getNthRow(nth)
      .findByDataQa('daily-service-times-row-opener')
      .click()
  }

  async assertTableRowCollapsible(nth: number, text: string) {
    const collapsible = this.find(
      `:nth-match([data-qa="daily-service-times-row"], ${
        nth + 1
      }) + [data-qa="daily-service-times-row-collapsible"]`
    )

    await expect(collapsible).toHaveText(text, { useInnerText: true })
  }

  async editTableRow(nth: number) {
    await this.getNthRow(nth)
      .findByDataQa('daily-service-times-row-edit')
      .click()

    const editor = this.find(
      `:nth-match([data-qa="daily-service-times-row"], ${
        nth + 1
      }) + [data-qa="daily-service-times-row-editor"]`
    )

    return new DailyServiceTimeSectionEditForm(this.page, editor)
  }

  async deleteTableRow(nth: number) {
    await this.getNthRow(nth)
      .findByDataQa('daily-service-times-row-delete')
      .click()

    await this.page.findByDataQa('modal-okBtn').click()
  }

  async assertTableRowCount(count: number) {
    await expect(this.findAllByDataQa('daily-service-times-row')).toHaveCount(
      count
    )
  }
}

export class PedagogicalDocumentsSection extends Section {
  readonly startDateElement = this.find(
    '[data-qa="pedagogical-document-start-date"]'
  )

  readonly #document = this.find('[data-qa="pedagogical-document-document"]')

  readonly #descriptionInput = new TextInput(
    this.find('[data-qa="pedagogical-document-description"]')
  )

  readonly descriptionElement = this.find(
    '[data-qa="pedagogical-document-description"]'
  )

  readonly fileUpload = new FileUpload(
    this.findByDataQa('upload-pedagogical-document-attachment-new')
  )

  readonly #create = this.find('[data-qa="button-create-pedagogical-document"]')
  readonly #save = this.find('[data-qa="pedagogical-document-button-save"]')
  readonly #edit = this.find('[data-qa="pedagogical-document-button-edit"]')
  readonly #cancel = this.find('[data-qa="pedagogical-document-button-cancel"]')
  readonly #delete = this.find('[data-qa="pedagogical-document-button-delete"]')

  async save() {
    await this.#save.click()
  }

  async edit() {
    await this.#edit.click()
  }

  async cancel() {
    await this.#cancel.click()
  }

  async delete() {
    await this.#delete.click()
  }

  get document(): Promise<string> {
    return this.#document.text
  }

  async setDescription(text: string) {
    await this.descriptionElement.click()
    await this.#descriptionInput.type(text)
  }

  async addNew() {
    await this.#create.click()
    return new PedagogicalDocumentsSection(this.page, this)
  }
}

export class ChildDocumentsSection extends Section {
  createInternalDocumentButton: Element
  createDecisionDocumentButton: Element
  createExternalDocumentButton: Element
  internalHeader: Element
  decisionHeader: Element
  externalHeader: Element
  createModalTemplateSelect: Select
  createModalCaseSelect: Element
  createModalNewCase: Element
  modalOk: Element
  modalConfirm: Checkbox

  constructor(page: Page, root: Element) {
    super(page, root)
    this.createInternalDocumentButton = page.findByDataQa(
      'create-internal-document'
    )
    this.createDecisionDocumentButton = page.findByDataQa(
      'create-decision-document'
    )
    this.createExternalDocumentButton = page.findByDataQa(
      'create-external-document'
    )
    this.internalHeader = page.findByDataQa('child-documents-title-internal')
    this.decisionHeader = page.findByDataQa('child-documents-title-decision')
    this.externalHeader = page.findByDataQa('child-documents-title-external')
    this.createModalTemplateSelect = new Select(
      page.findByDataQa('template-select')
    )
    this.createModalCaseSelect = page.findByDataQa('case-process-select')
    this.createModalNewCase = page.findByDataQa('new-case')
    this.modalOk = page.findByDataQa('modal-okBtn')
    this.modalConfirm = new Checkbox(page.findByDataQa('confirmation'))
  }

  async selectExistingCase(nth: number) {
    await new Radio(
      this.createModalCaseSelect.findAllByDataQa('existing-case').nth(nth)
    ).check()
  }

  async assertInternalChildDocuments(expectedRows: { id: UUID }[]) {
    const rows = this.page
      .findByDataQa('table-of-internal-child-documents')
      .findAllByDataQa('child-document-row')
    await expect(rows).toHaveCount(expectedRows.length)
    await Promise.all(
      expectedRows.map(async (expected, index) => {
        const row = rows.nth(index)
        await expect(
          row.findByDataQa(`child-document-${expected.id}`)
        ).toBeVisible()
      })
    )
  }

  async openChildDocument(id: UUID) {
    await this.page
      .findByDataQa(`child-document-${id}`)
      .findByDataQa('open-document')
      .click()
    return new ChildDocumentPage(this.page)
  }

  readonly internalChildDocumentRows = this.page
    .findByDataQa('table-of-internal-child-documents')
    .findAllByDataQa('child-document-row')

  internalChildDocuments(nth: number) {
    const row = this.page
      .findByDataQa('table-of-internal-child-documents')
      .findAllByDataQa('child-document-row')
      .nth(nth)

    return {
      openLink: row.findByDataQa('open-document'),
      status: row.findByDataQa('document-status'),
      modified: row.findByDataQa('document-modified-at'),
      published: row.findByDataQa('document-published-at')
    }
  }

  readonly externalChildDocumentRows = this.page
    .findByDataQa('table-of-external-child-documents')
    .findAllByDataQa('child-document-row')

  externalChildDocuments(nth: number) {
    const row = this.page
      .findByDataQa('table-of-external-child-documents')
      .findAllByDataQa('child-document-row')
      .nth(nth)

    return {
      openLink: row.findByDataQa('open-document'),
      status: row.findByDataQa('document-status'),
      sent: row.findByDataQa('document-sent-at'),
      answered: row.findByDataQa('document-answered-at')
    }
  }

  readonly decisionChildDocumentRows = this.page
    .findByDataQa('table-of-decision-child-documents')
    .findAllByDataQa('child-document-row')

  decisionChildDocuments(nth: number) {
    const row = this.page
      .findByDataQa('table-of-decision-child-documents')
      .findAllByDataQa('child-document-row')
      .nth(nth)

    return {
      openLink: row.findByDataQa('open-document'),
      status: row.findByDataQa('document-status'),
      validity: row.findByDataQa('decision-validity'),
      sentAt: row.findByDataQa('document-sent-at'),
      setDecisionValidity: async (start: LocalDate, end: LocalDate | null) => {
        await row.findByDataQa('edit-decision-validity').click()
        const picker = new DateRangePicker(
          this.findByDataQa('decision-validity-picker')
        )
        await picker.fill(start, end ?? '')
        await this.findByDataQa('modal-okBtn').click()
      }
    }
  }
}

export class BackupCaresSection extends Section {
  #createBackupCareButton = this.find('[data-qa="backup-care-create-btn"]')
  #cancelBackupCareFormButton = this.find('[data-qa="cancel-backup-care-form"]')
  #backupCareSelectUnit = new Combobox(
    this.find('[data-qa="backup-care-select-unit"]')
  )

  #startDate = new DatePicker(this.findByDataQa('backup-care-start-date'))
  #endDate = new DatePicker(this.findByDataQa('backup-care-end-date'))

  #backupCares = this.find('[data-qa="backup-cares"]')

  #error = this.findByDataQa('form-error')

  async #fillBackupCareFields(
    daycareName: string | undefined,
    startDate: LocalDate,
    endDate: LocalDate
  ) {
    if (daycareName !== undefined) {
      await this.#backupCareSelectUnit.fillAndSelectFirst(daycareName)
    }
    await this.#startDate.fill(startDate)
    await this.#endDate.fill(endDate)
  }

  async createBackupCare(
    daycareName: string,
    startDate: LocalDate,
    endDate: LocalDate
  ) {
    await this.fillNewBackupCareFields(daycareName, startDate, endDate)
    await this.find('[data-qa="submit-backup-care-form"]').click()
    await expect(this.#backupCares).toBeVisible()
  }

  async fillNewBackupCareFields(
    daycareName: string,
    startDate: LocalDate,
    endDate: LocalDate
  ) {
    await this.#createBackupCareButton.click()
    await this.#fillBackupCareFields(daycareName, startDate, endDate)
  }

  async fillExistingBackupCareRow(
    rowIndex: number,
    startDate: LocalDate,
    endDate: LocalDate
  ) {
    await this.#backupCares
      .findAllByDataQa('backup-care-row')
      .nth(rowIndex)
      .findByDataQa('btn-edit-backup-care')
      .click()
    await this.#fillBackupCareFields(undefined, startDate, endDate)
  }

  async assertError(expectedError: string) {
    await expect(this.#error).toHaveText(expectedError)
  }

  async getBackupCares(): Promise<{ unit: string; period: string }[]> {
    await expect(this.#backupCares).toBeVisible()
    return this.evaluate((el) =>
      Array.from(el.querySelectorAll('[data-qa="backup-care-row"]')).map(
        (row) => ({
          unit: row.querySelector('[data-qa="unit"]')?.textContent ?? '',
          period: row.querySelector('[data-qa="period"]')?.textContent ?? ''
        })
      )
    )
  }

  async deleteBackupCare(index: number) {
    await this.#backupCareRow(index)
      .find('[data-qa="btn-remove-backup-care"]')
      .click()

    const modal = this.#backupCares.find('[data-qa="modal"]')
    await expect(modal).toBeVisible()
    await this.#backupCares.find('[data-qa="modal-okBtn"]').click()
    await expect(modal).toBeHidden()
  }

  async cancelBackupCareForm() {
    await this.#cancelBackupCareFormButton.click()
  }

  #backupCareRow(index: number) {
    return this.#backupCares.findAllByDataQa('backup-care-row').nth(index)
  }
}

interface FamilyContactDetails {
  email: string
  phone: string
  backupPhone: string
}

export class FamilyContactsSection extends Section {
  #row(name: string) {
    return this.find(`[data-qa="table-backup-pickup-row-${name}"]`)
  }

  #familyContactRow(id: string) {
    return this.find(`[data-qa="table-family-contact-row-${id}"]`)
  }

  #createBtn = this.find('[data-qa="create-backup-pickup-btn"]')
  #nameInput = new TextInput(this.find('[data-qa="backup-pickup-name-input"]'))
  #phoneInput = new TextInput(
    this.find('[data-qa="backup-pickup-phone-input"]')
  )
  #modalOk = this.find('[data-qa="modal-okBtn"]')

  async modifyFamilyContactDetails(id: string, data: FamilyContactDetails) {
    const row = this.#familyContactRow(id)
    await row.findByDataQa('family-contact-edit').click()

    await new TextInput(row.findByDataQa('family-contact-email-input')).fill(
      data.email
    )
    await new TextInput(row.findByDataQa('family-contact-phone-input')).fill(
      data.phone
    )
    await new TextInput(
      row.findByDataQa('family-contact-backup-phone-input')
    ).fill(data.backupPhone)

    await row.findByDataQa('family-contact-save').click()
  }

  async assertFamilyContactDetails(id: string, data: FamilyContactDetails) {
    const row = this.#familyContactRow(id)
    await expect(row).toBeVisible()

    if (data.email) {
      await expect(row.findByDataQa('family-contact-email')).toHaveText(
        data.email
      )
    } else {
      await expect(row.findByDataQa('family-contact-email')).toBeHidden()
    }
    if (data.phone) {
      await expect(row.findByDataQa('family-contact-phone')).toHaveText(
        data.phone
      )
    } else {
      await expect(row.findByDataQa('family-contact-phone')).toBeHidden()
    }
    if (data.backupPhone) {
      await expect(row.findByDataQa('family-contact-backup-phone')).toHaveText(
        `${data.backupPhone} (Varanro)`
      )
    } else {
      await expect(row.findByDataQa('family-contact-backup-phone')).toBeHidden()
    }
  }

  async addBackupPickup(name: string, phone: string) {
    await this.#createBtn.click()
    await this.#nameInput.fill(name)
    await this.#phoneInput.type(phone)
    await this.#modalOk.click()
  }

  async assertBackupPickupExists(name: string) {
    await expect(this.#row(name)).toBeVisible()
  }

  async assertBackupPickupDoesNotExist(name: string) {
    await expect(this.#row(name)).toBeHidden()
  }

  async deleteBackupPickup(name: string) {
    await this.#row(name).find('[data-qa="delete-backup-pickup"]').click()
    await this.#modalOk.click()
  }
}

export class GuardiansSection extends Section {
  private guardianRow = (id: UUID) =>
    this.findByDataQa(`table-guardian-row-${id}`)

  async assertGuardianExists(id: UUID) {
    await expect(this.guardianRow(id)).toBeVisible()
  }

  async assertFosterParentExists(
    parentId: string,
    start: LocalDate,
    end: LocalDate | null
  ) {
    const row = this.findByDataQa(`foster-parent-row-${parentId}`)
    await expect(row.findByDataQa('start')).toHaveText(start.format())
    await expect(row.findByDataQa('end')).toHaveText(end?.format() ?? '')
  }

  async removeGuardianEvakaRights(id: UUID) {
    await this.guardianRow(id)
      .findByDataQa('edit-guardian-evaka-rights')
      .click()

    const modal = new Modal(this.page.findByDataQa('evaka-rights-modal'))
    await modal.submit()
    await modal.findByDataQa('denied').click()
    await modal.findByDataQa('confirmation').click()
    await modal.submit()
  }

  async restoreGuardianEvakaRights(id: UUID) {
    await this.guardianRow(id)
      .findByDataQa('edit-guardian-evaka-rights')
      .click()

    const modal = new Modal(this.page.findByDataQa('evaka-rights-modal'))
    await modal.submit()
    await modal.findByDataQa('denied').click()
    await modal.submit()
  }

  async waitUntilNotLoading() {
    await expect(this.findByDataQa('table-of-guardians')).toHaveAttribute(
      'data-loading',
      'false'
    )
  }

  async assertGuardianStatusAllowed(id: UUID) {
    await this.waitUntilNotLoading()
    await expect(
      this.guardianRow(id).findByDataQa('evaka-rights-status')
    ).toHaveText('Sallittu')
  }

  async assertGuardianStatusDenied(id: UUID) {
    await this.waitUntilNotLoading()
    await expect(
      this.guardianRow(id).findByDataQa('evaka-rights-status')
    ).toHaveText('Kielletty')
  }
}

class CreatePlacementModal extends Modal {
  type = new Select(this.findByDataQa('placement-type-select'))
  unit = new Combobox(this.findByDataQa('unit-select'))
  startDate = new DatePicker(this.findByDataQa('create-placement-start-date'))
  endDate = new DatePicker(this.findByDataQa('create-placement-end-date'))
  placeGuarantee = new Checkbox(
    this.findByDataQa('create-placement-place-guarantee')
  )
  confirmRetroactive = new Checkbox(this.findByDataQa('confirm-retroactive'))
  preschoolTermError = this.findByDataQa('preschool-term-error')
}

class PlacementRow extends Element {
  editButton = this.findByDataQa('btn-edit-placement')
  startDateInput = new DatePicker(
    this.findByDataQa('placement-start-date-input')
  )
  endDateInput = new DatePicker(this.findByDataQa('placement-end-date-input'))
  endDate = this.findByDataQa('placement-details-end-date')
  confirmRetroactive = new Checkbox(this.findByDataQa('confirm-retroactive'))
  saveButton = this.findByDataQa('placement-save-button')
  cancelButton = this.findByDataQa('placement-cancel-button')
  preschoolTermError = this.findByDataQa('preschool-term-error')
  startDateOverlapWarning = this.findByDataQa('start-date-overlap-warning')
  endDateOverlapWarning = this.findByDataQa('end-date-overlap-warning')
  backupCareConflictWarning = this.findByDataQa('backup-care-conflict-warning')
}

export class PlacementsSection extends Section {
  placementRow = (id: string) =>
    new PlacementRow(this.findByDataQa(`placement-${id}`))
  #serviceNeedRow = (index: number) =>
    this.findAll('[data-qa="service-need-row"]').nth(index)
  #serviceNeedRowRange = (index: number) =>
    this.#serviceNeedRow(index).findByDataQa('service-need-range')
  #serviceNeedRowOptionName = (index: number) =>
    this.#serviceNeedRow(index).findByDataQa('service-need-name')
  #serviceNeedPartWeek = (index: number) =>
    this.#serviceNeedRow(index).findByDataQa('part-week')
  addMissingServiceNeedButton = this.find(
    '[data-qa="add-new-missing-service-need"]'
  )
  serviceNeedEndDate = new DatePicker(
    this.findByDataQa('service-need-range').findByDataQa('end-date')
  )
  serviceNeedOptionSelect = new Select(
    this.find('[data-qa="service-need-option-select"]')
  )
  serviceNeedPartWeekCheckbox = new Checkbox(
    this.findByDataQa('part-week-checkbox')
  )

  #nthServiceNeedEditButton = (index: number) =>
    this.#serviceNeedRow(index).findByDataQa('service-need-edit')

  nthServiceNeedDeleteButton = (index: number) =>
    this.#serviceNeedRow(index).findByDataQa('service-need-delete')

  confirmDelete = async () => {
    await this.find('[data-qa="modal-okBtn"]').click()
  }

  assertServiceNeedRowCount = async (expected: number) => {
    await expect(this.findAll('[data-qa="service-need-row"]')).toHaveCount(
      expected
    )
  }

  #serviceNeedShiftCareCheckBox = new Checkbox(
    this.findByDataQa('shift-care-toggle')
  )

  #serviceNeedShiftCareRadios = shiftCareType.map(
    (type) => new Radio(this.findByDataQa(`shift-care-type-radio-${type}`))
  )

  serviceNeedSaveButton = this.find('[data-qa="service-need-save"]')
  #terminatedByGuardian = (placementId: string) =>
    this.placementRow(placementId).findByDataQa('placement-terminated')
  partiallyInvalidWarning = this.findByDataQa('partially-invalid-warning')

  async assertPlacementRows(
    rows: { unitName: string; period: string; status: string }[]
  ) {
    const placements = this.findAllByDataQa('placement-row')
    await expect(placements).toHaveCount(rows.length)
    await Promise.all(
      rows.map(async (row, index) => {
        const placement = placements.nth(index)
        await expect(
          placement.findByDataQa('toolbar-accordion-title')
        ).toHaveText(row.unitName)
        await expect(
          placement.findByDataQa('toolbar-accordion-subtitle')
        ).toHaveText(row.period)
        await expect(placement.findByDataQa('placement-toolbar')).toHaveText(
          row.status
        )
      })
    )
  }

  async openPlacement(id: string) {
    const placementRow = this.placementRow(id)
    if ((await placementRow.getAttribute('data-status')) === 'closed') {
      await placementRow.find('[data-qa="collapsible-trigger"]').click()
    }
  }

  async addMissingServiceNeed(
    placementId: string,
    optionName: string,
    shiftCare: ShiftCareType = 'NONE',
    intermittentShiftCare = false,
    partWeek: boolean | null = null
  ) {
    await this.openPlacement(placementId)
    await this.addMissingServiceNeedButton.click()
    await this.serviceNeedOptionSelect.selectOption({ label: optionName })

    if (intermittentShiftCare) {
      const indexOfType = shiftCareType.indexOf(shiftCare)
      await this.#serviceNeedShiftCareRadios[indexOfType].check()
    } else {
      if (shiftCare === 'FULL') {
        await this.#serviceNeedShiftCareCheckBox.check()
      }
    }

    if (partWeek === true) {
      await this.serviceNeedPartWeekCheckbox.check()
    } else if (partWeek === false) {
      await this.serviceNeedPartWeekCheckbox.uncheck()
    } else {
      await expect(this.serviceNeedPartWeekCheckbox).toBeHidden()
    }

    await this.serviceNeedSaveButton.click()
  }

  async assertNthServiceNeedRange(index: number, range: FiniteDateRange) {
    await expect(this.#serviceNeedRowRange(index)).toHaveText(range.format())
  }

  async assertNthServiceNeedName(index: number, optionName: string) {
    await expect(this.#serviceNeedRowOptionName(index)).toHaveText(optionName)
  }

  async assertNthServiceNeedPartWeek(index: number, partWeek: boolean) {
    await expect(this.#serviceNeedPartWeek(index)).toHaveText(
      partWeek ? 'Kyllä' : 'Ei'
    )
  }

  async assertNthServiceNeedShiftCare(
    index: number,
    shiftCareType: ShiftCareType
  ) {
    await expect(
      this.#serviceNeedRow(index).findByDataQa(`shift-care-${shiftCareType}`)
    ).toBeVisible()
  }

  async assertServiceNeedOptions(placementId: string, optionIds: string[]) {
    await this.openPlacement(placementId)
    await this.addMissingServiceNeedButton.click()
    await expect
      .poll(async () => {
        const selectableOptions = await this.serviceNeedOptionSelect
          .findAll('option')
          .evaluateAll((elements) =>
            elements
              .map((e) => e.getAttribute('value'))
              .filter((value): value is string => !!value)
          )
        return selectableOptions.sort()
      })
      .toEqual([...optionIds].sort())
  }

  async assertTerminatedByGuardianIsShown(placementId: string) {
    await expect(this.#terminatedByGuardian(placementId)).toBeVisible()
  }

  async assertTerminatedByGuardianIsNotShown(placementId: string) {
    await expect(
      this.placementRow(placementId).findByDataQa(
        'placement-details-start-date'
      )
    ).toBeVisible()
    await expect(this.#terminatedByGuardian(placementId)).toBeHidden()
  }

  async assertSource(placementId: string, source: string) {
    await expect(
      this.placementRow(placementId).findByDataQa('placement-source')
    ).toHaveText(source)
  }

  async assertCreatedBy(placementId: string, creator: string) {
    await expect(
      this.placementRow(placementId).findByDataQa('placement-created-by')
    ).toHaveText(creator)
  }

  async openCreatePlacementModal() {
    await this.findByDataQa('create-new-placement-button').click()
    return new CreatePlacementModal(this.page.findByDataQa('modal'))
  }

  async createNewPlacement({
    unitName,
    startDate,
    endDate,
    placeGuarantee = false
  }: {
    unitName: string
    startDate: string
    endDate: string
    placeGuarantee?: boolean
  }) {
    const modal = await this.openCreatePlacementModal()
    await modal.unit.fillAndSelectFirst(unitName)
    await modal.startDate.fill(startDate)
    await modal.endDate.fill(endDate)
    if (placeGuarantee) {
      await modal.placeGuarantee.check()
    }
    await modal.submit()
    await expect(modal).toBeHidden()
  }

  async setShiftCareTypeOfNthServiceNeed(
    index: number,
    shiftCare: ShiftCareType
  ) {
    await this.#nthServiceNeedEditButton(index).click()
    const indexOfType = shiftCareType.indexOf(shiftCare)
    await this.#serviceNeedShiftCareRadios[indexOfType].check()
    await this.serviceNeedSaveButton.click()
  }
}

export class ServiceApplicationsSection extends Section {
  undecidedApplication: Element

  constructor(page: Page, root: Element) {
    super(page, root)
    this.undecidedApplication = page.findByDataQa('undecided-application')
  }

  async assertUndecidedApplication(
    startDate: string,
    serviceNeed: string,
    additionalInfo: string
  ) {
    await expect(
      this.undecidedApplication.findByDataQa('start-date')
    ).toHaveText(startDate)
    await expect(
      this.undecidedApplication.findByDataQa('service-need')
    ).toHaveText(serviceNeed)
    await expect(
      this.undecidedApplication.findByDataQa('additional-info')
    ).toHaveText(additionalInfo)
  }

  async acceptApplication() {
    await this.undecidedApplication
      .findByDataQa('accept-application-button')
      .click()
    await this.page.findByDataQa('modal-okBtn').click()
  }

  async rejectApplication(reason: string) {
    await this.undecidedApplication
      .findByDataQa('reject-application-button')
      .click()
    await new TextInput(this.page.findByDataQa('reject-reason')).fill(reason)
    await this.page.findByDataQa('modal-okBtn').click()
  }

  decidedApplication = (n: number) =>
    this.page.findAllByDataQa('decided-application-row').nth(n)

  async assertDecidedApplication(
    n: number,
    startDate: string,
    serviceNeed: string,
    status: string,
    decidedAt: HelsinkiDateTime
  ) {
    await expect(
      this.decidedApplication(n).findByDataQa('start-date')
    ).toHaveText(startDate)
    await expect(
      this.decidedApplication(n).findByDataQa('service-need')
    ).toHaveText(serviceNeed)
    await expect(
      this.decidedApplication(n).findByDataQa('decision-status')
    ).toHaveText(`${status}, ${decidedAt.toLocalDate().format()}`)
  }
}

export class AssistanceSection extends Section {
  createAssistanceNeedVoucherCoefficientBtn: Element
  createAssistanceNeedVoucherCoefficientForm: Element
  editAssistanceNeedVoucherCoefficientForm: Element

  constructor(page: Page, root: Element) {
    super(page, root)
    this.createAssistanceNeedVoucherCoefficientBtn = page.findByDataQa(
      'assistance-need-voucher-coefficient-create-btn'
    )
    this.createAssistanceNeedVoucherCoefficientForm = page.findByDataQa(
      'create-new-assistance-need-voucher-coefficient'
    )
    this.editAssistanceNeedVoucherCoefficientForm = page.findByDataQa(
      'table-assistance-need-voucher-coefficient-editor'
    )
  }

  createAssistanceFactorButton = this.findByDataQa(
    'assistance-factor-create-btn'
  )
  createDaycareAssistanceButton = this.findByDataQa(
    'daycare-assistance-create-btn'
  )
  createPreschoolAssistanceButton = this.findByDataQa(
    'preschool-assistance-create-btn'
  )
  createOtherAssistanceMeasureButton = this.findByDataQa(
    'other-assistance-measure-create-btn'
  )
  assistanceFactorForm = new AssistanceFactorForm(
    this.findByDataQa('assistance-factor-form')
  )
  daycareAssistanceForm = new DaycareAssistanceForm(
    this.findByDataQa('daycare-assistance-form')
  )
  preschoolAssistanceForm = new PreschoolAssistanceForm(
    this.findByDataQa('preschool-assistance-form')
  )
  otherAssistanceMeasureForm = new OtherAssistanceMeasureForm(
    this.findByDataQa('other-assistance-measure-form')
  )
  #assistanceFactorRows = this.findAllByDataQa('assistance-factor-row')
  #daycareAssistanceRows = this.findAllByDataQa('daycare-assistance-row')
  #preschoolAssistanceRows = this.findAllByDataQa('preschool-assistance-row')
  #otherAssistanceMeasureRows = this.findAllByDataQa(
    'other-assistance-measure-row'
  )

  assistanceFactorRow(nth: number): AssistanceFactorRow {
    return new AssistanceFactorRow(this.#assistanceFactorRows.nth(nth))
  }

  async assertAssistanceFactorCount(count: number) {
    await expect(this.#assistanceFactorRows).toHaveCount(count)
  }

  daycareAssistanceRow(nth: number): DaycareAssistanceRow {
    return new DaycareAssistanceRow(this.#daycareAssistanceRows.nth(nth))
  }

  async assertDaycareAssistanceCount(count: number) {
    await expect(this.#daycareAssistanceRows).toHaveCount(count)
  }

  preschoolAssistanceRow(nth: number): PreschoolAssistanceRow {
    return new PreschoolAssistanceRow(this.#preschoolAssistanceRows.nth(nth))
  }

  async assertPreschoolAssistanceCount(count: number) {
    await expect(this.#preschoolAssistanceRows).toHaveCount(count)
  }

  otherAssistanceMeasureRow(nth: number): OtherAssistanceMeasureRow {
    return new OtherAssistanceMeasureRow(
      this.#otherAssistanceMeasureRows.nth(nth)
    )
  }

  async assertOtherAssistanceMeasureCount(count: number) {
    await expect(this.#otherAssistanceMeasureRows).toHaveCount(count)
  }

  readonly assistanceNeedVoucherCoefficientRows = this.page
    .findByDataQa('table-of-assistance-need-voucher-coefficients')
    .findAllByDataQa('table-assistance-need-voucher-coefficient')

  async assistanceNeedVoucherCoefficients(nth: number) {
    const row = this.page
      .findByDataQa('table-of-assistance-need-voucher-coefficients')
      .findAllByDataQa('table-assistance-need-voucher-coefficient')
      .nth(nth)

    return {
      coefficient: await row.findByDataQa(
        'assistance-need-voucher-coefficient-coefficient'
      ).text,
      validityPeriod: await row.findByDataQa(
        'assistance-need-voucher-coefficient-validity-period'
      ).text,
      status: await row
        .findByDataQa('assistance-need-voucher-coefficient-status')
        .getAttribute('data-qa-status'),
      actionCount: await row
        .findByDataQa('assistance-need-voucher-coefficient-actions')
        .findAll('button')
        .count()
    }
  }

  assistanceNeedVoucherCoefficientActions(nth: number) {
    const row = this.page
      .findByDataQa('table-of-assistance-need-voucher-coefficients')
      .findAllByDataQa('table-assistance-need-voucher-coefficient')
      .nth(nth)

    return {
      editBtn: row.findByDataQa('assistance-need-voucher-coefficient-edit-btn'),
      deleteBtn: row.findByDataQa(
        'assistance-need-voucher-coefficient-delete-btn'
      )
    }
  }

  assistanceNeedVoucherCoefficientForm(container: Element) {
    const validityPeriod = container.findByDataQa(
      'input-assistance-need-voucher-coefficient-validity-period'
    )

    return {
      coefficientInput: new TextInput(
        container.findByDataQa('input-assistance-need-voucher-coefficient')
      ),
      validityPeriod: {
        startInput: new TextInput(validityPeriod.findByDataQa('start-date')),
        endInput: new TextInput(validityPeriod.findByDataQa('end-date'))
      },
      saveBtn: container.findByDataQa(
        'assistance-need-voucher-coefficient-save'
      )
    }
  }

  async assistanceNeedVoucherCoefficientModified(nth: number) {
    const row = this.page
      .findByDataQa('table-of-assistance-need-voucher-coefficients')
      .findAllByDataQa('table-assistance-need-voucher-coefficient')
      .nth(nth)

    return await row.findByDataQa('assistance-need-voucher-coefficient-status')
      .text
  }

  readonly modalOkBtn = this.page.findByDataQa('modal-okBtn')
}

abstract class InlineAssistanceForm extends Element {
  validDuring = this.findByDataQa('valid-during')
  startDate = new DatePicker(this.validDuring.findByDataQa('start-date'))
  endDate = new DatePicker(this.validDuring.findByDataQa('end-date'))
  save = this.findByDataQa('save')
  cancel = this.findByDataQa('cancel')

  async fillValidDuring(dateRange: FiniteDateRange) {
    await this.startDate.fill(dateRange.start.format())
    await this.endDate.fill(dateRange.end.format())
  }
}

abstract class InlineAssistanceRow extends Element {
  validDuring = this.findByDataQa('valid-during')
  edit = this.findByDataQa('edit')
  #deleteButton = this.findByDataQa('delete')

  async delete() {
    await this.#deleteButton.click()
    const modal = new Modal(this.locator)
    await modal.submit()
  }
}

class AssistanceFactorForm extends InlineAssistanceForm {
  capacityFactor = new TextInput(this.findByDataQa('capacity-factor'))
}

class AssistanceFactorRow extends InlineAssistanceRow {
  capacityFactor = this.findByDataQa('capacity-factor')
}

class DaycareAssistanceForm extends InlineAssistanceForm {
  level = new Select(this.findByDataQa('level'))
}

class DaycareAssistanceRow extends InlineAssistanceRow {
  level = this.findByDataQa('level')
}

class PreschoolAssistanceForm extends InlineAssistanceForm {
  level = new Select(this.findByDataQa('level'))
}

class PreschoolAssistanceRow extends InlineAssistanceRow {
  level = this.findByDataQa('level')
}

class OtherAssistanceMeasureForm extends InlineAssistanceForm {
  type = new Select(this.findByDataQa('type'))
}

class OtherAssistanceMeasureRow extends InlineAssistanceRow {
  type = this.findByDataQa('type')
}

class FeeAlterationEditorPage {
  dateRangePicker: DateRangePicker
  alterationValueInput: TextInput
  fileUpload: FileUpload
  saveButton: Element

  constructor(readonly page: Page) {
    this.dateRangePicker = new DateRangePicker(
      page.findByDataQa('fee-alteration-date-range-input')
    )
    this.alterationValueInput = new TextInput(
      page.findByDataQa('fee-alteration-amount-input')
    )
    this.fileUpload = new FileUpload(
      page.findByDataQa('fee-alteration-attachment-upload')
    )
    this.saveButton = page.findByDataQa('fee-alteration-editor-save-button')
  }

  async waitUntilReady() {
    await expect(this.dateRangePicker.start).toBeVisible()
  }
}

export class FeeAlterationsSection extends Section {
  #createFeeAlterationButton = this.findByDataQa('create-fee-alteration-button')

  async openNewFeeAlterationEditorPage(): Promise<FeeAlterationEditorPage> {
    await this.#createFeeAlterationButton.click()
    const editorPage = new FeeAlterationEditorPage(this.page)
    await editorPage.waitUntilReady()
    return editorPage
  }

  async assertAlterationDateRange(expected: string, nth = 0) {
    const feeAlterationDates = this.findAllByDataQa('fee-alteration-dates')
    await expect(feeAlterationDates.nth(nth)).toHaveText(expected)
  }

  async assertAlterationAmount(expected: string, nth = 0) {
    const feeAlterationAmounts = this.findAllByDataQa('fee-alteration-amount')
    await expect(feeAlterationAmounts.nth(nth)).toHaveText(expected)
  }

  async assertAttachmentExists(name: string) {
    await expect(
      this.page.findAllByDataQa('attachment').find(`text="${name}"`)
    ).toBeVisible()
  }
}

export class NekkuSpecialDietEditor extends Element {
  getCheckBox(dietId: string, fieldId: string, optionKey: string) {
    return new Checkbox(
      this.findByDataQa(`${dietId}-${fieldId}-${optionKey}-checkbox`)
    )
  }

  getCheckBoxValue(dietId: string, fieldId: string) {
    return this.findByDataQa(`${dietId}-${fieldId}-value`)
  }

  getTextField(dietId: string, fieldId: string) {
    return new TextInput(this.findByDataQa(`${dietId}-${fieldId}-textarea`))
  }

  getTextValue(dietId: string, fieldId: string) {
    return this.findByDataQa(`${dietId}-${fieldId}-value`)
  }
}

class ApplicationsSection extends Section {
  #createApplication = this.find('[data-qa="button-create-application"]')

  async openCreateApplicationModal() {
    await this.#createApplication.click()
    return new CreateApplicationModal(
      this.page,
      this.page.findByDataQa('modal')
    )
  }
}

const collapsibles = {
  absenceApplications: {
    selector: '[data-qa="absence-applications-collapsible"]',
    section: AbsenceApplicationsSection
  },
  dailyServiceTimes: {
    selector: '[data-qa="child-daily-service-times-collapsible"]',
    section: DailyServiceTimeSection
  },
  pedagogicalDocuments: {
    selector: '[data-qa="pedagogical-documents-collapsible"]',
    section: PedagogicalDocumentsSection
  },
  childDocuments: {
    selector: '[data-qa="child-documents-collapsible"]',
    section: ChildDocumentsSection
  },
  backupCares: {
    selector: '[data-qa="backup-cares-collapsible"]',
    section: BackupCaresSection
  },
  familyContacts: {
    selector: '[data-qa="family-contacts-collapsible"]',
    section: FamilyContactsSection
  },
  guardians: {
    selector: '[data-qa="person-guardians-collapsible"]',
    section: GuardiansSection
  },
  placements: {
    selector: '[data-qa="child-placements-collapsible"]',
    section: PlacementsSection
  },
  serviceApplications: {
    selector: '[data-qa="service-applications-collapsible"]',
    section: ServiceApplicationsSection
  },
  assistance: {
    selector: '[data-qa="assistance-collapsible"]',
    section: AssistanceSection
  },
  applications: {
    selector: '[data-qa="applications-collapsible"]',
    section: ApplicationsSection
  },
  feeAlterations: {
    selector: '[data-qa="fee-alteration-collapsible"]',
    section: FeeAlterationsSection
  },
  income: {
    selector: '[data-qa="income-collapsible"]',
    section: IncomeSection
  }
}

type Collapsibles = typeof collapsibles
type Collapsible = keyof Collapsibles
type SectionFor<C extends Collapsible> = InstanceType<
  Collapsibles[C]['section']
>
