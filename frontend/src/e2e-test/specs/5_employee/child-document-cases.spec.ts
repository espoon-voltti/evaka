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
import { expect, test } from '../../playwright'
import { employeeLogin } from '../../utils/user'

const now = HelsinkiDateTime.of(2023, 2, 1, 12, 10, 0)

test.beforeEach(async () => {
  await resetServiceState()
})

test.describe('Employee - Child document cases', () => {
  test.use({ evakaOptions: { mockedTime: now } })

  let unitSupervisor: DevEmployee

  test.beforeEach(async () => {
    await testCareArea.save()
    await testDaycare.save()
    await testAdult.saveAdult()
    await testChild2.saveChild()
    await Fixture.guardian(testChild2, testAdult).save()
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
      processId: process.id
    }).save()
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Tuen päätös 2023',
      published: true,
      endDecisionWhenUnitChanges: true,
      processId: process.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    let section = await childInformationPage.openCollapsible('childDocuments')

    // any template of the process opens a case
    await section.createCaseDocumentButton.click()
    await expect(section.modalOk).toBeDisabled()
    await section.createModalTemplateSelect.selectOption({
      label: 'Kuulemiskirje'
    })
    await expect(section.createModalJoinsCaseInfo).toBeHidden()
    await section.modalOk.click()

    const invitation = new ChildDocumentPage(page)
    await expect(invitation.status).toHaveText('Luonnos')
    await invitation.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    let card = section.caseCard(0)
    await expect(card.title).toHaveText('Tuen päätös')
    await expect(card.closedChip).toBeHidden()
    // nothing joins the case while the invitation is unfinished
    await expect(card.addDocumentButton).toBeHidden()
    await section.createCaseDocumentButton.click()
    await expect(section.createModalNoTemplates).toBeVisible()
    await expect(section.modalOk).toBeDisabled()
    await page.findByDataQa('modal-cancelBtn').click()

    await card.documentRows.first().findByDataQa('open-document').click()
    await invitation.goToCompletedStatus()
    await runJobs({ mockedTime: now })
    await invitation.returnButton.click()

    // the top-level button tells which case the document joins
    section = await childInformationPage.openCollapsible('childDocuments')
    await section.createCaseDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({
      label: 'Tuen päätös 2023'
    })
    await expect(section.createModalJoinsCaseInfo).toHaveText(
      'Liitetään vireillä olevaan: Tuen päätös -asiakokonaisuuteen'
    )
    await page.findByDataQa('modal-cancelBtn').click()

    card = section.caseCard(0)
    await expect(card.closedChip).toBeHidden()
    await card.addDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({
      label: 'Tuen päätös 2023'
    })
    await section.modalOk.click()

    const decision = new ChildDocumentPage(page)
    await expect(decision.returnButton).toBeVisible()
    await expect(decision.status).toHaveText('Luonnos')
    await decision.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.documentRows).toHaveCount(2)
    // the decision is the case's outcome, so nothing joins after it
    await expect(card.addDocumentButton).toBeHidden()

    // deleting the draft opens the case for other documents again
    await card.documentRows.nth(1).findByDataQa('open-document').click()
    await decision.deleteDraft()
    await expect(decision.returnButton).toBeHidden()
    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.documentRows).toHaveCount(1)
    await expect(card.addDocumentButton).toBeVisible()

    // the decision drives the phases
    await card.addDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({
      label: 'Tuen päätös 2023'
    })
    await section.modalOk.click()
    await expect(decision.returnButton).toBeVisible()
    await decision.proposeDecision(unitSupervisor)
    await decision.acceptDecision(new DateRange(now.toLocalDate(), null))
    await runJobs({ mockedTime: now })
    await decision.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    card = section.caseCard(0)
    await expect(card.closedChip).toHaveText('Päättynyt')
    await expect(card.documentRows).toHaveCount(2)
  })

  test('A hearing invitation is sent with the latest published VASU as an attachment', async ({
    newEvakaPage
  }) => {
    const vasuProcess = await Fixture.documentProcess({
      name: 'Varhaiskasvatussuunnitelma',
      processDefinitionNumber: '12.06.01',
      placementTypes: ['PRESCHOOL']
    }).save()
    await Fixture.documentTemplate({
      type: 'VASU',
      name: 'VASU 2023',
      published: true,
      processId: vasuProcess.id
    }).save()
    const assistanceProcess = await Fixture.documentProcess({
      name: 'Tuen päätös',
      processDefinitionNumber: '12.06.04'
    }).save()
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje',
      published: true,
      processId: assistanceProcess.id,
      attachmentsAllowed: true
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    let section = await childInformationPage.openCollapsible('childDocuments')
    await section.createCaseDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({ label: 'VASU 2023' })
    await section.modalConfirm.check()
    await section.modalOk.click()
    const vasu = new ChildDocumentPage(page)
    await vasu.publish()
    await expect(vasu.sendingConfirmationModal).toBeHidden()
    await runJobs({ mockedTime: now })
    await vasu.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    await section.createCaseDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({
      label: 'Kuulemiskirje'
    })
    await section.modalOk.click()
    const invitation = new ChildDocumentPage(page)
    await invitation.nextStatusButton.click()
    await expect(invitation.hearingInvitationNoAttachments).toBeVisible()
    await page.findByDataQa('modal-cancelBtn').click()
    await invitation.editButton.click()
    await invitation.addAttachment('VASU 2023, julkaistu 01.02.2023')
    await expect(invitation.attachmentRows).toHaveCount(1)
    await expect(invitation.attachmentRows.first()).toContainText('VASU 2023')
    await invitation.previewButton.click()
    await expect(invitation.nextStatusButton).toHaveText('Lähetä kuulemiskirje')
    await invitation.nextStatusButton.click()
    await expect(invitation.hearingInvitationAttachmentLinks).toHaveText([
      'VASU 2023'
    ])
    await invitation.confirmCompletion()
    await runJobs({ mockedTime: now })
    await expect(invitation.attachmentRows).toHaveCount(1)
    await invitation.returnButton.click()

    // the attachment is listed under the invitation
    section = await childInformationPage.openCollapsible('childDocuments')
    await expect(section.caseAttachmentRows).toHaveText([
      'VASU 2023(julkaistu 01.02.2023)'
    ])
  })

  test('A case without a decision can be closed by hand', async ({
    newEvakaPage
  }) => {
    const process = await Fixture.documentProcess().save()
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje',
      published: true,
      processId: process.id
    }).save()
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Tuen päätös 2023',
      published: true,
      endDecisionWhenUnitChanges: true,
      processId: process.id,
      validity: new DateRange(LocalDate.of(2020, 1, 1), null)
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    let section = await childInformationPage.openCollapsible('childDocuments')
    await section.createCaseDocumentButton.click()
    await section.createModalTemplateSelect.selectOption({
      label: 'Kuulemiskirje'
    })
    await section.modalOk.click()
    const invitation = new ChildDocumentPage(page)
    await invitation.goToCompletedStatus()
    await invitation.returnButton.click()

    section = await childInformationPage.openCollapsible('childDocuments')
    const card = section.caseCard(0)
    await card.closeCaseButton.click()
    await page.findByDataQa('modal-okBtn').click()
    await expect(card.closedChip).toHaveText('Päättynyt')
    await expect(card.closeCaseButton).toBeHidden()
  })
})
