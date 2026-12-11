// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj

import evaka.core.identity.Ssn
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * A difference between two versions of the VTJ data of one person. [details] has no personal data,
 * so that the difference can be logged.
 */
data class VtjFieldDifference(val field: String, val details: Map<String, Any?> = emptyMap())

/**
 * A blank address field, residence code or native language equals a missing one, because eVaka
 * stores both as an empty string.
 */
fun compareVtjPersons(soap: VtjPerson, mutpa: VtjPerson): List<VtjFieldDifference> {
    val differences =
        VtjDifferences(
            restricted =
                soap.restrictedDetails?.enabled == true || mutpa.restrictedDetails?.enabled == true,
        )
    with(differences) {
        text("firstNames", soap.firstNames, mutpa.firstNames)
        text("lastName", soap.lastName, mutpa.lastName)
        text("ssn", soap.ssn.value, mutpa.ssn.value)
        address("residentialAddress", soap.residentialAddress, mutpa.residentialAddress)
        mailingAddressPeriods(soap.mailingAddressPeriods, mutpa.mailingAddressPeriods)
        code(
            "nativeLanguage",
            soap.nativeLanguage?.code?.takeIf { it.isNotBlank() },
            mutpa.nativeLanguage?.code?.takeIf { it.isNotBlank() },
        )
        code(
            "restrictedDetails.enabled",
            soap.restrictedDetails?.enabled ?: false,
            mutpa.restrictedDetails?.enabled ?: false,
        )
        date(
            "restrictedDetails.endDate",
            soap.restrictedDetails?.endDate,
            mutpa.restrictedDetails?.endDate,
        )
        date("dateOfDeath", soap.dateOfDeath, mutpa.dateOfDeath)
        // SOAP keeps the residence code after a move abroad, but muutosrajapinta ends it
        if (
            !(mutpa.residenceCode.isNullOrBlank() &&
                soap.residentialAddress?.streetAddress.isNullOrBlank() &&
                mutpa.residentialAddress?.streetAddress.isNullOrBlank())
        ) {
            text(
                "residenceCode",
                soap.residenceCode?.takeIf { it.isNotBlank() },
                mutpa.residenceCode?.takeIf { it.isNotBlank() },
            )
        }
        code("municipalityOfResidence", soap.municipalityOfResidence, mutpa.municipalityOfResidence)
        code(
            "municipalityOfResidenceCode",
            soap.municipalityOfResidenceCode,
            mutpa.municipalityOfResidenceCode,
        )
    }
    return differences.list
}

fun compareVtjPersons(
    soap: VtjPersonAndGuardians,
    mutpa: VtjPersonAndGuardians,
): List<VtjFieldDifference> =
    compareVtjPersons(soap.person, mutpa.person) +
        listOfNotNull(ssnSetDifference("guardians", soap.guardians, mutpa.guardians))

fun compareVtjPersons(
    soap: VtjPersonAndDependants,
    mutpa: VtjPersonAndDependants,
): List<VtjFieldDifference> =
    compareVtjPersons(soap.person, mutpa.person) +
        listOfNotNull(ssnSetDifference("dependants", soap.dependants, mutpa.dependants))

fun ssnSetDifference(field: String, soap: Collection<Ssn>, mutpa: Collection<Ssn>) =
    if (soap.toSet() == mutpa.toSet()) null
    else
        VtjFieldDifference(
            field,
            mapOf(
                "kind" to "SET",
                "soapCount" to soap.toSet().size,
                "dvvCount" to mutpa.toSet().size,
                "commonCount" to soap.toSet().intersect(mutpa.toSet()).size,
            ),
        )

/**
 * Collects the differences of one person. When either version has restricted details, a difference
 * has only the field name.
 */
class VtjDifferences(private val restricted: Boolean) {
    val list = mutableListOf<VtjFieldDifference>()

    fun text(field: String, soap: String?, mutpa: String?) {
        if (soap == mutpa) return
        add(
            field,
            mapOf(
                "kind" to "TEXT",
                "soap" to soap?.let(::maskText),
                "dvv" to mutpa?.let(::maskText),
                "onlyCase" to
                    (soap != null && mutpa != null && soap.equals(mutpa, ignoreCase = true)),
                "onlyWhitespace" to
                    (soap != null &&
                        mutpa != null &&
                        soap.withoutWhitespace() == mutpa.withoutWhitespace()),
            ),
        )
    }

