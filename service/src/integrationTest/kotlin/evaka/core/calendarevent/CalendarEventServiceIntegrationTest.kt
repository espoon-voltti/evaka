// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.calendarevent

import evaka.core.EmailEnv
import evaka.core.FullApplicationTest
import evaka.core.backupcare.BackupCareController
import evaka.core.backupcare.BackupCareUpdateRequest
import evaka.core.backupcare.NewBackupCare
import evaka.core.backupcare.getBackupCaresForChild
import evaka.core.daycare.domain.Language
import evaka.core.emailclient.DiscussionSurveyCreationNotificationData
import evaka.core.emailclient.DiscussionSurveyReservationNotificationData
import evaka.core.emailclient.DiscussionTimeReminderData
import evaka.core.emailclient.Email
import evaka.core.emailclient.EmailContent
import evaka.core.emailclient.IEmailMessageProvider
import evaka.core.emailclient.MockEmailClient
import evaka.core.person.PersonalDataUpdate
import evaka.core.person.insertGuardian
import evaka.core.person.updatePersonalDetails
import evaka.core.placement.GroupTransferRequestBody
import evaka.core.placement.PlacementController
import evaka.core.placement.PlacementControllerCitizen
import evaka.core.placement.PlacementUpdateRequestBody
import evaka.core.placement.TerminatablePlacementType
import evaka.core.shared.CalendarEventId
import evaka.core.shared.CalendarEventTimeId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.GroupId
import evaka.core.shared.HtmlSafe
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.CitizenAuthLevel
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevBackupCare
import evaka.core.shared.dev.DevCalendarEvent
import evaka.core.shared.dev.DevCalendarEventAttendee
import evaka.core.shared.dev.DevCalendarEventTime
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevFosterParent
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.Forbidden
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.RealEvakaClock
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.security.PilotFeature
import evaka.core.webpush.CalendarEventSummary
import evaka.core.webpush.CitizenPushNotification
import evaka.core.webpush.DiscussionTimePushNotificationEvent
import evaka.core.webpush.getPlannedCitizenPushNotifications
import evaka.core.webpush.insertTestCitizenPushSubscription
import evaka.core.webpush.mockWebPushEndpoint
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.groups.Tuple
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class CalendarEventServiceIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired lateinit var calendarEventController: CalendarEventController
    @Autowired lateinit var placementController: PlacementController
    @Autowired lateinit var backupCareController: BackupCareController
    @Autowired lateinit var placementControllerCitizen: PlacementControllerCitizen
    @Autowired lateinit var calendarEventNotificationService: CalendarEventNotificationService
    @Autowired private lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>
    @Autowired private lateinit var emailMessageProvider: IEmailMessageProvider
    @Autowired private lateinit var emailEnv: EmailEnv

    private val area = DevCareArea()
    private val daycare =
        DevDaycare(
            areaId = area.id,
            name = "Test Daycare",
            enabledPilotFeatures =
                setOf(
                    PilotFeature.MESSAGING,
                    PilotFeature.MOBILE,
                    PilotFeature.RESERVATIONS,
                    PilotFeature.PLACEMENT_TERMINATION,
                ),
        )
    private val daycare2 =
        DevDaycare(
            areaId = area.id,
            name = "Test Daycare 2",
            enabledPilotFeatures = setOf(PilotFeature.MESSAGING),
        )
    private val adminEmployee = DevEmployee(roles = setOf(UserRole.ADMIN))
    private val admin = adminEmployee.user
    private val adult1 = DevPerson(firstName = "John", lastName = "Doe")
    private val adult2 =
        DevPerson(firstName = "Joan", lastName = "Doe2", email = "joan.doe@example.com")
    private val adult3 =
        DevPerson(firstName = "Mark", lastName = "Foo", email = "mark.foo@example.com")
    private val child1 =
        DevPerson(firstName = "Ricky", lastName = "Doe", dateOfBirth = LocalDate.of(2017, 6, 1))
    private val child2 =
        DevPerson(firstName = "Micky", lastName = "Doe2", dateOfBirth = LocalDate.of(2016, 3, 1))
    private val child3 =
        DevPerson(firstName = "Hillary", lastName = "Foo", dateOfBirth = LocalDate.of(2018, 9, 1))
    private val child4 =
        DevPerson(firstName = "Maisa", lastName = "Farang", dateOfBirth = LocalDate.of(2019, 3, 2))

    private val guardian = AuthenticatedUser.Citizen(adult1.id, CitizenAuthLevel.STRONG)

    // a monday
    private val today = LocalDate.of(2022, 1, 3)
    private val now = HelsinkiDateTime.of(today, LocalTime.of(12, 0, 0))
    private val clock = MockEvakaClock(now)

    private val group1 = DevDaycareGroup(daycareId = daycare.id, name = "TestGroup1")
    private val group2 = DevDaycareGroup(daycareId = daycare.id, name = "TestGroup2")
    private val unit2Group = DevDaycareGroup(daycareId = daycare2.id)

    private val placementStart = today.minusDays(100)
    private val placementEnd = today.plusDays(100)

    private val placement =
        DevPlacement(
            childId = child1.id,
            unitId = daycare.id,
            startDate = placementStart,
            endDate = placementEnd,
        )
    private val groupPlacement =
        DevDaycareGroupPlacement(
            daycarePlacementId = placement.id,
            daycareGroupId = group1.id,
            startDate = placementStart,
            endDate = placementEnd,
        )

    @BeforeEach
    fun beforeEach() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(daycare2)
            listOf(adult1, adult2, adult3).forEach { tx.insert(it, DevPersonType.ADULT) }
            listOf(child1, child2, child3, child4).forEach { tx.insert(it, DevPersonType.CHILD) }
            tx.insertGuardian(adult1.id, child1.id)
            tx.insert(adminEmployee)
            tx.insert(group1)
            tx.insert(group2)
            tx.insert(unit2Group)

            tx.insert(placement)
            tx.insert(groupPlacement)
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId =
                        tx.insert(
                            DevPlacement(
                                childId = child2.id,
                                unitId = daycare.id,
                                startDate = placementStart,
                                endDate = placementEnd,
                            ),
                        ),
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }
    }

    @Test
    fun `employee can create a calendar event for a unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uwe",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val event =
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(4),
                )[0]

        assertEquals(form.period, event.period)
        assertEquals(form.title, event.title)
        assertEquals(form.description, event.description)
        assertEquals(form.unitId, event.unitId)
        assert(event.groups.isEmpty())
        assert(event.individualChildren.isEmpty())
    }

    @Test
    fun `employee can create a calendar event for a group`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group-wide event",
                description = "gwe",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val event =
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )[0]

        assertEquals(form.period, event.period)
        assertEquals(form.title, event.title)
        assertEquals(form.description, event.description)
        assertEquals(form.unitId, event.unitId)
        assertEquals(group1.id, event.groups.first().id)
        assert(event.individualChildren.isEmpty())
    }

    @Test
    fun `employee can create a calendar event for a child`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val event =
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )[0]

        assertEquals(form.period, event.period)
        assertEquals(form.title, event.title)
        assertEquals(form.description, event.description)
        assertEquals(form.unitId, event.unitId)
        assertEquals(group1.id, event.groups.first().id)
        assertEquals(child1.id, event.individualChildren.first().id)
    }

    @Test
    fun `admin can create unit-wide calendar event with time reservation`() {
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = null,
                    title = "Unit-wide event",
                    description = "uwe",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = event.times.first().id,
                childId = child1.id,
            ),
        )

        val calendarEventTimeId =
            calendarEventController.addCalendarEventTime(
                dbInstance(),
                admin,
                clock,
                event.id,
                CalendarEventTimeForm(
                    date = today.plusDays(3),
                    timeRange = TimeRange(LocalTime.of(8, 40), LocalTime.of(9, 0)),
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = calendarEventTimeId,
                childId = child1.id,
            ),
        )
        calendarEventController.deleteCalendarEventTime(
            dbInstance(),
            admin,
            clock,
            calendarEventTimeId,
        )

        deleteCalendarEvent(event.id)
    }

    @Test
    fun `admin can create group-wide calendar event with time reservation`() {
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to null),
                    title = "Group-wide event",
                    description = "gwe",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = event.times.first().id,
                childId = child1.id,
            ),
        )

        val calendarEventTimeId =
            calendarEventController.addCalendarEventTime(
                dbInstance(),
                admin,
                clock,
                event.id,
                CalendarEventTimeForm(
                    date = today.plusDays(3),
                    timeRange = TimeRange(LocalTime.of(8, 40), LocalTime.of(9, 0)),
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = calendarEventTimeId,
                childId = child1.id,
            ),
        )
        calendarEventController.deleteCalendarEventTime(
            dbInstance(),
            admin,
            clock,
            calendarEventTimeId,
        )

        deleteCalendarEvent(event.id)
    }

    @Test
    fun `admin can create child-specific calendar event with time reservation`() {
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child1.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = event.times.first().id,
                childId = child1.id,
            ),
        )

        val calendarEventTimeId =
            calendarEventController.addCalendarEventTime(
                dbInstance(),
                admin,
                clock,
                event.id,
                CalendarEventTimeForm(
                    date = today.plusDays(3),
                    timeRange = TimeRange(LocalTime.of(8, 40), LocalTime.of(9, 0)),
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = calendarEventTimeId,
                childId = child1.id,
            ),
        )
        calendarEventController.deleteCalendarEventTime(
            dbInstance(),
            admin,
            clock,
            calendarEventTimeId,
        )

        deleteCalendarEvent(event.id)
    }

    @Test
    fun `admin can change group-wide calendar event to child-specific`() {
        val created =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to null),
                    title = "Group-wide event",
                    description = "gwe",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )

        val updateForm =
            CalendarEventUpdateForm(
                title = "Child-specific event",
                description = "cse",
                tree = mapOf(group1.id to setOf(child1.id)),
                nekkuUnorderedMeals = listOf(),
            )
        val updated = updateCalendarEvent(created.id, updateForm)

        assertThat(updated)
            .isEqualTo(
                created.copy(
                    title = updateForm.title,
                    description = updateForm.description,
                    individualChildren =
                        setOf(
                            IndividualChild(
                                child1.id,
                                child1.firstName,
                                child1.lastName,
                                group1.id,
                            ),
                        ),
                ),
            )
    }

    @Test
    fun `admin can remove child with time reservation from attendees`() {
        db.transaction { tx -> tx.insertGuardian(adult1.id, child2.id) }

        val created =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child1.id, child2.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = created.times.first().id,
                childId = child1.id,
            ),
        )
        assertThat(getReservableCalendarEventTimes(created.id, child2.id)).isEmpty()

        val updateForm =
            CalendarEventUpdateForm(
                title = "Child-specific event",
                description = "cse",
                tree = mapOf(group1.id to setOf(child2.id)),
                nekkuUnorderedMeals = listOf(),
            )
        val updated = updateCalendarEvent(created.id, updateForm)
        assertThat(updated)
            .isEqualTo(
                created.copy(
                    title = updateForm.title,
                    description = updateForm.description,
                    individualChildren =
                        setOf(
                            IndividualChild(
                                child2.id,
                                child2.firstName,
                                child2.lastName,
                                group1.id,
                            ),
                        ),
                ),
            )
        assertThat(getReservableCalendarEventTimes(created.id, child2.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
    }

    @Test
    fun `citizen can add calendar event time reservation`() {
        db.transaction { tx -> tx.insertGuardian(adult1.id, child2.id) }

        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child1.id, child2.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )
        val calendarEventTimeId = event.times.first().id

        assertThat(getReservableCalendarEventTimes(event.id, child1.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
        assertThat(getReservableCalendarEventTimes(event.id, child2.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))

        val reservationForm =
            CalendarEventTimeCitizenReservationForm(
                calendarEventTimeId = calendarEventTimeId,
                childId = child1.id,
            )
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            guardian,
            clock,
            reservationForm,
        )
        assertThat(getReservableCalendarEventTimes(event.id, child1.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
        assertThat(getReservableCalendarEventTimes(event.id, child2.id)).isEmpty()
        assertThrows<Conflict> {
            calendarEventController.addCalendarEventTimeReservation(
                dbInstance(),
                guardian,
                clock,
                CalendarEventTimeCitizenReservationForm(
                    calendarEventTimeId = calendarEventTimeId,
                    childId = child2.id,
                ),
            )
        }

        // adding same reservation again is nop
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            guardian,
            clock,
            reservationForm,
        )
        assertThat(getReservableCalendarEventTimes(event.id, child1.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
        assertThat(getReservableCalendarEventTimes(event.id, child2.id)).isEmpty()

        calendarEventController.deleteCalendarEventTimeReservation(
            dbInstance(),
            guardian,
            clock,
            reservationForm.calendarEventTimeId,
            reservationForm.childId,
        )
        assertThat(getReservableCalendarEventTimes(event.id, child1.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
        assertThat(getReservableCalendarEventTimes(event.id, child2.id))
            .extracting({ it.date }, { it.startTime }, { it.endTime })
            .containsExactly(Tuple(today.plusDays(3), LocalTime.of(8, 20), LocalTime.of(8, 40)))
    }

    @Test
    fun `employee can edit a calendar event's title and description`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        this.calendarEventController.modifyCalendarEvent(
            dbInstance(),
            admin,
            clock,
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(4),
                )[0]
                .id,
            CalendarEventUpdateForm(
                title = "Updated title",
                description = "desc, updated",
                nekkuUnorderedMeals = listOf(),
            ),
        )

        val event =
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(4),
                )[0]

        assertEquals("Updated title", event.title)
        assertEquals("desc, updated", event.description)
    }

    @Test
    fun `employee can delete a calendar event`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        this.calendarEventController.deleteCalendarEvent(
            dbInstance(),
            admin,
            clock,
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(4),
                )[0]
                .id,
        )

        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(4),
                )
                .isEmpty(),
        )
    }

    @Test
    fun `citizen sees basic calendar events`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val form2 =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uw",
                period = FiniteDateRange(today.plusDays(1), today.plusDays(1)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form2)

        val form3 =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group event",
                description = "gw",
                period = FiniteDateRange(today.plusDays(1), today.plusDays(1)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form3)

        val guardianEvents =
            this.calendarEventController.getCitizenCalendarEvents(
                dbInstance(),
                guardian,
                clock,
                today,
                today.plusDays(10),
            )

        val individualEvent = guardianEvents.find { it.title == "Child-specific event" }
        assertNotNull(individualEvent)
        assertEquals(form.title, individualEvent.title)
        assertEquals(form.description, individualEvent.description)
        assertEquals(1, individualEvent.attendingChildren.size)

        individualEvent.attendingChildren[child1.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertEquals("TestGroup1", attendee.groupName)
            assertEquals(AttendanceType.INDIVIDUAL, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(today.plusDays(3), today.plusDays(4))),
                attendee.periods,
            )
        }

        val unitEvent = guardianEvents.find { it.title == "Unit-wide event" }
        assertNotNull(unitEvent)
        assertEquals(form2.title, unitEvent.title)
        assertEquals(form2.description, unitEvent.description)
        assertEquals(1, unitEvent.attendingChildren.size)

        unitEvent.attendingChildren[child1.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertNull(attendee.groupName)
            assertEquals(daycare.name, attendee.unitName)
            assertEquals(AttendanceType.UNIT, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(today.plusDays(1), today.plusDays(1))),
                attendee.periods,
            )
        }

        val groupEvent = guardianEvents.find { it.title == "Group event" }
        assertNotNull(groupEvent)
        assertEquals(form3.title, groupEvent.title)
        assertEquals(form3.description, groupEvent.description)
        assertEquals(1, groupEvent.attendingChildren.size)

        groupEvent.attendingChildren[child1.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertEquals("TestGroup1", attendee.groupName)
            assertEquals(AttendanceType.GROUP, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(today.plusDays(1), today.plusDays(1))),
                attendee.periods,
            )
        }
    }

    @Test
    fun `citizen with multiple children sees children as attendees`() {
        db.transaction { tx -> tx.insertGuardian(adult1.id, child2.id) }

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group event",
                description = "ge",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val event =
            this.calendarEventController
                .getCitizenCalendarEvents(dbInstance(), guardian, clock, today, today.plusDays(10))
                .first()

        assertEquals(form.title, event.title)
        assertEquals(form.description, event.description)
        assertEquals(2, event.attendingChildren.size)

        event.attendingChildren[child1.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertEquals("TestGroup1", attendee.groupName)
            assertEquals(AttendanceType.GROUP, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(today.plusDays(3), today.plusDays(4))),
                attendee.periods,
            )
        }

        event.attendingChildren[child2.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertEquals("TestGroup1", attendee.groupName)
            assertEquals(AttendanceType.GROUP, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(today.plusDays(3), today.plusDays(4))),
                attendee.periods,
            )
        }
    }

    @Test
    fun `citizen does not see other child's events`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child2.id)),
                title = "Individual child event (other child)",
                description = "ie",
                period = FiniteDateRange(today.minusDays(1), today.plusDays(2)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        assert(
            this.calendarEventController
                .getCitizenCalendarEvents(
                    dbInstance(),
                    guardian,
                    clock,
                    today.minusDays(10),
                    today.plusDays(10),
                )
                .isEmpty(),
        )
    }

    @Test
    fun `citizen does not see other group's events`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group2.id to null),
                title = "Group event",
                description = "ge",
                period = FiniteDateRange(today.minusDays(1), today.plusDays(2)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        assert(
            this.calendarEventController
                .getCitizenCalendarEvents(
                    dbInstance(),
                    guardian,
                    clock,
                    today.minusDays(10),
                    today.plusDays(10),
                )
                .isEmpty(),
        )
    }

    @Test
    fun `citizen does not see other unit's events`() {
        val form =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = null,
                title = "Unit-wide event in another unit",
                description = "uw",
                period = FiniteDateRange(today.minusDays(1), today.plusDays(2)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        assert(
            this.calendarEventController
                .getCitizenCalendarEvents(
                    dbInstance(),
                    guardian,
                    clock,
                    today.minusDays(10),
                    today.plusDays(10),
                )
                .isEmpty(),
        )
    }

    @Test
    fun `citizen only sees unit and group events during active placement`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group event",
                description = "ge",
                period = FiniteDateRange(placementStart.minusDays(10), placementStart.minusDays(8)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val form2 =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uw",
                period =
                    FiniteDateRange(placementStart.minusDays(20), placementStart.minusDays(20)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form2)

        assert(
            this.calendarEventController
                .getCitizenCalendarEvents(
                    dbInstance(),
                    guardian,
                    clock,
                    placementStart.minusDays(50),
                    placementStart.plusDays(50),
                )
                .isEmpty(),
        )
    }

    @Test
    fun `citizen sees backup care and main unit events`() {
        val backupCareStart = placementStart.plusDays(10)
        val backupCareEnd = placementStart.plusDays(20)
        db.transaction { tx ->
            tx.insertGuardian(adult3.id, child3.id)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = backupCareStart.minusDays(1),
                ),
            )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group1.id,
                    startDate = backupCareEnd.plusDays(1),
                    endDate = placementEnd,
                ),
            )
        }
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child3.id,
            NewBackupCare(daycare2.id, null, FiniteDateRange(backupCareStart, backupCareEnd)),
        )

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group event (unit 1)",
                description = "u1_g",
                period = FiniteDateRange(placementStart, placementStart.plusDays(30)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        val form2 =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = null,
                title = "Unit event (unit 2)",
                description = "u1_u",
                period = FiniteDateRange(placementStart, placementStart.plusDays(30)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form2)

        val guardianEvents =
            this.calendarEventController.getCitizenCalendarEvents(
                dbInstance(),
                AuthenticatedUser.Citizen(adult3.id, CitizenAuthLevel.STRONG),
                clock,
                placementStart,
                placementStart.plusDays(50),
            )

        val mainUnitEvent = guardianEvents.find { it.title == "Group event (unit 1)" }
        assertNotNull(mainUnitEvent)
        assertEquals(form.title, mainUnitEvent.title)
        assertEquals(form.description, mainUnitEvent.description)
        assertEquals(1, mainUnitEvent.attendingChildren.size)

        mainUnitEvent.attendingChildren[child3.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertEquals("TestGroup1", attendee.groupName)
            assertEquals(AttendanceType.GROUP, attendee.type)
            assertEquals(
                listOf(
                    FiniteDateRange(placementStart, placementStart.plusDays(9)),
                    FiniteDateRange(placementStart.plusDays(21), placementStart.plusDays(30)),
                ),
                attendee.periods.sortedBy { it.start },
            )
        }

        val backupCareEvent = guardianEvents.find { it.title == "Unit event (unit 2)" }
        assertNotNull(backupCareEvent)
        assertEquals(form2.title, backupCareEvent.title)
        assertEquals(form2.description, backupCareEvent.description)
        assertEquals(1, backupCareEvent.attendingChildren.size)

        backupCareEvent.attendingChildren[child3.id]?.first().let { attendee ->
            assertNotNull(attendee)
            assertNull(attendee.groupName)
            assertEquals(daycare2.name, attendee.unitName)
            assertEquals(AttendanceType.UNIT, attendee.type)
            assertEquals(
                listOf(FiniteDateRange(placementStart.plusDays(10), placementStart.plusDays(20))),
                attendee.periods,
            )
        }
    }

    @Test
    fun `removing placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.deletePlacement(dbInstance(), admin, clock, placement.id)
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `shrinking start date of placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.updatePlacementById(
            dbInstance(),
            admin,
            clock,
            placement.id,
            PlacementUpdateRequestBody(startDate = today.plusDays(10), endDate = placementEnd),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `shrinking end date of placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.updatePlacementById(
            dbInstance(),
            admin,
            clock,
            placement.id,
            PlacementUpdateRequestBody(startDate = placementStart, endDate = today.minusDays(1)),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `removing group placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.deleteGroupPlacement(dbInstance(), admin, clock, groupPlacement.id)
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `transferring group placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.transferGroupPlacement(
            dbInstance(),
            admin,
            clock,
            groupPlacement.id,
            GroupTransferRequestBody(groupId = group2.id, startDate = today),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `transferring group placement does not remove child-specific event attendance when transferred after`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementController.transferGroupPlacement(
            dbInstance(),
            admin,
            clock,
            groupPlacement.id,
            GroupTransferRequestBody(groupId = group2.id, startDate = today.plusDays(5)),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isNotEmpty(),
        )
    }

    @Test
    fun `creating backup care removes child-specific event attendance from main unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = null,
                period = FiniteDateRange(today, today.plusDays(10)),
            ),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `creating backup care outside event period does not remove child-specific event attendance from main unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = null,
                period = FiniteDateRange(today.minusDays(10), today),
            ),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isNotEmpty(),
        )
    }

    @Test
    fun `extending backup care start date removes child-specific event attendance from main unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = null,
                period = FiniteDateRange(today.plusDays(10), today.plusDays(20)),
            ),
        )
        this.backupCareController.updateBackupCare(
            dbInstance(),
            admin,
            clock,
            db.transaction { tx -> tx.getBackupCaresForChild(child1.id).first().id },
            BackupCareUpdateRequest(FiniteDateRange(today, today.plusDays(20)), null),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `extending backup care end date removes child-specific event attendance from main unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = null,
                period = FiniteDateRange(today.minusDays(10), today),
            ),
        )
        this.backupCareController.updateBackupCare(
            dbInstance(),
            admin,
            clock,
            db.transaction { tx -> tx.getBackupCaresForChild(child1.id).first().id },
            BackupCareUpdateRequest(FiniteDateRange(today.minusDays(10), today.plusDays(20)), null),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `shrinking backup care start date removes child-specific event attendance from backup unit`() {
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = unit2Group.id,
                period = FiniteDateRange(today, today.plusDays(10)),
            ),
        )
        val form =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = mapOf(unit2Group.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.updateBackupCare(
            dbInstance(),
            admin,
            clock,
            db.transaction { tx -> tx.getBackupCaresForChild(child1.id).first().id },
            BackupCareUpdateRequest(FiniteDateRange(today.plusDays(8), today.plusDays(10)), null),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare2.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare2.id) })
    }

    @Test
    fun `shrinking backup care end date removes child-specific event attendance from backup unit`() {
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = unit2Group.id,
                period = FiniteDateRange(today, today.plusDays(10)),
            ),
        )
        val form =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = mapOf(unit2Group.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.updateBackupCare(
            dbInstance(),
            admin,
            clock,
            db.transaction { tx -> tx.getBackupCaresForChild(child1.id).first().id },
            BackupCareUpdateRequest(FiniteDateRange(today, today.plusDays(1)), null),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare2.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare2.id) })
    }

    @Test
    fun `removing backup care removes child-specific event attendance from backup unit`() {
        this.backupCareController.createBackupCare(
            dbInstance(),
            admin,
            clock,
            child1.id,
            NewBackupCare(
                unitId = daycare2.id,
                groupId = unit2Group.id,
                period = FiniteDateRange(today, today.plusDays(10)),
            ),
        )
        val form =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = mapOf(unit2Group.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.backupCareController.deleteBackupCare(
            dbInstance(),
            admin,
            clock,
            db.transaction { tx -> tx.getBackupCaresForChild(child1.id).first().id },
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare2.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare2.id) })
    }

    @Test
    fun `guardian terminating placement removes child-specific event attendance`() {
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        this.placementControllerCitizen.postPlacementTermination(
            dbInstance(),
            guardian,
            clock,
            child1.id,
            PlacementControllerCitizen.PlacementTerminationRequestBody(
                type = TerminatablePlacementType.DAYCARE,
                unitId = daycare.id,
                terminationDate = today,
                terminateDaycareOnly = null,
            ),
        )
        assert(
            this.calendarEventController
                .getUnitCalendarEvents(
                    dbInstance(),
                    admin,
                    clock,
                    daycare.id,
                    today,
                    today.plusDays(5),
                )
                .isEmpty(),
        )
        assertEquals(0, db.transaction { tx -> tx.devCalendarEventUnitAttendeeCount(daycare.id) })
    }

    @Test
    fun `events cannot be created for children that do not have an active placement in the unit`() {
        val form =
            CalendarEventForm(
                unitId = daycare2.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )

        assertThrows<BadRequest> {
            this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        }
    }

    @Test
    fun `events cannot be created for children that don't have any group placement in the group`() {
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child3.id,
                    unitId = daycare.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child3.id)),
                title = "Child-specific event",
                description = "cse",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )

        assertThrows<BadRequest> {
            this.calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)
        }
    }

    @Test
    fun `notifications are sent`() {
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uwe",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        calendarEventNotificationService.scheduleCalendarEventDigestEmails(db, now)
        asyncJobRunner.runPendingJobsSync(clock)

        assertEquals(1, MockEmailClient.emails.size)
        MockEmailClient.emails.first().let { email ->
            assertEquals("example@example.com", email.toAddress)
            assertEquals(
                "Uusia kalenteritapahtumia eVakassa / Nya kalenderhändelser i eVaka / New calendar events in eVaka",
                email.content.subject,
            )
        }
    }

    @Test
    fun `calendar event digest is pushed to a guardian who has only a push device`() {
        db.transaction { tx ->
            tx.insertTestCitizenPushSubscription(adult1.id, mockWebPushEndpoint(httpPort))
        }
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uwe",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        calendarEventController.createCalendarEvent(dbInstance(), admin, clock, form)

        calendarEventNotificationService.scheduleCalendarEventDigestEmails(db, now)
        asyncJobRunner.runPendingJobsSync(clock)

        assertEquals(0, MockEmailClient.emails.size)
        assertEquals(
            listOf(
                CitizenPushNotification.CalendarEvents(
                    listOf(
                        CalendarEventSummary(
                            title = "Unit-wide event",
                            description = "uwe",
                            period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                            groupNames = emptyList(),
                        ),
                    ),
                ),
            ),
            db.read { it.getPlannedCitizenPushNotifications() },
        )
    }

    @Test
    fun `a staff reservation and a reminder are pushed`() {
        db.transaction { tx ->
            tx.insertTestCitizenPushSubscription(adult1.id, mockWebPushEndpoint(httpPort))
        }
        val eventTimeForm =
            CalendarEventTimeForm(
                date = today.plusDays(2),
                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
            )
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times = listOf(eventTimeForm),
            )
        val event = createCalendarEvent(form)

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(event.times.first().id, child1.id),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        calendarEventNotificationService.scheduleDiscussionTimeReminders(db, now)
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(
            listOf(
                CitizenPushNotification.DiscussionTime(
                    event.times.first().id,
                    DiscussionTimePushNotificationEvent.RESERVED,
                    today.plusDays(2),
                    LocalTime.of(8, 0),
                    LocalTime.of(9, 0),
                    childName = "${child1.firstName} ${child1.lastName}",
                    surveyTitle = "Group survey",
                ),
                CitizenPushNotification.DiscussionTime(
                    event.times.first().id,
                    DiscussionTimePushNotificationEvent.REMINDER,
                    today.plusDays(2),
                    LocalTime.of(8, 0),
                    LocalTime.of(9, 0),
                    childName = "${child1.firstName} ${child1.lastName}",
                    surveyTitle = "Group survey",
                ),
            ),
            db.read { it.getPlannedCitizenPushNotifications() },
        )
    }

    @Test
    fun `a discussion time cancellation is pushed only when staff cancelled the reservation`() {
        db.transaction { tx ->
            tx.insertTestCitizenPushSubscription(adult1.id, mockWebPushEndpoint(httpPort))
        }
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to null),
                    title = "Group survey",
                    description = "gsu",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                            ),
                        ),
                ),
            )
        val eventTimeId = event.times.first().id

        // The guardian reserves and cancels the time themself
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            guardian,
            clock,
            CalendarEventTimeCitizenReservationForm(eventTimeId, child1.id),
        )
        calendarEventController.deleteCalendarEventTimeReservation(
            dbInstance(),
            guardian,
            clock,
            eventTimeId,
            child1.id,
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        assertEquals(
            emptyList(),
            db.read { it.getPlannedCitizenPushNotifications() }
                .filterIsInstance<CitizenPushNotification.DiscussionTime>(),
        )

        // Staff reserves the time and then cancels it
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(eventTimeId, child1.id),
        )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(eventTimeId, null),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        assertEquals(
            listOf(
                CitizenPushNotification.DiscussionTime(
                    eventTimeId,
                    DiscussionTimePushNotificationEvent.RESERVED,
                    today.plusDays(3),
                    LocalTime.of(8, 0),
                    LocalTime.of(9, 0),
                    childName = "${child1.firstName} ${child1.lastName}",
                    surveyTitle = "Group survey",
                ),
                CitizenPushNotification.DiscussionTime(
                    eventTimeId,
                    DiscussionTimePushNotificationEvent.CANCELLED,
                    today.plusDays(3),
                    LocalTime.of(8, 0),
                    LocalTime.of(9, 0),
                    childName = "${child1.firstName} ${child1.lastName}",
                    surveyTitle = "Group survey",
                ),
            ),
            db.read { it.getPlannedCitizenPushNotifications() }
                .filterIsInstance<CitizenPushNotification.DiscussionTime>(),
        )
    }

    @Test
    fun `notifications are sent only to appropriate guardians for new discussion surveys`() {
        val email = "example@example.com"
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
            tx.insertGuardian(adult3.id, child3.id)
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = group2.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }

        val groupSurveyForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )

        val individualChildSurveyForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Individual child survey",
                description = "ids",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )

        val event = createCalendarEvent(groupSurveyForm)
        val event2 = createCalendarEvent(individualChildSurveyForm)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val emailDetails =
            DiscussionSurveyCreationNotificationData(
                eventId = event.id,
                eventTitle = HtmlSafe(event.title),
                eventDescription = HtmlSafe(event.description),
            )

        val emailDetails2 =
            DiscussionSurveyCreationNotificationData(
                eventId = event2.id,
                eventTitle = HtmlSafe(event2.title),
                eventDescription = HtmlSafe(event2.description),
            )

        val notificationEmailContent =
            emailMessageProvider.discussionSurveyCreationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        val notificationEmailContent2 =
            emailMessageProvider.discussionSurveyCreationNotification(
                language = Language.fi,
                notificationDetails = emailDetails2,
            )

        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEquals(2, MockEmailClient.emails.size)
        assertAllEmailsFor(
            adult1.copy(email = email),
            listOf(notificationEmailContent, notificationEmailContent2),
            expectedFromAddress,
        )
    }

    @Test
    fun `notifications are sent for new child specific discussion survey`() {
        val email = "example@example.com"
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )

        val event = createCalendarEvent(form)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val expectedRecipients = listOf(adult1.copy(email = email))

        val emailDetails =
            DiscussionSurveyCreationNotificationData(
                eventId = event.id,
                eventTitle = HtmlSafe(event.title),
                eventDescription = HtmlSafe(event.description),
            )

        val notificationEmailContent =
            emailMessageProvider.discussionSurveyCreationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )
        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, notificationEmailContent, expectedFromAddress)
    }

    @Test
    fun `discussion survey notification is not sent when the child already has a reserved time`() {
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child1.id)),
                    title = "Child survey",
                    description = "cs",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                            ),
                        ),
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = event.times.first().id,
                childId = child1.id,
            ),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(emptyList(), surveyCreationEmails(event))
    }

    @Test
    fun `discussion survey notification is sent when only a sibling has a reserved time`() {
        val email = "example@example.com"
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = email,
                ),
            )
            // child1 and child2 are both in group1
            tx.insertGuardian(adult1.id, child2.id)
        }

        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to null),
                    title = "Group survey",
                    description = "gsu",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                            ),
                        ),
                ),
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = event.times.first().id,
                childId = child1.id,
            ),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(listOf(email), surveyCreationEmails(event).map { it.toAddress })
    }

    @Test
    fun `parent with two children in a survey is notified once`() {
        val email = "example@example.com"
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = email,
                ),
            )
            tx.insertGuardian(adult1.id, child2.id)
            tx.insertTestCitizenPushSubscription(adult1.id, mockWebPushEndpoint(httpPort))
        }

        val event = createCalendarEvent(groupSurveyForm())
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(listOf(email), surveyCreationEmails(event).map { it.toAddress })
        assertEquals(
            listOf(
                CitizenPushNotification.DiscussionSurvey(event.id, event.title, event.description),
            ),
            db.read { it.getPlannedCitizenPushNotifications() },
        )
    }

    @Test
    fun `survey notification is skipped when the survey is deleted before the job runs`() {
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
            tx.insertTestCitizenPushSubscription(adult1.id, mockWebPushEndpoint(httpPort))
        }

        val event = createCalendarEvent(groupSurveyForm())
        calendarEventController.deleteCalendarEvent(dbInstance(), admin, clock, event.id)
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(emptyList(), MockEmailClient.emails)
        assertEquals(emptyList(), db.read { it.getPlannedCitizenPushNotifications() })
    }

    @Test
    fun `parents of children added to a survey are notified`() {
        db.transaction { tx -> tx.insertGuardian(adult2.id, child2.id) }
        val event =
            createCalendarEvent(groupSurveyForm().copy(tree = mapOf(group1.id to setOf(child1.id))))
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        updateCalendarEvent(
            event.id,
            CalendarEventUpdateForm(
                title = event.title,
                description = event.description,
                tree = mapOf(group1.id to setOf(child1.id, child2.id)),
                nekkuUnorderedMeals = emptyList(),
            ),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(listOf(adult2.email), surveyCreationEmails(event).map { it.toAddress })
    }

    @Test
    fun `adding a sibling to a survey does not notify the parent again`() {
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
            tx.insertGuardian(adult1.id, child2.id)
        }
        val event =
            createCalendarEvent(groupSurveyForm().copy(tree = mapOf(group1.id to setOf(child1.id))))
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        updateCalendarEvent(
            event.id,
            CalendarEventUpdateForm(
                title = event.title,
                description = event.description,
                tree = mapOf(group1.id to setOf(child1.id, child2.id)),
                nekkuUnorderedMeals = emptyList(),
            ),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(emptyList(), surveyCreationEmails(event))
    }

    @Test
    fun `updating survey text or a non-survey event sends no survey notifications`() {
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child2.id)
            tx.insertTestCitizenPushSubscription(adult2.id, mockWebPushEndpoint(httpPort))
        }
        val survey = createCalendarEvent(groupSurveyForm())
        val daycareEvent =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child1.id)),
                    title = "Event",
                    description = "e",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    eventType = CalendarEventType.DAYCARE_EVENT,
                ),
            )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()
        db.transaction { tx -> tx.execute { sql("DELETE FROM async_job") } }

        updateCalendarEvent(
            survey.id,
            CalendarEventUpdateForm(
                title = "New title",
                description = survey.description,
                tree = mapOf(group1.id to null),
                nekkuUnorderedMeals = emptyList(),
            ),
        )
        updateCalendarEvent(
            daycareEvent.id,
            CalendarEventUpdateForm(
                title = daycareEvent.title,
                description = daycareEvent.description,
                tree = mapOf(group1.id to setOf(child1.id, child2.id)),
                nekkuUnorderedMeals = emptyList(),
            ),
        )
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(emptyList(), MockEmailClient.emails)
        assertEquals(emptyList(), db.read { it.getPlannedCitizenPushNotifications() })
    }

    @Test
    fun `survey attendees cannot be updated to children not placed in the group`() {
        db.transaction { tx ->
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId =
                        tx.insert(
                            DevPlacement(
                                childId = child3.id,
                                unitId = daycare2.id,
                                startDate = placementStart,
                                endDate = placementEnd,
                            ),
                        ),
                    daycareGroupId = unit2Group.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }
        val event = createCalendarEvent(groupSurveyForm())

        assertThrows<BadRequest> {
            updateCalendarEvent(
                event.id,
                CalendarEventUpdateForm(
                    title = event.title,
                    description = event.description,
                    tree = mapOf(group1.id to setOf(child1.id, child3.id)),
                    nekkuUnorderedMeals = emptyList(),
                ),
            )
        }
    }

    private fun groupSurveyForm() =
        CalendarEventForm(
            unitId = daycare.id,
            tree = mapOf(group1.id to null),
            title = "Group survey",
            description = "gsu",
            period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
            eventType = CalendarEventType.DISCUSSION_SURVEY,
            times =
                listOf(
                    CalendarEventTimeForm(
                        date = today.plusDays(3),
                        timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                    ),
                ),
        )

    private fun surveyCreationEmails(event: CalendarEvent): List<Email> {
        val subject =
            emailMessageProvider
                .discussionSurveyCreationNotification(
                    language = Language.fi,
                    notificationDetails =
                        DiscussionSurveyCreationNotificationData(
                            eventId = event.id,
                            eventTitle = HtmlSafe(event.title),
                            eventDescription = HtmlSafe(event.description),
                        ),
                )
                .subject
        return MockEmailClient.emails.filter { it.content.subject == subject }
    }

    @Test
    fun `notifications are sent even child in backup care`() {
        val email = "example@example.com"
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }
        db.transaction { tx ->
            tx.insert(
                DevBackupCare(
                    childId = child1.id,
                    unitId = daycare2.id,
                    groupId = group2.id,
                    period = FiniteDateRange(placementStart, placementEnd),
                ),
            )
        }

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to setOf(child1.id)),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )

        val event = createCalendarEvent(form)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val expectedRecipients = listOf(adult1.copy(email = email))

        val emailDetails =
            DiscussionSurveyCreationNotificationData(
                eventId = event.id,
                eventTitle = HtmlSafe(event.title),
                eventDescription = HtmlSafe(event.description),
            )

        val notificationEmailContent =
            emailMessageProvider.discussionSurveyCreationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )
        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, notificationEmailContent, expectedFromAddress)
    }

    @Test
    fun `reminder sent for impending discussion time reservation`() {
        val email = "example@example.com"
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val eventTimeForm =
            CalendarEventTimeForm(
                date = today.plusDays(2),
                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
            )
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times = listOf(eventTimeForm),
            )

        val event = createCalendarEvent(form)

        val reservationForm =
            CalendarEventTimeEmployeeReservationForm(event.times.first().id, child1.id)

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            reservationForm,
        )

        // flush reservation email
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        calendarEventNotificationService.scheduleDiscussionTimeReminders(db, now)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val expectedRecipients = listOf(adult1.copy(email = email))

        val emailDetails =
            DiscussionTimeReminderData(
                startTime = eventTimeForm.timeRange.start.inner,
                endTime = eventTimeForm.timeRange.end.inner,
                date = eventTimeForm.date,
            )

        val reminderEmailContent =
            emailMessageProvider.discussionTimeReservationReminder(
                language = Language.fi,
                reminderData = emailDetails,
            )
        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, reminderEmailContent, expectedFromAddress)
    }

    @Test
    fun `reminder job completes gracefully when calendar event has been deleted`() {
        db.transaction { tx ->
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val eventTimeForm =
            CalendarEventTimeForm(
                date = today.plusDays(2),
                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
            )
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times = listOf(eventTimeForm),
            )

        val event = createCalendarEvent(form)

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(event.times.first().id, child1.id),
        )

        // flush reservation email
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        calendarEventNotificationService.scheduleDiscussionTimeReminders(db, now)

        // Calendar event is deleted before the reminder async job runs
        deleteCalendarEvent(event.id)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(0, MockEmailClient.emails.size)

        val pendingReminderJobs = db.read { tx ->
            tx.createQuery {
                    sql(
                        "SELECT count(*) FROM async_job WHERE type = 'SendDiscussionReservationReminderEmail' AND completed_at IS NULL",
                    )
                }
                .exactlyOne<Int>()
        }
        assertEquals(0, pendingReminderJobs)
    }

    @Test
    fun `reminders not sent outside notification window for discussion time reservations`() {
        db.transaction { tx ->
            // Email address is needed
            tx.updatePersonalDetails(
                adult1.id,
                PersonalDataUpdate(
                    preferredName = "",
                    phone = "",
                    backupPhone = "",
                    email = "example@example.com",
                ),
            )
        }

        val eventTimeForm =
            CalendarEventTimeForm(
                date = today.plusDays(1),
                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
            )

        val eventTimeForm2 =
            CalendarEventTimeForm(
                date = today.plusDays(3),
                timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
            )
        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Group survey",
                description = "gsu",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times = listOf(eventTimeForm, eventTimeForm2),
            )

        val event = createCalendarEvent(form)

        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(event.times.first().id, child1.id),
        )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(event.times.last().id, child1.id),
        )

        // flush reservation email
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        calendarEventNotificationService.scheduleDiscussionTimeReminders(db, now)

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        assertEquals(0, MockEmailClient.emails.size)
    }

    @Test
    fun `content timestamp updated on all edits except reservation changes`() {
        val tickingClock = MockEvakaClock(now)

        val form =
            CalendarEventForm(
                unitId = daycare.id,
                tree = null,
                title = "Unit-wide event",
                description = "uwe",
                period = FiniteDateRange(today, today.plusDays(3)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
            )
        val newEventData = createCalendarEvent(form = form, clock = tickingClock)

        tickingClock.tick()

        val updateForm =
            CalendarEventUpdateForm(
                title = "Updated title",
                description = form.description,
                tree = form.tree,
                nekkuUnorderedMeals = listOf(),
            )

        val modifiedEventData =
            modifyCalendarEvent(form = updateForm, clock = tickingClock, id = newEventData.id)

        assertThat(newEventData.contentModifiedAt < modifiedEventData.contentModifiedAt)
        tickingClock.tick()

        val updatedEventData =
            updateCalendarEvent(
                clock = tickingClock,
                id = newEventData.id,
                form = updateForm.copy(tree = mapOf(group1.id to setOf(child1.id))),
            )

        assertThat(modifiedEventData.contentModifiedAt < updatedEventData.contentModifiedAt)
        tickingClock.tick()

        val eventTimeForm =
            CalendarEventTimeForm(
                date = today.plusDays(1),
                timeRange = TimeRange(LocalTime.of(9, 0), LocalTime.of(9, 30)),
            )

        val eventTimeId =
            addEventTimeAsEmployee(
                form = eventTimeForm,
                eventId = newEventData.id,
                clock = tickingClock,
            )
        val timeAddedEventData = readCalendarEvent(newEventData.id)

        assertThat(updatedEventData.contentModifiedAt < timeAddedEventData.contentModifiedAt)
        tickingClock.tick()

        val citizenReservationForm =
            CalendarEventTimeCitizenReservationForm(
                calendarEventTimeId = eventTimeId,
                childId = child1.id,
            )

        addEventTimeReservationAsCitizen(form = citizenReservationForm, clock = tickingClock)
        val citizenReservedEventData = readCalendarEvent(newEventData.id)

        assertEquals(
            timeAddedEventData.contentModifiedAt,
            citizenReservedEventData.contentModifiedAt,
        )
        tickingClock.tick()

        deleteEventTimeReservationAsCitizen(
            eventTimeId = eventTimeId,
            clock = tickingClock,
            childId = child1.id,
        )
        val citizenCancelledEventData = readCalendarEvent(newEventData.id)

        assertEquals(
            timeAddedEventData.contentModifiedAt,
            citizenCancelledEventData.contentModifiedAt,
        )
        tickingClock.tick()

        val employeeReservationForm =
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = eventTimeId,
                childId = child1.id,
            )

        setCalendarEventTimeReservationAsEmployee(
            clock = tickingClock,
            form = employeeReservationForm,
        )
        val employeeReservedEventData = readCalendarEvent(newEventData.id)

        assertEquals(
            timeAddedEventData.contentModifiedAt,
            employeeReservedEventData.contentModifiedAt,
        )
        tickingClock.tick()

        deleteEventTimeAsEmployee(clock = tickingClock, eventTimeId = eventTimeId)
        val deletedTimeEventData = readCalendarEvent(newEventData.id)

        assertThat(
            employeeReservedEventData.contentModifiedAt < deletedTimeEventData.contentModifiedAt,
        )
    }

    @Test
    fun `group discussion surveys are returned`() {
        val daycareEventForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "This SHOULD NOT be returned",
                description = "Red herring event that should not be returned",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        this.calendarEventController.createCalendarEvent(
            dbInstance(),
            admin,
            clock,
            daycareEventForm,
        )

        val groupDiscussionSurveyForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "This SHOULD BE returned",
                description = "Discussion survey",
                period = FiniteDateRange(today.plusDays(1), today.plusDays(1)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )
        val id =
            this.calendarEventController.createCalendarEvent(
                dbInstance(),
                admin,
                clock,
                groupDiscussionSurveyForm,
            )
        val groupDiscussionSurvey = this.readCalendarEvent(id)

        val otherGroupDiscussionSurveyForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group2.id to null),
                title = "This SHOULD NOT BE returned",
                description = "Discussion survey for another group",
                period = FiniteDateRange(today.plusDays(1), today.plusDays(1)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            today.plusDays(1),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                    ),
            )
        this.calendarEventController.createCalendarEvent(
            dbInstance(),
            admin,
            clock,
            otherGroupDiscussionSurveyForm,
        )

        val returnedSurveys = getGroupDiscussionSurveys(unitId = daycare.id, groupId = group1.id)

        assertEquals(listOf(groupDiscussionSurvey), returnedSurveys)
    }

    @Test
    fun `group discussion survey reservation days contain correct events and day information`() {

        val daycareEventForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Background event",
                description = "Daycare event in the background",
                period = FiniteDateRange(today.plusDays(3), today.plusDays(4)),
                eventType = CalendarEventType.DAYCARE_EVENT,
            )
        val dcEventId =
            this.calendarEventController.createCalendarEvent(
                dbInstance(),
                admin,
                clock,
                daycareEventForm,
            )

        val dcEvent = readCalendarEvent(dcEventId)

        val groupDiscussionSurveyForm =
            CalendarEventForm(
                unitId = daycare.id,
                tree = mapOf(group1.id to null),
                title = "Background survey",
                description = "Discussion survey in the background",
                period = FiniteDateRange(today.plusDays(2), today.plusDays(4)),
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                times =
                    listOf(
                        CalendarEventTimeForm(
                            date = today.plusDays(2),
                            timeRange = TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 0)),
                        ),
                        CalendarEventTimeForm(
                            date = today.plusDays(4),
                            timeRange = TimeRange(LocalTime.of(14, 0), LocalTime.of(15, 0)),
                        ),
                    ),
            )
        val discussionSurveyId =
            this.calendarEventController.createCalendarEvent(
                dbInstance(),
                admin,
                clock,
                groupDiscussionSurveyForm,
            )

        val discussionSurvey = readCalendarEvent(discussionSurveyId)

        val reservationDays =
            getDiscussionSurveyReservationDays(
                unitId = daycare.id,
                groupId = group1.id,
                start = today.plusDays(2),
                end = today.plusDays(4),
            )

        assertThat(reservationDays)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .isEqualTo(
                listOf(
                    DiscussionReservationDay(
                        date = today.plusDays(2),
                        events = setOf(discussionSurvey),
                        isHoliday = false,
                        isOperationalDay = true,
                    ),
                    DiscussionReservationDay(
                        date = today.plusDays(3),
                        events = setOf(dcEvent),
                        isHoliday = true,
                        isOperationalDay = true,
                    ),
                    DiscussionReservationDay(
                        date = today.plusDays(4),
                        events = setOf(discussionSurvey, dcEvent),
                        isHoliday = false,
                        isOperationalDay = true,
                    ),
                ),
            )
    }

    @Test
    fun `guardian and foster parent receive email for citizen reserving and cancelling discussion times`() {
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child3.id)
            tx.insert(
                DevFosterParent(
                    childId = child3.id,
                    parentId = adult3.id,
                    validDuring = DateRange(today.minusYears(10), today.plusYears(10)),
                    modifiedAt = now,
                    modifiedBy = admin.evakaUserId,
                ),
            )
            val placementId3 =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId3,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }
        val expectedRecipients = listOf(adult2, adult3)
        val guardian2 = AuthenticatedUser.Citizen(adult2.id, CitizenAuthLevel.STRONG)
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child3.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )
        val calendarEventTimeForm = event.times.first()

        val reservationForm =
            CalendarEventTimeCitizenReservationForm(
                calendarEventTimeId = calendarEventTimeForm.id,
                childId = child3.id,
            )
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            guardian2,
            clock,
            reservationForm,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val emailDetails =
            DiscussionSurveyReservationNotificationData(
                calendarEventTime =
                    CalendarEventTime(
                        id = calendarEventTimeForm.id,
                        date = calendarEventTimeForm.date,
                        startTime = calendarEventTimeForm.startTime,
                        endTime = calendarEventTimeForm.endTime,
                        childId = reservationForm.childId,
                    ),
            )

        val reservationEmailContent =
            emailMessageProvider.discussionSurveyReservationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )
        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, reservationEmailContent, expectedFromAddress)

        MockEmailClient.clear()

        // adding same reservation again should not result in another mail
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            guardian2,
            clock,
            reservationForm,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        assertEquals(emptySet(), MockEmailClient.emails.map { it.toAddress }.toSet())

        // cancelling reservation should lead to a message
        calendarEventController.deleteCalendarEventTimeReservation(
            dbInstance(),
            guardian2,
            clock,
            reservationForm.calendarEventTimeId,
            reservationForm.childId,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        assertEquals(
            expectedRecipients.mapNotNull { it.email }.toSet(),
            MockEmailClient.emails.map { it.toAddress }.toSet(),
        )

        val cancellationEmailContent =
            emailMessageProvider.discussionSurveyReservationCancellationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        assertEquals(
            expectedRecipients.mapNotNull { it.email }.toSet(),
            MockEmailClient.emails.map { it.toAddress }.toSet(),
        )
        assertEquals(cancellationEmailContent.subject, getEmailFor(adult2).content.subject)
        assertEquals(
            "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>",
            getEmailFor(adult2).fromAddress.address,
        )
    }

    @Test
    fun `guardian and foster parent receive email for employee reserving and cancelling discussion times`() {
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child3.id)
            tx.insert(
                DevFosterParent(
                    childId = child3.id,
                    parentId = adult3.id,
                    validDuring = DateRange(today.minusYears(10), today.plusYears(10)),
                    modifiedAt = now,
                    modifiedBy = admin.evakaUserId,
                ),
            )
            val placementId3 =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId3,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }
        val expectedRecipients = listOf(adult2, adult3)
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child3.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )
        val calendarEventTimeForm = event.times.first()

        val reservationForm =
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = calendarEventTimeForm.id,
                childId = child3.id,
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            reservationForm,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val emailDetails =
            DiscussionSurveyReservationNotificationData(
                calendarEventTime =
                    CalendarEventTime(
                        id = calendarEventTimeForm.id,
                        date = calendarEventTimeForm.date,
                        startTime = calendarEventTimeForm.startTime,
                        endTime = calendarEventTimeForm.endTime,
                        childId = reservationForm.childId,
                    ),
            )

        val reservationEmailContent =
            emailMessageProvider.discussionSurveyReservationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, reservationEmailContent, expectedFromAddress)

        MockEmailClient.clear()

        // adding same reservation again should not result in another mail
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            reservationForm,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        assertEmails(emptyList(), reservationEmailContent, expectedFromAddress)

        // cancelling reservation should lead to a message
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            reservationForm.copy(childId = null),
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val cancellationEmailContent =
            emailMessageProvider.discussionSurveyReservationCancellationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        assertEmails(expectedRecipients, cancellationEmailContent, expectedFromAddress)
    }

    @Test
    fun `guardian and foster parent receive cancellation email for employee deleting discussion times`() {
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child3.id)
            tx.insert(
                DevFosterParent(
                    childId = child3.id,
                    parentId = adult3.id,
                    validDuring = DateRange(today.minusYears(10), today.plusYears(10)),
                    modifiedAt = now,
                    modifiedBy = admin.evakaUserId,
                ),
            )
            val placementId3 =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId3,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }
        val expectedRecipients = listOf(adult2, adult3)
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child3.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )
        val calendarEventTimeForm = event.times.first()

        val reservationForm =
            CalendarEventTimeEmployeeReservationForm(
                calendarEventTimeId = calendarEventTimeForm.id,
                childId = child3.id,
            )
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            reservationForm,
        )

        // clear the reservation emails
        asyncJobRunner.runPendingJobsSync(RealEvakaClock())
        MockEmailClient.clear()

        val emailDetails =
            DiscussionSurveyReservationNotificationData(
                calendarEventTime =
                    CalendarEventTime(
                        id = calendarEventTimeForm.id,
                        date = calendarEventTimeForm.date,
                        startTime = calendarEventTimeForm.startTime,
                        endTime = calendarEventTimeForm.endTime,
                        childId = reservationForm.childId,
                    ),
            )

        val cancellationEmailContent =
            emailMessageProvider.discussionSurveyReservationCancellationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        // deleting the reserved time should lead to a cancellation message
        calendarEventController.deleteCalendarEventTime(
            dbInstance(),
            admin,
            clock,
            calendarEventTimeForm.id,
        )

        asyncJobRunner.runPendingJobsSync(RealEvakaClock())

        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertEmails(expectedRecipients, cancellationEmailContent, expectedFromAddress)
    }

    @Test
    fun `guardian and foster parent get event times relevant to their children`() {
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child3.id)
            tx.insert(
                DevFosterParent(
                    childId = child4.id,
                    parentId = adult3.id,
                    validDuring = DateRange(today.minusYears(10), today.plusYears(10)),
                    modifiedAt = now,
                    modifiedBy = admin.evakaUserId,
                ),
            )
            val placementId4 =
                tx.insert(
                    DevPlacement(
                        childId = child4.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId4,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )

            val placementId3 =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId3,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        }

        val guardianUser = AuthenticatedUser.Citizen(adult2.id, CitizenAuthLevel.STRONG)
        val fosterParentUser = AuthenticatedUser.Citizen(adult3.id, CitizenAuthLevel.STRONG)
        val event =
            createCalendarEvent(
                CalendarEventForm(
                    unitId = daycare.id,
                    tree = mapOf(group1.id to setOf(child3.id, child4.id)),
                    title = "Child-specific event",
                    description = "cse",
                    period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                    times =
                        listOf(
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(8, 20), LocalTime.of(8, 40)),
                            ),
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(9, 20), LocalTime.of(9, 40)),
                            ),
                            CalendarEventTimeForm(
                                date = today.plusDays(3),
                                timeRange = TimeRange(LocalTime.of(10, 20), LocalTime.of(10, 40)),
                            ),
                        ),
                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                ),
            )

        val child4EventTime = event.times.last()
        val child3EventTime = event.times.first()

        reserveEventTime(child4EventTime.id, child4.id)
        reserveEventTime(child3EventTime.id, child3.id)

        val updatedEvent =
            calendarEventController.getCalendarEvent(dbInstance(), admin, clock, event.id)

        val expectedGuardianEventTimes =
            updatedEvent.times
                .filter { it.id != child4EventTime.id }
                .map {
                    CitizenCalendarEventTime(
                        id = it.id,
                        date = it.date,
                        startTime = it.startTime,
                        endTime = it.endTime,
                        childId = it.childId,
                        isEditable = true,
                    )
                }
        val expectedFosterParentEventTimes =
            updatedEvent.times
                .filter { it.id != child3EventTime.id }
                .map {
                    CitizenCalendarEventTime(
                        id = it.id,
                        date = it.date,
                        startTime = it.startTime,
                        endTime = it.endTime,
                        childId = it.childId,
                        isEditable = true,
                    )
                }

        val guardianEventResult =
            calendarEventController.getCitizenCalendarEvents(
                dbInstance(),
                guardianUser,
                clock,
                placementStart,
                placementEnd,
            )

        assertEquals(1, guardianEventResult.size)
        assertThat(guardianEventResult[0].timesByChild[child3.id])
            .containsExactlyInAnyOrderElementsOf(expectedGuardianEventTimes)

        val fosterParentEventResult =
            calendarEventController.getCitizenCalendarEvents(
                dbInstance(),
                fosterParentUser,
                clock,
                placementStart,
                placementEnd,
            )

        assertEquals(1, fosterParentEventResult.size)
        assertThat(fosterParentEventResult[0].timesByChild[child4.id])
            .containsExactlyInAnyOrderElementsOf(expectedFosterParentEventTimes)
    }

    @Test
    fun `only employee from same group is allowed to clear child reservations from calendar event`() {
        val daycare1Employee = DevEmployee()
        val daycare2Employee = DevEmployee()
        val event =
            DevCalendarEvent(
                title = "Testieventti",
                description = "Eventin kuvaus",
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                modifiedAt = now,
                modifiedBy = admin.evakaUserId,
            )
        val eventTime =
            DevCalendarEventTime(
                calendarEventId = event.id,
                childId = child1.id,
                date = today.plusDays(3),
                modifiedAt = now,
                start = LocalTime.of(8, 0),
                end = LocalTime.of(9, 0),
                modifiedBy = admin.evakaUserId,
            )
        db.transaction { tx ->
            tx.insert(
                daycare1Employee,
                unitRoles = mapOf(daycare.id to UserRole.STAFF),
                groupAcl = mapOf(daycare.id to listOf(group1.id)),
            )
            tx.insert(
                daycare2Employee,
                unitRoles = mapOf(daycare2.id to UserRole.STAFF),
                groupAcl = mapOf(daycare2.id to listOf(group2.id)),
            )

            tx.insert(event)
            tx.insert(
                DevCalendarEventAttendee(
                    unitId = daycare.id,
                    groupId = group1.id,
                    calendarEventId = event.id,
                ),
            )
            tx.insert(eventTime)
        }

        val clearingForm =
            CalendarEventTimeClearingForm(calendarEventId = event.id, childId = child1.id)

        assertThrows<Forbidden> {
            calendarEventController.clearEventTimesInEventForChild(
                dbInstance(),
                daycare2Employee.user,
                clock,
                clearingForm,
            )
        }

        calendarEventController.clearEventTimesInEventForChild(
            dbInstance(),
            daycare1Employee.user,
            clock,
            clearingForm,
        )

        val eventResult =
            calendarEventController.getCalendarEvent(dbInstance(), admin, clock, event.id)

        assertEquals(1, eventResult.times.size)
        assertThat(eventResult.times.first().id).isEqualTo(eventTime.id)
        assertThat(eventResult.times.first().childId).isNull()
    }

    @Test
    fun `guardian receives notifications for only future reservations after mass cancellation`() {
        val event =
            DevCalendarEvent(
                title = "Testieventti",
                description = "Eventin kuvaus",
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                period = FiniteDateRange(today.plusDays(3), today.plusDays(3)),
                modifiedAt = now,
                modifiedBy = admin.evakaUserId,
            )
        val pastEventTime =
            DevCalendarEventTime(
                calendarEventId = event.id,
                childId = child3.id,
                date = today.minusDays(3),
                modifiedAt = now,
                start = LocalTime.of(8, 0),
                end = LocalTime.of(9, 0),
                modifiedBy = admin.evakaUserId,
            )
        val futureEventTime =
            DevCalendarEventTime(
                calendarEventId = event.id,
                childId = child3.id,
                date = today.plusDays(3),
                modifiedAt = now,
                start = LocalTime.of(9, 0),
                end = LocalTime.of(10, 0),
                modifiedBy = admin.evakaUserId,
            )
        db.transaction { tx ->
            tx.insertGuardian(adult2.id, child3.id)
            val placementId3 =
                tx.insert(
                    DevPlacement(
                        childId = child3.id,
                        unitId = daycare.id,
                        startDate = placementStart,
                        endDate = placementEnd,
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId3,
                    daycareGroupId = group1.id,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )

            tx.insert(event)
            tx.insert(
                DevCalendarEventAttendee(
                    unitId = daycare.id,
                    groupId = group1.id,
                    calendarEventId = event.id,
                ),
            )
            tx.insert(pastEventTime)
            tx.insert(futureEventTime)
        }

        val clearingForm =
            CalendarEventTimeClearingForm(calendarEventId = event.id, childId = child3.id)

        calendarEventController.clearEventTimesInEventForChild(
            dbInstance(),
            admin,
            clock,
            clearingForm,
        )

        val emailDetails =
            DiscussionSurveyReservationNotificationData(
                calendarEventTime =
                    CalendarEventTime(
                        id = futureEventTime.id,
                        date = futureEventTime.date,
                        startTime = futureEventTime.start,
                        endTime = futureEventTime.end,
                        childId = child3.id,
                    ),
            )

        val cancellationEmailContent =
            emailMessageProvider.discussionSurveyReservationCancellationNotification(
                language = Language.fi,
                notificationDetails = emailDetails,
            )

        asyncJobRunner.runPendingJobsSync(MockEvakaClock(now))

        val expectedFromAddress = "${emailEnv.senderNameFi} <${emailEnv.senderAddress}>"
        assertAllEmailsFor(adult2, listOf(cancellationEmailContent), expectedFromAddress)
    }

    @Test
    fun `guardian can only cancel a reservation of their own child`() {
        val guardian = DevPerson(firstName = "Guardian")
        val fosterParent = DevPerson(firstName = "Foster")

        val ownChild = DevPerson(dateOfBirth = today.minusYears(2))
        val otherChild = DevPerson(dateOfBirth = today.minusYears(3))

        val area = DevCareArea(name = "Local Test Area", shortName = "abc")
        val unit = DevDaycare(areaId = area.id, name = "Local Test Daycare")
        val group =
            DevDaycareGroup(
                daycareId = unit.id,
                startDate = today.minusDays(1),
                endDate = today.plusMonths(2),
            )

        val event =
            DevCalendarEvent(
                eventType = CalendarEventType.DISCUSSION_SURVEY,
                title = "Event",
                description = "Description",
                period = FiniteDateRange(today.minusDays(3), today.plusDays(3)),
                modifiedAt = clock.now(),
                modifiedBy = admin.evakaUserId,
            )

        val eventAttendee =
            DevCalendarEventAttendee(
                calendarEventId = event.id,
                unitId = unit.id,
                groupId = group.id,
            )

        val eventTime =
            DevCalendarEventTime(
                calendarEventId = event.id,
                childId = ownChild.id,
                date = today,
                modifiedAt = clock.now(),
                modifiedBy = admin.evakaUserId,
                start = LocalTime.of(8, 0),
                end = LocalTime.of(8, 15),
            )

        val eventTime2 =
            DevCalendarEventTime(
                calendarEventId = event.id,
                childId = otherChild.id,
                date = today,
                modifiedAt = clock.now(),
                modifiedBy = admin.evakaUserId,
                start = LocalTime.of(8, 15),
                end = LocalTime.of(8, 30),
            )

        db.transaction { tx ->
            tx.insert(area)
            tx.insert(unit)
            tx.insert(group)

            tx.insert(guardian, DevPersonType.ADULT)
            tx.insert(fosterParent, DevPersonType.ADULT)
            tx.insert(ownChild, DevPersonType.CHILD)
            tx.insert(otherChild, DevPersonType.CHILD)

            tx.insertGuardian(guardian.id, ownChild.id)
            tx.insert(
                DevFosterParent(
                    childId = ownChild.id,
                    parentId = fosterParent.id,
                    validDuring = DateRange(today.minusYears(10), today.plusYears(10)),
                    modifiedAt = now,
                    modifiedBy = admin.evakaUserId,
                ),
            )

            val placementId1 =
                tx.insert(
                    DevPlacement(
                        childId = ownChild.id,
                        unitId = unit.id,
                        startDate = today,
                        endDate = today.plusMonths(2),
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId1,
                    daycareGroupId = group.id,
                    startDate = today,
                    endDate = today.plusMonths(2),
                ),
            )

            val placementId2 =
                tx.insert(
                    DevPlacement(
                        childId = otherChild.id,
                        unitId = unit.id,
                        startDate = today,
                        endDate = today.plusMonths(2),
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId2,
                    daycareGroupId = group.id,
                    startDate = today,
                    endDate = today.plusMonths(2),
                ),
            )

            tx.insert(event)
            tx.insert(eventAttendee)
            tx.insert(eventTime)
            tx.insert(eventTime2)
        }

        deleteEventTimeReservationAsCitizen(
            guardian.user(CitizenAuthLevel.WEAK),
            clock,
            eventTime.id,
            ownChild.id,
        )

        val freedOwnTime =
            readCalendarEvent(event.id, admin, clock).times.firstOrNull { it.id == eventTime.id }

        val expectedFreeTime =
            CalendarEventTime(
                id = eventTime.id,
                date = eventTime.date,
                startTime = eventTime.start,
                endTime = eventTime.end,
                childId = null,
            )

        assertEquals(expectedFreeTime, freedOwnTime)

        reserveEventTimeAsCitizen(
            guardian.user(CitizenAuthLevel.WEAK),
            clock,
            eventTime.id,
            ownChild.id,
        )

        val reservedOwnTime =
            readCalendarEvent(event.id, admin, clock).times.firstOrNull { it.id == eventTime.id }
        assertEquals(expectedFreeTime.copy(childId = ownChild.id), reservedOwnTime)

        deleteEventTimeReservationAsCitizen(
            fosterParent.user(CitizenAuthLevel.WEAK),
            clock,
            eventTime.id,
            ownChild.id,
        )

        val freedOwnTime2 =
            readCalendarEvent(event.id, admin, clock).times.firstOrNull { it.id == eventTime.id }
        assertEquals(expectedFreeTime, freedOwnTime2)

        assertThrows<Forbidden> {
            deleteEventTimeReservationAsCitizen(
                guardian.user(CitizenAuthLevel.WEAK),
                clock,
                eventTime2.id,
                ownChild.id,
            )
        }

        assertThrows<Forbidden> {
            deleteEventTimeReservationAsCitizen(
                guardian.user(CitizenAuthLevel.WEAK),
                clock,
                eventTime2.id,
                otherChild.id,
            )
        }

        assertThrows<Forbidden> {
            deleteEventTimeReservationAsCitizen(
                fosterParent.user(CitizenAuthLevel.WEAK),
                clock,
                eventTime2.id,
                otherChild.id,
            )
        }

        assertThrows<Forbidden> {
            deleteEventTimeReservationAsCitizen(
                fosterParent.user(CitizenAuthLevel.WEAK),
                clock,
                eventTime2.id,
                ownChild.id,
            )
        }
    }

    private fun reserveEventTime(id: CalendarEventTimeId, childId: ChildId) {
        calendarEventController.setCalendarEventTimeReservation(
            dbInstance(),
            admin,
            clock,
            CalendarEventTimeEmployeeReservationForm(calendarEventTimeId = id, childId = childId),
        )
    }

    private fun getDiscussionSurveyReservationDays(
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
        unitId: DaycareId,
        groupId: GroupId,
        start: LocalDate,
        end: LocalDate,
    ): Set<DiscussionReservationDay> =
        calendarEventController.getGroupDiscussionReservationDays(
            dbInstance(),
            user,
            clock,
            unitId,
            groupId,
            start,
            end,
        )

    private fun getGroupDiscussionSurveys(
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
        unitId: DaycareId,
        groupId: GroupId,
    ) =
        calendarEventController.getGroupDiscussionSurveys(
            dbInstance(),
            user,
            clock,
            unitId,
            groupId,
        )

    private fun createCalendarEvent(
        form: CalendarEventForm,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ): CalendarEvent {
        val id = calendarEventController.createCalendarEvent(dbInstance(), user, clock, form)
        return readCalendarEvent(id, user = user, clock = clock)
    }

    private fun readCalendarEvent(
        id: CalendarEventId,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ) = calendarEventController.getCalendarEvent(dbInstance(), user, clock, id)

    private fun updateCalendarEvent(
        id: CalendarEventId,
        form: CalendarEventUpdateForm,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ): CalendarEvent {
        calendarEventController.updateCalendarEvent(dbInstance(), user, clock, id, form)
        return readCalendarEvent(id, user = user, clock = clock)
    }

    private fun modifyCalendarEvent(
        id: CalendarEventId,
        form: CalendarEventUpdateForm,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ): CalendarEvent {
        calendarEventController.modifyCalendarEvent(dbInstance(), user, clock, id, form)
        return readCalendarEvent(id, user = user, clock = clock)
    }

    private fun deleteCalendarEvent(
        id: CalendarEventId,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ) {
        calendarEventController.deleteCalendarEvent(dbInstance(), user, clock, id)
        assertThrows<NotFound> { readCalendarEvent(id, user = admin, clock = clock) }
        assertThrows<NotFound> {
            calendarEventController.deleteCalendarEvent(dbInstance(), user, clock, id)
        }
    }

    private fun getReservableCalendarEventTimes(
        calendarEventId: CalendarEventId,
        childId: ChildId,
    ) = db.read { it.getReservableCalendarEventTimes(calendarEventId, childId) }

    private fun addEventTimeAsEmployee(
        form: CalendarEventTimeForm,
        eventId: CalendarEventId,
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
    ): CalendarEventTimeId =
        calendarEventController.addCalendarEventTime(dbInstance(), user, clock, eventId, form)

    private fun deleteEventTimeAsEmployee(
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
        eventTimeId: CalendarEventTimeId,
    ) = calendarEventController.deleteCalendarEventTime(dbInstance(), user, clock, eventTimeId)

    private fun addEventTimeReservationAsCitizen(
        form: CalendarEventTimeCitizenReservationForm,
        user: AuthenticatedUser.Citizen = guardian,
        clock: EvakaClock = this.clock,
    ) = calendarEventController.addCalendarEventTimeReservation(dbInstance(), user, clock, form)

    private fun deleteEventTimeReservationAsCitizen(
        user: AuthenticatedUser.Citizen = guardian,
        clock: EvakaClock = this.clock,
        eventTimeId: CalendarEventTimeId,
        childId: ChildId,
    ) =
        calendarEventController.deleteCalendarEventTimeReservation(
            dbInstance(),
            user,
            clock,
            eventTimeId,
            childId,
        )

    private fun reserveEventTimeAsCitizen(
        user: AuthenticatedUser.Citizen = guardian,
        clock: EvakaClock = this.clock,
        eventTimeId: CalendarEventTimeId,
        childId: ChildId,
    ) =
        calendarEventController.addCalendarEventTimeReservation(
            dbInstance(),
            user,
            clock,
            CalendarEventTimeCitizenReservationForm(eventTimeId, childId),
        )

    private fun setCalendarEventTimeReservationAsEmployee(
        user: AuthenticatedUser.Employee = admin,
        clock: EvakaClock = this.clock,
        form: CalendarEventTimeEmployeeReservationForm,
    ) = calendarEventController.setCalendarEventTimeReservation(dbInstance(), user, clock, form)
}

private fun getEmailFor(person: DevPerson): Email {
    val address = person.email ?: throw Error("$person has no email")
    return MockEmailClient.getEmail(address) ?: throw Error("No emails sent to $address")
}

private fun assertAllEmailsFor(
    recipient: DevPerson,
    expectedContents: List<EmailContent>,
    expectedFromAddress: String,
) {
    val recipientEmails = MockEmailClient.emails.filter { e -> e.toAddress == recipient.email }
    recipientEmails.forEach { e -> assertEquals(expectedFromAddress, e.fromAddress.address) }
    assertThat(recipientEmails.map { e -> e.content })
        .containsExactlyInAnyOrderElementsOf(expectedContents)
}

private fun assertEmails(
    recipients: List<DevPerson>,
    expectedContent: EmailContent,
    expectedFromAddress: String,
) {
    assertEquals(
        recipients.mapNotNull { it.email }.toSet(),
        MockEmailClient.emails.map { it.toAddress }.toSet(),
    )
    recipients.forEach {
        val mail = getEmailFor(it)
        assertEquals(expectedContent.subject, mail.content.subject)
        assertEquals(expectedFromAddress, mail.fromAddress.address)
    }
}
