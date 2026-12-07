// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.calendarevent

import evaka.core.EmailEnv
import evaka.core.daycare.domain.Language
import evaka.core.emailclient.CalendarEventNotificationData
import evaka.core.emailclient.DiscussionSurveyCreationNotificationData
import evaka.core.emailclient.DiscussionSurveyReservationNotificationData
import evaka.core.emailclient.Email
import evaka.core.emailclient.EmailClient
import evaka.core.emailclient.IEmailMessageProvider
import evaka.core.person.NotificationCategory
import evaka.core.person.getPersonById
import evaka.core.shared.CalendarEventTimeId
import evaka.core.shared.HtmlSafe
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.webpush.CalendarEventSummary
import evaka.core.webpush.CitizenPushNotification
import evaka.core.webpush.CitizenPushNotifications
import evaka.core.webpush.DiscussionTimePushNotificationEvent
import evaka.core.webpush.getPushChildNames
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

private val logger = KotlinLogging.logger {}

@Service
class CalendarEventNotificationService(
    private val emailClient: EmailClient,
    private val citizenPushNotifications: CitizenPushNotifications,
    private val emailEnv: EmailEnv,
    private val emailMessageProvider: IEmailMessageProvider,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
) {

    init {
        asyncJobRunner.registerHandler(::runSendDiscussionSurveyReservationMessage)
        asyncJobRunner.registerHandler(::runSendDiscussionSurveyReservationCancellationMessage)
        asyncJobRunner.registerHandler(::runSendCalendarEventDigestEmail)
        asyncJobRunner.registerHandler(::runSendDiscussionTimeReminder)
        asyncJobRunner.registerHandler(::runSendDiscussionSurveyCreationNotification)
    }

    fun scheduleDiscussionTimeReminders(dbc: Database.Connection, now: HelsinkiDateTime) {
        dbc.transaction { tx ->
            val recipientEventTimes =
                tx.getRecipientsForEventTimeRemindersAt(now.plusDays(2).toLocalDate())

            logger.info { "Scheduling ${recipientEventTimes.size} discussion time reminder mails" }
            asyncJobRunner.plan(
                tx,
                payloads =
                    recipientEventTimes.map {
                        AsyncJob.SendDiscussionReservationReminderEmail(
                            it.parentId,
                            it.language,
                            it.eventTimeId,
                        )
                    },
                runAt = now,
            )
        }
    }

    fun runSendDiscussionSurveyCreationNotification(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendDiscussionSurveyCreationNotificationEmail,
    ) {
        val eventData = db.read { it.getCalendarEventById(msg.eventId) }
        if (eventData == null) {
            logger.info {
                "Skipping discussion survey notification, the survey no longer exists (recipientId: ${msg.recipientId}, eventId: ${msg.eventId})"
            }
            return
        }
        val isRecipient = db.read {
            it.getDiscussionSurveyRecipients(msg.eventId, msg.recipientId).isNotEmpty()
        }
        if (!isRecipient) {
            logger.info {
                "Skipping discussion survey notification, the recipient has nothing to reserve (recipientId: ${msg.recipientId}, eventId: ${msg.eventId})"
            }
            return
        }
        val fromAddress = emailEnv.sender(Language.fi)
        val content =
            emailMessageProvider.discussionSurveyCreationNotification(
                language = msg.language,
                notificationDetails =
                    DiscussionSurveyCreationNotificationData(
                        eventId = msg.eventId,
                        eventTitle = HtmlSafe(eventData.title),
                        eventDescription = HtmlSafe(eventData.description),
                    ),
            )
        Email.create(
                db,
                msg.recipientId,
                NotificationCategory.DISCUSSION_TIME_NOTIFICATION,
                fromAddress,
                content,
                "${msg.recipientId}: ${msg.eventId}",
            )
            ?.also { emailClient.send(it) }
        db.transaction { tx ->
            citizenPushNotifications.plan(
                tx,
                clock.now(),
                msg.recipientId,
                CitizenPushNotification.DiscussionSurvey(
                    msg.eventId,
                    eventData.title,
                    eventData.description,
                ),
            )
        }

        logger.info {
            "Successfully processed discussion survey creation email (recipientId: ${msg.recipientId}, eventId: ${msg.eventId})."
        }
    }

    fun scheduleCalendarEventDigestEmails(dbc: Database.Connection, now: HelsinkiDateTime) {
        dbc.transaction { tx ->
            val parents = tx.getParentsWithNewEventsAfter(now.toLocalDate(), now.minusHours(24))
            logger.info { "Scheduling calendar event notifications to ${parents.size} parents" }
            asyncJobRunner.plan(
                tx,
                parents.map {
                    AsyncJob.SendCalendarEventDigestEmail(it.parentId, it.language, it.events)
                },
                runAt = now,
            )
        }
    }

    fun runSendCalendarEventDigestEmail(
        dbc: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendCalendarEventDigestEmail,
    ) {
        val events = dbc.read { tx -> tx.getCalendarEventsById(msg.events.toSet()) }
        val notificationData =
            events
                .map {
                    CalendarEventNotificationData(
                        HtmlSafe(it.title),
                        it.period,
                        it.groups.map { group -> HtmlSafe(group.name) },
                    )
                }
                .sortedWith(compareBy({ it.period.start }, { it.title.toString() }))
        if (notificationData.isEmpty()) {
            logger.info { "No events to notify for parent ${msg.parentId}" }
            return
        }
        Email.create(
                dbc,
                msg.parentId,
                NotificationCategory.CALENDAR_EVENT_NOTIFICATION,
                emailEnv.sender(msg.language),
                emailMessageProvider.calendarEventNotification(msg.language, notificationData),
                "${clock.today()}:${msg.parentId}",
            )
            ?.also { emailClient.send(it) }
        dbc.transaction { tx ->
            citizenPushNotifications.plan(
                tx,
                clock.now(),
                msg.parentId,
                CitizenPushNotification.CalendarEvents(
                    events.sortedWith(compareBy({ it.period.start }, { it.title })).map { event ->
                        CalendarEventSummary(
                            title = event.title,
                            description = event.description,
                            period = event.period,
                            groupNames = event.groups.map { it.name },
                        )
                    },
                ),
            )
        }
        logger.info {
            "Successfully sent calendar event digest email (personId: ${msg.parentId}, event count: ${notificationData.size})."
        }
    }

    fun runSendDiscussionSurveyReservationMessage(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendDiscussionSurveyReservationEmail,
    ) {
        val eventTime = msg.calendarEventTime
        logger.info {
            "Sending discussion time reservation email for (recipientId: ${msg.recipientId}, eventTimeId: ${eventTime.id})"
        }

        val child = db.read {
            it.getPersonById(msg.childId)
                ?: throw NotFound("Child for discussion time reservation not found")
        }
        val fromAddress = emailEnv.sender(Language.fi)
        val content =
            emailMessageProvider.discussionSurveyReservationNotification(
                language = msg.language,
                notificationDetails =
                    DiscussionSurveyReservationNotificationData(calendarEventTime = eventTime),
            )
        Email.create(
                db,
                msg.recipientId,
                NotificationCategory.DISCUSSION_TIME_NOTIFICATION,
                fromAddress,
                content,
                "${eventTime.id} - ${msg.recipientId}",
            )
            ?.also { emailClient.send(it) }
        if (!msg.reservedByCitizen) {
            db.transaction { tx ->
                citizenPushNotifications.plan(
                    tx,
                    clock.now(),
                    msg.recipientId,
                    CitizenPushNotification.DiscussionTime(
                        eventTime.id,
                        DiscussionTimePushNotificationEvent.RESERVED,
                        eventTime.date,
                        eventTime.startTime,
                        eventTime.endTime,
                        childName = tx.getPushChildNames(listOf(child.id)).getValue(child.id),
                        surveyTitle = msg.eventTitle,
                    ),
                )
            }
        }

        logger.info {
            "Successfully sent discussion time reservation email (recipientId: ${msg.recipientId}, eventTimeId: ${eventTime.id})."
        }
    }

    fun runSendDiscussionSurveyReservationCancellationMessage(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendDiscussionSurveyReservationCancellationEmail,
    ) {
        val eventTime = msg.calendarEventTime
        logger.info {
            "Sending discussion time reservation cancellation email for (recipientId: ${msg.recipientId}, eventTimeId: ${eventTime.id})"
        }
        val child = db.read {
            it.getPersonById(msg.childId)
                ?: throw NotFound("Child for discussion time reservation not found")
        }
        val fromAddress = emailEnv.sender(Language.fi)
        val content =
            emailMessageProvider.discussionSurveyReservationCancellationNotification(
                language = msg.language,
                notificationDetails =
                    DiscussionSurveyReservationNotificationData(calendarEventTime = eventTime),
            )
        Email.create(
                db,
                msg.recipientId,
                NotificationCategory.DISCUSSION_TIME_NOTIFICATION,
                fromAddress,
                content,
                "${eventTime.id} - ${msg.recipientId}",
            )
            ?.also { emailClient.send(it) }
        if (!msg.cancelledByCitizen) {
            db.transaction { tx ->
                citizenPushNotifications.plan(
                    tx,
                    clock.now(),
                    msg.recipientId,
                    CitizenPushNotification.DiscussionTime(
                        eventTime.id,
                        DiscussionTimePushNotificationEvent.CANCELLED,
                        eventTime.date,
                        eventTime.startTime,
                        eventTime.endTime,
                        childName = tx.getPushChildNames(listOf(child.id)).getValue(child.id),
                        surveyTitle = msg.eventTitle,
                    ),
                )
            }
        }

        logger.info {
            "Successfully sent discussion time reservation cancellation email (recipientId: ${msg.recipientId}, eventTimeId: ${eventTime.id})."
        }
    }

    fun runSendDiscussionTimeReminder(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendDiscussionReservationReminderEmail,
    ) {
        logger.info {
            "Processing discussion time reminder email for (recipientId: ${msg.recipientId}, eventTimeId: ${msg.eventTimeId})"
        }

        val messageDetails = db.read { it.getEventTimeReminderInfo(msg.eventTimeId) }
        if (messageDetails == null) {
            logger.info {
                "Skipping discussion time reminder, event time no longer exists (eventTimeId: ${msg.eventTimeId})"
            }
            return
        }
        Email.create(
                db,
                msg.recipientId,
                NotificationCategory.DISCUSSION_TIME_NOTIFICATION,
                emailEnv.sender(msg.recipientLanguage),
                emailMessageProvider.discussionTimeReservationReminder(
                    msg.recipientLanguage,
                    messageDetails,
                ),
                "${msg.recipientId}: ${msg.eventTimeId}",
            )
            ?.also { content -> emailClient.send(content) }
        db.transaction { tx ->
            citizenPushNotifications.plan(
                tx,
                clock.now(),
                msg.recipientId,
                tx.getDiscussionTimeChildAndSurvey(msg.eventTimeId).let { (childId, surveyTitle) ->
                    CitizenPushNotification.DiscussionTime(
                        msg.eventTimeId,
                        DiscussionTimePushNotificationEvent.REMINDER,
                        messageDetails.date,
                        messageDetails.startTime,
                        messageDetails.endTime,
                        childName = tx.getPushChildNames(listOf(childId)).getValue(childId),
                        surveyTitle = surveyTitle,
                    )
                },
            )
        }
    }
}

private fun Database.Read.getDiscussionTimeChildAndSurvey(
    eventTimeId: CalendarEventTimeId,
): Pair<PersonId, String> = createQuery {
    sql(
        """
SELECT cet.child_id, ce.title
FROM calendar_event_time cet
JOIN calendar_event ce ON cet.calendar_event_id = ce.id
WHERE cet.id = ${bind(eventTimeId)}
""",
    )
}
    .exactlyOne { column<PersonId>("child_id") to column<String>("title") }
