// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// GENERATED FILE: no manual modifications

import type { Action } from '../action'
import type { ChildImageId } from './shared'
import type { DaycareId } from './shared'
import type { GroupId } from './shared'
import type { JsonOf } from '../../json'
import LocalDate from '../../local-date'
import type { PersonId } from './shared'
import type { PlacementType } from './placement'

/**
* Generated from evaka.core.children.AttendanceSummary
*/
export interface AttendanceSummary {
  attendanceDays: number
}

/**
* Generated from evaka.core.children.ChildAndPermittedActions
*/
export interface ChildAndPermittedActions {
  absenceApplicationCreationPossible: boolean
  currentOrNextPlacement: CurrentOrNextPlacement | null
  duplicateOf: PersonId | null
  firstName: string
  group: Group | null
  id: PersonId
  imageId: ChildImageId | null
  lastName: string
  permittedActions: Action.Citizen.Child[]
  preferredName: string
  serviceApplicationCreationPossible: boolean
  unit: Unit | null
}

/**
* Generated from evaka.core.children.CurrentOrNextPlacement
*/
export interface CurrentOrNextPlacement {
  isCalendarOpen: boolean
  startDate: LocalDate
  type: PlacementType
  unit: Unit
}

/**
* Generated from evaka.core.children.Group
*/
export interface Group {
  id: GroupId
  name: string
}

/**
* Generated from evaka.core.children.Unit
*/
export interface Unit {
  id: DaycareId
  name: string
}


export function deserializeJsonChildAndPermittedActions(json: JsonOf<ChildAndPermittedActions>): ChildAndPermittedActions {
  return {
    ...json,
    currentOrNextPlacement: (json.currentOrNextPlacement != null) ? deserializeJsonCurrentOrNextPlacement(json.currentOrNextPlacement) : null
  }
}


export function deserializeJsonCurrentOrNextPlacement(json: JsonOf<CurrentOrNextPlacement>): CurrentOrNextPlacement {
  return {
    ...json,
    startDate: LocalDate.parseIso(json.startDate)
  }
}
