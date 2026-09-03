// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import DateRange from 'lib-common/date-range'
import FiniteDateRange from 'lib-common/finite-date-range'
import type { DocumentContent } from 'lib-common/generated/api-types/document'
import type { PersonId } from 'lib-common/generated/api-types/shared'
import HelsinkiDateTime from 'lib-common/helsinki-date-time'
import { evakaUserId, randomId } from 'lib-common/id-type'
import LocalDate from 'lib-common/local-date'

import config from '../../config'
import {
  Fixture,
  testAdult,
  testCareArea,
  testChild2,
  testDaycare
} from '../../dev-api/fixtures'
import {
  getSentEmails,
  resetServiceState,
  runJobs
} from '../../generated/api-clients'
import type {
  DevDaycare,
  DevDaycareGroup,
  DevDocumentTemplate,
  DevEmployee,
  DevPerson,
  DevPlacement
} from '../../generated/api-types'
import ChildInformationPage from '../../pages/employee/child-information'
import { ChildDocumentPage } from '../../pages/employee/documents/child-document'
import {
  DocumentTemplateEditorPage,
  DocumentTemplatesListPage
} from '../../pages/employee/documents/document-templates'
import EmployeeNav from '../../pages/employee/employee-nav'
import ReportsPage, { ChildDocumentsReport } from '../../pages/employee/reports'
import { UnitPage } from '../../pages/employee/units/unit'
import { expect, test } from '../../playwright'
import type { NewEvakaPage } from '../../playwright'
import type { Page } from '../../utils/page'
import { employeeLogin } from '../../utils/user'

const now = HelsinkiDateTime.of(2023, 2, 1, 12, 10, 0)

test.beforeEach(async () => {
  await resetServiceState()
})

