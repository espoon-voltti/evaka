// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.nekku

import evaka.core.FullApplicationTest
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.AbsenceType
import evaka.core.calendarevent.CalendarEventType
import evaka.core.emailclient.MockEmailClient
import evaka.core.reports.getNekkuReportRows
import evaka.core.serviceneed.ShiftCareType
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevAbsence
import evaka.core.shared.dev.DevCalendarEvent
import evaka.core.shared.dev.DevCalendarEventAttendee
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevChild
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.DevReservation
import evaka.core.shared.dev.DevServiceNeed
import evaka.core.shared.dev.insert
import evaka.core.shared.dev.insertServiceNeedOptions
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.domain.toFiniteDateRange
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class NekkuOrderIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>

    @Test
    fun `meal order jobs for daycare groups without customer number are not planned`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = null)

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Tuesday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 4, 1), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(emptyList(), getNekkuJobs(db))
    }

    @Test
    fun `meal order jobs for daycare groups with customer number are planned for three week time`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Friday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 21), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(7, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs are not planned for days without nekku customer weekday mapping`() {

        val client = TestNekkuClient(customers = weekdayOnlyTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 21), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        // Customer only has Mon-Fri, so Saturday and Sunday should be skipped
        assertEquals(5, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are planned for three week time and it does not create job for daycare that is not open`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        null,
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // monday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 17), LocalTime.of(2, 25))

        val nowPlusThreeWeeks = HelsinkiDateTime.of(LocalDate.of(2025, 4, 7), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(
            nowPlusThreeWeeks.toLocalDate().toString(),
            getNekkuJobs(db).first().date.toString(),
        )

        assertEquals(6, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are planned for three week time and it checks holidays`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // friday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 28), LocalTime.of(2, 25))

        val nowPlusThreeWeeks = HelsinkiDateTime.of(LocalDate.of(2025, 4, 14), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(
            nowPlusThreeWeeks.toLocalDate().toString(),
            getNekkuJobs(db).first().date.toString(),
        )

        assertEquals(4, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are planned if daycare has shift care open on holiday`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        null,
                    ),
                shiftCareOpenOnHolidays = true,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // friday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 28), LocalTime.of(2, 25))

        val nowPlusThreeWeeks = HelsinkiDateTime.of(LocalDate.of(2025, 4, 14), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(
            nowPlusThreeWeeks.toLocalDate().toString(),
            getNekkuJobs(db).first().date.toString(),
        )

        assertEquals(6, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are not re-planned for tomorrow if there is no origial order`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Tuesday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 4, 1), LocalTime.of(2, 25))

        planNekkuDayBeforeOrderJobs(db, asyncJobRunner, now)

        assertEquals(0, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are re-planned for tomorrow`() {

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            tx.insert(
                // Two meals on Monday
                DevReservation(
                    childId = child.id,
                    date = monday,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
        }

        // Original order
        val originalDate = HelsinkiDateTime.of(LocalDate.of(2025, 4, 15), LocalTime.of(2, 25))
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            originalDate.toLocalDate(),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        // Monday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 4, 14), LocalTime.of(2, 25))

        val tomorrow = HelsinkiDateTime.of(LocalDate.of(2025, 4, 15), LocalTime.of(2, 25))

        planNekkuDayBeforeOrderJobs(db, asyncJobRunner, now)

        assertEquals(tomorrow.toLocalDate().toString(), getNekkuJobs(db).single().date.toString())
    }

    @Test
    fun `day-before meal order jobs are not re-planned for days without nekku customer weekday mapping`() {

        val client = TestNekkuClient(customers = weekdayOnlyTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Saturday: seed a failed-order row so the planner would otherwise re-plan it
        val originalDate = LocalDate.of(2025, 3, 29)
        db.transaction { tx ->
            tx.setNekkuReportOrderErrorReport(group.id, originalDate, "seeded failure", now)
        }

        // Friday → daycareOpenNextTime is Saturday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 28), LocalTime.of(2, 25))

        planNekkuDayBeforeOrderJobs(db, asyncJobRunner, now)

        assertEquals(0, getNekkuJobs(db).count())
    }

    @Test
    fun `meal order jobs for daycare groups are re-planned four days before actual date even if there is a faulty order`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Seed a previously failed order
        val originalDate = LocalDate.of(2025, 3, 28)
        db.transaction { tx ->
            tx.setNekkuReportOrderErrorReport(group.id, originalDate, "seeded failure", now)
        }

        // Monday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 24), LocalTime.of(2, 25))
        // Friday
        val toFourDays = HelsinkiDateTime.of(LocalDate.of(2025, 3, 28), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        assertEquals(toFourDays.toLocalDate().toString(), getNekkuJobs(db).single().date.toString())
    }

    @Test
    fun `meal order jobs for daycare groups are not re-planned four days before actual date if there is no origial order`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                operationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Wednesday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 26), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        assertEquals(0, getNekkuJobs(db).count())
    }

    @Test
    fun `specify meal order jobs are planned four working days before a weekend delivery date if daycare is open`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                operationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Seed a previously failed order
        val originalDate = LocalDate.of(2025, 3, 30)
        db.transaction { tx ->
            tx.setNekkuReportOrderErrorReport(group.id, originalDate, "seeded failure", now)
        }

        // Tuesday: four working days before the Sunday delivery date
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 25), LocalTime.of(2, 25))

        // Sunday
        val deliveryDate = HelsinkiDateTime.of(LocalDate.of(2025, 3, 30), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        assertEquals(
            deliveryDate.toLocalDate().toString(),
            getNekkuJobs(db).single().date.toString(),
        )
    }

    @Test
    fun `specify meal order jobs are only planned for dates within the nekku customer weekday mapping`() {

        val client = TestNekkuClient(customers = weekdayOnlyTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                operationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // seed all three delivery dates of the Tuesday run, so the planner would plan them all
        // if it did not filter
        val saturday = LocalDate.of(2025, 3, 29)
        val sunday = LocalDate.of(2025, 3, 30)
        val monday = LocalDate.of(2025, 3, 31)
        db.transaction { tx ->
            listOf(saturday, sunday, monday).forEach {
                tx.setNekkuReportOrderErrorReport(group.id, it, "seeded failure", now)
            }
        }

        // Tuesday: the deadline for all three seeded delivery dates
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 25), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        // the customer takes orders on MON-FRI only, so the weekend delivery dates are dropped
        assertEquals(monday.toString(), getNekkuJobs(db).single().date.toString())
    }

    @Test
    fun `specify meal order jobs are not planned for dates before the group is valid`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                operationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        // the group only becomes valid on the Sunday: the open group lookup covers the whole
        // delivery date range, so only the per-date validity check can drop the Saturday
        val sunday = LocalDate.of(2025, 3, 30)
        val group =
            DevDaycareGroup(
                daycareId = daycare.id,
                nekkuCustomerNumber = "2501K6089",
                startDate = sunday,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        val saturday = LocalDate.of(2025, 3, 29)
        val monday = LocalDate.of(2025, 3, 31)
        db.transaction { tx ->
            listOf(saturday, sunday, monday).forEach {
                tx.setNekkuReportOrderErrorReport(group.id, it, "seeded failure", now)
            }
        }

        // Tuesday: the deadline for all three seeded delivery dates
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 25), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        assertEquals(listOf(sunday, monday), getNekkuJobs(db).map { it.date }.sorted())
    }

    @Test
    fun `a single specify run plans jobs for every delivery date whose deadline is that day`() {

        val client = TestNekkuClient(customers = basicTestClientCustomers)
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                // closed on Saturdays
                operationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        null,
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }

        // Tuesday is the deadline for Saturday, Sunday and the following Monday alike
        val saturday = LocalDate.of(2025, 3, 29)
        val sunday = LocalDate.of(2025, 3, 30)
        val monday = LocalDate.of(2025, 3, 31)
        db.transaction { tx ->
            listOf(saturday, sunday, monday).forEach {
                tx.setNekkuReportOrderErrorReport(group.id, it, "seeded failure", now)
            }
        }

        // Tuesday
        val now = HelsinkiDateTime.of(LocalDate.of(2025, 3, 25), LocalTime.of(2, 25))

        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, now)

        // the group is not open on the Saturday, so only the other two are specified
        assertEquals(listOf(sunday, monday), getNekkuJobs(db).map { it.date }.sorted())
    }

    @Test
    fun `Send Nekku orders with known reservations`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                    // Breakfast only on Tuesday
                    DevReservation(
                        childId = child.id,
                        date = tuesday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(9, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 1, null),
                                NekkuClient.Item("31000011", 1, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000010", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Add Nekku order info to Nekku report`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        db.transaction { tx ->
            val nekkuOrderReportResult = tx.getNekkuOrderReport(daycare.id, group.id, monday)

            assertEquals(
                setOf(
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000010",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        null,
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000011",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        null,
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000012",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        null,
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                ),
                nekkuOrderReportResult.toSet(),
            )
        }
    }

    @Test
    fun `Add Nekku order info to Nekku report if there is an error in the order`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6089",
                            "Ahvenojan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(
                                        NekkuCustomerApiWeekday.WEDNESDAY,
                                        NekkuCustomerApiWeekday.THURSDAY,
                                        NekkuCustomerApiWeekday.FRIDAY,
                                        NekkuCustomerApiWeekday.SATURDAY,
                                        NekkuCustomerApiWeekday.SUNDAY,
                                        NekkuCustomerApiWeekday.WEEKDAYHOLIDAY,
                                    ),
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForErrorOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        assertThrows<RuntimeException> {
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                monday,
                asyncJobRunner,
                now,
                remainingAttempts = 2,
                orderFreeze = null,
            )
        }

        db.read { tx ->
            assertEquals(
                listOf(
                    "Could not find any customer with given date: MONDAY groupId=${group.id} (retry in one hour, 2 attempts left)",
                ),
                tx.getNekkuOrderReport(daycare.id, group.id, monday).map { it.nekkuOrderInfo },
            )
        }

        assertThrows<RuntimeException> {
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                monday,
                asyncJobRunner,
                now,
                remainingAttempts = 0,
                orderFreeze = null,
            )
        }

        db.transaction { tx ->
            val nekkuOrderReportResult = tx.getNekkuOrderReport(daycare.id, group.id, monday)

            assertEquals(
                setOf(
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "",
                        0,
                        null,
                        null,
                        null,
                        "Could not find any customer with given date: MONDAY groupId=${group.id}",
                        now,
                    ),
                ),
                nekkuOrderReportResult.toSet(),
            )
        }
    }

    @Test
    fun `Send Nekku orders with known reservations and remove 10prcent of normal orders`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                nekkuOrderReductionPercentage = 10,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent

        val children =
            listOf(
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            children.map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                listOf(
                        // Two meals on Monday
                        DevReservation(
                            childId = child.id,
                            date = monday,
                            startTime = LocalTime.of(8, 0),
                            endTime = LocalTime.of(12, 0),
                            createdBy = employee.evakaUserId,
                        ),
                        // Breakfast only on Tuesday
                        DevReservation(
                            childId = child.id,
                            date = tuesday,
                            startTime = LocalTime.of(8, 0),
                            endTime = LocalTime.of(9, 0),
                            createdBy = employee.evakaUserId,
                        ),
                    )
                    .forEach { tx.insert(it) }
            }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 9, null),
                                NekkuClient.Item("31000011", 9, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000010", 9, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Send Nekku orders with known reservations and remove unit specific percentage of normal orders`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare1 =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                nekkuOrderReductionPercentage = 10,
            )
        val daycare2 =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                nekkuOrderReductionPercentage = 20,
            )
        val group1 = DevDaycareGroup(daycareId = daycare1.id, nekkuCustomerNumber = "2501K6089")
        val group2 = DevDaycareGroup(daycareId = daycare2.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent

        val children1 =
            listOf(
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
            )
        val children2 =
            listOf(
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare1)
            tx.insert(daycare2)
            tx.insert(group1)
            tx.insert(group2)
            tx.insert(employee)
            children1.map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare1.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group1.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                // Two meals on Monday
                tx.insert(
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }

            children2.map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare2.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group2.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                // Two meals on Monday
                tx.insert(
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group1.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group2.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group1.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 9, null),
                                NekkuClient.Item("31000011", 9, null),
                            ),
                            group1.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group2.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 8, null),
                                NekkuClient.Item("31000011", 8, null),
                            ),
                            group2.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `10percnt deduction does not remove any vegan or vegetable diets`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                nekkuOrderReductionPercentage = 10,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent

        val children =
            listOf(
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
                DevPerson(),
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            children.map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(DevChild(id = child.id, nekkuDiet = NekkuProductMealType.VEGETABLE))
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                listOf(
                        // Two meals on Monday
                        DevReservation(
                            childId = child.id,
                            date = monday,
                            startTime = LocalTime.of(8, 0),
                            endTime = LocalTime.of(12, 0),
                            createdBy = employee.evakaUserId,
                        ),
                        // Breakfast only on Tuesday
                        DevReservation(
                            childId = child.id,
                            date = tuesday,
                            startTime = LocalTime.of(8, 0),
                            endTime = LocalTime.of(9, 0),
                            createdBy = employee.evakaUserId,
                        ),
                    )
                    .forEach { tx.insert(it) }
            }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000014", 10, null),
                                NekkuClient.Item("31000015", 10, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000014", 10, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Combined breakfast and lunch is ordered even if child is not eating breakfast`() {

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6090",
                            "Apporan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(
                                        NekkuCustomerApiWeekday.MONDAY,
                                        NekkuCustomerApiWeekday.TUESDAY,
                                        NekkuCustomerApiWeekday.WEDNESDAY,
                                        NekkuCustomerApiWeekday.THURSDAY,
                                        NekkuCustomerApiWeekday.FRIDAY,
                                        NekkuCustomerApiWeekday.SATURDAY,
                                        NekkuCustomerApiWeekday.SUNDAY,
                                        NekkuCustomerApiWeekday.WEEKDAYHOLIDAY,
                                    ),
                                    "50-99-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                DevChild(id = child.id, participatesInBreakfast = false),
            ) // child does not eat breakfast
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                    // Breakfast only on Tuesday
                    DevReservation(
                        childId = child.id,
                        date = tuesday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(9, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000018", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Breakfast is deducted from meals if child is not eating breakfast according to child details`() {

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                DevChild(id = child.id, participatesInBreakfast = false),
            ) // child does not eat breakfast
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000011", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Send Nekku orders with different meal types`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(DevChild(id = child.id, nekkuDiet = NekkuProductMealType.VEGETABLE))
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Three meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                    // Breakfast only on Tuesday
                    DevReservation(
                        childId = child.id,
                        date = tuesday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(9, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000014", 1, null),
                                NekkuClient.Item("31000015", 1, null),
                                NekkuClient.Item("31000016", 1, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000014", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Send Nekku orders with 2 children without reservations uses default meal amounts`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()
        val child2 = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            tx.insert(child2, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child2.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 2, null),
                                NekkuClient.Item("31000011", 2, null),
                                NekkuClient.Item("31000012", 2, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 2, null),
                                NekkuClient.Item("31000011", 2, null),
                                NekkuClient.Item("31000012", 2, null),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Nekku order items are not generated if child is absent`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Child is absent, so no meals on Monday
                    DevAbsence(
                        childId = child.id,
                        date = monday,
                        absenceType = AbsenceType.PLANNED_ABSENCE,
                        absenceCategory = AbsenceCategory.BILLABLE,
                        modifiedBy = employee.evakaUserId,
                        modifiedAt = HelsinkiDateTime.now(),
                    ),
                    // Child is absent, so no meals on Tuesday
                    DevAbsence(
                        childId = child.id,
                        date = tuesday,
                        absenceType = AbsenceType.PLANNED_ABSENCE,
                        absenceCategory = AbsenceCategory.BILLABLE,
                        modifiedBy = employee.evakaUserId,
                        modifiedAt = HelsinkiDateTime.now(),
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            emptyList(),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            emptyList(),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Send Nekku orders with different size customers`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6090",
                            "Apporan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(
                                        NekkuCustomerApiWeekday.MONDAY,
                                        NekkuCustomerApiWeekday.TUESDAY,
                                        NekkuCustomerApiWeekday.WEDNESDAY,
                                        NekkuCustomerApiWeekday.THURSDAY,
                                        NekkuCustomerApiWeekday.FRIDAY,
                                        NekkuCustomerApiWeekday.SATURDAY,
                                        NekkuCustomerApiWeekday.SUNDAY,
                                        NekkuCustomerApiWeekday.WEEKDAYHOLIDAY,
                                    ),
                                    "50-99-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                    // Breakfast only on Tuesday
                    DevReservation(
                        childId = child.id,
                        date = tuesday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(9, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000018", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000018", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Order is not done if customer has not set a weekday in Nekku`() {
        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // First create all of the basic backgrounds like
        // Customer numbers
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6089",
                            "Ahvenojan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(NekkuCustomerApiWeekday.TUESDAY),
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )
        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)
        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = tuesday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                }
            listOf(
                    // Two meals on Monday
                    DevReservation(
                        childId = child.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(12, 0),
                        createdBy = employee.evakaUserId,
                    ),
                    // Breakfast only on Tuesday
                    DevReservation(
                        childId = child.id,
                        date = tuesday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(9, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
                .forEach { tx.insert(it) }
        }

        assertThrows<RuntimeException> {
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                monday,
                asyncJobRunner,
                now,
                remainingAttempts = 0,
                orderFreeze = null,
            )
        }
        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            tuesday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            tuesday.toString(),
                            "2501K6089",
                            group.id.toString(),
                            listOf(NekkuClient.Item("31000010", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `Should order meals with special diets`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        // Children with placements in the group and they are not absent
        // two children with no special diets
        // two children with mixed diet and special diets
        // one child with mixed diet and another special diet
        // two children with vegetable diet and special diets

        val mixedChild1 = DevPerson()
        val mixedChild2 = DevPerson()
        val mixedSpecial1Child1 = DevPerson()
        val mixedSpecial1Child2 = DevPerson()
        val mixedSpecial2Child1 = DevPerson()
        val vegetableSpecialChild1 = DevPerson()
        val vegetableSpecialChild2 = DevPerson()
        val allChildren =
            listOf(
                mixedChild1,
                mixedChild2,
                mixedSpecial1Child1,
                mixedSpecial1Child2,
                mixedSpecial2Child1,
                vegetableSpecialChild1,
                vegetableSpecialChild2,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            allChildren.forEach {
                tx.insert(it, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = it.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                tx.insert(
                    // Three meals on Monday
                    DevReservation(
                        childId = it.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }

            tx.insert(
                DevChild(
                    id = vegetableSpecialChild1.id,
                    nekkuDiet = NekkuProductMealType.VEGETABLE,
                ),
            )
            tx.insert(
                DevChild(
                    id = vegetableSpecialChild2.id,
                    nekkuDiet = NekkuProductMealType.VEGETABLE,
                ),
            )
        }

        insertNekkuSpecialDietChoice(
            db,
            mixedSpecial1Child1.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedSpecial1Child1.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Luontaisesti gluteeniton ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedSpecial1Child2.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Luontaisesti gluteeniton ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedSpecial1Child2.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedSpecial2Child1.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Kananmunaton ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            vegetableSpecialChild1.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )
        insertNekkuSpecialDietChoice(
            db,
            vegetableSpecialChild2.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item("31000010", 2, null),
                                NekkuClient.Item("31000011", 2, null),
                                NekkuClient.Item("31000012", 2, null),
                                NekkuClient.Item(
                                    "31000020",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Luontaisesti gluteeniton ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Luontaisesti gluteeniton ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Luontaisesti gluteeniton ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000020",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Kananmunaton ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Kananmunaton ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Kananmunaton ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000023",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000024",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000025",
                                    2,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön",
                                        ),
                                    ),
                                ),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `should have additional under one year old diet ordered for under one year olds`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        val mixedBaby = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactose = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithOtherSpecialDiet = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactoseAndAnotherSpecialDiet =
            DevPerson(dateOfBirth = monday.minusMonths(6))
        val allChildren =
            listOf(
                mixedBaby,
                mixedBabyWithoutLactose,
                mixedBabyWithOtherSpecialDiet,
                mixedBabyWithoutLactoseAndAnotherSpecialDiet,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            allChildren.forEach {
                tx.insert(it, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = it.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                tx.insert(
                    // Three meals on Monday
                    DevReservation(
                        childId = it.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }
        }

        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactose.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithOtherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(
                                NekkuClient.Item(
                                    "31000020",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000020",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000020",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000020",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000021",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                                NekkuClient.Item(
                                    "31000022",
                                    1,
                                    setOf(
                                        NekkuClient.ProductOption(
                                            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
                                            "Pähkinätön, Alle 1-vuotiaan ruokavalio",
                                        ),
                                        NekkuClient.ProductOption(
                                            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
                                            "Laktoositon ruokavalio",
                                        ),
                                    ),
                                ),
                            ),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `should skip meals for which no product is found`() {
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6090",
                            "Ahvenojan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(
                                        NekkuCustomerApiWeekday.MONDAY,
                                        NekkuCustomerApiWeekday.TUESDAY,
                                        NekkuCustomerApiWeekday.WEDNESDAY,
                                        NekkuCustomerApiWeekday.THURSDAY,
                                        NekkuCustomerApiWeekday.FRIDAY,
                                        NekkuCustomerApiWeekday.SATURDAY,
                                        NekkuCustomerApiWeekday.SUNDAY,
                                        NekkuCustomerApiWeekday.WEEKDAYHOLIDAY,
                                    ),
                                    "palveluovelle",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts =
                    listOf(
                        NekkuApiProduct(
                            "Palvelu ovelle lounas 1",
                            "310000030",
                            "",
                            listOf("palveluovelle"),
                            listOf(NekkuApiProductMealTime.LUNCH),
                        ),
                        NekkuApiProduct(
                            "Palvelu ovelle päivällinen 1",
                            "310000031",
                            "",
                            listOf("palveluovelle"),
                            listOf(NekkuApiProductMealTime.DINNER),
                        ),
                    ),
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 14)

        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = monday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = monday,
                        ),
                    )
                }
            tx.insert(
                // Three meals on Monday
                DevReservation(
                    childId = child.id,
                    date = monday,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertOrdersListEquals(
            listOf(
                NekkuClient.NekkuOrders(
                    listOf(
                        NekkuClient.NekkuOrder(
                            monday.toString(),
                            "2501K6090",
                            group.id.toString(),
                            listOf(NekkuClient.Item("310000030", 1, null)),
                            group.name,
                        ),
                    ),
                    dryRun = false,
                ),
            ),
            client.orders,
        )
    }

    @Test
    fun `should not make weekly orders for days when unit or group is not open`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 7)
        val tuesday = LocalDate.of(2025, 4, 8)
        val wednesday = LocalDate.of(2025, 4, 9)
        val thursday = LocalDate.of(2025, 4, 10)
        val friday = LocalDate.of(2025, 4, 11)
        val allDays = listOf(monday, tuesday, wednesday, thursday, friday)

        // Daycare with groups
        val area = DevCareArea()
        val daycareOpenThroughWeek =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val daycareOpensDuringWeek =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                openingDate = wednesday,
            )
        val daycareClosesDuringWeek =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                closingDate = wednesday,
            )

        val groupOpenThroughWeek =
            DevDaycareGroup(
                daycareId = daycareOpenThroughWeek.id,
                nekkuCustomerNumber = "2501K6089",
            )
        val groupOpensDuringWeek =
            DevDaycareGroup(
                daycareId = daycareOpenThroughWeek.id,
                nekkuCustomerNumber = "2501K6089",
                startDate = wednesday,
            )
        val groupClosesDuringWeek =
            DevDaycareGroup(
                daycareId = daycareOpenThroughWeek.id,
                nekkuCustomerNumber = "2501K6089",
                endDate = wednesday,
            )
        val groupInOpeningDaycare =
            DevDaycareGroup(
                daycareId = daycareOpensDuringWeek.id,
                nekkuCustomerNumber = "2501K6089",
                startDate = wednesday,
            )
        val groupInClosingDaycare =
            DevDaycareGroup(
                daycareId = daycareClosesDuringWeek.id,
                nekkuCustomerNumber = "2501K6089",
                endDate = wednesday,
            )

        val allGroups =
            listOf(
                groupOpenThroughWeek,
                groupOpensDuringWeek,
                groupClosesDuringWeek,
                groupInOpeningDaycare,
                groupInClosingDaycare,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycareOpenThroughWeek)
            tx.insert(daycareOpensDuringWeek)
            tx.insert(daycareClosesDuringWeek)
            tx.insert(groupOpenThroughWeek)
            tx.insert(groupOpensDuringWeek)
            tx.insert(groupClosesDuringWeek)
            tx.insert(groupInOpeningDaycare)
            tx.insert(groupInClosingDaycare)

            allGroups.map { group ->
                val childInGroup = DevPerson()
                tx.insert(childInGroup, DevPersonType.CHILD)

                val startDate = if (group.startDate > monday) group.startDate else monday
                val groupEndDate = group.endDate
                val endDate: LocalDate = if (groupEndDate != null) groupEndDate else friday

                tx.insert(
                        DevPlacement(
                            childId = childInGroup.id,
                            unitId = group.daycareId,
                            startDate = startDate,
                            endDate = endDate,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = startDate,
                                endDate = endDate,
                            ),
                        )
                    }
            }
        }

        val expectedOrders =
            mapOf(
                groupOpenThroughWeek.id to allDays,
                groupOpensDuringWeek.id to listOf(wednesday, thursday, friday),
                groupClosesDuringWeek.id to listOf(monday, tuesday, wednesday),
                groupInOpeningDaycare.id to listOf(wednesday, thursday, friday),
                groupInClosingDaycare.id to listOf(monday, tuesday, wednesday),
            )

        planNekkuWeeklyOrderJobs(
            db,
            asyncJobRunner,
            HelsinkiDateTime.of(LocalDateTime.of(2025, 3, 20, 12, 34, 56)),
        )
        val plannedJobs = getNekkuJobs(db)

        val expectedJobs = expectedOrders.flatMap { (groupId, days) ->
            days.map { day -> AsyncJob.SendNekkuOrder(groupId, day) }
        }

        assertEquals(expectedJobs.toSet(), plannedJobs.toSet())
    }

    @Test
    fun `should make day-before orders for groups that open on or end before their next operating day`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                openingDate = LocalDate.of(2025, 1, 1),
                operationTimes =
                    listOf(
                        null,
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        null,
                        null,
                    ),
            )
        val openingGroup =
            DevDaycareGroup(
                daycareId = daycare.id,
                startDate = LocalDate.of(2025, 6, 30),
                nekkuCustomerNumber = "2501K6089",
            )
        // The group ends on Friday, but an order for the next operating day, Tuesday, was sent
        // before the end date was set
        val endingGroup =
            DevDaycareGroup(
                daycareId = daycare.id,
                startDate = LocalDate.of(2025, 6, 2),
                endDate = LocalDate.of(2025, 6, 27),
                nekkuCustomerNumber = "2501K6089",
            )
        val openingGroupChild = DevPerson()
        val endingGroupChild = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(openingGroup)
            tx.insert(endingGroup)
            listOf(
                    Triple(openingGroupChild, openingGroup, LocalDate.of(2025, 6, 30)),
                    Triple(endingGroupChild, endingGroup, LocalDate.of(2025, 6, 2)),
                )
                .forEach { (child, group, placementStart) ->
                    tx.insert(child, DevPersonType.CHILD)
                    tx.insert(
                            DevPlacement(
                                childId = child.id,
                                unitId = group.daycareId,
                                startDate = placementStart,
                                endDate = LocalDate.of(2025, 7, 4),
                            ),
                        )
                        .also { placementId ->
                            tx.insert(
                                DevDaycareGroupPlacement(
                                    daycarePlacementId = placementId,
                                    daycareGroupId = group.id,
                                    startDate = placementStart,
                                    endDate = LocalDate.of(2025, 7, 4),
                                ),
                            )
                        }
                }
        }

        listOf(openingGroup, endingGroup).forEach { group ->
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                LocalDate.of(2025, 7, 1),
                asyncJobRunner,
                now,
                remainingAttempts = 3,
                orderFreeze = null,
            )
        }

        planNekkuDayBeforeOrderJobs(
            db,
            asyncJobRunner,
            HelsinkiDateTime.of(LocalDate.of(2025, 6, 27), LocalTime.of(12, 34, 56)),
        )

        assertEquals(
            setOf(
                AsyncJob.SendNekkuOrder(openingGroup.id, LocalDate.of(2025, 7, 1)),
                AsyncJob.SendNekkuOrder(endingGroup.id, LocalDate.of(2025, 7, 1)),
            ),
            getNekkuJobs(db).toSet(),
        )
    }

    @Test
    fun `should send a warning email to the unit manager when an order for a group fails`() {

        val client =
            FailingNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare = DevDaycare(areaId = area.id)
        val group =
            DevDaycareGroup(
                daycareId = daycare.id,
                name = "Testiryhmä",
                nekkuCustomerNumber = "2501K6089",
            )
        val employee = DevEmployee(email = "supervisor@city.fi")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee, mapOf(daycare.id to UserRole.UNIT_SUPERVISOR))
        }

        assertThrows<RuntimeException> {
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                LocalDate.of(2025, 5, 5),
                asyncJobRunner,
                now,
                remainingAttempts = 0,
                orderFreeze = null,
            )
        }

        asyncJobRunner.runPendingJobsSync(MockEvakaClock(now))

        val expectedContent =
            """
            Ryhmän Testiryhmä Nekku-tilaus päivälle 05.05.2025 epäonnistui

            Virheilmoitus: Test failure
            """
                .trimIndent()

        assertEquals(1, MockEmailClient.emails.size)
        assertEquals(
            listOf("supervisor@city.fi" to expectedContent),
            MockEmailClient.emails.map { it.toAddress to it.content.text },
        )
    }

    @Test
    fun `should not send warning email when there are remaining attempts`() {
        val client =
            FailingNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare = DevDaycare(areaId = area.id)
        val group =
            DevDaycareGroup(
                daycareId = daycare.id,
                name = "Testiryhmä",
                nekkuCustomerNumber = "2501K6089",
            )
        val employee = DevEmployee(email = "supervisor@city.fi")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee, mapOf(daycare.id to UserRole.UNIT_SUPERVISOR))
        }

        assertThrows<RuntimeException> {
            createAndSendNekkuOrder(
                client,
                db,
                group.id,
                LocalDate.of(2025, 5, 5),
                asyncJobRunner,
                now,
                remainingAttempts = 2,
                orderFreeze = null,
            )
        }

        asyncJobRunner.runPendingJobsSync(MockEvakaClock(now))

        assertEquals(0, MockEmailClient.emails.size)
    }

    @Test
    fun `should not make weekly orders for operating days on weekends or weekday holidays if prohibited in unit data`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 28)
        val sunday = LocalDate.of(2025, 5, 4)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
                shiftCareOpenOnHolidays = true,
                nekkuNoWeekendMealOrders = true,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")

        val child = DevPerson()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            tx.insert(child, DevPersonType.CHILD)
            tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = monday,
                        endDate = sunday,
                    ),
                )
                .also { placementId ->
                    tx.insert(
                        DevDaycareGroupPlacement(
                            daycarePlacementId = placementId,
                            daycareGroupId = group.id,
                            startDate = monday,
                            endDate = sunday,
                        ),
                    )
                }
        }

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 4, 10), LocalTime.of(2, 25))

        planNekkuWeeklyOrderJobs(db, asyncJobRunner, now)

        assertEquals(4, getNekkuJobs(db).count())
    }

    @Test
    fun `Should not make weekly order for weekends for children who are not in extended care in extended care units`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 28)
        val sunday = LocalDate.of(2025, 5, 4)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
                shiftCareOpenOnHolidays = true,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        val extendedCareChild1 = DevPerson()
        val extendedCareChild2 = DevPerson()
        val notInExtendedCareChild = DevPerson()

        db.transaction { tx -> tx.insertServiceNeedOptions() }

        val serviceNeedOptionId = getServiceNeedOptionId(db, "Kokopäiväinen")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)

            listOf(extendedCareChild1, extendedCareChild2, notInExtendedCareChild).map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = sunday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = sunday,
                            ),
                        )
                        tx.insert(
                            DevServiceNeed(
                                placementId = placementId,
                                startDate = monday,
                                endDate = sunday,
                                confirmedBy = employee.evakaUserId,
                                optionId = serviceNeedOptionId,
                                shiftCare =
                                    if (child != notInExtendedCareChild) ShiftCareType.FULL
                                    else ShiftCareType.NONE,
                            ),
                        )
                    }
            }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            sunday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertEquals(1, client.orders.size)
        val order = client.orders.first()
        assertEquals(2, order.orders.first().items.first().quantity)
    }

    @Test
    fun `Should not cause an error for missing Nekku customer number for weekend for a shift care unit if the group has no shift care children`() {
        val client =
            TestNekkuClient(
                customers =
                    listOf(
                        NekkuApiCustomer(
                            "2501K6089",
                            "Ahvenojan päiväkoti",
                            "Varhaiskasvatus",
                            listOf(
                                CustomerApiType(
                                    listOf(
                                        NekkuCustomerApiWeekday.MONDAY,
                                        NekkuCustomerApiWeekday.TUESDAY,
                                        NekkuCustomerApiWeekday.WEDNESDAY,
                                        NekkuCustomerApiWeekday.THURSDAY,
                                        NekkuCustomerApiWeekday.FRIDAY,
                                    ),
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 28)
        val sunday = LocalDate.of(2025, 5, 4)

        val area = DevCareArea()

        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                shiftCareOperationTimes =
                    listOf(
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                        TimeRange(LocalTime.parse("00:00"), LocalTime.parse("23:59")),
                    ),
                shiftCareOpenOnHolidays = true,
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        val child1 = DevPerson()
        val child2 = DevPerson()
        val child3 = DevPerson()

        db.transaction { tx -> tx.insertServiceNeedOptions() }

        val serviceNeedOptionId = getServiceNeedOptionId(db, "Kokopäiväinen")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)

            listOf(child1, child2, child3).map { child ->
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = sunday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = sunday,
                            ),
                        )
                        tx.insert(
                            DevServiceNeed(
                                placementId = placementId,
                                startDate = monday,
                                endDate = sunday,
                                confirmedBy = employee.evakaUserId,
                                optionId = serviceNeedOptionId,
                                shiftCare = ShiftCareType.NONE,
                            ),
                        )
                    }
            }
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            sunday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        assertEquals(0, client.orders.size)

        assertEquals(0, db.read { tx -> tx.getNekkuOrderReport(daycare.id, group.id, sunday) }.size)
    }

    @Test
    fun `should deduct meals if required by a unit wide calendar event when children do not have reservations`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = null,
                childId = null,
            )

        db.transaction { tx ->
            tx.insert(event)
            tx.insert(attendee)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.forEach { assertNotEquals("31000011", it.sku) }
    }

    @Test
    fun `should deduct meals if required by a unit wide calendar event when children do have reservations`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = null,
                childId = null,
            )

        db.transaction { tx ->
            children.map { child ->
                val reservation =
                    DevReservation(
                        childId = child.id,
                        date = monday.plusDays(2),
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    )
                tx.insert(reservation)
            }

            tx.insert(event)
            tx.insert(attendee)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.forEach { assertNotEquals("31000011", it.sku) }
    }

    @Test
    fun `should deduct meals if required by a group wide calendar event when children do not have reservations`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = null,
            )

        db.transaction { tx ->
            tx.insert(event)
            tx.insert(attendee)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.forEach { assertNotEquals("31000011", it.sku) }
    }

    @Test
    fun `should deduct meals if required by a group wide calendar event when children do have reservations`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = null,
            )

        db.transaction { tx ->
            children.map { child ->
                val reservation =
                    DevReservation(
                        childId = child.id,
                        date = monday.plusDays(2),
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    )
                tx.insert(reservation)
            }

            tx.insert(event)
            tx.insert(attendee)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.forEach { assertNotEquals("31000011", it.sku) }
    }

    @Test
    fun `should deduct meals if required by a child specific calendar event when children do not have reservations`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee1 =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = children.get(0).id,
            )
        val attendee2 =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = children.get(1).id,
            )

        db.transaction { tx ->
            children.map { child ->
                val reservation =
                    DevReservation(
                        childId = child.id,
                        date = monday.plusDays(2),
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    )
                tx.insert(reservation)
            }

            tx.insert(event)
            tx.insert(attendee1)
            tx.insert(attendee2)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.filter { it.sku == "31000011" }.forEach { assertEquals(1, it.quantity) }
    }

    @Test
    fun `should deduct meals if required by a child specific calendar event when children do have reservations`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val attendee1 =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = children.get(0).id,
            )
        val attendee2 =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = children.get(1).id,
            )

        db.transaction { tx ->
            children.map { child ->
                val reservation =
                    DevReservation(
                        childId = child.id,
                        date = monday.plusDays(2),
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    )
                tx.insert(reservation)
            }

            tx.insert(event)
            tx.insert(attendee1)
            tx.insert(attendee2)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        order.items.filter { it.sku == "31000011" }.forEach { assertEquals(1, it.quantity) }
    }

    @Test
    fun `should combine meal reductions from calendar events`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientCustomers,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 5, 12)
        val sunday = LocalDate.of(2025, 5, 18)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6089")
        val employee = DevEmployee()

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
        }

        val children = createChildrenWithGroupPlacement(db, daycare.id, group.id, monday, sunday, 3)

        val event1 =
            DevCalendarEvent(
                title = "Testitapaus",
                description = "Testausta",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.LUNCH),
            )
        val event2 =
            DevCalendarEvent(
                title = "Outo tapaus",
                description = "Kaikkea sitä",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.SNACK),
            )
        val event3 =
            DevCalendarEvent(
                title = "Henk. koht. tapaus",
                description = "Yksityistä",
                period = monday.plusDays(2).toFiniteDateRange(),
                modifiedAt =
                    HelsinkiDateTime.of(LocalDate.of(2025, 5, 2), LocalTime.of(12, 34, 56)),
                modifiedBy = employee.evakaUserId,
                eventType = CalendarEventType.DAYCARE_EVENT,
                nekkuUnorderedMeals = listOf(NekkuProductMealTime.BREAKFAST),
            )
        val attendee1 =
            DevCalendarEventAttendee(
                calendarEventId = event1.id,
                unitId = daycare.id,
                groupId = null,
                childId = null,
            )
        val attendee2 =
            DevCalendarEventAttendee(
                calendarEventId = event2.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = null,
            )
        val attendee3 =
            DevCalendarEventAttendee(
                calendarEventId = event3.id,
                unitId = daycare.id,
                groupId = group.id,
                childId = children.get(0).id,
            )

        db.transaction { tx ->
            children.map { child ->
                val reservation =
                    DevReservation(
                        childId = child.id,
                        date = monday.plusDays(2),
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    )
                tx.insert(reservation)
            }

            tx.insert(event1)
            tx.insert(event2)
            tx.insert(event3)
            tx.insert(attendee1)
            tx.insert(attendee2)
            tx.insert(attendee3)
        }

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday.plusDays(2),
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        val order = client.orders.first().orders.first()
        assertEquals(1, order.items.size)
        assertEquals("31000010", order.items.first().sku)
        assertEquals(2, order.items.first().quantity)
    }

    @Test
    fun `Make sure that Nekku order is stored in database`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        val mixedBaby = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactose = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithOtherSpecialDiet = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactoseAndAnotherSpecialDiet =
            DevPerson(dateOfBirth = monday.minusMonths(6))
        val allChildren =
            listOf(
                mixedBaby,
                mixedBabyWithoutLactose,
                mixedBabyWithOtherSpecialDiet,
                mixedBabyWithoutLactoseAndAnotherSpecialDiet,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            allChildren.forEach {
                tx.insert(it, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = it.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                tx.insert(
                    // Three meals on Monday
                    DevReservation(
                        childId = it.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }
        }

        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactose.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithOtherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        db.transaction { tx ->
            val nekkuOrderReportResult = tx.getNekkuOrderReport(daycare.id, group.id, monday)

            assertEquals(
                setOf(
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                ),
                nekkuOrderReportResult.toSet(),
            )
        }
    }

    @Test
    fun `Specifying order for next day removes old order and adds new order to database`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val monday = LocalDate.of(2025, 4, 14)
        val tuesday = LocalDate.of(2025, 4, 15)

        // Daycare with groups
        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")
        val employee = DevEmployee()

        val mixedBaby = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactose = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithOtherSpecialDiet = DevPerson(dateOfBirth = monday.minusMonths(6))
        val mixedBabyWithoutLactoseAndAnotherSpecialDiet =
            DevPerson(dateOfBirth = monday.minusMonths(6))
        val allChildren =
            listOf(
                mixedBaby,
                mixedBabyWithoutLactose,
                mixedBabyWithOtherSpecialDiet,
                mixedBabyWithoutLactoseAndAnotherSpecialDiet,
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            allChildren.forEach {
                tx.insert(it, DevPersonType.CHILD)
                tx.insert(
                        DevPlacement(
                            childId = it.id,
                            unitId = daycare.id,
                            startDate = monday,
                            endDate = tuesday,
                        ),
                    )
                    .also { placementId ->
                        tx.insert(
                            DevDaycareGroupPlacement(
                                daycarePlacementId = placementId,
                                daycareGroupId = group.id,
                                startDate = monday,
                                endDate = tuesday,
                            ),
                        )
                    }
                tx.insert(
                    // Three meals on Monday
                    DevReservation(
                        childId = it.id,
                        date = monday,
                        startTime = LocalTime.of(8, 0),
                        endTime = LocalTime.of(16, 0),
                        createdBy = employee.evakaUserId,
                    ),
                )
            }
        }

        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactose.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithOtherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )
        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactoseAndAnotherSpecialDiet.id,
            "2",
            "17A9ACF0-DE9E-4C07-882E-C8C47351D009",
            "Pähkinätön",
        )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        db.transaction { tx ->
            val nekkuOrderReportResult = tx.getNekkuOrderReport(daycare.id, group.id, monday)

            assertEquals(
                setOf(
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Laktoositon ruokavalio", "Pähkinätön, Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                ),
                nekkuOrderReportResult.toSet(),
            )
        }

        // create specifying order
        // Daycare with groups

        val removedChildren =
            listOf(mixedBabyWithOtherSpecialDiet, mixedBabyWithoutLactoseAndAnotherSpecialDiet)

        db.transaction { tx ->
            removedChildren
                .flatMap {
                    listOf(
                        // Child is absent, so no meals on Monday
                        DevAbsence(
                            childId = it.id,
                            date = monday,
                            absenceType = AbsenceType.PLANNED_ABSENCE,
                            absenceCategory = AbsenceCategory.BILLABLE,
                            modifiedBy = employee.evakaUserId,
                            modifiedAt = HelsinkiDateTime.now(),
                        ),
                        // Child is absent, so no meals on Tuesday
                        DevAbsence(
                            childId = it.id,
                            date = tuesday,
                            absenceType = AbsenceType.PLANNED_ABSENCE,
                            absenceCategory = AbsenceCategory.BILLABLE,
                            modifiedBy = employee.evakaUserId,
                            modifiedAt = HelsinkiDateTime.now(),
                        ),
                    )
                }
                .forEach { tx.insert(it) }
        }

        insertNekkuSpecialDietChoice(
            db,
            mixedBabyWithoutLactose.id,
            "2",
            "AE1FE5FE-9619-4D7A-9043-A6B0C615156B",
            "Laktoositon ruokavalio",
        )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            monday,
            asyncJobRunner,
            now,
            remainingAttempts = 3,
            orderFreeze = null,
        )

        db.transaction { tx ->
            val nekkuOrderReportResult = tx.getNekkuOrderReport(daycare.id, group.id, monday)

            assertEquals(
                setOf(
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000020",
                        1,
                        listOf(NekkuProductMealTime.BREAKFAST),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000021",
                        1,
                        listOf(NekkuProductMealTime.LUNCH),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                    NekkuOrdersReport(
                        monday,
                        daycare.id,
                        group.id,
                        "31000022",
                        1,
                        listOf(NekkuProductMealTime.SNACK),
                        null,
                        listOf("Laktoositon ruokavalio", "Alle 1-vuotiaan ruokavalio"),
                        "Luotu: [12345], Uusittu: [65432]",
                        now,
                    ),
                ),
                nekkuOrderReportResult.toSet(),
            )
        }
    }

    @Test
    fun `should be able to read report rows when an error has been reported`() {

        val area = DevCareArea()
        val daycare = DevDaycare(areaId = area.id)
        val group = DevDaycareGroup(daycareId = daycare.id)

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.setNekkuReportOrderErrorReport(
                group.id,
                LocalDate.now(),
                "Test error",
                HelsinkiDateTime.now(),
            )

            tx.getNekkuReportRows(daycare.id, listOf(group.id), LocalDate.now(), LocalDate.now())
        }
    }

    @Test
    fun `cleaning Nekku order report rows should work`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        // products
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare = DevDaycare(areaId = area.id)
        val group = DevDaycareGroup(daycareId = daycare.id)

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            val products = tx.getNekkuProducts()

            val dates =
                listOf(
                    "2025-05-15",
                    "2025-04-15",
                    "2025-03-15",
                    "2025-02-15",
                    "2025-02-14",
                    "2025-01-15",
                )
            dates.map { date ->
                val order =
                    NekkuClient.NekkuOrders(
                        listOf(
                            NekkuClient.NekkuOrder(
                                date,
                                "2501K6090",
                                group.id.toString(),
                                listOf(NekkuClient.Item("31000010", 42, setOf())),
                                null,
                            ),
                        ),
                        false,
                    )

                tx.setNekkuReportOrderReport(order, group.id, products, "", now)
            }

            tx.cleanNekkuOrderReportRows(LocalDate.of(2025, 2, 15))

            val rows =
                tx.getNekkuReportRows(
                    daycare.id,
                    listOf(group.id),
                    LocalDate.of(2025, 1, 1),
                    LocalDate.of(2025, 5, 31),
                )
            assertEquals(4, rows.size)
        }
    }

    @Test
    fun `an order for a frozen delivery date is not sent again once the freeze has started`() {
        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)
        fetchAndUpdateNekkuProducts(client, db)
        fetchAndUpdateNekkuSpecialDiets(client, db, asyncJobRunner, now)

        val lastFrozenDate = LocalDate.of(2025, 4, 14)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
        }
        createChildrenWithGroupPlacement(
            db,
            daycare.id,
            group.id,
            lastFrozenDate,
            lastFrozenDate,
            count = 2,
        )

        val beforeFreeze = HelsinkiDateTime.of(LocalDate.of(2025, 4, 8), LocalTime.of(9, 30))
        val duringFreeze = HelsinkiDateTime.of(LocalDate.of(2025, 4, 8), LocalTime.of(10, 0))
        val orderFreeze =
            NekkuOrderFreeze(
                startsAt = duringFreeze,
                deliveryDatesBefore = lastFrozenDate.plusDays(1),
            )

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            lastFrozenDate,
            asyncJobRunner,
            beforeFreeze,
            remainingAttempts = 3,
            orderFreeze,
        )

        val reportBeforeFreeze = db.read { tx ->
            tx.getNekkuOrderReport(daycare.id, group.id, lastFrozenDate)
        }
        assertEquals(listOf(lastFrozenDate.toString()), client.orders.deliveryDates())
        assertNotEquals(emptyList(), reportBeforeFreeze)

        createAndSendNekkuOrder(
            client,
            db,
            group.id,
            lastFrozenDate,
            asyncJobRunner,
            duringFreeze,
            remainingAttempts = 3,
            orderFreeze,
        )

        assertEquals(listOf(lastFrozenDate.toString()), client.orders.deliveryDates())
        assertEquals(
            reportBeforeFreeze,
            db.read { tx -> tx.getNekkuOrderReport(daycare.id, group.id, lastFrozenDate) },
        )
    }

    private fun List<NekkuClient.NekkuOrders>.deliveryDates() = flatMap {
        it.orders
    }
        .map { it.deliveryDate }
}
