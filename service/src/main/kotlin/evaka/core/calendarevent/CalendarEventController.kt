// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.calendarevent

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.AuditId
import evaka.core.backupcare.getBackupCareChildrenInGroup
import evaka.core.daycare.domain.Language
import evaka.core.daycare.getDaycare
import evaka.core.daycare.getDaycareGroups
import evaka.core.person.Person
import evaka.core.person.getChildGuardiansAndFosterParents
import evaka.core.person.getPersonById
import evaka.core.placement.getDaycarePlacements
import evaka.core.placement.getGroupPlacementChildren
import evaka.core.shared.CalendarEventId
import evaka.core.shared.CalendarEventTimeId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.GroupId
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.Conflict
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.domain.getHolidays
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import java.time.DayOfWeek
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class CalendarEventController(
    private val accessControl: AccessControl,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
) {
    @GetMapping("/employee/units/{unitId}/calendar-events")
    fun getUnitCalendarEvents(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) start: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) end: LocalDate,
    ): List<CalendarEvent> {
        if (start.isAfter(end)) {
            throw BadRequest("Start must be before or equal to the end")
        }

        val range = FiniteDateRange(start, end)

        if (range.durationInDays() > 6 * 7) {
            throw BadRequest("Only 6 weeks of calendar events may be fetched at once")
        }

        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CALENDAR_EVENTS,
                        unitId,
                    )
                    tx.getCalendarEventsByUnit(unitId, range)
                }
            }
            .also {
                Audit.UnitCalendarEventsRead.log(
                    targetId = AuditId(unitId),
                    meta = mapOf("start" to start, "end" to end, "count" to it.size),
                )
            }
    }

    @GetMapping("/employee/units/{unitId}/groups/{groupId}/discussion-surveys")
    fun getGroupDiscussionSurveys(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable groupId: GroupId,
    ): List<CalendarEvent> {
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CALENDAR_EVENTS,
                        unitId,
                    )
                    tx.getCalendarEventsByGroupAndType(
                        groupId,
                        listOf(CalendarEventType.DISCUSSION_SURVEY),
                    )
                }
            }
            .also {
                Audit.GroupCalendarEventsRead.log(
                    targetId = AuditId(groupId),
                    meta = mapOf("count" to it.size),
                )
            }
    }

    @GetMapping("/employee/units/{unitId}/groups/{groupId}/discussion-reservation-days")
    fun getGroupDiscussionReservationDays(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable unitId: DaycareId,
        @PathVariable groupId: GroupId,
        @RequestParam("start") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) start: LocalDate,
        @RequestParam("end") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) end: LocalDate,
    ): Set<DiscussionReservationDay> {
        if (start.isAfter(end)) {
            throw BadRequest("Start must be before or equal to the end")
        }

        val range = FiniteDateRange(start, end)

        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Unit.READ_CALENDAR_EVENTS,
                        unitId,
                    )

                    val holidays = getHolidays(range)
                    val unitOperationDays =
                        tx.getDaycare(unitId)?.operationDays
                            ?: throw NotFound("Unit operation days not found")
                    val groupEvents =
                        tx.getCalendarEventsByUnitWithRange(unitId, range).filter {
                            it.groups.isEmpty() ||
                                it.groups.any { groupInfo -> groupInfo.id == groupId }
                        }

                    range
                        .dates()
                        .map { day ->
                            DiscussionReservationDay(
                                date = day,
                                events =
                                    groupEvents
                                        .filter { event -> event.period.includes(day) }
                                        .filter { event ->
                                            event.times.isEmpty() ||
                                                event.times.any { time -> time.date.isEqual(day) }
                                        }
                                        .toSet(),
                                isHoliday = holidays.contains(day),
                                isOperationalDay = unitOperationDays.contains(day.dayOfWeek.value),
                            )
                        }
                        .toSet()
                }
            }
            .also {
                Audit.GroupDiscussionReservationCalendarDaysRead.log(
                    targetId = AuditId(groupId),
                    meta = mapOf("start" to start, "end" to end, "count" to it.size),
                )
            }
    }

    @PostMapping("/employee/calendar-event")
    fun createCalendarEvent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: CalendarEventForm,
    ): CalendarEventId {
        val audit =
            AuditContext()
                .add(body.unitId)
                .add(body.tree.orEmpty().keys)
                .add(body.tree.orEmpty().values.filterNotNull().flatten())
                .observeDate(body.period.start)
        val eventId = db.connect { dbc ->
            dbc.transaction { tx ->
                accessControl.requirePermissionFor(
                    tx,
                    user,
                    clock,
                    Action.Unit.CREATE_CALENDAR_EVENT,
                    body.unitId,
                )

                validateAttendeeTree(tx, body.unitId, body.tree, body.period)

                tx.createCalendarEvent(body, clock.now(), user.evakaUserId).also { eventId ->
                    audit.add(eventId)
                    if (body.eventType == CalendarEventType.DISCUSSION_SURVEY) {
                        planDiscussionSurveyNotifications(tx, clock.now(), eventId)
                    }
                }
            }
        }
        audit.log(Audit.CalendarEventCreate, clock)
        return eventId
    }

    @GetMapping("/employee/calendar-event/{id}")
    fun getCalendarEvent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventId,
    ): CalendarEvent {
        val audit = AuditContext().add(id)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEvent.READ,
                        id,
                    )
                    tx.getCalendarEventById(id)?.also { audit.addCalendarEvent(it) }
                        ?: throw NotFound()
                }
            }
            .also { audit.log(Audit.CalendarEventRead, clock) }
    }

    @DeleteMapping("/employee/calendar-event/{id}")
    fun deleteCalendarEvent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventId,
    ) {
        val audit = AuditContext().add(id)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEvent.DELETE,
                        id,
                    )
                    tx.getCalendarEventById(id)?.also { event ->
                        audit
                            .addCalendarEvent(event)
                            .addMeta("eventType", event.eventType)
                            .addMeta("startDate", event.period.start)
                            .addMeta("endDate", event.period.end)
                    }
                    tx.deleteCalendarEvent(id)
                }
            }
            .also { audit.log(Audit.CalendarEventDelete, clock) }
    }

    @PatchMapping("/employee/calendar-event/{id}")
    fun modifyCalendarEvent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventId,
        @RequestBody body: CalendarEventUpdateForm,
    ) {
        val audit = AuditContext().add(id)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEvent.UPDATE,
                        id,
                    )
                    tx.updateCalendarEvent(id, clock.now(), user.evakaUserId, body)
                }
            }
            .also { audit.log(Audit.CalendarEventUpdate, clock) }
    }

    @PutMapping("/employee/calendar-event/{id}")
    fun updateCalendarEvent(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventId,
        @RequestBody body: CalendarEventUpdateForm,
    ) {
        val audit =
            AuditContext()
                .add(id)
                .add(body.tree.orEmpty().keys)
                .add(body.tree.orEmpty().values.filterNotNull().flatten())
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEvent.UPDATE,
                        id,
                    )
                    val event = tx.getCalendarEventById(id) ?: throw NotFound()
                    audit.add(event.unitId).observeDate(event.period.start)
                    validateAttendeeTree(tx, event.unitId, body.tree, event.period)
                    val isSurvey = event.eventType == CalendarEventType.DISCUSSION_SURVEY
                    val notifiedParents =
                        if (isSurvey)
                            tx.getDiscussionSurveyRecipients(id).map { it.parentId }.toSet()
                        else emptySet()
                    val current = tx.getCalendarEventChildIds(event.id)
                    val updated = resolveAttendeeChildIds(tx, event.unitId, body.tree, event.period)
                    val removed = current.minus(updated.toSet())
                    audit.add(removed)
                    removed.forEach { childId ->
                        tx.freeCalendarEventTimeReservationsByChildAndEvent(
                            user,
                            clock.now(),
                            calendarEventId = event.id,
                            childId = childId,
                        )
                    }
                    tx.updateCalendarEvent(id, clock.now(), user.evakaUserId, body)
                    tx.deleteCalendarEventAttendees(id)
                    tx.createCalendarEventAttendees(id, event.unitId, body.tree)
                    if (isSurvey) {
                        planDiscussionSurveyNotifications(
                            tx,
                            clock.now(),
                            id,
                            skipParents = notifiedParents,
                        )
                    }
                }
            }
            .also { audit.log(Audit.CalendarEventUpdate, clock) }
    }

    @PostMapping("/employee/calendar-event/{id}/time")
    fun addCalendarEventTime(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventId,
        @RequestBody body: CalendarEventTimeForm,
    ): CalendarEventTimeId {
        val audit = AuditContext().add(id).observeDate(body.date)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEvent.UPDATE,
                        id,
                    )
                    val associatedEvent = tx.getCalendarEventById(id)
                    if (
                        associatedEvent == null ||
                            associatedEvent.eventType != CalendarEventType.DISCUSSION_SURVEY
                    ) {
                        throw NotFound("No corresponding discussion survey found")
                    }
                    val cetId =
                        tx.createCalendarEventTime(id, body, clock.now(), user.evakaUserId).also {
                            audit.add(it)
                        }
                    val updatedEvent =
                        tx.getCalendarEventById(id)
                            ?: throw NotFound("No corresponding discussion survey found")

                    tx.updateCalendarEventPeriod(
                        eventId = id,
                        modifiedAt = clock.now(),
                        modifiedBy = user.evakaUserId,
                        period = getPeriodOfTimes(updatedEvent.times, clock.today()),
                    )
                    cetId
                }
            }
            .also { audit.log(Audit.CalendarEventTimeCreate, clock) }
    }

    @DeleteMapping("/employee/calendar-event-time/{id}")
    fun deleteCalendarEventTime(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable id: CalendarEventTimeId,
    ) {
        val audit = AuditContext().add(id)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEventTime.DELETE,
                        id,
                    )

                    val preUpdateEventTimeDetails =
                        tx.getDiscussionTimeDetailsByEventTimeId(id)
                            ?: throw BadRequest("Calendar event time not found")
                    audit
                        .add(listOfNotNull(preUpdateEventTimeDetails.eventTime.childId))
                        .observeDate(preUpdateEventTimeDetails.eventTime.date)

                    val calendarEventId =
                        tx.getCalendarEventIdByTimeId(id)
                            ?: throw NotFound("No corresponding discussion survey found")
                    audit.add(calendarEventId)

                    tx.deleteCalendarEventTime(id)

                    val associatedEvent =
                        tx.getCalendarEventById(calendarEventId)
                            ?: throw NotFound("No corresponding calendar event found")

                    tx.updateCalendarEventPeriod(
                        eventId = calendarEventId,
                        modifiedAt = clock.now(),
                        modifiedBy = user.evakaUserId,
                        period = getPeriodOfTimes(associatedEvent.times, clock.today()),
                    )

                    if (preUpdateEventTimeDetails.eventTime.childId != null) {
                        val cancellationRecipients =
                            getRecipientsForChild(tx, preUpdateEventTimeDetails.eventTime.childId)
                        asyncJobRunner.plan(
                            tx,
                            cancellationRecipients.map {
                                AsyncJob.SendDiscussionSurveyReservationCancellationEmail(
                                    eventTitle = associatedEvent.title,
                                    childId = preUpdateEventTimeDetails.eventTime.childId,
                                    language = Language.fi,
                                    calendarEventTime = preUpdateEventTimeDetails.eventTime,
                                    recipientId = it.id,
                                )
                            },
                            runAt = clock.now(),
                        )
                    }
                }
            }
            .also { audit.log(Audit.CalendarEventTimeDelete, clock) }
    }

    @PostMapping("/employee/calendar-event/reservation")
    fun setCalendarEventTimeReservation(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: CalendarEventTimeEmployeeReservationForm,
    ) {
        val audit = AuditContext().add(body.calendarEventTimeId).add(listOfNotNull(body.childId))
        return db.connect { dbc ->
            dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.CalendarEventTime.UPDATE_RESERVATION,
                        body.calendarEventTimeId,
                    )
                    validate(
                        tx = tx,
                        eventTimeId = body.calendarEventTimeId,
                        childId = body.childId,
                    )
                    val preUpdateEventTimeDetails =
                        tx.getDiscussionTimeDetailsByEventTimeId(body.calendarEventTimeId)
                            ?: throw BadRequest("Calendar event time not found")
                    audit
                        .add(listOfNotNull(preUpdateEventTimeDetails.eventTime.childId))
                        .observeDate(preUpdateEventTimeDetails.eventTime.date)

                    tx.freeCalendarEventTimeReservation(user, clock.now(), body.calendarEventTimeId)

                    if (body.childId != null) {
                        val reservationRecipients = getRecipientsForChild(tx, body.childId)
                        tx.insertCalendarEventTimeReservation(
                            eventTimeId = body.calendarEventTimeId,
                            childId = body.childId,
                            modifiedAt = clock.now(),
                            modifiedBy = user.evakaUserId,
                        )

                        if (body.childId != preUpdateEventTimeDetails.eventTime.childId) {
                            asyncJobRunner.plan(
                                tx,
                                reservationRecipients.map {
                                    AsyncJob.SendDiscussionSurveyReservationEmail(
                                        eventTitle = preUpdateEventTimeDetails.title,
                                        childId = body.childId,
                                        language = Language.fi,
                                        calendarEventTime = preUpdateEventTimeDetails.eventTime,
                                        recipientId = it.id,
                                    )
                                },
                                runAt = clock.now(),
                            )
                        }
                    }
                    if (
                        preUpdateEventTimeDetails.eventTime.childId != null &&
                            preUpdateEventTimeDetails.eventTime.childId != body.childId
                    ) {
                        val cancellationRecipients =
                            getRecipientsForChild(tx, preUpdateEventTimeDetails.eventTime.childId)
                        asyncJobRunner.plan(
                            tx,
                            cancellationRecipients.map {
                                AsyncJob.SendDiscussionSurveyReservationCancellationEmail(
                                    eventTitle = preUpdateEventTimeDetails.title,
                                    childId = preUpdateEventTimeDetails.eventTime.childId,
                                    language = Language.fi,
                                    calendarEventTime = preUpdateEventTimeDetails.eventTime,
                                    recipientId = it.id,
                                )
                            },
                            runAt = clock.now(),
                        )
                    }
                }
                .also { audit.log(Audit.CalendarEventTimeReservationUpdate, clock) }
        }
    }

    @PostMapping("/employee/calendar-event/clear-survey-reservations-for-child")
    fun clearEventTimesInEventForChild(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: CalendarEventTimeClearingForm,
    ) {
        val audit = AuditContext().add(body.calendarEventId).add(body.childId)
        db.connect { dbc ->
            dbc.transaction { tx ->
                accessControl.requirePermissionFor(
                    tx,
                    user,
                    clock,
                    Action.CalendarEvent.UPDATE,
                    body.calendarEventId,
                )
                val eventTimesToRemove =
                    tx.getCalendarEventTimesByChildAndEvent(body.childId, body.calendarEventId)
                audit
                    .add(eventTimesToRemove.map { it.id })
                    .observeDate(eventTimesToRemove.minOfOrNull { it.date })
                accessControl.requirePermissionFor(
                    tx,
                    user,
                    clock,
                    Action.CalendarEventTime.UPDATE_RESERVATION,
                    eventTimesToRemove.map { it.id },
                )
                val discussionSurvey =
                    tx.getCalendarEventById(body.calendarEventId)
                        ?: throw BadRequest("Calendar event not found")
                val cancellationRecipients = getRecipientsForChild(tx, body.childId)

                tx.freeCalendarEventTimeReservations(
                    user,
                    clock.now(),
                    eventTimesToRemove.map { it.id }.toSet(),
                )

                // only discussion times in the future should result in cancellation messages
                asyncJobRunner.plan(
                    tx,
                    eventTimesToRemove
                        .filter { HelsinkiDateTime.of(it.date, it.endTime).isAfter(clock.now()) }
                        .flatMap { time ->
                            cancellationRecipients.map { recipient ->
                                AsyncJob.SendDiscussionSurveyReservationCancellationEmail(
                                    eventTitle = discussionSurvey.title,
                                    childId = body.childId,
                                    language = Language.fi,
                                    calendarEventTime = time,
                                    recipientId = recipient.id,
                                )
                            }
                        },
                    runAt = clock.now(),
                )
            }
        }
        audit.log(Audit.CalendarEventChildTimesCancellation, clock)
    }

    @GetMapping("/citizen/calendar-events")
    fun getCitizenCalendarEvents(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) start: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) end: LocalDate,
    ): List<CitizenCalendarEvent> {
        if (start.isAfter(end)) {
            throw BadRequest("Start must be before or equal to the end")
        }
        val range = FiniteDateRange(start, end)
        if (range.durationInDays() > 450) {
            throw BadRequest("Only 450 days of calendar events may be fetched at once")
        }

        val today = clock.today()
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.Person.READ_CALENDAR_EVENTS,
                        user.id,
                    )
                    val daycareEvents = tx.getDaycareEventsForGuardian(user.id, range)
                    val discussionEvents = tx.getDiscussionSurveysForGuardian(user.id, range)

                    val daycareEventResults =
                        daycareEvents
                            .groupBy { it.id }
                            .map { (eventId, attendees) ->
                                CitizenCalendarEvent(
                                    id = eventId,
                                    title = attendees[0].title,
                                    description = attendees[0].description,
                                    period = attendees[0].eventPeriod,
                                    eventType = CalendarEventType.DAYCARE_EVENT,
                                    attendingChildren =
                                        attendees
                                            .groupBy { it.childId }
                                            .mapValues { (_, attendee) ->
                                                attendee
                                                    .groupBy {
                                                        Triple(it.type, it.groupId, it.unitId)
                                                    }
                                                    .map { (t, attendance) ->
                                                        AttendingChild(
                                                            periods = attendance.map { it.period },
                                                            type = t.first,
                                                            groupName = attendance[0].groupName,
                                                            unitName = attendance[0].unitName,
                                                        )
                                                    }
                                            },
                                    timesByChild = emptyMap(),
                                )
                            }
                    val discussionEventResults =
                        discussionEvents
                            .groupBy { it.id }
                            .map { (eventId, attendeeRows) ->
                                CitizenCalendarEvent(
                                    id = eventId,
                                    title = attendeeRows[0].title,
                                    description = attendeeRows[0].description,
                                    eventType = CalendarEventType.DISCUSSION_SURVEY,
                                    period = attendeeRows[0].eventPeriod,
                                    attendingChildren =
                                        attendeeRows
                                            .groupBy { it.childId }
                                            .mapValues { (_, attendee) ->
                                                attendee
                                                    .groupBy {
                                                        Triple(it.type, it.groupId, it.unitId)
                                                    }
                                                    .map { (t, attendance) ->
                                                        AttendingChild(
                                                            periods =
                                                                attendance
                                                                    .map { it.period }
                                                                    .distinct(),
                                                            type = t.first,
                                                            groupName = attendance[0].groupName,
                                                            unitName = attendance[0].unitName,
                                                        )
                                                    }
                                            },
                                    timesByChild =
                                        attendeeRows
                                            .groupBy { it.childId }
                                            .map { (key, values) ->
                                                key to
                                                    values
                                                        .map {
                                                            CitizenCalendarEventTime(
                                                                id = it.eventTimeId,
                                                                childId = it.eventTimeOccupant,
                                                                startTime = it.eventTimeStart,
                                                                endTime = it.eventTimeEnd,
                                                                date = it.eventTimeDate,
                                                                isEditable =
                                                                    !it.eventTimeDate.isBefore(
                                                                        getManipulationWindowStart(
                                                                            today,
                                                                        ),
                                                                    ),
                                                            )
                                                        }
                                                        .toSet()
                                            }
                                            .toMap(),
                                )
                            }
                    daycareEventResults + discussionEventResults
                }
            }
            .also {
                Audit.UnitCalendarEventsRead.log(
                    targetId = AuditId(user.id),
                    meta = mapOf("start" to start, "end" to end, "count" to it.size),
                )
            }
    }

    @GetMapping("/citizen/calendar-events/{eventId}/ics", produces = ["text/calendar"])
    fun exportCitizenCalendarEventIcs(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable eventId: CalendarEventId,
        @RequestParam childId: ChildId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate,
    ): ResponseEntity<ByteArray> {
        val (ics, fileName) =
            db.connect { dbc ->
                    dbc.read { tx ->
                        accessControl.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Citizen.Person.READ_CALENDAR_EVENTS,
                            user.id,
                        )
                        // The attendance (and thus the location) the child has on the given date is
                        // the one matching what the citizen sees in the calendar day view.
                        val rows =
                            tx.getDaycareEventsForGuardian(user.id, FiniteDateRange(date, date))
                                .filter { it.id == eventId && it.childId == childId }
                        val row =
                            rows.firstOrNull { it.period.includes(date) }
                                ?: rows.firstOrNull()
                                ?: throw NotFound(
                                    "Calendar event $eventId not found for child $childId",
                                )
                        val ics =
                            buildIcsCalendar(
                                IcsEvent(
                                    uid = "calendar-event-$eventId@evaka",
                                    summary = row.title,
                                    location = eventLocation(row.unitName, row.groupName),
                                    time =
                                        IcsEventTime.AllDay(
                                            start = row.eventPeriod.start,
                                            // iCalendar all-day DTEND is exclusive
                                            endExclusive = row.eventPeriod.end.plusDays(1),
                                        ),
                                ),
                                dtstamp = clock.now(),
                            )
                        ics to "calendar-event_${row.eventPeriod.start}-${row.eventPeriod.end}.ics"
                    }
                }
                .also {
                    Audit.UnitCalendarEventsRead.log(
                        targetId = AuditId(user.id),
                        objectId = AuditId(eventId),
                    )
                }
        return icsResponse(ics, fileName)
    }

    @GetMapping("/citizen/calendar-event-times/{eventTimeId}/ics", produces = ["text/calendar"])
    fun exportCitizenDiscussionReservationIcs(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @PathVariable eventTimeId: CalendarEventTimeId,
    ): ResponseEntity<ByteArray> {
        val (ics, date) =
            db.connect { dbc ->
                    dbc.read { tx ->
                        accessControl.requirePermissionFor(
                            tx,
                            user,
                            clock,
                            Action.Citizen.Person.READ_CALENDAR_EVENTS,
                            user.id,
                        )
                        val detail =
                            tx.getDiscussionTimeDetailsByEventTimeId(eventTimeId)
                                ?: throw NotFound("Calendar event time $eventTimeId not found")
                        val date = detail.eventTime.date
                        // Restricting to the guardian's children also enforces authorization: an
                        // event time the citizen has no access to yields no rows and a 404.
                        val rows =
                            tx.getDiscussionSurveysForGuardian(user.id, FiniteDateRange(date, date))
                                .filter { it.eventTimeId == eventTimeId }
                        val row =
                            rows.firstOrNull { it.period.includes(date) }
                                ?: rows.firstOrNull()
                                ?: throw NotFound(
                                    "Calendar event time $eventTimeId not found for guardian",
                                )
                        val ics =
                            buildIcsCalendar(
                                IcsEvent(
                                    uid = "calendar-event-time-$eventTimeId@evaka",
                                    summary = row.title,
                                    location = eventLocation(row.unitName, row.groupName),
                                    time =
                                        IcsEventTime.Timed(
                                            start =
                                                HelsinkiDateTime.of(
                                                    row.eventTimeDate,
                                                    row.eventTimeStart,
                                                ),
                                            end =
                                                HelsinkiDateTime.of(
                                                    row.eventTimeDate,
                                                    row.eventTimeEnd,
                                                ),
                                        ),
                                ),
                                dtstamp = clock.now(),
                            )
                        ics to date
                    }
                }
                .also {
                    Audit.UnitCalendarEventsRead.log(
                        targetId = AuditId(user.id),
                        objectId = AuditId(eventTimeId),
                    )
                }
        return icsResponse(ics, "discussion-time_$date.ics")
    }

    private fun eventLocation(unitName: String?, groupName: String?): String =
        listOfNotNull(unitName, groupName?.let { "($it)" }).joinToString(" ")

    private fun icsResponse(ics: String, fileName: String): ResponseEntity<ByteArray> =
        ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("text/calendar;charset=utf-8"))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment()
                    .filename(fileName, Charsets.UTF_8)
                    .build()
                    .toString(),
            )
            .body(ics.toByteArray(Charsets.UTF_8))

    @PostMapping("/citizen/calendar-event/reservation")
    fun addCalendarEventTimeReservation(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @RequestBody body: CalendarEventTimeCitizenReservationForm,
    ) {
        val audit = AuditContext().add(body.calendarEventTimeId).add(body.childId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.Child.CREATE_CALENDAR_EVENT_TIME_RESERVATION,
                        body.childId,
                    )
                    validate(
                        tx = tx,
                        eventTimeId = body.calendarEventTimeId,
                        childId = body.childId,
                    )
                    val eventTimeDetails =
                        tx.getDiscussionTimeDetailsByEventTimeId(body.calendarEventTimeId)
                            ?: throw BadRequest("Calendar event time not found")
                    audit.observeDate(eventTimeDetails.eventTime.date)

                    val reserved =
                        tx.insertCalendarEventTimeReservation(
                            eventTimeId = body.calendarEventTimeId,
                            childId = body.childId,
                            modifiedAt = clock.now(),
                            modifiedBy = user.evakaUserId,
                        )
                    if (!reserved) {
                        throw Conflict(
                            "Calendar event time already reserved",
                            errorCode = "TIME_ALREADY_RESERVED",
                        )
                    }

                    // send reservation email and mobile notification if reservation changes
                    if (eventTimeDetails.eventTime.childId != body.childId) {
                        val recipients = getRecipientsForChild(tx, body.childId)
                        val finalEventTime = eventTimeDetails.eventTime.copy(childId = body.childId)
                        val groupDevices =
                            tx.getCalendarEventReservationGroupDevices(
                                body.calendarEventTimeId,
                                body.childId,
                            )
                        asyncJobRunner.plan(
                            tx,
                            recipients.map {
                                AsyncJob.SendDiscussionSurveyReservationEmail(
                                    eventTitle = eventTimeDetails.title,
                                    childId = body.childId,
                                    language = Language.fi,
                                    calendarEventTime = finalEventTime,
                                    recipientId = it.id,
                                    reservedByCitizen = true,
                                )
                            } +
                                groupDevices.map {
                                    AsyncJob.SendCalendarEventReservationPushNotification(
                                        device = it.device,
                                        groupId = it.groupId,
                                        type =
                                            AsyncJob.CalendarEventReservationNotificationType
                                                .RESERVED,
                                        date = eventTimeDetails.eventTime.date,
                                        startTime = eventTimeDetails.eventTime.startTime,
                                        endTime = eventTimeDetails.eventTime.endTime,
                                    )
                                },
                            runAt = clock.now(),
                        )
                    }
                }
            }
            .also { audit.log(Audit.CalendarEventTimeReservationCreate, clock) }
    }

    @DeleteMapping("/citizen/calendar-event/reservation")
    fun deleteCalendarEventTimeReservation(
        db: Database,
        user: AuthenticatedUser.Citizen,
        clock: EvakaClock,
        @RequestParam calendarEventTimeId: CalendarEventTimeId,
        @RequestParam childId: ChildId,
    ) {
        val audit = AuditContext().add(calendarEventTimeId).add(childId)
        val body = CalendarEventTimeCitizenReservationForm(calendarEventTimeId, childId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Citizen.CalendarEventTime.CANCEL_RESERVATION,
                        body.calendarEventTimeId,
                    )
                    val eventTimeDetails =
                        tx.getDiscussionTimeDetailsByEventTimeId(body.calendarEventTimeId)
                            ?: throw BadRequest("Calendar event time not found")
                    audit.observeDate(eventTimeDetails.eventTime.date)
                    val groupDevices =
                        tx.getCalendarEventReservationGroupDevices(
                            body.calendarEventTimeId,
                            body.childId,
                        )
                    tx.freeCalendarEventTimeReservation(user, clock.now(), body.calendarEventTimeId)
                    val recipients = getRecipientsForChild(tx, body.childId)
                    asyncJobRunner.plan(
                        tx,
                        recipients.map {
                            AsyncJob.SendDiscussionSurveyReservationCancellationEmail(
                                eventTitle = eventTimeDetails.title,
                                childId = body.childId,
                                language = Language.fi,
                                calendarEventTime = eventTimeDetails.eventTime,
                                recipientId = it.id,
                                cancelledByCitizen = true,
                            )
                        } +
                            groupDevices.map {
                                AsyncJob.SendCalendarEventReservationPushNotification(
                                    device = it.device,
                                    groupId = it.groupId,
                                    type =
                                        AsyncJob.CalendarEventReservationNotificationType.CANCELLED,
                                    date = eventTimeDetails.eventTime.date,
                                    startTime = eventTimeDetails.eventTime.startTime,
                                    endTime = eventTimeDetails.eventTime.endTime,
                                )
                            },
                        runAt = clock.now(),
                    )
                }
            }
            .also { audit.log(Audit.CalendarEventTimeReservationDelete, clock) }
    }

    private fun planDiscussionSurveyNotifications(
        tx: Database.Transaction,
        now: HelsinkiDateTime,
        eventId: CalendarEventId,
        skipParents: Set<PersonId> = emptySet(),
    ) {
        asyncJobRunner.plan(
            tx,
            tx.getDiscussionSurveyRecipients(eventId)
                .filter { it.parentId !in skipParents }
                .map {
                    AsyncJob.SendDiscussionSurveyCreationNotificationEmail(
                        recipientId = it.parentId,
                        eventId = eventId,
                        language = it.language,
                    )
                },
            runAt = now,
        )
    }

    private fun validateAttendeeTree(
        tx: Database.Read,
        unitId: DaycareId,
        tree: Map<GroupId, Set<ChildId>?>?,
        period: FiniteDateRange,
    ) {
        if (tree == null) return

        val unitGroupIds = tx.getDaycareGroups(unitId, period.start, period.end).map { it.id }
        if (tree.keys.any { it !in unitGroupIds }) {
            throw BadRequest("Group ID is not of the specified unit's")
        }

        tree.forEach { (groupId, childIds) ->
            if (childIds != null) {
                val groupChildIds = tx.getGroupPlacementChildren(groupId, period)
                val backupCareChildren = tx.getBackupCareChildrenInGroup(unitId, groupId, period)
                if (childIds.any { it !in groupChildIds && it !in backupCareChildren }) {
                    throw BadRequest("Child is not placed into the selected group")
                }
            }
        }
    }
}

