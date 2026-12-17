// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import mergeWith from 'lodash/mergeWith'
import { isValidElement } from 'react'
import { describe, expect, it } from 'vitest'

import { mergeCustomizer } from './common'
import citizenEn from './defaults/citizen/i18n/en'
import citizenFi from './defaults/citizen/i18n/fi'
import citizenSv from './defaults/citizen/i18n/sv'
import { fi as employeeMobileFi } from './defaults/employee-mobile-frontend/i18n/fi'
import { sv as employeeMobileSv } from './defaults/employee-mobile-frontend/i18n/sv'
import { fi as employeeFi } from './defaults/employee/i18n/fi'
import { sv as employeeSv } from './defaults/employee/i18n/sv'
import type { Lang as EmployeeLang } from './employee'
import type {
  CitizenCustomizations,
  EmployeeCustomizations,
  EmployeeMobileCustomizations
} from './types'

const placeholderPattern = /\[[^\]]*\]|[\w-]\.placeholder\b/

function findPlaceholders(value: unknown, path: string): string[] {
  if (typeof value === 'string') {
    return placeholderPattern.test(value) ? [`${path}: ${value}`] : []
  }
  if (isValidElement(value)) {
    return findPlaceholders(value.props, path)
  }
  if (value !== null && typeof value === 'object') {
    return Object.entries(value).flatMap(([key, child]) =>
      findPlaceholders(child, path ? `${path}.${key}` : key)
    )
  }
  return []
}

const citizenDefaults = { fi: citizenFi, sv: citizenSv, en: citizenEn }
const employeeDefaults = { fi: employeeFi, sv: employeeSv }
const employeeMobileDefaults = { fi: employeeMobileFi, sv: employeeMobileSv }

const citizenCustomizations = import.meta.glob<CitizenCustomizations>(
  './*/citizen.tsx',
  { eager: true, import: 'default' }
)
const employeeCustomizations = import.meta.glob<EmployeeCustomizations>(
  './*/employee.tsx',
  { eager: true, import: 'default' }
)
const employeeMobileCustomizations =
  import.meta.glob<EmployeeMobileCustomizations>('./*/employeeMobile.tsx', {
    eager: true,
    import: 'default'
  })

const municipalityOf = (modulePath: string) => modulePath.split('/')[1]

const shownEmployeeLangs = ({
  featureFlags
}: EmployeeCustomizations | EmployeeMobileCustomizations): EmployeeLang[] =>
  featureFlags.employeeLanguageSelection ? ['fi', 'sv'] : ['fi']

interface ShownTexts {
  municipality: string
  app: string
  lang: string
  texts: unknown
}

const shownTexts: ShownTexts[] = [
  ...Object.entries(citizenCustomizations).flatMap(([path, customization]) =>
    customization.langs.map((lang) => ({
      municipality: municipalityOf(path),
      app: 'citizen',
      lang,
      texts: mergeWith(
        {},
        citizenDefaults[lang],
        customization.translations[lang],
        mergeCustomizer
      )
    }))
  ),
  ...Object.entries(employeeCustomizations).flatMap(([path, customization]) =>
    shownEmployeeLangs(customization).map((lang) => ({
      municipality: municipalityOf(path),
      app: 'employee',
      lang,
      texts: mergeWith(
        {},
        employeeDefaults[lang],
        customization.translations[lang],
        mergeCustomizer
      )
    }))
  ),
  ...Object.entries(employeeMobileCustomizations).flatMap(
    ([path, customization]) =>
      shownEmployeeLangs(customization).map((lang) => ({
        municipality: municipalityOf(path),
        app: 'employeeMobile',
        lang,
        texts: mergeWith(
          {},
          employeeMobileDefaults[lang],
          customization.translations[lang],
          mergeCustomizer
        )
      }))
  )
]

describe('municipality customizations', () => {
  it.each(shownTexts)(
    '$municipality $app ($lang) overrides every placeholder in the default texts',
    ({ texts }) => {
      expect(findPlaceholders(texts, '')).toEqual([])
    }
  )
})
