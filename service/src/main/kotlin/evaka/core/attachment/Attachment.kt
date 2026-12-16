// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.attachment

import evaka.core.AuditContext
import evaka.core.shared.ApplicationId
import evaka.core.shared.AttachmentId
import evaka.core.shared.FeeAlterationId
import evaka.core.shared.IncomeId
import evaka.core.shared.IncomeStatementId
import evaka.core.shared.InvoiceId
import evaka.core.shared.MessageContentId
import evaka.core.shared.MessageDraftId
import evaka.core.shared.PedagogicalDocumentId

/*
If you add a new parent type, remember to:
- add a foreign key constraint with ON DELETE SET NULL for the new id column
- update the check constraint to include the new id column
- update the orphan index to include the new id column in the WHERE condition
- add a *partial index* for the new id column
- update the orphan attachment deletion scheduled job so that it looks at the new id
 */
sealed class AttachmentParent {
    data class Application(val applicationId: ApplicationId) : AttachmentParent()

    data class IncomeStatement(val incomeStatementId: IncomeStatementId) : AttachmentParent()

    data class Income(val incomeId: IncomeId) : AttachmentParent()

    data class MessageDraft(val draftId: MessageDraftId) : AttachmentParent()

    data class MessageContent(val messageContentId: MessageContentId) : AttachmentParent()

    data class PedagogicalDocument(val pedagogicalDocumentId: PedagogicalDocumentId) :
        AttachmentParent()

    data class FeeAlteration(val feeAlterationId: FeeAlterationId) : AttachmentParent()

    data class Invoice(val invoiceId: InvoiceId) : AttachmentParent()

    data object None : AttachmentParent()
}

data class Attachment(val id: AttachmentId, val name: String, val contentType: String)

@IgnorableReturnValue
fun AuditContext.add(parent: AttachmentParent): AuditContext =
    when (parent) {
        is AttachmentParent.Application -> add(parent.applicationId)
        is AttachmentParent.FeeAlteration -> add(parent.feeAlterationId)
        is AttachmentParent.Income -> add(parent.incomeId)
        is AttachmentParent.IncomeStatement -> add(parent.incomeStatementId)
        is AttachmentParent.Invoice -> add(parent.invoiceId)
        is AttachmentParent.MessageContent -> add(parent.messageContentId)
        is AttachmentParent.MessageDraft -> add(parent.draftId)
        is AttachmentParent.PedagogicalDocument -> add(parent.pedagogicalDocumentId)
        is AttachmentParent.None -> this
    }
