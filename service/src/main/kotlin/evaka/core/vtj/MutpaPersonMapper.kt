// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj

import evaka.core.identity.Ssn
import evaka.core.shared.domain.DateRange
import evaka.core.vtj.mutpa.Aidinkieli
import evaka.core.vtj.mutpa.HenkilonNimi
import evaka.core.vtj.mutpa.HenkilotunnusKorjaus
import evaka.core.vtj.mutpa.HuollettavaSuppea
import evaka.core.vtj.mutpa.HuoltajaSuppea
import evaka.core.vtj.mutpa.Huoltosuhde
import evaka.core.vtj.mutpa.Kotikunta
import evaka.core.vtj.mutpa.KotimainenOsoite
import evaka.core.vtj.mutpa.KotimainenPostiosoite
import evaka.core.vtj.mutpa.Kuolinpaiva
import evaka.core.vtj.mutpa.MutpaBasicInfo
import evaka.core.vtj.mutpa.MutpaDate
import evaka.core.vtj.mutpa.Tietoryhma
import evaka.core.vtj.mutpa.Turvakielto
import evaka.core.vtj.mutpa.VakinainenKotimainenAsuinpaikkatunnus
import java.time.LocalDate
import org.springframework.core.io.ClassPathResource

const val VAKINAINEN_KOTIMAINEN_OSOITE = "VAKINAINEN_KOTIMAINEN_OSOITE"
const val TILAPAINEN_KOTIMAINEN_OSOITE = "TILAPAINEN_KOTIMAINEN_OSOITE"
const val KOTIMAINEN_POSTIOSOITE = "KOTIMAINEN_POSTIOSOITE"

/** The info groups of a person in the DVV product VAKA, without the guardianships */
val mutpaPersonInfoGroups =
    listOf(
        "HENKILOTUNNUS_KORJAUS",
        "HENKILON_NIMI",
        "AIDINKIELI",
        "KUOLINPAIVA",
        "TURVAKIELTO",
        VAKINAINEN_KOTIMAINEN_OSOITE,
        TILAPAINEN_KOTIMAINEN_OSOITE,
        KOTIMAINEN_POSTIOSOITE,
        "KOTIKUNTA",
        "VAKINAINEN_KOTIMAINEN_ASUINPAIKKATUNNUS",
    )

const val HUOLTAJA_SUPPEA = "HUOLTAJA_SUPPEA"
const val HUOLLETTAVA_SUPPEA = "HUOLLETTAVA_SUPPEA"

/** eVaka treats only these guardian types as guardians */
val mutpaGuardianTypes = setOf("LAKISAATEINEN_HUOLTAJA", "MAARATTY_HUOLTAJA")

/**
 * The active SSN of a basic info row that muutosrajapinta returns for a corrected SSN. Such a row
 * has only the SSN correction, so the data must be fetched again with the active SSN.
 */
fun MutpaBasicInfo.correctedToSsn(): Ssn? =
    tietoryhmat
        .filterIsInstance<HenkilotunnusKorjaus>()
        .firstNotNullOfOrNull { it.aktiivinenHenkilotunnus }
        ?.takeIf { it != henkilotunnus }
        ?.let(Ssn::parse)

fun mapMutpaPerson(ssn: Ssn, groups: List<Tietoryhma>, today: LocalDate): VtjPerson {
    val name = groups.filterIsInstance<HenkilonNimi>().firstOrNull()
    val restriction = groups.filterIsInstance<Turvakielto>().firstOrNull()
    val restricted = restriction?.turvakieltoAktiivinen == true
    val domesticAddresses =
        groups.filterIsInstance<KotimainenOsoite>().filter { it.turvakiellonAlaisetKentat == null }
    // Muutosrajapinta does not censor the home municipality of a person with restricted
    // details, so eVaka leaves it out itself, like MutpaModificationsService.handleRestrictedInfo
    val municipalityCode =
        groups
            .filterIsInstance<Kotikunta>()
            .firstNotNullOfOrNull { it.kuntakoodi }
            .takeUnless { restricted }
    return VtjPerson(
        firstNames = name?.etunimi ?: "",
        lastName = name?.sukunimi ?: "",
        ssn = ssn,
        residentialAddress =
            domesticAddresses
                .firstOrNull {
                    it.tietoryhma == VAKINAINEN_KOTIMAINEN_OSOITE &&
                        isValidOn(it.alkupv, it.loppupv, today)
                }
                ?.toPersonAddress(),
        mailingAddressPeriods =
            groups
                .filterIsInstance<KotimainenPostiosoite>()
                .mapNotNull(KotimainenPostiosoite::toMailingAddressPeriod) +
                domesticAddresses
                    .filter { it.tietoryhma == TILAPAINEN_KOTIMAINEN_OSOITE }
                    .mapNotNull(KotimainenOsoite::toTemporaryAddressPeriod),
        nativeLanguage =
            groups
                .filterIsInstance<Aidinkieli>()
                .firstOrNull { isValidOn(it.alkupv, it.loppupv, today) }
                ?.kielikoodi
                ?.let { NativeLanguage(code = it) },
        restrictedDetails =
            RestrictedDetails(
                enabled = restricted,
                endDate = restriction?.turvaLoppuPv?.asLocalDate()?.takeIf { restricted },
            ),
        dateOfDeath =
            groups
                .filterIsInstance<Kuolinpaiva>()
                .firstOrNull { it.kuollut }
                ?.kuolinpv
                ?.asLocalDate(),
        residenceCode =
            groups
                .filterIsInstance<VakinainenKotimainenAsuinpaikkatunnus>()
                .firstOrNull {
                    it.turvakiellonAlaisetKentat == null && isValidOn(it.alkupv, it.loppupv, today)
                }
                ?.asuinpaikantunnus,
        municipalityOfResidence = municipalityCode?.let(::municipalityByCode)?.fi,
        municipalityOfResidenceCode = municipalityCode,
    )
}

