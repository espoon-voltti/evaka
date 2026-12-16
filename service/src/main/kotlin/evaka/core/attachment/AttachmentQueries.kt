// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.attachment

import evaka.core.application.ApplicationAttachmentType
import evaka.core.shared.ApplicationId
import evaka.core.shared.AttachmentId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.FeeAlterationId
import evaka.core.shared.Id
import evaka.core.shared.IncomeId
import evaka.core.shared.IncomeStatementId
import evaka.core.shared.InvoiceId
import evaka.core.shared.MessageContentId
import evaka.core.shared.MessageDraftId
import evaka.core.shared.PedagogicalDocumentId
import evaka.core.shared.PersonId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.HelsinkiDateTime
import kotlin.reflect.full.declaredMemberProperties

data class AttachmentForeignKeys(
    val applicationId: ApplicationId?,
    val feeAlterationId: FeeAlterationId?,
    val incomeId: IncomeId?,
    val incomeStatementId: IncomeStatementId?,
    val invoiceId: InvoiceId?,
    val messageContentId: MessageContentId?,
    val messageDraftId: MessageDraftId?,
    val pedagogicalDocumentId: PedagogicalDocumentId?,
) {
    constructor(
        parent: AttachmentParent,
    ) : this(
        applicationId = (parent as? AttachmentParent.Application)?.applicationId,
        feeAlterationId = (parent as? AttachmentParent.FeeAlteration)?.feeAlterationId,
        incomeId = (parent as? AttachmentParent.Income)?.incomeId,
        incomeStatementId = (parent as? AttachmentParent.IncomeStatement)?.incomeStatementId,
        invoiceId = (parent as? AttachmentParent.Invoice)?.invoiceId,
        messageContentId = (parent as? AttachmentParent.MessageContent)?.messageContentId,
        messageDraftId = (parent as? AttachmentParent.MessageDraft)?.draftId,
        pedagogicalDocumentId =
            (parent as? AttachmentParent.PedagogicalDocument)?.pedagogicalDocumentId,
    )

    init {
        require(allIds().filterNotNull().size <= 1) { "Expected 0-1 ids, got $this" }
    }

    private fun allIds(): List<Id<*>?> =
        listOf(
            applicationId,
            feeAlterationId,
            incomeId,
            incomeStatementId,
            invoiceId,
            messageContentId,
            messageDraftId,
            pedagogicalDocumentId,
        )

    fun parent(): AttachmentParent =
        when {
            applicationId != null -> {
                AttachmentParent.Application(applicationId)
            }

            feeAlterationId != null -> {
                AttachmentParent.FeeAlteration(feeAlterationId)
            }

            incomeId != null -> {
                AttachmentParent.Income(incomeId)
            }

            incomeStatementId != null -> {
                AttachmentParent.IncomeStatement(incomeStatementId)
            }

            invoiceId != null -> {
                AttachmentParent.Invoice(invoiceId)
            }

            messageContentId != null -> {
                AttachmentParent.MessageContent(messageContentId)
            }

            messageDraftId != null -> {
                AttachmentParent.MessageDraft(messageDraftId)
            }

            pedagogicalDocumentId != null -> {
                AttachmentParent.PedagogicalDocument(pedagogicalDocumentId)
            }

            allIds().all { it == null } -> {
                AttachmentParent.None
            }

            else -> {
                error("Unhandled AttachmentParent type")
            }
        }

    companion object {
        val idFieldCount = AttachmentForeignKeys(AttachmentParent.None).allIds().size

        init {
            check(AttachmentForeignKeys::class.declaredMemberProperties.size == idFieldCount) {
                "AttachmentForeignKeys.allIds() must include all id fields"
            }
        }
    }
}

