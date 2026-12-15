// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

private val logger = KotlinLogging.logger {}

@Profile("enable_mock_mutpa_api")
@RestController
@RequestMapping("/mock-integration/mutpa/api")
class MockMutpaService {

    @GetMapping("/v1/kirjausavain/{date}")
    fun getApiKey(@PathVariable date: String?): ByteArray {
        logger.info { "Mock muutosrajapinta GET /kirjausavain/$date called" }
        return "{\"viimeisinKirjausavain\":100000021}".toByteArray()
    }

    @PostMapping("/v1/muutokset")
    fun getModifications(@RequestBody body: MutpaModificationsRequest): ByteArray {
        logger.info { "Mock muutosrajapinta POST /muutokset called, body: $body" }

        if (body.hetulista.contains("fail-on-token-${body.viimeisinKirjausavain}")) {
            throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR)
        }

        val nextToken = body.viimeisinKirjausavain + 1
        return """
            {
              "viimeisinKirjausavain": $nextToken,
              "muutokset": [${getModifications(body.hetulista)}],
              "ajanTasalla": ${nextToken > 0}
            }
        """
            .toByteArray()
    }

    @PostMapping("/v1/perustiedot")
    fun getBasicInfo(@RequestBody body: MutpaBasicInfoRequest): ResponseEntity<ByteArray> {
        logger.info { "Mock muutosrajapinta POST /perustiedot called, ${body.hetulista.size} SSNs" }
        if (body.hetulista.contains(RATE_LIMITED_SSN)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).build()
        }
        val rows =
            body.hetulista.sorted().mapNotNull { ssn ->
                basicInfo[ssn]?.let { groups ->
                    """{"henkilotunnus": "$ssn", "tietoryhmat": [${groups.filter { it.first in body.tietoryhmat }.joinToString(",") { it.second }}]}"""
                }
            }
        return ResponseEntity.ok(
            """{"perustiedot": [${rows.joinToString(",")}], "ajanTasalla": true}""".toByteArray(),
        )
    }

    companion object {
        /** The basic info query of this SSN fails with HTTP 429 */
        const val RATE_LIMITED_SSN = "150385-9013"
    }
}

/** Info groups of each SSN, as pairs of the group name and the group JSON */
private val basicInfo: Map<String, List<Pair<String, String>>> =
    mapOf(
        "010192-912L" to
            listOf(
                "HENKILOTUNNUS_KORJAUS" to
                    """{"tietoryhma": "HENKILOTUNNUS_KORJAUS", "aktiivinenHenkilotunnus": "010192-921W", "edellisetHenkilotunnukset": ["010192-912L"]}""",
            ),
        "010192-921W" to
            listOf(
                "HENKILOTUNNUS_KORJAUS" to
                    """{"tietoryhma": "HENKILOTUNNUS_KORJAUS", "aktiivinenHenkilotunnus": "010192-921W", "edellisetHenkilotunnukset": []}""",
                "HENKILON_NIMI" to
                    """{"tietoryhma": "HENKILON_NIMI", "etunimi": "Hanna", "sukunimi": "Kolehmainen", "etunimiUTF8": "Hanna", "sukunimiUTF8": "Kolehmainen"}""",
                "VAKINAINEN_KOTIMAINEN_OSOITE" to
                    """{"tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE", "katunimi": {"fi": "Mikkolantie", "sv": "Mickelsvägen"}, "katunumero": "30", "huoneistokirjain": "F", "huoneistonumero": "028", "postinumero": "00640", "postitoimipaikka": {"fi": "HELSINKI", "sv": "HELSINGFORS"}, "alkupv": {"arvo": "1992-01-01", "tarkkuus": "PAIVA"}}""",
                "KOTIKUNTA" to
                    """{"tietoryhma": "KOTIKUNTA", "kuntakoodi": "091", "kuntaanMuuttopv": {"arvo": "1992-01-01", "tarkkuus": "PAIVA"}}""",
                "HUOLLETTAVA_SUPPEA" to
                    """{"tietoryhma": "HUOLLETTAVA_SUPPEA", "huollettava": {"henkilotunnus": "120514A9501"}, "huoltajanLaji": "LAKISAATEINEN_HUOLTAJA", "huoltajanRooli": "ISA", "huoltosuhteenAlkupv": {"arvo": "2014-05-12", "tarkkuus": "PAIVA"}, "huoltosuhteenLoppupv": {"arvo": "2032-05-12", "tarkkuus": "PAIVA"}, "oikeudet": []}""",
            ),
    )