test.describe('Employee - Child documents', () => {
  test.use({ evakaOptions: { mockedTime: now } })

  let admin: DevEmployee
  let unitSupervisor: DevEmployee
  let director: DevEmployee
  let placement: DevPlacement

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
    director = await Fixture.employee({
      firstName: 'Päivi',
      lastName: 'Päättäjä'
    })
      .director()
      .save()
    placement = await Fixture.placement({
      childId: testChild2.id,
      unitId: testDaycare.id,
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1),
      type: 'PRESCHOOL'
    }).save()
  })

  test('Full basic workflow for hojks', async ({ newEvakaPage }) => {
    // Admin creates a template

    let page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')

    const documentTemplatesPage = new DocumentTemplatesListPage(page)
    const modal = await documentTemplatesPage.openCreateModal()
    const documentName = 'HOJKS 2022-2023'
    await modal.nameInput.fill(documentName)
    await modal.typeSelect.selectOption('HOJKS')
    await modal.placementTypesSelect.fillAndSelectFirst('Esiopetus')
    await modal.validityStartInput.fill('01.08.2022')
    await modal.confidentialityDurationYearsInput.fill('100')
    await modal.confidentialityBasisInput.fill('Joku laki §300')
    await modal.processDefinitionNumberInput.fill('12.06.01.SL1.RT34')
    await modal.deletionRetentionDaysInput.fill('1825')
    await modal.deletionRetentionBasisPlacementEnd.check()
    await modal.confirmCreateButton.click()
    await documentTemplatesPage.openTemplate(documentName)

    const templateEditor = new DocumentTemplateEditorPage(page)
    await templateEditor.createNewSectionButton.click()
    const sectionName = 'Eka osio'
    await templateEditor.sectionNameInput.fill(sectionName)
    await templateEditor.confirmCreateSectionButton.click()

    const section = templateEditor.getSection(sectionName)
    await section.element.hover()
    await section.createNewQuestionButton.click()
    const questionName = 'Eka kysymys'
    await templateEditor.questionLabelInput.fill(questionName)
    await templateEditor.confirmCreateQuestionButton.click()

    await templateEditor.publishCheckbox.check()
    await templateEditor.saveButton.click()
    await expect(templateEditor.saveButton).toBeHidden()
    // End of admin creates a template

    // Unit supervisor creates a child document
    page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    let childInformationPage = new ChildInformationPage(page)
    let childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createInternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      'HOJKS 2022-2023'
    )
    await childDocumentsSection.modalConfirm.check()
    await childDocumentsSection.modalOk.click()

    // Fill an answer and return
    let childDocument = new ChildDocumentPage(page)
    await childDocument.editButton.click()
    await expect(childDocument.status).toHaveText('Luonnos')
    const answer = 'Jonkin sortin vastaus'
    let question = childDocument.getTextQuestion(sectionName, questionName)
    await question.fill(answer)
    await expect(childDocument.savingIndicator).toBeHidden()
    await childDocument.previewButton.click()
    await childDocument.returnButton.click()

    // Assert status draft and unpublished, open the document again
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(1)
    let row = childDocumentsSection.internalChildDocuments(0)
    await expect(row.status).toHaveText('Luonnos')
    await expect(row.published).toHaveText('-')
    await row.openLink.click()
    const documentUrl = page.url

    // Assert answer was saved
    await childDocument.editButton.click()
    question = childDocument.getTextQuestion(sectionName, questionName)
    await expect(question).toHaveValue(answer)

    // Publish without changing status
    await childDocument.previewButton.click()
    await childDocument.publish()

    // Assert status and publish time
    await childDocument.returnButton.click()
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(1)
    row = childDocumentsSection.internalChildDocuments(0)
    await expect(row.status).toHaveText('Luonnos')
    await expect(row.published).toHaveText(now.format())

    // go to next status twice
    const later = now.addHours(1)
    page = await newEvakaPage({ mockedTime: later })
    await employeeLogin(page, unitSupervisor)
    await page.goto(documentUrl)
    childDocument = new ChildDocumentPage(page)
    await childDocument.goToNextStatus()
    await expect(childDocument.status).toHaveText('Laadittu')
    await childDocument.goToCompletedStatus()
    await expect(childDocument.status).toHaveText('Valmis')

    // Assert status and times
    await childDocument.returnButton.click()
    childInformationPage = new ChildInformationPage(page)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(1)
    row = childDocumentsSection.internalChildDocuments(0)
    await expect(row.status).toHaveText('Valmis')
    await expect(row.modified).toHaveText(later.format())
    // Content has not changed since last publishing so published time remains the same
    await expect(row.published).toHaveText(now.format())
  })

  test('Pedagogical report only has two states', async ({ newEvakaPage }) => {
    await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()

    // Unit supervisor creates a child document
    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createInternalDocumentButton.click()
    await childDocumentsSection.modalConfirm.check()
    await childDocumentsSection.modalOk.click()

    // go to next status
    const childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')
    await childDocument.goToCompletedStatus()
    await expect(childDocument.status).toHaveText('Valmis')
  })

  test('Document of an ended template is read-only', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_ASSESSMENT',
      published: true,
      name: 'Pedagoginen arvio 2021-2022',
      validity: new DateRange(
        LocalDate.of(2021, 8, 1),
        LocalDate.of(2022, 7, 31)
      )
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}`)
    const childDocument = new ChildDocumentPage(page)

    await expect(childDocument.status).toHaveText('Luonnos')
    await expect(childDocument.templateValidityEndedInfo).toBeVisible()
    await expect(childDocument.editButton).toBeHidden()
    await expect(childDocument.publishButton).toBeHidden()
    await expect(childDocument.nextStatusButton).toBeHidden()
  })

  test('Edit view of an ended template redirects to the read view', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_ASSESSMENT',
      published: true,
      name: 'Pedagoginen arvio 2021-2022',
      validity: new DateRange(
        LocalDate.of(2021, 8, 1),
        LocalDate.of(2022, 7, 31)
      )
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}/edit`)
    const childDocument = new ChildDocumentPage(page)

    await expect(childDocument.templateValidityEndedInfo).toBeVisible()
    await expect(page.page).toHaveURL(
      `${config.employeeUrl}/child-documents/${document.id}`
    )
  })

  test('Edit view redirects to the read view when saving fails because the template has ended', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true,
      validity: new DateRange(now.toLocalDate().subDays(30), now.toLocalDate())
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}/edit`)
    const childDocument = new ChildDocumentPage(page)

    await page.page.route(
      `**/api/employee/child-documents/${document.id}/content`,
      (route) =>
        route.continue({
          headers: {
            ...route.request().headers(),
            evakamockedtime: now.addHours(24).formatIso()
          }
        })
    )
    await childDocument.getTextQuestion('osio 1', 'kysymys 1').fill('vastaus')

    await expect(page.page).toHaveURL(
      `${config.employeeUrl}/child-documents/${document.id}`
    )
    await expect(childDocument.editButton).toBeVisible()
  })

  test('Opening and leaving the edit view does not change the modification time', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const modifiedAt = now.subHours(24)
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] },
      modifiedAt
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}/edit`)
    const childDocument = new ChildDocumentPage(page)
    await childDocument.previewButton.click()
    await childDocument.returnButton.click()

    const childDocumentsSection = await new ChildInformationPage(
      page
    ).openCollapsible('childDocuments')
    await expect(
      childDocumentsSection.internalChildDocuments(0).modified
    ).toHaveText(modifiedAt.format())
  })

  test('Leaving the edit view after a failed save asks for confirmation', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}/edit`)
    const childDocument = new ChildDocumentPage(page)

    await page.page.route(
      `**/api/employee/child-documents/${document.id}/content`,
      (route) => route.abort()
    )
    await childDocument.getTextQuestion('osio 1', 'kysymys 1').fill('vastaus')
    await expect(childDocument.saveError).toBeVisible()

    let dialogMessage: string | undefined
    page.page.once('dialog', (dialog) => {
      dialogMessage = dialog.message()
      void dialog.dismiss()
    })
    await childDocument.returnButton.click()

    await expect
      .poll(() => dialogMessage)
      .toBe('Kaikkia muutoksia ei ole tallennettu. Haluatko varmasti poistua?')
    await expect(page.page).toHaveURL(
      `${config.employeeUrl}/child-documents/${document.id}/edit`
    )

    page.page.once('dialog', (dialog) => void dialog.accept())
    await childDocument.returnButton.click()
    await expect(page.page).toHaveURL(
      `${config.employeeUrl}/child-information/${testChild2.id}`
    )
  })

  test('Edit view can be left without confirmation when saving fails because of the lock', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}/edit`)
    const childDocument = new ChildDocumentPage(page)

    await page.page.route(
      `**/api/employee/child-documents/${document.id}/content`,
      (route) =>
        route.fulfill({ status: 409, json: { errorCode: 'invalid-lock' } })
    )
    await childDocument.getTextQuestion('osio 1', 'kysymys 1').fill('vastaus')
    await childDocument.closeConcurrentEditErrorModal()

    await expect(page.page).toHaveURL(
      `${config.employeeUrl}/child-documents/${document.id}`
    )
  })

  test('Pending decision proposal of an ended template cannot be decided', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      endDecisionWhenUnitChanges: true,
      published: true,
      name: 'Päätösasiakirja 2021-2022',
      validity: new DateRange(
        LocalDate.of(2021, 8, 1),
        LocalDate.of(2022, 7, 31)
      )
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      status: 'DECISION_PROPOSAL',
      decisionMaker: director.id
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, director)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}`)
    const childDocument = new ChildDocumentPage(page)

    await expect(childDocument.status).toHaveText('Päätösesitys')
    await expect(childDocument.templateValidityEndedInfo).toContainText(
      'päätösesityksestä'
    )
    await expect(childDocument.acceptDecisionButton).toBeHidden()
    await expect(childDocument.rejectDecisionButton).toBeHidden()
  })

  test('Completed document of an ended template has no read-only info', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_ASSESSMENT',
      published: true,
      name: 'Pedagoginen arvio 2021-2022',
      validity: new DateRange(
        LocalDate.of(2021, 8, 1),
        LocalDate.of(2022, 7, 31)
      )
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      status: 'COMPLETED'
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-documents/${document.id}`)
    const childDocument = new ChildDocumentPage(page)

    await expect(childDocument.status).toHaveText('Valmis')
    await expect(childDocument.templateValidityEndedInfo).toBeHidden()
  })

  test('A decision is filed under the case opened by the hearing invitation', async ({
    newEvakaPage
  }) => {
    // both templates must be filed under the same process definition number
    const processDefinitionNumber = '12.06.01.SL1.RT34'
    await Fixture.documentTemplate({
      type: 'HEARING_INVITATION',
      name: 'Kuulemiskirje',
      published: true,
      processDefinitionNumber,
      archiveDurationMonths: 120
    }).save()
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Tuen päätös',
      published: true,
      endDecisionWhenUnitChanges: true,
      processDefinitionNumber,
      archiveDurationMonths: 120
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')

    // hearing invitations are offered alongside decisions
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.createModalTemplateSelect.selectOption({
      label: 'Kuulemiskirje'
    })
    // no case exists yet, so there is nothing to join
    await expect(childDocumentsSection.createModalCaseSelect).toBeHidden()
    await childDocumentsSection.modalOk.click()

    // completing the invitation sends it to the guardians
    const invitation = new ChildDocumentPage(page)
    await expect(invitation.status).toHaveText('Luonnos')
    await invitation.goToCompletedStatus()
    await expect(invitation.status).toHaveText('Valmis')
    await runJobs({ mockedTime: now })
    await invitation.returnButton.click()

    // the decision can now be added to the invitation's case
    const documentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await documentsSection.createDecisionDocumentButton.click()
    await documentsSection.createModalTemplateSelect.selectOption({
      label: 'Tuen päätös'
    })
    await expect(documentsSection.createModalCaseSelect).toBeVisible()
    await documentsSection.selectExistingCase(0)
    await documentsSection.modalOk.click()

    const decision = new ChildDocumentPage(page)
    await expect(decision.status).toHaveText('Luonnos')
    await decision.returnButton.click()

    // both documents are listed together
    const finalSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(finalSection.decisionChildDocumentRows).toHaveCount(2)
  })

  test('Accepting, editing validity, and annulling decision', async ({
    newEvakaPage
  }) => {
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      endDecisionWhenUnitChanges: true,
      published: true
    }).save()

    // Unit supervisor creates a decision document
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    let childInformationPage = new ChildInformationPage(page)
    let childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.modalOk.click()

    let childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')

    // send to decision maker (director)
    await childDocument.proposeDecision(director)
    await expect(childDocument.status).toHaveText('Päätösesitys')

    // only the assigned decision maker can accept the decision
    await expect(childDocument.acceptDecisionButton).toBeHidden()

    // Director makes a decision
    const directorPage = await newEvakaPage()
    await employeeLogin(directorPage, director)
    await directorPage.goto(config.employeeUrl)
    const nav = new EmployeeNav(directorPage)
    await nav.assertTabNotificationsCount('reports', 1)
    await nav.openTab('reports')
    const reportsPage = new ReportsPage(directorPage)
    const reportPage = await reportsPage.openChildDocumentDecisionsReport()
    await expect(reportPage.childDocumentDetails).toHaveCount(1)

    childDocument = await reportPage.clickDocument(0)
    const validity = new DateRange(
      now.toLocalDate().addDays(2),
      now.toLocalDate().addDays(7)
    )
    await childDocument.acceptDecision(validity)
    await expect(childDocument.status).toHaveText('Myönnetty')

    await directorPage.goto(config.employeeUrl)
    await new EmployeeNav(directorPage).assertTabNotificationsCount(
      'reports',
      0
    )

    // Admin edits the validity date range
    const editTime = now.withDate(now.toLocalDate().addDays(1))
    page = await newEvakaPage({ mockedTime: editTime })
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    childInformationPage = new ChildInformationPage(page)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.decisionChildDocumentRows).toHaveCount(1)
    const row = childDocumentsSection.decisionChildDocuments(0)
    const newStart = now.toLocalDate().addDays(3)
    const newEnd = now.toLocalDate().addDays(10)
    await row.setDecisionValidity(newStart, newEnd)
    await expect(row.validity).toHaveText(
      new DateRange(newStart, newEnd).format()
    )

    // Director annuls the decision
    await childDocument.annulDecision('Perustelut mitätöinnille')
    await expect(childDocument.status).toHaveText('Mitätöity')
    await expect(childDocument.annulReason).toHaveText(
      'Perustelut mitätöinnille'
    )
  })

  test('Rejecting decision', async ({ newEvakaPage }) => {
    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      endDecisionWhenUnitChanges: true,
      published: true
    }).save()

    // Unit supervisor creates a decision document
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.modalOk.click()

    let childDocument = new ChildDocumentPage(page)
    await childDocument.proposeDecision(director)
    const documentUrl = page.url

    // Director makes a rejected decision
    page = await newEvakaPage()
    await employeeLogin(page, director)
    await page.goto(documentUrl)
    childDocument = new ChildDocumentPage(page)
    await childDocument.rejectDecision()
    await expect(childDocument.status).toHaveText('Ei myönnetty')
  })

  test('Staff cannot create decision documents', async ({ newEvakaPage }) => {
    const group1: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()

    const staffEmployee = await Fixture.employee()
      .staff(testDaycare.id)
      .groupAcl(group1.id)
      .save()

    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      endDecisionWhenUnitChanges: true,
      published: true
    }).save()

    await Fixture.groupPlacement({
      daycareGroupId: group1.id,
      daycarePlacementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()

    const page = await newEvakaPage()

    // Staff employee opens child information page
    await employeeLogin(page, staffEmployee)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')

    // Verify the create decision document button is not present
    await expect(childDocumentsSection.decisionHeader).toBeVisible()
    await expect(
      childDocumentsSection.createDecisionDocumentButton
    ).toBeHidden()
  })

  test('Staff can create CITIZEN_BASIC document for child with placement starting in less than 60 days', async ({
    newEvakaPage
  }) => {
    const group1: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()

    const staffEmployee = await Fixture.employee()
      .staff(testDaycare.id)
      .groupAcl(group1.id)
      .save()

    const childFuture = await Fixture.person({
      id: randomId<PersonId>(),
      ssn: '080214A9257',
      firstName: 'Future',
      lastName: 'Child',
      dateOfBirth: LocalDate.of(2014, 2, 8)
    }).saveChild()

    await Fixture.guardian(childFuture, testAdult).save()

    // placement starts inside the citizen-document creation window
    const futurePlacement = await Fixture.placement({
      childId: childFuture.id,
      unitId: testDaycare.id,
      startDate: now.toLocalDate().addDays(45),
      endDate: now.toLocalDate().addYears(1),
      type: 'DAYCARE'
    }).save()

    await Fixture.groupPlacement({
      daycareGroupId: group1.id,
      daycarePlacementId: futurePlacement.id,
      startDate: futurePlacement.startDate,
      endDate: futurePlacement.endDate
    }).save()
    const documentName = 'Huoltajan kanssa täytettävä lomake'
    await Fixture.documentTemplate({
      type: 'CITIZEN_BASIC',
      name: documentName,
      published: true
    }).save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })

    // Staff employee opens child information page
    await employeeLogin(page, staffEmployee)
    await page.goto(`${config.employeeUrl}/child-information/${childFuture.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')

    // Verify the create external document button is visible and enabled
    await expect(childDocumentsSection.externalHeader).toBeVisible()
    await expect(
      childDocumentsSection.createExternalDocumentButton
    ).toBeVisible()

    // Create the document
    await childDocumentsSection.createExternalDocumentButton.click()

    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      documentName
    )
    await childDocumentsSection.modalOk.click()

    // Verify document was created successfully
    const childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')
  })

  test('Staff cannot see child documents section for child with placement starting in more than 60 days', async ({
    newEvakaPage
  }) => {
    const group1: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()

    const staffEmployee = await Fixture.employee()
      .staff(testDaycare.id)
      .groupAcl(group1.id)
      .save()

    const childFuture = await Fixture.person({
      id: randomId<PersonId>(),
      ssn: '080214A9257',
      firstName: 'Future',
      lastName: 'Child',
      dateOfBirth: LocalDate.of(2014, 2, 8)
    }).saveChild()

    await Fixture.guardian(childFuture, testAdult).save()

    // Create a placement that starts in 70 days (outside the 60-day window)
    const futurePlacement = await Fixture.placement({
      childId: childFuture.id,
      unitId: testDaycare.id,
      startDate: now.toLocalDate().addDays(70),
      endDate: now.toLocalDate().addYears(1),
      type: 'DAYCARE'
    }).save()

    await Fixture.groupPlacement({
      daycareGroupId: group1.id,
      daycarePlacementId: futurePlacement.id,
      startDate: futurePlacement.startDate,
      endDate: futurePlacement.endDate
    }).save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })

    // Staff employee opens child information page
    await employeeLogin(page, staffEmployee)
    await page.goto(`${config.employeeUrl}/child-information/${childFuture.id}`)
    const childInformationPage = new ChildInformationPage(page)
    await childInformationPage.waitUntilLoaded()

    await childInformationPage.assertSomeCollapsiblesVisible({
      childDocuments: false
    })
  })

  test('Staff can see child documents section for child with backup care in their group', async ({
    newEvakaPage
  }) => {
    const primaryGroup: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()

    const backupCareDaycare: DevDaycare = await Fixture.daycare({
      areaId: testCareArea.id,
      name: 'Backup Care Daycare',
      enabledPilotFeatures: [
        'VASU_AND_PEDADOC',
        'OTHER_DECISION',
        'CITIZEN_BASIC_DOCUMENT'
      ]
    }).save()

    const backupCareGroup: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: backupCareDaycare.id,
      name: 'Backup Care Group'
    }).save()

    const backupCareStaff = await Fixture.employee({
      firstName: 'Kaarlo',
      lastName: 'Kasvattaja'
    })
      .staff(backupCareDaycare.id)
      .groupAcl(backupCareGroup.id)
      .save()

    const child = await Fixture.person({
      id: randomId<PersonId>(),
      ssn: '050115A975B',
      firstName: 'Tesmi',
      lastName: 'Lapsinen',
      dateOfBirth: LocalDate.of(2015, 1, 1)
    }).saveChild()

    await Fixture.guardian(child, testAdult).save()

    const primaryPlacement = await Fixture.placement({
      childId: child.id,
      unitId: testDaycare.id,
      startDate: now.toLocalDate().subMonths(6),
      endDate: now.toLocalDate().addYears(1),
      type: 'DAYCARE'
    }).save()

    await Fixture.groupPlacement({
      daycareGroupId: primaryGroup.id,
      daycarePlacementId: primaryPlacement.id,
      startDate: primaryPlacement.startDate,
      endDate: primaryPlacement.endDate
    }).save()

    await Fixture.backupCare({
      childId: child.id,
      unitId: backupCareDaycare.id,
      groupId: backupCareGroup.id,
      period: new FiniteDateRange(
        now.toLocalDate(),
        now.toLocalDate().addDays(1)
      )
    }).save()

    await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, backupCareStaff)
    await page.goto(`${config.employeeUrl}/child-information/${child.id}`)

    const childInformationPage = new ChildInformationPage(page)

    await childInformationPage.assertSomeCollapsiblesVisible({
      childDocuments: true
    })

    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(
      childDocumentsSection.createInternalDocumentButton
    ).toBeVisible()
  })

  test('Edit mode cannot be entered for 15 minutes after another use has edited the document content', async ({
    newEvakaPage
  }) => {
    await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()

    // Unit supervisor creates a child document
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    let childInformationPage = new ChildInformationPage(page)
    let childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createInternalDocumentButton.click()
    await childDocumentsSection.modalConfirm.check()
    await childDocumentsSection.modalOk.click()
    let childDocument = new ChildDocumentPage(page)
    await childDocument.editButton.click()
    await expect(childDocument.status).toHaveText('Luonnos')
    await expect(childDocument.savingIndicator).toBeHidden()

    // Admin tries to open the document in edit mode too soon
    page = await newEvakaPage({ mockedTime: now.addMinutes(3) })
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    childInformationPage = new ChildInformationPage(page)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(1)
    await childDocumentsSection.internalChildDocuments(0).openLink.click()
    childDocument = new ChildDocumentPage(page)
    await childDocument.editButton.click()
    await childDocument.closeConcurrentEditErrorModal()
    // back in read mode
    await expect(childDocument.editButton).toBeVisible()

    // Admin opens the document in edit mode after lock expires
    page = await newEvakaPage({ mockedTime: now.addMinutes(6) })
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    childInformationPage = new ChildInformationPage(page)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(1)
    await childDocumentsSection.internalChildDocuments(0).openLink.click()
    childDocument = new ChildDocumentPage(page)
    await childDocument.editButton.click()
    await childDocument.previewButton.click()
  })

  async function editLaterInAnotherPage(
    newEvakaPage: NewEvakaPage,
    editUrl: string,
    user: DevEmployee,
    answer: string
  ) {
    const page = await newEvakaPage({ mockedTime: now.addMinutes(6) })
    await employeeLogin(page, user)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    await childDocument.getTextQuestion('osio 1', 'kysymys 1').fill(answer)
    await expect(childDocument.savingIndicator).toBeHidden()
  }

  test('Switching back to an open edit view after another user has changed the document tells that it has changed', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] }
    }).save()
    const editUrl = `${config.employeeUrl}/child-documents/${document.id}/edit`

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    const answer = childDocument.getTextQuestion('osio 1', 'kysymys 1')
    await expect(answer.locator).toHaveValue('')

    await editLaterInAnotherPage(
      newEvakaPage,
      editUrl,
      unitSupervisor,
      'Toisen vastaus'
    )

    // The user returns after the other user's lock has expired
    await page.page.evaluate((later) => {
      ;(window as unknown as { evaka: { mockedTime: Date } }).evaka.mockedTime =
        new Date(later)
      window.dispatchEvent(new Event('focus'))
    }, now.addMinutes(12).formatIso())
    await childDocument.documentModifiedModal.submit()
    await expect(childDocument.getTextAnswer('osio 1', 'kysymys 1')).toHaveText(
      'Toisen vastaus'
    )
  })

  test('Switching back to an open edit view shows who is editing the document now', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] }
    }).save()
    const editUrl = `${config.employeeUrl}/child-documents/${document.id}/edit`

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    await expect(
      childDocument.getTextQuestion('osio 1', 'kysymys 1').locator
    ).toHaveValue('')

    await editLaterInAnotherPage(
      newEvakaPage,
      editUrl,
      unitSupervisor,
      'Toisen vastaus'
    )

    await page.page.evaluate(() => window.dispatchEvent(new Event('focus')))
    await expect(childDocument.concurrentEditErrorModal).toContainText(
      `${unitSupervisor.lastName} ${unitSupervisor.firstName}`
    )
    await childDocument.closeConcurrentEditErrorModal()
    await expect(childDocument.getTextAnswer('osio 1', 'kysymys 1')).toHaveText(
      'Toisen vastaus'
    )
  })

  test('Typing in an open edit view after another user has changed the document tells that it has changed', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] }
    }).save()
    const editUrl = `${config.employeeUrl}/child-documents/${document.id}/edit`

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    const answer = childDocument.getTextQuestion('osio 1', 'kysymys 1')
    await expect(answer.locator).toHaveValue('')

    await editLaterInAnotherPage(
      newEvakaPage,
      editUrl,
      unitSupervisor,
      'Toisen vastaus'
    )

    // The user returns after the other user's lock has expired
    await page.page.evaluate((later) => {
      ;(window as unknown as { evaka: { mockedTime: Date } }).evaka.mockedTime =
        new Date(later)
    }, now.addMinutes(12).formatIso())
    await answer.fill('Oma vastaus')

    await childDocument.documentModifiedModal.submit()
    await expect(childDocument.getTextAnswer('osio 1', 'kysymys 1')).toHaveText(
      'Toisen vastaus'
    )
  })

  test('Typing in an open edit view shows who is editing the document now', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] }
    }).save()
    const editUrl = `${config.employeeUrl}/child-documents/${document.id}/edit`

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    const answer = childDocument.getTextQuestion('osio 1', 'kysymys 1')
    await expect(answer.locator).toHaveValue('')

    await editLaterInAnotherPage(
      newEvakaPage,
      editUrl,
      unitSupervisor,
      'Toisen vastaus'
    )

    // The user returns while the other user still holds the lock
    await page.page.evaluate((later) => {
      ;(window as unknown as { evaka: { mockedTime: Date } }).evaka.mockedTime =
        new Date(later)
    }, now.addMinutes(7).formatIso())
    await answer.fill('Oma vastaus')

    await expect(childDocument.concurrentEditErrorModal).toContainText(
      `${unitSupervisor.lastName} ${unitSupervisor.firstName}`
    )
    await childDocument.closeConcurrentEditErrorModal()
    await expect(childDocument.getTextAnswer('osio 1', 'kysymys 1')).toHaveText(
      'Toisen vastaus'
    )
  })

  test('Typing in an open edit view after the same user has changed the document on another computer tells that it has changed', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'PEDAGOGICAL_REPORT',
      published: true
    }).save()
    const document = await Fixture.childDocument({
      childId: testChild2.id,
      templateId: template.id,
      content: { answers: [] }
    }).save()
    const editUrl = `${config.employeeUrl}/child-documents/${document.id}/edit`

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(editUrl)
    const childDocument = new ChildDocumentPage(page)
    const answer = childDocument.getTextQuestion('osio 1', 'kysymys 1')
    await expect(answer.locator).toHaveValue('')

    await editLaterInAnotherPage(
      newEvakaPage,
      editUrl,
      admin,
      'Toisen tietokoneen vastaus'
    )

    await answer.fill('Oma vastaus')

    await childDocument.documentModifiedModal.submit()
    await expect(childDocument.getTextAnswer('osio 1', 'kysymys 1')).toHaveText(
      'Toisen tietokoneen vastaus'
    )
  })

  test('Child documents report shows document status', async ({
    newEvakaPage
  }) => {
    const daycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()
    const template = await Fixture.documentTemplate({
      type: 'VASU',
      published: true,
      name: 'Vasu 2022-2023',
      placementTypes: ['DAYCARE']
    }).save()

    const child1 = await Fixture.person().saveChild()
    const placement1 = await Fixture.placement({
      childId: child1.id,
      unitId: testDaycare.id,
      type: 'DAYCARE',
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: daycareGroup.id,
      daycarePlacementId: placement1.id,
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1)
    }).save()

    const child2 = await Fixture.person({
      ssn: null
    }).saveChild()
    const placement2 = await Fixture.placement({
      childId: child2.id,
      unitId: testDaycare.id,
      type: 'DAYCARE',
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1)
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: daycareGroup.id,
      daycarePlacementId: placement2.id,
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1)
    }).save()

    await Fixture.childDocument({
      childId: child1.id,
      templateId: template.id,
      status: 'DRAFT'
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/reports/child-documents`)

    const report = new ChildDocumentsReport(page)
    await report.unitSelector.open()
    await report.unitSelector.expandAll()
    await report.unitSelector.option(testDaycare.id).check()
    await report.unitSelector.close()
    await report.templateSelector.open()
    await report.templateSelector.expandAll()
    await report.templateSelector.option(template.id).check()
    await report.templateSelector.close()

    const unitRow = report.getUnitRow(testDaycare.id)
    await expect(unitRow.name).toHaveText(testDaycare.name)
    await expect(unitRow.drafts).toHaveText('1')
    await expect(unitRow.prepared).toHaveText('0')
    await expect(unitRow.completed).toHaveText('0')
    await expect(unitRow.noDocuments).toHaveText('1')
    await expect(unitRow.total).toHaveText('2')

    await report.toggleUnitRowGroups(testDaycare.id)
    const groupRow = report.getGroupRow(daycareGroup.id)
    await expect(groupRow.name).toHaveText(daycareGroup.name)
    await expect(groupRow.drafts).toHaveText('1')
    await expect(groupRow.prepared).toHaveText('0')
    await expect(groupRow.completed).toHaveText('0')
    await expect(groupRow.noDocuments).toHaveText('1')
    await expect(groupRow.total).toHaveText('2')

    const csvReport = await report.getCsvReport()
    expect(csvReport.split('\n').slice(1)).toEqual([
      `${testCareArea.name};${testDaycare.name};;1;0;0;1;2`,
      `${testCareArea.name};${testDaycare.name};${daycareGroup.name};1;0;0;1;2`,
      ''
    ])
  })

  test('Document archiving', async ({ newEvakaPage }) => {
    // Admin creates a template

    let page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')

    const documentTemplatesPage = new DocumentTemplatesListPage(page)
    const modal = await documentTemplatesPage.openCreateModal()
    const documentName = 'VASU 2022-2023'
    await modal.nameInput.fill(documentName)
    await modal.typeSelect.selectOption('VASU')
    await modal.placementTypesSelect.fillAndSelectFirst('Esiopetus')
    await modal.validityStartInput.fill('01.08.2022')
    await modal.confidentialityDurationYearsInput.fill('100')
    await modal.confidentialityBasisInput.fill('Joku laki §300')
    await modal.processDefinitionNumberInput.fill('12.06.01.SL1.RT34')
    await modal.archiveDurationMonthsInput.fill('1320')
    await modal.archiveExternallyCheckbox.check()
    await modal.deletionRetentionDaysInput.fill('1825')
    await modal.deletionRetentionBasisPlacementEnd.check()
    await modal.confirmCreateButton.click()
    await documentTemplatesPage.openTemplate(documentName)

    const templateEditor = new DocumentTemplateEditorPage(page)
    await templateEditor.createNewSectionButton.click()
    const sectionName = 'Eka osio'
    await templateEditor.sectionNameInput.fill(sectionName)
    await templateEditor.confirmCreateSectionButton.click()

    const section = templateEditor.getSection(sectionName)
    await section.element.hover()
    await section.createNewQuestionButton.click()
    const questionName = 'Eka kysymys'
    await templateEditor.questionLabelInput.fill(questionName)
    await templateEditor.confirmCreateQuestionButton.click()

    await templateEditor.publishCheckbox.check()
    await templateEditor.saveButton.click()
    await expect(templateEditor.saveButton).toBeHidden()
    // End of admin creates a template

    // Unit supervisor creates a child document
    page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createInternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      'VASU 2022-2023'
    )
    await childDocumentsSection.modalConfirm.check()
    await childDocumentsSection.modalOk.click()

    // Fill an answer and return
    const childDocument = new ChildDocumentPage(page)
    await childDocument.editButton.click()
    await expect(childDocument.status).toHaveText('Luonnos')
    const answer = 'Jonkin sortin vastaus'
    const question = childDocument.getTextQuestion(sectionName, questionName)
    await question.fill(answer)
    await expect(childDocument.savingIndicator).toBeHidden()
    await childDocument.previewButton.click()
    await childDocument.publish()
    await childDocument.goToNextStatus()
    await childDocument.goToCompletedStatus()

    // PDF-generation should be triggered by publishing
    await runJobs({ mockedTime: now })

    page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage2 = new ChildInformationPage(page)
    const childDocumentsSection2 =
      await childInformationPage2.openCollapsible('childDocuments')
    const row2 = childDocumentsSection2.internalChildDocuments(0)
    await row2.openLink.click()
    const childDocument2 = new ChildDocumentPage(page)
    await expect(childDocument2.prevStatusButton).toBeVisible()
    await childDocument2.archiveButton.click()
    await childDocument2.archiveButton.waitUntilIdle()
    await runJobs({ mockedTime: now })

    await page.reload()
    const childDocument3 = new ChildDocumentPage(page)
    await childDocument3.archiveButton.hover()
    await childDocument3.archiveTooltip.assertText((text) =>
      text.includes('Asiakirja on arkistoitu ')
    )
    await expect(childDocument3.prevStatusButton).toBeHidden()
  })

  test('Citizen basic can be sent without filling the form', async ({
    newEvakaPage
  }) => {
    // create document template
    let page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, admin)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')

    const documentTemplatesPage = new DocumentTemplatesListPage(page)
    const modal = await documentTemplatesPage.openCreateModal()
    const documentName = 'Lomake kuntalaiselle'
    await modal.nameInput.fill(documentName)
    await modal.typeSelect.selectOption('Huoltajan kanssa täytettävä asiakirja')
    await modal.placementTypesSelect.fillAndSelectFirst('Esiopetus')
    await modal.validityStartInput.fill('01.08.2022')
    await modal.confidentialityDurationYearsInput.fill('100')
    await modal.confidentialityBasisInput.fill('Joku laki §300')
    await modal.deletionRetentionDaysInput.fill('1825')
    await modal.deletionRetentionBasisPlacementEnd.check()
    await modal.confirmCreateButton.click()
    await documentTemplatesPage.openTemplate(documentName)

    const templateEditor = new DocumentTemplateEditorPage(page)
    await templateEditor.createNewSectionButton.click()
    const sectionName = 'Eka osio'
    await templateEditor.sectionNameInput.fill(sectionName)
    await templateEditor.confirmCreateSectionButton.click()

    const section = templateEditor.getSection(sectionName)
    await section.element.hover()
    await section.createNewQuestionButton.click()
    const questionName = 'Eka kysymys'
    await templateEditor.questionLabelInput.fill(questionName)
    await templateEditor.confirmCreateQuestionButton.click()

    await templateEditor.publishCheckbox.check()
    await templateEditor.saveButton.click()
    await expect(templateEditor.saveButton).toBeHidden()

    // create child document and send to citizen
    page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createExternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      documentName
    )
    await childDocumentsSection.modalOk.click()
    const childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')
    await childDocument.goToNextStatus()
    await expect(childDocument.status).toHaveText('Täytettävänä huoltajalla')
    await childDocument.returnButton.click()
    await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(0)
    await expect(childDocumentsSection.externalChildDocumentRows).toHaveCount(1)
    const row = childDocumentsSection.externalChildDocuments(0)
    await expect(row.sent).toHaveText(now.toLocalDate().format())
    await expect(row.answered).toHaveText('Ei vastattu')
    await expect(row.status).toHaveText('Täytettävänä huoltajalla')
    await runJobs({ mockedTime: now })
    const emails = await getSentEmails()
    expect(
      emails.map((email) => ({
        from: email.fromAddress.address,
        to: email.toAddress,
        subject: email.content.subject
      }))
    ).toEqual([
      {
        from: 'Espoon Varhaiskasvatus <no-reply.evaka@espoo.fi>',
        to: 'johannes.karhula@evaka.test',
        subject:
          'Uusi täytettävä asiakirja eVakassa / Nytt ifyllnadsdokument i eVaka / New fillable document in eVaka'
      }
    ])
  })

  test('Citizen answered at is shown', async ({ newEvakaPage }) => {
    const template = await Fixture.documentTemplate({
      type: 'CITIZEN_BASIC',
      name: 'Lomake kuntalaiselle',
      published: true
    }).save()
    const content: DocumentContent = {
      answers: [
        {
          questionId: 'q1',
          type: 'TEXT',
          answer: 'test'
        }
      ]
    }
    const publishedAt = now.addHours(1)
    const answeredAt = now.addHours(2)
    const guardian = await Fixture.person({ ssn: null }).saveAdult()
    await Fixture.childDocument({
      templateId: template.id,
      childId: testChild2.id,
      status: 'COMPLETED',
      content,
      answeredAt,
      answeredBy: evakaUserId(guardian.id)
    })
      .withPublishedVersion({
        versionNumber: 1,
        createdAt: publishedAt,
        createdBy: evakaUserId(unitSupervisor.id),
        publishedContent: content
      })
      .save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.externalChildDocumentRows).toHaveCount(1)
    const row = childDocumentsSection.externalChildDocuments(0)
    await expect(row.sent).toHaveText(publishedAt.toLocalDate().format())
    await expect(row.answered).toHaveText(
      `${answeredAt.toLocalDate().format()}, ${guardian.lastName} ${guardian.firstName}`
    )
    await expect(row.status).toHaveText('Valmis')
  })

  async function fillCitizenBasicDocument(
    fillerRole: DevEmployee,
    newEvakaPage: NewEvakaPage
  ) {
    // Admin creates the document template
    let page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, admin)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.openAndClickDropdownMenuItem('document-templates')

    const documentTemplatesPage = new DocumentTemplatesListPage(page)
    const modal = await documentTemplatesPage.openCreateModal()
    const documentName = 'Lomake kuntalaiselle'
    await modal.nameInput.fill(documentName)
    await modal.typeSelect.selectOption('Huoltajan kanssa täytettävä asiakirja')
    await modal.placementTypesSelect.fillAndSelectFirst('Esiopetus')
    await modal.validityStartInput.fill('01.08.2022')
    await modal.confidentialityDurationYearsInput.fill('100')
    await modal.confidentialityBasisInput.fill('Joku laki §300')
    await modal.deletionRetentionDaysInput.fill('1825')
    await modal.deletionRetentionBasisPlacementEnd.check()
    await modal.confirmCreateButton.click()
    await documentTemplatesPage.openTemplate(documentName)

    const templateEditor = new DocumentTemplateEditorPage(page)
    await templateEditor.createNewSectionButton.click()
    const sectionName = 'Eka osio'
    await templateEditor.sectionNameInput.fill(sectionName)
    await templateEditor.confirmCreateSectionButton.click()

    const section = templateEditor.getSection(sectionName)
    await section.element.hover()
    await section.createNewQuestionButton.click()
    const questionName = 'Eka kysymys'
    await templateEditor.questionLabelInput.fill(questionName)
    await templateEditor.confirmCreateQuestionButton.click()

    await templateEditor.publishCheckbox.check()
    await templateEditor.saveButton.click()
    await expect(templateEditor.saveButton).toBeHidden()

    // create child document with selected role and send to citizen
    page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, fillerRole)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createExternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      documentName
    )
    await childDocumentsSection.modalOk.click()
    const childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')
    await childDocument.editButton.click()
    const answer = 'Jonkin sortin vastaus'
    const question = childDocument.getTextQuestion(sectionName, questionName)
    await question.fill(answer)
    await expect(childDocument.savingIndicator).toBeHidden()
    await childDocument.previewButton.click()
    await childDocument.goToNextStatus()
    await expect(childDocument.status).toHaveText('Täytettävänä huoltajalla')
    await childDocument.goToCompletedStatus()
    await expect(childDocument.status).toHaveText('Valmis')
    await childDocument.returnButton.click()
    await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(0)
    await expect(childDocumentsSection.externalChildDocumentRows).toHaveCount(1)
    const row = childDocumentsSection.externalChildDocuments(0)
    await expect(row.sent).toHaveText(now.toLocalDate().format())
    await expect(row.answered).toHaveText(
      `${now.toLocalDate().format()}, ${fillerRole.lastName} ${fillerRole.firstName}`
    )
    await expect(row.status).toHaveText('Valmis')
    await runJobs({ mockedTime: now })
    const emails = await getSentEmails()
    expect(
      emails.map((email) => ({
        from: email.fromAddress.address,
        to: email.toAddress,
        subject: email.content.subject
      }))
    ).toEqual([
      {
        from: 'Espoon Varhaiskasvatus <no-reply.evaka@espoo.fi>',
        to: 'johannes.karhula@evaka.test',
        subject:
          'Uusi täytettävä asiakirja eVakassa / Nytt ifyllnadsdokument i eVaka / New fillable document in eVaka'
      }
    ])
  }

  test('Citizen basic can be filled by staff employee in the same group', async ({
    newEvakaPage
  }) => {
    const group1: DevDaycareGroup = await Fixture.daycareGroup({
      daycareId: testDaycare.id
    }).save()
    await Fixture.groupPlacement({
      daycareGroupId: group1.id,
      daycarePlacementId: placement.id,
      startDate: placement.startDate,
      endDate: placement.endDate
    }).save()
    const staffEmployee = await Fixture.employee({
      firstName: 'Kaija',
      lastName: 'Kasvattaja'
    })
      .staff(testDaycare.id)
      .groupAcl(group1.id)
      .save()

    await fillCitizenBasicDocument(staffEmployee, newEvakaPage)
  })

  test('Citizen basic can be filled by unitSuperVisor', async ({
    newEvakaPage
  }) => {
    await fillCitizenBasicDocument(unitSupervisor, newEvakaPage)
  })

  test('English citizen basic document can be sent irrespective of unit language', async ({
    newEvakaPage
  }) => {
    const child1 = await Fixture.person({ ssn: '240190-5442' }).saveChild()
    const child2 = await Fixture.person({ ssn: '210390-383J' }).saveChild()
    const careArea = await Fixture.careArea().save()
    const daycare1 = await Fixture.daycare({
      areaId: careArea.id,
      language: 'fi',
      enabledPilotFeatures: [
        'VASU_AND_PEDADOC',
        'OTHER_DECISION',
        'CITIZEN_BASIC_DOCUMENT'
      ]
    }).save()
    const daycare2 = await Fixture.daycare({
      areaId: careArea.id,
      language: 'sv',
      enabledPilotFeatures: [
        'VASU_AND_PEDADOC',
        'OTHER_DECISION',
        'CITIZEN_BASIC_DOCUMENT'
      ]
    }).save()
    const supervisor = await Fixture.employee()
      .unitSupervisor(daycare1.id)
      .unitSupervisor(daycare2.id)
      .save()
    await Fixture.placement({
      childId: child1.id,
      unitId: daycare1.id,
      startDate: now.toLocalDate().subDays(1),
      endDate: now.toLocalDate().addDays(1)
    }).save()
    await Fixture.placement({
      childId: child2.id,
      unitId: daycare2.id,
      startDate: now.toLocalDate().subDays(1),
      endDate: now.toLocalDate().addDays(1)
    }).save()
    const templateName = 'English citizen basic'
    await Fixture.documentTemplate({
      type: 'CITIZEN_BASIC',
      name: templateName,
      published: true,
      language: 'EN'
    }).save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, supervisor)
    const childInformationPage = new ChildInformationPage(page)
    await childInformationPage.navigateToChild(child1.id)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createExternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      templateName
    )
    await childDocumentsSection.modalOk.click()

    await childInformationPage.navigateToChild(child2.id)
    await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createExternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      templateName
    )
    await childDocumentsSection.modalOk.click()
  })

  test('checkbox group answers are ordered correctly', async ({
    newEvakaPage
  }) => {
    const child = await Fixture.person().saveChild()
    const template = await Fixture.documentTemplate({
      content: {
        sections: [
          {
            id: 's1',
            label: 'osio 1',
            infoText: '',
            questions: [
              {
                id: 'q1',
                type: 'CHECKBOX_GROUP',
                label: 'kysymys 1',
                infoText: '',
                options: [
                  { id: 'o1', label: 'vaihtoehto 1', withText: true },
                  { id: 'o2', label: 'vaihtoehto 2', withText: true },
                  { id: 'o3', label: 'vaihtoehto 3', withText: false },
                  { id: 'o4', label: 'vaihtoehto 4', withText: false }
                ]
              }
            ]
          }
        ]
      }
    }).save()
    const document = await Fixture.childDocument({
      templateId: template.id,
      childId: child.id,
      content: {
        answers: [
          {
            questionId: 'q1',
            type: 'CHECKBOX_GROUP',
            answer: [
              { optionId: 'o3', extra: '' },
              { optionId: 'o1', extra: 'lisäinfoa' },
              { optionId: 'o2', extra: '' },
              { optionId: 'o5', extra: 'tuntematon vaihtoehto' }
            ]
          }
        ]
      }
    }).save()

    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${child.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    const childDocumentPage = await childDocumentsSection.openChildDocument(
      document.id
    )
    const answer1 = childDocumentPage.getCheckboxGroupAnswer(
      'osio 1',
      'kysymys 1'
    )
    await expect(answer1).toHaveText(
      'vaihtoehto 1 : lisäinfoa\nvaihtoehto 2 :\nvaihtoehto 3',
      { useInnerText: true }
    )
  })

  test('checkbox answers are localized in the template language', async ({
    newEvakaPage
  }) => {
    const childSv = await Fixture.person({
      firstName: 'Sven',
      lastName: 'Svensson',
      language: 'sv',
      ssn: '010617A123U'
    }).saveChild()
    const childFi = await Fixture.person({
      firstName: 'Finn',
      lastName: 'Finssonen',
      language: 'fi',
      ssn: '010316A1235'
    }).saveChild()
    const templateSv = await Fixture.documentTemplate({
      name: 'Svenska dokument',
      language: 'SV',
      content: {
        sections: [
          {
            id: 's1',
            label: 'sektion 1',
            infoText: '',
            questions: [
              {
                id: 'q1',
                type: 'CHECKBOX',
                label: 'fråga 1',
                infoText: ''
              },
              {
                id: 'q2',
                type: 'CHECKBOX',
                label: 'fråga 2',
                infoText: ''
              }
            ]
          }
        ]
      }
    }).save()
    const documentSv = await Fixture.childDocument({
      templateId: templateSv.id,
      childId: childSv.id,
      content: {
        answers: [
          {
            questionId: 'q1',
            type: 'CHECKBOX',
            answer: true
          },
          {
            questionId: 'q2',
            type: 'CHECKBOX',
            answer: false
          }
        ]
      }
    }).save()
    const templateFi = await Fixture.documentTemplate({
      name: 'Suomenkielinen dokumentti',
      language: 'FI',
      content: {
        sections: [
          {
            id: 's1',
            label: 'osio 1',
            infoText: '',
            questions: [
              {
                id: 'q1',
                type: 'CHECKBOX',
                label: 'Kysymys 1',
                infoText: ''
              },
              {
                id: 'q2',
                type: 'CHECKBOX',
                label: 'Kysymys 2',
                infoText: ''
              }
            ]
          }
        ]
      }
    }).save()
    const documentFi = await Fixture.childDocument({
      templateId: templateFi.id,
      childId: childFi.id,
      content: {
        answers: [
          {
            questionId: 'q1',
            type: 'CHECKBOX',
            answer: true
          },
          {
            questionId: 'q2',
            type: 'CHECKBOX',
            answer: false
          }
        ]
      }
    }).save()
    const page = await newEvakaPage()
    await employeeLogin(page, admin)
    await page.goto(`${config.employeeUrl}/child-information/${childSv.id}`)
    const cipSv = new ChildInformationPage(page)
    let childDocumentsSection = await cipSv.openCollapsible('childDocuments')
    const childDocumentPageSv = await childDocumentsSection.openChildDocument(
      documentSv.id
    )
    const answer1 = childDocumentPageSv.getCheckboxAnswer(
      'sektion 1',
      'fråga 1'
    )
    await expect(answer1).toHaveText('Ja')
    const answer2 = childDocumentPageSv.getCheckboxAnswer(
      'sektion 1',
      'fråga 2'
    )
    await expect(answer2).toHaveText('Nej')

    await page.goto(`${config.employeeUrl}/child-information/${childFi.id}`)
    const cipFi = new ChildInformationPage(page)
    childDocumentsSection = await cipFi.openCollapsible('childDocuments')
    const childDocumentPageFi = await childDocumentsSection.openChildDocument(
      documentFi.id
    )
    const answer3 = childDocumentPageFi.getCheckboxAnswer('osio 1', 'Kysymys 1')
    await expect(answer3).toHaveText('Kyllä')
    const answer4 = childDocumentPageFi.getCheckboxAnswer('osio 1', 'Kysymys 2')
    await expect(answer4).toHaveText('Ei')
  })

  test('Employee needs to decide if other decisions are ended when accepting a new decision', async ({
    newEvakaPage
  }) => {
    const template1 = await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Päätösasiakirja 1',
      published: true,
      endDecisionWhenUnitChanges: true
    }).save()

    const template2 = await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Päätösasiakirja 2',
      published: true,
      endDecisionWhenUnitChanges: true
    }).save()

    await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Päätösasiakirja 3',
      published: true,
      endDecisionWhenUnitChanges: true
    }).save()

    await Fixture.childDocument({
      templateId: template1.id,
      childId: testChild2.id,
      status: 'COMPLETED',
      content: {
        answers: []
      },
      decisionMaker: director.id
    })
      .withPublishedVersion({
        versionNumber: 1,
        createdAt: now,
        createdBy: evakaUserId(director.id),
        publishedContent: {
          answers: []
        }
      })
      .withDecision({
        status: 'ACCEPTED',
        validity: new DateRange(
          now.toLocalDate(),
          now.toLocalDate().addDays(7)
        ),
        createdBy: director.id,
        modifiedBy: director.id
      })
      .save()

    await Fixture.childDocument({
      templateId: template2.id,
      childId: testChild2.id,
      status: 'COMPLETED',
      content: {
        answers: []
      },
      decisionMaker: director.id
    })
      .withPublishedVersion({
        versionNumber: 1,
        createdAt: now,
        createdBy: evakaUserId(director.id),
        publishedContent: {
          answers: []
        }
      })
      .withDecision({
        status: 'ACCEPTED',
        validity: new DateRange(
          now.toLocalDate(),
          now.toLocalDate().addDays(7)
        ),
        createdBy: director.id,
        modifiedBy: director.id
      })
      .save()

    // Unit supervisor creates a new decision draft
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    let childInformationPage = new ChildInformationPage(page)
    await childInformationPage.navigateToChild(testChild2.id)
    let childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.createModalTemplateSelect.selectOption(
      'Päätösasiakirja 3'
    )
    await childDocumentsSection.modalOk.click()

    // Decision proposal is sent to decision maker (director)
    const childDocumentPage = new ChildDocumentPage(page)
    await expect(childDocumentPage.documentSection).toBeVisible()
    await expect(childDocumentPage.status).toHaveText('Luonnos')
    await childDocumentPage.proposeDecision(director)
    await expect(childDocumentPage.status).toHaveText('Päätösesitys')
    await expect(childDocumentPage.acceptDecisionButton).toBeHidden()

    // Director opens the decision proposal
    page = await newEvakaPage()
    await employeeLogin(page, director)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.assertTabNotificationsCount('reports', 1)
    await nav.openTab('reports')
    const reportsPage = new ReportsPage(page)
    const reportPage = await reportsPage.openChildDocumentDecisionsReport()
    await expect(reportPage.childDocumentDetails).toHaveCount(1)

    const childDocument = await reportPage.clickDocument(0)

    // Director gives validity dates for the decision
    const validity = new DateRange(
      now.toLocalDate().addDays(1),
      now.toLocalDate().addDays(7)
    )
    await childDocument.confirmDecisionValidity(validity)

    // Director decides if other decisions are ended (First decision is ended, second is not)
    await childDocument.confirmOtherDecisionsButton.assertDisabled(true)
    await childDocument.selectDifferentOptionsForOtherDecisions()
    await childDocument.confirmOtherDecisionsButton.assertDisabled(false)
    await childDocument.confirmOtherDecisionsButton.click()
    await childDocument.clickModalOkButton()
    await expect(childDocument.status).toHaveText('Myönnetty')

    // Unit supervisor checks old and new decisions
    page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    childInformationPage = new ChildInformationPage(page)
    await childInformationPage.navigateToChild(testChild2.id)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.decisionChildDocumentRows).toHaveCount(3)
    // First decision is moved to the second row when its end date was updated
    await expect(
      childDocumentsSection.decisionChildDocuments(0).validity
    ).toHaveText('01.02.2023 - 08.02.2023')
    await expect(
      childDocumentsSection.decisionChildDocuments(1).validity
    ).toHaveText('01.02.2023 - 01.02.2023')
    await expect(
      childDocumentsSection.decisionChildDocuments(2).validity
    ).toHaveText('02.02.2023 - 08.02.2023')
  })

  test('Other decisions made with the same template are ended automatically when accepting a new decision', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      name: 'Päätösasiakirja',
      published: true,
      endDecisionWhenUnitChanges: true
    }).save()

    await Fixture.childDocument({
      templateId: template.id,
      childId: testChild2.id,
      status: 'COMPLETED',
      content: {
        answers: []
      },
      decisionMaker: director.id
    })
      .withPublishedVersion({
        versionNumber: 1,
        createdAt: now,
        createdBy: evakaUserId(director.id),
        publishedContent: {
          answers: []
        }
      })
      .withDecision({
        status: 'ACCEPTED',
        validity: new DateRange(now.toLocalDate(), null),
        createdBy: director.id,
        modifiedBy: director.id
      })
      .save()

    // Unit supervisor creates a new decision draft
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    let childInformationPage = new ChildInformationPage(page)
    await childInformationPage.navigateToChild(testChild2.id)
    let childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.createModalTemplateSelect.selectOption(
      'Päätösasiakirja'
    )
    await childDocumentsSection.modalOk.click()

    // Decision proposal is sent to decision maker (director)
    const childDocumentPage = new ChildDocumentPage(page)
    await expect(childDocumentPage.documentSection).toBeVisible()
    await expect(childDocumentPage.status).toHaveText('Luonnos')
    await childDocumentPage.proposeDecision(director)
    await expect(childDocumentPage.status).toHaveText('Päätösesitys')
    await expect(childDocumentPage.acceptDecisionButton).toBeHidden()

    // Director opens the decision proposal
    page = await newEvakaPage()
    await employeeLogin(page, director)
    await page.goto(config.employeeUrl)
    const nav = new EmployeeNav(page)
    await nav.assertTabNotificationsCount('reports', 1)
    await nav.openTab('reports')
    const reportsPage = new ReportsPage(page)
    const reportPage = await reportsPage.openChildDocumentDecisionsReport()
    await expect(reportPage.childDocumentDetails).toHaveCount(1)
    const childDocument = await reportPage.clickDocument(0)

    /*
      Director gives validity dates for the decision. Because all other decisions
      were made with the same template, they are ended automatically and the dialog
      for confirming other decisions is not shown.
    */
    const validity = new DateRange(
      now.toLocalDate().addDays(1),
      now.toLocalDate().addDays(7)
    )
    await childDocument.acceptDecision(validity)
    await expect(childDocument.status).toHaveText('Myönnetty')

    // Unit supervisor checks old and new decisions
    page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    childInformationPage = new ChildInformationPage(page)
    await childInformationPage.navigateToChild(testChild2.id)
    childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.decisionChildDocumentRows).toHaveCount(2)
    await expect(
      childDocumentsSection.decisionChildDocuments(0).validity
    ).toHaveText('01.02.2023 - 01.02.2023')
    await expect(
      childDocumentsSection.decisionChildDocuments(1).validity
    ).toHaveText('02.02.2023 - 08.02.2023')
  })

  test('Error is shown when accepting decision with conflicting validity period', async ({
    newEvakaPage
  }) => {
    const template = await Fixture.documentTemplate({
      type: 'OTHER_DECISION',
      endDecisionWhenUnitChanges: true,
      published: true
    }).save()

    // Create first decision that is already accepted starting today
    await Fixture.childDocument({
      templateId: template.id,
      childId: testChild2.id,
      status: 'COMPLETED',
      content: {
        answers: []
      },
      decisionMaker: director.id
    })
      .withPublishedVersion({
        versionNumber: 1,
        createdAt: now,
        createdBy: evakaUserId(director.id),
        publishedContent: {
          answers: []
        }
      })
      .withDecision({
        status: 'ACCEPTED',
        validity: new DateRange(now.toLocalDate(), null),
        createdBy: director.id,
        modifiedBy: director.id
      })
      .save()

    // Unit supervisor creates a second decision document
    let page = await newEvakaPage()
    await employeeLogin(page, unitSupervisor)
    await page.goto(`${config.employeeUrl}/child-information/${testChild2.id}`)
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createDecisionDocumentButton.click()
    await childDocumentsSection.modalOk.click()

    let childDocument = new ChildDocumentPage(page)
    await childDocument.proposeDecision(director)
    const documentUrl = page.url

    // Director attempts to accept the second decision with same start date
    page = await newEvakaPage()
    await employeeLogin(page, director)
    await page.goto(documentUrl)
    childDocument = new ChildDocumentPage(page)

    // Try to accept with conflicting validity (same start date as existing decision)
    const conflictingValidity = new DateRange(now.toLocalDate(), null)
    await childDocument.acceptDecision(conflictingValidity)

    // Confirmation modal should display the error
    const modal = childDocument.sendingConfirmationModal
    const errorBox = modal.find('[data-qa*="accept-decision-error"]')
    await expect(errorBox).toBeVisible()

    // The OK button should be disabled due to the error
    const okButton = modal.findByDataQa('modal-okBtn')
    await okButton.assertDisabled(true)

    // Cancel the modal
    await modal.findByDataQa('modal-cancelBtn').click()
    await expect(modal).toBeHidden()

    // Status should still be decision proposal (not accepted)
    await expect(childDocument.status).toHaveText('Päätösesitys')
  })
})