    fun code(field: String, soap: Any?, mutpa: Any?) {
        if (soap == mutpa) return
        add(field, mapOf("kind" to "CODE", "soap" to soap, "dvv" to mutpa))
    }

    fun date(field: String, soap: LocalDate?, mutpa: LocalDate?) {
        if (soap == mutpa) return
        add(
            field,
            mapOf(
                "kind" to "DATE",
                "missing" to
                    when {
                        soap == null -> "SOAP"
                        mutpa == null -> "DVV"
                        else -> null
                    },
                "days" to
                    if (soap != null && mutpa != null) ChronoUnit.DAYS.between(soap, mutpa)
                    else null,
            ),
        )
    }

    fun address(field: String, soap: PersonAddress?, mutpa: PersonAddress?) {
        val empty = PersonAddress(null, null, null)
        val soapAddress = (soap ?: empty).withoutBlanks()
        val mutpaAddress = (mutpa ?: empty).withoutBlanks()
        text("$field.streetAddress", soapAddress.streetAddress, mutpaAddress.streetAddress)
        text("$field.postalCode", soapAddress.postalCode, mutpaAddress.postalCode)
        text("$field.postOffice", soapAddress.postOffice, mutpaAddress.postOffice)
        text("$field.streetAddressSe", soapAddress.streetAddressSe, mutpaAddress.streetAddressSe)
        // Muutosrajapinta often has no Swedish name for a post office, and then eVaka uses the
        // Finnish name
        if (mutpaAddress.postOfficeSe != null) {
            text("$field.postOfficeSe", soapAddress.postOfficeSe, mutpaAddress.postOfficeSe)
        }
    }

    fun mailingAddressPeriods(soap: List<MailingAddressPeriod>, mutpa: List<MailingAddressPeriod>) {
        if (soap.toSet() == mutpa.toSet()) return
        val soapByType = soap.groupBy { it.type }
        val mutpaByType = mutpa.groupBy { it.type }
        AddressPeriodType.entries.forEach { type ->
            val soapPeriods = soapByType[type].orEmpty().sortedBy { it.validDuring.start }
            val mutpaPeriods = mutpaByType[type].orEmpty().sortedBy { it.validDuring.start }
            val field = "mailingAddressPeriods.$type"
            // The periods can be paired by index only when the counts are the same
            if (soapPeriods.size != mutpaPeriods.size) {
                add(
                    field,
                    mapOf(
                        "kind" to "SET",
                        "soapCount" to soapPeriods.size,
                        "dvvCount" to mutpaPeriods.size,
                    ),
                )
            } else {
                soapPeriods.zip(mutpaPeriods).forEachIndexed { index, (s, d) ->
                    date("$field[$index].start", s.validDuring.start, d.validDuring.start)
                    date("$field[$index].end", s.validDuring.end, d.validDuring.end)
                    address("$field[$index]", s.address, d.address)
                }
            }
        }
    }

    private fun add(field: String, details: Map<String, Any?>) {
        list += if (restricted) VtjFieldDifference(field) else VtjFieldDifference(field, details)
    }
}

/**
 * Replaces an upper case letter with `A`, a lower case letter with `a`, a letter outside Latin-1
 * with `*` and a digit with `9`, and keeps the other characters.
 */
fun maskText(text: String): String =
    text
        .map {
            when {
                it.isLetter() && it.code > 0xff -> '*'
                it.isUpperCase() -> 'A'
                it.isLowerCase() -> 'a'
                it.isLetter() -> '*'
                it.isDigit() -> '9'
                else -> it
            }
        }
        .joinToString("")

private fun String.withoutWhitespace() = filterNot { it.isWhitespace() }

private fun PersonAddress.withoutBlanks() =
    PersonAddress(
        streetAddress = streetAddress?.takeIf { it.isNotBlank() },
        postalCode = postalCode?.takeIf { it.isNotBlank() },
        postOffice = postOffice?.takeIf { it.isNotBlank() },
        streetAddressSe = streetAddressSe?.takeIf { it.isNotBlank() },
        postOfficeSe = postOfficeSe?.takeIf { it.isNotBlank() },
    )