fun <T : Enum<T>> Database.Transaction.insertAttachment(
    user: AuthenticatedUser,
    now: HelsinkiDateTime,
    name: String,
    contentType: String,
    attachTo: AttachmentParent,
    type: T?,
): AttachmentId {
    check(AttachmentForeignKeys.idFieldCount == 8) {
        "Unexpected AttachmentForeignKeys field count"
    }
    require(attachTo !is AttachmentParent.MessageContent) { "attachments are saved via draft" }

    val fk = AttachmentForeignKeys(attachTo)
    return this.createUpdate {
            sql(
                """
INSERT INTO attachment (
    created_at,
    name,
    content_type,
    application_id,
    fee_alteration_id,
    income_id,
    income_statement_id,
    invoice_id,
    message_draft_id,
    pedagogical_document_id,
    uploaded_by,
    type
)
VALUES (
    ${bind(now)},
    ${bind(name)},
    ${bind(contentType)},
    ${bind(fk.applicationId)},
    ${bind(fk.feeAlterationId)},
    ${bind(fk.incomeId)},
    ${bind(fk.incomeStatementId)},
    ${bind(fk.invoiceId)},
    ${bind(fk.messageDraftId)},
    ${bind(fk.pedagogicalDocumentId)},
    ${bind(user.evakaUserId)},
    ${bind(type?.name ?: "")}
)
RETURNING id
""",
            )
        }
        .executeAndReturnGeneratedKeys()
        .exactlyOne<AttachmentId>()
}

fun Database.Read.getAttachment(id: AttachmentId): Pair<Attachment, AttachmentParent>? =
    createQuery {
        check(AttachmentForeignKeys.idFieldCount == 8) {
            "Unexpected AttachmentForeignKeys field count"
        }
        sql(
            """
        SELECT
            id, name, content_type,
            application_id,
            fee_alteration_id,
            income_id,
            income_statement_id,
            invoice_id,
            message_content_id,
            message_draft_id,
            pedagogical_document_id
        FROM attachment
        WHERE id = ${bind(id)}
        """,
        )
    }
    .exactlyOneOrNull {
        Pair(
            Attachment(
                id = column("id"),
                name = column("name"),
                contentType = column("content_type"),
            ),
            row<AttachmentForeignKeys>().parent(),
        )
    }

fun Database.Read.getAttachmentPersonIds(id: AttachmentId): List<PersonId> = createQuery {
    check(AttachmentForeignKeys.idFieldCount == 8) {
        "Unexpected AttachmentForeignKeys field count"
    }
    sql(
        """
SELECT persons.person_id
FROM attachment
LEFT JOIN application ON application.id = attachment.application_id
LEFT JOIN fee_alteration ON fee_alteration.id = attachment.fee_alteration_id
LEFT JOIN income ON income.id = attachment.income_id
LEFT JOIN income_statement ON income_statement.id = attachment.income_statement_id
LEFT JOIN invoice ON invoice.id = attachment.invoice_id
LEFT JOIN pedagogical_document ON pedagogical_document.id = attachment.pedagogical_document_id
CROSS JOIN LATERAL unnest(
    ARRAY[
        application.child_id,
        application.guardian_id,
        fee_alteration.person_id,
        income.person_id,
        income_statement.person_id,
        invoice.head_of_family,
        invoice.codebtor,
        pedagogical_document.child_id
    ]
) AS persons(person_id)
WHERE attachment.id = ${bind(id)} AND persons.person_id IS NOT NULL
""",
    )
}
    .toList()

@IgnorableReturnValue
fun Database.Transaction.dissociateAttachmentsByApplicationAndType(
    applicationId: ApplicationId,
    type: ApplicationAttachmentType,
    userId: EvakaUserId,
): List<AttachmentId> = createQuery {
    sql(
        """
UPDATE attachment
SET application_id = NULL
WHERE application_id = ${bind(applicationId)} 
AND type = ${bind(type)} 
AND uploaded_by = ${bind(userId)}
RETURNING id
""",
    )
}
    .toList()

