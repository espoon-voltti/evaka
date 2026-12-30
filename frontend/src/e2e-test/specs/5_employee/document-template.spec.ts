// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import fs from 'fs'
import { promisify } from 'util'

import config from '../../config'
import { Fixture } from '../../dev-api/fixtures'
import { resetServiceState } from '../../generated/api-clients'
import type { DevEmployee } from '../../generated/api-types'
import { DocumentTemplatesListPage } from '../../pages/employee/documents/document-templates'
import EmployeeNav from '../../pages/employee/employee-nav'
import { test, expect } from '../../playwright'
import type { Page } from '../../utils/page'
import { employeeLogin } from '../../utils/user'

test.describe('Employee - Document templates', () => {
  let admin: DevEmployee
  let page: Page

  test.beforeEach(async ({ evaka }) => {
    await resetServiceState()

    admin = await Fixture.employee().admin().save()
    page = evaka
    await employeeLogin(page, admin)
    await page.goto(config.employeeUrl)
  })

  test('A document template can be exported and imported', async () => {
    const template = await Fixture.documentTemplate({
      content: {
        sections: [
          {
            id: 's1',
            label: 'osio 1',
            infoText: '',
            questions: []
          }
        ]
      }
    }).save()
    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')
    const templates = new DocumentTemplatesListPage(page)

    const jsonPath = await templates.templateRow(template.name).exportToPath()
    // oxlint-disable-next-line typescript/no-unsafe-assignment
    const data = JSON.parse(
      await promisify(fs.readFile)(jsonPath, {
        encoding: 'utf-8'
      })
    )
    // oxlint-disable-next-line typescript/no-unsafe-member-access
    expect(data.name).toEqual(template.name)

    const name = 'Tuodun uusi nimi'

    const importModal = await templates.openImportModal()
    await importModal.file.setInputFiles(jsonPath)
    await importModal.continue.click()
    const modal = templates.templateModal
    await modal.nameInput.fill(name)
    await modal.confirmCreateButton.click()

    await expect(templates.templateRow(name)).toBeVisible()
  })

  test('Duplicating a template keeps it in the same process', async () => {
    const template = await Fixture.documentTemplate({
      name: 'Original Template',
      processDefinitionNumber: '12.34.56',
      archiveDurationMonths: 240,
      confidentiality: {
        durationYears: 50,
        basis: 'Test legal basis'
      },
      deletionRetentionDays: 1825,
      deletionRetentionBasis: 'STATUS_TRANSITION',
      content: {
        sections: [
          {
            id: 's1',
            label: 'osio 1',
            infoText: '',
            questions: []
          }
        ]
      }
    }).save()

    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')
    const templates = new DocumentTemplatesListPage(page)

    await templates.templateRow(template.name).duplicateButton.click()
    const modal = templates.templateModal
    await expect(modal).toBeVisible()

    // the copy goes to the same process, so the archive metadata comes from the process
    await expect(modal).toContainText('12.34.56')
    await expect(modal).toContainText('240')
    await expect(modal.confidentialityDurationYearsInput).toHaveValue('50')
    await expect(modal.confidentialityBasisInput).toHaveValue(
      'Test legal basis'
    )
    await expect(modal.deletionRetentionDaysInput).toHaveValue('1825')
    await modal.deletionRetentionBasisStatusTransition.waitUntilChecked(true)
    await modal.deletionRetentionBasisPlacementEnd.waitUntilChecked(false)
  })
})
