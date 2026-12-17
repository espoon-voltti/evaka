// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import {
  daycareAssistanceLevels,
  preschoolAssistanceLevels
} from 'lib-common/generated/api-types/assistance'
import type { EmployeeCustomizations } from 'lib-customizations/types'

import { appConfig } from './appConfigs'
import Logo from './assets/EspooLogoPrimary.svg'
import featureFlags from './featureFlags'
import { additionalStaffAttendanceTypes } from './shared'

const customizations: EmployeeCustomizations = {
  appConfig,
  translations: {
    fi: {
      footer: {
        cityLabel: 'Espoon kaupunki',
        linkLabel: 'Espoon varhaiskasvatus',
        linkHref: 'https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus'
      },
      login: {
        loginAD: 'Espoo AD'
      },
      unitEditor: {
        field: {
          decisionCustomization: {
            handler: [
              'Palveluohjaus',
              'Varhaiskasvatusyksikön johtaja',
              'Ledare inom småbarnspedagogik',
              'Svenska bildningstjänster / Småbarnspedagogik'
            ]
          }
        },
        placeholder: {
          email: 'etunimi.sukunimi@espoo.fi',
          url: 'esim. https://www.espoo.fi/fi/toimipisteet/15585',
          streetAddress: 'Kadunnimi esim. Koivu-Mankkaan tie 22 B 24',
          location: 'esim. 60.223038, 24.692637',
          decisionCustomization: {
            name: 'esim. Aamunkoiton päiväkoti'
          }
        }
      },
      welcomePage: {
        text: 'Olet kirjautunut sisään Espoon kaupungin eVaka-palveluun. Käyttäjätunnuksellesi ei ole vielä annettu oikeuksia, jotka mahdollistavat palvelun käytön. Tarvittavat käyttöoikeudet saat omalta esimieheltäsi.'
      },
      preferredFirstName: {
        description:
          'Voit määritellä eVakassa käytössä olevan kutsumanimesi. Kutsumanimen tulee olla jokin etunimistäsi. Jos nimesi on vaihtunut ja sinulla on tarve päivittää eVakaan uusi nimesi, ole yhteydessä Espoon HelpDeskiin.'
      },
      components: {
        metadata: {
          organizationName: 'Espoon kaupungin esiopetus ja varhaiskasvatus'
        }
      },
      common: {
        retroactiveConfirmation: {
          checkboxLabel:
            'Ymmärrän, olen asiasta yhteydessä laskutustiimiin vaka.maksut@espoo.fi *'
        }
      },
      childInformation: {
        pedagogicalDocument: {
          explanation:
            'Pedagogisen dokumentoinnin ominaisuutta käytetään toiminnasta kertovien kuvien ja digitaalisten dokumenttien jakamiseen. Pedagogisiin dokumentteihin ei saa liittää lapsen terveystietoja tai lausuntoja.',
          explanationInfo:
            'Pedagogisen dokumentoinnin prosessi tapahtuu pääsääntöisesti ennen dokumentin jakamista huoltajille. Tarkastele dokumentteja yhdessä lasten ja kasvattajatiimin kanssa. Nosta yhteisistä havainnoista kehittämiskohteita käytännön pedagogiselle työlle, sen tavoitteille ja sisällöille, jotta pedagoginen toiminta vastaa mahdollisimman hyvin yksittäisen lapsen ja lapsiryhmän tarpeita, vahvuuksia ja mielenkiinnon kohteita. Erityistä huomiota kiinnitetään aikuisen toimintaan. Pedagoginen dokumentointi luo pohjan lapsilähtöisen pedagogiikan toteuttamiselle.',
          documentInfo:
            'Liitetiedoston tallennusmuoto voi olla JPG, PDF, MP3/4',
          descriptionInfo:
            'Kuvaillaan huoltajalle, mikä tilanteessa oli lapselle merkityksellistä oppimisen ja kehityksen näkökulmasta. Voit myös linkittää toiminnan vasun sisältöihin'
        }
      },
      invoices: {
        resendModal: {
          text: 'Varmista ensin huolellisesti, että laskut eivät ole menneet Jotoon.'
        }
      }
    },
    sv: {
      footer: {
        cityLabel: 'Esbo stad',
        linkLabel: 'Esbo småbarnspedagogik',
        linkHref:
          'https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik'
      },
      login: {
        loginAD: 'Esbo AD'
      },
      unitEditor: {
        field: {
          decisionCustomization: {
            handler: [
              'Palveluohjaus',
              'Varhaiskasvatusyksikön johtaja',
              'Ledare inom småbarnspedagogik',
              'Svenska bildningstjänster / Småbarnspedagogik'
            ]
          }
        },
        placeholder: {
          email: 'fornamn.efternamn@esbo.fi',
          url: 't.ex. https://www.esbo.fi/sv/verksamhetsställen/15585',
          streetAddress: 'Gatunamn t.ex. Björk-Mankans väg 22 B 24',
          location: 't.ex. 60.223038, 24.692637',
          decisionCustomization: {
            name: 't.ex. Morgonrodnans daghem'
          }
        }
      },
      welcomePage: {
        text: 'Du är inloggad på Esbo stads eVaka-tjänst. Ditt användarkonto har ännu inte beviljats rättigheter som möjliggör användning av tjänsten. Du får nödvändiga behörigheter av din egen ledare.'
      },
      preferredFirstName: {
        description:
          'Du kan definiera ditt tilltalsnamn som används i eVaka. Tilltalsnamnet ska vara ett av dina förnamn. Om ditt namn har ändrats och du behöver uppdatera ditt nya namn i eVaka, kontakta Esbo HelpDesk.'
      },
      components: {
        metadata: {
          organizationName:
            'Esbo stads förskoleundervisning och småbarnspedagogik'
        }
      }
    }
  },
  cityLogo: <img src={Logo} alt="Espoo Logo" data-qa="footer-city-logo" />,
  featureFlags,
  additionalPlacementTypesForDocumentTemplates: [
    'DAYCARE_FIVE_YEAR_OLDS',
    'DAYCARE_PART_TIME_FIVE_YEAR_OLDS'
  ],
  absenceTypes: [
    'OTHER_ABSENCE',
    'SICKLEAVE',
    'UNKNOWN_ABSENCE',
    'PLANNED_ABSENCE',
    'PARENTLEAVE',
    'FORCE_MAJEURE'
  ],
  absenceTypesNotSelectableInWeekCalendar: [
    'FREE_ABSENCE',
    'PARENTLEAVE',
    'PLANNED_ABSENCE',
    'FORCE_MAJEURE'
  ],
  daycareAssistanceLevels: [...daycareAssistanceLevels],
  otherAssistanceMeasureTypes: [
    'TRANSPORT_BENEFIT',
    'ACCULTURATION_SUPPORT',
    'ANOMALOUS_EDUCATION_START'
  ],
  placementPlanRejectReasons: ['REASON_1', 'REASON_2', 'OTHER'],
  preschoolAssistanceLevels: [...preschoolAssistanceLevels],
  unitProviderTypes: [
    'MUNICIPAL',
    'PURCHASED',
    'PRIVATE',
    'MUNICIPAL_SCHOOL',
    'PRIVATE_SERVICE_VOUCHER',
    'EXTERNAL_PURCHASED'
  ],
  voucherValueDecisionTypes: [
    'NORMAL',
    'RELIEF_ACCEPTED',
    'RELIEF_PARTLY_ACCEPTED',
    'RELIEF_REJECTED'
  ],
  additionalStaffAttendanceTypes
}

export default customizations
