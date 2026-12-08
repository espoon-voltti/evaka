// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import DateRange from 'lib-common/date-range'
import HelsinkiDateTime from 'lib-common/helsinki-date-time'
import LocalDate from 'lib-common/local-date'

import config from '../../config'
import {
  Fixture,
  testAdult,
  testCareArea,
  testChild2,
  testDaycare
} from '../../dev-api/fixtures'
import { resetServiceState, runJobs } from '../../generated/api-clients'
import type { DevEmployee } from '../../generated/api-types'
import ChildInformationPage from '../../pages/employee/child-information'
import { ChildDocumentPage } from '../../pages/employee/documents/child-document'
import { DocumentTemplatesListPage } from '../../pages/employee/documents/document-templates'
import { expect, test } from '../../playwright'
import { employeeLogin } from '../../utils/user'

const now = HelsinkiDateTime.of(2023, 2, 1, 12, 10, 0)

test.beforeEach(async () => {
  await resetServiceState()
})

test.describe('Employee - Child document cases', () => {
  test.use({ evakaOptions: { mockedTime: now } })

  let admin: DevEmployee
  let unitSupervisor: DevEmployee

  test.beforeEach(async () => {
    await testCareArea.save()
    await testDaycare.save()
    await testAdult.saveAdult()
    await testChild2.saveChild()
    await Fixture.guardian(testChild2, testAdult).save()
    admin = await Fixture.employee().admin().save()
    unitSupervisor = await Fixture.employee()
      .unitSupervisor(testDaycare.id)
      .save()
    await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1),
      type: 'PRESCHOOL'
    }).save()
  })

  test('Admin builds a two-step process and publishes it', async ({
    newEvakaPage
  }) => {
    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/document-templates`)
    const listPage = new DocumentTemplatesListPage(page)

    const processPage = await listPage.createProcess({
      name: 'Tuen päätös',
      processDefinitionNumber: '12.06.04',
      placementType: 'Esiopetus'
    })
    await expect(processPage.status).toHaveText('Luonnos')

    const addTemplate = async (stepNumber: number, name: string) => {
      const modal = await processPage.openAddTemplateModal(stepNumber)
      await modal.nameInput.fill(name)
      await modal.validityStartInput.fill(now.toLocalDate().format())
      await modal.confidentialityBasisInput.fill('JulkL 24.1 § 25')
      await modal.deletionRetentionDaysInput.fill('3650')
      await modal.deletionRetentionBasisPlacementEnd.check()
      await modal.confirmCreateButton.click()
      await expect(modal).toBeHidden()
    }

    await processPage.addStep('HEARING_INVITATION', 'kuulemiskirje')
    await addTemplate(1, 'Kuulemiskirje')
    // a hearing invitation can't end a process
    await expect(processPage.warnings).toContainText('keskeneräinen')
    await expect(processPage.publishButton).toBeDisabled()

    await processPage.addStep('OTHER_DECISION', 'päätös')
    // an empty step blocks publishing too
    await expect(processPage.publishButton).toBeDisabled()
    await addTemplate(2, 'Tuen päätös')
    // every step has a template, but they are still drafts
    await expect(processPage.warnings).not.toContainText('keskeneräinen')
    await expect(processPage.warnings).toContainText('ei ole voimassa')

    await processPage.publish()
    // the templates are still drafts, so the process isn't valid yet
    await expect(processPage.status).toHaveText('Ei voimassa')
    await expect(processPage.addStepButton).toBeHidden()
  })

  test('A case runs from the hearing invitation to the decision', async ({
    newEvakaPage
  }) => {
    const process = await Fixture.documentProcess({
      name: 'Tuen päätös',
      processDefinitionNumber: '12.06.04'
    }).save()
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje',
      published: true,
      processId: process.id,
      processStep: 1
    }).save()
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje, lyhyt',
      published: true,
      processId: process.id,
      processStep: 1
    }).save()
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Tuen päätös 2023',
      published: true,
      endDecisionWhenUnitChanges: true,
      processId: process.id,
      processStep: 2
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    let section = await childInformationPage.openCollapsible('childDocuments')

    // the process is chosen first, then one of its first step's templates
    await section.openNewCaseButton.click()
    await expect(section.createModalProcessSelect).toHaveText('Tuen päätös')
    await expect(section.modalOk).toBeDisabled()
    await expect(section.createModalTemplateSelect).toHaveText(
      /Kuulemiskirje.*Kuulemiskirje, lyhyt/
    )
    await section.createModalTemplateSelect.selectOption({
      label: 'Kuulemiskirje'
    })
    await section.modalOk.click()

    const invitation = new ChildDocumentPage(page)
    await expect(invitation.status).toHaveText('Luonnos')
    await invitation.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    let card = section.caseCard(0)
    await expect(card.title).toHaveText('Tuen päätös')
    await expect(card.identifier).toHaveText('1/12.06.04/2023')
    await expect(card.phase).toHaveText('Vireilletulo')
    // the decision can't start before the invitation is sent
    await expect(card.nextStepButton).toBeHidden()

    await card.documentRows.first().findByDataQa('open-document').click()
    await invitation.goToCompletedStatus()
    await runJobs({ mockedTime: now })
    await invitation.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.phase).toHaveText('Vireilletulo')
    await expect(card.nextStepButton).toBeEnabled()
    await expect(card.nextStepButton).toHaveText('Luo asiakirja')
    await expect(card.repeatStepButton).toBeEnabled()
    await card.nextStepButton.click()

    const decision = new ChildDocumentPage(page)
    await expect(decision.returnButton).toBeVisible()
    await expect(decision.status).toHaveText('Luonnos')
    await decision.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.phase).toHaveText('Valmistelu')
    await expect(card.documentRows).toHaveCount(2)
    // the decision draft locks the invitations
    await expect(card.repeatStepButton).toBeHidden()

    // deleting the draft returns the case to the initial phase
    await card.documentRows.nth(1).findByDataQa('open-document').click()
    await decision.deleteDraft()
    await expect(decision.returnButton).toBeHidden()
    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.phase).toHaveText('Vireilletulo')
    await expect(card.documentRows).toHaveCount(1)
    await expect(card.repeatStepButton).toBeEnabled()

    // the decision drives the rest of the phases
    await card.nextStepButton.click()
    await expect(decision.returnButton).toBeVisible()
    await decision.proposeDecision(unitSupervisor)
    await decision.acceptDecision(new DateRange(now.toLocalDate(), null))
    await runJobs({ mockedTime: now })
    await decision.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.phase).toHaveText('Toimeenpano')
    await expect(card.documentRows).toHaveCount(2)
  })

  test('A case can be closed by hand before the decision', async ({
    newEvakaPage
  }) => {
    const process = await Fixture.documentProcess().save()
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje',
      published: true,
      processId: process.id,
      processStep: 1
    }).save()
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Tuen päätös 2023',
      published: true,
      endDecisionWhenUnitChanges: true,
      processId: process.id,
      processStep: 2,
      validity: new DateRange(LocalDate.of(2020, 1, 1), null)
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    let section = await childInformationPage.openCollapsible('childDocuments')
    await section.openNewCaseButton.click()
    await section.modalOk.click()
    const invitation = new ChildDocumentPage(page)
    await invitation.goToCompletedStatus()
    await invitation.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    const card = section.caseCard(0)
    await card.closeCaseButton.click()
    await page.findByDataQa('modal-okBtn').click()
    await expect(section.caseCard(0).phase).toHaveText('Toimeenpano')
  })
})