@IgnorableReturnValue
private fun AuditContext.addCalendarEvent(event: CalendarEvent): AuditContext =
    add(event.id)
        .add(event.unitId)
        .add(event.groups.map { it.id })
        .add(event.individualChildren.map { it.id })
        .add(event.times.mapNotNull { it.childId })
        .observeDate(event.period.start)

private fun validate(tx: Database.Read, eventTimeId: CalendarEventTimeId, childId: ChildId?) {
    val calendarEventId =
        tx.getCalendarEventIdByTimeId(eventTimeId)
            ?: throw BadRequest("Calendar event time not found")

    if (childId != null && !tx.getCalendarEventChildIds(calendarEventId).contains(childId)) {
        throw BadRequest("Child $childId is not attendee in calendar event")
    }
}

private fun resolveAttendeeChildIds(
    tx: Database.Read,
    unitId: DaycareId,
    tree: Map<GroupId, Set<ChildId>?>?,
    range: FiniteDateRange,
): List<ChildId> {
    return tree?.flatMap {
        if (it.value != null) it.value!!.toList() else tx.getGroupPlacementChildren(it.key, range)
    }
        ?: tx.getDaycarePlacements(
                daycareId = unitId,
                childId = null,
                startDate = range.start,
                endDate = range.end,
            )
            .map { placement -> placement.child.id }
}

