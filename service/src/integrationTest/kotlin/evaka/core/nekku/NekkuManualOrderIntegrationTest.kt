// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.nekku

import evaka.core.FullApplicationTest
import evaka.core.shared.GroupId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeRange
import java.time.LocalDate
import java.time.LocalTime
import java.util.*
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class NekkuManualOrderIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>

    @Test
    fun `should throw if a manual order is attempted for today, in the past or after current automatic orders`() {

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
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            assertThrows<BadRequest> {
                planNekkuManualOrderJob(
                    tx,
                    asyncJobRunner,
                    now,
                    group.id,
                    now.toLocalDate().minusDays(1),
                    null,
                )
            }

            assertThrows<BadRequest> {
                planNekkuManualOrderJob(tx, asyncJobRunner, now, group.id, now.toLocalDate(), null)
            }

            assertThrows<BadRequest> {
                planNekkuManualOrderJob(
                    tx,
                    asyncJobRunner,
                    now,
                    group.id,
                    LocalDate.of(2025, 6, 2),
                    null,
                )
            }
        }
    }

    @Test
    fun `should throw when manual order is attempted if group ID is invalid`() {

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            assertThrows<BadRequest> {
                planNekkuManualOrderJob(
                    tx,
                    asyncJobRunner,
                    now,
                    GroupId(UUID.randomUUID()),
                    now.toLocalDate().plusDays(1),
                    null,
                )
            }
        }
    }

    @Test
    fun `should throw when manual order is attempted if the requested date is not an operation day for the group`() {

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
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            assertEquals(
                "notOperationDate",
                assertThrows<BadRequest> {
                        planNekkuManualOrderJob(
                            tx,
                            asyncJobRunner,
                            now,
                            group.id,
                            LocalDate.of(2025, 5, 11),
                            null,
                        )
                    }
                    .errorCode,
            )
        }
    }

    @Test
    fun `should throw when manual order is attempted if the customer has no customer type for the weekday`() {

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

        val area = DevCareArea()
        // Shift care makes Sunday an operation date, so only the customer type can reject it
        val daycare =
            DevDaycare(
                areaId = area.id,
                shiftCareOperationTimes =
                    List(7) { TimeRange(LocalTime.of(6, 0), LocalTime.of(18, 0)) },
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))
        val sunday = LocalDate.of(2025, 5, 11)

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            assertEquals(
                "noCustomerType",
                assertThrows<BadRequest> {
                        planNekkuManualOrderJob(tx, asyncJobRunner, now, group.id, sunday, null)
                    }
                    .errorCode,
            )
        }
    }

    @Test
    fun `should throw when manual order is attempted if group has no customer number`() {

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = null)

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            assertEquals(
                "groupNotOpen",
                assertThrows<BadRequest> {
                        planNekkuManualOrderJob(
                            tx,
                            asyncJobRunner,
                            now,
                            group.id,
                            now.toLocalDate().plusDays(1),
                            null,
                        )
                    }
                    .errorCode,
            )
        }
    }

    @Test
    fun `should throw when manual order is attempted if group or unit has been closed`() {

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
                                    "100-lasta",
                                ),
                            ),
                        ),
                        NekkuApiCustomer(
                            "2501K6091",
                            "Haukipuron päiväkoti",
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
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val closedDaycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
                openingDate = LocalDate.of(2024, 1, 2),
                closingDate = LocalDate.of(2025, 5, 1),
            )
        val groupInClosedDaycare =
            DevDaycareGroup(daycareId = closedDaycare.id, nekkuCustomerNumber = "2501K6090")
        val openDaycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val closedGroupInOpenDaycare =
            DevDaycareGroup(
                daycareId = openDaycare.id,
                nekkuCustomerNumber = "2501K6091",
                endDate = LocalDate.of(2025, 5, 1),
            )

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(closedDaycare)
            tx.insert(openDaycare)
            tx.insert(groupInClosedDaycare)
            tx.insert(closedGroupInOpenDaycare)

            assertThrows<BadRequest> {
                planNekkuManualOrderJob(
                    tx,
                    asyncJobRunner,
                    now,
                    groupInClosedDaycare.id,
                    now.toLocalDate().plusDays(1),
                    null,
                )
            }

            assertThrows<BadRequest> {
                planNekkuManualOrderJob(
                    tx,
                    asyncJobRunner,
                    now,
                    closedGroupInOpenDaycare.id,
                    now.toLocalDate().plusDays(1),
                    null,
                )
            }
        }
    }

    @Test
    fun `manual order should plan weekly order if daycare times have not been locked for the order date`() {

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
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            planNekkuManualOrderJob(
                tx,
                asyncJobRunner,
                now,
                group.id,
                LocalDate.of(2025, 5, 20),
                null,
            )
        }

        assertEquals(1, getNekkuJobs(db).size)
    }

    @Test
    fun `manual order should plan daily order if daycare times have been locked for the order date`() {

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
                                    "100-lasta",
                                ),
                            ),
                        ),
                    ),
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val now = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(12, 34, 52))

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            planNekkuManualOrderJob(
                tx,
                asyncJobRunner,
                now,
                group.id,
                LocalDate.of(2025, 5, 14),
                null,
            )
        }

        assertEquals(1, getNekkuJobs(db).size)
    }

    @Test
    fun `should throw when manual order is attempted for a frozen delivery date`() {

        val client =
            TestNekkuClient(
                customers = basicTestClientWithAnotherCustomerNumber,
                nekkuProducts = nekkuProductsForOrder,
                specialDiets = listOf(getNekkuSpecialDiet()),
            )

        fetchAndUpdateNekkuCustomers(client, db, asyncJobRunner, now)

        val area = DevCareArea()
        val daycare =
            DevDaycare(
                areaId = area.id,
                mealtimeBreakfast = TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 20)),
                mealtimeLunch = TimeRange(LocalTime.of(11, 15), LocalTime.of(11, 45)),
                mealtimeSnack = TimeRange(LocalTime.of(13, 30), LocalTime.of(13, 50)),
            )
        val group = DevDaycareGroup(daycareId = daycare.id, nekkuCustomerNumber = "2501K6090")

        val freezeStart = HelsinkiDateTime.of(LocalDate.of(2025, 5, 7), LocalTime.of(10, 0))
        val lastFrozenDate = LocalDate.of(2025, 5, 14)
        val orderFreeze =
            NekkuOrderFreeze(
                startsAt = freezeStart,
                deliveryDatesBefore = lastFrozenDate.plusDays(1),
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)

            assertEquals(
                "orderFreeze",
                assertThrows<BadRequest> {
                        planNekkuManualOrderJob(
                            tx,
                            asyncJobRunner,
                            freezeStart,
                            group.id,
                            lastFrozenDate,
                            orderFreeze,
                        )
                    }
                    .errorCode,
            )
        }
        assertEquals(emptyList(), getNekkuJobs(db))

        // the same date can still be ordered before the freeze starts
        db.transaction { tx ->
            planNekkuManualOrderJob(
                tx,
                asyncJobRunner,
                freezeStart.minusMinutes(1),
                group.id,
                lastFrozenDate,
                orderFreeze,
            )
        }
        assertEquals(listOf(lastFrozenDate), getNekkuJobs(db).map { it.date })
    }
}
