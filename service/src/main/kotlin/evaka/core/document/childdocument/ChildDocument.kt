// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentTemplate
import evaka.core.document.Question
import evaka.core.document.QuestionType
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildDocumentDecisionId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.EmployeeId
import evaka.core.shared.PersonId
import evaka.core.shared.db.DatabaseEnum
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.security.Action
import evaka.core.user.EvakaUser
import java.time.LocalDate
import org.jdbi.v3.core.mapper.Nested
import org.jdbi.v3.core.mapper.PropagateNull
import org.jdbi.v3.json.Json

data class CheckboxGroupAnswerContent(val optionId: String, val extra: String = "")

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
)
sealed class AnsweredQuestion<Answer>(val type: QuestionType) {
    abstract val questionId: String
    abstract val answer: Answer

    abstract fun isStructurallyValid(question: Question): Boolean

    @JsonTypeName("TEXT")
    data class TextAnswer(override val questionId: String, override val answer: String) :
        AnsweredQuestion<String>(QuestionType.TEXT) {
        override fun isStructurallyValid(question: Question): Boolean {
            return question is Question.TextQuestion
        }
    }

    @JsonTypeName("CHECKBOX")
    data class CheckboxAnswer(override val questionId: String, override val answer: Boolean) :
        AnsweredQuestion<Boolean>(QuestionType.CHECKBOX) {
        override fun isStructurallyValid(question: Question): Boolean {
            return question is Question.CheckboxQuestion
        }
    }

    @JsonTypeName("CHECKBOX_GROUP")
    data class CheckboxGroupAnswer(
        override val questionId: String,
        override val answer: List<CheckboxGroupAnswerContent>,
    ) : AnsweredQuestion<List<CheckboxGroupAnswerContent>>(QuestionType.CHECKBOX_GROUP) {
        override fun isStructurallyValid(question: Question): Boolean {
            if (question !is Question.CheckboxGroupQuestion) return false

            return answer.all { selected -> question.options.any { it.id == selected.optionId } }
        }
    }

    @JsonTypeName("RADIO_BUTTON_GROUP")
    data class RadioButtonGroupAnswer(
        override val questionId: String,
        override val answer: String?,
    ) : AnsweredQuestion<String?>(QuestionType.RADIO_BUTTON_GROUP) {
        override fun isStructurallyValid(question: Question): Boolean {
            if (question !is Question.RadioButtonGroupQuestion) return false

            return answer == null || question.options.any { it.id == answer }
        }
    }

    @JsonTypeName("STATIC_TEXT_DISPLAY")
    data class StaticTextDisplayAnswer(
        override val questionId: String,
        override val answer: Nothing?,
    ) : AnsweredQuestion<Nothing?>(QuestionType.STATIC_TEXT_DISPLAY) {
        override fun isStructurallyValid(question: Question): Boolean {
            return question is Question.StaticTextDisplayQuestion
        }
    }

    @JsonTypeName("DATE")
    data class DateAnswer(override val questionId: String, override val answer: LocalDate?) :
        AnsweredQuestion<LocalDate?>(QuestionType.DATE) {
        override fun isStructurallyValid(question: Question): Boolean {
            return question is Question.DateQuestion
        }
    }

    @JsonTypeName("GROUPED_TEXT_FIELDS")
    data class GroupedTextFieldsAnswer(
        override val questionId: String,
        override val answer: List<List<String>>,
    ) : AnsweredQuestion<List<List<String>>>(QuestionType.GROUPED_TEXT_FIELDS) {
        override fun isStructurallyValid(question: Question): Boolean {
            if (question !is Question.GroupedTextFieldsQuestion) return false
            if (answer.isEmpty()) return false
            if (!question.allowMultipleRows && answer.size > 1) return false
            return answer.all { row -> row.size == question.fieldLabels.size }
        }
    }
}

@Json
data class DocumentContent(val answers: List<AnsweredQuestion<*>>) {
    init {
        // input sanity check since list element nullability is not fully guaranteed in jackson
        @Suppress("SENSELESS_COMPARISON")
        if (answers.any { it == null }) error("Document content must not contain null answers")
    }

    override fun toString(): String = "**REDACTED**"
}

enum class DocumentStatus(val employeeEditable: Boolean, val citizenEditable: Boolean) :
    DatabaseEnum {
    DRAFT(employeeEditable = true, citizenEditable = false),
    PREPARED(employeeEditable = true, citizenEditable = false),
    CITIZEN_DRAFT(employeeEditable = false, citizenEditable = true),
    DECISION_PROPOSAL(employeeEditable = false, citizenEditable = false),
    COMPLETED(employeeEditable = false, citizenEditable = false);

    override val sqlType: String = "child_document_status"
}

