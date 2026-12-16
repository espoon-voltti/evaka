// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.messaging

import evaka.core.FullApplicationTest
import evaka.core.application.ApplicationType
import evaka.core.application.notes.createApplicationNote
import evaka.core.application.notes.getApplicationNotes
import evaka.core.application.persistence.daycare.Adult
import evaka.core.application.persistence.daycare.Apply
import evaka.core.application.persistence.daycare.Child
import evaka.core.application.persistence.daycare.DaycareFormV0
import evaka.core.attachment.AttachmentsController
import evaka.core.daycare.CareType
import evaka.core.emailclient.MockEmailClient
import evaka.core.employee.updateEmployeeGlobalRoles
import evaka.core.incomestatement.IncomeStatementBody
import evaka.core.incomestatement.IncomeStatementStatus
import evaka.core.insertServiceNeedOptions
import evaka.core.messaging.MessageController.PostMessagePreflightResponse
import evaka.core.person.insertGuardian
import evaka.core.serviceneed.ShiftCareType
import evaka.core.shared.ApplicationId
import evaka.core.shared.AttachmentId
import evaka.core.shared.ChildId
import evaka.core.shared.DaycareId
import evaka.core.shared.EmployeeId
import evaka.core.shared.GroupId
import evaka.core.shared.MessageAccountId
import evaka.core.shared.MessageContentId
import evaka.core.shared.MessageDraftId
import evaka.core.shared.MessageId
import evaka.core.shared.MessageThreadFolderId
import evaka.core.shared.MessageThreadId
import evaka.core.shared.ServiceNeedOptionId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.CitizenAuthLevel
import evaka.core.shared.auth.UserRole
import evaka.core.shared.auth.insertDaycareAclRow
import evaka.core.shared.auth.syncDaycareGroupAcl
import evaka.core.shared.config.testFeatureConfig
import evaka.core.shared.db.Database
import evaka.core.shared.dev.*
import evaka.core.shared.domain.*
import evaka.core.shared.security.PilotFeature
import evaka.core.snDefaultDaycare
import evaka.core.snDefaultFiveYearOldsDaycare
import evaka.core.snDefaultFiveYearOldsPartDayDaycare
import evaka.core.snDefaultPartDayDaycare
import evaka.core.snDefaultPreschool
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockMultipartFile

private data class DeletionInfo(
    val contentDeletedAt: HelsinkiDateTime?,
    val contentDeletedByEmployeeId: EmployeeId?,
)

class MessageIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired lateinit var attachmentsController: AttachmentsController
    @Autowired lateinit var messageController: MessageController
    @Autowired lateinit var messageControllerCitizen: MessageControllerCitizen
    @Autowired lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>
    private var asyncJobRunningEnabled = true

    private val clock = RealEvakaClock()

    private val area = DevCareArea()
    private val daycare =
        DevDaycare(areaId = area.id, enabledPilotFeatures = setOf(PilotFeature.MESSAGING))
    private val daycare2 =
        DevDaycare(
            areaId = area.id,
            name = "Test Daycare 2",
            type = setOf(CareType.FAMILY),
            enabledPilotFeatures = setOf(PilotFeature.MESSAGING),
        )
    private val groupId1 = GroupId(UUID.randomUUID())
    private val groupId2 = GroupId(UUID.randomUUID())
    private val devEmployee1 = DevEmployee(email = "test.person@espoo.fi")
    private val employee1 =
        AuthenticatedUser.Employee(id = devEmployee1.id, roles = setOf(UserRole.UNIT_SUPERVISOR))
    private val devEmployee2 = DevEmployee(firstName = "Foo", lastName = "Supervisor")
    private val employee2 =
        AuthenticatedUser.Employee(id = devEmployee2.id, roles = setOf(UserRole.UNIT_SUPERVISOR))
    private val serviceWorker =
        DevEmployee(
            firstName = "Service",
            lastName = "Worker",
            roles = setOf(UserRole.SERVICE_WORKER),
        )
    private val messager =
        DevEmployee(
            firstName = "Municipal",
            lastName = "Messager",
            roles = setOf(UserRole.MESSAGING),
        )
    private val financeAdmin =
        DevEmployee(
            firstName = "Finance",
            lastName = "Admin",
            email = "test.person@espoo.fi",
            roles = setOf(UserRole.FINANCE_ADMIN),
        )
    private val adult1 = DevPerson(firstName = "John", lastName = "Doe", ssn = "010180-1232")
    private val adult2 = DevPerson(firstName = "Joan", lastName = "Doe", ssn = "010279-123L")
    private val adult3 = DevPerson(firstName = "Mark", lastName = "Foo")
    private val adult4 = DevPerson(firstName = "Dork", lastName = "Aman")
    private val adult5 = DevPerson(firstName = "Johannes", lastName = "Karhula")
    private val adult6 = DevPerson(firstName = "Ville", lastName = "Vilkas")
    private val adult7 = DevPerson(firstName = "Tepi", lastName = "Turvakiellollinen")
    private val person1 = AuthenticatedUser.Citizen(id = adult1.id, CitizenAuthLevel.STRONG)
    private val person2 = AuthenticatedUser.Citizen(id = adult2.id, CitizenAuthLevel.STRONG)
    private val person3 = AuthenticatedUser.Citizen(id = adult3.id, CitizenAuthLevel.STRONG)
    private val person4 = AuthenticatedUser.Citizen(id = adult4.id, CitizenAuthLevel.STRONG)
    private val person5 = AuthenticatedUser.Citizen(id = adult5.id, CitizenAuthLevel.STRONG)
    private val person6 = AuthenticatedUser.Citizen(id = adult6.id, CitizenAuthLevel.STRONG)
    private val person7 = AuthenticatedUser.Citizen(id = adult7.id, CitizenAuthLevel.STRONG)
    // DOBs matter for yearsOfBirth filter test
    private val child1 = DevPerson(dateOfBirth = LocalDate.of(2017, 6, 1))
    private val child2 = DevPerson(dateOfBirth = LocalDate.of(2016, 3, 1))
    private val child3 = DevPerson(dateOfBirth = LocalDate.of(2018, 9, 1))
    private val child4 = DevPerson(dateOfBirth = LocalDate.of(2019, 3, 2))
    private val child5 = DevPerson(dateOfBirth = LocalDate.of(2018, 11, 13))
    private val child6 = DevPerson(dateOfBirth = LocalDate.of(2018, 11, 13))
    private val child7 = DevPerson(dateOfBirth = LocalDate.of(2018, 7, 28))
    private val child8 = DevPerson(dateOfBirth = LocalDate.of(2013, 3, 10))
    private val placementStart = LocalDate.of(2022, 5, 14)
    private val placementEnd = placementStart.plusMonths(1)
    private val sendTime = HelsinkiDateTime.of(placementStart, LocalTime.of(12, 11))
    private val readTime = sendTime.plusSeconds(30)

    private lateinit var employee1Account: MessageAccountId
    private lateinit var employee2Account: MessageAccountId
    private lateinit var group1Account: MessageAccountId
    private lateinit var group2Account: MessageAccountId
    private lateinit var person1Account: MessageAccountId
    private lateinit var person2Account: MessageAccountId
    private lateinit var person3Account: MessageAccountId
    private lateinit var person4Account: MessageAccountId
    private lateinit var person5Account: MessageAccountId
    private lateinit var person6Account: MessageAccountId
    private lateinit var person7Account: MessageAccountId
    private lateinit var serviceWorkerAccount: MessageAccountId
    private lateinit var municipalAccount: MessageAccountId
    private lateinit var financeAccount: MessageAccountId

    @BeforeEach
    fun setUp() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(daycare2)

            fun insertGroup(id: GroupId, name: String? = null): MessageAccountId {
                tx.insert(
                    DevDaycareGroup(
                        id = id,
                        daycareId = daycare.id,
                        startDate = placementStart,
                        name = name ?: "Testiläiset",
                    ),
                )
                return tx.createDaycareGroupMessageAccount(id)
            }
            group1Account = insertGroup(groupId1)
            group2Account = insertGroup(groupId2, "Group 2")

            fun insertPerson(person: DevPerson): MessageAccountId {
                val id = tx.insert(person, DevPersonType.ADULT)
                return tx.getCitizenMessageAccount(id)
            }
            person1Account = insertPerson(adult1)
            person2Account = insertPerson(adult2)
            person3Account = insertPerson(adult3)
            person4Account = insertPerson(adult4)
            person5Account = insertPerson(adult5)
            person6Account = insertPerson(adult6)
            person7Account = insertPerson(adult7)

            val fridgeHeadId = person4.id

            tx.insertServiceNeedOptions()
            tx.insert(devEmployee1)

            // person 1 and 2 are guardians of child 1
            child1.let {
                insertChild(tx, it, groupId1, optionId = snDefaultPartDayDaycare.id)
                tx.insertGuardian(person1.id, it.id)
                tx.insertGuardian(person2.id, it.id)
                tx.insert(
                    DevParentship(
                        childId = it.id,
                        headOfChildId = fridgeHeadId,
                        startDate = LocalDate.of(2019, 1, 1),
                        endDate = LocalDate.of(2019, 12, 31),
                    ),
                ) // parentship alone does not allow messaging if not a guardian
            }

            // person 2 and 3 are guardian of child 3
            child3.let {
                insertChild(tx, it, groupId1, optionId = snDefaultFiveYearOldsDaycare.id)
                tx.insertGuardian(person2.id, it.id)
                tx.insertGuardian(person3.id, it.id)
            }

            child4.let {
                insertChild(
                    tx,
                    it,
                    groupId2,
                    optionId = snDefaultFiveYearOldsPartDayDaycare.id,
                    shiftCare = ShiftCareType.FULL,
                )
                tx.insertGuardian(person4.id, it.id)
            }

            child5.let {
                insertChild(tx, it, groupId1)
                tx.insert(
                    DevParentship(
                        childId = it.id,
                        headOfChildId = fridgeHeadId,
                        startDate = LocalDate.of(2019, 1, 1),
                        endDate = LocalDate.of(2019, 12, 31),
                    ),
                ) // no guardian, no messages
            }

            // person 3 and 5 are guardian of child 6
            child6.let {
                insertChild(tx, it, groupId1)
                tx.insertGuardian(person3.id, it.id)
                tx.insertGuardian(person5.id, it.id)
            }

            // person 6 and 7 are guardian of child 8
            child8.let {
                insertChild(
                    tx,
                    it,
                    groupId2,
                    daycareId = daycare2.id,
                    optionId = snDefaultPreschool.id,
                    shiftCare = ShiftCareType.INTERMITTENT,
                )
                tx.insertGuardian(person6.id, it.id)
                tx.insertGuardian(person7.id, it.id)
            }

            employee1Account = tx.upsertEmployeeMessageAccount(employee1.id)
            tx.insertDaycareAclRow(daycare.id, employee1.id, UserRole.UNIT_SUPERVISOR)
            tx.syncDaycareGroupAcl(
                daycare.id,
                employee1.id,
                listOf(groupId1, groupId2),
                clock.now(),
            )

            tx.insert(devEmployee2)
            employee2Account = tx.upsertEmployeeMessageAccount(employee2.id)
            tx.insertDaycareAclRow(daycare2.id, employee2.id, UserRole.UNIT_SUPERVISOR)

            tx.insert(serviceWorker)
            serviceWorkerAccount = tx.createServiceWorkerMessageAccount()
            tx.insert(messager)
            municipalAccount = tx.createMunicipalMessageAccount()
            tx.insert(financeAdmin)
            financeAccount = tx.createFinanceMessageAccount()
        }
    }

    @Nested
    inner class SensitiveMessages {

        @Test
        fun `sensitive messages can be sent from personal accounts for single child recipients`() {
            postNewThread(
                title = "title",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            // then the recipient can see it
            assertEquals(
                listOf(Pair(employee1Account, "Juhannus tulee pian")),
                getRegularMessageThreads(person1).first().toSenderContentPairs(),
            )
        }

        @Test
        fun `sensitive messages cannot be sent to multiple recipients`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients =
                        listOf(
                            MessageRecipient.Child(child1.id),
                            MessageRecipient.Child(child2.id),
                        ),
                    user = employee1,
                    sensitive = true,
                )
            }
        }

        @Test
        fun `sensitive messages cannot be sent to != child recipients`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                    user = employee1,
                    sensitive = true,
                )
            }
        }

        @Test
        fun `sensitive messages cannot from != personal accounts`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = group1Account,
                    recipients = listOf(MessageRecipient.Child(adult1.id)),
                    user = employee1,
                    sensitive = true,
                )
            }
        }

        @Test
        fun `weak auth citizen sees redacted view of sensitive message from personal account to child`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content that should be hidden",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val weakAuthUser = AuthenticatedUser.Citizen(id = person1.id, CitizenAuthLevel.WEAK)
            val threads = getAllCitizenMessageThreads(weakAuthUser)

            assertEquals(1, threads.size)
            assertTrue(threads[0] is CitizenMessageThread.Redacted)
            val redacted = threads[0] as CitizenMessageThread.Redacted
            assertEquals(employee1Account, redacted.sender?.id)
            assertNotNull(redacted.sender)
            assertNotNull(redacted.lastMessageSentAt)
            assertTrue(redacted.hasUnreadMessages)
        }

        @Test
        fun `strong auth citizen sees full content of sensitive message`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content that should be visible",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val threads = getAllCitizenMessageThreads(person1)

            assertEquals(1, threads.size)
            assertTrue(threads[0] is CitizenMessageThread.Regular)
            val regular = threads[0] as CitizenMessageThread.Regular
            assertEquals("Sensitive Title", regular.title)
            assertEquals(MessageType.MESSAGE, regular.messageType)
            assertTrue(regular.sensitive)
            assertEquals(1, regular.messages.size)
            assertEquals("Sensitive content that should be visible", regular.messages[0].content)
            assertEquals(employee1Account, regular.messages[0].sender.id)
        }

        @Test
        fun `only guardians and foster parents receive sensitive messages about their child`() {
            val fosterParent = DevPerson(firstName = "Foster", lastName = "Parent")
            db.transaction { tx ->
                tx.insert(fosterParent, DevPersonType.ADULT)
                tx.getCitizenMessageAccount(fosterParent.id)
                tx.insert(
                    DevFosterParent(
                        childId = child1.id,
                        parentId = fosterParent.id,
                        validDuring = DateRange(placementStart, placementEnd),
                        modifiedAt = HelsinkiDateTime.now(),
                        modifiedBy = devEmployee1.evakaUserId,
                    ),
                )
            }

            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val person1Threads = getAllCitizenMessageThreads(person1)
            val person2Threads = getAllCitizenMessageThreads(person2)
            val fosterParentUser =
                AuthenticatedUser.Citizen(id = fosterParent.id, CitizenAuthLevel.STRONG)
            val fosterParentThreads = getAllCitizenMessageThreads(fosterParentUser)

            assertEquals(1, person1Threads.size)
            assertEquals(1, person2Threads.size)
            assertEquals(1, fosterParentThreads.size)

            val nonGuardianUser = AuthenticatedUser.Citizen(id = adult5.id, CitizenAuthLevel.STRONG)
            val nonGuardianThreads = getAllCitizenMessageThreads(nonGuardianUser)
            assertEquals(0, nonGuardianThreads.size)
        }

        @Test
        fun `strong auth citizen can mark sensitive message as read`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            assertEquals(1, unreadMessagesCount(person1))
            assertEquals(1, getUnreadReceivedMessages(person1Account, person1).size)

            val threadId = getRegularMessageThreads(person1).first().id
            markThreadRead(person1, threadId)

            assertEquals(0, unreadMessagesCount(person1))
            assertEquals(0, getUnreadReceivedMessages(person1Account, person1).size)
        }

        @Test
        fun `strong auth citizen can archive sensitive message thread`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val threadsBeforeArchive = getAllCitizenMessageThreads(person1)
            assertEquals(1, threadsBeforeArchive.size)

            val threadId = threadsBeforeArchive.first().id
            messageControllerCitizen.archiveThread(dbInstance(), person1, threadId)

            val threadsAfterArchive = getAllCitizenMessageThreads(person1)
            assertEquals(0, threadsAfterArchive.size)
        }

        @Test
        fun `citizen can view sensitive message after placement ends`() {
            val messageTime = HelsinkiDateTime.of(placementStart.plusDays(10), LocalTime.NOON)
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content during active placement",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
                now = messageTime,
            )

            val afterPlacementEnd = HelsinkiDateTime.of(placementEnd.plusDays(1), LocalTime.NOON)
            val threads = getAllCitizenMessageThreads(person1, now = afterPlacementEnd)

            assertEquals(1, threads.size)
            assertTrue(threads[0] is CitizenMessageThread.Regular)
            val regular = threads[0] as CitizenMessageThread.Regular
            assertEquals("Sensitive Title", regular.title)
            assertEquals("Sensitive content during active placement", regular.messages[0].content)
            assertTrue(regular.sensitive)
        }

        @Test
        fun `weak auth citizen sees redacted view of old sensitive messages after placement ends`() {
            val messageTime = HelsinkiDateTime.of(placementStart.plusDays(10), LocalTime.NOON)
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content during active placement",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
                now = messageTime,
            )

            val afterPlacementEnd = HelsinkiDateTime.of(placementEnd.plusDays(1), LocalTime.NOON)
            val weakAuthUser = AuthenticatedUser.Citizen(id = person1.id, CitizenAuthLevel.WEAK)
            val threads = getAllCitizenMessageThreads(weakAuthUser, now = afterPlacementEnd)

            assertEquals(1, threads.size)
            assertTrue(threads[0] is CitizenMessageThread.Redacted)
            val redacted = threads[0] as CitizenMessageThread.Redacted
            assertNotNull(redacted.sender)
            assertNotNull(redacted.lastMessageSentAt)
        }

        @Test
        fun `sensitive message cannot be sent to child with ended placement`() {
            val endedPlacementStart = LocalDate.now().minusMonths(2)
            val endedPlacementEnd = LocalDate.now().minusDays(1)
            val childWithEndedPlacement = DevPerson()
            val guardianOfEndedPlacement = DevPerson()

            db.transaction { tx ->
                tx.insert(childWithEndedPlacement, DevPersonType.CHILD)
                tx.insert(guardianOfEndedPlacement, DevPersonType.ADULT)
                tx.insertGuardian(guardianOfEndedPlacement.id, childWithEndedPlacement.id)

                val placementId =
                    tx.insert(
                        DevPlacement(
                            childId = childWithEndedPlacement.id,
                            unitId = daycare.id,
                            startDate = endedPlacementStart,
                            endDate = endedPlacementEnd,
                        ),
                    )
                tx.insert(
                    DevDaycareGroupPlacement(
                        daycarePlacementId = placementId,
                        daycareGroupId = groupId1,
                        startDate = endedPlacementStart,
                        endDate = endedPlacementEnd,
                    ),
                )
                tx.insert(
                    DevServiceNeed(
                        confirmedBy = employee1.evakaUserId,
                        placementId = placementId,
                        startDate = endedPlacementStart,
                        endDate = endedPlacementEnd,
                        optionId = snDefaultDaycare.id,
                    ),
                )
            }

            val preflightResponse =
                postNewThreadPreflightCheck(
                    user = employee1,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(childWithEndedPlacement.id)),
                )
            assertEquals(0, preflightResponse.numberOfRecipientAccounts)

            val messageContentId =
                postNewThread(
                    title = "Sensitive Title",
                    message = "Sensitive content",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(childWithEndedPlacement.id)),
                    user = employee1,
                    sensitive = true,
                )
            assertNull(messageContentId)
        }

        @Test
        fun `citizen with strong auth can reply to sensitive message`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val thread = getRegularMessageThreads(person1).first()

            replyToThread(
                person1,
                thread.id,
                setOf(employee1Account),
                "Reply to sensitive message",
                now = sendTime.plusSeconds(1),
            )

            val threadsAfterReply = getRegularMessageThreads(person1)
            assertEquals(1, threadsAfterReply.size)
            val updatedThread = threadsAfterReply.first()
            assertEquals(2, updatedThread.messages.size)
            assertEquals("Reply to sensitive message", updatedThread.messages.last().content)
            assertEquals(person1Account, updatedThread.messages.last().sender.id)

            val employeeThreads = getEmployeeMessageThreads(employee1Account, employee1)
            val employeeThread = employeeThreads.first { it.id == thread.id }
            assertEquals(2, employeeThread.messages.size)
            assertEquals("Reply to sensitive message", employeeThread.messages.last().content)
        }

        @Test
        fun `weak auth citizen cannot reply to sensitive message`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val thread = getRegularMessageThreads(person1).first()

            val weakAuthUser = AuthenticatedUser.Citizen(id = person1.id, CitizenAuthLevel.WEAK)
            val threads = getAllCitizenMessageThreads(weakAuthUser)
            assertEquals(1, threads.size)
            assertTrue(threads[0] is CitizenMessageThread.Redacted)

            assertThrows<Forbidden> {
                messageControllerCitizen.replyToThread(
                    dbInstance(),
                    weakAuthUser,
                    MockEvakaClock(readTime),
                    thread.id,
                    ReplyToMessageBody(
                        content = "Attempted reply",
                        recipientAccountIds = setOf(employee1Account),
                    ),
                )
            }
        }

        @Test
        fun `reply to sensitive message maintains thread sensitivity flag`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val thread = getRegularMessageThreads(person1).first()
            assertTrue(thread.sensitive)

            replyToThread(
                person1,
                thread.id,
                setOf(employee1Account),
                "Citizen reply",
                now = sendTime.plusSeconds(1),
            )

            val threadsAfterCitizenReply = getRegularMessageThreads(person1)
            val threadAfterCitizenReply = threadsAfterCitizenReply.first()
            assertTrue(threadAfterCitizenReply.sensitive)

            replyToThread(
                employee1,
                employee1Account,
                threadAfterCitizenReply.id,
                setOf(person1Account),
                "Employee reply back",
                now = sendTime.plusSeconds(2),
            )

            val threadsAfterEmployeeReply = getRegularMessageThreads(person1)
            val threadAfterEmployeeReply = threadsAfterEmployeeReply.first()
            assertTrue(threadAfterEmployeeReply.sensitive)

            val weakAuthUser = AuthenticatedUser.Citizen(id = person1.id, CitizenAuthLevel.WEAK)
            val weakAuthThreads = getAllCitizenMessageThreads(weakAuthUser)
            assertEquals(1, weakAuthThreads.size)
            assertTrue(weakAuthThreads[0] is CitizenMessageThread.Redacted)
        }

        @Test
        fun `cannot add new recipients when replying to sensitive message thread`() {
            postNewThread(
                title = "Sensitive Title",
                message = "Sensitive content",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                sensitive = true,
            )

            val thread = getRegularMessageThreads(person1).first()

            assertThrows<Forbidden> {
                replyToThread(
                    person1,
                    thread.id,
                    setOf(employee1Account, person3Account),
                    "Attempted reply with new recipient",
                )
            }
        }

        @Test
        fun `group account cannot send sensitive messages`() {
            val exception =
                assertThrows<BadRequest> {
                    postNewThread(
                        title = "Sensitive Title",
                        message = "Sensitive content",
                        messageType = MessageType.MESSAGE,
                        sender = group1Account,
                        recipients = listOf(MessageRecipient.Child(child1.id)),
                        user = employee1,
                        sensitive = true,
                    )
                }
            assertEquals(
                "Sensitive messages are only allowed to be sent from personal accounts to a single child recipient or from financial account to a single citizen",
                exception.message,
            )
        }

        @Test
        fun `finance account cannot send sensitive messages to child`() {
            val exception =
                assertThrows<BadRequest> {
                    postNewThread(
                        title = "Sensitive Title",
                        message = "Sensitive content",
                        messageType = MessageType.MESSAGE,
                        sender = financeAccount,
                        recipients = listOf(MessageRecipient.Child(child1.id)),
                        user = financeAdmin.user,
                        sensitive = true,
                    )
                }
            assertEquals(
                "Sensitive messages are only allowed to be sent from personal accounts to a single child recipient or from financial account to a single citizen",
                exception.message,
            )
        }

        @Test
        fun `municipal account cannot send sensitive messages`() {
            val exception =
                assertThrows<BadRequest> {
                    postNewThread(
                        title = "Sensitive Title",
                        message = "Sensitive content",
                        messageType = MessageType.MESSAGE,
                        sender = municipalAccount,
                        recipients = listOf(MessageRecipient.Child(child1.id)),
                        user = messager.user,
                        sensitive = true,
                    )
                }
            assertEquals(
                "Sensitive messages are only allowed to be sent from personal accounts to a single child recipient or from financial account to a single citizen",
                exception.message,
            )
        }

        @Test
        fun `service worker account cannot send sensitive messages`() {
            val exception =
                assertThrows<BadRequest> {
                    postNewThread(
                        title = "Sensitive Title",
                        message = "Sensitive content",
                        messageType = MessageType.MESSAGE,
                        sender = serviceWorkerAccount,
                        recipients = listOf(MessageRecipient.Child(child1.id)),
                        user = serviceWorker.user,
                        sensitive = true,
                    )
                }
            assertEquals(
                "Sensitive messages are only allowed to be sent from personal accounts to a single child recipient or from financial account to a single citizen",
                exception.message,
            )
        }
    }

    @Nested
    inner class CitizenSending {

        @Test
        fun `citizen can send a new messages to multiple accounts if they are related to all selected children`() {
            val groupId3 = GroupId(UUID.randomUUID())
            val group3Account = db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }

                tx.insert(
                    DevDaycareGroup(
                        id = groupId3,
                        daycareId = daycare2.id,
                        startDate = placementStart,
                    ),
                )
                child7.let {
                    insertChild(tx, it, groupId3, daycare2.id)
                    tx.insertGuardian(person2.id, it.id)
                }

                tx.createDaycareGroupMessageAccount(groupId3)
            }

            // Both children in group 1 -> ok
            postNewThread(
                user = person2,
                title = "title",
                message = "content",
                children = listOf(child1.id, child3.id),
                recipients = listOf(group1Account),
            )

            // Child 1 in group 1, child 2 in group 2 -> ok
            postNewThread(
                user = person2,
                title = "title",
                message = "content",
                children = listOf(child1.id, child2.id),
                recipients = listOf(group1Account, group2Account),
            )

            // None of the children in group 2 -> fail
            assertThrows<BadRequest> {
                postNewThread(
                    user = person2,
                    title = "title",
                    message = "content",
                    children = listOf(child1.id, child3.id),
                    recipients = listOf(group1Account, group2Account),
                )
            }

            // Child 1 in group 1, child 7 in group 3, but groups in different unit -> not ok
            assertThrows<BadRequest> {
                postNewThread(
                    user = person2,
                    title = "title",
                    message = "content",
                    children = listOf(child1.id, child7.id),
                    recipients = listOf(group1Account, group3Account),
                )
            }
        }

        @Test
        fun `citizen cannot send message to group when NONE of selected children are in that group`() {
            val groupId3 = GroupId(UUID.randomUUID())
            val group3Account = db.transaction { tx ->
                tx.insert(
                    DevDaycareGroup(
                        id = groupId3,
                        daycareId = daycare.id,
                        startDate = placementStart,
                        name = "Group 3",
                    ),
                )
                tx.createDaycareGroupMessageAccount(groupId3)
            }

            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }

            assertThrows<BadRequest> {
                postNewThread(
                    user = person2,
                    title = "title",
                    message = "content",
                    children = listOf(child1.id, child2.id),
                    recipients = listOf(group3Account),
                )
            }
        }

        @Test
        fun `citizen can send message to employee when ALL selected children are related to that employee`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }

            postNewThread(
                user = person2,
                title = "title",
                message = "content",
                children = listOf(child1.id, child2.id),
                recipients = listOf(employee1Account),
            )

            val threads = getRegularMessageThreads(person2)
            assertEquals(1, threads.size)
            assertEquals("title", threads[0].title)
            assertEquals("content", threads[0].messages[0].content)
        }

        @Test
        fun `citizen cannot send message to employee when only SOME selected children are related to that employee`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
                tx.insertGuardian(person2.id, child8.id)
            }

            assertThrows<BadRequest> {
                postNewThread(
                    user = person2,
                    title = "title",
                    message = "content",
                    children = listOf(child1.id, child8.id),
                    recipients = listOf(employee1Account),
                )
            }
        }

        @Test
        fun `citizen can send message with multiple children when all recipients are valid for ALL children`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }

            postNewThread(
                user = person2,
                title = "title",
                message = "content",
                children = listOf(child1.id, child2.id),
                recipients = listOf(employee1Account, group1Account),
            )

            val threads = getRegularMessageThreads(person2)
            assertEquals(1, threads.size)
            assertEquals("title", threads[0].title)
            assertEquals("content", threads[0].messages[0].content)
        }

        @Test
        fun `citizen can send message to groups when all selected children are in same unit`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }

            postNewThread(
                user = person2,
                title = "title",
                message = "content",
                children = listOf(child1.id, child2.id),
                recipients = listOf(group1Account, group2Account),
            )

            val threads = getRegularMessageThreads(person2)
            assertEquals(1, threads.size)
            assertEquals("title", threads[0].title)
            assertEquals("content", threads[0].messages[0].content)
        }

        @Test
        fun `citizen can reply to thread with multiple children`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }

            val threadId =
                postNewThread(
                    user = person2,
                    title = "Message about both children",
                    message = "content",
                    children = listOf(child1.id, child2.id),
                    recipients = listOf(employee1Account),
                )

            val threads = getRegularMessageThreads(person2)
            assertEquals(1, threads.size)
            assertEquals(threadId, threads[0].id)
            assertEquals(
                setOf(child1.id, child2.id),
                threads[0].children.map { it.childId }.toSet(),
            )

            replyToThread(
                user = person2,
                threadId = threads[0].id,
                recipientAccountIds = setOf(employee1Account),
                content = "reply content",
                now = sendTime.plusSeconds(1),
            )

            val threadsAfterReply = getRegularMessageThreads(person2)
            assertEquals(1, threadsAfterReply.size)
            assertEquals(2, threadsAfterReply[0].messages.size)
            assertEquals("reply content", threadsAfterReply[0].messages[1].content)
            // Verify children association is preserved after reply
            assertEquals(
                setOf(child1.id, child2.id),
                threadsAfterReply[0].children.map { it.childId }.toSet(),
            )
        }

        @Test
        fun `thread with multiple children remains accessible when only some children have active placements`() {
            // Create child 2 with placement ending early
            val child2PlacementEnd = placementStart.plusDays(10)
            db.transaction { tx ->
                tx.insert(child2, DevPersonType.CHILD)
                tx.insertGuardian(person2.id, child2.id)
                val placementId =
                    tx.insert(
                        DevPlacement(
                            childId = child2.id,
                            unitId = daycare.id,
                            startDate = placementStart,
                            endDate = child2PlacementEnd,
                        ),
                    )
                tx.insert(
                    DevDaycareGroupPlacement(
                        daycarePlacementId = placementId,
                        daycareGroupId = groupId2,
                        startDate = placementStart,
                        endDate = child2PlacementEnd,
                    ),
                )
                tx.insert(
                    DevServiceNeed(
                        confirmedBy = employee1.evakaUserId,
                        placementId = placementId,
                        startDate = placementStart,
                        endDate = child2PlacementEnd,
                        optionId = snDefaultDaycare.id,
                        shiftCare = ShiftCareType.NONE,
                    ),
                )
            }

            // child 1 already exists with normal placement period (setup in @BeforeEach)
            // person2 is already a guardian of child 1

            // Send message while both placements are active
            val threadId =
                postNewThread(
                    user = person2,
                    title = "Message about both children",
                    message = "content",
                    children = listOf(child1.id, child2.id),
                    recipients = listOf(employee1Account),
                    now = HelsinkiDateTime.of(placementStart.plusDays(5), LocalTime.NOON),
                )

            // After child 2's placement ends but child 1's is still active
            val afterChild2PlacementEnds =
                HelsinkiDateTime.of(child2PlacementEnd.plusDays(1), LocalTime.NOON)

            // Thread should still be accessible for viewing
            val threads = getRegularMessageThreads(person2, now = afterChild2PlacementEnds)
            assertEquals(1, threads.size)
            assertEquals(threadId, threads[0].id)
            // Verify both children are still associated with the thread
            assertEquals(
                setOf(child1.id, child2.id),
                threads[0].children.map { it.childId }.toSet(),
            )
            // Verify the message content is accessible
            assertEquals(1, threads[0].messages.size)
            assertEquals("content", threads[0].messages[0].content)
        }

        @Test
        fun `citizen with multiple children can send message selecting subset of their children`() {
            val child1 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 5, 1),
                    ssn = "010518A9995",
                    firstName = "Child",
                    lastName = "Five",
                )
            val child2 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 6, 1),
                    ssn = "010618A9996",
                    firstName = "Child",
                    lastName = "Six",
                )
            val child3 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 7, 1),
                    ssn = "010718A9997",
                    firstName = "Child",
                    lastName = "Seven",
                )

            db.transaction { tx ->
                insertChild(tx, child1, groupId1)
                tx.insertGuardian(person1.id, child1.id)

                insertChild(tx, child2, groupId1)
                tx.insertGuardian(person1.id, child2.id)

                insertChild(tx, child3, groupId1)
                tx.insertGuardian(person1.id, child3.id)
            }

            val title = "Message with subset of children"
            val content = "This message is sent with only children 1 and 2 selected"

            val threadId =
                postNewThread(
                    user = person1,
                    title = title,
                    message = content,
                    recipients = listOf(group1Account),
                    children = listOf(child1.id, child2.id),
                )

            val employeeThreads = getEmployeeMessageThreads(group1Account, employee1)
            val citizenThreads = getRegularMessageThreads(person1)

            assertEquals(1, employeeThreads.size)
            assertEquals(1, citizenThreads.size)
            assertEquals(threadId, employeeThreads[0].id)
            assertEquals(threadId, citizenThreads[0].id)

            assertEquals(title, employeeThreads[0].title)
            assertEquals(content, employeeThreads[0].messages[0].content)

            assertEquals(title, citizenThreads[0].title)
            assertEquals(content, citizenThreads[0].messages[0].content)

            db.read { tx ->
                val threadChildren =
                    tx.createQuery {
                            sql(
                                "SELECT child_id FROM message_thread_children WHERE thread_id = ${bind(threadId)}",
                            )
                        }
                        .toList<ChildId>()
                assertEquals(2, threadChildren.size)
                assertTrue(threadChildren.contains(child1.id))
                assertTrue(threadChildren.contains(child2.id))
                assertTrue(!threadChildren.contains(child3.id))
            }
        }

        @Test
        fun `citizen cannot reply to a message if the related placement has ended`() {
            db.transaction { tx ->
                child2.let {
                    insertChild(tx, it, groupId2)
                    tx.insertGuardian(person2.id, it.id)
                }
            }
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child2.id)),
                user = employee1,
                now = HelsinkiDateTime.of(placementEnd, LocalTime.NOON),
            )
            val threads = getRegularMessageThreads(person2)
            replyToThread(
                user = person2,
                threadId = threads.first().id,
                recipientAccountIds = setOf(employee1Account),
                content = "Viimeisen päivän vastaus",
                now = HelsinkiDateTime.of(placementEnd, LocalTime.NOON).plusMinutes(10),
            )
            assertThrows<Forbidden> {
                replyToThread(
                    user = person2,
                    threadId = threads.first().id,
                    recipientAccountIds = setOf(employee1Account),
                    content = "Se on ohi",
                    now = HelsinkiDateTime.of(placementEnd.plusDays(1), LocalTime.NOON),
                )
            }
        }
    }

    @Nested
    inner class ServiceWorker {

        @Test
        fun `sending a message with a relatedApplicationId creates a note on the application with the contents and a link to the thread`() {
            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }

            val messageContent = "Hakemuksesta puuttuu tietoja, täydennäthän ne"
            // when a message thread related to an application is created
            val messageContentId =
                postNewThread(
                    title = "Hakemuksenne",
                    message = messageContent,
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = applicationId,
                )

            db.transaction { tx ->
                // then a note is created on the application
                val applicationNotes =
                    tx.getApplicationNotes(
                        applicationId,
                        deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    )
                assertEquals(1, applicationNotes.size)
                val note = applicationNotes.first()
                assertEquals(messageContent, note.content)

                // and the threadId points to the correct thread
                val messageThreadId =
                    tx.createQuery {
                            sql(
                                "SELECT thread_id FROM message WHERE content_id = ${bind(messageContentId)}",
                            )
                        }
                        .exactlyOne<MessageThreadId>()
                assertEquals(messageThreadId, note.messageThreadId)
            }
        }

        @Test
        fun `the citizen recipient can reply to a message regarding their application, sent by a service worker`() {
            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }

            val messageContent = "Tähän viestiin pitäisi pystyä vastaamaan"
            // when a message thread related to an application is created
            postNewThread(
                title = "Vastaa heti",
                message = messageContent,
                messageType = MessageType.MESSAGE,
                sender = serviceWorkerAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = serviceWorker.user,
                relatedApplicationId = applicationId,
            )
            val thread = getRegularMessageThreads(person1)[0]
            replyToThread(
                threadId = thread.id,
                content = "Vastaus",
                recipientAccountIds = setOf(serviceWorkerAccount),
                user = person1,
                now = clock.now(),
            )
            assertEquals(1, unreadMessagesCount(serviceWorkerAccount, serviceWorker.user))
        }

        @Test
        fun `service worker can move a thread to a folder`() {
            val folder1 = DevMessageThreadFolder(owner = serviceWorkerAccount, name = "Eteläinen")
            val folder2 = DevMessageThreadFolder(owner = serviceWorkerAccount, name = "Pohjoinen")
            val folderOther =
                DevMessageThreadFolder(owner = municipalAccount, name = "Toisen käyttäjän kansio")
            db.transaction { tx ->
                tx.insert(folder1)
                tx.insert(folder2)
                tx.insert(folderOther)
            }

            assertEquals(
                setOf(
                    MessageController.MessageThreadFolder(
                        id = folder1.id,
                        ownerId = folder1.owner,
                        name = folder1.name,
                    ),
                    MessageController.MessageThreadFolder(
                        id = folder2.id,
                        ownerId = folder2.owner,
                        name = folder2.name,
                    ),
                ),
                getFolders(serviceWorker.user).toSet(),
            )

            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }

            postNewThread(
                title = "Vastaa heti",
                message = "Tähän viestiin pitäisi pystyä vastaamaan",
                messageType = MessageType.MESSAGE,
                sender = serviceWorkerAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = serviceWorker.user,
                relatedApplicationId = applicationId,
                initialFolder = folder1.id,
            )

            assertEquals(
                1,
                getMessagesInFolder(serviceWorkerAccount, folder1.id, serviceWorker.user).data.size,
            )
            val threadId =
                getMessagesInFolder(serviceWorkerAccount, folder1.id, serviceWorker.user)
                    .data
                    .first()
                    .id
            assertEquals(
                0,
                getMessagesInFolder(serviceWorkerAccount, folder2.id, serviceWorker.user).data.size,
            )

            val thread = getRegularMessageThreads(person1)[0]
            replyToThread(
                threadId = thread.id,
                content = "Vastaus",
                recipientAccountIds = setOf(serviceWorkerAccount),
                user = person1,
                now = clock.now(),
            )

            assertEquals(
                UnreadCountByAccount(
                    accountId = serviceWorkerAccount,
                    unreadCount = 0,
                    unreadCopyCount = 0,
                    unreadCountByFolder = mapOf(folder1.id to 1),
                ),
                unreadMessagesCounts(serviceWorkerAccount, serviceWorker.user),
            )
            assertEquals(
                1,
                getMessagesInFolder(serviceWorkerAccount, folder1.id, serviceWorker.user).data.size,
            )
            assertEquals(
                2,
                getMessagesInFolder(serviceWorkerAccount, folder1.id, serviceWorker.user)
                    .data
                    .first()
                    .messages
                    .size,
            )

            moveThreadToFolder(serviceWorkerAccount, threadId, folder2.id, serviceWorker.user)

            assertEquals(
                UnreadCountByAccount(
                    accountId = serviceWorkerAccount,
                    unreadCount = 0,
                    unreadCopyCount = 0,
                    unreadCountByFolder = mapOf(folder2.id to 1),
                ),
                unreadMessagesCounts(serviceWorkerAccount, serviceWorker.user),
            )
            assertEquals(
                0,
                getMessagesInFolder(serviceWorkerAccount, folder1.id, serviceWorker.user).data.size,
            )
            assertEquals(
                1,
                getMessagesInFolder(serviceWorkerAccount, folder2.id, serviceWorker.user).data.size,
            )

            assertThrows<NotFound> {
                moveThreadToFolder(
                    serviceWorkerAccount,
                    threadId,
                    folderOther.id,
                    serviceWorker.user,
                )
            }
        }

        @Test
        fun `service workers cannot send messages without a related application ID`() {
            // when a message thread related to an application is created
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = null,
                )
            }
        }

        @Test
        fun `service workers cannot send messages to children`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = ApplicationId(UUID.randomUUID()),
                )
            }
        }

        @Test
        fun `service workers cannot send messages to areas`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Area(area.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = ApplicationId(UUID.randomUUID()),
                )
            }
        }

        @Test
        fun `service workers cannot send messages to units`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Unit(daycare.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = ApplicationId(UUID.randomUUID()),
                )
            }
        }

        @Test
        fun `service workers cannot send messages to groups`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Group(groupId1)),
                    user = serviceWorker.user,
                    relatedApplicationId = ApplicationId(UUID.randomUUID()),
                )
            }
        }

        @Test
        fun `non-service worker accounts cannot have a related application`() {
            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }

            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                    relatedApplicationId = applicationId,
                )
            }
        }

        @Test
        fun `service workers cannot send messages to a citizen who has not sent the application identified by related application id`() {
            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }

            // when a message thread related to an application is created
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Citizen(adult2.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = applicationId,
                )
            }
        }
    }

    @Nested
    inner class ThreadLogic {

        @Test
        fun `a thread is created, accessed and replied to by participants who are guardian of the same child`() {
            // when a message thread is created
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id, false)),
                user = employee1,
                now = sendTime,
            )

            // then sender does not see it in received messages
            assertEquals(listOf(), getEmployeeMessageThreads(employee1Account, employee1))

            // then recipient can see it in received messages
            val threadWithOneReply = getRegularMessageThreads(person1)[0]
            assertEquals("Juhannus", threadWithOneReply.title)
            assertEquals(MessageType.MESSAGE, threadWithOneReply.messageType)
            assertEquals(
                listOf(Pair(employee1Account, "Juhannus tulee pian")),
                threadWithOneReply.toSenderContentPairs(),
            )

            // when
            val replyTime = sendTime.plusSeconds(1)
            replyToThread(
                person1,
                threadWithOneReply.id,
                setOf(employee1Account, person2Account),
                "No niinpä näyttää tulevan",
                now = replyTime,
            )

            // then recipients see the same data
            val person1Threads = getRegularMessageThreads(person1)
            assertEquals(
                listOf(replyTime, null),
                person1Threads.flatMap { thread ->
                    thread.messages
                        .sortedBy { message -> message.sentAt }
                        .map { message -> message.readAt }
                },
            )
            val person1ThreadsWithoutReadAt = person1Threads.map { thread ->
                thread.copy(
                    messages = thread.messages.map { message -> message.copy(readAt = null) },
                )
            }
            val person2Threads = getRegularMessageThreads(person2)
            assertEquals(person1ThreadsWithoutReadAt, person2Threads)
            assertEquals(
                getEmployeeMessageThreads(employee1Account, employee1).map { messageThread ->
                    CitizenMessageThread.Regular(
                        messageThread.id,
                        messageThread.urgent,
                        messageThread.children,
                        messageThread.type,
                        messageThread.title,
                        messageThread.sensitive,
                        messageThread.isCopy,
                        messageThread.applicationStatus,
                        messageThread.messages,
                    )
                },
                person2Threads,
            )

            // then thread has both messages in correct order
            assertEquals(1, person2Threads.size)
            val person2Thread = person2Threads[0]
            assertEquals("Juhannus", person2Thread.title)
            assertEquals(
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(person1Account, "No niinpä näyttää tulevan"),
                ),
                person2Thread.toSenderContentPairs(),
            )

            // when person one replies to the employee only
            replyToThread(
                person1,
                person2Thread.id,
                setOf(employee1Account),
                "person 2 does not see this",
                now = sendTime.plusSeconds(2),
            )

            // then person one and employee see the new message
            val threadContentWithTwoReplies =
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(person1Account, "No niinpä näyttää tulevan"),
                    Pair(person1Account, "person 2 does not see this"),
                )
            assertEquals(
                threadContentWithTwoReplies,
                getRegularMessageThreads(person1)[0].toSenderContentPairs(),
            )
            assertEquals(
                threadContentWithTwoReplies,
                getEmployeeMessageThreads(employee1Account, employee1)[0].toSenderContentPairs(),
            )

            // then person two does not see the message
            assertEquals(
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(person1Account, "No niinpä näyttää tulevan"),
                ),
                getRegularMessageThreads(person2)[0].toSenderContentPairs(),
            )

            // when author replies to person two
            replyToThread(
                user = employee1,
                sender = employee1Account,
                threadId = threadWithOneReply.id,
                recipientAccountIds = setOf(person2Account),
                content = "person 1 does not see this",
                now = sendTime.plusSeconds(3),
            )

            // then person two sees that
            assertEquals(
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(person1Account, "No niinpä näyttää tulevan"),
                    Pair(employee1Account, "person 1 does not see this"),
                ),
                getRegularMessageThreads(person2)[0].toSenderContentPairs(),
            )

            // then person one does not see that
            assertEquals(
                threadContentWithTwoReplies,
                getRegularMessageThreads(person1)[0].toSenderContentPairs(),
            )

            // then employee sees all the messages
            assertEquals(
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(person1Account, "No niinpä näyttää tulevan"),
                    Pair(person1Account, "person 2 does not see this"),
                    Pair(employee1Account, "person 1 does not see this"),
                ),
                getEmployeeMessageThreads(employee1Account, employee1)[0].toSenderContentPairs(),
            )

            // then employee can see all sent messages
            assertEquals(
                listOf("person 1 does not see this", "Juhannus tulee pian"),
                getSentMessages(employee1Account, employee1).map { it.content },
            )
        }

        @Test
        fun `a message is split to several threads by guardianship`() {
            // when a new thread is created to several recipients who do not all have common
            // children
            val title = "Thread splitting"
            val content = "This message is sent to several participants and split to threads"
            val recipients =
                listOf(
                    MessageRecipient.Child(child1.id),
                    MessageRecipient.Child(child4.id),
                    MessageRecipient.Child(child6.id),
                )
            val recipientNames = listOf("Hippiäiset", "Jani")
            postNewThread(
                title = title,
                message = content,
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = recipients,
                recipientNames = recipientNames,
                user = employee1,
            )

            // then three threads should be created
            db.read {
                assertEquals(
                    1,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_content") }
                        .exactlyOne<Int>(),
                )
                assertEquals(
                    3,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_thread") }
                        .exactlyOne<Int>(),
                )
                assertEquals(
                    3,
                    it.createQuery { sql("SELECT COUNT(id) FROM message") }.exactlyOne<Int>(),
                )
                assertEquals(
                    5,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_recipients") }
                        .exactlyOne<Int>(),
                )
            }

            // then sent message is shown as one
            val sentMessages = db.read {
                it.getMessagesSentByAccount(
                    employee1Account,
                    10,
                    1,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            assertEquals(1, sentMessages.total)
            assertEquals(1, sentMessages.data.size)
            assertEquals(recipientNames, sentMessages.data.flatMap { it.recipientNames })
            assertEquals(title, sentMessages.data[0].threadTitle)
            assertEquals(MessageType.MESSAGE, sentMessages.data[0].type)
            assertEquals(content, sentMessages.data[0].content)

            // then threads are grouped properly
            // person 1 and 2: common child
            // person 2 and 3: common child
            // person 4: no child
            val person1Threads = getRegularMessageThreads(person1)
            val person2Threads = getRegularMessageThreads(person2)
            val person3Threads = getRegularMessageThreads(person3)
            val person4Threads = getRegularMessageThreads(person4)
            val person5Threads = getRegularMessageThreads(person5)

            assertEquals(1, person1Threads.size)
            assertEquals(1, person2Threads.size)
            assertEquals(1, person3Threads.size)
            assertEquals(1, person4Threads.size)
            assertEquals(1, person5Threads.size)
            assertEquals(person1Threads, person2Threads)
            assertEquals(person3Threads, person5Threads)
            assertNotEquals(person1Threads, person3Threads)
            assertNotEquals(person1Threads, person4Threads)
            assertNotEquals(person3Threads, person4Threads)

            val allThreads =
                listOf(
                        person1Threads,
                        person2Threads,
                        person3Threads,
                        person4Threads,
                        person5Threads,
                    )
                    .flatten()
            assertEquals(5, allThreads.size)
            allThreads.forEach {
                assertEquals(title, it.title)
                assertEquals(content, it.messages[0].content)
            }

            // when person 1 replies to thread
            val replyTime = sendTime.plusMinutes(5)
            replyToThread(
                person1,
                person1Threads.first().id,
                setOf(employee1Account, person2Account),
                "Hello",
                replyTime,
            )

            // then only the participants should get the message
            val employeeThreads = getEmployeeMessageThreads(employee1Account, employee1)
            assertEquals(
                listOf(Pair(employee1Account, content), Pair(person1Account, "Hello")),
                employeeThreads.flatMap { it.toSenderContentPairs() },
            )
            val person1ThreadsAfterReply = getRegularMessageThreads(person1)
            assertEquals(
                listOf(replyTime, null),
                person1ThreadsAfterReply.flatMap { thread ->
                    thread.messages
                        .sortedBy { message -> message.sentAt }
                        .map { message -> message.readAt }
                },
            )
            val person1ThreadsWithoutReadAt = person1ThreadsAfterReply.map { thread ->
                thread.copy(
                    messages = thread.messages.map { message -> message.copy(readAt = null) },
                )
            }
            assertEquals(
                employeeThreads.map { messageThread ->
                    CitizenMessageThread.Regular(
                        messageThread.id,
                        messageThread.urgent,
                        messageThread.children,
                        messageThread.type,
                        messageThread.title,
                        messageThread.sensitive,
                        messageThread.isCopy,
                        messageThread.applicationStatus,
                        messageThread.messages,
                    )
                },
                person1ThreadsWithoutReadAt,
            )
            assertEquals(
                listOf(Pair(employee1Account, content), Pair(person1Account, "Hello")),
                getRegularMessageThreads(person2).flatMap { it.toSenderContentPairs() },
            )

            assertEquals(person3Threads, getRegularMessageThreads(person3))
            assertEquals(person4Threads, getRegularMessageThreads(person4))
        }

        @Test
        fun `message to multiple children with different guardians creates separate threads per guardian group`() {
            val newChild1 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 1, 1),
                    ssn = "010118A9991",
                    firstName = "Child",
                    lastName = "One",
                )
            val newChild2 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 2, 1),
                    ssn = "010218A9992",
                    firstName = "Child",
                    lastName = "Two",
                )

            db.transaction { tx ->
                insertChild(tx, newChild1, groupId1)
                tx.insertGuardian(person1.id, newChild1.id)

                insertChild(tx, newChild2, groupId1)
                tx.insertGuardian(person2.id, newChild2.id)
            }

            val title = "Message to children with different guardians"
            val content = "This message should create separate threads"
            postNewThread(
                title = title,
                message = content,
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients =
                    listOf(
                        MessageRecipient.Child(newChild1.id),
                        MessageRecipient.Child(newChild2.id),
                    ),
                recipientNames = listOf(adult1.firstName, adult2.firstName),
                user = employee1,
            )

            db.read {
                assertEquals(
                    2,
                    it.createQuery {
                            sql(
                                "SELECT COUNT(DISTINCT id) FROM message_thread WHERE title = ${bind(title)}",
                            )
                        }
                        .exactlyOne<Int>(),
                )
            }

            val guardian1Threads = getRegularMessageThreads(person1)
            val guardian2Threads = getRegularMessageThreads(person2)

            assertEquals(1, guardian1Threads.size)
            assertEquals(1, guardian2Threads.size)
            assertNotEquals(guardian1Threads[0].id, guardian2Threads[0].id)

            assertEquals(title, guardian1Threads[0].title)
            assertEquals(content, guardian1Threads[0].messages[0].content)

            assertEquals(title, guardian2Threads[0].title)
            assertEquals(content, guardian2Threads[0].messages[0].content)
        }

        @Test
        fun `message to multiple children with overlapping guardians groups them correctly`() {
            val child1 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 3, 1),
                    ssn = "010318A9993",
                    firstName = "Child",
                    lastName = "Three",
                )
            val child2 =
                DevPerson(
                    dateOfBirth = LocalDate.of(2018, 4, 1),
                    ssn = "010418A9994",
                    firstName = "Child",
                    lastName = "Four",
                )

            db.transaction { tx ->
                insertChild(tx, child1, groupId1)
                tx.insertGuardian(person1.id, child1.id)
                tx.insertGuardian(person2.id, child1.id)

                insertChild(tx, child2, groupId1)
                tx.insertGuardian(person2.id, child2.id)
                tx.insertGuardian(person3.id, child2.id)
            }

            val title = "Message to children with overlapping guardians"
            val content = "This message tests guardian grouping"
            postNewThread(
                title = title,
                message = content,
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients =
                    listOf(MessageRecipient.Child(child1.id), MessageRecipient.Child(child2.id)),
                recipientNames = listOf(adult1.firstName, adult2.firstName, adult3.firstName),
                user = employee1,
            )

            db.read {
                assertEquals(
                    2,
                    it.createQuery {
                            sql(
                                "SELECT COUNT(DISTINCT id) FROM message_thread WHERE title = ${bind(title)}",
                            )
                        }
                        .exactlyOne<Int>(),
                )
            }

            val guardianAThreads = getRegularMessageThreads(person1)
            val guardianBThreads = getRegularMessageThreads(person2)
            val guardianCThreads = getRegularMessageThreads(person3)

            assertEquals(1, guardianAThreads.size)
            assertEquals(2, guardianBThreads.size)
            assertEquals(1, guardianCThreads.size)

            assertEquals(title, guardianAThreads[0].title)
            assertEquals(content, guardianAThreads[0].messages[0].content)

            assertEquals(title, guardianBThreads[0].title)
            assertEquals(content, guardianBThreads[0].messages[0].content)
            assertEquals(title, guardianBThreads[1].title)
            assertEquals(content, guardianBThreads[1].messages[0].content)
            assertNotEquals(guardianBThreads[0].id, guardianBThreads[1].id)

            assertEquals(title, guardianCThreads[0].title)
            assertEquals(content, guardianCThreads[0].messages[0].content)

            val guardianBThreadIds = setOf(guardianBThreads[0].id, guardianBThreads[1].id)
            assertTrue(guardianBThreadIds.contains(guardianAThreads[0].id))
            assertTrue(guardianBThreadIds.contains(guardianCThreads[0].id))
            assertNotEquals(guardianAThreads[0].id, guardianCThreads[0].id)
        }
    }

    @Nested
    inner class RecipientFiltering {

        @Test
        fun `recipient list can be filtered by yearsOfBirth`() {
            postNewThread(
                title = "Vappu",
                message = "Vappuna paistaa aurinko",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients =
                    listOf(
                        MessageRecipient.Child(child1.id),
                        MessageRecipient.Child(child3.id),
                        MessageRecipient.Child(child4.id),
                        MessageRecipient.Child(child6.id),
                        MessageRecipient.Child(child8.id),
                    ),
                filters = MessageController.PostMessageFilters(yearsOfBirth = listOf(2017)),
                user = messager.user,
                now = sendTime,
            )

            db.read {
                assertEquals(
                    2,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_recipients") }
                        .exactlyOne<Int>(),
                )
            }
        }

        @Test
        fun `recipient list can be filtered by shiftCare`() {
            postNewThread(
                title = "Vappu",
                message = "Vappuna paistaa aurinko",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients =
                    listOf(
                        MessageRecipient.Child(child1.id),
                        MessageRecipient.Child(child3.id),
                        MessageRecipient.Child(child4.id),
                        MessageRecipient.Child(child6.id),
                        MessageRecipient.Child(child8.id),
                    ),
                filters =
                    MessageController.PostMessageFilters(
                        shiftCare = true,
                        intermittentShiftCare = true,
                    ),
                user = messager.user,
                now = sendTime,
            )

            db.read {
                assertEquals(
                    3,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_recipients") }
                        .exactlyOne<Int>(),
                )
            }
        }

        @Test
        fun `recipient list can be filtered by familyDaycare`() {
            postNewThread(
                title = "Vappu",
                message = "Vappuna paistaa aurinko",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients =
                    listOf(
                        MessageRecipient.Child(child1.id),
                        MessageRecipient.Child(child3.id),
                        MessageRecipient.Child(child4.id),
                        MessageRecipient.Child(child6.id),
                        MessageRecipient.Child(child8.id),
                    ),
                filters = MessageController.PostMessageFilters(familyDaycare = true),
                user = messager.user,
                now = sendTime,
            )

            db.read {
                assertEquals(
                    2,
                    it.createQuery { sql("SELECT COUNT(id) FROM message_recipients") }
                        .exactlyOne<Int>(),
                )
            }
        }

        @Test
        fun `preflight check takes into account recipient filtering`() {
            val response =
                postNewThreadPreflightCheck(
                    user = messager.user,
                    sender = municipalAccount,
                    recipients =
                        listOf(
                            MessageRecipient.Child(child1.id),
                            MessageRecipient.Child(child3.id),
                        ),
                    filters = MessageController.PostMessageFilters(yearsOfBirth = listOf(2018)),
                )
            assertEquals(PostMessagePreflightResponse(numberOfRecipientAccounts = 2), response)
        }

        @Test
        fun `create messages preflight check returns recipient count`() {
            val response =
                postNewThreadPreflightCheck(
                    user = employee1,
                    sender = employee1Account,
                    recipients =
                        listOf(
                            MessageRecipient.Child(child1.id),
                            MessageRecipient.Child(child3.id),
                        ),
                )
            assertEquals(PostMessagePreflightResponse(numberOfRecipientAccounts = 3), response)
        }

        @Test
        fun `getMessageCopiesByAccount filters recipient names by group names`() {
            // Test with STAFF employee assigned to group1 but not group2
            val staffEmployee = DevEmployee(firstName = "Staff", lastName = "Member")
            val staffUser = db.transaction { tx ->
                tx.insert(staffEmployee)
                tx.insertDaycareAclRow(daycare.id, staffEmployee.id, UserRole.STAFF)
                tx.syncDaycareGroupAcl(
                    daycare.id,
                    staffEmployee.id,
                    listOf(groupId1),
                    readTime.minusMonths(1),
                )
                staffEmployee.user
            }

            val allRecipientNames =
                listOf(
                    "Testiläiset", // Group 1 name
                    "Group 2", // Group 2 name
                )

            // Send bulletin to both groups
            postNewThread(
                title = "Bulletin to Both Groups",
                message = "This bulletin is sent to both groups",
                messageType = MessageType.BULLETIN,
                sender = employee1Account,
                recipients =
                    listOf(MessageRecipient.Group(groupId1), MessageRecipient.Group(groupId2)),
                recipientNames = allRecipientNames,
                user = employee1,
                now = sendTime,
            )

            val staffCopies = getMessageCopies(staffUser, group1Account, readTime)

            assertEquals(1, staffCopies.size)
            val staffCopy = staffCopies.first()

            // Staff should only see group1 name in recipientNames
            assertEquals(listOf("Testiläiset"), staffCopy.recipientNames)
        }

        @Test
        fun `getMessageCopiesByAccount prefers unit name over group names in recipient names`() {
            // Test with STAFF employee assigned to group1
            val staffEmployee = DevEmployee(firstName = "Staff", lastName = "Member")
            val staffUser = db.transaction { tx ->
                tx.insert(staffEmployee)
                tx.insertDaycareAclRow(daycare.id, staffEmployee.id, UserRole.STAFF)
                tx.syncDaycareGroupAcl(
                    daycare.id,
                    staffEmployee.id,
                    listOf(groupId1),
                    readTime.minusMonths(1),
                )
                staffEmployee.user
            }

            // Send bulletin to unit
            postNewThread(
                title = "Bulletin to whole unit",
                message = "This bulletin is sent to whole unit",
                messageType = MessageType.BULLETIN,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Unit(daycare.id)),
                recipientNames = listOf(daycare.name),
                user = employee1,
                now = sendTime,
            )

            val staffCopies = getMessageCopies(staffUser, group1Account, readTime)

            assertEquals(1, staffCopies.size)
            val staffCopy = staffCopies.first()

            // Staff should only see unit name in recipientNames
            assertEquals(listOf(daycare.name), staffCopy.recipientNames)
        }

        @Test
        fun `getMessageCopiesByAccount prefers area name over other names in recipient names`() {
            // Test with STAFF employee assigned to group1
            val staffEmployee = DevEmployee(firstName = "Staff", lastName = "Member")
            val staffUser = db.transaction { tx ->
                tx.insert(staffEmployee)
                tx.insertDaycareAclRow(daycare.id, staffEmployee.id, UserRole.STAFF)
                tx.syncDaycareGroupAcl(
                    daycare.id,
                    staffEmployee.id,
                    listOf(groupId1),
                    readTime.minusMonths(1),
                )
                staffEmployee.user
            }

            // Send bulletin to area
            postNewThread(
                title = "Bulletin to whole area",
                message = "This bulletin is sent to whole area",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients = listOf(MessageRecipient.Area(area.id)),
                recipientNames = listOf(area.name),
                user = messager.user,
                now = sendTime,
            )

            val staffCopies = getMessageCopies(staffUser, group1Account, readTime)

            assertEquals(1, staffCopies.size)
            val staffCopy = staffCopies.first()

            // Staff should only see area name in recipientNames
            assertEquals(listOf(area.name), staffCopy.recipientNames)
        }

        @ParameterizedTest(name = "replyDaysAgo={0}, userRole={1}")
        @MethodSource("evaka.core.messaging.MessageIntegrationTest#groupAccountAccessParams")
        fun `group account inbox visibility respects group assignment date`(
            replyDaysAgo: Int,
            userRole: UserRole,
            isVisible: Boolean,
        ) {
            val newEmployee = prepareGroupAccountAccessTest(userRole, clock.now())
            postNewThread(
                person2,
                "title",
                "content",
                listOf(group1Account, employee1Account),
                listOf(child2.id),
                now = clock.now().minusWeeks(3),
            )
            val thread2 = getRegularMessageThreads(person2).first()
            replyToThread(
                employee1,
                employee1Account,
                thread2.id,
                setOf(person2Account, group1Account),
                "reply",
                now = clock.now().minusDays(replyDaysAgo.toLong()),
            )

            val newEmployeeThreads =
                getEmployeeMessageThreads(group1Account, newEmployee, now = clock.now())
            assertEquals(if (isVisible) 1 else 0, newEmployeeThreads.size)
        }

        @ParameterizedTest(name = "sentDaysAgo={0}, userRole={1}")
        @MethodSource("evaka.core.messaging.MessageIntegrationTest#groupAccountAccessParams")
        fun `sent message visibility respects group assignment date`(
            sentDaysAgo: Int,
            userRole: UserRole,
            isVisible: Boolean,
        ) {
            val newEmployee = prepareGroupAccountAccessTest(userRole, clock.now())
            postNewThread(
                "title",
                "content",
                MessageType.MESSAGE,
                group1Account,
                listOf(MessageRecipient.Child(child2.id)),
                user = employee1,
                now = clock.now().minusDays(sentDaysAgo.toLong()),
            )

            val sentMessages = getSentMessages(group1Account, newEmployee)
            assertEquals(if (isVisible) 1 else 0, sentMessages.size)
        }

        @ParameterizedTest(name = "updatedDaysAgo={0}, userRole={1}")
        @MethodSource("evaka.core.messaging.MessageIntegrationTest#groupAccountAccessParams")
        fun `draft message visibility respects group assignment date`(
            updatedDaysAgo: Int,
            userRole: UserRole,
            isVisible: Boolean,
        ) {
            val newEmployee = prepareGroupAccountAccessTest(userRole, clock.now())

            createDraft(
                employee1,
                group1Account,
                "title",
                "content",
                setOf(DraftRecipient(person2Account, false)),
                emptyList(),
                clock.now().minusDays(updatedDaysAgo.toLong()),
            )

            val drafts = getDrafts(newEmployee, group1Account, clock.now())
            assertEquals(if (isVisible) 1 else 0, drafts.size)
        }

        @ParameterizedTest(name = "copyDaysAgo={0}, userRole={1}")
        @MethodSource("evaka.core.messaging.MessageIntegrationTest#groupAccountAccessParams")
        fun `message copy visibility respects group assignment date`(
            copyDaysAgo: Int,
            userRole: UserRole,
            isVisible: Boolean,
        ) {
            val newEmployee = prepareGroupAccountAccessTest(userRole, clock.now())

            postNewThread(
                "title",
                "content",
                MessageType.BULLETIN,
                employee1Account,
                listOf(MessageRecipient.Child(child2.id), MessageRecipient.Group(groupId1)),
                user = employee1,
                now = clock.now().minusDays(copyDaysAgo.toLong()),
            )

            val copiedThreads = getMessageCopies(newEmployee, group1Account, clock.now())
            assertEquals(if (isVisible) 1 else 0, copiedThreads.size)
        }

        @ParameterizedTest(name = "messagesDaysAgo={0}, userRole={1}")
        @MethodSource("evaka.core.messaging.MessageIntegrationTest#groupAccountAccessParams")
        fun `archived message visibility respects group assignment date`(
            messagesDaysAgo: Int,
            userRole: UserRole,
            isVisible: Boolean,
        ) {
            val newEmployee = prepareGroupAccountAccessTest(userRole, clock.now())
            val threadId =
                postNewThread(
                    person2,
                    "title",
                    "content",
                    listOf(group1Account, employee1Account),
                    listOf(child2.id),
                    now = clock.now().minusDays(messagesDaysAgo.toLong()),
                )

            archiveThread(employee1, group1Account, threadId, now = clock.now().minusDays(1))

            val archivedThreads =
                getEmployeeArchivedThreads(group1Account, newEmployee, now = clock.now())
            assertEquals(if (isVisible) 1 else 0, archivedThreads.size)
        }
    }

    @Nested
    inner class StatusAndAccess {

        @Test
        fun `messages can be marked read`() {
            // when a message thread is created
            postNewThread(
                title = "t1",
                message = "m1",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
            )

            // then
            val person1UnreadMessages = getUnreadReceivedMessages(person1Account, person1)
            assertEquals(1, person1UnreadMessages.size)
            assertEquals(1, getUnreadReceivedMessages(person2Account, person2).size)
            assertEquals(0, getUnreadReceivedMessages(employee1Account, employee1).size)

            // when a person replies to the thread
            replyToThread(
                person1,
                person1UnreadMessages.first().threadId,
                setOf(employee1Account, person2Account),
                "reply",
            )

            // then
            assertEquals(1, getUnreadReceivedMessages(employee1Account, employee1).size)
            assertEquals(0, getUnreadReceivedMessages(person1Account, person1).size)
            assertEquals(2, getUnreadReceivedMessages(person2Account, person2).size)

            // when a thread is marked read
            markThreadRead(person2, getRegularMessageThreads(person2).first().id)

            // then the thread is marked read
            assertEquals(1, getUnreadReceivedMessages(employee1Account, employee1).size)
            assertEquals(0, getUnreadReceivedMessages(person1Account, person1).size)
            assertEquals(0, getUnreadReceivedMessages(person2Account, person2).size)
        }

        @Test
        fun `unread message counts and marking messages read`() {
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
            )
            assertEquals(0, unreadMessagesCount(employee1Account, employee1))
            assertEquals(1, unreadMessagesCount(person1))
            assertEquals(1, unreadMessagesCount(person2))

            // citizen reads the message
            markThreadRead(person1, getRegularMessageThreads(person1).first().id)
            assertEquals(0, unreadMessagesCount(employee1Account, employee1))
            assertEquals(0, unreadMessagesCount(person1))
            assertEquals(1, unreadMessagesCount(person2))

            // thread is replied
            replyToThread(
                user = person1,
                threadId = getRegularMessageThreads(person1).first().id,
                recipientAccountIds = setOf(person2Account, employee1Account),
                content = "Juhannus on jo ohi",
            )
            assertEquals(1, unreadMessagesCount(employee1Account, employee1))
            assertEquals(0, unreadMessagesCount(person1))
            assertEquals(2, unreadMessagesCount(person2))
        }

        @Test
        fun `last message in a group thread can be marked as unread by an employee`() {
            val messageThreadId =
                postNewThread(
                    user = person1,
                    title = "t1",
                    message = "m1",
                    recipients = listOf(group1Account),
                    children = listOf(child1.id),
                )

            val unreadMessagesBefore = getUnreadReceivedMessages(group1Account, employee1)
            assertEquals(1, unreadMessagesBefore.size)

            markThreadRead(employee1, group1Account, messageThreadId, clock.now())
            assertEquals(0, getUnreadReceivedMessages(group1Account, employee1).size)

            markLastMessageInThreadUnread(employee1, group1Account, messageThreadId, clock.now())
            assertEquals(1, getUnreadReceivedMessages(group1Account, employee1).size)
        }

        @Test
        fun `citizen can mark last message unread`() {
            postNewThread(
                title = "t2",
                message = "m2",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
            )
            val person1UnreadMessages = getUnreadReceivedMessages(person1Account, person1)
            assertEquals(1, person1UnreadMessages.size)

            markThreadRead(person1, getRegularMessageThreads(person1).first().id)
            assertEquals(0, getUnreadReceivedMessages(person1Account, person1).size)

            markLastMessageUnread(person1, person1UnreadMessages.first().threadId, clock.now())
            assertEquals(1, getUnreadReceivedMessages(person1Account, person1).size)
        }

        @Test
        fun `unread message count excludes messages beyond employee access limit`() {
            val aclCreationDate = placementStart
            val area = DevCareArea(name = "Unread Test Area", shortName = "unread_area")
            val unit =
                DevDaycare(areaId = area.id, enabledPilotFeatures = setOf(PilotFeature.MESSAGING))
            val group =
                DevDaycareGroup(daycareId = unit.id, startDate = placementStart.minusYears(1))
            val employee = DevEmployee()
            val employeeUser =
                AuthenticatedUser.Employee(id = employee.id, roles = setOf(UserRole.STAFF))
            val admin = DevEmployee(roles = setOf(UserRole.ADMIN))
            val adminUser = AuthenticatedUser.Employee(id = admin.id, roles = setOf(UserRole.ADMIN))
            val daycareGroupAcl =
                DevDaycareGroupAcl(
                    groupId = group.id,
                    employeeId = employee.id,
                    created = HelsinkiDateTime.of(aclCreationDate, LocalTime.of(12, 0)),
                )
            val adult = DevPerson()
            val adultUser = AuthenticatedUser.Citizen(adult.id, CitizenAuthLevel.STRONG)
            val child = DevPerson()
            db.transaction { tx ->
                tx.insert(area)
                tx.insert(unit)
                tx.insert(group)
                tx.insert(employee)
                tx.insert(admin)
                tx.insert(daycareGroupAcl)
                tx.insert(adult, DevPersonType.ADULT)
                tx.insert(child, DevPersonType.CHILD)
                tx.insert(DevGuardian(adult.id, child.id))
                val placementId =
                    tx.insert(
                        DevPlacement(
                            childId = child.id,
                            unitId = unit.id,
                            startDate = placementStart.minusMonths(5),
                            endDate = placementEnd,
                        ),
                    )
                tx.insert(
                    DevDaycareGroupPlacement(
                        daycarePlacementId = placementId,
                        daycareGroupId = group.id,
                        startDate = placementStart.minusMonths(5),
                        endDate = placementEnd,
                    ),
                )
            }

            val groupAccount = db.transaction { tx ->
                tx.createDaycareGroupMessageAccount(group.id)
            }

            // Message thread beyond employee access limit (1 week before daycare group acl
            // creation)
            postNewThread(
                adultUser,
                "Juhannus",
                "Juhannus tulee pian",
                listOf(groupAccount),
                listOf(child.id),
                now = HelsinkiDateTime.of(aclCreationDate.minusDays(8), LocalTime.of(12, 11)),
            )

            // Bulletin thread beyond employee access limit
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients = listOf(MessageRecipient.Area(area.id)),
                user = adminUser,
                now = HelsinkiDateTime.of(aclCreationDate.minusDays(8), LocalTime.of(12, 11)),
            )

            // Bulletin thread within employee access limit
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients = listOf(MessageRecipient.Area(area.id)),
                user = adminUser,
                now = HelsinkiDateTime.of(aclCreationDate.minusDays(7), LocalTime.of(12, 11)),
            )
            assertEquals(EmployeeUnreadCounts(0, 1, 0), allUnreadMessagesCount(employeeUser))

            // Citizen replies to the message thread which makes both of its messages visible to the
            // employee since the newest message is in the employee's access limit
            replyToThread(
                user = adultUser,
                threadId =
                    getRegularMessageThreads(adultUser)
                        .first { it.messageType == MessageType.MESSAGE }
                        .id,
                recipientAccountIds = setOf(groupAccount),
                content = "Kiitos tiedosta",
            )

            assertEquals(EmployeeUnreadCounts(2, 1, 0), allUnreadMessagesCount(employeeUser))
        }

        @Test
        fun `message sent by employee should not be visible to citizen before the asyncjob has been executed`() {
            disableAsyncJobRunning {
                postNewThread(
                    title = "Juhannus",
                    message = "Juhannus tulee pian",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                    now = sendTime,
                )
            }

            // Message is still not visible to citizen if the async job hasn't run
            assertEquals(0, unreadMessagesCount(person1, now = readTime))
            assertTrue(getUnreadReceivedMessages(person1Account, person1, now = readTime).isEmpty())

            // Messages are visible to citizen after the async job has run
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(readTime))
            assertEquals(1, unreadMessagesCount(person1, now = readTime))
            val personUnreadMessages =
                getUnreadReceivedMessages(person1Account, person1, now = readTime)
            assertEquals(1, personUnreadMessages.size)

            // Citizen replies
            replyToThread(
                threadId = personUnreadMessages.first().threadId,
                content = "Ihanko totta?",
                recipientAccountIds = setOf(employee1Account),
                user = person1,
                now = readTime,
            )

            // Employee replies
            val sendReplyTime = readTime.plusMinutes(5)
            disableAsyncJobRunning {
                replyToThread(
                    threadId =
                        getUnreadReceivedMessages(employee1Account, employee1, now = sendReplyTime)
                            .first()
                            .threadId,
                    content = "Ei sittenkään, väärä hälytys",
                    recipientAccountIds = setOf(person1Account),
                    sender = employee1Account,
                    user = employee1,
                    now = sendReplyTime,
                )
            }

            // Reply is still not visible to citizen if the async job hasn't run
            val readReplyTime = sendReplyTime.plusSeconds(30)
            assertEquals(0, unreadMessagesCount(person1, now = readReplyTime))
            assertEquals(
                0,
                getUnreadReceivedMessages(person1Account, person1, now = readReplyTime).size,
            )

            // Reply is visible to citizen after the async job has run
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(readReplyTime))
            assertEquals(1, unreadMessagesCount(person1, now = readReplyTime))
            assertEquals(
                1,
                getUnreadReceivedMessages(person1Account, person1, now = readReplyTime).size,
            )
        }

        @Test
        fun `employee with access to two groups cannot send messages as group1 to group2`() {
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = group1Account,
                recipients = listOf(MessageRecipient.Group(groupId2)),
                user = employee1,
            )
            assertEquals(0, getRegularMessageThreads(person4).size)

            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = group2Account,
                recipients = listOf(MessageRecipient.Group(groupId2)),
                user = employee1,
            )
            assertEquals(1, getRegularMessageThreads(person4).size)
        }

        @Test
        fun `employee with access to two groups cannot send messages as group1 to child in group2`() {
            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = group1Account,
                recipients = listOf(MessageRecipient.Child(child4.id)),
                user = employee1,
            )
            assertEquals(0, getRegularMessageThreads(person4).size)

            postNewThread(
                title = "Juhannus",
                message = "Juhannus tulee pian",
                messageType = MessageType.MESSAGE,
                sender = group2Account,
                recipients = listOf(MessageRecipient.Child(child4.id)),
                user = employee1,
            )
            assertEquals(1, getRegularMessageThreads(person4).size)
        }

        @Test
        fun `guardian can send a message only to group and other guardian, not group staff`() {
            fun getRecipients() =
                getCitizenRecipients(person1).messageAccounts.map { it.account.id }.toSet()

            assertEquals(setOf(group1Account, person2Account, employee1Account), getRecipients())

            // When a supervisor works as staff, her account is deactivated
            db.transaction { it.deactivateEmployeeMessageAccount(employee1.id) }
            assertEquals(setOf(group1Account, person2Account), getRecipients())
        }
    }

    @Nested
    inner class Finance {

        @Test
        fun `finance can send a message only to a single adult at a time`() {
            postNewThread(
                title = "title",
                message = "content",
                messageType = MessageType.MESSAGE,
                sender = financeAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = financeAdmin.user,
            )

            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = financeAccount,
                    recipients =
                        listOf(
                            MessageRecipient.Citizen(adult1.id),
                            MessageRecipient.Citizen(adult2.id),
                        ),
                    user = financeAdmin.user,
                )
            }

            assertEquals(1, getSentMessages(financeAccount, financeAdmin.user).size)
        }

        @Test
        fun `citizen can reply to message from finance when they have an unhandled income statement`() {
            db.transaction { tx ->
                tx.insert(
                    DevIncomeStatement(
                        personId = adult1.id,
                        data =
                            IncomeStatementBody.HighestFee(
                                startDate = placementStart,
                                endDate = null,
                            ),
                        status = IncomeStatementStatus.SENT,
                    ),
                )
            }
            postNewThread(
                title = "Vastaa heti",
                message = "Viestin sisältö",
                messageType = MessageType.MESSAGE,
                sender = financeAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = financeAdmin.user,
            )
            val thread = getRegularMessageThreads(person1)[0]
            replyToThread(
                threadId = thread.id,
                content = "Vastaus",
                recipientAccountIds = setOf(financeAccount),
                user = person1,
                now = clock.now(),
            )
            assertEquals(1, unreadMessagesCount(financeAccount, financeAdmin.user))
        }

        @Test
        fun `citizen cannot reply to finance thread when income statement is handled`() {
            db.transaction { tx ->
                tx.insert(
                    DevIncomeStatement(
                        personId = adult1.id,
                        data =
                            IncomeStatementBody.HighestFee(
                                startDate = placementStart,
                                endDate = null,
                            ),
                        status = IncomeStatementStatus.HANDLED,
                        handlerId = financeAdmin.id,
                        handledAt = HelsinkiDateTime.of(placementStart, LocalTime.of(10, 0)),
                    ),
                )
            }
            postNewThread(
                title = "Tuloselvitys",
                message = "Toimita tuloselvitys",
                messageType = MessageType.MESSAGE,
                sender = financeAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = financeAdmin.user,
            )
            val thread = getRegularMessageThreads(person1)[0]
            assertThrows<Forbidden> {
                replyToThread(
                    threadId = thread.id,
                    content = "Vastaus",
                    recipientAccountIds = setOf(financeAccount),
                    user = person1,
                    now = clock.now(),
                )
            }
        }

        @Test
        fun `finance account is not in recipients when citizen has no unhandled income statements`() {
            val recipients = getCitizenRecipients(person1)
            val financeReplyAccess =
                recipients.childrenToMessageAccounts.find { it.childId == null }
            assertNotNull(financeReplyAccess)
            assertTrue(financeReplyAccess.reply.isEmpty())
        }

        @Test
        fun `finance account is in recipients when citizen has an unhandled income statement`() {
            db.transaction { tx ->
                tx.insert(
                    DevIncomeStatement(
                        personId = adult1.id,
                        data =
                            IncomeStatementBody.HighestFee(
                                startDate = placementStart,
                                endDate = null,
                            ),
                        status = IncomeStatementStatus.SENT,
                    ),
                )
            }
            val recipients = getCitizenRecipients(person1)
            val financeReplyAccess =
                recipients.childrenToMessageAccounts.find { it.childId == null }
            assertNotNull(financeReplyAccess)
            assertTrue(financeReplyAccess.reply.contains(financeAccount))
        }

        @Test
        fun `finance cannot send messages to children`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = financeAccount,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = financeAdmin.user,
                )
            }
        }

        @Test
        fun `finance cannot send messages to areas`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = financeAccount,
                    recipients = listOf(MessageRecipient.Area(area.id)),
                    user = financeAdmin.user,
                )
            }
        }

        @Test
        fun `finance cannot send messages to units`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = financeAccount,
                    recipients = listOf(MessageRecipient.Unit(daycare.id)),
                    user = financeAdmin.user,
                )
            }
        }

        @Test
        fun `finance cannot send messages to groups`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "title",
                    message = "content",
                    messageType = MessageType.MESSAGE,
                    sender = financeAccount,
                    recipients = listOf(MessageRecipient.Group(groupId1)),
                    user = financeAdmin.user,
                )
            }
        }

        @Test
        fun `finance can move a thread to a folder`() {
            val folder1 = DevMessageThreadFolder(owner = financeAccount, name = "Eteläinen")
            val folder2 = DevMessageThreadFolder(owner = financeAccount, name = "Pohjoinen")
            val folderOther =
                DevMessageThreadFolder(owner = municipalAccount, name = "Toisen käyttäjän kansio")
            db.transaction { tx ->
                tx.insert(folder1)
                tx.insert(folder2)
                tx.insert(folderOther)
            }

            assertEquals(
                setOf(
                    MessageController.MessageThreadFolder(
                        id = folder1.id,
                        ownerId = folder1.owner,
                        name = folder1.name,
                    ),
                    MessageController.MessageThreadFolder(
                        id = folder2.id,
                        ownerId = folder2.owner,
                        name = folder2.name,
                    ),
                ),
                getFolders(financeAdmin.user).toSet(),
            )

            db.transaction { tx ->
                tx.insert(
                    DevIncomeStatement(
                        personId = adult1.id,
                        data =
                            IncomeStatementBody.HighestFee(
                                startDate = placementStart,
                                endDate = null,
                            ),
                        status = IncomeStatementStatus.SENT,
                    ),
                )
            }

            postNewThread(
                title = "Vastaa heti",
                message = "Tähän viestiin pitäisi pystyä vastaamaan",
                messageType = MessageType.MESSAGE,
                sender = financeAccount,
                recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                user = financeAdmin.user,
                initialFolder = folder1.id,
            )

            assertEquals(
                1,
                getMessagesInFolder(financeAccount, folder1.id, financeAdmin.user).data.size,
            )
            val threadId =
                getMessagesInFolder(financeAccount, folder1.id, financeAdmin.user).data.first().id
            assertEquals(
                0,
                getMessagesInFolder(financeAccount, folder2.id, financeAdmin.user).data.size,
            )

            val thread = getRegularMessageThreads(person1)[0]
            replyToThread(
                threadId = thread.id,
                content = "Vastaus",
                recipientAccountIds = setOf(financeAccount),
                user = person1,
                now = clock.now(),
            )

            assertEquals(
                UnreadCountByAccount(
                    accountId = financeAccount,
                    unreadCount = 0,
                    unreadCopyCount = 0,
                    unreadCountByFolder = mapOf(folder1.id to 1),
                ),
                unreadMessagesCounts(financeAccount, financeAdmin.user),
            )
            assertEquals(
                1,
                getMessagesInFolder(financeAccount, folder1.id, financeAdmin.user).data.size,
            )
            assertEquals(
                2,
                getMessagesInFolder(financeAccount, folder1.id, financeAdmin.user)
                    .data
                    .first()
                    .messages
                    .size,
            )

            moveThreadToFolder(financeAccount, threadId, folder2.id, financeAdmin.user)

            assertEquals(
                UnreadCountByAccount(
                    accountId = financeAccount,
                    unreadCount = 0,
                    unreadCopyCount = 0,
                    unreadCountByFolder = mapOf(folder2.id to 1),
                ),
                unreadMessagesCounts(financeAccount, financeAdmin.user),
            )
            assertEquals(
                0,
                getMessagesInFolder(financeAccount, folder1.id, financeAdmin.user).data.size,
            )
            assertEquals(
                1,
                getMessagesInFolder(financeAccount, folder2.id, financeAdmin.user).data.size,
            )

            assertThrows<NotFound> {
                moveThreadToFolder(financeAccount, threadId, folderOther.id, financeAdmin.user)
            }
        }
    }

    @Nested
    inner class Bulletins {

        @Test
        fun `bulletins cannot be related to an application`() {
            val exception =
                assertThrows<BadRequest> {
                    postNewThread(
                        title = "title",
                        message = "content",
                        messageType = MessageType.BULLETIN,
                        sender = serviceWorkerAccount,
                        recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                        user = serviceWorker.user,
                        relatedApplicationId = ApplicationId(UUID.randomUUID()),
                    )
                }
            assertEquals("Bulletins cannot be related to an application", exception.message)
        }

        @Test
        fun `a bulletin cannot be replied to by the recipients`() {
            // when a bulletin thread is created
            postNewThread(
                title = "Tiedote",
                message = "Juhannus tulee pian",
                messageType = MessageType.BULLETIN,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
            )

            // then the recipient can see it
            val thread = getRegularMessageThreads(person1).first()
            assertEquals("Tiedote", thread.title)
            assertEquals(MessageType.BULLETIN, thread.messageType)
            assertEquals(
                listOf(Pair(employee1Account, "Juhannus tulee pian")),
                thread.toSenderContentPairs(),
            )

            // when the recipient tries to reply to the bulletin, it is denied
            assertThrows<Forbidden> {
                replyToThread(
                    user = person1,
                    threadId = thread.id,
                    recipientAccountIds = setOf(thread.messages.first().sender.id),
                    content = "Kiitos tiedosta",
                )
            }

            // when the author himself replies to the bulletin, it succeeds
            replyToThread(
                sender = employee1Account,
                user = employee1,
                threadId = thread.id,
                recipientAccountIds = setOf(person1Account),
                content = "Nauttikaa siitä",
                now = sendTime.plusMinutes(5),
            )

            // then the recipient can see it
            assertEquals(
                listOf(
                    Pair(employee1Account, "Juhannus tulee pian"),
                    Pair(employee1Account, "Nauttikaa siitä"),
                ),
                getRegularMessageThreads(person1).first().toSenderContentPairs(),
            )
        }

        @Test
        fun `bulletin copy is created for others supervisors, veos and groups`() {
            // given
            val child = DevPerson()
            val secondSupervisor = DevEmployee()
            var secondSupervisorAccount: MessageAccountId? = null
            val veo = DevEmployee()
            var veoAccount: MessageAccountId? = null
            db.transaction { tx ->
                insertChild(tx, child, groupId1)
                tx.insert(
                    secondSupervisor,
                    unitRoles = mapOf(daycare.id to UserRole.UNIT_SUPERVISOR),
                )
                secondSupervisorAccount = tx.upsertEmployeeMessageAccount(secondSupervisor.id)
                tx.insert(veo, unitRoles = mapOf(daycare.id to UserRole.SPECIAL_EDUCATION_TEACHER))
                veoAccount = tx.upsertEmployeeMessageAccount(veo.id)
            }

            // when
            postNewThread(
                "title",
                "content",
                MessageType.BULLETIN,
                employee1Account,
                listOf(MessageRecipient.Group(groupId1)),
                user = employee1,
                now = sendTime,
            )

            // then

            // no copy for the sender
            assertEquals(0, getMessageCopies(employee1, employee1Account, readTime).size)

            // copy for the second supervisor
            assertEquals(
                1,
                getMessageCopies(secondSupervisor.user, secondSupervisorAccount!!, readTime).size,
            )

            // no copy for supervisor of another unit
            assertEquals(0, getMessageCopies(employee2, employee2Account, readTime).size)

            // copy for veo
            assertEquals(1, getMessageCopies(veo.user, veoAccount!!, readTime).size)

            // copy for group
            assertEquals(1, getMessageCopies(employee1, group1Account, readTime).size)

            // no copy for the other group
            assertEquals(0, getMessageCopies(employee1, group2Account, readTime).size)

            // no copy for service worker
            assertEquals(
                0,
                getMessageCopies(serviceWorker.user, serviceWorkerAccount, readTime).size,
            )
        }

        @Test
        fun `bulletin copy is not created for groups that have not opened yet, are closed, or are in a unit that has not opened yet`() {
            val notOpenedGroup =
                DevDaycareGroup(
                    daycareId = daycare.id,
                    startDate = sendTime.toLocalDate().plusDays(1),
                    name = "Not opened yet",
                )
            val closedGroup =
                DevDaycareGroup(
                    daycareId = daycare.id,
                    endDate = sendTime.toLocalDate().minusDays(1),
                    name = "Closed",
                )
            val notOpenedUnit =
                DevDaycare(
                    areaId = area.id,
                    name = "Unit not opened yet",
                    openingDate = sendTime.toLocalDate().plusDays(1),
                    enabledPilotFeatures = setOf(PilotFeature.MESSAGING),
                )
            // an open group, but in a unit that has not opened yet
            val notOpenedUnitGroup =
                DevDaycareGroup(
                    daycareId = notOpenedUnit.id,
                    startDate = sendTime.toLocalDate().minusYears(1),
                    name = "Open group in unopened unit",
                )
            val (notOpenedGroupAccount, closedGroupAccount, notOpenedUnitGroupAccount) =
                db.transaction { tx ->
                    tx.insert(notOpenedGroup)
                    tx.insert(closedGroup)
                    tx.insert(notOpenedUnit)
                    tx.insert(notOpenedUnitGroup)
                    tx.insertDaycareAclRow(notOpenedUnit.id, employee1.id, UserRole.UNIT_SUPERVISOR)
                    Triple(
                        tx.createDaycareGroupMessageAccount(notOpenedGroup.id),
                        tx.createDaycareGroupMessageAccount(closedGroup.id),
                        tx.createDaycareGroupMessageAccount(notOpenedUnitGroup.id),
                    )
                }

            postNewThread(
                "title",
                "content",
                MessageType.BULLETIN,
                employee1Account,
                listOf(MessageRecipient.Unit(daycare.id), MessageRecipient.Unit(notOpenedUnit.id)),
                user = employee1,
                now = sendTime,
            )

            // then an open group in an opened unit gets a copy
            assertEquals(1, getMessageCopies(employee1, group1Account, readTime).size)

            // but the not-yet-opened group, the closed group, and the open group in a
            // not-yet-opened unit do not
            assertEquals(0, getMessageCopies(employee1, notOpenedGroupAccount, readTime).size)
            assertEquals(0, getMessageCopies(employee1, closedGroupAccount, readTime).size)
            assertEquals(0, getMessageCopies(employee1, notOpenedUnitGroupAccount, readTime).size)
        }

        @Test
        fun `message copy is not created for non-bulletins`() {
            // given
            db.transaction { tx -> insertChild(tx, DevPerson(), groupId1) }

            // when
            postNewThread(
                "title",
                "content",
                MessageType.MESSAGE,
                employee1Account,
                listOf(MessageRecipient.Group(groupId1)),
                user = employee1,
                now = sendTime,
            )

            // then
            assertEquals(0, getMessageCopies(employee1, group1Account, readTime).size)
        }

        @Test
        fun `municipal bulletin can be sent to 100 recipients and all can see it`() {
            val guardianAccounts = mutableListOf<MessageAccountId>()

            db.transaction { tx ->
                repeat(100) { i ->
                    val child = DevPerson()
                    val guardian = DevPerson(firstName = "Guardian$i", lastName = "Test")
                    tx.insert(guardian, DevPersonType.ADULT)
                    val guardianAccount = tx.getCitizenMessageAccount(guardian.id)
                    guardianAccounts.add(guardianAccount)

                    insertChild(tx, child, groupId1)
                    tx.insertGuardian(guardian.id, child.id)
                }
            }

            postNewThread(
                title = "Municipal Bulletin",
                message = "Important announcement to 100 families",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients = listOf(MessageRecipient.Area(area.id)),
                user = messager.user,
                now = sendTime,
            )

            guardianAccounts.forEach { guardianAccount ->
                val threads = db.read {
                    it.getThreads(
                        accountId = guardianAccount,
                        folderId = null,
                        pageSize = 20,
                        page = 1,
                        municipalAccountName = "Municipal Account",
                        serviceWorkerAccountName = "Service Worker",
                        financeAccountName = "Finance",
                        deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                        deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                    )
                }
                assertEquals(1, threads.data.size)
                val thread = threads.data.first()
                assertEquals("Municipal Bulletin", thread.title)
                assertEquals(MessageType.BULLETIN, thread.type)
                assertEquals(1, thread.messages.size)
                assertEquals(
                    "Important announcement to 100 families",
                    thread.messages.first().content,
                )
            }

            val sentMessages = db.read {
                it.getMessagesSentByAccount(
                    accountId = municipalAccount,
                    pageSize = 20,
                    page = 1,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            assertEquals(1, sentMessages.data.size)
            assertEquals("Municipal Bulletin", sentMessages.data.first().threadTitle)
            assertEquals(MessageType.BULLETIN, sentMessages.data.first().type)
        }
    }

    @Nested
    inner class RecipientGrouping {

        @Test
        fun `municipal bulletin hides recipients from other recipients`() {
            postNewThread(
                title = "Municipal Bulletin",
                message = "Important announcement",
                messageType = MessageType.BULLETIN,
                sender = municipalAccount,
                recipients = listOf(MessageRecipient.Group(groupId1)),
                user = messager.user,
                now = sendTime,
            )

            val threads = getRegularMessageThreads(person1)
            assertEquals(1, threads.size)
            val message = threads.first().messages.first()
            assertTrue(message.recipients.isEmpty())
        }

        @Test
        fun `non-municipal message shows only co-guardians as recipients`() {
            // Setup: child1 has guardians person1 and person2
            //        child3 has guardians person2 and person3
            // Send message to both children
            postNewThread(
                title = "Group Message",
                message = "Message from group",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients =
                    listOf(MessageRecipient.Child(child1.id), MessageRecipient.Child(child3.id)),
                user = employee1,
                now = sendTime,
            )

            // person1 should see themselves and person2 (co-guardian of child1)
            val person1Threads = getRegularMessageThreads(person1)
            assertEquals(1, person1Threads.size)
            val person1Recipients = person1Threads.first().messages.first().recipients
            assertEquals(
                setOf(person1Account, person2Account),
                person1Recipients.map { it.id }.toSet(),
            )

            // person2 is guardian of both children, so gets 2 threads (one per child's guardian
            // group)
            val person2Threads = getRegularMessageThreads(person2)
            assertEquals(2, person2Threads.size)
            // One thread with person1 (for child1)
            val person2ThreadWithPerson1 =
                person2Threads.find { thread ->
                    thread.messages.first().recipients.any { it.id == person1Account }
                }!!
            assertEquals(
                setOf(person1Account, person2Account),
                person2ThreadWithPerson1.messages.first().recipients.map { it.id }.toSet(),
            )
            // One thread with person3 (for child3)
            val person2ThreadWithPerson3 =
                person2Threads.find { thread ->
                    thread.messages.first().recipients.any { it.id == person3Account }
                }!!
            assertEquals(
                setOf(person2Account, person3Account),
                person2ThreadWithPerson3.messages.first().recipients.map { it.id }.toSet(),
            )

            // person3 should see themselves and person2 (co-guardian of child3)
            val person3Threads = getRegularMessageThreads(person3)
            assertEquals(1, person3Threads.size)
            val person3Recipients = person3Threads.first().messages.first().recipients
            assertEquals(
                setOf(person2Account, person3Account),
                person3Recipients.map { it.id }.toSet(),
            )
        }
    }

    @Nested
    inner class Attachments {

        @Test
        fun `citizen can not add attachments by default`() {
            val child = DevPerson()
            db.transaction { tx ->
                insertChild(tx, child, groupId1, shiftCare = ShiftCareType.NONE)
                tx.insertGuardian(person1.id, child.id)
            }
            assertEquals(
                MessageControllerCitizen.MyAccountResponse(
                    accountId = person1Account,
                    messageAttachmentsAllowed = false,
                ),
                getMyAccount(person1),
            )

            assertThrows<Forbidden> { uploadMessageAttachmentCitizen(person1) }

            assertThrows<Forbidden> {
                postNewThread(
                    user = person1,
                    title = "title",
                    message = "content",
                    children = listOf(child.id),
                    recipients = listOf(employee1Account),
                    attachmentIds = listOf(AttachmentId(UUID.randomUUID())),
                )
            }
        }

        @Test
        fun `citizen with child in shift care can add attachment`() {
            val child = DevPerson()
            db.transaction { tx ->
                insertChild(tx, child, groupId1, shiftCare = ShiftCareType.FULL)
                tx.insertGuardian(person1.id, child.id)
            }
            assertEquals(
                MessageControllerCitizen.MyAccountResponse(
                    accountId = person1Account,
                    messageAttachmentsAllowed = true,
                ),
                getMyAccount(person1),
            )

            val attachmentId = uploadMessageAttachmentCitizen(person1)
            postNewThread(
                user = person1,
                title = "title",
                message = "content",
                children = listOf(child.id),
                recipients = listOf(employee1Account),
                attachmentIds = listOf(attachmentId),
            )

            attachmentsController.getAttachment(
                dbInstance(),
                employee1,
                clock,
                attachmentId,
                "evaka-logo.png",
            )

            assertEquals(
                1,
                db.read {
                    it.createQuery {
                            sql(
                                "SELECT COUNT(*) FROM attachment WHERE message_content_id IS NOT NULL",
                            )
                        }
                        .exactlyOne<Int>()
                },
            )
        }

        @Test
        fun `messages can have attachments`() {
            val draftId = db.transaction { it.initDraft(employee1Account) }

            assertEquals(1, db.read { it.getDrafts(employee1Account) }.size)

            // when an attachment it uploaded
            val attachmentId = uploadMessageAttachment(employee1, draftId)

            // then another employee cannot read or delete the attachment
            assertThrows<Forbidden> {
                attachmentsController.getAttachment(
                    dbInstance(),
                    employee2,
                    clock,
                    attachmentId,
                    "evaka-logo.png",
                )
            }
            assertThrows<Forbidden> {
                attachmentsController.deleteAttachment(dbInstance(), employee2, clock, attachmentId)
            }

            // then the author can read and delete the attachment
            attachmentsController.getAttachment(
                dbInstance(),
                employee1,
                clock,
                attachmentId,
                "evaka-logo.png",
            )
            attachmentsController.deleteAttachment(dbInstance(), employee1, clock, attachmentId)

            // a user cannot upload attachments to another user's draft
            assertThrows<Forbidden> { uploadMessageAttachment(employee2, draftId) }

            val attachmentIds =
                setOf(
                    uploadMessageAttachment(employee1, draftId),
                    uploadMessageAttachment(employee1, draftId),
                )

            // when a message thread with attachment is created
            postNewThread(
                title = "t1",
                message = "m1",
                messageType = MessageType.MESSAGE,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Child(child1.id)),
                user = employee1,
                attachmentIds = attachmentIds,
                draftId = draftId,
            )

            // then
            // the draft is deleted
            assertEquals(0, db.read { it.getDrafts(employee1Account) }.size)

            // the attachments are associated to a message
            assertEquals(
                2,
                db.read {
                    it.createQuery {
                            sql(
                                "SELECT COUNT(*) FROM attachment WHERE message_content_id IS NOT NULL",
                            )
                        }
                        .exactlyOne<Int>()
                },
            )

            // the author can read the attachment
            attachmentsController.getAttachment(
                dbInstance(),
                employee1,
                clock,
                attachmentIds.first(),
                "evaka-logo.png",
            )
            // another employee cannot read the attachment
            assertThrows<Forbidden> {
                attachmentsController.getAttachment(
                    dbInstance(),
                    employee2,
                    clock,
                    attachmentIds.first(),
                    "evaka-logo.png",
                )
            }

            // the recipient can read the attachment
            val threads = getRegularMessageThreads(person1)
            assertEquals(1, threads.size)
            val messages = threads.first().messages
            assertEquals(1, messages.size)
            val receivedAttachments = messages.first().attachments
            assertEquals(attachmentIds, receivedAttachments.map { it.id }.toSet())
            attachmentsController.getAttachment(
                dbInstance(),
                person1,
                clock,
                attachmentIds.first(),
                "evaka-logo.png",
            )

            // another citizen cannot read the attachment
            assertThrows<Forbidden> {
                attachmentsController.getAttachment(
                    dbInstance(),
                    person3,
                    clock,
                    attachmentIds.first(),
                    "evaka-logo.png",
                )
            }
        }
    }

    @Nested
    inner class ContentAnnotations {
        private val link =
            MessageContentAnnotation.Link(start = 8, end = 12, url = "https://example.com/menu")

        @Test
        fun `the recipient, the sender and the staff copy of a bulletin all get its link`() {
            postNewThread(
                title = "Lunch",
                message = "See the menu",
                contentAnnotations = listOf(link),
                messageType = MessageType.BULLETIN,
                sender = employee1Account,
                recipients = listOf(MessageRecipient.Group(groupId1)),
                user = employee1,
            )

            assertEquals(
                listOf(link),
                getRegularMessageThreads(person1).single().messages.single().contentAnnotations,
            )
            assertEquals(
                listOf(link),
                getSentMessages(employee1Account, employee1).single().contentAnnotations,
            )
            assertEquals(
                listOf(link),
                getMessageCopies(employee1, group1Account, readTime).single().contentAnnotations,
            )
        }

        @Test
        fun `a message whose link reaches past its content is rejected`() {
            assertThrows<BadRequest> {
                postNewThread(
                    title = "Lunch",
                    message = "See the menu",
                    contentAnnotations = listOf(link.copy(end = 13)),
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                )
            }
        }
    }

    @Nested
    inner class MessageDeletion {
        private fun sendMessage(sender: MessageAccountId = employee1Account): MessageId {
            val contentId =
                postNewThread(
                    title = "Test message",
                    message = "Hello!",
                    messageType = MessageType.MESSAGE,
                    sender = sender,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                )!!
            return messageIdOfContent(contentId)
        }

        private fun sendMessageWithAttachment(): Pair<MessageId, AttachmentId> {
            val draftId = db.transaction { it.initDraft(employee1Account) }
            val attachmentId = uploadMessageAttachment(employee1, draftId)
            val contentId =
                postNewThread(
                    title = "Test message",
                    message = "Hello!",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                    attachmentIds = setOf(attachmentId),
                    draftId = draftId,
                )!!
            return messageIdOfContent(contentId) to attachmentId
        }

        private fun sendBulletinFrom(
            sender: MessageAccountId,
            recipients: List<MessageRecipient>,
            user: AuthenticatedUser.Employee = employee1,
        ): MessageId {
            val contentId =
                postNewThread(
                    title = "Bulletin test",
                    message = "Important announcement",
                    messageType = MessageType.BULLETIN,
                    sender = sender,
                    recipients = recipients,
                    user = user,
                )!!
            return messageIdOfContent(contentId)
        }

        private fun messageIdOfContent(contentId: MessageContentId): MessageId = db.read { tx ->
            tx.createQuery {
                    sql(
                        "SELECT id FROM message WHERE content_id = ${bind(contentId)} ORDER BY id LIMIT 1",
                    )
                }
                .exactlyOne<MessageId>()
        }

        private fun contentIdOfMessage(messageId: MessageId): MessageContentId = db.read { tx ->
            tx.createQuery { sql("SELECT content_id FROM message WHERE id = ${bind(messageId)}") }
                .exactlyOne<MessageContentId>()
        }

        private fun deleteContent(
            user: AuthenticatedUser.Employee,
            accountId: MessageAccountId,
            messageId: MessageId,
            now: HelsinkiDateTime = sendTime.plusHours(1),
        ) {
            messageController.deleteMessageContent(
                dbInstance(),
                user,
                MockEvakaClock(now),
                accountId,
                contentIdOfMessage(messageId),
            )
        }

        private fun viewDeletedContent(
            user: AuthenticatedUser.Employee,
            accountId: MessageAccountId,
            messageId: MessageId,
        ): DeletedMessageContent =
            messageController.getDeletedMessageContent(
                dbInstance(),
                user,
                MockEvakaClock(sendTime.plusHours(2)),
                accountId,
                contentIdOfMessage(messageId),
            )

        private fun threadIdOf(messageId: MessageId): MessageThreadId = db.read { tx ->
            tx.createQuery { sql("SELECT thread_id FROM message WHERE id = ${bind(messageId)}") }
                .exactlyOne<MessageThreadId>()
        }

        private fun threadIdOfContentFor(
            contentId: MessageContentId,
            participant: MessageAccountId,
        ): MessageThreadId = db.read { tx ->
            tx.createQuery {
                    sql(
                        """
                        SELECT m.thread_id
                        FROM message m
                        JOIN message_thread_participant tp ON tp.thread_id = m.thread_id
                        WHERE m.content_id = ${bind(contentId)} AND tp.participant_id = ${bind(participant)}
                        """,
                    )
                }
                .exactlyOne<MessageThreadId>()
        }

        private fun getThreadAs(
            accountId: MessageAccountId,
            threadId: MessageThreadId,
        ): MessageThread = db.read { tx ->
            tx.getMessageThread(
                accountId,
                threadId,
                "",
                "",
                "",
                deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
            )
        }

        private fun deletionInfoOf(messageId: MessageId): DeletionInfo = db.read { tx ->
            tx.createQuery {
                    sql(
                        "SELECT content_deleted_at, content_deleted_by_employee_id FROM message WHERE id = ${bind(messageId)}",
                    )
                }
                .exactlyOne<DeletionInfo>()
        }

        private fun latestEmployee1MessageIn(threadId: MessageThreadId): MessageId = db.read { tx ->
            tx.createQuery {
                    sql(
                        """
                            SELECT id FROM message
                            WHERE thread_id = ${bind(threadId)} AND sender_id = ${bind(employee1Account)}
                            ORDER BY sent_at DESC LIMIT 1
                            """,
                    )
                }
                .exactlyOne<MessageId>()
        }

        private fun guardianReply(
            threadId: MessageThreadId,
            content: String,
            now: HelsinkiDateTime,
        ) = replyToThread(person1, threadId, setOf(employee1Account), content, now)

        private fun employee1Reply(
            threadId: MessageThreadId,
            content: String,
            now: HelsinkiDateTime,
        ) =
            replyToThread(
                employee1,
                employee1Account,
                threadId,
                setOf(person1Account),
                content,
                now,
            )

        @Test
        fun `sender can delete own message within window`() {
            val messageId = sendMessage()

            deleteContent(employee1, employee1Account, messageId)

            val info = deletionInfoOf(messageId)
            assertNotNull(info.contentDeletedAt)
            assertEquals(employee1.id, info.contentDeletedByEmployeeId)
        }

        @Test
        fun `non-sender cannot delete`() {
            val messageId = sendMessage()

            assertThrows<Forbidden> { deleteContent(employee2, employee1Account, messageId) }
        }

        @Test
        fun `sender can delete own bulletin sent from a personal account`() {
            val messageId =
                sendBulletinFrom(
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                )

            deleteContent(employee1, employee1Account, messageId)

            val info = deletionInfoOf(messageId)
            assertNotNull(info.contentDeletedAt)
            assertEquals(employee1.id, info.contentDeletedByEmployeeId)
        }

        @Test
        fun `sender can delete own bulletin sent from a group account`() {
            val messageId =
                sendBulletinFrom(
                    sender = group1Account,
                    recipients = listOf(MessageRecipient.Group(groupId1)),
                )

            deleteContent(employee1, group1Account, messageId)

            val info = deletionInfoOf(messageId)
            assertNotNull(info.contentDeletedAt)
            assertEquals(employee1.id, info.contentDeletedByEmployeeId)
        }

        @Test
        fun `municipal bulletin cannot be deleted`() {
            val messageId =
                sendBulletinFrom(
                    sender = municipalAccount,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = messager.user,
                )

            val exception =
                assertThrows<Forbidden> {
                    deleteContent(messager.user, municipalAccount, messageId)
                }
            assertEquals(
                "Messages sent by the municipal account cannot be deleted",
                exception.message,
            )
            assertNull(deletionInfoOf(messageId).contentDeletedAt)
        }

        @Test
        fun `deleting a bulletin redacts every recipient copy`() {
            val contentId =
                postNewThread(
                    title = "Bulletin test",
                    message = "Important announcement",
                    messageType = MessageType.BULLETIN,
                    sender = group1Account,
                    recipients = listOf(MessageRecipient.Group(groupId1)),
                    user = employee1,
                )!!
            val copies = db.read { tx ->
                tx.createQuery {
                        sql("SELECT id FROM message WHERE content_id = ${bind(contentId)}")
                    }
                    .toList<MessageId>()
            }
            assertTrue(copies.size > 1)

            deleteContent(employee1, group1Account, messageIdOfContent(contentId))

            copies.forEach { assertNotNull(deletionInfoOf(it).contentDeletedAt) }

            val person1ThreadId = threadIdOfContentFor(contentId, person1Account)

            val recipientView = getThreadAs(person1Account, person1ThreadId).messages.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, recipientView.content)
        }

        @Test
        fun `delete after window returns 403`() {
            val messageId = sendMessage()
            val afterWindow = HelsinkiDateTime.atStartOfDay(sendTime.toLocalDate().plusDays(8))

            assertThrows<Forbidden> {
                deleteContent(employee1, employee1Account, messageId, afterWindow)
            }
        }

        @Test
        fun `delete just before end of day 7 succeeds`() {
            val messageId = sendMessage()
            val justBefore =
                HelsinkiDateTime.atStartOfDay(sendTime.toLocalDate().plusDays(8)).minusSeconds(1)

            deleteContent(employee1, employee1Account, messageId, justBefore)

            assertNotNull(deletionInfoOf(messageId).contentDeletedAt)
        }

        @Test
        fun `second delete returns 409 conflict`() {
            val messageId = sendMessage()

            deleteContent(employee1, employee1Account, messageId)

            assertThrows<Conflict> { deleteContent(employee1, employee1Account, messageId) }
        }

        @Test
        fun `deleting redacts every copy of a message sent to multiple recipient groups`() {
            val contentId =
                postNewThread(
                    title = "Test message",
                    message = "Hello!",
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients =
                        listOf(
                            MessageRecipient.Child(child1.id),
                            MessageRecipient.Child(child3.id),
                        ),
                    user = employee1,
                )!!
            val copies = db.read { tx ->
                tx.createQuery {
                        sql("SELECT id FROM message WHERE content_id = ${bind(contentId)}")
                    }
                    .toList<MessageId>()
            }
            assertEquals(2, copies.size)

            deleteContent(employee1, employee1Account, copies.first())

            copies.forEach { assertNotNull(deletionInfoOf(it).contentDeletedAt) }
        }

        @Test
        fun `cannot delete a message of another account the user also has access to`() {
            val messageId = sendMessage()

            assertThrows<Forbidden> { deleteContent(employee1, group1Account, messageId) }
        }

        @Test
        fun `non-sender sees placeholder body and no attachments for a deleted message`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)

            deleteContent(employee1, employee1Account, messageId)

            val message = getThreadAs(person1Account, threadId).messages.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, message.content)
            assertEquals(emptyList(), message.attachments)
            assertNotNull(message.contentDeletedAt)
        }

        @Test
        fun `body and attachments of a deleted message are redacted even for the sender`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)

            deleteContent(employee1, employee1Account, messageId)

            val message = getThreadAs(employee1Account, threadId).messages.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, message.content)
            assertEquals(emptyList(), message.attachments)
            assertNotNull(message.contentDeletedAt)
        }

        @Test
        fun `thread title is redacted for everyone including the sender when the first message is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)

            deleteContent(employee1, employee1Account, messageId)

            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderTitle,
                getThreadAs(person1Account, threadId).title,
            )
            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderTitle,
                getThreadAs(employee1Account, threadId).title,
            )
        }

        @Test
        fun `thread title is unchanged when a non-first reply message is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            val replyMessageId = latestEmployee1MessageIn(threadId)
            deleteContent(employee1, employee1Account, replyMessageId)

            assertEquals("Test message", getThreadAs(person1Account, threadId).title)
            assertEquals("Test message", getThreadAs(employee1Account, threadId).title)
        }

        @Test
        fun `reply messages render unredacted regardless of viewer when a non-first message is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            val replyMessageId = latestEmployee1MessageIn(threadId)
            deleteContent(employee1, employee1Account, replyMessageId)

            val messages = getThreadAs(person1Account, threadId).messages.sortedBy { it.sentAt }

            assertEquals("Hello!", messages[0].content)
            assertNull(messages[0].contentDeletedAt)

            assertEquals("Guardian reply", messages[1].content)

            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, messages[2].content)
            assertNotNull(messages[2].contentDeletedAt)

            val senderReply =
                getThreadAs(employee1Account, threadId).messages.maxByOrNull { it.sentAt }!!
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, senderReply.content)
            assertNotNull(senderReply.contentDeletedAt)
        }

        @Test
        fun `replies stay visible when the first message of the thread is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            deleteContent(employee1, employee1Account, messageId)

            val recipientMessages =
                getThreadAs(person1Account, threadId).messages.sortedBy { it.sentAt }
            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderBody,
                recipientMessages[0].content,
            )
            assertNotNull(recipientMessages[0].contentDeletedAt)
            assertEquals("Guardian reply", recipientMessages[1].content)
            assertNull(recipientMessages[1].contentDeletedAt)
            assertEquals("Employee reply", recipientMessages[2].content)
            assertNull(recipientMessages[2].contentDeletedAt)

            val senderMessages =
                getThreadAs(employee1Account, threadId).messages.sortedBy { it.sentAt }
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, senderMessages[0].content)
            assertEquals("Guardian reply", senderMessages[1].content)
            assertEquals("Employee reply", senderMessages[2].content)
        }

        @Test
        fun `received threads list redacts deleted first message body and title for non-sender`() {
            val messageId = sendMessage()

            deleteContent(employee1, employee1Account, messageId)

            val received = db.read { tx ->
                tx.getReceivedThreads(
                    person1Account,
                    pageSize = 10,
                    page = 1,
                    "",
                    "",
                    "",
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            val thread = received.data.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderTitle, thread.title)
            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderBody,
                thread.messages.single().content,
            )

            val sent = db.read { tx ->
                tx.getThreads(
                    employee1Account,
                    pageSize = 10,
                    page = 1,
                    "",
                    "",
                    "",
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            val sentThread = sent.data.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderTitle, sentThread.title)
            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderBody,
                sentThread.messages.single().content,
            )
        }

        @Test
        fun `getSentMessage redacts the body but keeps the deletion timestamp for the sender`() {
            val messageId = sendMessage()

            deleteContent(employee1, employee1Account, messageId)

            val sentMessage = db.read { tx ->
                tx.getSentMessage(
                    employee1Account,
                    messageId,
                    "",
                    "",
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                )
            }
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, sentMessage.content)
            assertNotNull(sentMessage.contentDeletedAt)
            assertTrue(sentMessage.attachments.isEmpty())
        }

        @Test
        fun `sent messages list redacts the body of a deleted message for the sender`() {
            val (messageId, _) = sendMessageWithAttachment()

            deleteContent(employee1, employee1Account, messageId)

            val sent = db.read { tx ->
                tx.getMessagesSentByAccount(
                    employee1Account,
                    pageSize = 10,
                    page = 1,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            val sentMessage = sent.data.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, sentMessage.content)
            assertTrue(sentMessage.attachments.isEmpty())

            assertEquals(testFeatureConfig.deletedMessagePlaceholderTitle, sentMessage.threadTitle)
        }

        @Test
        fun `sent messages list keeps the real title when a non-first reply is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            val replyMessageId = latestEmployee1MessageIn(threadId)
            deleteContent(employee1, employee1Account, replyMessageId)

            val sent = db.read { tx ->
                tx.getMessagesSentByAccount(
                    employee1Account,
                    pageSize = 10,
                    page = 1,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            val deletedReply = sent.data.single { it.contentDeletedAt != null }
            assertEquals("Test message", deletedReply.threadTitle)
            assertNull(deletedReply.firstMessageContentDeletedAt)
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, deletedReply.content)
        }

        @Test
        fun `sent messages list redacts the title of every row in a thread whose first message is deleted`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            // delete the FIRST message (the reply stays)
            deleteContent(employee1, employee1Account, messageId)

            val sent = db.read { tx ->
                tx.getMessagesSentByAccount(
                    employee1Account,
                    pageSize = 10,
                    page = 1,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                    deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                )
            }
            // employee1 sent two contents in this thread: the first message and the reply
            assertEquals(2, sent.data.size)
            sent.data.forEach { row ->
                assertEquals(testFeatureConfig.deletedMessagePlaceholderTitle, row.threadTitle)
                assertNotNull(row.firstMessageContentDeletedAt)
            }
        }

        @Test
        fun `deleting an application-linked message redacts its body in the thread view and the application note`() {
            val applicationId = db.transaction { tx ->
                tx.insertTestApplication(
                    childId = child1.id,
                    guardianId = adult1.id,
                    type = ApplicationType.DAYCARE,
                    document =
                        DaycareFormV0(
                            type = ApplicationType.DAYCARE,
                            child = Child(dateOfBirth = null),
                            guardian = Adult(),
                            apply = Apply(preferredUnits = listOf(daycare.id)),
                            preferredStartDate = placementStart,
                        ),
                )
            }
            val contentId =
                postNewThread(
                    title = "Hakemuksenne",
                    message = "Hello!",
                    messageType = MessageType.MESSAGE,
                    sender = serviceWorkerAccount,
                    recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                    user = serviceWorker.user,
                    relatedApplicationId = applicationId,
                )!!

            // the message body is mirrored into an application note on send
            assertEquals(
                "Hello!",
                db.read {
                        it.getApplicationNotes(
                            applicationId,
                            deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                        )
                    }
                    .single()
                    .content,
            )

            // a plain note unrelated to any message must not be affected by redaction
            val plainNoteId =
                db.transaction { tx ->
                        tx.createApplicationNote(
                            now = sendTime,
                            applicationId = applicationId,
                            content = "Plain note",
                            createdBy = serviceWorker.evakaUserId,
                        )
                    }
                    .id

            deleteContent(serviceWorker.user, serviceWorkerAccount, messageIdOfContent(contentId))

            val thread =
                checkNotNull(
                    db.read { tx ->
                        tx.getMessageThreadByApplicationId(
                            serviceWorkerAccount,
                            applicationId,
                            "",
                            "",
                            "",
                            deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                            deletedMessageTitle = testFeatureConfig.deletedMessagePlaceholderTitle,
                        )
                    },
                )
            val message = thread.messages.single()
            assertEquals(testFeatureConfig.deletedMessagePlaceholderBody, message.content)
            assertTrue(message.attachments.isEmpty())

            val notes = db.read {
                it.getApplicationNotes(
                    applicationId,
                    deletedMessageBody = testFeatureConfig.deletedMessagePlaceholderBody,
                )
            }
            // the application note that mirrored the body is redacted too
            assertEquals(
                testFeatureConfig.deletedMessagePlaceholderBody,
                notes.single { it.id != plainNoteId }.content,
            )
            // the plain note keeps its real content
            assertEquals("Plain note", notes.single { it.id == plainNoteId }.content)
        }

        @Test
        fun `sender can view the original content of a deleted message`() {
            val messageId = sendMessage()
            deleteContent(employee1, employee1Account, messageId)

            val original = viewDeletedContent(employee1, employee1Account, messageId)

            assertEquals("Hello!", original.content)
            assertEquals(emptyList(), original.attachments)
            assertEquals("Test message", original.title)
        }

        @Test
        fun `the link of a deleted message is hidden in the thread and returned with the original content`() {
            val link =
                MessageContentAnnotation.Link(start = 0, end = 5, url = "https://example.com/")
            val contentId =
                postNewThread(
                    title = "Test message",
                    message = "Hello!",
                    contentAnnotations = listOf(link),
                    messageType = MessageType.MESSAGE,
                    sender = employee1Account,
                    recipients = listOf(MessageRecipient.Child(child1.id)),
                    user = employee1,
                )!!
            val messageId = messageIdOfContent(contentId)
            deleteContent(employee1, employee1Account, messageId)

            val redacted = getThreadAs(employee1Account, threadIdOf(messageId)).messages.single()
            assertEquals(emptyList(), redacted.contentAnnotations)
            assertEquals(
                emptyList(),
                getSentMessages(employee1Account, employee1).single().contentAnnotations,
            )
            assertEquals(
                listOf(link),
                viewDeletedContent(employee1, employee1Account, messageId).contentAnnotations,
            )
        }

        @Test
        fun `viewing a deleted non-first reply returns content but no title`() {
            val messageId = sendMessage()
            val threadId = threadIdOf(messageId)
            guardianReply(threadId, "Guardian reply", sendTime.plusMinutes(10))
            employee1Reply(threadId, "Employee reply", sendTime.plusMinutes(20))

            val replyMessageId = latestEmployee1MessageIn(threadId)
            deleteContent(employee1, employee1Account, replyMessageId)

            val original = viewDeletedContent(employee1, employee1Account, replyMessageId)

            assertEquals("Employee reply", original.content)
            assertNull(original.title)
        }

        @Test
        fun `sender can view the original attachments of a deleted message`() {
            val (messageId, attachmentId) = sendMessageWithAttachment()
            deleteContent(employee1, employee1Account, messageId)

            val original = viewDeletedContent(employee1, employee1Account, messageId)

            assertEquals("Hello!", original.content)
            assertEquals(listOf(attachmentId), original.attachments.map { it.id })
        }

        @Test
        fun `non-sender cannot view the deleted content`() {
            val messageId = sendMessage()
            deleteContent(employee1, employee1Account, messageId)

            assertThrows<Forbidden> { viewDeletedContent(employee2, employee1Account, messageId) }
        }

        @Test
        fun `cannot view the deleted content via another account the user also has access to`() {
            val messageId = sendMessage()
            deleteContent(employee1, employee1Account, messageId)

            assertThrows<Forbidden> { viewDeletedContent(employee1, group1Account, messageId) }
        }

        @Test
        fun `view-deleted-content on a message that is not deleted returns 403`() {
            val messageId = sendMessage()

            assertThrows<Forbidden> { viewDeletedContent(employee1, employee1Account, messageId) }
        }

        @Test
        fun `non-sender cannot download an attachment after the message is deleted`() {
            val (messageId, attachmentId) = sendMessageWithAttachment()

            attachmentsController.getAttachment(
                dbInstance(),
                person1,
                MockEvakaClock(sendTime.plusHours(1)),
                attachmentId,
                "evaka-logo.png",
            )

            deleteContent(employee1, employee1Account, messageId)

            assertThrows<Forbidden> {
                attachmentsController.getAttachment(
                    dbInstance(),
                    person1,
                    MockEvakaClock(sendTime.plusHours(2)),
                    attachmentId,
                    "evaka-logo.png",
                )
            }
        }

        @Test
        fun `sender can still download an attachment after the message is deleted`() {
            val (messageId, attachmentId) = sendMessageWithAttachment()

            deleteContent(employee1, employee1Account, messageId)

            attachmentsController.getAttachment(
                dbInstance(),
                employee1,
                MockEvakaClock(sendTime.plusHours(2)),
                attachmentId,
                "evaka-logo.png",
            )
        }

        private fun insertExtraDaycareSupervisor(email: String): DevEmployee {
            val supervisor = DevEmployee(email = email)
            db.transaction { tx ->
                tx.insert(supervisor)
                tx.insertDaycareAclRow(daycare.id, supervisor.id, UserRole.UNIT_SUPERVISOR)
            }
            return supervisor
        }

        private fun runDeletionEmailJobs() =
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(sendTime.plusHours(2)))

        @Test
        fun `with no support email configured, the admin notification goes to all admins except the deleter`() {
            val admin =
                DevEmployee(
                    firstName = "Anna",
                    lastName = "Admin",
                    email = "admin@example.com",
                    roles = setOf(UserRole.ADMIN),
                )
            db.transaction { tx ->
                tx.insert(admin)
                // make the deleter an admin too, to prove they are excluded from the fallback
                tx.updateEmployeeGlobalRoles(devEmployee1.id, listOf(UserRole.ADMIN))
            }
            val messageId = sendMessage()
            MockEmailClient.clear()

            deleteContent(employee1, employee1Account, messageId)
            runDeletionEmailJobs()

            val notificationRecipients =
                MockEmailClient.emails
                    .filter {
                        it.content.subject == "eVaka-viesti poistettu – tee tietosuojailmoitus"
                    }
                    .map { it.toAddress }
                    .toSet()
            assertEquals(setOf("admin@example.com"), notificationRecipients)
            // the deleter still receives the sender email, not an admin notification
            assertTrue(
                MockEmailClient.emails.any {
                    it.toAddress == "test.person@espoo.fi" &&
                        it.content.subject == "eVaka-viesti poistettu – ota yhteyttä tukeen"
                },
            )
        }

        @Test
        fun `deleting a personal-account message emails the deleter, the unit supervisor and the admin`() {
            whenever(featureConfig.messageSupportEmail).thenReturn("admin@espoo.fi")
            insertExtraDaycareSupervisor("supervisor@example.com")
            val messageId = sendMessage()
            MockEmailClient.clear()

            deleteContent(employee1, employee1Account, messageId)
            runDeletionEmailJobs()

            val byAddress = MockEmailClient.emails.associateBy { it.toAddress }
            assertEquals(
                setOf("test.person@espoo.fi", "supervisor@example.com", "admin@espoo.fi"),
                byAddress.keys,
            )
            assertEquals(
                "eVaka-viesti poistettu – ota yhteyttä tukeen",
                byAddress.getValue("test.person@espoo.fi").content.subject,
            )
            val supervisorEmail = byAddress.getValue("supervisor@example.com").content
            assertEquals("eVaka-viesti poistettu – tee tietosuojailmoitus", supervisorEmail.subject)
            assertTrue(supervisorEmail.html.contains("Test Person on poistanut"))
            assertTrue(supervisorEmail.html.contains("Vastaanottajien lukumäärä: 2"))
        }

        @Test
        fun `deleting a group-account message resolves the supervisor from the group's unit`() {
            insertExtraDaycareSupervisor("supervisor@example.com")
            val messageId = sendMessage(sender = group1Account)
            MockEmailClient.clear()

            deleteContent(employee1, group1Account, messageId)
            runDeletionEmailJobs()

            assertEquals(
                setOf("test.person@espoo.fi", "supervisor@example.com"),
                MockEmailClient.emails.map { it.toAddress }.toSet(),
            )
        }

        @Test
        fun `deleting a finance-account message resolves no supervisors`() {
            whenever(featureConfig.messageSupportEmail).thenReturn("admin@espoo.fi")
            val messageId =
                messageIdOfContent(
                    postNewThread(
                        title = "Test message",
                        message = "Hello!",
                        messageType = MessageType.MESSAGE,
                        sender = financeAccount,
                        recipients = listOf(MessageRecipient.Citizen(adult1.id)),
                        user = financeAdmin.user,
                    )!!,
                )
            MockEmailClient.clear()

            deleteContent(financeAdmin.user, financeAccount, messageId)
            runDeletionEmailJobs()

            val byAddress = MockEmailClient.emails.associateBy { it.toAddress }
            assertEquals(setOf("test.person@espoo.fi", "admin@espoo.fi"), byAddress.keys)
            assertTrue(
                byAddress
                    .getValue("admin@espoo.fi")
                    .content
                    .html
                    .contains("Finance Admin (Varhaiskasvatuksen asiakasmaksut"),
            )
        }

        @Test
        fun `a unit supervisor deleting their own message falls through to admin-only`() {
            whenever(featureConfig.messageSupportEmail).thenReturn("admin@espoo.fi")
            val messageId = sendMessage()
            MockEmailClient.clear()

            deleteContent(employee1, employee1Account, messageId)
            runDeletionEmailJobs()

            assertEquals(
                setOf("test.person@espoo.fi", "admin@espoo.fi"),
                MockEmailClient.emails.map { it.toAddress }.toSet(),
            )
        }

        @Test
        fun `deleting a personal-account message that reached two units notifies the supervisor of each unit`() {
            val sender =
                DevEmployee(firstName = "Area", lastName = "Veo", email = "area.veo@example.com")
            val supervisorA =
                DevEmployee(firstName = "Sup", lastName = "A", email = "supervisor.a@example.com")
            val supervisorB =
                DevEmployee(firstName = "Sup", lastName = "B", email = "supervisor.b@example.com")
            val senderAccount = db.transaction { tx ->
                tx.insert(sender)
                tx.insertDaycareAclRow(daycare.id, sender.id, UserRole.UNIT_SUPERVISOR)
                tx.insertDaycareAclRow(daycare2.id, sender.id, UserRole.UNIT_SUPERVISOR)
                tx.insert(supervisorA)
                tx.insertDaycareAclRow(daycare.id, supervisorA.id, UserRole.UNIT_SUPERVISOR)
                tx.insert(supervisorB)
                tx.insertDaycareAclRow(daycare2.id, supervisorB.id, UserRole.UNIT_SUPERVISOR)
                tx.upsertEmployeeMessageAccount(sender.id)
            }
            val senderUser =
                AuthenticatedUser.Employee(id = sender.id, roles = setOf(UserRole.UNIT_SUPERVISOR))

            val contentId =
                postNewThread(
                    title = "Test message",
                    message = "Hello!",
                    messageType = MessageType.MESSAGE,
                    sender = senderAccount,
                    recipients =
                        listOf(
                            MessageRecipient.Child(child1.id),
                            MessageRecipient.Child(child8.id),
                        ),
                    user = senderUser,
                    now = sendTime,
                )!!
            MockEmailClient.clear()

            deleteContent(senderUser, senderAccount, messageIdOfContent(contentId))
            runDeletionEmailJobs()

            val byAddress = MockEmailClient.emails.associateBy { it.toAddress }

            assertTrue(byAddress.containsKey("supervisor.a@example.com"))
            assertTrue(byAddress.containsKey("supervisor.b@example.com"))

            assertTrue(byAddress.containsKey("area.veo@example.com"))

            assertTrue(
                byAddress
                    .getValue("supervisor.a@example.com")
                    .content
                    .html
                    .contains("Vastaanottajien lukumäärä: 4"),
            )
        }
    }

    companion object {
        @JvmStatic
        fun groupAccountAccessParams(): Stream<Array<Any>> =
            Stream.of(
                arrayOf(10, UserRole.STAFF, false),
                arrayOf(1, UserRole.STAFF, true),
                arrayOf(10, UserRole.UNIT_SUPERVISOR, true),
            )
    }

    private fun insertChild(
        tx: Database.Transaction,
        child: DevPerson,
        groupId: GroupId,
        daycareId: DaycareId = daycare.id,
        optionId: ServiceNeedOptionId = snDefaultDaycare.id,
        shiftCare: ShiftCareType = ShiftCareType.NONE,
    ) {
        tx.insert(child, DevPersonType.CHILD)

        val placementId =
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycareId,
                    startDate = placementStart,
                    endDate = placementEnd,
                ),
            )
        tx.insert(
            DevDaycareGroupPlacement(
                daycarePlacementId = placementId,
                daycareGroupId = groupId,
                startDate = placementStart,
                endDate = placementEnd,
            ),
        )
        tx.insert(
            DevServiceNeed(
                confirmedBy = employee1.evakaUserId,
                placementId = placementId,
                startDate = placementStart,
                endDate = placementEnd,
                optionId = optionId,
                shiftCare = shiftCare,
            ),
        )
    }

    private fun prepareGroupAccountAccessTest(
        userRole: UserRole,
        now: HelsinkiDateTime,
    ): AuthenticatedUser.Employee {
        return db.transaction { tx ->
            child2.let {
                insertChild(tx, it, groupId1)
                tx.insertGuardian(person2.id, it.id)
            }
            val placementId =
                tx.insert(
                    DevPlacement(
                        childId = child2.id,
                        unitId = daycare.id,
                        startDate = now.toLocalDate().minusMonths(6),
                        endDate = now.toLocalDate().plusMonths(6),
                    ),
                )
            tx.insert(
                DevDaycareGroupPlacement(
                    daycarePlacementId = placementId,
                    daycareGroupId = groupId1,
                    startDate = now.toLocalDate().minusMonths(6),
                    endDate = now.toLocalDate().plusMonths(6),
                ),
            )
            val employee = DevEmployee(firstName = "New", lastName = "Staff")
            tx.insert(employee)
            tx.insertDaycareAclRow(daycare.id, employee.id, userRole)
            tx.syncDaycareGroupAcl(daycare.id, employee.id, listOf(groupId1), now)
            employee.user
        }
    }

    private fun getUnreadReceivedMessages(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Citizen,
        now: HelsinkiDateTime = readTime,
    ) =
        getRegularMessageThreads(user, now).flatMap {
            it.messages.filter { m -> m.sender.id != accountId && m.readAt == null }
        }

    private fun getUnreadReceivedMessages(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ) =
        getEmployeeMessageThreads(accountId, user, now).flatMap {
            it.messages.filter { m -> m.sender.id != accountId && m.readAt == null }
        }

    private fun uploadMessageAttachment(
        user: AuthenticatedUser.Employee,
        draftId: MessageDraftId,
    ): AttachmentId =
        attachmentsController.uploadMessageAttachment(
            dbInstance(),
            user,
            clock,
            draftId,
            MockMultipartFile("evaka-logo.png", "evaka-logo.png", null, pngFile.readBytes()),
        )

    private fun uploadMessageAttachmentCitizen(user: AuthenticatedUser.Citizen): AttachmentId =
        attachmentsController.uploadMessageAttachmentCitizen(
            dbInstance(),
            user,
            MockEvakaClock(readTime),
            MockMultipartFile("evaka-logo.png", "evaka-logo.png", null, pngFile.readBytes()),
        )

    private fun postNewThreadPreflightCheck(
        sender: MessageAccountId,
        recipients: List<MessageRecipient>,
        filters: MessageController.PostMessageFilters? = null,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = sendTime,
    ): PostMessagePreflightResponse {
        return messageController.createMessagePreflightCheck(
            dbInstance(),
            user,
            MockEvakaClock(now),
            sender,
            MessageController.PostMessagePreflightBody(
                recipients = recipients.toSet(),
                filters = filters,
            ),
        )
    }

    private fun postNewThread(
        title: String,
        message: String,
        messageType: MessageType,
        sender: MessageAccountId,
        recipients: List<MessageRecipient>,
        recipientNames: List<String> = listOf(),
        user: AuthenticatedUser.Employee,
        attachmentIds: Set<AttachmentId> = setOf(),
        draftId: MessageDraftId? = null,
        now: HelsinkiDateTime = sendTime,
        relatedApplicationId: ApplicationId? = null,
        sensitive: Boolean = false,
        filters: MessageController.PostMessageFilters? = null,
        initialFolder: MessageThreadFolderId? = null,
        contentAnnotations: List<MessageContentAnnotation> = emptyList(),
    ): MessageContentId? {
        val messageContentId =
            messageController
                .createMessage(
                    dbInstance(),
                    user,
                    MockEvakaClock(now),
                    sender,
                    initialFolder,
                    MessageController.PostMessageBody(
                        title = title,
                        content = message,
                        contentAnnotations = contentAnnotations,
                        type = messageType,
                        recipients = recipients.toSet(),
                        recipientNames = recipientNames,
                        attachmentIds = attachmentIds,
                        draftId = draftId,
                        urgent = false,
                        sensitive = sensitive,
                        relatedApplicationId = relatedApplicationId,
                        filters = filters,
                    ),
                )
                .createdId
        if (asyncJobRunningEnabled) {
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(now.plusSeconds(30)))
        }
        return messageContentId
    }

    private fun postNewThread(
        user: AuthenticatedUser.Citizen,
        title: String,
        message: String,
        recipients: List<MessageAccountId>,
        children: List<ChildId>,
        attachmentIds: List<AttachmentId> = emptyList(),
        now: HelsinkiDateTime = sendTime,
    ): MessageThreadId {
        val messageThreadId =
            messageControllerCitizen.newMessage(
                dbInstance(),
                user,
                MockEvakaClock(now),
                CitizenMessageBody(
                    recipients = recipients.toSet(),
                    children = children.toSet(),
                    title = title,
                    content = message,
                    attachmentIds = attachmentIds,
                ),
            )
        if (asyncJobRunningEnabled) {
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(now.plusSeconds(30)))
        }
        return messageThreadId
    }

    private fun replyToThread(
        user: AuthenticatedUser.Citizen,
        threadId: MessageThreadId,
        recipientAccountIds: Set<MessageAccountId>,
        content: String,
        now: HelsinkiDateTime = sendTime,
    ) {
        messageControllerCitizen.replyToThread(
            dbInstance(),
            user,
            MockEvakaClock(now),
            threadId,
            ReplyToMessageBody(content = content, recipientAccountIds = recipientAccountIds),
        )
        if (asyncJobRunningEnabled) {
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(now.plusSeconds(30)))
        }
    }

    private fun replyToThread(
        user: AuthenticatedUser.Employee,
        sender: MessageAccountId,
        threadId: MessageThreadId,
        recipientAccountIds: Set<MessageAccountId>,
        content: String,
        now: HelsinkiDateTime = sendTime,
    ) {
        messageController.replyToThread(
            dbInstance(),
            user,
            MockEvakaClock(now),
            sender,
            threadId,
            ReplyToMessageBody(content = content, recipientAccountIds = recipientAccountIds),
        )
        if (asyncJobRunningEnabled) {
            asyncJobRunner.runPendingJobsSync(MockEvakaClock(now.plusSeconds(30)))
        }
    }

    private fun markThreadRead(user: AuthenticatedUser.Citizen, threadId: MessageThreadId) {
        messageControllerCitizen.markThreadRead(
            dbInstance(),
            user,
            MockEvakaClock(readTime),
            threadId,
        )
    }

    private fun markThreadRead(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        threadId: MessageThreadId,
        now: HelsinkiDateTime,
    ) {
        messageController.markThreadRead(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            threadId,
        )
    }

    private fun markLastMessageInThreadUnread(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        threadId: MessageThreadId,
        now: HelsinkiDateTime,
    ) {
        messageController.markLastReceivedMessageInThreadUnread(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            threadId,
        )
    }

    private fun markLastMessageUnread(
        person1: AuthenticatedUser.Citizen,
        threadId: MessageThreadId,
        now: HelsinkiDateTime,
    ) {
        messageControllerCitizen.markLastReceivedMessageInThreadUnread(
            dbInstance(),
            person1,
            MockEvakaClock(now),
            threadId,
        )
    }

    private fun getRegularMessageThreads(
        user: AuthenticatedUser.Citizen,
        now: HelsinkiDateTime = readTime,
    ): List<CitizenMessageThread.Regular> {
        return messageControllerCitizen
            .getReceivedMessages(dbInstance(), user, MockEvakaClock(now), page = 1)
            .data
            .filterIsInstance<CitizenMessageThread.Regular>()
    }

    private fun getAllCitizenMessageThreads(
        user: AuthenticatedUser.Citizen,
        now: HelsinkiDateTime = readTime,
    ): List<CitizenMessageThread> {
        return messageControllerCitizen
            .getReceivedMessages(dbInstance(), user, MockEvakaClock(now), page = 1)
            .data
    }

    private fun getEmployeeMessageThreads(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ): List<MessageThread> {
        return messageController
            .getReceivedMessages(dbInstance(), user, MockEvakaClock(now), accountId, page = 1)
            .data
    }

    private fun getSentMessages(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
    ): List<SentMessage> {
        return messageController
            .getSentMessages(dbInstance(), user, MockEvakaClock(readTime), accountId, page = 1)
            .data
    }

    private fun createDraft(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        title: String,
        content: String,
        recipients: Set<DraftRecipient>,
        recipientNames: List<String>,
        now: HelsinkiDateTime,
    ) {
        val draftId =
            messageController.initDraftMessage(
                dbInstance(),
                user,
                MockEvakaClock(now.minusMinutes(1)),
                accountId,
            )
        messageController.updateDraftMessage(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            draftId,
            UpdatableDraftContent(
                MessageType.MESSAGE,
                title,
                content,
                urgent = false,
                sensitive = false,
                recipients = recipients,
                recipientNames = recipientNames,
            ),
        )
    }

    private fun getDrafts(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        now: HelsinkiDateTime,
    ): List<DraftContent> {
        return messageController.getDraftMessages(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
        )
    }

    private fun getMessageCopies(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        now: HelsinkiDateTime,
    ): List<MessageCopy> {
        return messageController
            .getMessageCopies(dbInstance(), user, MockEvakaClock(now), accountId, page = 1)
            .data
    }

    private fun archiveThread(
        user: AuthenticatedUser.Employee,
        accountId: MessageAccountId,
        threadId: MessageThreadId,
        now: HelsinkiDateTime,
    ) {
        messageController.archiveThread(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            threadId,
        )
    }

    private fun getEmployeeArchivedThreads(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ): List<MessageThread> {
        return messageController
            .getArchivedMessages(dbInstance(), user, MockEvakaClock(now), accountId, page = 1)
            .data
    }

    private fun getMyAccount(
        user: AuthenticatedUser.Citizen,
    ): MessageControllerCitizen.MyAccountResponse {
        return messageControllerCitizen.getMyAccount(dbInstance(), user, MockEvakaClock(readTime))
    }

    private fun getCitizenRecipients(
        user: AuthenticatedUser.Citizen,
    ): MessageControllerCitizen.GetRecipientsResponse {
        return messageControllerCitizen.getRecipients(dbInstance(), user, MockEvakaClock(readTime))
    }

    private fun unreadMessagesCount(
        user: AuthenticatedUser.Citizen,
        now: HelsinkiDateTime = readTime,
    ): Int {
        return messageControllerCitizen.getUnreadMessages(dbInstance(), user, MockEvakaClock(now))
    }

    private fun unreadMessagesCount(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ): Int {
        return messageController
            .getUnreadMessages(dbInstance(), user, MockEvakaClock(now))
            .find { it.accountId == accountId }
            ?.unreadCount ?: 0
    }

    private fun unreadMessagesCounts(
        accountId: MessageAccountId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ): UnreadCountByAccount {
        return messageController.getUnreadMessages(dbInstance(), user, MockEvakaClock(now)).find {
            it.accountId == accountId
        } ?: throw Exception("No unread counts for account $accountId")
    }

    data class EmployeeUnreadCounts(
        val unreadCount: Int,
        val unreadCopyCount: Int,
        val unreadCountInFolders: Int,
    )

    private fun allUnreadMessagesCount(
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ): EmployeeUnreadCounts {
        val unreadMessages =
            messageController.getUnreadMessages(dbInstance(), user, MockEvakaClock(now))
        return EmployeeUnreadCounts(
            unreadCount = unreadMessages.sumOf { it.unreadCount },
            unreadCopyCount = unreadMessages.sumOf { it.unreadCopyCount },
            unreadCountInFolders = unreadMessages.sumOf { it.unreadCountByFolder.values.sum() },
        )
    }

    private fun getFolders(user: AuthenticatedUser.Employee, now: HelsinkiDateTime = readTime) =
        messageController.getFolders(dbInstance(), user, MockEvakaClock(now))

    private fun getMessagesInFolder(
        accountId: MessageAccountId,
        folderId: MessageThreadFolderId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ) =
        messageController.getMessagesInFolder(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            folderId,
            page = 1,
        )

    private fun moveThreadToFolder(
        accountId: MessageAccountId,
        threadId: MessageThreadId,
        folderId: MessageThreadFolderId,
        user: AuthenticatedUser.Employee,
        now: HelsinkiDateTime = readTime,
    ) =
        messageController.moveThreadToFolder(
            dbInstance(),
            user,
            MockEvakaClock(now),
            accountId,
            threadId,
            folderId,
        )

    private fun disableAsyncJobRunning(f: () -> Unit) {
        asyncJobRunningEnabled = false
        try {
            f()
        } finally {
            asyncJobRunningEnabled = true
        }
    }
}

fun CitizenMessageThread.Regular.toSenderContentPairs(): List<Pair<MessageAccountId, String>> =
    this.messages.map { Pair(it.sender.id, it.content) }

fun MessageThread.toSenderContentPairs(): List<Pair<MessageAccountId, String>> =
    this.messages.map { Pair(it.sender.id, it.content) }
