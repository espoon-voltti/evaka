// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import evaka.core.EvakaEnv
import evaka.core.VtjMutpaMode
import evaka.core.identity.Ssn
import evaka.core.person.addSSNToPerson
import evaka.core.person.applyDeathEffects
import evaka.core.person.getPersonBySSN
import evaka.core.person.getPersonIdsBySsns
import evaka.core.person.lockPersonBySSN
import evaka.core.person.updatePersonFromVtj
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.vtj.replaceAddressPeriods
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

private val logger = KotlinLogging.logger {}

@Service
class MutpaModificationsService(
    private val mutpaClient: MutpaClient,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val evakaEnv: EvakaEnv,
) {

    fun updatePersonsFromMutpa(
        db: Database.Connection,
        clock: EvakaClock,
        ssns: List<String>,
    ): Int {
        var token = db.read { it.getNextMutpaModificationToken() } ?: seedToken(db, clock)
        var modificationCount = 0
        while (true) {
            logger.debug {
                "Fetching dvv modifications with $token, found modifications so far: $modificationCount"
            }
            val page = mutpaClient.getModifications(token, ssns)
            processModifications(db, clock.now(), token, page, ssns.size)
            modificationCount += page.muutokset.size

            if (page.ajanTasalla) return modificationCount
            if (page.viimeisinKirjausavain == token) {
                error("DVV returned the same token $token for a page that is not up to date")
            }
            token = page.viimeisinKirjausavain
        }
    }

    private fun seedToken(db: Database.Connection, clock: EvakaClock): String {
        val today = clock.today()
        val firstToken =
            mutpaClient.getFirstModificationToken(today)?.latestModificationToken?.toString()
                ?: error("Could not fetch the first DVV modification token of $today")
        logger.info { "Seeding the DVV modification token from $today: $firstToken" }
        db.transaction { tx -> tx.storeMutpaModificationToken("seed-$today", firstToken, 0, 0) }
        return firstToken
    }

    private fun processModifications(
        db: Database.Connection,
        now: HelsinkiDateTime,
        token: String,
        page: MutpaModificationsResponse,
        ssnCount: Int,
    ) {
        val personIds = db.read { tx ->
            tx.getPersonIdsBySsns(page.muutokset.mapNotNull { Ssn.parse(it.henkilotunnus) }.toSet())
                .found
                .mapKeys { it.key.value }
        }
        logModifications(personIds, page.muutokset)

        val personsToUpdateFromVtj: MutableSet<PersonId> = mutableSetOf()

        page.muutokset.forEach { personModifications ->
            val personId = personIds[personModifications.henkilotunnus]
            personModifications.tietoryhmat.forEach { infoGroup ->
                try {
                    when (infoGroup) {
                        is Kuolinpaiva -> {
                            handleDeath(db, now, personModifications.henkilotunnus, infoGroup)
                        }

                        is Turvakielto -> {
                            handleRestrictedInfo(
                                db,
                                now,
                                personModifications.henkilotunnus,
                                infoGroup,
                            )
                        }

                        is HenkilotunnusKorjaus -> {
                            handleSsnMutpaInfoGroup(
                                db,
                                personModifications.henkilotunnus,
                                infoGroup,
                            )
                        }

                        else -> {
                            personId?.let { personsToUpdateFromVtj.add(it) }
                        }
                    }
                } catch (e: Throwable) {
                    logger.error(e) {
                        "Could not process dvv modification for ${
                            personModifications.henkilotunnus.substring(
                                0,
                                6,
                            )
                        }: ${e.message}"
                    }
                    throw e
                }
            }
        }

        logger.info { "Dvv modifications: updating persons from VTJ: $personsToUpdateFromVtj" }

        db.transaction { tx ->
            // Read the SSNs after the loop: an SSN correction on this page may have changed them,
            // and the job finds the person by SSN
            val ssns = tx.getSsnsOfPersons(personsToUpdateFromVtj)
            val modificationsOfPersons =
                if (evakaEnv.vtjMutpaMode == VtjMutpaMode.COMPARE) {
                    val personIdsAfterCorrections =
                        tx.getPersonIdsBySsns(
                                page.muutokset.mapNotNull { Ssn.parse(it.henkilotunnus) }.toSet(),
                            )
                            .found
                            .mapKeys { it.key.value }
                    page.muutokset.groupBy {
                        personIds[it.henkilotunnus] ?: personIdsAfterCorrections[it.henkilotunnus]
                    }
                } else {
                    emptyMap()
                }
            asyncJobRunner.plan(
                tx,
                payloads =
                    ssns.map { (personId, ssn) ->
                        AsyncJob.UpdateFromVtj(ssn.value, modificationsOfPersons[personId])
                    },
                runAt = now,
            )
            if (token != page.viimeisinKirjausavain) {
                tx.storeMutpaModificationToken(
                    token,
                    page.viimeisinKirjausavain,
                    ssnCount,
                    page.muutokset.size,
                )
            }
        }
    }

    private fun logModifications(
        personIds: Map<String, PersonId>,
        modifications: List<MutpaModification>,
    ) {
        modifications.forEach { modification ->
            val person = personIds[modification.henkilotunnus]?.toString() ?: "not in eVaka"
            logger.info {
                "Dvv modification for $person at ${modification.muutospv}: ${
                    modification.tietoryhmat.joinToString(", ") { it.describe() }
                }"
            }
        }
    }

    private fun Tietoryhma.describe(): String {
        val dates =
            when (this) {
                is DefaultTietoryhma -> listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is Huoltosuhde ->
                    listOf(
                        "huoltosuhteenAlkupv" to huoltosuhteenAlkupv,
                        "huoltosuhteenLoppupv" to huoltosuhteenLoppupv,
                    )
                is Kuolinpaiva -> listOf("kuolinpv" to kuolinpv)
                is Turvakielto -> listOf("turvaLoppuPv" to turvaLoppuPv)
                is HenkilonNimi -> listOf("alkupv" to alkupv)
                is Aidinkieli -> listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is KotimainenOsoite -> listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is UlkomainenOsoite -> listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is KotimainenPostiosoite -> listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is Kotikunta -> listOf("kuntaanMuuttopv" to kuntaanMuuttopv)
                is VakinainenKotimainenAsuinpaikkatunnus ->
                    listOf("alkupv" to alkupv, "loppupv" to loppupv)
                is HenkilotunnusKorjaus -> emptyList()
            }
        return (listOf(tietoryhma, muutosattribuutti ?: "-") +
                dates.mapNotNull { (name, date) -> date?.let { "$name=${it.arvo}" } })
            .joinToString(" ", prefix = "[", postfix = "]")
    }

    private fun handleDeath(
        db: Database.Connection,
        now: HelsinkiDateTime,
        ssn: String,
        deathMutpaInfoGroup: Kuolinpaiva,
    ) {
        if (!deathMutpaInfoGroup.kuollut) return
        val dateOfDeath = deathMutpaInfoGroup.kuolinpv?.asLocalDate() ?: return

        db.transaction { tx ->
            tx.lockPersonBySSN(ssn)?.let { person ->
                logger.info { "Dvv modification for ${person.id}: marking dead since $dateOfDeath" }
                tx.updatePersonFromVtj(person.copy(dateOfDeath = dateOfDeath), now)
                if (person.dateOfDeath == null) {
                    tx.applyDeathEffects(asyncJobRunner, now, person.id, dateOfDeath)
                }
            }
        }
    }

    private fun handleRestrictedInfo(
        db: Database.Connection,
        now: HelsinkiDateTime,
        ssn: String,
        restrictedInfoMutpaInfoGroup: Turvakielto,
    ) {
        val _ = db.transaction { tx ->
            tx.getPersonBySSN(ssn)?.let {
                logger.info {
                    "Dvv modification for ${it.id}: restricted ${restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen}"
                }
                tx.updatePersonFromVtj(
                    it.copy(
                        restrictedDetailsEnabled =
                            restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen,
                        restrictedDetailsEndDate =
                            restrictedInfoMutpaInfoGroup.turvaLoppuPv?.asLocalDate(),
                        streetAddress =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.streetAddress,
                        postalCode =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.postalCode,
                        postOffice =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.postOffice,
                        mailingStreetAddress =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.mailingStreetAddress,
                        mailingPostalCode =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.mailingPostalCode,
                        mailingPostOffice =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.mailingPostOffice,
                        municipalityOfResidence =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) ""
                            else it.municipalityOfResidence,
                        municipalityOfResidenceCode =
                            if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) null
                            else it.municipalityOfResidenceCode,
                    ),
                    now,
                )
                if (restrictedInfoMutpaInfoGroup.turvakieltoAktiivinen) {
                    tx.replaceAddressPeriods(it.id, emptyList())
                }
            }
        }
    }

    private fun handleSsnMutpaInfoGroup(
        db: Database.Connection,
        ssn: String,
        ssnMutpaInfoGroup: HenkilotunnusKorjaus,
    ) {
        val _ = db.transaction { tx ->
            tx.getPersonBySSN(ssn)?.let {
                logger.info { "Dvv modification for ${it.id}: ssn change" }

                val newSsn = ssnMutpaInfoGroup.aktiivinenHenkilotunnus?.let(Ssn::parse)
                if (newSsn != null) {
                    tx.addSSNToPerson(it.id, newSsn)
                } else {
                    logger.error { "Dvv modification for ${it.id}: ssn is missing or invalid" }
                }
            }
        }
    }
}
