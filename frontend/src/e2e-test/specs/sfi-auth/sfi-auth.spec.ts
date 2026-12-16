// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import config from '../../config'
import { testAdult } from '../../dev-api/fixtures'
import { Fixture } from '../../dev-api/fixtures'
import {
  resetServiceState,
  upsertWeakCredentials
} from '../../generated/api-clients'
import type { DevEmployee, DevPerson } from '../../generated/api-types'
import CitizenHeader from '../../pages/citizen/citizen-header'
import { test, expect } from '../../playwright'
import { Page } from '../../utils/page'
import { enduserLoginWeak } from '../../utils/user'

async function enduserLoginSfi(page: Page, person: DevPerson) {
  if (!person.ssn) {
    throw new Error('Person does not have an SSN: cannot login')
  }
  await page.goto(`${config.apiUrl}/citizen/auth/sfi/login?RelayState=%2F`)
  await selectSfiPerson(page, person)
  await expect(page.findByDataQa('header-city-logo')).toBeVisible()
}

async function selectSfiPerson(page: Page, person: DevPerson) {
  await page.find(`[id="${person.ssn}"]`).locator.check()
  await page.find('[type=submit]').findText('Kirjaudu').click()
  await page.find('[type=submit]').findText('Jatka').click()
}

async function employeeLoginSfi(page: Page, employee: DevEmployee) {
  if (!employee.ssn) {
    throw new Error('Employee does not have an SSN: cannot login')
  }
  await page.goto(
    `${config.apiUrl}/employee/auth/sfi/login?RelayState=%2Femployee`
  )
  await page.find(`[id="${employee.ssn}"]`).locator.check()
  await page.find('[type=submit]').findText('Kirjaudu').click()
  await page.find('[type=submit]').findText('Jatka').click()

  await expect(page.findByDataQa('username')).toBeVisible()
}

test.describe('SFI authentication', () => {
  let ssnEmployee: DevEmployee
  let citizenTab: Page

  test.beforeEach(async ({ evaka }) => {
    await resetServiceState()
    citizenTab = evaka
    await testAdult.saveAdult({
      updateMockVtjWithDependants: []
    })
    ssnEmployee = await Fixture.employee({
      firstName: testAdult.firstName,
      lastName: testAdult.lastName
    })
      .ssnEmployee(testAdult.ssn!)
      .save()
  })

  test('Citizen SFI logout leads back to login page', async () => {
    await enduserLoginSfi(citizenTab, testAdult)
    const header = new CitizenHeader(citizenTab)
    await header.logout()
    await expect(citizenTab.findByDataQa('weak-login')).toBeVisible()
    await expect(citizenTab.findByDataQa('strong-login')).toBeVisible()
  })

  test('Citizen weak logout leads back to login page', async () => {
    const credentials = {
      username: 'test@example.com',
      password: 'TestPassword456!'
    }
    await upsertWeakCredentials({
      id: testAdult.id,
      body: credentials
    })
    await enduserLoginWeak(citizenTab, credentials)
    const header = new CitizenHeader(citizenTab)
    await header.logout()
    await expect(citizenTab.findByDataQa('weak-login')).toBeVisible()
    await expect(citizenTab.findByDataQa('strong-login')).toBeVisible()
  })

  test('SFI logout invalidates all SFI sessions for the user', async () => {
    // Login to both SFIs and logout from citizen SFI
    await enduserLoginSfi(citizenTab, testAdult)
    const employeeTab = await Page.openNewTab(citizenTab)
    await employeeTab.goto(
      `${config.apiUrl}/employee/auth/sfi/login?RelayState=%2Femployee`
    )
    await employeeTab.find('[type=submit]').findText('Jatka').click()
    await expect(employeeTab.findByDataQa('username')).toBeVisible()
    const header = new CitizenHeader(citizenTab)
    await header.logout()
    // Wait for the single logout to complete before checking its effects on
    // the employee session
    await expect(citizenTab.findByDataQa('strong-login')).toBeVisible()

    // Verify that the employee SFI session has been logged out
    await employeeTab.findByDataQa('header').click()
    await expect(
      employeeTab.findByDataQa('session-expired-modal')
    ).toBeVisible()

    // Login again to both SFIs and logout from employee SFI
    await employeeLoginSfi(employeeTab, ssnEmployee)
    await citizenTab.goto(
      `${config.apiUrl}/citizen/auth/sfi/login?RelayState=%2F`
    )
    await citizenTab.find('[type=submit]').findText('Jatka').click()
    await expect(citizenTab.findByDataQa('header-city-logo')).toBeVisible()
    // Wait until the citizen page's startup requests have finished, so that
    // none of them are in flight when the session is invalidated below. A 401
    // response to any request would cause a reload to the login page instead
    // of showing the session expired modal. Some of the requests (e.g. the
    // unread counts fetched by the navigation) have no visible effect on this
    // page, so there's no element whose state could be waited on instead of
    // network idleness.
    await citizenTab.page.waitForLoadState('networkidle')

    await employeeTab.findByDataQa('username').click()
    await employeeTab.findByDataQa('logout-btn').click()
    // Wait for the single logout to complete before checking its effects on
    // the citizen session
    await employeeTab.waitForUrl(/\/employee\/login$/)

    // Verify that the citizen SFI session has been logged out
    await citizenTab.findByDataQa('desktop-nav').click()
    await citizenTab.bringToFront()
    await expect(citizenTab.findByDataQa('session-expired-modal')).toBeVisible()
  })

  test('Strong login page takes a weakly logged in citizen to the next page after SFI login', async () => {
    const credentials = {
      username: 'test@example.com',
      password: 'TestPassword456!'
    }
    await upsertWeakCredentials({
      id: testAdult.id,
      body: credentials
    })
    await enduserLoginWeak(citizenTab, credentials)
    await citizenTab.page.waitForURL(`${config.enduserUrl}/map`)
    await citizenTab.goto(`${config.enduserUrl}/login/strong?next=%2Fincome`)
    await citizenTab.findByDataQa('strong-login').click()
    await selectSfiPerson(citizenTab, testAdult)
    await citizenTab.page.waitForURL(`${config.enduserUrl}/income`)

    // Going back past the two SFI pages leads to the page that was open
    // before the strong login page
    await citizenTab.goBack()
    await citizenTab.goBack()
    await citizenTab.goBack()
    await citizenTab.page.waitForURL(`${config.enduserUrl}/map`)
  })

  test('Strong login page takes a strongly logged in citizen directly to the next page', async () => {
    await enduserLoginSfi(citizenTab, testAdult)
    await citizenTab.goto(`${config.enduserUrl}/login/strong?next=%2Fincome`)
    await citizenTab.page.waitForURL(`${config.enduserUrl}/income`)
  })
})
