// SPDX-FileCopyrightText: 2023 Tampere region
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { EmployeeMobileCustomizations } from 'lib-customizations/types'

import featureFlags from './featureFlags'
import sharedCustomizations from './shared'

const customizations: EmployeeMobileCustomizations = {
  appConfig: {},
  featureFlags,
  translations: {
    fi: {
      components: {
        metadata: {
          organizationName: 'Hämeenkyrön kunta, varhaiskasvatus'
        }
      },
      mobile: {
        landerText1:
          'Tervetuloa käyttämään eVaka Hämeenkyrö -mobiilisovellusta!'
      },
      absences: {
        absenceTypes: {
          UNKNOWN_ABSENCE: 'Esiopetuksen ilmoittamaton poissaolo',
          PLANNED_ABSENCE: 'Suunniteltu poissaolo',
          FORCE_MAJEURE: 'Hyvityspäivä',
          FREE_ABSENCE: 'Kesäajan maksuttoman jakson poissaolo'
        },
        careTypes: {
          PRESCHOOL_DAYCARE: 'Täydentävä varhaiskasvatus'
        }
      },
      common: {
        types: {
          PRESCHOOL_DAYCARE: 'Täydentävä varhaiskasvatus',
          PREPARATORY_DAYCARE: 'Täydentävä varhaiskasvatus'
        },
        placement: {
          PRESCHOOL_DAYCARE: 'Täydentävä varhaiskasvatus'
        }
      }
    },
    sv: {}
  },
  additionalStaffAttendanceTypes:
    sharedCustomizations.additionalStaffAttendanceTypes
}

export default customizations