enum class ChildDocumentNotificationType {
    BASIC_DOCUMENT,
    EDITABLE_DOCUMENT,
    DECISION_DOCUMENT,
}

enum class ChildDocumentDecisionStatus : DatabaseEnum {
    ACCEPTED,
    REJECTED,
    ANNULLED;

    override val sqlType: String = "child_document_decision_status"
}

// union of DocumentStatus and ChildDocumentDecisionStatus
enum class ChildDocumentOrDecisionStatus {
    DRAFT,
    PREPARED,
    CITIZEN_DRAFT,
    DECISION_PROPOSAL,
    COMPLETED,
    ACCEPTED,
    REJECTED,
    ANNULLED;

    fun asDocumentStatus(): DocumentStatus? =
        when (this) {
            DRAFT -> DocumentStatus.DRAFT
            PREPARED -> DocumentStatus.PREPARED
            CITIZEN_DRAFT -> DocumentStatus.CITIZEN_DRAFT
            DECISION_PROPOSAL -> DocumentStatus.DECISION_PROPOSAL
            COMPLETED -> DocumentStatus.COMPLETED
            else -> null
        }

    fun asDecisionStatus(): ChildDocumentDecisionStatus? =
        when (this) {
            ACCEPTED -> ChildDocumentDecisionStatus.ACCEPTED
            REJECTED -> ChildDocumentDecisionStatus.REJECTED
            ANNULLED -> ChildDocumentDecisionStatus.ANNULLED
            else -> null
        }
}

data class ChildDocumentDecision(
    @PropagateNull val id: ChildDocumentDecisionId,
    val status: ChildDocumentDecisionStatus,
    val createdAt: HelsinkiDateTime,
    val validity: DateRange?,
    val decisionNumber: Int,
    val daycareName: String?,
    val annulmentReason: String,
)

data class ChildDocumentSummary(
    val id: ChildDocumentId,
    val status: DocumentStatus,
    val type: ChildDocumentType,
    val templateId: DocumentTemplateId,
    val templateName: String,
    val childFirstName: String,
    val childLastName: String,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: String,
    val publishedAt: HelsinkiDateTime?,
    val publishedBy: String?,
    val answeredAt: HelsinkiDateTime?,
    @Nested("answered_by") val answeredBy: EvakaUser?,
    @Nested("decision_maker") val decisionMaker: EvakaUser? = null,
    @Nested("decision") val decision: ChildDocumentDecision? = null,
)

data class ChildBasics(
    val id: PersonId,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: LocalDate?,
)

data class ChildDocumentDetails(
    val id: ChildDocumentId,
    val status: DocumentStatus,
    val modifiedAt: HelsinkiDateTime,
    val publishedAt: HelsinkiDateTime?,
    val archivedAt: HelsinkiDateTime?,
    val pdfAvailable: Boolean,
    @Json val content: DocumentContent,
    val contentVersion: Int,
    @Json val publishedContent: DocumentContent?,
    @Nested("child") val child: ChildBasics,
    @Nested("template") val template: DocumentTemplate,
    val decisionMaker: EmployeeId? = null,
    @Nested("decision") val decision: ChildDocumentDecision? = null,
)

/** Identifies the case a document belongs to, and whether that case is still open. */
data class ChildDocumentCaseProcess(val caseIdentifier: String, val closed: Boolean)

data class ChildDocumentWithPermittedActions(
    val data: ChildDocumentDetails,
    val permittedActions: Set<Action.ChildDocument>,
    val caseProcess: ChildDocumentCaseProcess?,
)

data class ChildDocumentCreateRequest(val childId: PersonId, val templateId: DocumentTemplateId)

data class ChildDocumentDecisionCreateRequest(
    val childId: PersonId,
    val templateId: DocumentTemplateId,
    /** Existing case process to add the decision to, or null to start a new one. */
    val caseProcessId: CaseProcessId?,
)

data class ChildDocumentsCreateRequest(
    val childIds: Set<ChildId>,
    val templateId: DocumentTemplateId,
)

data class AcceptedChildDecisions(
    val id: ChildDocumentDecisionId,
    val templateId: DocumentTemplateId,
    val templateName: String,
    val validity: DateRange,
)