fun getModifications(ssns: List<String>): String {
    return ssns
        .mapNotNull { ssn -> if (modifications.containsKey(ssn)) modifications[ssn] else null }
        .joinToString(",")
}

val modifications =
    mapOf(
        "nimenmuutos" to
            """
{
  "henkilotunnus": "010579-9999",
  "tietoryhmat": [
    {
      "tietoryhma": "HENKILON_NIMI",
      "muutosattribuutti": "MUUTETTU",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      },
      "etunimi": "Etunimi5_muutos",
      "sukunimi": "Sukunimi5",
      "etunimiUTF8": "Etunimi5_muutos",
      "sukunimiUTF8": "Sukunimi5"
    },
    {
      "tietoryhma": "NIMENMUUTOS",
      "muutosattribuutti": "LISATTY",
      "nimilaji": "NYKYINEN_ETUNIMI",
      "nimi": "Etunimi5_muutos",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      }
    },
    {
      "tietoryhma": "NIMENMUUTOS",
      "muutosattribuutti": "MUUTETTU",
      "nimilaji": "EDELLINEN_ETUNIMI",
      "nimi": "Etunimi5",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      },
      "loppupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      }
    },
    {
      "tietoryhma": "NIMENMUUTOS_LAAJA",
      "muutosattribuutti": "LISATTY",
      "nimilaji": "NYKYINEN_ETUNIMI",
      "nimi": "Etunimi5_muutos",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      }
    },
    {
      "tietoryhma": "NIMENMUUTOS_LAAJA",
      "muutosattribuutti": "MUUTETTU",
      "nimilaji": "EDELLINEN_ETUNIMI",
      "nimi": "Etunimi5",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      },
      "loppupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      }
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "010179-9992" to
            """
{
  "henkilotunnus": "010179-9992",
  "tietoryhmat": [
    {
      "tietoryhma": "HENKILON_NIMI",
      "muutosattribuutti": "MUUTETTU",
      "alkupv": {
        "arvo": "2019-09-25",
        "tarkkuus": "PAIVA"
      },
      "etunimi": "Uusinimi",
      "sukunimi": "Urkki",
      "etunimiUTF8": "Uusinimi",
      "sukunimiUTF8": "Urkki"
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "020180-999Y" to
            """
{
  "henkilotunnus": "020180-999Y",
  "tietoryhmat": [
    {
      "tietoryhma": "TURVAKIELTO",
      "muutosattribuutti": "LISATTY",
      "turvakieltoAktiivinen": true
    },
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE",
      "turvakiellonAlaisetKentat": [
        "katunimi",
        "katunumero",
        "huoneistokirjain",
        "huoneistonumero",
        "jakokirjain",
        "postinumero",
        "postitoimipaikka",
        "rakennustunnus",
        "osoitenumero"
      ],
      "muutosattribuutti": "MUUTETTU"
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "020180-998X" to
            """
{
  "henkilotunnus": "020180-998X",
  "tietoryhmat": [
    {
      "tietoryhma": "TURVAKIELTO",
      "muutosattribuutti": "LISATTY",
      "turvakieltoAktiivinen": true
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "030180-999L" to
            """
{
  "henkilotunnus": "030180-999L",
  "tietoryhmat": [
    {
      "tietoryhma": "TURVAKIELTO",
      "muutosattribuutti": "MUUTETTU",
      "turvaLoppuPv": {
        "arvo": "2030-01-01",
        "tarkkuus": "PAIVA"
      },
      "turvakieltoAktiivinen": false
    },
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE",
      "katunimi": {
        "fi": "Vanhakatu",
        "sv": "Gamlagatan"
      },
      "katunumero": "10h5",
      "huoneistonumero": "003",
      "postinumero": "02230",
      "postitoimipaikka": {
        "fi": "Espoo",
        "sv": "Esbo"
      },
      "rakennustunnus": "1234567890",
      "osoitenumero": 1,
      "alkupv": {
        "arvo": "1986-06-02",
        "tarkkuus": "PAIVA"
      },
      "loppupv": {
        "arvo": "2999-02-28",
        "tarkkuus": "PAIVA"
      },
      "muutosattribuutti": "MUUTETTU"
    },
    {
      "tietoryhma": "KOTIKUNTA",
      "kuntakoodi": "049",
      "kuntaanMuuttopv": {
        "arvo": "1986-06-02",
        "tarkkuus": "PAIVA"
      },
      "kuntaanMuuttoPv": {
        "arvo": "1986-06-02",
        "tarkkuus": "PAIVA"
      },
      "muutosattribuutti": "LISATIETO"
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "010180-999A" to
            """
{
  "henkilotunnus": "010180-999A",
  "tietoryhmat": [
    {
      "tietoryhma": "KUOLINPAIVA",
      "muutosattribuutti": "LISATTY",
      "kuollut": true,
      "kuolinpv": {
        "arvo": "2019-07-30",
        "tarkkuus": "PAIVA"
      }
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "yksinhuoltaja-muutos" to
            """
{
  "henkilotunnus": "010579-9999",
  "tietoryhmat": [
    {
      "tietoryhma": "HUOLLETTAVA_SUPPEA",
      "huollettava": {
        "henkilotunnus": "010118-999A",
        "etunimet": "Etu",
        "sukunimi": "Suku"
      },
      "huoltajanLaji": "MAARATTY_HUOLTAJA",
      "huoltajanRooli": "AITI",
      "huoltosuhteenAlkupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "huoltosuhteenLoppupv": {
        "arvo": "2036-11-16",
        "tarkkuus": "PAIVA"
      },
      "asuminen": "AIDIN_LUONA",
      "asumisenAlkupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "asumisenLoppupv": {
        "arvo": "2036-11-16",
        "tarkkuus": "PAIVA"
      },
      "oikeudet": [],
      "muutosattribuutti": "LISATTY",
      "lisatytOikeudet": [],
      "poistetutOikeudet": [],
      "muutetutOikeudet": []
    },
    {
      "tietoryhma": "HUOLLETTAVA_SUPPEA",
      "huollettava": {
        "henkilotunnus": "010118-999A",
        "etunimet": "Etu",
        "sukunimi": "Suku"
      },
      "huoltajanLaji": "LAKISAATEINEN_HUOLTAJA",
      "huoltajanRooli": "AITI",
      "huoltosuhteenAlkupv": {
        "arvo": "2018-11-16",
        "tarkkuus": "PAIVA"
      },
      "huoltosuhteenLoppupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "asuminen": "AIDIN_LUONA",
      "asumisenAlkupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "asumisenLoppupv": {
        "arvo": "2036-11-16",
        "tarkkuus": "PAIVA"
      },
      "oikeudet": [],
      "muutosattribuutti": "MUUTETTU",
      "lisatytOikeudet": [],
      "poistetutOikeudet": [],
      "muutetutOikeudet": []
    }
  ],
  "muutospv": "2020-10-01T04:38:04.394Z"
}
    """,
        "huoltaja" to
            """
{
  "henkilotunnus": "010118-9999",
  "tietoryhmat": [
    {
      "tietoryhma": "HUOLTAJA_SUPPEA",
      "huoltaja": {
        "henkilotunnus": "010579-9999",
        "etunimet": "Etu",
        "sukunimi": "Suku"
      },
      "huoltajanLaji": "MAARATTY_HUOLTAJA",
      "huoltajanRooli": "AITI",
      "huoltosuhteenAlkupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "huoltosuhteenLoppupv": {
        "arvo": "2036-11-16",
        "tarkkuus": "PAIVA"
      },
      "asuminen": "AIDIN_LUONA",
      "asumisenAlkupv": {
        "arvo": "2020-09-08",
        "tarkkuus": "PAIVA"
      },
      "asumisenLoppupv": {
        "arvo": "2036-11-16",
        "tarkkuus": "PAIVA"
      },
      "oikeudet": [],
      "muutosattribuutti": "LISATTY",
      "lisatytOikeudet": [],
      "poistetutOikeudet": [],
      "muutetutOikeudet": []
    }
  ],
  "muutospv": "2020-10-01T04:38:04.394Z"
}            
    """,
        "010181-999K" to
            """
{
      "henkilotunnus": "010181-999K",
      "tietoryhmat": [
        {
          "tietoryhma": "HENKILOTUNNUS_KORJAUS",
          "voimassaolo": "AKTIIVI",
          "muutosattribuutti": "LISATTY",
          "muutettuHenkilotunnus": "010281-999C",
          "aktiivinenHenkilotunnus": "010281-999C",
          "edellisetHenkilotunnukset": [
            "010181-999K"
          ]
        },
        {
          "tietoryhma": "HENKILOTUNNUS_KORJAUS",
          "voimassaolo": "PASSIIVI",
          "muutosattribuutti": "MUUTETTU",
          "muutettuHenkilotunnus": "010118-9999",
          "aktiivinenHenkilotunnus": "010281-999C",
          "edellisetHenkilotunnukset": [
            "010118-9999"
          ]
        }
      ],
      "muutospv": "2019-09-24T21:00:00.000Z"
    }
    """,
        "020182-998E" to
            """
{
  "henkilotunnus": "020182-998E",
  "tietoryhmat": [
    {
      "tietoryhma": "HENKILOTUNNUS_KORJAUS",
      "voimassaolo": "AKTIIVI",
      "muutosattribuutti": "LISATTY",
      "muutettuHenkilotunnus": "030182-9983",
      "aktiivinenHenkilotunnus": "030182-9983",
      "edellisetHenkilotunnukset": [
        "020182-998E"
      ]
    },
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE",
      "muutosattribuutti": "LISATTY",
      "alkupv": {
        "arvo": "2020-10-01",
        "tarkkuus": "PAIVA"
      }
    }
  ],
  "muutospv": "2019-09-24T21:00:00.000Z"
}
    """,
        "040180-9998" to
            """
{
  "henkilotunnus": "040180-9998",
  "tietoryhmat": [
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE",
      "muutosattribuutti": "LISATTY",
      "alkupv": {
        "arvo": "2020-10-01",
        "tarkkuus": "PAIVA"
      },
      "rakennustunnus": "1234567890",
      "katunumero": "17",
      "osoitenumero": 1,
      "huoneistokirjain": "A",
      "huoneistonumero": "002",
      "postinumero": "02940",
      "katunimi": {
        "fi": "Uusitie",
        "sv": "Nyvägen"
      },
      "postitoimipaikka": {
        "fi": "ESPOO",
        "sv": "ESBO"
      }
    },
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_OSOITE",
      "muutosattribuutti": "MUUTETTU",
      "alkupv": {
        "arvo": "2018-03-01",
        "tarkkuus": "PAIVA"
      },
      "loppupv": {
        "arvo": "2020-09-30",
        "tarkkuus": "PAIVA"
      },
      "rakennustunnus": "1234567880",
      "katunumero": "2",
      "osoitenumero": 1,
      "huoneistokirjain": "A",
      "huoneistonumero": "031",
      "postinumero": "02600",
      "katunimi": {
        "fi": "Samatie",
        "sv": "Sammavägen"
      },
      "postitoimipaikka": {
        "fi": "ESPOO",
        "sv": "ESBO"
      }
    },
    {
      "tietoryhma": "VAKINAINEN_KOTIMAINEN_ASUINPAIKKATUNNUS",
      "muutosattribuutti": "LISATTY",
      "rakennustunnus": "123456789V",
      "osoitenumero": 1,
      "huoneistonumero": "033",
      "huoneistokirjain": "B",
      "kuntakoodi": "049",
      "alkupv": {
        "arvo": "2020-10-12",
        "tarkkuus": "PAIVA"
      },
      "asuinpaikantunnus": "123456789V1B033 "
    }    
  ],
  "muutospv": "2020-10-01T04:38:04.394Z"
}
    """,
        "050180-999W" to
            """
{
  "henkilotunnus": "050180-999W",
  "tietoryhmat": [
    {
      "tietoryhma": "HUOLLETTAVA_SUPPEA",
      "huollettava": {
        "henkilotunnus": "050118A999W"
      },
      "huoltajanLaji": "LAKISAATEINEN_HUOLTAJA",
      "huoltajanRooli": "AITI",
      "huoltosuhteenAlkupv": {
        "arvo": "2020-10-01",
        "tarkkuus": "PAIVA"
      },
      "huoltosuhteenLoppupv": {
        "arvo": "2038-10-01",
        "tarkkuus": "PAIVA"
      },
      "oikeudet": [],
      "muutosattribuutti": "LISATTY",
      "lisatytOikeudet": [],
      "poistetutOikeudet": [],
      "muutetutOikeudet": []
    }
  ],
  "muutospv": "2020-09-30T22:01:04.568Z"
}            
    """,
        "060118A999J" to
            """
{
  "henkilotunnus": "060118A999J",
  "tietoryhmat": [
    {
      "tietoryhma": "HUOLTAJA_SUPPEA",
      "huoltaja": {
        "henkilotunnus": "060180-999J"
      },
      "huoltajanLaji": "LAKISAATEINEN_HUOLTAJA",
      "huoltajanRooli": "AITI",
      "huoltosuhteenAlkupv": {
        "arvo": "2020-10-01",
        "tarkkuus": "PAIVA"
      },
      "huoltosuhteenLoppupv": {
        "arvo": "2038-10-01",
        "tarkkuus": "PAIVA"
      },
      "oikeudet": [],
      "muutosattribuutti": "LISATTY",
      "lisatytOikeudet": [],
      "poistetutOikeudet": [],
      "muutetutOikeudet": []
    }
  ],
  "muutospv": "2020-09-30T22:01:04.568Z"
}            
    """,
        "tuntematon_muutos" to
            """
{
  "henkilotunnus": "140921A999X",
  "tietoryhmat": [
    {
      "tietoryhma": "JOKU_MUU",
      "muutosattribuutti": "LISATTY"
    }
  ],
  "muutospv": "2021-09-14T12:01:04.568Z"
}            
    """,
        "010170-123F" to
            """
{
  "henkilotunnus": "010170-123F",
  "tietoryhmat": [
    {
      "tietoryhma": "LAPSI_SUPPEA",
      "muutosattribuutti": "LISATTY",
      "lapsi": {
        "henkilotunnus": "010120A123K",
        "sukupuoli": "PUUTTUU",
        "kansalaisuuskoodi": "247"
      },
      "isaAiti": "ISA",
      "lapsiVanhempiSuhdePaattynyt": false
    }
  ],
  "muutospv": "2021-09-14T12:01:04.568Z"
}
    """,
        "rikkinainen_tietue" to
            """
{
  "henkilotunnus": "rikkinainen_tietue",
  "bogus": [],
  "bogus": "2021-09-14T12:01:04.568Z"
}
    """,
    )
