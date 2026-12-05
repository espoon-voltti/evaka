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
  MultiSelect,
  Radio,
  Select,
  TextInput
} from '../../../utils/page'

export class DocumentTemplatesListPage {
  createNewButton: Element
  importTemplate: Element
  templateImportModal: TemplateImportModal
  templateModal: TemplateModal
  constructor(private readonly page: Page) {
    this.createNewButton = page.findByDataQa('create-template-button')
    this.importTemplate = page.findByDataQa('import-template')
    this.templateImportModal = new TemplateImportModal(
      page.findByDataQa('template-import-modal').locator
    )
    this.templateModal = new TemplateModal(
      page.findByDataQa('template-modal').locator
    )
  }

  async openTemplate(name: string) {
    await this.page
      .find('[data-qa="template-row"] a', { hasText: name })
      .click()
  }

  async createProcess(params: {
    name: string
    processDefinitionNumber: string
    placementType: string
    archiveDurationMonths?: string
    archiveExternally?: boolean
  }): Promise<DocumentProcessPage> {
    const modal = await this.openCreateProcessModal()
    await modal.nameInput.fill(params.name)
    await modal.processDefinitionNumberInput.fill(
      params.processDefinitionNumber
    )
    await modal.placementTypesSelect.fillAndSelectFirst(params.placementType)
    if (params.archiveDurationMonths) {
      await modal.archiveDurationMonthsInput.fill(params.archiveDurationMonths)
    }
    if (params.archiveExternally) {
      await modal.archiveExternallyCheckbox.check()
    }
    await modal.confirmButton.click()
    const processPage = new DocumentProcessPage(this.page)
    await expect(processPage.name).toHaveText(params.name)
    return processPage
  }

  async openCreateProcessModal(): Promise<DocumentProcessModal> {
    await this.page.findByDataQa('create-process-button').click()
    const modal = new DocumentProcessModal(
      this.page.findByDataQa('process-modal').locator
    )
    await expect(modal).toBeVisible()
    return modal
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

export class DocumentProcessModal extends Element {
  readonly nameInput
  readonly languageSelect
  readonly processDefinitionNumberInput
  readonly archiveDurationMonthsInput
  readonly placementTypesSelect
  readonly archiveExternallyCheckbox
  readonly confirmButton

  constructor(locator: Locator) {
    super(locator)
    this.archiveExternallyCheckbox = new Checkbox(
      this.findByDataQa('process-archive-externally-checkbox')
    )
    this.nameInput = new TextInput(this.findByDataQa('process-name-input'))
    this.languageSelect = new Select(
      this.findByDataQa('process-language-select')
    )
    this.processDefinitionNumberInput = new TextInput(
      this.findByDataQa('process-definition-number')
    )
    this.archiveDurationMonthsInput = new TextInput(
      this.findByDataQa('archive-duration-months')
    )
    this.placementTypesSelect = new MultiSelect(
      this.findByDataQa('process-placement-types-select')
    )
    this.confirmButton = this.findByDataQa('modal-okBtn')
  }
}

export class DocumentProcessPage {
  readonly name: Element
  readonly status: Element
  readonly warnings: Element
  readonly addStepButton: Element
  readonly publishButton: Element
  readonly templateModal: TemplateModal

  constructor(private readonly page: Page) {
    this.name = page.findByDataQa('process-name')
    this.status = page.findByDataQa('process-status')
    this.warnings = page.findByDataQa('process-warnings')
    this.addStepButton = page.findByDataQa('add-step')
    this.publishButton = page.findByDataQa('publish-process')
    this.templateModal = new TemplateModal(
      page.findByDataQa('template-modal').locator
    )
  }

  async addStep(type: string, documentShortName: string) {
    await this.addStepButton.click()
    const modal = this.page.findByDataQa('process-step-modal')
    await new Select(modal.findByDataQa('step-type-select')).selectOption(type)
    await new TextInput(
      modal.findByDataQa('step-document-short-name-input')
    ).fill(documentShortName)
    await modal.findByDataQa('modal-okBtn').click()
    await expect(modal).toBeHidden()
  }

  async openAddTemplateModal(stepNumber: number): Promise<TemplateModal> {
    await this.page.findByDataQa(`add-template-to-step-${stepNumber}`).click()
    await expect(this.templateModal).toBeVisible()
    return this.templateModal
  }

  async publish() {
    await this.publishButton.click()
    await this.page.findByDataQa('modal-okBtn').click()
    await expect(this.publishButton).toBeHidden()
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
