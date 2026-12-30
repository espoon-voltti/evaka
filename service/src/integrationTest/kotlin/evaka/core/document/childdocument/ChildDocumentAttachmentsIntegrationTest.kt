// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.FullApplicationTest
import evaka.core.caseprocess.DocumentConfidentiality
import evaka.core.daycare.domain.Language
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.Question
import evaka.core.document.Section
import evaka.core.person.insertGuardian
import evaka.core.sficlient.MockSfiMessagesClient
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.CitizenAuthLevel
import evaka.core.shared.auth.UserRole
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDocumentProcess
import evaka.core.shared.dev.DevDocumentTemplate
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.insert
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.MockEvakaClock
import evaka.core.shared.security.PilotFeature
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.groups.Tuple
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class ChildDocumentAttachmentsIntegrationTest : FullApplicationTest(resetDbBeforeEach = true) {
    @Autowired lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>
    @Autowired lateinit var controller: ChildDocumentController
    @Autowired lateinit var citizenController: ChildDocumentControllerCitizen

    private val clock = MockEvakaClock(2022, 1, 1, 15, 0)

    private val area = DevCareArea()
    private val daycare =
        DevDaycare(
            areaId = area.id,
            language = Language.fi,
            enabledPilotFeatures =
                setOf(PilotFeature.VASU_AND_PEDADOC, PilotFeature.OTHER_DECISION),
        )
    private val child = DevPerson(dateOfBirth = LocalDate.of(2017, 6, 1), ssn = "010617A123U")
    private val guardian = DevPerson(ssn = "010180-1232")
    private val admin = DevEmployee(roles = setOf(UserRole.ADMIN))

    private val content =
        DocumentTemplateContent(
            sections =
                listOf(
                    Section(
                        id = "s1",
                        label = "Osio",
                        questions = listOf(Question.TextQuestion(id = "q1", label = "kysymys")),
                    ),
                ),
        )
    private val confidentiality = DocumentConfidentiality(100, "JulkL 24.1 § 25 ja 30 kohdat")

    private val assistanceProcess =
        DevDocumentProcess(name = "Tuen päätös", processDefinitionNumber = "12.06.04")
    private val vasuProcess =
        DevDocumentProcess(
            name = "Varhaiskasvatussuunnitelma",
            processDefinitionNumber = "12.06.01",
        )
    private val hearingInvitationTemplate =
        DevDocumentTemplate(
            type = ChildDocumentType.HEARING_INVITATION,
            name = "Kuulemiskirje",
            validity = DateRange(clock.today(), null),
            content = content,
            processId = assistanceProcess.id,
            confidentiality = confidentiality,
            attachmentsAllowed = true,
        )
    private val vasuTemplate =
        DevDocumentTemplate(
            type = ChildDocumentType.VASU,
            name = "VASU",
            validity = DateRange(clock.today(), null),
            content = content,
            processId = vasuProcess.id,
            confidentiality = confidentiality,
            attachmentsAllowed = true,
        )
    private val pedagogicalAssessmentTemplate =
        DevDocumentTemplate(
            type = ChildDocumentType.PEDAGOGICAL_ASSESSMENT,
            name = "Pedagoginen arvio",
            validity = DateRange(clock.today(), null),
            content = content,
        )

    @BeforeEach
    fun setUp() {
        MockSfiMessagesClient.reset()
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(admin)
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(guardian, DevPersonType.ADULT)
            tx.insertGuardian(guardian.id, child.id)
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = clock.today(),
                    endDate = clock.today().plusYears(1),
                ),
            )
            tx.insert(assistanceProcess)
            tx.insert(vasuProcess)
            tx.insert(hearingInvitationTemplate)
            tx.insert(vasuTemplate)
            tx.insert(pedagogicalAssessmentTemplate)
        }
    }

    @Test
    fun `an attachment follows the attached document's publications until the document is sent with it`() {
        val vasuId = createDocument(vasuTemplate.id)
        publishDocument(vasuId)
        val invitationId = createDocument(hearingInvitationTemplate.id)
        addAttachment(invitationId, vasuId)
        assertThat(getAttachments(invitationId))
            .extracting(
                { it.data.versionNumber },
                { it.data.attachedDocumentHasUnpublishedChanges },
                { it.canDownload },
            )
            .containsExactly(Tuple(1, false, true))

        updateDocumentContent(vasuId, "muokattu", expectedContentVersion = 0)
        assertThat(getAttachments(invitationId))
            .extracting(
                { it.data.versionNumber },
                { it.data.attachedDocumentHasUnpublishedChanges },
            )
            .containsExactly(Tuple(1, true))

        publishDocument(vasuId)
        assertThat(getAttachments(invitationId))
            .extracting(
                { it.data.versionNumber },
                { it.data.attachedDocumentHasUnpublishedChanges },
            )
            .containsExactly(Tuple(2, false))

        // completing the invitation publishes and sends it
        controller.nextDocumentStatus(
            dbInstance(),
            admin.user,
            clock,
            invitationId,
            ChildDocumentController.StatusChangeRequest(DocumentStatus.COMPLETED),
        )
        asyncJobRunner.runPendingJobsSync(clock)
        asyncJobRunner.runPendingJobsSync(clock)
        assertEquals(
            listOf(vasuTemplate.name),
            MockSfiMessagesClient.getMessages().single().attachments.map { it.displayName },
        )

        updateDocumentContent(vasuId, "muokattu taas", expectedContentVersion = 1)
        publishDocument(vasuId)
        val sentAttachment = getAttachments(invitationId).single()
        assertEquals(2, sentAttachment.data.versionNumber)
        assertThrows<BadRequest> {
            controller.deleteChildDocumentAttachment(
                dbInstance(),
                admin.user,
                clock,
                invitationId,
                vasuId,
            )
        }

        val citizen = AuthenticatedUser.Citizen(guardian.id, CitizenAuthLevel.STRONG)
        assertEquals(
            listOf(sentAttachment.data.versionId),
            citizenController
                .getDocument(dbInstance(), citizen, clock, invitationId)
                .attachments
                .map { it.versionId },
        )
        val citizenDownload =
            citizenController.downloadChildDocumentAttachment(
                dbInstance(),
                citizen,
                clock,
                invitationId,
                sentAttachment.data.versionId,
            )
        assertTrue(citizenDownload.statusCode.is2xxSuccessful)
        val employeeDownload =
            controller.downloadChildDocumentAttachment(
                dbInstance(),
                admin.user,
                clock,
                invitationId,
                sentAttachment.data.versionId,
            )
        assertTrue(employeeDownload.statusCode.is2xxSuccessful)
    }

    @Test
    fun `candidates are the published documents of the child's other cases`() {
        val pedagogicalAssessmentId = createDocument(pedagogicalAssessmentTemplate.id)
        publishDocument(pedagogicalAssessmentId)
        val vasuId = createDocument(vasuTemplate.id)
        val invitationId = createDocument(hearingInvitationTemplate.id)
        assertEquals(emptyList(), getCandidates(invitationId))

        publishDocument(vasuId)
        assertEquals(listOf(vasuId), getCandidates(invitationId).map { it.id })

        addAttachment(invitationId, vasuId)
        assertEquals(emptyList(), getCandidates(invitationId))
        controller.deleteChildDocumentAttachment(
            dbInstance(),
            admin.user,
            clock,
            invitationId,
            vasuId,
        )
        assertEquals(listOf(vasuId), getCandidates(invitationId).map { it.id })

        // the sent invitation has the VASU as an attachment, so it can't be attached to the VASU
        addAttachment(invitationId, vasuId)
        controller.nextDocumentStatus(
            dbInstance(),
            admin.user,
            clock,
            invitationId,
            ChildDocumentController.StatusChangeRequest(DocumentStatus.COMPLETED),
        )
        assertEquals(emptyList(), getCandidates(vasuId))

        assertThrows<BadRequest> { getCandidates(pedagogicalAssessmentId) }
    }

    @Test
    fun `an attached document can't be deleted until the document it is attached to is deleted`() {
        val vasuId = createDocument(vasuTemplate.id)
        publishDocument(vasuId)
        val invitationId = createDocument(hearingInvitationTemplate.id)
        addAttachment(invitationId, vasuId)

        assertThrows<BadRequest> { deleteDraftDocument(vasuId) }
        deleteDraftDocument(invitationId)
        deleteDraftDocument(vasuId)
    }

    private fun createDocument(templateId: DocumentTemplateId): ChildDocumentId =
        controller.createDocument(
            dbInstance(),
            admin.user,
            clock,
            ChildDocumentCreateRequest(child.id, templateId),
        )

    private fun publishDocument(documentId: ChildDocumentId) {
        controller.publishDocument(dbInstance(), admin.user, clock, documentId)
        asyncJobRunner.runPendingJobsSync(clock)
    }

    private fun updateDocumentContent(
        documentId: ChildDocumentId,
        answer: String,
        expectedContentVersion: Int,
    ) =
        controller.updateDocumentContent(
            dbInstance(),
            admin.user,
            clock,
            documentId,
            ChildDocumentController.UpdateChildDocumentContentRequest(
                DocumentContent(answers = listOf(AnsweredQuestion.TextAnswer("q1", answer))),
                expectedContentVersion,
            ),
        )

    private fun deleteDraftDocument(documentId: ChildDocumentId) =
        controller.deleteDraftDocument(dbInstance(), admin.user, clock, documentId)

    private fun getAttachments(documentId: ChildDocumentId) =
        controller.getChildDocumentAttachments(dbInstance(), admin.user, clock, documentId)

    private fun getCandidates(documentId: ChildDocumentId) =
        controller.getChildDocumentAttachmentCandidates(dbInstance(), admin.user, clock, documentId)

    private fun addAttachment(documentId: ChildDocumentId, attachedDocumentId: ChildDocumentId) =
        controller.createChildDocumentAttachment(
            dbInstance(),
            admin.user,
            clock,
            documentId,
            ChildDocumentController.ChildDocumentAttachmentRequest(attachedDocumentId),
        )
}