private fun getPeriodOfTimes(
    dateList: Set<CalendarEventTime>,
    default: LocalDate,
): FiniteDateRange {
    val minDate = dateList.minOfOrNull { it.date }
    val maxDate = dateList.maxOfOrNull { it.date }
    return if (minDate != null && maxDate != null) FiniteDateRange(minDate, maxDate)
    else FiniteDateRange(default, default)
}

private fun getRecipientsForChild(tx: Database.Transaction, childId: ChildId): List<Person> {
    return tx.getChildGuardiansAndFosterParents(childId, LocalDate.now()).mapNotNull {
        tx.getPersonById(it)
    }
}

// manipulation allowed if there is a full business day "buffer" from today
// i.e. for times on the first business day after the next business day
// today | FRI | SAT | SUN | MON
//   f   |  f  | N/A | N/A |  t
private fun getManipulationWindowStart(originalDate: LocalDate) =
    when (originalDate.dayOfWeek) {
        DayOfWeek.THURSDAY -> originalDate.plusDays(4)

        // MONDAY
        DayOfWeek.FRIDAY -> originalDate.plusDays(4)

        // TUESDAY
        DayOfWeek.SATURDAY -> originalDate.plusDays(3)

        // TUESDAY
        else -> originalDate.plusDays(2)
    }
