// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import ExternalLink from 'lib-components/atoms/ExternalLink'
import UnorderedList from 'lib-components/atoms/UnorderedList'
import { FixedSpaceColumn } from 'lib-components/layout/flex-helpers'
import { H1, H2, P } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import type { CitizenCustomizations } from 'lib-customizations/types'

import { appConfig } from './appConfigs'
import EspooLogo from './assets/EspooLogoPrimary.svg'
import featureFlags from './featureFlags'
import mapConfig from './mapConfig'

const MultiLineCheckboxLabel = styled(FixedSpaceColumn).attrs({
  $spacing: 'zero'
})`
  margin-top: -6px;
`

const customizations: CitizenCustomizations = {
  appConfig,
  langs: ['fi', 'sv', 'en'],
  translations: {
    fi: {
      footer: {
        cityLabel: '© Espoon kaupunki',
        privacyPolicyLink: (
          <a
            href="https://www.espoo.fi/fi/kaupunki-ja-paatoksenteko/tietosuoja/tietosuojaselosteet#varhaiskasvatus-ja-esiopetus-91379"
            data-qa="footer-policy-link"
            style={{ color: colors.main.m2 }}
          >
            Tietosuojaselosteet
          </a>
        ),
        sendFeedbackLink: (
          <a
            href="https://easiointi.espoo.fi/eFeedback/fi/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
            data-qa="footer-feedback-link"
            style={{ color: colors.main.m2 }}
          >
            Lähetä palautetta
          </a>
        )
      },
      loginPage: {
        title: 'Espoon kaupungin varhaiskasvatus',
        helpUrl: 'https://www.espoo.fi/fi/palvelut/evaka',
        login: {
          infoBoxText: (
            <>
              <P>
                Mikäli kirjautuminen tästä ei onnistu, katso ohjeet{' '}
                <a
                  href="https://www.espoo.fi/fi/palvelut/evaka"
                  target="_blank"
                  rel="noreferrer"
                >
                  eVaka | Espoon kaupunki
                </a>
                . Voit kirjautua myös käyttämällä vahvaa tunnistautumista.
              </P>
            </>
          )
        }
      },
      map: {
        searchPlaceholder: 'Esim. Purolan päiväkoti',
        privateUnitInfo: (
          <span>
            Tietoa yksityisistä päiväkodeista löydät{' '}
            <ExternalLink
              text="täältä."
              href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/yksityiseen-varhaiskasvatukseen-hakeminen"
              newTab
            />
          </span>
        ),
        serviceVoucherLink:
          'https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/yksityiseen-varhaiskasvatukseen-hakeminen#section-55369',
        mainInfo:
          'Tässä näkymässä voit hakea kartalta Espoon varhaiskasvatus-, esiopetus- ja kerhopaikkoja.'
      },
      personalDetails: {
        familySizeSection: {
          description: (
            <P $noMargin>
              Samassa taloudessa asuvien aikuisten ja lasten määrä vaikuttaa
              asiakasmaksuihin. Jos perheen tiedoissa on tapahtunut muutos, ole
              yhteydessä asiakasmaksutiimiin, sähköposti{' '}
              <a href="mailto:vaka.maksut@espoo.fi">vaka.maksut@espoo.fi</a>.
            </P>
          )
        }
      },
      accessibilityStatement: (
        <>
          <H1>Saavutettavuusseloste</H1>
          <P>
            Tämä saavutettavuusseloste koskee Espoon kaupungin
            varhaiskasvatuksen eVaka-verkkopalvelua osoitteessa{' '}
            <a href="https://espoonvarhaiskasvatus.fi">
              espoonvarhaiskasvatus.fi
            </a>
            . Espoon kaupunki pyrkii takaamaan verkkopalvelun saavutettavuuden,
            parantamaan käyttäjäkokemusta jatkuvasti ja soveltamaan
            asianmukaisia saavutettavuusvaatimuksia.
          </P>
          <H2>Palvelun vaatimustenmukaisuus</H2>
          <P>
            Verkkopalvelu täyttää lain asettamat saavutettavuusvaatimukset (WCAG
            2.1, taso AA) suurimmalta osin, mutta palvelussa on vielä joitakin
            osia, jotka eivät ole vaatimusten mukaisia.
          </P>
          <H2>Toimet saavutettavuuden tukemiseksi</H2>
          <P>
            Varmistamme verkkopalvelun saavutettavuuden muun muassa seuraavilla
            toimenpiteillä:
          </P>
          <ul>
            <li>
              Saavutettavuus huomioidaan jo palvelun suunnitteluvaiheessa, muun
              muassa valitsemalla saavutettavat värit ja kirjasinten koot.
            </li>
            <li>
              Palvelun elementit on määritelty semantiikaltaan johdonmukaisiksi.
            </li>
            <li>Palvelua testataan ruudunlukijalla kehitystyön yhteydessä.</li>
            <li>
              Erilaiset käyttäjät testaavat palvelua ja antavat
              saavutettavuudesta palautetta.
            </li>
            <li>
              Palvelun saavutettavuudesta huolehditaan jatkuvalla valvonnalla
              sisällön ja/tai teknisen toteutuksen muuttuessa.
            </li>
          </ul>
          <P>
            Tätä saavutettavuusselostetta päivitetään palvelun muutosten ja
            saavutettavuuden tarkistusten yhteydessä.
          </P>
          <H2>Tunnetut saavutettavuusongelmat</H2>
          <P>
            Käyttäjät saattavat edelleen kohdata verkkopalvelussa joitakin
            ongelmia. Tunnetut saavutettavuusongelmat on kuvattu alla. Jos
            huomaat palvelussa ongelman, joka ei ole luettelossa, otathan
            yhteyttä meihin ylläpitäjiin.
          </P>
          <ul>
            <li>
              Kosketusnäyttöä käytettäessä joidenkin toimintojen kosketusalueet
              saattavat olla liian pieniä.
            </li>
          </ul>
          <H2>Kolmannet osapuolet</H2>
          <P>
            Verkkopalvelussa käytetään seuraavia kolmannen osapuolen palveluita,
            joiden saavutettavuutta emme voi taata.
          </P>
          <ul>
            <li>Suomi.fi-tunnistautuminen</li>
            <li>Leaflet-karttapalvelu</li>
          </ul>
          <H2>Vaihtoehtoiset asiointitavat</H2>
          <P>
            Saat apua sähköiseen asiointiin{' '}
            <ExternalLink
              href="https://www.espoo.fi/fi/espoon-kaupunki/asiakaspalvelu/asiointipisteet-ja-espoo-info/asiointipisteet"
              text="Espoon kaupungin asiointipisteistä"
            />
            . Asiointipisteiden palveluneuvojat auttavat käyttäjiä, joille
            digipalvelut eivät ole saavutettavissa.
          </P>
          <H2>Selosteen laatiminen</H2>
          <P>
            Tämä seloste on laadittu 12.4.2022. Palvelun saavutettavuuden on
            arvioinut palvelun kehitystiimi sekä ulkopuolinen
            asiantuntija-arvioija. Viimeisin ulkopuolinen asiantuntija-arvio on
            tehty keväällä 2024. Saavutettavuusseloste on päivitetty viimeksi
            30.6.2026.
          </P>
          <H2>Anna palautetta</H2>
          <P>
            Jos huomaat saavutettavuusongelman eVaka-verkkopalvelussa, kerro
            siitä meille ylläpitäjille. Voit kertoa saavutettavuusongelmasta tai
            antaa meille palautetta{' '}
            <ExternalLink
              href="https://easiointi.espoo.fi/eFeedback/fi/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
              text="verkkolomakkeella"
            />{' '}
            tai sähköpostitse{' '}
            <a href="mailto:evakatuki@espoo.fi">evakatuki@espoo.fi</a>.
            Vastauksen saamisessa voi kestää 14 päivää.
          </P>
          <H2>Täytäntöönpanomenettely</H2>
          <P>
            Jos et ole tyytyväinen ylläpitäjiltä saamaasi vastaukseen, tai et
            saa vastausta 14 päivän aikana, voit tehdä ilmoituksen Traficomille.
            Traficomin sivulla kerrotaan tarkasti, miten ilmoituksen voi tehdä
            ja miten asia käsitellään.
          </P>

          <P>
            <strong>Valvontaviranomaisen yhteystiedot:</strong>
            <br />
            Liikenne- ja viestintävirasto Traficom
            <br />
            Saavutettavuusvalvonta
            <br />
            <a href="mailto:saavutettavuus@traficom.fi">
              saavutettavuus@traficom.fi
            </a>
            <br />
            Vaihde: 029 534 5000
            <br />
            <ExternalLink
              href="https://www.saavutettavuusvaatimukset.fi"
              text="www.saavutettavuusvaatimukset.fi"
            />
          </P>
        </>
      ),
      components: {
        metadata: {
          organizationName: 'Espoon kaupungin esiopetus ja varhaiskasvatus'
        }
      },
      applications: {
        editor: {
          actions: {
            allowOtherGuardianAccess: (
              <span>
                Ymmärrän, että tieto hakemuksesta menee myös lapsen toiselle
                huoltajalle. Jos tieto ei saa mennä toiselle huoltajalle, ole
                yhteydessä palveluohjaukseen. Palveluohjauksen yhteystiedot
                löydät{' '}
                <a
                  href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/varhaiskasvatukseen-hakeminen-ja-palveluohjaus#section-38795"
                  target="_blank"
                  rel="noreferrer"
                >
                  täältä
                </a>
                .
              </span>
            )
          },
          heading: {
            info: {
              CLUB: (
                <>
                  <P>
                    Hakuaika syksyllä käynnistyviin kerhoihin on maaliskuussa.
                    Jos lapsenne saa kerhopaikan, saatte päätöksen siitä
                    huhti-toukokuun aikana. Päätös tehdään yhden toimintakauden
                    ajaksi (elokuusta toukokuun loppuun). Päätös kerhopaikasta
                    tulee Suomi.fi-palveluun tai postitse, mikäli ette ole
                    ottanut palvelua käyttöön.
                  </P>
                  <P>
                    Kerhohakemuksen voi jättää myös hakuajan ulkopuolella ja sen
                    jälkeen, kun kerhojen toimintakausi on jo alkanut.
                    Hakuaikana saapuneet hakemukset käsitellään kuitenkin ensin,
                    ja hakuajan ulkopuolella tulleet hakemukset käsitellään
                    saapumisjärjestyksessä. Kerhohakemus kohdistuu yhdelle
                    kerhokaudelle. Kauden päättyessä hakemus poistetaan
                    järjestelmästä.
                  </P>
                  <P>
                    Kerhotoiminta on maksutonta, eikä siihen osallistuminen
                    vaikuta Kelan maksamaan kotihoidontukeen. Jos lapselle sen
                    sijaan on myönnetty varhaiskasvatuspaikka tai yksityisen
                    hoidon tuki, ei hänelle voida myöntää kerhopaikkaa.
                  </P>
                  <P $fitted={true}>
                    * Tähdellä merkityt tiedot ovat pakollisia
                  </P>
                </>
              ),
              DAYCARE: (
                <>
                  <P>
                    Varhaiskasvatuspaikkaa voi hakea ympäri vuoden. Jätä hakemus
                    viimeistään neljä kuukautta ennen kuin tarvitset paikan.
                    Mikäli tarvitset lapselle varhaiskasvatusta kiireellisesti
                    työn tai opiskelujen vuoksi, hae paikkaa viimeistään kaksi
                    viikkoa etukäteen.
                  </P>
                  <P>
                    Saat kirjallisen päätöksen varhaiskasvatuspaikasta{' '}
                    <a
                      href="https://www.suomi.fi/viestit"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi-viestit
                    </a>{' '}
                    -palveluun tai postitse, mikäli et ole ottanut Suomi.fi
                    -palvelua käyttöön.
                  </P>
                  <P>
                    Kunnallisen varhaiskasvatuksen asiakasmaksu ja
                    palvelusetelin omavastuuosuus määräytyvät prosenttiosuutena
                    perheen bruttotuloista. Tulojen lisäksi maksuihin vaikuttaa
                    perheen koko ja sovittu varhaiskasvatusaika.
                  </P>
                  <P>
                    Palvelusetelipäiväkodit voivat periä lisämaksun,{' '}
                    <a
                      href="https://www.espoo.fi/kasvatus-ja-opetus/varhaiskasvatus/yksityiseen-varhaiskasvatukseen-hakeminen"
                      target="_blank"
                      rel="noreferrer"
                    >
                      tieto mahdollisesta lisämaksusta löytyy täältä
                    </a>
                    . Perheen tulee toimittaa tuloselvitys bruttotuloistaan
                    viimeistään kaksi viikkoa siitä, kun lapsi on aloittanut
                    varhaiskasvatuksessa.
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/kasvatus-ja-opetus/varhaiskasvatus/varhaiskasvatuksen-asiakasmaksut"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Lisätietoa kunnallisen ja ostopalveluvarhaiskasvatuksen
                      asiakasmaksuista ja tuloselvityksen toimittamisesta löydät
                      täältä.
                    </a>
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/maksut-palvelusetelipaivakodeissa"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Lisätietoa palvelusetelivarhaiskasvatuksen maksuista sekä
                      tuloselvityksen tekemisestä löydät täältä.
                    </a>
                  </P>
                  <P $fitted={true}>
                    * Tähdellä merkityt tiedot ovat pakollisia
                  </P>
                </>
              ),
              PRESCHOOL: (
                <>
                  <P>
                    Esiopetukseen osallistutaan oppivelvollisuuden alkamista
                    edeltävänä vuonna. Esiopetus on maksutonta. Lukuvuoden
                    2027–2028 esiopetukseen ilmoittaudutaan 8.–19.1.2027.
                    Suomen- ja ruotsinkielinen esiopetus alkaa 11.8.2027.
                  </P>
                  <P>
                    Päätökset tulevat{' '}
                    <a
                      href="https://www.suomi.fi/viestit"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi-viestit
                    </a>{' '}
                    -palveluun.
                  </P>
                  <P $fitted>* Tähdellä merkityt tiedot ovat pakollisia</P>
                </>
              )
            }
          },
          serviceNeed: {
            startDate: {
              info: {
                DAYCARE: [
                  'Huomaa, että sinun tulee varata noin 1-2 viikkoa aikaa lapsen tutustumiselle ja harjoittelulle varhaiskasvatusyksikössä. Tutustumisjaksolla lapsi tutustuu varhaiskasvatuspaikkaan yhdessä huoltajan kanssa ennen varhaiskasvatuksen varsinaista aloituspäivää. Varhaiskasvatusyksikkö ottaa sinuun yhteyttä tutustumiseen ja aloittamiseen liittyvien asioiden sopimiseksi. Tutustumisajalta ei peritä varhaiskasvatusmaksua.',
                  'Valitse hakemukseen aloituspäiväksi päivämäärä, jolloin lapsi jää ensimmäistä kertaa varhaiskasvatukseen tutustumisen jälkeen ilman huoltajaa. Varhaiskasvatuksen maksu alkaa vasta virallisesta huoltajan vahvistamasta aloituspäivästä.',
                  <a
                    key="link"
                    href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/paikan-vastaanottaminen-ja-varhaiskasvatuksen-aloitus"
                    target="_blank"
                    rel="noreferrer"
                  >
                    Lue lisää lapsen aloittamisesta varhaiskasvatuksesta täältä.
                  </a>
                ],
                PRESCHOOL: [
                  'Suomen- ja ruotsinkielinen esiopetus alkaa 11.8.2027. Jos tarvitset varhaiskasvatusta elokuun alusta ennen esiopetuksen alkua, hae sitä tällä hakemuksella valitsemalla ”Haen myös esiopetukseen liittyvää varhaiskasvatusta”.'
                ]
              },
              instructions: {
                DAYCARE: (
                  <>
                    Voit muuttaa toivottua aloituspäivää myöhemmäksi niin kauan
                    kuin hakemusta ei ole otettu käsittelyyn. Jos haluat tämän
                    jälkeen muuttaa aloituspäivää, sinun tulee ottaa yhteyttä
                    varhaiskasvatuksen palveluohjaukseen (puh. 09 816 31000).
                  </>
                ),
                PRESCHOOL: (
                  <>
                    Voit muuttaa toivottua aloituspäivää myöhemmäksi niin kauan
                    kuin hakemusta ei ole otettu käsittelyyn. Jos haluat tämän
                    jälkeen muuttaa aloituspäivää, sinun tulee ottaa yhteyttä
                    varhaiskasvatuksen palveluohjaukseen (puh. 09 816 31000).
                  </>
                )
              }
            },
            urgent: {
              attachmentsMessage: {
                text: (
                  <>
                    <P $fitted>
                      Jos tarvitset varhaiskasvatuspaikkaa äkillisen
                      työllistymisen tai opiskelun vuoksi, hae paikkaa
                      viimeistään kaksi viikkoa ennen tarpeen alkamista. Liitä
                      hakemukseen työ- tai opiskelutodistus molemmilta samassa
                      taloudessa asuvilta huoltajilta. Suosittelemme
                      toimittamaan liitteet sähköisesti, sillä voimme ottaa
                      hakemuksen käsittelyyn vasta sitten, kun tarvittavat
                      liitteet ovat saapuneet perille.
                    </P>
                    <P>
                      Jos et voi lisätä liitteitä hakemukselle sähköisesti,
                      lähetä ne postilla osoitteeseen Varhaiskasvatuksen
                      palveluohjaus, PL 3125, 02070 Espoon kaupunki.
                    </P>
                  </>
                )
              }
            },
            partTime: {
              true: 'Osapäiväinen (max 5h/pv ja max 25h/vko)',
              false: 'Kokopäiväinen'
            },
            dailyTime: {
              connectedDaycareInfo: (
                <>
                  <P>
                    Hae lapselle tarvittaessa esiopetukseen liittyvää
                    maksullista varhaiskasvatusta. Liittyvää varhaiskasvatusta
                    järjestetään aamuisin ennen esiopetusta ja esiopetuksen
                    jälkeen esiopetusyksikön aukioloaikojen mukaisesti.
                    (Esiopetusaika yksiköissä on pääsääntöisesti klo 9-13).
                  </P>
                  <P>
                    Jos tarvitset varhaiskasvatusta elokuun alusta ennen
                    esiopetuksen alkua, huomioi tämä toivotun aloituspäivämäärän
                    valinnassa.
                  </P>
                  <P>
                    Liittyvää varhaiskasvatusta haetaan samasta yksiköstä
                    (kunnallinen, palveluseteli) josta haet esiopetusta.
                  </P>
                  <P>
                    Yksityisiin esiopetusyksiköihin haettaessa, liittyvä
                    varhaiskasvatus haetaan suoraan yksiköstä (pois lukien
                    palveluseteliyksiköt), yksiköt informoivat asiakkaita
                    hakutavasta. Jos esiopetushakemuksessa on haettu liityvää
                    varhaiskasvatusta yksityisestä yksiköstä, palveluohjaus
                    muuttaa hakemuksen vain esiopetushakemukseksi.
                  </P>
                  <P>
                    Saat varhaiskasvatuspaikasta erillisen kirjallisen
                    päätöksen. Päätös tulee{' '}
                    <a
                      href="https://www.suomi.fi/viestit"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi-viestit
                    </a>{' '}
                    -palveluun.
                  </P>
                </>
              ),
              instructions: {
                DAYCARE:
                  'Ilmoita lapsen yleisimmin tarvitsema varhaiskasvatusaika. Aika tarkennetaan palvelusopimuksessa varhaiskasvatuksen alkaessa.'
              }
            },
            shiftCare: {
              label: 'Vuorohoito',
              instructions:
                'Vuorohoito on varhaiskasvatusta, jota järjestetään päivällä tapahtuvan varhaiskasvatuksen lisäksi iltaisin, öisin, viikonloppuisin sekä arki- ja juhlapyhinä vuorohoitopäiväkodeissa.',
              attachmentsMessage: {
                DAYCARE: (
                  <>
                    <P>
                      Vuorohoito on tarkoitettu lapsille, joiden molemmat
                      huoltajat ovat vuorotyössä tai opiskelevat pääsääntöisesti
                      iltaisin tai viikonloppuisin. Oikeus vuorohoitoon päättyy,
                      mikäli lapsi ei enää tarvitse vuorohoitoa huoltajan
                      työssäkäynnin tai opiskelun vuoksi, tällöin huoltajan
                      tulee hakea lapselleen uutta varhaiskasvatuspaikkaa.
                    </P>
                    <P>
                      Liitä hakemukseen työnantajan todistus säännöllisestä
                      vuorotyöstä tai oppilaitoksen edustajan todistus
                      päätoimisesta ilta- tai viikonloppuopiskelusta. Toimita
                      todistus molemmilta samassa taloudessa asuvilta
                      huoltajilta.
                    </P>
                    <P>
                      Jos et voi lisätä liitteitä hakemukselle sähköisesti,
                      lähetä ne postilla osoitteeseen Varhaiskasvatuksen
                      palveluohjaus, PL 3125, 02070 Espoon kaupunki.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      Vuorohoito on tarkoitettu lapsille, joiden molemmat
                      huoltajat ovat vuorotyössä tai opiskelevat pääsääntöisesti
                      iltaisin tai viikonloppuisin. Oikeus vuorohoitoon päättyy,
                      mikäli lapsi ei enää tarvitse vuorohoitoa huoltajan
                      työssäkäynnin tai opiskelun vuoksi.
                    </P>
                    <P>
                      Vuorohoidossa esiopetusta annetaan klo 8.00–16.00 välillä
                      noin neljä tuntia kerrallaan. Suunnittelemme tarkemman
                      esiopetuksen ajankohdan lapsen läsnäoloaikojen pohjalta.
                      Suunnittelussa huomioidaan, ettei lapsi joudu viettämään
                      päiväkodissa liian pitkää aikaa.
                    </P>
                    <P>
                      Liitä hakemukseen työnantajan todistus säännöllisestä
                      vuorotyöstä tai oppilaitoksen edustajan todistus
                      päätoimisesta ilta- tai viikonloppuopiskelusta. Toimita
                      todistus molemmilta samassa taloudessa asuvilta
                      huoltajilta.
                    </P>
                    <P>
                      Jos et voi lisätä liitteitä hakemukselle sähköisesti,
                      lähetä ne postilla osoitteeseen Varhaiskasvatuksen
                      palveluohjaus, PL 3125, 02070 Espoon kaupunki.{' '}
                    </P>
                  </>
                )
              },
              attachmentsSubtitle:
                'Lisää tähän molemmilta huoltajilta todistus vuorotyöstä tai todistus opiskelusta iltaisin/viikonloppuisin'
            },
            preparatory:
              'Lapsi ja hänen vanhempansa tai ainoa tiedossa oleva vanhempi ovat syntyneet Suomen ulkopuolella. Lapsi tarvitsee tukea suomen kielen oppimiseen. Nykyinen päiväkoti suosittelee lapselle valmistavaa esiopetusta. Haen lapselle paikkaa perusopetukseen valmistavaan opetukseen. Hakemus ei koske ruotsinkielistä esiopetusta.',
            preparatoryInfo: null,
            preparatoryExtraInstructions: (
              <P>
                Perusopetukseen valmistava opetus on tarkoitettu lapsille,
                joiden suomen kielen taito on vielä heikko tai kehittymässä.
                Esiopetusikäisten valmistavaa opetusta järjestetään vain
                kunnallisissa suomenkielisissä esiopetusryhmissä.
              </P>
            ),
            assistanceNeeded: {
              DAYCARE:
                'Lapsella on kehitykseen tai oppimiseen liittyvä tuen tarve',
              PRESCHOOL:
                'Valitse tämä kohta, jos lapsellasi on kehitykseen ja/tai oppimiseen liittyvä tuen tarve tai voimassa oleva tukea koskeva päätös varhaiskasvatuksessa. Tarvittaessa varhaiserityiskasvatuksen koordinaattori ottaa hakijaan yhteyttä.',
              CLUB: 'Lapsella on kehitykseen tai oppimiseen liittyvä tuen tarve'
            },
            assistanceNeedInstructions: {
              DAYCARE: (
                <>
                  <P $fitted>
                    Valitse tämä kohta, jos lapsellasi on kehitykseen ja/tai
                    oppimiseen liittyvä tuen tarve tai voimassa oleva tukea
                    koskeva päätös varhaiskasvatuksessa. Tarvittaessa
                    varhaiserityiskasvatuksen koordinaattori ottaa hakijaan
                    yhteyttä.
                  </P>
                  <P>
                    Tätä kohtaa ei tule täyttää, mikäli lapsesi vasta opettelee
                    suomen kieltä.
                  </P>
                </>
              ),
              CLUB: (
                <>
                  <P $fitted>
                    Valitse tämä kohta, jos lapsellasi on kehitykseen ja/tai
                    oppimiseen liittyvä tuen tarve tai voimassa oleva tukea
                    koskeva päätös varhaiskasvatuksessa. Tarvittaessa
                    varhaiserityiskasvatuksen koordinaattori ottaa hakijaan
                    yhteyttä.
                  </P>
                  <P>
                    Tätä kohtaa ei tule täyttää, mikäli lapsesi vasta opettelee
                    suomen kieltä.
                  </P>
                </>
              ),
              PRESCHOOL: null
            },
            assistanceNeedExtraInstructions: {
              PRESCHOOL: (
                <P>
                  Tätä kohtaa ei tule täyttää, mikäli lapsesi vasta opettelee
                  suomen kieltä.
                </P>
              )
            }
          },
          unitPreference: {
            siblingBasis: {
              title: 'Haku sisarusperusteella',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Lapsella on sisarusperuste varhaiskasvatuspaikkaan, jossa
                      hänen sisaruksensa on silloin, kun lapsen varhaiskasvatus
                      alkaa.
                    </P>
                    <P>
                      Sisaruksiksi katsotaan kaikki samassa osoitteessa asuvat
                      lapset. Pyrimme sijoittamaan sisarukset samaan
                      varhaiskasvatuspaikkaan, jos perhe niin toivoo. Jos haet
                      paikkaa sisaruksille, jotka eivät vielä ole
                      varhaiskasvatuksessa, kirjoita tieto lisätietokenttään.
                    </P>
                    <P>
                      Täytä nämä tiedot vain, jos käytät sisarusperustetta.
                      Valitse lisäksi alla olevasta valikosta ensisijaiseksi
                      hakutoiveeksi sama varhaiskasvatusyksikkö, jossa lapsen
                      sisarus on.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>Esioppilaalla on sisarusperuste:</P>
                    <ol type="a">
                      <li>
                        Oman palvelualueen päiväkotiin, jossa esioppilaalla on
                        sisarus, jolla on päätöksentekohetkellä ja tulevana
                        esiopetusvuonna paikka esiopetuspäiväkodissa.
                      </li>
                      <li>
                        Kunnan osoittamaan lähikouluun, jota esioppilaan sisarus
                        käy tulevana lukuvuonna.
                      </li>
                    </ol>
                    <P>
                      Valitse käytätkö sisarusperustetta kohdan a vai b
                      mukaisesti, jos esioppilaalla on sisarusperuste molempien
                      kohtien mukaan.
                    </P>
                    <P>
                      Täytä nämä tiedot vain, jos käytät sisarusperustetta.
                      Valitse lisäksi alla olevasta valikosta ensisijaiseksi
                      hakutoiveeksi sama yksikkö, jossa lapsen sisarus on.
                    </P>
                  </>
                )
              }
            },
            units: {
              serviceVoucherLink:
                'https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/yksityiseen-varhaiskasvatukseen-hakeminen#section-55369',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Voit hakea 1-3 paikkaa toivomassasi järjestyksessä.
                      Hakutoiveet eivät takaa paikkaa toivotussa yksikössä,
                      mutta mahdollisuus toivotun paikan saamiseen kasvaa, kun
                      annat useamman vaihtoehdon.
                    </P>
                    <P>
                      Hae palveluseteliä valitsemalla hakutoiveeksi se
                      palveluseteliyksikkö, johon haluat hakea. Kun haet
                      palveluseteliyksikköön, myös yksikön johtaja saa tiedon
                      hakemuksestasi.
                    </P>
                    <P>
                      Näet eri varhaiskasvatusyksiköiden sijainnin valitsemalla
                      ‘Yksiköt kartalla’.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      Voit hakea 1-3 eri yksikköön toivomassasi järjestyksessä.
                      Hakutoiveet eivät takaa paikkaa toivotusta yksiköstä,
                      mutta mahdollisuus toivotun paikan saamiseen kasvaa, kun
                      annat useamman vaihtoehdon.
                    </P>
                    <P>
                      Hae palveluseteliä valitsemalla hakutoiveeksi se
                      palveluseteliyksikkö, johon haluat hakea. Kun haet
                      palveluseteliyksikköön, myös yksikön johtaja saa tiedon
                      hakemuksestasi.
                    </P>
                    <P>
                      Näet eri varhaiskasvatusyksiköiden sijainnin valitsemalla
                      ‘Yksiköt kartalla’.
                    </P>
                  </>
                )
              },
              select: {
                label: (maxUnits: number): string =>
                  maxUnits === 1 ? 'Hae yksikköä' : 'Hae yksiköitä'
              },
              preferences: {
                info: (maxUnits: number) =>
                  maxUnits === 1
                    ? 'Valitse yksi varhaiskasvatusyksikkö'
                    : `Valitse 1-${maxUnits} varhaiskasvatusyksikköä toivomassasi järjestyksessä. Voit muuttaa järjestystä nuolien avulla.`
              }
            }
          },
          contactInfo: {
            info: (
              <P>
                Henkilötiedot tulevat väestötiedoista, eikä niitä voi muuttaa
                tällä hakemuksella. Jos henkilötiedoissa on virheitä,
                päivitäthän tiedot{' '}
                <a
                  href="https://dvv.fi/henkiloasiakkaat"
                  target="_blank"
                  rel="noreferrer"
                >
                  Digi- ja Väestötietoviraston sivuilla
                </a>
                . Jos osoitteesi on muuttumassa, voit lisätä tulevan osoitteen
                erilliseen kohtaan hakemuksella. Lisää tuleva osoite sekä
                lapselle että huoltajalle. Pidämme osoitetietoa virallisena
                vasta, kun se on päivittynyt väestötietojärjestelmään.
                Toimitamme päätökset esiopetus- ja varhaiskasvatuspaikoista
                automaattisesti myös väestötiedoista löytyvälle huoltajalle,
                joka asuu eri osoitteessa.
              </P>
            ),
            futureAddressInfo:
              'Käytämme virallisena osoitteena väestötiedoista saatavaa osoitetta. Osoitteesi väestötiedoissa muuttuu, kun teet muuttoilmoituksen postiin tai digi- ja väestötietovirastoon.',
            emailInfoText:
              'Sähköpostiosoitteen avulla saat ilmoituksen uusista viesteistä, jotka saapuvat sinulle varhaiskasvatuksen asiointipalvelu eVakaan. Esitäytetty sähköpostiosoite on haettu eVakan asiakastiedoista. Mikäli muokkaat sitä, päivitetään vanha sähköpostiosoite, kun lähetät hakemuksen.',
            secondGuardianNotFound:
              'Väestötietojärjestelmästä saamamme tiedon mukaan lapsella ei ole toista huoltajaa.',
            otherChildrenInfo:
              'Samassa taloudessa asuvat alle 18-vuotiaat lapset vaikuttavat varhaiskasvatuksen asiakasmaksuun.',
            areExtraChildren:
              'Samassa taloudessa asuu muita alle 18-vuotiaita lapsia (esim. aviopuolison / avopuolison lapset)'
          },
          additionalDetails: {
            dietInfo:
              'Osaan erityisruokavalioista tarvitset erikseen lääkärintodistuksen, joka sinun tulee toimittaa varhaiskasvatuspaikkaan. Poikkeuksena ovat vähälaktoosinen tai laktoositon ruokavalio, uskonnollisiin syihin perustuva ruokavalio tai kasvisruokavalio (lakto-ovo).'
          },
          verification: {
            serviceNeed: {
              dailyTime: {
                shiftCare: 'Vuorohoito',
                withShiftCare: 'Tarvitaan vuorohoitoa',
                withoutShiftCare: 'Ei tarvita vuorohoitoa'
              },
              assistanceNeed: {
                assistanceNeed: 'Kehitykseen tai oppimiseen liittyvä tuen tarve'
              }
            }
          }
        },
        creation: {
          transferApplicationInfo: {
            DAYCARE:
              'Lapsella on jo paikka Espoon varhaiskasvatuksessa. Tällä hakemuksella voit hakea siirtoa toiseen varhaiskasvatusta tarjoavaan yksikköön Espoossa.'
          },
          applicationInfo: (
            <P>
              Hakemukseen voi tehdä muutoksia niin kauan kuin hakemusta ei ole
              otettu käsittelyyn. Tämän jälkeen muutokset hakemukseen tehdään
              ottamalla yhteyttä varhaiskasvatuksen palveluohjaukseen (puh. 09
              816 31000). Voit perua jo tehdyn hakemuksen ilmoittamalla siitä
              sähköpostilla varhaiskasvatuksen palveluohjaukseen{' '}
              <a href="mailto:vaka.palveluohjaus@espoo.fi">
                vaka.palveluohjaus@espoo.fi
              </a>
              .
            </P>
          ),
          daycare4monthWarning: (
            <>
              Uuden hakemuksen käsittelyaika on 4 kuukautta.
              <br />
              <br />
              Siirtohakemuksella ei ole käsittelyaikaa. Päätökset tehdään
              hakija- ja paikkatilanteen salliessa.
            </>
          )
        }
      },
      income: {
        description: (
          <>
            <P>
              Tällä sivulla voit lähettää selvitykset varhaiskasvatusmaksuun
              vaikuttavista omista ja lastesi tuloista. Voit myös tarkastella
              palauttamiasi tuloselvityksiä ja muokata tai poistaa niitä, kunnes
              viranomainen on käsitellyt tiedot. Lomakkeen käsittelyn jälkeen
              voit päivittää tulotietojasi toimittamalla uuden lomakkeen.
            </P>

            <P>
              Kunnallisen varhaiskasvatuksen asiakasmaksut määräytyvät
              prosenttiosuutena perheen bruttotuloista. Maksut vaihtelevat
              perheen koon ja tulojen sekä varhaiskasvatusajan mukaan. Tarkista
              asiakastiedotteen taulukosta (jonka löydät{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/maksut-varhaiskasvatuksessa"
              >
                täältä
              </a>
              ) tarvitseeko sinun toimittaa tuloselvitystä, vai kuuluuko
              perheenne automaattisesti korkeimman varhaiskasvatusmaksun
              piiriin.
            </P>
            <P>
              Lisätietoja maksuista:{' '}
              <a href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/maksut-varhaiskasvatuksessa">
                Maksut varhaiskasvatuksessa
              </a>
            </P>
            <strong>Tärkeää</strong>
            <ul>
              <li>
                Maksu määräytyy kaikkien samassa osoitteessa asuvien aikuisten
                tulojen perusteella. Sinun ja mahdollisen samassa osoitteessa
                asuvan puolisosi on ilmoitettava tulonne erikseen.
              </li>
            </ul>
          </>
        ),
        formDescription: (
          <>
            <P>
              Tuloselvitys liitteineen palautetaan kahden viikon kuluessa
              varhaiskasvatuksen aloittamisesta. Maksu voidaan määrätä
              puutteellisilla tulotiedoilla korkeimpaan maksuun. Puutteellisia
              tulotietoja ei korjata takautuvasti oikaisuvaatimusajan jälkeen.
            </P>
            <P>
              Asiakasmaksu peritään päätöksen mukaisesta varhaiskasvatuksen
              alkamispäivästä lähtien.
            </P>
            <P>
              Asiakkaan on viipymättä ilmoitettava tulojen ja perhekoon
              muutoksista varhaiskasvatuksen asiakasmaksuyksikköön. Viranomainen
              on tarvittaessa oikeutettu perimään varhaiskasvatusmaksuja myös
              takautuvasti.
            </P>
            <P>
              <strong>Huomioitavaa:</strong>
            </P>
            <Gap $size="xs" />
            <UnorderedList>
              <li>
                Maksu voidaan tarkistaa kesken toimintavuotta, mikäli perheen
                tilanteessa, tuloissa tai lapsen palveluntarpeessa tapahtuu
                muutos. Maksua voidaan muuttaa myös lainsäädännön muutosten tai
                kaupunginhallituksen päätösten mukaisesti.
              </li>
              <li>
                Jos perheen tuloissa tapahtuu olennaisia (+/-10 %) muutoksia, on
                uusi tuloselvitys tehtävä välittömästi.
              </li>
            </UnorderedList>
            <P>
              Katso voimassaolevat tulorajat{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/varhaiskasvatuksen-asiakasmaksut#section-59617"
              >
                tästä
              </a>
              .
            </P>
            <P>* Tähdellä merkityt tiedot ovat pakollisia</P>
          </>
        ),
        assure: (
          <MultiLineCheckboxLabel>
            <span>
              Vakuutan antamani tiedot oikeiksi ja olen tutustunut
              asiakasmaksuperusteisiin: *
            </span>
            <a
              href="https://www.espoo.fi/fi/kasvatus-ja-opetus/varhaiskasvatus/varhaiskasvatuksen-asiakasmaksut#section-59617"
              target="_blank"
              rel="noreferrer"
            >
              Lasten varhaiskasvatuksesta perittävät maksut | Espoon kaupunki
            </a>
          </MultiLineCheckboxLabel>
        ),
        incomeType: {
          grossIncome: 'Maksun määritteleminen tulojen mukaan'
        },
        grossIncome: {
          title: 'Tulotietojen täyttäminen',
          estimate: 'Arvio palkkatuloistani (ennen veroja)'
        }
      }
    },
    sv: {
      footer: {
        cityLabel: '© Esbo stad',
        privacyPolicyLink: (
          <a
            href="https://www.espoo.fi/sv/staden-och-beslutsfattandet/dataskydd/dataskyddsbeskrivningar#smbarnspedagogik-och-frskoleundervisning-91379"
            data-qa="footer-policy-link"
            style={{ color: colors.main.m2 }}
          >
            Dataskyddsbeskrivningar
          </a>
        ),
        sendFeedbackLink: (
          <a
            href="https://easiointi.espoo.fi/eFeedback/sv/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
            data-qa="footer-feedback-link"
            style={{ color: colors.main.m2 }}
          >
            Skicka feedback
          </a>
        )
      },
      loginPage: {
        title: 'Esbo stads småbarnspedagogik',
        helpUrl:
          'https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/evaka',
        login: {
          infoBoxText: (
            <>
              <P>
                Om du inte kan logga in här, se instruktionerna för{' '}
                <a
                  href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/evaka"
                  target="_blank"
                  rel="noreferrer"
                >
                  eVaka | Esbo stad
                </a>
                . Du kan också logga in med stark autentisering.
              </P>
            </>
          )
        }
      },
      map: {
        searchPlaceholder: 'T.ex. Purola daghem',
        privateUnitInfo: (
          <span>
            För information om privata daghem,{' '}
            <ExternalLink
              text="klicka här."
              href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/ansokan-till-privat-smabarnspedagogik"
              newTab
            />
          </span>
        ),
        serviceVoucherLink:
          'https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/ansokan-till-privat-smabarnspedagogik#section-55369'
      },
      personalDetails: {
        familySizeSection: {
          description: (
            <P $noMargin>
              Antalet vuxna och barn som bor i samma hushåll påverkar
              klientavgifterna. Om uppgifterna om familjen har ändrats, kontakta
              enheten för klientavgifter, e-post{' '}
              <a href="mailto:vaka.maksut@espoo.fi">vaka.maksut@espoo.fi</a>.
            </P>
          )
        }
      },
      accessibilityStatement: (
        <>
          <H1>Tillgänglighetsutlåtande</H1>
          <P>
            Detta tillgänglighetsutlåtande gäller Esbo stads webbtjänst eVaka
            för småbarnspedagogik på adressen{' '}
            <a href="https://espoonvarhaiskasvatus.fi">
              espoonvarhaiskasvatus.fi
            </a>
            . Esbo stad strävar efter att garantera webbtjänstens
            tillgänglighet, kontinuerligt förbättra användarupplevelsen och
            tillämpa ändamålsenliga tillgänglighetskrav.
          </P>
          <H2>Tjänstens överensstämmelse med kraven</H2>
          <P>
            Webbtjänsten uppfyller till största delen de lagstadgade
            tillgänglighetskraven (WCAG 2.1, nivå AA), men tjänsten har ännu
            vissa delar som inte uppfyller kraven.
          </P>
          <H2>Åtgärder för att stödja tillgängligheten</H2>
          <P>
            Vi säkerställer webbtjänstens tillgänglighet bland annat genom
            följande åtgärder:
          </P>
          <ul>
            <li>
              Tillgängligheten beaktas redan i tjänstens planeringsfas, bland
              annat genom att välja tillgängliga färger och teckenstorlekar.
            </li>
            <li>
              Elementen i tjänsten har definierats semantiskt konsekventa.
            </li>
            <li>Tjänsten testas med skärmläsare under utvecklingsarbetet.</li>
            <li>
              Olika användare testar tjänsten och ger respons på
              tillgängligheten.
            </li>
            <li>
              Tjänstens tillgänglighet säkerställs genom kontinuerlig
              övervakning när innehållet och/eller det tekniska genomförandet
              ändras.
            </li>
          </ul>
          <P>
            Detta tillgänglighetsutlåtande uppdateras i samband med ändringar i
            tjänsten och granskningar av tillgängligheten.
          </P>
          <H2>Kända tillgänglighetsproblem</H2>
          <P>
            Användare kan fortfarande stöta på vissa problem i webbtjänsten.
            Kända tillgänglighetsproblem beskrivs nedan. Om du upptäcker ett
            problem i tjänsten som inte finns med på listan, vänligen kontakta
            oss administratörer.
          </P>
          <ul>
            <li>
              När pekskärm används kan beröringsytorna för vissa funktioner vara
              för små.
            </li>
          </ul>
          <H2>Tredje parter</H2>
          <P>
            Webbtjänsten använder följande tredjepartstjänster, vars
            tillgänglighet vi inte kan garantera.
          </P>
          <ul>
            <li>Suomi.fi-identifikation</li>
            <li>Karttjänsten Leaflet</li>
          </ul>
          <H2>Alternativa sätt att sköta ärenden</H2>
          <P>
            Du får hjälp med e-tjänsterna vid{' '}
            <ExternalLink
              href="https://www.espoo.fi/sv/esbo-stad/kundservice/servicepunkterna-och-esbo-info/servicepunkterna"
              text="Esbo stads servicepunkter"
            />
            . Rådgivarna vid servicepunkterna hjälper användare, för vilka de
            digitala tjänsterna inte är tillgängliga.
          </P>
          <H2>Utarbetandet av utlåtandet</H2>
          <P>
            Detta utlåtande har utarbetats 12.4.2022. Tjänstens tillgänglighet
            har bedömts av tjänstens utvecklingsteam samt en extern
            expertbedömare. Den senaste externa expertbedömningen gjordes våren
            2024. Tillgänglighetsutlåtandet har senast uppdaterats 30.6.2026.
          </P>
          <H2>Ge respons</H2>
          <P>
            Om du upptäcker ett tillgänglighetsproblem i webbtjänsten eVaka,
            berätta om det för oss administratörer. Du kan berätta om ett
            tillgänglighetsproblem eller ge oss respons med{' '}
            <ExternalLink
              href="https://easiointi.espoo.fi/eFeedback/sv/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
              text="webbformuläret"
            />{' '}
            eller per e-post{' '}
            <a href="mailto:evakatuki@espoo.fi">evakatuki@espoo.fi</a>. Det kan
            ta 14 dagar att få ett svar.
          </P>
          <H2>Verkställighetsförfarande</H2>
          <P>
            Om du inte är nöjd med det svar du fått av administratörerna, eller
            om du inte får något svar inom 14 dagar, kan du göra en anmälan till
            Traficom. På Traficoms webbplats finns detaljerad information om hur
            du kan göra en anmälan och hur ärendet behandlas.
          </P>

          <P>
            <strong>Tillsynsmyndighetens kontaktuppgifter:</strong>
            <br />
            Transport- och kommunikationsverket Traficom
            <br />
            Tillgänglighetstillsyn
            <br />
            <a href="mailto:tillganglighet@traficom.fi">
              tillganglighet@traficom.fi
            </a>
            <br />
            Växel: 029 534 5000
            <br />
            <ExternalLink
              href="https://www.tillganglighetskrav.fi"
              text="www.tillganglighetskrav.fi"
            />
          </P>
        </>
      ),
      components: {
        metadata: {
          organizationName:
            'Esbo stads förskoleundervisning och småbarnspedagogik'
        }
      },
      applications: {
        editor: {
          actions: {
            allowOtherGuardianAccess: (
              <span>
                Jag förstår att denna ansökan också kommer att vara synlig för
                den andra vårdnadshavaren. Om den andra vårdnadshavaren inte ska
                kunna se denna ansökan, vänligen ta kontakt med
                servicehandledningen. Kontaktinformation hittar du{' '}
                <a
                  href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/ansokan-till-smabarnspedagogik-och-servicehandledning#section-38795"
                  target="_blank"
                  rel="noreferrer"
                >
                  här
                </a>
                .
              </span>
            )
          },
          heading: {
            info: {
              CLUB: (
                <>
                  <P>
                    Ansökningsperioden för klubbar som börjar på hösten är i
                    mars. Om ditt barn får en klubbplats, du får beslutet om det
                    under april-maj. Beslutet fattas för en verksamhetsperiod
                    för perioden (augusti till slutet av maj). Beslut om
                    klubbplats kommer till Suomi.fi-tjänsten.
                  </P>
                  <P>
                    En klubbansökan kan också lämnas in utanför
                    ansökningsperioden och vidare efter att klubbens säsong
                    redan har börjat. Under ansökningsperioden De mottagna
                    ansökningarna behandlas dock först och ansökningsperioden
                    ansökningar som tas emot utifrån kommer att behandlas i
                    ankomstordning. Klubbansökan är för en för klubbsäsongen. I
                    slutet av perioden kommer ansökan att raderas systemet.
                  </P>
                  <P>
                    Klubbaktiviteter är gratis, inte deltagande påverkar
                    hemvårdsbidraget som betalas av FPA. Om ett barn det
                    istället för att beviljas förskoleundervisning eller privat
                    vårdbidrag kan han inte beviljas klubbplats.
                  </P>
                  <P $fitted={true}>
                    * Informationen markerad med en stjärna krävs.
                  </P>
                </>
              ),
              DAYCARE: (
                <>
                  <P>
                    Plats inom småbarnspedagogiken kan ansökas året om. Lämna in
                    ansökan senast fyra månader före barnet behöver en plats. Om
                    barnet behöver en plats i brådskande ordning på grund av
                    arbete eller studier, ska du ansöka om plats senast två
                    veckor i förväg.
                  </P>
                  <P>
                    Du får ett skriftligt beslut om plats inom
                    småbarnspedagogiken till tjänsten{' '}
                    <a
                      href="https://www.suomi.fi/meddelanden"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi-meddelanden
                    </a>{' '}
                    eller per post, om du inte använder Suomi.fi-tjänsten.
                  </P>
                  <P>
                    Klientavgiften för kommunal småbarnspedagogik och
                    servicesedelns självriskandel beräknas som en procentuell
                    andel av familjens bruttoinkomster. Utöver inkomsterna
                    påverkas avgiften också av familjens storlek och den
                    överenskomna tiden i småbarnspedagogik.
                  </P>
                  <P>
                    Servicesedel daghem kan ta ut en extra avgift.{' '}
                    <a
                      href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/ansokan-till-privat-smabarnspedagogik"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Uppgift om en eventuell extra avgift finns här.
                    </a>{' '}
                    Familjen ska lämna in en inkomstutredning senast två veckor
                    efter att barnet har börjat i småbarnspedagogiken.
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/klientavgifterna-smabarnspedagogik"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Här hittar du mer information om klientavgifterna inom den
                      kommunala småbarnspedagogiken och småbarnspedagogiken som
                      köpt tjänst och om inlämnande av inkomstutredning.
                    </a>
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/avgifter-i-servicesedeldaghem"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Här hittar du mer information om klientavgifterna för
                      småbarnspedagogik vid servicesedeldaghem och om
                      upprättande av inkomstutredningen.
                    </a>
                  </P>
                  <P $fitted={true}>
                    * Informationen markerad med en stjärna är obligatorisk
                  </P>
                </>
              ),
              PRESCHOOL: (
                <>
                  <P>
                    Barn deltar i förskoleundervisning året innan läroplikten
                    inleds. Förskoleundervisningen är kostnadsfri. Anmälan till
                    förskoleundervisning under läsåret 2027–2028 pågår 8–19
                    januari 2027. Den finsk- och den svenskspråkiga
                    förskoleundervisningen börjar den 11 augusti 2027.
                  </P>
                  <P>
                    Du får ett skriftligt beslut om plats inom
                    småbarnspedagogiken till tjänsten{' '}
                    <a
                      href="https://www.suomi.fi/meddelanden"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi-meddelanden
                    </a>{' '}
                    .
                  </P>
                  <P $fitted={true}>
                    * Informationen markerad med en stjärna är obligatorisk
                  </P>
                </>
              )
            }
          },
          serviceNeed: {
            startDate: {
              header: {
                DAYCARE: 'Inledande av småbarnspedagogik'
              },
              info: {
                DAYCARE: [
                  'Observera att du ska reservera ungefär 1–2 veckor för barnets invänjning och träning vid enheten för småbarnspedagogik. Under tillvänjningen lär barnet känna enheten för småbarnspedagogik tillsammans med vårdnadshavaren före den egentliga första dagen i småbarnspedagogik. Enheten för småbarnspedagogik kontaktar dig för att komma överens om invänjningen och annat som rör starten i småbarnspedagogiken. För invänjningstiden tas ingen avgift för småbarnspedagogik ut.',
                  'Ange som startdatum i ansökan det datum då barnet för första gången stannar kvar i småbarnspedagogiken utan sin vårdnadshavare efter invänjningen.  Avgiften för småbarnspedagogik räknas först från det officiella startdatumet som vårdnadshavaren har bekräftat.',
                  <a
                    key="link"
                    href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/mottagande-av-plats-och-inledande-av-smabarnspedagogik"
                    target="_blank"
                    rel="noreferrer"
                  >
                    Läs mer om barnets start i småbarnspedagogiken här
                  </a>
                ],
                PRESCHOOL: [
                  'Den finsk- och den svenskspråkiga förskoleundervisningen börjar den 11 augusti 2027. Om du behöver småbarnspedagogik i början av augusti före förskoleundervisningen börjar, ska du ansöka om det med denna ansökan genom att kryssa för ”Jag ansöker också om småbarnspedagogik i samband med förskolan”.'
                ]
              },
              label: {
                PRESCHOOL: 'Önskat startdatum'
              },
              instructions: {
                DAYCARE: (
                  <>
                    Du kan senarelägga det önskade startdatumet så länge
                    behandlingen av ansökan ännu inte har börjat. Om du vill
                    ändra startdatumet efter detta ska du kontakta
                    småbarnspedagogikens servicehandledning (tfn 09 816 27600).
                  </>
                ),
                PRESCHOOL: (
                  <>
                    Du kan senarelägga det önskade startdatumet så länge
                    behandlingen av ansökan ännu inte har börjat. Om du vill
                    ändra startdatumet efter detta ska du kontakta
                    småbarnspedagogikens servicehandledning (tfn 09 816 27600).
                  </>
                )
              }
            },
            urgent: {
              attachmentsMessage: {
                text: (
                  <>
                    <P $fitted>
                      Om du behöver en plats inom småbarnspedagogiken för att du
                      hittat ett jobb eller fått en studieplats med kort varsel,
                      ska du ansöka om platsen senast två veckor innan den
                      behövs. Bifoga i ansökan ett arbets- eller studieintyg för
                      båda föräldrarna som bor i samma hushåll. Vi rekommenderar
                      att man skickar in bilagorna elektroniskt, eftersom vi kan
                      börja behandla ansökan först när de nödvändiga bilagorna
                      har kommit fram.
                    </P>
                    <P>
                      Om du inte kan lägga till bilagorna till ansökan
                      elektroniskt, posta de till Småbarnspedagogikens
                      servicehandledning, PB 32, 02070 Esbo stad.
                    </P>
                  </>
                ),
                subtitle:
                  'Bifoga här ett arbets- eller studieintyg för båda föräldrarna.'
              }
            },
            partTime: {
              true: 'Deltid (högst 5 h/dag och högst 25 h/vecka)',
              false: 'Heldag'
            },
            dailyTime: {
              connectedDaycareInfo: (
                <>
                  <P>
                    Om det behövs, ska du ansöka om avgiftsbelagd
                    småbarnspedagogik i samband med förskolan för barnet. Denna
                    småbarnspedagogik ordnas på morgonen före förskolan och
                    efter förskolan enligt öppettiderna för enheten för
                    förskoleundervisning. (Tiden för förskoleundervisning vid
                    enheterna är i regel kl. 9–13). Om du behöver
                    småbarnspedagogik i början av augusti innan förskolan
                    börjar, beakta detta när du väljer önskat startdatum.
                  </P>
                  <P>
                    Småbarnspedagogik i samband med förskolan ansöks vid samma
                    enhet där du ansöker om förskoleundervisning.
                  </P>
                  <P>
                    När du söker till privata enheter för förskoleundervisning
                    ansöker du om småbarnspedagogik i samband med förskolan
                    direkt hos enheten (exklusive servicesedelenheter).
                    Enheterna informerar kunderna om ansökningssättet. Om det i
                    ansökan om förskoleplats har ansökts om småbarnspedagogik i
                    en privat enhet, ändrar servicehanledningen ansökan till
                    bara ansökan om förskoleplats.
                  </P>
                  <P>
                    Du får ett separat skriftligt beslut om platsen inom
                    småbarnspedagogiken. Beslutet kommer till tjänsten
                    Suomi.fi-meddelanden eller per post om du inte har tagit
                    tjänsten Suomi.fi-meddelanden i bruk.
                  </P>
                </>
              ),
              instructions: {
                DAYCARE:
                  'Ange vilka tider barnet oftast behöver småbarnspedagogik. Tiden preciseras i serviceavtalet när småbarnspedagogiken börjar.'
              }
            },
            shiftCare: {
              label: 'Skiftvård',
              instructions:
                'Skiftvård är småbarnspedagogik som ordnas utöver småbarnspedagogiken på dagtid på kvällar, nätter och veckoslut samt på söckenhelger och helgdagar i skiftdaghem.',
              attachmentsMessage: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Skiftvården är avsedd för barn vars båda föräldrar arbetar
                      skift eller studerar på kvällstid eller under veckoslut
                      som sin huvudsyssla. Rätten till skiftvård upphör om
                      barnet inte längre behöver skiftvård på grund av
                      vårdnadshavarens arbete eller studier. Då ska
                      vårdnadshavaren ansöka om en ny plats inom
                      småbarnspedagogik för barnet.{' '}
                    </P>
                    <P>
                      Bifoga till ansökan arbetsgivarens intyg om regelbundet
                      skiftarbete eller ett intyg från läroanstalten om studier
                      på kvällstid eller under veckoslut, som är en huvudsyssla.
                      Lämna in ett intyg för båda vårdnadshavarna som bor i
                      samma hushåll.{' '}
                    </P>
                    <P>
                      Om du inte kan lägga till bilagorna till ansökan
                      elektroniskt, posta de till Småbarnspedagogikens
                      servicehandledning, PB 32, 02070 Esbo stad.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      Skiftvården är avsedd för barn vars båda föräldrar arbetar
                      skift eller studerar på kvällstid eller under veckoslut
                      som sin huvudsyssla. Rätten till skiftvård upphör om
                      barnet inte längre behöver skiftvård på grund av
                      vårdnadshavarens arbete eller studier.
                    </P>
                    <P>
                      I skiftvård ges förskoleundervisning ungefär fyra timmar i
                      taget mellan kl. 8.00 och 16.00. Vi planerar den närmare
                      tidpunkten för förskoleundervisningen utifrån barnets
                      tider i daghemmet. I planeringen tar man hänsyn till att
                      barnet inte behöver tillbringa alltför långa tider i
                      daghemmet.
                    </P>
                    <P>
                      Bifoga till ansökan arbetsgivarens intyg om regelbundet
                      skiftarbete eller ett intyg från läroanstalten om studier
                      på kvällstid eller under veckoslut, som är en huvudsyssla.
                      Lämna in ett intyg för båda vårdnadshavarna som bor i
                      samma hushåll.
                    </P>
                    <P>
                      Om du inte kan lägga till bilagorna till ansökan
                      elektroniskt, posta de till Småbarnspedagogikens
                      servicehandledning, PB 32, 02070 Esbo stad.
                    </P>
                  </>
                )
              },
              attachmentsSubtitle:
                'Bifoga intyg för båda vårdnadshavarna om skiftarbete eller studier på kvällstid eller under veckoslut'
            },
            assistanceNeed: 'Stödbehov',
            assistanceNeeded: {
              DAYCARE: 'Barnet behöver stöd för utvecklingen eller lärandet',
              PRESCHOOL:
                'Välj detta alternativ om ditt barn har ett stödbehov som anknyter till utveckling och/eller lärande, eller ett gällande beslut om stöd inom småbarnspedagogiken. Vid behov kontaktar koordinatorn inom den särskilda småbarnspedagogiken den sökande.',
              CLUB: 'Barnet behöver stöd för utvecklingen eller lärandet'
            },
            assistanceNeedInstructions: {
              DAYCARE: (
                <>
                  <P $fitted>
                    Kryssa för denna punkt om ditt barn har ett stödbehov som
                    anknyter till utveckling och/eller lärande, eller ett
                    gällande beslut om stöd inom småbarnspedagogiken. Vid behov
                    kontaktar koordinatorn inom den särskilda
                    småbarnspedagogiken den sökande.
                  </P>
                  <P>
                    Denna punkt ska inte fyllas i om ditt barn ännu håller på
                    att lära sig finska.
                  </P>
                </>
              ),
              CLUB: (
                <>
                  <P $fitted>
                    Kryssa för denna punkt om ditt barn har ett stödbehov som
                    anknyter till utveckling och/eller lärande, eller ett
                    gällande beslut om stöd inom småbarnspedagogiken. Vid behov
                    kontaktar koordinatorn inom den särskilda
                    småbarnspedagogiken den sökande.
                  </P>
                  <P>
                    Denna punkt ska inte fyllas i om ditt barn ännu håller på
                    att lära sig finska.
                  </P>
                </>
              ),
              PRESCHOOL: null
            },
            assistanceNeedExtraInstructions: {
              PRESCHOOL: (
                <P>
                  Denna punkt ska inte fyllas i om ditt barn ännu håller på att
                  lära sig finska.
                </P>
              )
            },
            preparatory:
              'Barnet och barnets föräldrar eller den enda kända föräldern är födda utanför Finland. Barnet behöver stöd i att lära sig finska. Barnets nuvarande daghem rekommenderar förberedande undervisning för barnet. Jag ansöker om en plats för barnet i undervisning som förbereder för den grundläggande utbildningen. OBS: Ansökan gäller inte svenskspråkig förskoleundervisning.',
            preparatoryInfo: null,
            preparatoryExtraInstructions: (
              <P>
                Undervisning som förbereder för den grundläggande utbildningen
                är avsedd för barn vars kunskaper i finska fortfarande är svaga
                eller under utveckling. Förberedande undervisning för barn i
                förskoleåldern ordnas endast i kommunala finskspråkiga
                förskolegrupper.
              </P>
            )
          },
          unitPreference: {
            title: 'Önskemål i ansökan',
            siblingBasis: {
              title: 'Ansökan med syskongrund',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Barnet har en syskongrund till den enhet för
                      småbarnspedagogik där barnets syskon går vid den tidpunkt
                      då barnet ska börja i småbarnspedagogiken.
                    </P>
                    <P>
                      Som syskon räknas alla barn som bor på samma adress. Vi
                      strävar efter att placera syskon vid samma enhet för
                      småbarnspedagogik, om detta är familjens önskemål. Om du
                      ansöker om en plats för syskon som ännu inte deltar i
                      småbarnspedagogik, ange detta i fältet för
                      tilläggsinformation.
                    </P>
                    <P>
                      Fyll i dessa uppgifter endast om syskongrunden ska
                      användas. Välj också i menyn endan den enhet för
                      småbarnspedagogik där barnets syskon har en plats som
                      primärt önskemål.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>Förskoleeleven ansöker med syskongrund:</P>
                    <ol type="a">
                      <li>
                        Till ett daghem i det egna serviceområdet som ger
                        förskoleundervisning, där ett syskon till förskoleeleven
                        har en plats vid tidpunkten för beslutet och under det
                        kommande förskoleåret.
                      </li>
                      <li>
                        Till en närskola som anvisats av kommunen, där ett
                        syskon till förskoleeleven kommer att gå under det
                        kommande läsåret.
                      </li>
                    </ol>
                    <P>
                      Välj om syskongrunden ska användas enligt punkt a eller b,
                      om båda syskongrunderna existerar. Fyll i dessa uppgifter
                      endast om syskongrunden ska användas. Utöver detta, välj i
                      menyn endan den enhet där barnets syskon har en plats som
                      primärt önskemål.
                    </P>
                  </>
                )
              },
              checkbox: {
                PRESCHOOL:
                  'Jag ansöker i första hand till samma enhet där barnets syskon har en plats.'
              }
            },
            units: {
              serviceVoucherLink:
                'https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/ansokan-till-privat-smabarnspedagogik#section-55369',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Du kan ansöka till 1–3 enheter i önskad ordning.
                      Önskemålen i ansökan garanterar inte en plats vid den
                      önskade enheten, men chansen att få den önskade platsen är
                      desto större ju fler alternativ du anger.
                    </P>
                    <P>
                      Ansök om servicesedel genom att ange den önskade
                      servicesedelsenheten som önskemål i ansökan. Kontrollera
                      före ansökan vilken enhet ger småbarnspedagogik på
                      svenska.När du ansöker om en plats vid en
                      servicesedelsenhet får också ledaren för enheten besked om
                      din ansökan
                    </P>
                    <P>
                      Du ser läget för samtliga enheter för småbarnspedagogik
                      genom att klicka på ‘Enheterna på kartan’.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      Du kan söka till 1–3 olika enheter i valfri ordning.
                      Önskemålen i ansökan garanterar inte en plats vid den
                      önskade enheten, men chansen att få den önskade platsen är
                      desto större ju fler alternativ du anger.
                    </P>
                    <P>
                      Ansök om servicesedel genom att ange den önskade
                      servicesedelsenheten som önskemål i ansökan. När du
                      ansöker om en plats vid en servicesedelsenhet får också
                      ledaren för enheten besked om din ansökan. Svenskspråkig
                      förskola ordnas inte i servicesedelenheter.
                    </P>
                  </>
                )
              },
              mapLink: 'Enheterna på kartan',
              select: {
                label: (_maxUnits: number) => 'Sök enheter'
              },
              preferences: {
                info: (maxUnits: number) =>
                  maxUnits === 1
                    ? 'Välj en enhet'
                    : `Välj 1–${maxUnits} enheter för småbarnspedagogik i valfri ordning. Du kan ändra ordningen med pilarna.`
              }
            }
          },
          contactInfo: {
            info: (
              <P>
                Personuppgifterna hämtas från befolkningsdatassystemet och kan
                inte ändras i ansökan. Om personuppgifterna innehåller fel, ska
                du uppdatera uppgifterna på{' '}
                <a
                  href="https://dvv.fi/sv/privatpersoner"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  Myndigheten för digitalisering och befolkningsdatas
                </a>{' '}
                webbplats. Om din adress kommer att ändras inom kort, kan du
                lägga till din kommande adress i ett separat fält i ansökan.
                Lägg till den kommande adressen både för barnet och för
                vårdnadshavaren. I vårt system är en adressuppgift officiell
                först när den har uppdaterats i befolkningsdatasystemet. Vi
                skickar besluten om platser inom förskoleundervisningen och
                småbarnspedagogiken automatiskt också till den vårdnadshavare
                som finns i barnets uppgifter i befolkningsdatasystemet och som
                bor på en annan adress.
              </P>
            ),
            futureAddressInfo:
              'Vi använder den adress som finns i befolkningsdatasystemet som officiell adress. Din adress i befolkningsdatasystemet ändras när du gör en flyttanmälan till posten eller Myndigheten för digitalisering och befolkningsdata.',
            emailInfoText:
              'När du har angett en e-postadress får du notiser om nya meddelanden som du har fått i småbarnspedagogikens ärendehanteringstjänst eVaka. Den förhandsifyllda e-postadressen har hämtats från klientuppgifterna i eVaka. Om du ändrar den uppdateras adressen när du skickar in ansökan.',
            secondGuardianInfoTitle: 'Den andra vårdnadshavarens uppgifter',
            secondGuardianNotFound:
              'Enligt uppgift som vi har fått från befolkningsdatasystemet har barnet ingen andra vårdnadshavare.',
            otherChildrenInfo:
              'Barn under 18 år som bor i samma hushåll påverkar klientavgifterna inom småbarnspedagogiken.',
            areExtraChildren:
              'I samma hushåll bor andra barn som är under 18 år (t.ex. makens/makans/sambos barn)'
          },
          additionalDetails: {
            dietLabel: 'Specialkost',
            dietInfo:
              'För vissa specialdieter behövs ett läkarintyg som ska lämnas till enheten för småbarnspedagogik. Undantag är låglaktoskost eller laktosfri kost, kost anpassad efter religiös övertygelse och vegetarisk kost (lakto-ovo).'
          },
          verification: {
            serviceNeed: {
              dailyTime: {
                shiftCare: 'Skiftvård',
                withShiftCare: 'Behov av skiftvård',
                withoutShiftCare: 'Behöver inte skiftvård'
              },
              assistanceNeed: {
                assistanceNeed:
                  'Behov av stöd i anslutning till utveckling eller lärande'
              }
            }
          }
        },
        creation: {
          transferApplicationInfo: {
            DAYCARE:
              'Barnet har redan en plats i Esbo stads småbarnspedagogik. Med denna ansökan kan du ansöka om byte till en annan enhet som erbjuder småbarnspedagogik.'
          },
          applicationInfo: (
            <P>
              Du kan ändra i ansökan så länge den inte har tagits till
              behandling. Därefter kan du göra ändringar i ansökan genom att
              kontakta servicehandledningen inom småbarnspedagogik tfn 09
              81627600. Du kan återta ansökan som du redan lämnat in genom att
              meddela detta per e-post till servicehandledningen inom
              småbarnspedagogik <a href="mailto:dagis@esbo.fi">dagis@esbo.fi</a>
              .
            </P>
          ),
          daycare4monthWarning: (
            <>
              En ny ansökan behandlas inom 4 månader.
              <br />
              <br />
              En överföringsansökan har ingen bestämd behandlingstid. Beslut
              fattas när det finns lediga platser och möjlighet att ordna plats.
            </>
          )
        }
      },
      income: {
        description: (
          <>
            <p>
              På denna sida kan du skicka utredningar om dina och dina barns
              inkomster som påverkar avgiften för småbarnspedagogik. Du kan
              också granska, redigera eller radera inkomstutredningar som du har
              lämnat in tills myndigheten har behandlat uppgifterna. Efter att
              blanketten har behandlats kan du uppdatera inkomstuppgifterna
              genom att lämna in en ny blankett.
            </p>
            <p>
              Avgifterna för kommunal småbarnspedagogik beräknas i procentandel
              av familjens bruttoinkomster. Avgifterna varierar beroende på
              familjens storlek och inkomster samt barnets vårdtid inom
              småbarnspedagogik. Kontrollera från tabellen som finns i
              kundmeddelandet (fattas{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/avgifter-inom-smabarnspedagogik"
              >
                här
              </a>
              ) om du behöver lämna in en inkomstutredning, eller om er familj
              omfattas av den högsta avgiftsklassen för småbarnspedagogik.
            </p>
            <p>
              Mer information om avgifterna:{' '}
              <a href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/avgifter-inom-smabarnspedagogik">
                Avgifter inom småbarnspedagogik
              </a>
            </p>
            <strong>Viktigt</strong>
            <ul>
              <li>
                Avgiften baseras på inkomsten för alla vuxna som bor på samma
                adress. Du och eventuell make/maka som bor på samma adress måste
                anmäla era inkomster separat.
              </li>
            </ul>
          </>
        ),
        formDescription: (
          <>
            <P>
              Inkomstutredningen jämte dess bilagor lämnas in inom två veckor
              efter att småbarnspedagogiken startats. En bristfällig
              inkomstutredning kan leda till den högsta avgiften. Bristfälliga
              inkomstuppgifter korrigeras inte med retroaktiv verkan efter
              omprövningstidens utgång.
            </P>
            <P>
              Klientavgiften tas ut från och med den dag då småbarnspedagogiken
              startar.
            </P>
            <P>
              Klienten ska omedelbart informera om förändringar i inkomst och
              familjestorlek till enheten för klientavgifter. Myndigheten har
              vid behov rätt att bära upp avgifterna för småbarnspedagogiken
              även retroaktivt.
            </P>
            <P>
              <strong>Observera:</strong>
            </P>
            <Gap $size="xs" />
            <UnorderedList>
              <li>
                Avgiften kan justeras i mitten av verksamhetsperioden om en
                sådan betydande förändring sker i familjens situation, inkomster
                eller barnets veckotimmar, som kan inverka på avgiften för
                småbarnspedagogik. Avgiften kan också ändras om lagstiftningen
                ändras eller på beslut av stadsstyrelsen.
              </li>
              <li>
                Om det sker väsentliga förändringar i familjens inkomster (+/-10
                %), ska en ny inkomstutredning göras omedelbart.
              </li>
            </UnorderedList>
            <P>
              Se nuvarande inkomstgränserna{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/klientavgifterna-smabarnspedagogik"
              >
                här
              </a>
              .
            </P>
            <P>* Uppgifter markerade med en asterisk är obligatoriska</P>
          </>
        ),
        assure: (
          <MultiLineCheckboxLabel>
            <span>
              Jag försäkrar att de uppgifter jag lämnat in är riktiga och jag
              har bekantat mig med avgifter för småbarnspedagogik:{' '}
            </span>
            <a
              href="https://www.espoo.fi/sv/fostran-och-utbildning/smabarnspedagogik/klientavgifterna-smabarnspedagogik#section-59617"
              target="_blank"
              rel="noreferrer"
            >
              Avgifter för småbarnspedagogik | Esbo stad (espoo.fi)
            </a>
          </MultiLineCheckboxLabel>
        ),
        incomeType: {
          grossIncome: 'Fastställande av avgiften enligt inkomster'
        },
        grossIncome: {
          title: 'Att fylla i uppgifterna om inkomster',
          estimate: 'Uppskattning av mina bruttolön (före skatt)'
        }
      }
    },
    en: {
      footer: {
        cityLabel: '© City of Espoo',
        privacyPolicyLink: (
          <a
            href="https://www.espoo.fi/en/city-and-decision-making/data-protection/privacy-notices#early-childhood-education-and-pre-primary-education-91379"
            data-qa="footer-policy-link"
            style={{ color: colors.main.m2 }}
          >
            Privacy Notices
          </a>
        ),
        sendFeedbackLink: (
          <a
            href="https://easiointi.espoo.fi/eFeedback/en/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
            data-qa="footer-feedback-link"
            style={{ color: colors.main.m2 }}
          >
            Give feedback
          </a>
        )
      },
      loginPage: {
        title: 'City of Espoo early childhood education',
        helpUrl: 'https://www.espoo.fi/fi/palvelut/evaka',
        login: {
          infoBoxText: (
            <>
              <P>
                If you are not able to log in here, see the instructions{' '}
                <a
                  href="https://www.espoo.fi/fi/palvelut/evaka"
                  target="_blank"
                  rel="noreferrer"
                >
                  eVaka | Espoon kaupunki
                </a>
                . You can also log in with strong authentication.
              </P>
            </>
          )
        }
      },
      map: {
        searchPlaceholder: 'For example Purolan päiväkoti',
        privateUnitInfo: (
          <span>
            For information on private units,{' '}
            <ExternalLink
              text="click here."
              href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/applying-private-early-childhood-education"
              newTab
            />
          </span>
        ),
        serviceVoucherLink:
          'https://www.espoo.fi/en/childcare-and-education/early-childhood-education/applying-private-early-childhood-education#section-55369',
        mainInfo:
          "In this view, you can search the map for Espoo's early childhood education, pre-primary education and club places."
      },
      personalDetails: {
        familySizeSection: {
          description: (
            <P $noMargin>
              The number of adults and children living in the same household
              affects the client fees. If your family details have changed,
              please contact the client fee unit, email{' '}
              <a href="mailto:vaka.maksut@espoo.fi">vaka.maksut@espoo.fi</a>.
            </P>
          )
        }
      },
      accessibilityStatement: (
        <>
          <H1>Accessibility statement</H1>
          <P>
            This accessibility statement applies to the City of Espoo’s early
            childhood education eVaka online service at{' '}
            <a href="https://espoonvarhaiskasvatus.fi">
              espoonvarhaiskasvatus.fi
            </a>
            . The City of Espoo strives to guarantee the accessibility of the
            online service, continuously improve the user experience and apply
            appropriate accessibility requirements.
          </P>
          <H2>Compliance of the service</H2>
          <P>
            The online service meets the accessibility requirements set by law
            (WCAG 2.1, Level AA) for the most part, but the service still has
            some parts that do not meet the requirements.
          </P>
          <H2>Measures to support accessibility</H2>
          <P>
            We ensure the accessibility of the online service with, among
            others, the following measures:
          </P>
          <ul>
            <li>
              Accessibility is taken into account already in the design phase of
              the service, for example by choosing accessible colours and font
              sizes.
            </li>
            <li>
              The elements of the service are defined to be semantically
              consistent.
            </li>
            <li>
              The service is tested with a screen reader during development.
            </li>
            <li>
              Various users test the service and give feedback on its
              accessibility.
            </li>
            <li>
              The accessibility of the service is maintained through continuous
              monitoring when its content and/or technical implementation
              changes.
            </li>
          </ul>
          <P>
            This accessibility statement is updated in conjunction with changes
            to the service and accessibility reviews.
          </P>
          <H2>Known accessibility issues</H2>
          <P>
            Users may still encounter some issues in the online service. Known
            accessibility issues are described below. If you notice an issue in
            the service that is not listed, please contact us, the
            administrators.
          </P>
          <ul>
            <li>
              When using a touch screen, the touch areas of some functions may
              be too small.
            </li>
          </ul>
          <H2>Third parties</H2>
          <P>
            The online service uses the following third-party services, the
            accessibility of which we cannot guarantee.
          </P>
          <ul>
            <li>Suomi.fi identification</li>
            <li>Leaflet map service</li>
          </ul>
          <H2>Alternative ways of accessing the service</H2>
          <P>
            You can get help with using the electronic services at{' '}
            <ExternalLink
              href="https://www.espoo.fi/en/city-espoo/customer-service/service-points-and-espoo-info/service-points"
              text="the City of Espoo’s Service Points"
            />
            . The service advisors at the Service Points help users for whom
            digital services are not accessible.
          </P>
          <H2>Preparation of this accessibility statement</H2>
          <P>
            This statement was drawn up on 12 April 2022. The accessibility of
            the service has been assessed by the development team of the service
            and an external expert assessor. The latest external expert
            assessment was carried out in spring 2024. The accessibility
            statement was last updated on 30 June 2026.
          </P>
          <H2>Give feedback</H2>
          <P>
            If you notice an accessibility issue in the eVaka online service,
            please let us, the administrators, know. You can report an
            accessibility issue or give us feedback using the{' '}
            <ExternalLink
              href="https://easiointi.espoo.fi/eFeedback/en/Feedback/20-S%C3%A4hk%C3%B6iset%20asiointipalvelut"
              text="online form"
            />{' '}
            or by emailing{' '}
            <a href="mailto:evakatuki@espoo.fi">evakatuki@espoo.fi</a>.
            Receiving a reply may take 14 days.
          </P>
          <H2>Enforcement procedure</H2>
          <P>
            If you are not satisfied with the reply you have received from the
            administrators, or if you do not receive a reply within 14 days, you
            can submit a report to Traficom. Traficom’s website explains in
            detail how you can submit a report and how the matter will be
            processed.
          </P>

          <P>
            <strong>Contact information of the supervisory authority:</strong>
            <br />
            Finnish Transport and Communications Agency Traficom
            <br />
            Digital Accessibility Supervision
            <br />
            <a href="mailto:saavutettavuus@traficom.fi">
              saavutettavuus@traficom.fi
            </a>
            <br />
            Switchboard: 029 534 5000
            <br />
            <ExternalLink
              href="https://www.webaccessibility.fi"
              text="www.webaccessibility.fi"
            />
          </P>
        </>
      ),
      components: {
        metadata: {
          organizationName:
            'City of Espoo pre-primary education and early childhood education'
        }
      },
      applications: {
        editor: {
          actions: {
            allowOtherGuardianAccess: (
              <span>
                I understand that the application will also be visible to the
                other guardian. If the other guardian should not be able to see
                this application, please contact the Early Childhood Education
                Service Guidance, whose contact information can be found{' '}
                <a
                  href="https://www.espoo.fi/childcare-and-education/early-childhood-education/service-guidance-and-applying-early-childhood-education#section-38795"
                  target="_blank"
                  rel="noreferrer"
                >
                  here
                </a>
                .
              </span>
            )
          },
          heading: {
            title: {
              DAYCARE:
                'Early childhood education and service voucher application'
            },
            info: {
              CLUB: (
                <>
                  <P>
                    The application period for clubs that start in the autumn is
                    in March. If your child is given a place in a club, you will
                    receive a decision in April or May. The decision will cover
                    one operating period (from August until the end of May). The
                    decision will be sent to the Suomi.fi service.
                  </P>
                  <P>
                    You can also submit a club application outside of the
                    application period and after the clubs’ operating period has
                    started. We will, however, first process all applications
                    that are submitted during the application period. The
                    applications that are submitted outside of the application
                    period will be processed in the order in which they are
                    received. The club application is for one operating period.
                    At the end of the period, the application will be removed
                    from the system.
                  </P>
                  <P>
                    Club activities are free of charge and participation in club
                    activities will not affect the child home care allowance
                    paid by Kela. However, if the child has been granted a place
                    in early childhood education or your family has been granted
                    private daycare allowance, a place in a club cannot be
                    granted to the child
                  </P>
                  <P $fitted={true}>
                    * Information marked with an asterisk is required
                  </P>
                </>
              ),
              DAYCARE: (
                <>
                  <P>
                    You can apply for a place in early childhood education all
                    year round. Submit your application no later than four
                    months before your child needs the place. If your child
                    urgently needs early childhood education due to your work or
                    studies, you must apply for a place no later than two weeks
                    before needing the place.
                  </P>
                  <P>
                    You will receive a written decision on the early childhood
                    education place through the{' '}
                    <a
                      href="https://www.suomi.fi/messages"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi Messages
                    </a>{' '}
                    service.
                  </P>
                  <P>
                    The client fee for municipal early childhood education and
                    the service voucher client charge are calculated as a
                    percentage of your family’s gross income. In addition to
                    your income, the fee depends on your family’s size and the
                    agreed hours of early childhood education.
                  </P>
                  <P>
                    Service voucher day care centres may charge an additional
                    fee.{' '}
                    <a
                      href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/applying-private-early-childhood-education"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Here you can find information about the additional fees.
                    </a>{' '}
                    You must provide information about your family’s gross
                    income no later than two weeks after your child’s early
                    childhood education has started.
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/early-childhood-education-fees"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Here you can find more information about the fees for
                      municipal and outsourced early childhood education and how
                      to submit an income statement.
                    </a>
                  </P>
                  <P>
                    <a
                      href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/fees-service-voucher-day-care-centres"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Here you can find more information about the fees charged
                      at service voucher day care centres and how to submit an
                      income statement.
                    </a>
                  </P>
                  <P $fitted={true}>
                    * Information marked with a star is required
                  </P>
                </>
              ),
              PRESCHOOL: (
                <>
                  <P>
                    Children attend pre-primary education during the year before
                    the start of compulsory education. Pre-primary education is
                    free of charge. Enrolment for pre-primary education for the
                    school year 2027–2028 takes place between 8 and 19 January
                    2027. Finnish and Swedish pre-primary education starts on 11
                    August 2027.
                  </P>
                  <P>
                    The decisions will be sent to the{' '}
                    <a
                      href="https://www.suomi.fi/messages"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi Messages
                    </a>{' '}
                    service.
                  </P>
                  <P $fitted={true}>
                    * Information marked with a star is required
                  </P>
                </>
              )
            }
          },
          serviceNeed: {
            title: 'Need for services',
            startDate: {
              header: {
                DAYCARE: 'Start of early childhood education'
              },
              info: {
                DAYCARE: [
                  'Please note that you have to reserve about 1–2 weeks for familiarisation and orientation at the day care centre. During the familiarisation period, children familiarise themselves with the day care centre together with their guardians before early childhood education officially starts. The day care centre staff will contact you to discuss the familiarisation period and the start of early childhood education. No fee is charged for the duration of the familiarisation period.',
                  'Your desired start date should be the date when your child stays at the day care centre without a guardian for the first time after the familiarisation period. Early childhood education fees will not be charged until the official start date confirmed by the guardian.',
                  <a
                    key="link"
                    href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/accepting-place-and-starting-early-childhood-education"
                    target="_blank"
                    rel="noreferrer"
                  >
                    Read more about the start of early childhood education here.
                  </a>
                ],
                PRESCHOOL: [
                  'Finnish and Swedish pre-primary education starts on 11 August 2027. If your child needs early childhood education at the beginning of August before pre-primary education starts, you can apply for it on this application by selecting I also apply for early childhood education related to pre-primary education.'
                ]
              },
              instructions: {
                DAYCARE: (
                  <>
                    You can postpone your desired start date until the
                    processing of your application starts. If you want to make
                    changes to your start date later, you need to contact early
                    childhood education service guidance (tel. 09 8163 1000).
                  </>
                ),
                PRESCHOOL: (
                  <>
                    You can postpone your desired start date until the
                    processing of your application starts. If you want to make
                    changes to your start date later, you need to contact early
                    childhood education service guidance (tel. 09 8163 1000).
                  </>
                )
              }
            },
            urgent: {
              label:
                'Urgent application (not applicable to transfer applications)',
              attachmentsMessage: {
                text: (
                  <>
                    <P $fitted>
                      If your child needs a place in early childhood education
                      due to your sudden employment or studies, you must apply
                      for a place no later than two weeks before your child
                      needs it. Your application must include documents
                      concerning the employment or student status of both
                      guardians living in the same household. We recommend that
                      you send the documents online, as we will not process your
                      application until we have received the required documents.
                    </P>
                    <P>
                      If you are unable to add attachments to your online
                      application, you can send the documents by post to Early
                      Childhood Education Service Guidance, P.O. Box 3125, 02070
                      City of Espoo.
                    </P>
                  </>
                )
              }
            },
            partTime: {
              true: 'Part-time (max. 5 hours/day and 25 hours/week)',
              false: 'Full-day'
            },
            dailyTime: {
              label: {
                PRESCHOOL:
                  'Need for early childhood education connected to pre-primary education'
              },
              connectedDaycareInfo: (
                <>
                  <P>
                    If necessary, apply for early childhood education connected
                    to pre-primary education for your child (fees apply). Early
                    childhood education is provided in the morning before
                    pre-primary education and in the afternoon after pre-primary
                    education during the opening hours of the pre-primary
                    education unit. (As a rule, pre-primary education is
                    provided from 9:00 to 13:00.)
                  </P>
                  <P>
                    If your child needs early childhood education at the
                    beginning of August before pre-primary education starts,
                    take this into account when choosing your desired start
                    date.
                  </P>
                  <P>
                    You can apply for connected early childhood education from
                    the same unit (municipal or service voucher) from where you
                    apply for pre-primary education.
                  </P>
                  <P>
                    When applying for private pre-primary education units, apply
                    for related early childhood education directly from the unit
                    (with the exception of service voucher units); the units
                    inform customers about the application procedure. If you
                    have applied for related early childhood education from a
                    private unit on the pre-primary education application, the
                    service guidance will change your application to a
                    pre-primary education application only.
                  </P>
                  <P>
                    A separate written decision will be issued on the early
                    childhood education place. The decision will be sent to the{' '}
                    <a
                      href="https://www.suomi.fi/messages"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi Messages
                    </a>{' '}
                    service or by post if you do not use the{' '}
                    <a
                      href="https://www.suomi.fi/messages"
                      target="_blank"
                      rel="noreferrer"
                    >
                      Suomi.fi messages
                    </a>{' '}
                    service.
                  </P>
                </>
              ),
              instructions: {
                DAYCARE:
                  'Indicate the hours of early childhood education usually needed by your child. The hours will be specified in the service agreement when early childhood education starts.'
              },
              usualArrivalAndDeparture: {
                DAYCARE: 'Start and end time of early childhood education'
              }
            },
            shiftCare: {
              label: 'Shift care',
              instructions:
                'Shift care refers to early childhood education that is provided, in addition to daytime early childhood education, in the evenings, at night, at weekends and on holidays at shift day care centres.',
              attachmentsMessage: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      Shift care is intended for children whose both guardians
                      do shift work or mainly study in the evening and/or at
                      weekends. The right to shift care ends if the child no
                      longer needs shift care due to the guardian’s work or
                      studies, in which case the guardian must apply for a new
                      early childhood education place for the child.
                    </P>
                    <P>
                      Your application must include a document issued by your
                      employer concerning your shift work or a document issued
                      by a representative of your educational institution
                      concerning your full-time evening or weekend studies. Both
                      guardians living in the same household must provide the
                      required document.
                    </P>
                    <P>
                      If you are unable to add attachments to your online
                      application, you can send the documents by post to Early
                      Childhood Education Service Guidance, P.O. Box 3125, 02070
                      City of Espoo.
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      Shift care is intended for children whose both guardians
                      do shift work or mainly study in the evening and/or at
                      weekends. The right to shift care ends if the child no
                      longer needs shift care due to their guardian’s work or
                      studies.
                    </P>
                    <P>
                      In shift care, pre-primary education is provided between
                      8:00 and 16:00 for approximately four hours at a time. The
                      exact hours of pre-primary education are planned based on
                      the child’s hours of attendance. We always ensure that
                      children do not have to spend too much time at the day
                      care centre.
                    </P>
                    <P>
                      Your application must include a document issued by your
                      employer concerning your shift work or a document issued
                      by a representative of your educational institution
                      concerning your full-time evening or weekend studies. Both
                      guardians living in the same household must provide the
                      required document.
                    </P>
                    <P>
                      If you are unable to add attachments to your online
                      application, you can send the documents by post to Early
                      Childhood Education Service Guidance, P.O. Box 3125, 02070
                      City of Espoo.
                    </P>
                  </>
                )
              },
              attachmentsSubtitle:
                'Add here both guardians’ documents concerning shift work or evening/weekend studies.'
            },
            assistanceNeed: 'Need for support',
            assistanceNeeded: {
              DAYCARE: 'My child needs support for development or learning',
              PRESCHOOL:
                'Select this option if your child has a support need related to development and/or learning, or a valid decision concerning support in early childhood education. If necessary, the special early childhood education coordinator will contact you.',
              CLUB: 'My child needs support for development or learning'
            },
            assistanceNeedInstructions: {
              DAYCARE: (
                <>
                  <P $fitted>
                    Tick this box if your child has a support need related to
                    development and/or learning, or a valid decision concerning
                    support in early childhood education. If necessary, the
                    special early childhood education coordinator will contact
                    you.
                  </P>
                  <P>
                    Do not fill in this box if your child is only just learning
                    Finnish.
                  </P>
                </>
              ),
              CLUB: (
                <>
                  <P $fitted>
                    Tick this box if your child has a support need related to
                    development and/or learning, or a valid decision concerning
                    support in early childhood education. If necessary, the
                    special early childhood education coordinator will contact
                    you.
                  </P>
                  <P>
                    Do not fill in this box if your child is only just learning
                    Finnish.
                  </P>
                </>
              ),
              PRESCHOOL: null
            },
            assistanceNeedExtraInstructions: {
              PRESCHOOL: (
                <P>
                  Do not fill in this box if your child is only just learning
                  Finnish.
                </P>
              )
            },
            preparatory:
              'The child and the child’s parents, or the child’s only known parent, were born outside Finland. The child needs support in learning Finnish. The child’s current early childhood education provider recommends preparatory instruction. I am applying for a place for the child in preparatory education for basic education. This application does not concern Swedish-language pre-primary education.',
            preparatoryInfo: null,
            preparatoryExtraInstructions: (
              <P>
                Preparatory education for basic education is intended for
                children whose Finnish language skills are limited or still
                developing. For children of pre-primary education age,
                preparatory education is provided only in municipal
                Finnish-language pre-primary education groups.
              </P>
            )
          },
          unitPreference: {
            siblingBasis: {
              title: 'Application based on the sibling principle',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      The sibling principle applies to an early childhood
                      education unit in which the child’s sibling has a place
                      when the child’s early childhood education starts.
                    </P>
                    <P>
                      All children living at the same address are considered
                      siblings. Our aim is to place siblings in the same early
                      childhood education unit if the family so wishes. If you
                      are applying for places for siblings who do not yet attend
                      early childhood education, enter this information in the
                      additional information field.
                    </P>
                    <P>
                      Only add this information if you are using the sibling
                      principle. Also, select the sibling’s unit as your first
                      choice from the menu below
                    </P>
                  </>
                ),
                PRESCHOOL: (
                  <>
                    <P>
                      A child enrolling for pre-primary education has a
                      sibling-basis right to a
                    </P>
                    <ol type="a">
                      <li>
                        early childhood education in their own service area,
                        where they have a sibling who has, at the moment of
                        making the decision and in the coming pre-primary
                        education year, a place at the pre-primary education
                        unit
                      </li>
                      <li>
                        local school determined by the city, which will be
                        attended by their sibling in the coming school year.
                      </li>
                    </ol>
                    <P>
                      Select whether you wish to use the sibling principle based
                      on section a or b if they both apply to your child.
                    </P>
                    <P>
                      Only add this information if you are using the sibling
                      principle. Also, select the sibling’s unit as your first
                      choice from the menu below.
                    </P>
                  </>
                )
              },
              checkbox: {
                PRESCHOOL:
                  'I am primarily applying for a place in the same unit in which the child’s sibling is.'
              }
            },
            units: {
              serviceVoucherLink:
                'https://www.espoo.fi/en/childcare-and-education/early-childhood-education/applying-private-early-childhood-education#section-55369',
              info: {
                DAYCARE: (
                  <>
                    <P $fitted>
                      You can apply for a place in 1–3 units in order of
                      preference. We cannot guarantee a place in the desired
                      unit, but your chances increase if you select several
                      options.{' '}
                    </P>
                    <P>
                      Apply for a service voucher by selecting the service
                      voucher unit to which you want to apply. When applying to
                      a service voucher unit, the unit’s director will also be
                      informed of your application.
                    </P>
                    <P>
                      You can see the locations of all early childhood education
                      units by clicking on ‘Units on the map’.
                    </P>
                  </>
                )
              },
              mapLink: 'Units on the map',
              select: {
                label: (maxUnits: number) =>
                  maxUnits === 1 ? 'Search for a unit' : 'Search for units'
              },
              preferences: {
                info: (maxUnits: number) =>
                  maxUnits === 1
                    ? 'Select a unit'
                    : `Select 1–${maxUnits} units in order of preference. You can change the order with the arrows.`
              }
            }
          },
          contactInfo: {
            familyInfo: (
              <P>
                Your application must include all adults and children living in
                the same household.
              </P>
            ),
            info: (
              <P>
                Personal information is retrieved from the Population
                Information System and cannot be changed on this application. If
                your personal information is incorrect, please update the
                information on the{' '}
                <a
                  href="https://dvv.fi/en/individuals"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  website of the Digital and Population Data Services Agency
                </a>
                . If your address is about to change, you can add the new
                address in a separate field on the application. Add a new
                address for both the child and guardian. Your address will not
                be considered official until it has been updated in the
                Population Information System. We send decisions on early
                childhood and pre-primary education places automatically to the
                child’s other guardian who lives at a different address based on
                the Population Information System.
              </P>
            ),
            hasFutureAddress:
              'The address registered in the Population Information System has changed or is about to change',
            futureAddressInfo:
              'We use the address retrieved from the Population Information System as your official address. Your address in the Population Information System will change after you have submitted a notification of change of address through Posti or the Digital and Population Data Services Agency.',
            emailInfoText:
              'Your email address is used for notifying you about new messages sent to you through eVaka, the online system for early childhood education. The pre-filled email address has been retrieved from the eVaka customer records. If you change your email address, the information will be updated once the application is sent.',
            secondGuardianInfoTitle: 'Other guardian’s information',
            secondGuardianNotFound:
              'According to the information obtained from the Population Information System, your child does not have another guardian.',
            otherChildrenTitle:
              'Under 18-year-old children living in the same household',
            otherChildrenInfo:
              'Under 18-year-old children living in the same household affect the early childhood education fee.',
            areExtraChildren:
              'Other under 18-year-old children live in the same household (e.g. spouse’s/partner’s children)'
          },
          additionalDetails: {
            dietLabel: 'Special dietary needs',
            dietInfo:
              'Some special diets require a separate medical certificate, which you must deliver to the early childhood education unit. Exceptions include a low-lactose and lactose-free diet, a diet based on religious beliefs and a vegetarian diet (lacto-ovo).'
          },
          verification: {
            serviceNeed: {
              dailyTime: {
                shiftCare: 'Shift care',
                withShiftCare: 'Need for shift care',
                withoutShiftCare: 'No need for shift care'
              },
              assistanceNeed: {
                assistanceNeed: 'Support for development or learning'
              }
            }
          }
        },
        creation: {
          transferApplicationInfo: {
            DAYCARE:
              'Your child already has a place in the City of Espoo’s early childhood education. Use this application to apply for a transfer to another early childhood education unit.'
          },
          applicationInfo: (
            <P>
              You can make changes to your application until its processing
              starts. After this, you can make changes to your application by
              contacting early childhood education service counselling (tel. 09
              816 31000). If you wish to cancel an application you have
              submitted, please send an email to early childhood education
              service counselling (
              <a href="mailto:vaka.palveluohjaus@espoo.fi">
                vaka.palveluohjaus@espoo.fi
              </a>
              ).
            </P>
          ),
          daycare4monthWarning: (
            <>
              The processing time for a new application is 4 months.
              <br />
              <br />
              Transfer applications have no defined processing time; decisions
              are made when applicant and place availability allow.
            </>
          )
        }
      },
      income: {
        description: (
          <>
            <p>
              On this page, you can submit statements on your and your
              children&apos;s earnings that affect the early childhood education
              fee. You can also view, edit, or delete income statements that you
              have submitted until the authority has processed the information.
              After the form has been processed, you can update your income
              information by submitting a new form.
            </p>
            <p>
              The client fees for municipal early childhood education are
              determined as a percentage of the family’s gross income. The fees
              vary according to family size, income and time in early childhood
              education. Check the table in the customer bulletin (found{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/early-childhood-education-fees"
              >
                here
              </a>
              ) to see if you need to submit an income statement or if your
              family belongs to the category of the highest early childhood
              education fee.
            </p>
            <p>
              More information on the fees:{' '}
              <a href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/early-childhood-education-fees">
                Early childhood education fees
              </a>
            </p>
            <strong>Important</strong>
            <ul>
              <li>
                The fee is determined based on the income of all adults living
                at the same address. You and your possible spouse living at the
                same address must both declare your income separately.
              </li>
            </ul>
          </>
        ),
        formDescription: (
          <>
            <P>
              The income statement and its attachments must be submitted within
              two weeks of the beginning of early childhood education. In case
              of incomplete income information, the fee may be set at the
              highest fee. Incorrect income information will not be corrected
              retroactively after the deadline for requesting administrative
              review.
            </P>
            <P>
              The client fee is charged from the first day of early education in
              accordance with the decision.
            </P>
            <P>
              The client must immediately inform the client fee unit of changes
              in income and family size. If necessary, the authority is also
              entitled to collect early childhood education fees
              retrospectively.
            </P>
            <P>
              <strong>To be noted:</strong>
            </P>
            <Gap $size="xs" />
            <UnorderedList>
              <li>
                The fee can be reviewed during the operating year if there are
                changes in the family&apos;s situation, income, or the
                child&apos;s service needs. The fee can also be changed in
                accordance with changes in legislation or decisions made by the
                city council.
              </li>
              <li>
                If there are significant changes (+/-10%) in the family&apos;s
                income, a new income statement must be made immediately.
              </li>
            </UnorderedList>
            <P>
              See current income thresholds{' '}
              <a
                target="_blank"
                rel="noreferrer"
                href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/early-childhood-education-fees"
              >
                here
              </a>
              .
            </P>
            <P>* The information denoted with an asterisk is mandatory.</P>
          </>
        ),
        assure: (
          <MultiLineCheckboxLabel>
            <span>
              I confirm that the information I have provided is accurate, and I
              have reviewed the customer fee information:
            </span>
            <a
              href="https://www.espoo.fi/en/childcare-and-education/early-childhood-education/early-childhood-education-fees#section-59617"
              target="_blank"
              rel="noreferrer"
            >
              Early education fees | City of Espoo
            </a>
          </MultiLineCheckboxLabel>
        ),
        incomeType: {
          grossIncome: 'Determination of the client fee by income'
        },
        grossIncome: {
          title: 'Filling in income data',
          estimate: 'Estimate of my gross salary (before taxes)'
        }
      }
    }
  },
  cityLogo: {
    src: EspooLogo,
    alt: 'Espoo Logo'
  },
  routeLinkRootUrl: 'https://reittiopas.hsl.fi/reitti/',
  mapConfig,
  featureFlags,
  getMaxPreferredUnits() {
    return 3
  }
}

export default customizations
