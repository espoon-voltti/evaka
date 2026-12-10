// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import evaka.core.VtjMutpaMode
import evaka.core.family.Creator
import evaka.core.family.createParentship
import evaka.core.family.getParentships
import evaka.core.family.getPartnersForPerson
import evaka.core.person.getChildGuardians
import evaka.core.person.getGuardianChildIds
import evaka.core.person.getPersonById
import evaka.core.person.getPersonBySSN
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.dev.DevFridgePartnership
import evaka.core.shared.dev.DevParentship
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.user.updateLastStrongLogin
import evaka.core.vtj.AddressPeriodRow
import evaka.core.vtj.AddressPeriodType
import evaka.core.vtj.MockVtjClient
import evaka.core.vtj.replaceAddressPeriods
import evaka.core.vtj.updateMailingAddressesFromPeriods
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class MutpaModificationsServiceIntegrationTest :
    MutpaModificationsServiceIntegrationTestBase(resetDbBeforeEach = true) {
    @BeforeEach
    fun beforeEach() {
        db.transaction { tx -> tx.storeMutpaModificationToken("100", "101", 0, 0) }
    }

    @Test
    fun `get modification token for today`() {
        val caretaker =
            testPerson.copy(firstName = "Harri", lastName = "Huoltaja", ssn = "010579-9999")
        MockVtjClient.addPersons(caretaker)

        db.read { assertEquals("101", it.getNextMutpaModificationToken()) }

        val updated = updatePeopleFromMutpa(listOf("nimenmuutos"))

        db.read {
            assertEquals(1, updated)
            assertEquals("102", it.getNextMutpaModificationToken())
            val createdMutpaModificationToken = it.getMutpaModificationToken("101")
            assertEquals("101", createdMutpaModificationToken.token)
            assertEquals("102", createdMutpaModificationToken.nextToken)
            assertEquals(1, createdMutpaModificationToken.ssnsSent)
            assertEquals(1, createdMutpaModificationToken.modificationsReceived)
        }

        db.transaction { tx -> tx.deleteMutpaModificationToken("101") }
    }

    @Test
    fun `the first run seeds the token from muutosrajapinta and reads the modifications`() {
        db.transaction { tx -> tx.deleteMutpaModificationToken("100") }
        val ssn = "010179-9992"
        createTestPerson(testPerson.copy(firstName = "Ville", lastName = "Vanhanimi", ssn = ssn))
        MockVtjClient.addPersons(
            testPerson.copy(firstName = "Urkki", lastName = "Uusinimi", ssn = ssn),
        )

        assertEquals(1, updatePeopleFromMutpa(listOf(ssn)))

        db.read {
            assertEquals(
                MutpaModificationToken("seed-2020-01-01", "100000021", 0, 0),
                it.getMutpaModificationToken("seed-2020-01-01"),
            )
            assertEquals(
                MutpaModificationToken("100000021", "100000022", 1, 1),
                it.getMutpaModificationToken("100000021"),
            )
            assertEquals("100000022", it.getNextMutpaModificationToken())
            assertEquals("Urkki", it.getPersonBySSN(ssn)?.firstName)
        }
    }

    @Test
    fun `a seeded first run with no modifications is continued by the next run`() {
        db.transaction { tx -> tx.deleteMutpaModificationToken("100") }

        assertEquals(0, updatePeopleFromMutpa(emptyList(), LocalDate.of(2020, 1, 1)))
        assertEquals(0, updatePeopleFromMutpa(emptyList(), LocalDate.of(2020, 1, 2)))

        db.read {
            assertEquals(
                listOf("seed-2020-01-01", "100000021", "100000022"),
                it.createQuery { sql("SELECT token FROM dvv_modification_token ORDER BY created") }
                    .toList<String>(),
            )
            assertEquals("100000023", it.getNextMutpaModificationToken())
        }
    }

    @Test
    fun `the refresh job reads the SSNs of the persons from the database`() {
        createTestPerson(testPerson.copy(ssn = "010180-999A"))
        val clock =
            MockEvakaClock(HelsinkiDateTime.of(LocalDate.of(2020, 1, 1), LocalTime.of(3, 0)))

        MutpaModificationsBatchRefreshService(mock(), mutpaModificationsService)
            .doMutpaModificationsRefresh(
                db,
                clock,
                AsyncJob.DvvModificationsRefresh(requestingUserId = UUID.randomUUID()),
            )

        assertEquals(
            LocalDate.of(2019, 7, 30),
            db.read { it.getPersonBySSN("010180-999A") }?.dateOfDeath,
        )
    }

    @Test
    fun `modification token is not updated if there is an exception during update`() {
        db.read { assertEquals("101", it.getNextMutpaModificationToken()) }

        assertThrows<Exception> { updatePeopleFromMutpa(listOf("rikkinainen_tietue")) }

        db.read { assertEquals("101", it.getNextMutpaModificationToken()) }
    }

    @Test
    fun `person date of death`() {
        createTestPerson(testPerson.copy(ssn = "010180-999A"))
        updatePeopleFromMutpa(listOf("010180-999A"))
        assertEquals(
            LocalDate.parse("2019-07-30"),
            db.read { it.getPersonBySSN("010180-999A") }?.dateOfDeath,
        )
    }

    @Test
    fun `person date of death ends the fridge relations on the date of death`() {
        val dead = testPerson.copy(ssn = "010180-999A")
        val partner = testPerson.copy(id = PersonId(UUID.randomUUID()), ssn = null)
        val child =
            testPerson.copy(
                id = PersonId(UUID.randomUUID()),
                ssn = null,
                dateOfBirth = LocalDate.of(2017, 6, 1),
            )
        createTestPerson(dead)
        createTestPerson(partner)
        createTestPerson(child)
        db.transaction { tx ->
            tx.insert(
                DevParentship(
                    childId = child.id,
                    headOfChildId = dead.id,
                    startDate = LocalDate.of(2018, 1, 1),
                    endDate = LocalDate.of(2035, 5, 31),
                ),
            )
            tx.insert(
                DevFridgePartnership(
                    first = dead.id,
                    second = partner.id,
                    startDate = LocalDate.of(2018, 1, 1),
                ),
            )
        }

        updatePeopleFromMutpa(listOf("010180-999A"))

        val dateOfDeath = LocalDate.of(2019, 7, 30)
        db.read { tx ->
            assertEquals(
                listOf(dateOfDeath),
                tx.getParentships(headOfChildId = dead.id, childId = null).map { it.endDate },
            )
            assertEquals(
                listOf(dateOfDeath),
                tx.getPartnersForPerson(dead.id, includeConflicts = false).map { it.endDate },
            )
        }
    }

    @Test
    fun `person restricted details started`() {
        val id = createTestPerson(testPerson.copy(ssn = "020180-999Y"))
        db.transaction {
            it.replaceAddressPeriods(
                id,
                listOf(
                    AddressPeriodRow(
                        AddressPeriodType.MAILING,
                        DateRange(LocalDate.of(2019, 1, 1), null),
                        "PL 10",
                        "02231",
                        "Espoo",
                    ),
                ),
            )
        }
        MockVtjClient.addPersons(
            testPerson.copy(
                ssn = "020180-999Y",
                streetAddress = "",
                postalCode = "",
                postOffice = "",
                municipalityOfResidence = "",
                restrictedDetailsEnabled = true,
                restrictedDetailsEndDate = LocalDate.of(2030, 1, 1),
            ),
        )
        updatePeopleFromMutpa(listOf("020180-999Y"))
        // The mailing address period must not come back on the next nightly update
        db.transaction { it.updateMailingAddressesFromPeriods(LocalDate.of(2020, 1, 2)) }
        val modifiedPerson = db.read { it.getPersonBySSN("020180-999Y") }!!
        assertEquals(true, modifiedPerson.restrictedDetailsEnabled)
        assertEquals("", modifiedPerson.streetAddress)
        assertEquals("", modifiedPerson.postalCode)
        assertEquals("", modifiedPerson.postOffice)
        assertEquals("", modifiedPerson.mailingStreetAddress)
        assertEquals("", modifiedPerson.mailingPostalCode)
        assertEquals("", modifiedPerson.mailingPostOffice)
        assertEquals("", modifiedPerson.municipalityOfResidence)
    }

    @Test
    fun `person restricted details started without other changes clears the home municipality`() {
        // The modifications have only the restriction, so no VTJ update overwrites the result
        createTestPerson(
            testPerson.copy(
                ssn = "020180-998X",
                municipalityOfResidence = "Espoo",
                municipalityOfResidenceCode = "049",
            ),
        )
        updatePeopleFromMutpa(listOf("020180-998X"))
        val modifiedPerson = db.read { it.getPersonBySSN("020180-998X") }!!
        assertEquals(true, modifiedPerson.restrictedDetailsEnabled)
        assertEquals("", modifiedPerson.municipalityOfResidence)
        assertEquals(null, modifiedPerson.municipalityOfResidenceCode)
    }

    @Test
    fun `person restricted details ended and address is set`() {
        createTestPerson(
            testPerson.copy(
                ssn = "030180-999L",
                restrictedDetailsEnabled = true,
                streetAddress = "",
                postalCode = "",
                postOffice = "",
                municipalityOfResidence = "",
            ),
        )
        MockVtjClient.addPersons(
            testPerson.copy(
                ssn = "030180-999L",
                streetAddress = "Uusitie 17 A 2",
                postalCode = "02940",
                postOffice = "ESPOO",
                municipalityOfResidence = "Espoo",
                restrictedDetailsEndDate = LocalDate.of(2030, 1, 1),
            ),
        )
        updatePeopleFromMutpa(listOf("030180-999L"))
        val modifiedPerson = db.read { it.getPersonBySSN("030180-999L") }!!
        assertEquals(false, modifiedPerson.restrictedDetailsEnabled)
        assertEquals(LocalDate.parse("2030-01-01"), modifiedPerson.restrictedDetailsEndDate)
        assertEquals("Uusitie 17 A 2", modifiedPerson.streetAddress)
        assertEquals("02940", modifiedPerson.postalCode)
        assertEquals("ESPOO", modifiedPerson.postOffice)
        assertEquals("Espoo", modifiedPerson.municipalityOfResidence)
    }

    @Test
    fun `person address change`() {
        createTestPerson(testPerson.copy(ssn = "040180-9998"))
        MockVtjClient.addPersons(
            testPerson.copy(
                ssn = "040180-9998",
                streetAddress = "Uusitie 17 A 2",
                postalCode = "02940",
                postOffice = "ESPOO",
                residenceCode = "abc123",
                municipalityOfResidence = "Helsinki",
            ),
        )
        updatePeopleFromMutpa(listOf("040180-9998"))
        val modifiedPerson = db.read { it.getPersonBySSN("040180-9998") }!!
        assertEquals("Uusitie 17 A 2", modifiedPerson.streetAddress)
        assertEquals("02940", modifiedPerson.postalCode)
        assertEquals("ESPOO", modifiedPerson.postOffice)
        assertEquals("abc123", modifiedPerson.residenceCode)
        assertEquals("Helsinki", modifiedPerson.municipalityOfResidence)
    }

    @Test
    fun `person ssn change`() {
        val testId = createTestPerson(testPerson.copy(ssn = "010181-999K"))
        // Should update SSN from 010181-999K to 010181-999C
        updatePeopleFromMutpa(listOf("010181-999K"))
        assertEquals(testId, db.read { it.getPersonBySSN("010281-999C") }?.id)
        assertEquals(null, db.read { it.getPersonBySSN("010281-999K") })
    }

    @Test
    fun `an SSN correction with other changes refreshes the person by the new SSN`() {
        val person = testPerson.copy(ssn = "020182-998E")
        createTestPerson(person)
        MockVtjClient.addPersons(person.copy(ssn = "030182-9983", streetAddress = "Uusitie 17"))

        updatePeopleFromMutpa(listOf("020182-998E"))

        val updated = db.read { it.getPersonById(person.id) }!!
        assertEquals("030182-9983", updated.ssn?.value)
        assertEquals("Uusitie 17", updated.streetAddress)
    }

    @Test
    fun `new custodian of a dependant-sync person added`() {
        val custodian =
            testPerson.copy(firstName = "Harri", lastName = "Huollettava", ssn = "050118A999W")
        val caretaker: DevPerson =
            testPerson.copy(id = PersonId(UUID.randomUUID()), ssn = "050180-999W")

        createTestPerson(custodian)
        createCitizen(caretaker)
        MockVtjClient.addPersons(caretaker, custodian)
        MockVtjClient.addDependants(caretaker, custodian)

        updatePeopleFromMutpa(listOf("050180-999W"))
        val mutpaCustodian = db.read { it.getPersonBySSN("050118A999W") }!!
        assertEquals("Harri", mutpaCustodian.firstName)
        assertEquals("Huollettava", mutpaCustodian.lastName)
        assertTrue(
            db.read { tx ->
                tx.getChildGuardians(mutpaCustodian.id)
                    .mapNotNull { tx.getPersonById(it) }
                    .any { guardian -> guardian.ssn!!.value == caretaker.ssn }
            },
        )
    }

    @Test
    fun `new caretaker added`() {
        val custodian: DevPerson =
            testPerson.copy(ssn = "060118A999J", dateOfBirth = LocalDate.of(2018, 1, 6))
        val caretaker =
            testPerson.copy(firstName = "Harri", lastName = "Huoltaja", ssn = "060180-999J")

        createTestPerson(custodian)
        MockVtjClient.addPersons(caretaker, custodian)
        MockVtjClient.addDependants(caretaker, custodian)

        updatePeopleFromMutpa(listOf("060118A999J"))
        val mutpaCaretaker = db.read { it.getPersonBySSN("060180-999J") }!!
        assertEquals("Harri", mutpaCaretaker.firstName)
        assertEquals("Huoltaja", mutpaCaretaker.lastName)

        assertTrue(
            db.read { tx ->
                tx.getGuardianChildIds(mutpaCaretaker.id)
                    .mapNotNull { tx.getPersonById(it) }
                    .any { child -> child.ssn!!.value == custodian.ssn }
            },
        )
    }

    @Test
    fun `new single caretaker modification groups cause only one VTJ update`() {
        val custodian: DevPerson = testPerson.copy(ssn = "010118-999A")
        val caretaker =
            testPerson.copy(
                id = PersonId(UUID.randomUUID()),
                firstName = "Harri",
                lastName = "Huoltaja",
                ssn = "010579-9999",
            )

        createTestPerson(custodian)
        createCitizen(caretaker)
        MockVtjClient.addPersons(caretaker, custodian)
        MockVtjClient.addDependants(caretaker, custodian)

        updatePeopleFromMutpa(listOf("yksinhuoltaja-muutos"))
        val mutpaCaretaker = db.read { it.getPersonBySSN(caretaker.ssn!!) }!!
        assertEquals("Harri", mutpaCaretaker.firstName)
        assertEquals("Huoltaja", mutpaCaretaker.lastName)

        assertTrue(
            db.read { tx ->
                tx.getGuardianChildIds(mutpaCaretaker.id)
                    .mapNotNull { tx.getPersonById(it) }
                    .any { child -> child.ssn!!.value == custodian.ssn }
            },
        )
    }

    @Test
    fun `Unknown muutostietue causes a VTJ update`() {
        val targetPerson: DevPerson =
            testPerson.copy(ssn = "140921A999X", streetAddress = "Tuntemattoman katuosoite")
        createTestPerson(targetPerson)
        MockVtjClient.addPersons(targetPerson)
        updatePeopleFromMutpa(listOf("tuntematon_muutos"))
        val updatedPerson = db.read { it.getPersonBySSN(targetPerson.ssn!!) }!!
        assertEquals(targetPerson.streetAddress, updatedPerson.streetAddress)
    }

    @Test
    fun `name changed`() {
        val SSN = "010179-9992"
        val personWithOldName: DevPerson =
            testPerson.copy(firstName = "Ville", lastName = "Vanhanimi", ssn = SSN)
        val personWithNewName =
            testPerson.copy(firstName = "Urkki", lastName = "Uusinimi", ssn = SSN)

        createTestPerson(personWithOldName)
        MockVtjClient.addPersons(personWithNewName)

        updatePeopleFromMutpa(listOf(SSN))
        val updatedPerson = db.read { it.getPersonBySSN(SSN) }!!
        assertEquals("Urkki", updatedPerson.firstName)
        assertEquals("Uusinimi", updatedPerson.lastName)
    }

    @Test
    fun `in the compare mode, the refresh job gets the modifications of the person and saves the VTJ result as before`() {
        whenever(evakaEnv.vtjMutpaMode).thenReturn(VtjMutpaMode.COMPARE)
        val ssn = "010179-9992"
        createTestPerson(testPerson.copy(firstName = "Ville", lastName = "Vanhanimi", ssn = ssn))
        MockVtjClient.addPersons(
            testPerson.copy(firstName = "Urkki", lastName = "Uusinimi", ssn = ssn),
        )
        val clock =
            MockEvakaClock(HelsinkiDateTime.of(LocalDate.of(2020, 1, 1), LocalTime.of(3, 0)))

        mutpaModificationsService.updatePersonsFromMutpa(db, clock, listOf(ssn))

        val payloads = db.read { tx ->
            tx.createQuery { sql("SELECT payload FROM async_job WHERE type = 'UpdateFromVtj'") }
                .toList<String>()
                .map { jsonMapper.readValue(it, AsyncJob.UpdateFromVtj::class.java) }
        }
        assertEquals(
            listOf(listOf("HENKILON_NIMI")),
            payloads.map { job ->
                job.modifications!!.flatMap { it.tietoryhmat }.map { it.tietoryhma }
            },
        )

        asyncJobRunner.runPendingJobsSync(clock)

        val updatedPerson = db.read { it.getPersonBySSN(ssn) }!!
        assertEquals("Urkki", updatedPerson.firstName)
        assertEquals("Uusinimi", updatedPerson.lastName)
    }

    @Test
    fun `paging works`() {
        // The mock server has been rigged so that if the token is negative, it will return the
        // requested batch with ajanTasalla=false and next token = token + 1 causing the
        // VTJ-muutosrajapinta client to do a request for the subsequent page, until token is 0 and
        // then it will return ajanTasalla=true. So if the paging works correctly there should be
        // Math.abs(original_token) + 1 identical records
        db.transaction { it.storeMutpaModificationToken("10000", "-2", 0, 0) }
        createTestPerson(testPerson.copy(ssn = "010180-999A"))
        assertEquals(3, updatePeopleFromMutpa(listOf("010180-999A")))
        db.read {
            assertEquals("1", it.getNextMutpaModificationToken())
            assertEquals(
                LocalDate.parse("2019-07-30"),
                it.getPersonBySSN("010180-999A")?.dateOfDeath,
            )
            assertEquals(
                MutpaModificationToken("-2", "-1", 1, 1),
                it.getMutpaModificationToken("-2"),
            )
            assertEquals(
                MutpaModificationToken("-1", "0", 1, 1),
                it.getMutpaModificationToken("-1"),
            )
            assertEquals(MutpaModificationToken("0", "1", 1, 1), it.getMutpaModificationToken("0"))
        }
    }

    @Test
    fun `after a failure on a page the next run continues from that page`() {
        db.transaction { it.storeMutpaModificationToken("10000", "-2", 0, 0) }

        // The mock server fails when the token is 0, which is the third page
        assertThrows<Exception> { updatePeopleFromMutpa(listOf("fail-on-token-0")) }
        db.read { assertEquals("0", it.getNextMutpaModificationToken()) }

        assertEquals(0, updatePeopleFromMutpa(emptyList()))
        db.read { assertEquals("1", it.getNextMutpaModificationToken()) }
    }

    @Test
    fun `a child born is added as a fridge child starting from the child's date of birth`() {
        val ssn = "010170-123F"
        val personWithoutChildren = testPerson.copy(ssn = ssn)
        val childDateOfBirth = LocalDate.of(2020, 1, 1)
        val child = testPerson.copy(dateOfBirth = childDateOfBirth, ssn = "010120A123K")

        createCitizen(personWithoutChildren)
        MockVtjClient.addPersons(personWithoutChildren, child)
        MockVtjClient.addDependants(personWithoutChildren, child)

        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(listOf(), children)
        }
        updatePeopleFromMutpa(listOf(ssn))
        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(
                listOf(child.ssn to childDateOfBirth),
                children.map { it.child.socialSecurityNumber to it.startDate },
            )
        }
    }

    @Test
    fun `a child born three months ago is added as a fridge child starting from the child's date of birth`() {
        val ssn = "010170-123F"
        val personWithoutChildren = testPerson.copy(ssn = ssn)
        val childDateOfBirth = LocalDate.of(2020, 1, 1)
        val child = testPerson.copy(dateOfBirth = childDateOfBirth, ssn = "010120A123K")
        val currentDate = childDateOfBirth.plusMonths(3)

        createCitizen(personWithoutChildren)
        MockVtjClient.addPersons(personWithoutChildren, child)
        MockVtjClient.addDependants(personWithoutChildren, child)

        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(listOf(), children)
        }
        updatePeopleFromMutpa(listOf(ssn), currentDate)
        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(
                listOf(child.ssn to childDateOfBirth),
                children.map { it.child.socialSecurityNumber to it.startDate },
            )
        }
    }

    @Test
    fun `a child born four months ago is added as a fridge child starting from the child's date of birth`() {
        val ssn = "010170-123F"
        val personWithoutChildren = testPerson.copy(ssn = ssn)
        val childDateOfBirth = LocalDate.of(2020, 1, 1)
        val child = testPerson.copy(dateOfBirth = childDateOfBirth, ssn = "010120A123K")
        val currentDate = childDateOfBirth.plusMonths(4)

        createCitizen(personWithoutChildren)
        MockVtjClient.addPersons(personWithoutChildren, child)
        MockVtjClient.addDependants(personWithoutChildren, child)

        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(listOf(), children)
        }
        updatePeopleFromMutpa(listOf(ssn), currentDate)
        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(
                listOf(child.ssn to currentDate),
                children.map { it.child.socialSecurityNumber to it.startDate },
            )
        }
    }

    @Test
    fun `a child born is ignored if the child is already in a fridge family`() {
        val ssn = "010170-123F"
        val personWithoutChildren = testPerson.copy(ssn = ssn)
        val parent = testPerson.copy(id = PersonId(UUID.randomUUID()))
        val childDateOfBirth = LocalDate.of(2020, 1, 1)
        val child =
            testPerson.copy(
                id = PersonId(UUID.randomUUID()),
                dateOfBirth = childDateOfBirth,
                ssn = "010120A123K",
            )

        createCitizen(personWithoutChildren)
        createTestPerson(parent)
        createTestPerson(child)
        MockVtjClient.addPersons(personWithoutChildren, child)
        MockVtjClient.addDependants(personWithoutChildren, child)
        db.transaction {
            it.createParentship(
                child.id,
                parent.id,
                child.dateOfBirth,
                child.dateOfBirth.plusYears(18).minusDays(1),
                Creator.DVV,
            )
        }

        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(listOf(), children)
        }
        updatePeopleFromMutpa(listOf(ssn))
        db.read { tx ->
            val person = tx.getPersonBySSN(ssn)
            val children = tx.getParentships(headOfChildId = person!!.id, childId = null)
            assertEquals(listOf(), children)
        }
    }

    private fun updatePeopleFromMutpa(
        ssns: List<String>,
        currentDate: LocalDate = LocalDate.of(2020, 1, 1),
    ): Int {
        val clock = MockEvakaClock(HelsinkiDateTime.of(currentDate, LocalTime.of(3, 0)))
        val updatedCount = mutpaModificationsService.updatePersonsFromMutpa(db, clock, ssns)

        asyncJobRunner.runPendingJobsSync(clock)

        return updatedCount
    }

    val testPerson =
        DevPerson(
            id = PersonId(UUID.randomUUID()),
            ssn = "set this",
            dateOfBirth = LocalDate.parse("1980-01-01"),
            dateOfDeath = null,
            firstName = "etunimi",
            lastName = "sukunimi",
            streetAddress = "Katuosoite",
            postalCode = "02230",
            postOffice = "Espoo",
            restrictedDetailsEnabled = false,
        )

    private fun createTestPerson(devPerson: DevPerson): PersonId = db.transaction { tx ->
        tx.insert(devPerson, DevPersonType.RAW_ROW)
    }

    private fun createCitizen(devPerson: DevPerson) {
        db.transaction { tx ->
            tx.insert(devPerson, DevPersonType.RAW_ROW)
            tx.updateLastStrongLogin(
                HelsinkiDateTime.of(LocalDate.of(2020, 1, 1), LocalTime.MIN),
                devPerson.id,
            )
        }
    }
}
