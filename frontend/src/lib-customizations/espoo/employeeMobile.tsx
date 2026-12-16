// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { EmployeeMobileCustomizations } from 'lib-customizations/types'

import { appConfig } from './appConfigs'
import featureFlags from './featureFlags'
import { additionalStaffAttendanceTypes } from './shared'

const customizations: EmployeeMobileCustomizations = {
  appConfig,
  featureFlags,
  translations: {
    fi: {
      mobile: {
        landerText1:
          'Tervetuloa käyttämään Espoon varhaiskasvatuksen mobiilisovellusta!'
      },
      components: {
        metadata: {
          organizationName: 'Espoon kaupungin esiopetus ja varhaiskasvatus'
        }
      }
    },
    sv: {
      mobile: {
        landerText1:
          'Välkommen att använda Esbo stads mobilapp för småbarnspedagogik!'
      },
      components: {
        metadata: {
          organizationName:
            'Esbo stads förskoleundervisning och småbarnspedagogik'
        }
      }
    }
  },
  additionalStaffAttendanceTypes
}

export default customizations