fun mapMutpaGuardians(groups: List<Tietoryhma>, today: LocalDate): List<Ssn> =
    groups.filterIsInstance<HuoltajaSuppea>().guardianshipSsns(today)

fun mapMutpaDependants(groups: List<Tietoryhma>, today: LocalDate): List<Ssn> =
    groups.filterIsInstance<HuollettavaSuppea>().guardianshipSsns(today)

private fun List<Huoltosuhde>.guardianshipSsns(today: LocalDate): List<Ssn> = filter {
    it.huoltajanLaji in mutpaGuardianTypes &&
        isValidOn(it.huoltosuhteenAlkupv, it.huoltosuhteenLoppupv, today)
}
    .mapNotNull { it.relative.henkilotunnus?.let(Ssn::parse) }
    .distinct()

fun isValidOn(start: MutpaDate?, end: MutpaDate?, date: LocalDate): Boolean =
    (start?.asLocalDate()?.let { it <= date } ?: true) &&
        (end?.asLocalDate()?.let { it >= date } ?: true)

/**
 * The street address in the format of VTJkysely (SOAP). Examples with the [apartmentMarker] `as`:
 *
 * | katunumero | huoneistokirjain | huoneistonumero | jakokirjain | Result                  |
 * |------------|------------------|-----------------|-------------|-------------------------|
 * | 32         | B                | 018             |             | Lauttasaarentie 32 B 18 |
 * | 1          |                  | 004             |             | Kiisajärvi 1 as 4       |
 * | 1          |                  | 106             | t           | Norrbölevägen 1 as 106t |
 * | 9          | A                | 000             | a           | Kauppakatu 9 Aa         |
 * | 9          |                  | 000             |             | Kauppakatu 9            |
 */
private fun KotimainenOsoite.streetAddress(streetName: String?, apartmentMarker: String): String? {
    if (streetName.isNullOrBlank()) return null
    val apartmentNumber = huoneistonumero?.trimStart('0').orEmpty()
    val stair = huoneistokirjain.orEmpty()
    val division = jakokirjain.orEmpty()
    val apartment =
        if (apartmentNumber.isEmpty()) listOf(stair + division)
        else listOf(stair.ifBlank { apartmentMarker }, apartmentNumber + division)
    return (listOf(streetName, katunumero) + apartment)
        .filterNot { it.isNullOrBlank() }
        .joinToString(" ")
}

fun KotimainenOsoite.toPersonAddress(): PersonAddress? =
    PersonAddress(
            streetAddress = streetAddress(katunimi?.fi ?: katunimi?.sv, apartmentMarker = "as"),
            postalCode = postinumero,
            postOffice = postitoimipaikka?.fi ?: postitoimipaikka?.sv,
            streetAddressSe = streetAddress(katunimi?.sv, apartmentMarker = "bst"),
            postOfficeSe = postitoimipaikka?.sv,
        )
        .takeUnless { it.isBlank() }

fun KotimainenOsoite.toTemporaryAddressPeriod(): MailingAddressPeriod? {
    val validDuring = validity(alkupv, loppupv) ?: return null
    val address = toPersonAddress() ?: return null
    return MailingAddressPeriod(AddressPeriodType.TEMPORARY, validDuring, address)
}

fun KotimainenPostiosoite.toMailingAddressPeriod(): MailingAddressPeriod? {
    if (tietoryhma != KOTIMAINEN_POSTIOSOITE || turvakiellonAlaisetKentat != null) return null
    val validDuring = validity(alkupv, loppupv) ?: return null
    val address =
        PersonAddress(
                streetAddress = postiosoite?.fi ?: postiosoite?.sv,
                postalCode = postinumero,
                postOffice = postitoimipaikka?.fi ?: postitoimipaikka?.sv,
                streetAddressSe = postiosoite?.sv,
                postOfficeSe = postitoimipaikka?.sv,
            )
            .takeUnless { it.isBlank() } ?: return null
    return MailingAddressPeriod(AddressPeriodType.MAILING, validDuring, address)
}

private fun validity(start: MutpaDate?, end: MutpaDate?): DateRange? {
    val startDate = start?.asLocalDate() ?: return null
    val endDate = end?.asLocalDate()
    return if (endDate == null || startDate <= endDate) DateRange(startDate, endDate) else null
}

private fun PersonAddress.isBlank() =
    listOf(streetAddress, postalCode, postOffice, streetAddressSe, postOfficeSe).all {
        it.isNullOrBlank()
    }

data class MunicipalityName(val fi: String, val sv: String)

/**
 * Null for a code that is not in the municipality list, for example the code of a municipality that
 * has merged into another.
 */
fun municipalityByCode(code: String): MunicipalityName? = municipalities[code]

/**
 * The municipality classification 2026 of Statistics Finland, and the artificial municipality codes
 * of VTJ. When municipalities merge, update `vtj/municipalities.csv` with
 * `bin/update-municipalities.sh`.
 */
private val municipalities: Map<String, MunicipalityName> by lazy {
    ClassPathResource("vtj/municipalities.csv").inputStream.bufferedReader().useLines { lines ->
        lines
            .drop(1)
            .map { it.split(';') }
            .associate { (code, fi, sv) -> code to MunicipalityName(fi, sv) }
    }
}
