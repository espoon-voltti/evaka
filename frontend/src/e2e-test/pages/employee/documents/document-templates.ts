// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { Locator } from '@playwright/test'

import { expect } from '../../../playwright'
import type { Page } from '../../../utils/page'
import {
  Checkbox,
  Element,
  FileInput,
  Modal,
  MultiSelect,
  Radio,
  Select,
  TextInput
} from '../../../utils/page'

export class DocumentTemplatesListPage {
  createNewButton: Element
  importTemplate: Element
  enivelPushNowButton: Element
  templateImportModal: TemplateImportModal
  templateModal: TemplateModal
  constructor(private readonly page: Page) {
    this.createNewButton = page.findByDataQa('create-template-button')
    this.importTemplate = page.findByDataQa('import-template')
    this.enivelPushNowButton = page.findByDataQa('enivel-push-now')
    this.templateImportModal = new TemplateImportModal(
      page.findByDataQa('template-import-modal').locator
    )
    this.templateModal = new TemplateModal(
      page.findByDataQa('template-modal').locator
    )
  }

  async openTemplate(name: string) {
    await this.page.find('a', { hasText: name }).click()
  }

  async openCreateModal(): Promise<TemplateModal> {
    await this.createNewButton.click()
    await expect(this.templateModal).toBeVisible()
    return this.templateModal
  }

  async openImportModal(): Promise<TemplateImportModal> {
    await this.importTemplate.click()
    await expect(this.templateImportModal).toBeVisible()
    return this.templateImportModal
  }

  templateRow(name: string): DocumentTemplateRow {
    const nameElement = this.page.page.locator('[data-qa="name"]', {
      hasText: name
    })
    return new DocumentTemplateRow(
      this.page.page.locator('[data-qa="template-row"]', {
        has: nameElement
      })
    )
  }
}

export class DocumentTemplateRow extends Element {
  readonly duplicateButton: Element
  readonly exportButton: Element
  constructor(locator: Locator) {
    super(locator)
    this.duplicateButton = this.findByDataQa('duplicate')
    this.exportButton = this.findByDataQa('export')
  }

  async exportToPath(): Promise<string> {
    const downloadPromise = this.locator.page().waitForEvent('download')
    await this.exportButton.click()
    return await (await downloadPromise).path()
  }
}

export class TemplateModal extends Element {
  readonly nameInput
  readonly typeSelect
  readonly placementTypesSelect
  readonly languageSelect
  readonly validityStartInput
  readonly processDefinitionNumberInput
  readonly archiveDurationMonthsInput
  readonly confidentialityDurationYearsInput
  readonly confidentialityBasisInput
  readonly archiveExternallyCheckbox
  readonly deletionRetentionDaysInput
  readonly deletionRetentionBasisPlacementEnd
  readonly deletionRetentionBasisStatusTransition
  readonly confirmCreateButton

  constructor(locator: Locator) {
    super(locator)
    this.nameInput = new TextInput(this.findByDataQa('name-input'))
    this.typeSelect = new Select(this.findByDataQa('type-select'))
    this.placementTypesSelect = new MultiSelect(
      this.findByDataQa('placement-types-select')
    )
    this.languageSelect = new Select(this.findByDataQa('language-select'))
    this.validityStartInput = new TextInput(this.findByDataQa('start-date'))
    this.processDefinitionNumberInput = new TextInput(
      this.findByDataQa('process-definition-number')
    )
    this.archiveDurationMonthsInput = new TextInput(
      this.findByDataQa('archive-duration-months')
    )
    this.confidentialityDurationYearsInput = new TextInput(
      this.findByDataQa('confidentiality-duration-years')
    )
    this.confidentialityBasisInput = new TextInput(
      this.findByDataQa('confidentiality-basis')
    )
    this.archiveExternallyCheckbox = new Checkbox(
      this.findByDataQa('archive-externally-checkbox')
    )
    this.deletionRetentionDaysInput = new TextInput(
      this.findByDataQa('deletion-retention-days')
    )
    this.deletionRetentionBasisPlacementEnd = new Radio(
      this.findByDataQa('deletion-retention-basis-PLACEMENT_END')
    )
    this.deletionRetentionBasisStatusTransition = new Radio(
      this.findByDataQa('deletion-retention-basis-STATUS_TRANSITION')
    )
    this.confirmCreateButton = this.findByDataQa('modal-okBtn')
  }
}

export class TemplateImportModal extends Element {
  readonly cancel: Element
  readonly file: FileInput
  readonly continue: Element
  constructor(locator: Locator) {
    super(locator)
    this.cancel = this.findByDataQa('cancel')
    this.file = new FileInput(this.find('input[type=file]'))
    this.continue = this.findByDataQa('continue')
  }
}

export class DocumentTemplateEditorPage {
  createNewSectionButton: Element
  sectionNameInput: TextInput
  confirmCreateSectionButton: Element
  questionLabelInput: TextInput
  confirmCreateQuestionButton: Element
  publishCheckbox: Checkbox
  saveButton: Element
  enivelPushCheckbox: Checkbox
  enivelPushConfirmationModal: Modal
  constructor(private readonly page: Page) {
    this.createNewSectionButton = page.findByDataQa('create-section-button')
    this.sectionNameInput = new TextInput(page.findByDataQa('name-input'))
    this.confirmCreateSectionButton = page.findByDataQa('modal-okBtn')
    this.questionLabelInput = new TextInput(
      page.findByDataQa('question-label-input')
    )
    this.confirmCreateQuestionButton = page.findByDataQa('modal-okBtn')
    this.publishCheckbox = new Checkbox(
      page.findByDataQa('ready-to-publish-checkbox')
    )
    this.saveButton = page.findByDataQa('save-template')
    this.enivelPushCheckbox = new Checkbox(
      page.findByDataQa('enivel-push-checkbox')
    )
    this.enivelPushConfirmationModal = new Modal(
      page.findByDataQa('enivel-push-confirmation-modal')
    )
  }

  getSection(name: string) {
    return new Section(
      this.page.find('[data-qa="template-section"]', { hasText: name })
    )
  }
}

class Section {
  createNewQuestionButton: Element
  constructor(readonly element: Element) {
    this.createNewQuestionButton = element.findByDataQa(
      'create-question-button'
    )
  }
}
