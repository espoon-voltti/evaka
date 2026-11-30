// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// GENERATED FILE: no manual modifications

import type { Absence } from 'lib-common/generated/api-types/absence'
import type { HolidayPeriod } from 'lib-common/generated/api-types/holidayperiod'
import type { JsonOf } from 'lib-common/json'
import type { PersonId } from 'lib-common/generated/api-types/shared'
import { client } from '../../client'
import { deserializeJsonAbsence } from 'lib-common/generated/api-types/absence'
import { deserializeJsonHolidayPeriod } from 'lib-common/generated/api-types/holidayperiod'
import { uri } from 'lib-common/uri'


/**
* Generated from evaka.core.absence.AbsenceControllerEmployeeMobile.futureAbsencesOfChild
*/
export async function futureAbsencesOfChild(
  request: {
    childId: PersonId
  }
): Promise<Absence[]> {
  const { data: json } = await client.request<JsonOf<Absence[]>>({
    url: uri`/employee-mobile/absences/by-child/${request.childId}/future`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonAbsence(e))
}


/**
* Generated from evaka.core.absence.AbsenceControllerEmployeeMobile.notYetReservableHolidayPeriodsOfChild
*/
export async function notYetReservableHolidayPeriodsOfChild(
  request: {
    childId: PersonId
  }
): Promise<HolidayPeriod[]> {
  const { data: json } = await client.request<JsonOf<HolidayPeriod[]>>({
    url: uri`/employee-mobile/absences/by-child/${request.childId}/not-yet-reservable-holiday-periods`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonHolidayPeriod(e))
}