test.describe('Employee - Child documents - unit groups page', () => {
  test.use({ evakaOptions: { mockedTime: now } })

  let template: DevDocumentTemplate
  let unit1: DevDaycare
  let group1: DevDaycareGroup
  let group2: DevDaycareGroup
  let child0WithoutGroup: DevPerson
  let child1InGroup1: DevPerson
  let child2InGroup1: DevPerson
  let child3InGroup1: DevPerson
  let child4InGroup2: DevPerson
  let child5InGroup2: DevPerson
  let child6InGroup2: DevPerson

  const savePlacementAndGrouping = async (
    unit: DevDaycare,
    child: DevPerson,
    group?: DevDaycareGroup
  ) => {
    const placement = await Fixture.placement({
      unitId: unit.id,
      childId: child.id,
      startDate: now.toLocalDate().subYears(1),
      endDate: now.toLocalDate().addYears(1),
      type: 'PRESCHOOL'
    }).save()
    if (group !== undefined) {
      await Fixture.groupPlacement({
        daycarePlacementId: placement.id,
        daycareGroupId: group.id,
        startDate: placement.startDate,
        endDate: placement.endDate
      }).save()
    }
    return placement
  }

  test.beforeEach(async () => {
    await Fixture.serviceNeedOption({
      validPlacementType: 'PRESCHOOL',
      defaultOption: true
    }).save()
    const area = await Fixture.careArea().save()
    unit1 = await Fixture.daycare({
      areaId: area.id,
      enabledPilotFeatures: [
        'VASU_AND_PEDADOC',
        'OTHER_DECISION',
        'CITIZEN_BASIC_DOCUMENT'
      ]
    }).save()
    group1 = await Fixture.daycareGroup({
      daycareId: unit1.id
    }).save()
    group2 = await Fixture.daycareGroup({
      daycareId: unit1.id
    }).save()
    child0WithoutGroup = await Fixture.person({
      ssn: null,
      lastName: '4',
      firstName: 'child'
    }).saveChild()
    child1InGroup1 = await Fixture.person({
      ssn: null,
      lastName: '1',
      firstName: 'child'
    }).saveChild()
    child2InGroup1 = await Fixture.person({
      ssn: null,
      lastName: '2',
      firstName: 'child'
    }).saveChild()
    child3InGroup1 = await Fixture.person({
      ssn: null,
      lastName: '3',
      firstName: 'child'
    }).saveChild()
    child4InGroup2 = await Fixture.person({
      ssn: null,
      lastName: '4',
      firstName: 'child'
    }).saveChild()
    child5InGroup2 = await Fixture.person({
      ssn: null,
      lastName: '5',
      firstName: 'child'
    }).saveChild()
    child6InGroup2 = await Fixture.person({
      ssn: null,
      lastName: '6',
      firstName: 'child'
    }).saveChild()
    const adult1 = await Fixture.person({
      ssn: null,
      email: 'adult1@evaka.test'
    }).saveAdult()
    await Fixture.guardian(child0WithoutGroup, adult1).save()
    await Fixture.guardian(child1InGroup1, adult1).save()
    await Fixture.guardian(child2InGroup1, adult1).save()
    await Fixture.guardian(child3InGroup1, adult1).save()
    await Fixture.guardian(child4InGroup2, adult1).save()
    await Fixture.guardian(child5InGroup2, adult1).save()
    await Fixture.guardian(child6InGroup2, adult1).save()
    await savePlacementAndGrouping(unit1, child0WithoutGroup)
    await savePlacementAndGrouping(unit1, child1InGroup1, group1)
    await savePlacementAndGrouping(unit1, child2InGroup1, group1)
    const child3Placement = await savePlacementAndGrouping(
      unit1,
      child3InGroup1
    )
    await Fixture.groupPlacement({
      daycarePlacementId: child3Placement.id,
      daycareGroupId: group1.id,
      startDate: child3Placement.startDate,
      endDate: now.toLocalDate()
    }).save()
    await Fixture.groupPlacement({
      daycarePlacementId: child3Placement.id,
      daycareGroupId: group1.id,
      startDate: now.toLocalDate().addDays(2),
      endDate: child3Placement.endDate
    }).save()
    await savePlacementAndGrouping(unit1, child4InGroup2, group2)
    await savePlacementAndGrouping(unit1, child5InGroup2, group2)
    await savePlacementAndGrouping(unit1, child6InGroup2, group2)
    template = await Fixture.documentTemplate({
      type: 'CITIZEN_BASIC',
      name: 'Lomake kuntalaiselle',
      published: true
    }).save()
    await Fixture.documentTemplate({
      type: 'LEOPS',
      name: 'Esiopetuksen oppimissuunnitelma 2023 (tämän ei pitäisi näkyä)',
      published: true
    }).save()
    await Fixture.childDocument({
      templateId: template.id,
      childId: child6InGroup2.id,
      status: 'DRAFT'
    }).save()
  })

  test('unit supervisor can create child documents for any group', async ({
    newEvakaPage
  }) => {
    const user = await Fixture.employee().unitSupervisor(unit1.id).save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, user)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(unit1.id)
    const groupsPage = await unitPage.openGroupsPage()
    await groupsPage.selectPeriod('3 months')
    const groupCollapsible1 = await groupsPage.openGroupCollapsible(group1.id)
    const createChildDocumentsModal1 =
      await groupCollapsible1.openCreateChildDocumentsModal()
    await createChildDocumentsModal1.templateSelect.click()
    await createChildDocumentsModal1.templateSelect.assertOptions([
      template.name
    ])
    await createChildDocumentsModal1.templateSelect.fillAndSelectItem(
      '',
      `create-child-documents-modal-select-template-${template.id}`
    )
    await createChildDocumentsModal1.childrenSelect.click()
    await createChildDocumentsModal1.childrenSelect.assertOptions([
      `${child1InGroup1.lastName} ${child1InGroup1.firstName}`,
      `${child2InGroup1.lastName} ${child2InGroup1.firstName}`,
      `${child3InGroup1.lastName} ${child3InGroup1.firstName}`
    ])
    await createChildDocumentsModal1.childrenSelect.selectItem(
      child1InGroup1.id
    )
    await createChildDocumentsModal1.childrenSelect.selectItem(
      child3InGroup1.id
    )
    await createChildDocumentsModal1.click()
    await createChildDocumentsModal1.submitButton.click()
    await expect(createChildDocumentsModal1).toBeHidden()

    const expectedEmail = {
      from: 'Espoon Varhaiskasvatus <no-reply.evaka@espoo.fi>',
      to: 'adult1@evaka.test',
      subject:
        'Uusi täytettävä asiakirja eVakassa / Nytt ifyllnadsdokument i eVaka / New fillable document in eVaka'
    }
    await runJobs({ mockedTime: now })
    const emails1 = await getSentEmails()
    expect(
      emails1.map((email) => ({
        from: email.fromAddress.address,
        to: email.toAddress,
        subject: email.content.subject
      }))
    ).toEqual([expectedEmail, expectedEmail])
  })

  test('staff can create child documents for only own group', async ({
    newEvakaPage
  }) => {
    const user = await Fixture.employee()
      .staff(unit1.id)
      .groupAcl(group2.id)
      .save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, user)
    const unitPage = new UnitPage(page)
    await unitPage.navigateToUnit(unit1.id)
    const groupsPage = await unitPage.openGroupsPage()
    const groupCollapsible1 = await groupsPage.openGroupCollapsible(group1.id)
    await expect(groupCollapsible1.createChildDocumentsButton).toBeHidden()
    const groupCollapsible2 = await groupsPage.openGroupCollapsible(group2.id)
    const createChildDocumentsModal =
      await groupCollapsible2.openCreateChildDocumentsModal()
    await createChildDocumentsModal.templateSelect.click()
    await createChildDocumentsModal.templateSelect.assertOptions([
      template.name
    ])
    await createChildDocumentsModal.templateSelect.fillAndSelectItem(
      '',
      `create-child-documents-modal-select-template-${template.id}`
    )
    await createChildDocumentsModal.childrenSelect.click()
    await createChildDocumentsModal.childrenSelect.assertOptions([
      `${child4InGroup2.lastName} ${child4InGroup2.firstName}`,
      `${child5InGroup2.lastName} ${child5InGroup2.firstName}`
    ])
    await createChildDocumentsModal.childrenSelect.selectItem(child4InGroup2.id)
    await createChildDocumentsModal.click()
    await createChildDocumentsModal.submitButton.click()
    await expect(createChildDocumentsModal).toBeHidden()

    const expectedEmail = {
      from: 'Espoon Varhaiskasvatus <no-reply.evaka@espoo.fi>',
      to: 'adult1@evaka.test',
      subject:
        'Uusi täytettävä asiakirja eVakassa / Nytt ifyllnadsdokument i eVaka / New fillable document in eVaka'
    }
    await runJobs({ mockedTime: now })
    const emails1 = await getSentEmails()
    expect(
      emails1.map((email) => ({
        from: email.fromAddress.address,
        to: email.toAddress,
        subject: email.content.subject
      }))
    ).toEqual([expectedEmail])
  })

  test('Unit supervisor can return a sent unanswered document to draft state', async ({
    newEvakaPage
  }) => {
    // create child document, send to citizen and return to draft
    const unitSupervisor = await Fixture.employee()
      .unitSupervisor(unit1.id)
      .save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, unitSupervisor)
    await page.goto(
      `${config.employeeUrl}/child-information/${child1InGroup1.id}`
    )
    await assertReturningToDraftForUser(page, unitSupervisor)
  })

  test('Staff member can return a sent unanswered document to draft state', async ({
    newEvakaPage
  }) => {
    // create child document, send to citizen and return to draft
    const staffMember = await Fixture.employee()
      .staff(unit1.id)
      .groupAcl(group1.id)
      .save()

    const page = await newEvakaPage({
      employeeCustomizations: {
        featureFlags: { citizenChildDocumentTypes: true }
      }
    })
    await employeeLogin(page, staffMember)
    await page.goto(
      `${config.employeeUrl}/child-information/${child1InGroup1.id}`
    )
    await assertReturningToDraftForUser(page, staffMember)
  })

  async function assertReturningToDraftForUser(page: Page, user: DevEmployee) {
    const childInformationPage = new ChildInformationPage(page)
    const childDocumentsSection =
      await childInformationPage.openCollapsible('childDocuments')
    await childDocumentsSection.createExternalDocumentButton.click()
    await expect(childDocumentsSection.createModalTemplateSelect).toHaveText(
      template.name
    )
    await childDocumentsSection.modalOk.click()
    const childDocument = new ChildDocumentPage(page)
    await expect(childDocument.status).toHaveText('Luonnos')

    await childDocument.goToNextStatus()
    await expect(childDocument.status).toHaveText('Täytettävänä huoltajalla')

    //return to draft
    await childDocument.goToPrevStatus()
    await expect(childDocument.status).toHaveText('Luonnos')

    //fill on behalf of citizen
    await childDocument.editButton.click()
    const answer = 'Jonkin sortin vastaus'
    const question = childDocument.getTextQuestion(
      template.content.sections[0].label,
      template.content.sections[0].questions[0].label
    )
    await question.fill(answer)
    await expect(childDocument.savingIndicator).toBeHidden()
    await childDocument.previewButton.click()

    //resend to citizen
    await childDocument.goToNextStatus()

    //assert returning to draft no longer possible
    await expect(page.findByDataQa('prev-status-button')).toBeHidden()

    //publish as ready
    await childDocument.goToCompletedStatus()
    await expect(childDocument.status).toHaveText('Valmis')

    await childDocument.returnButton.click()
    await childInformationPage.openCollapsible('childDocuments')
    await expect(childDocumentsSection.internalChildDocumentRows).toHaveCount(0)
    await expect(childDocumentsSection.externalChildDocumentRows).toHaveCount(1)
    const row = childDocumentsSection.externalChildDocuments(0)
    await expect(row.sent).toHaveText(now.toLocalDate().format())
    await expect(row.answered).toHaveText(
      `${now.toLocalDate().format()}, ${user.lastName} ${user.firstName}`
    )
  }
})