/** Changes the parent of *all attachments* that match the given predicate */
private fun Database.Transaction.changeParent(
    newParent: AttachmentParent,
    predicate: Predicate,
): Int = createUpdate {
    val fks = AttachmentForeignKeys(newParent)
    check(AttachmentForeignKeys.idFieldCount == 8) {
        "Unexpected AttachmentForeignKeys field count"
    }
    sql(
        """
UPDATE attachment
SET
    application_id = ${bind(fks.applicationId)},
    fee_alteration_id = ${bind(fks.feeAlterationId)},
    income_id = ${bind(fks.incomeId)},
    income_statement_id = ${bind(fks.incomeStatementId)},
    invoice_id = ${bind(fks.invoiceId)},
    message_content_id = ${bind(fks.messageContentId)},
    message_draft_id = ${bind(fks.messageDraftId)},
    pedagogical_document_id = ${bind(fks.pedagogicalDocumentId)}
WHERE ${predicate(predicate.forTable("attachment"))}
""",
    )
}
    .executeAndReturnCount()

/**
 * Associates *orphan* attachments with a new parent.
 *
 * If any of the given attachments is not found or already has a parent, this function fails with an
 * error.
 */
fun Database.Transaction.associateOrphanAttachments(
    uploadedBy: EvakaUserId,
    newParent: AttachmentParent,
    attachments: Collection<AttachmentId>,
) {
    val isOrphan = AttachmentParent.None.toPredicate()
    val numRows =
        changeParent(
            newParent = newParent,
            Predicate {
                    where(
                        "$it.uploaded_by = ${bind(uploadedBy)} AND $it.id = ANY(${bind(attachments)})",
                    )
                }
                .and(isOrphan),
        )
    if (numRows != attachments.size) {
        throw BadRequest("Cannot associate all requested attachments")
    }
}

/** Dissociates all attachments from the given parent, so that they become orphans. */
@IgnorableReturnValue
fun Database.Transaction.dissociateAttachmentsOfParent(
    uploadedBy: EvakaUserId,
    parent: AttachmentParent,
): Int =
    changeParent(
        newParent = AttachmentParent.None,
        Predicate { where("$it.uploaded_by = ${bind(uploadedBy)}") }.and(parent.toPredicate()),
    )

private fun AttachmentParent.toPredicate() = Predicate {
    check(AttachmentForeignKeys.idFieldCount == 8) {
        "Unexpected AttachmentForeignKeys field count"
    }
    when (this@toPredicate) {
        is AttachmentParent.Application -> {
            where("$it.application_id = ${bind(applicationId)}")
        }

        is AttachmentParent.FeeAlteration -> {
            where("$it.fee_alteration_id = ${bind(feeAlterationId)}")
        }

        is AttachmentParent.Income -> {
            where("$it.income_id = ${bind(incomeId)}")
        }

        is AttachmentParent.IncomeStatement -> {
            where("$it.income_statement_id = ${bind(incomeStatementId)}")
        }

        is AttachmentParent.Invoice -> {
            where("$it.invoice_id = ${bind(invoiceId)}")
        }

        is AttachmentParent.MessageContent -> {
            where("$it.message_content_id = ${bind(messageContentId)}")
        }

        is AttachmentParent.MessageDraft -> {
            where("$it.message_draft_id = ${bind(draftId)}")
        }

        is AttachmentParent.PedagogicalDocument -> {
            where("$it.pedagogical_document_id = ${bind(pedagogicalDocumentId)}")
        }

        is AttachmentParent.None -> {
            where(
                """
$it.application_id IS NULL
AND $it.fee_alteration_id IS NULL
AND $it.income_id IS NULL
AND $it.income_statement_id IS NULL
AND $it.invoice_id IS NULL
AND $it.message_content_id IS NULL
AND $it.message_draft_id IS NULL
AND $it.pedagogical_document_id IS NULL
""",
            )
        }
    }
}

fun Database.Read.userAttachmentCount(userId: EvakaUserId, parent: AttachmentParent): Int =
    createQuery {
        sql(
            """
SELECT count(*)
FROM attachment
WHERE uploaded_by = ${bind(userId)}
AND ${predicate(parent.toPredicate().forTable("attachment"))}
""",
        )
    }
    .exactlyOne<Int>()

fun Database.Read.getOrphanAttachments(olderThan: HelsinkiDateTime): List<AttachmentId> =
    createQuery {
        sql(
            """
SELECT id
FROM attachment
WHERE created_at < ${bind(olderThan)}
AND ${predicate(AttachmentParent.None.toPredicate().forTable("attachment"))}
""",
        )
    }
    .toList()
