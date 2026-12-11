// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.messaging

import evaka.core.shared.MessageAccountId
import evaka.core.shared.MessageDraftId
import evaka.core.shared.db.Database
import evaka.core.shared.db.Predicate
import evaka.core.shared.domain.HelsinkiDateTime

fun Database.Read.getDrafts(
    accountId: MessageAccountId,
    accountAccessLimit: AccountAccessLimit = AccountAccessLimit.NoFurtherLimit,
): List<DraftContent> {
    val accountAccessPredicate =
        if (accountAccessLimit is AccountAccessLimit.AvailableFrom)
            Predicate { where("$it.modified_at >= ${bind(accountAccessLimit.date)}") }
        else Predicate.alwaysTrue()

    return createQuery {
        sql(
            """
SELECT
	id,
	created_at,
	updated_at,
	account_id,
	title,
	content,
	coalesce(content_annotations, '[]'::jsonb) AS content_annotations,
	recipient_names,
	type,
	urgent,
	sensitive,
	modified_at,
	recipients,
    (SELECT coalesce(jsonb_agg(jsonb_build_object(
            'id', id,
            'name', name,
            'contentType', content_type
        )), '[]'::jsonb) FROM (
        SELECT id, name, content_type
        FROM attachment a
        WHERE a.message_draft_id = draft.id
        ORDER BY a.created_at
    ) s) AS attachments
FROM message_draft draft
WHERE draft.account_id = ${bind(accountId)} AND
    ${predicate(accountAccessPredicate.forTable("draft"))}
ORDER BY draft.created_at DESC
""",
        )
    }
        .toList<DraftContent>()
}

fun Database.Transaction.initDraft(
    accountId: MessageAccountId,
    now: HelsinkiDateTime = HelsinkiDateTime.now(),
): MessageDraftId {
    return createQuery {
        sql(
            """
INSERT INTO message_draft (account_id, modified_at)
VALUES (${bind(accountId)}, ${bind(now)})
RETURNING id
""",
        )
    }
        .exactlyOne<MessageDraftId>()
}

fun Database.Transaction.updateDraft(
    accountId: MessageAccountId,
    id: MessageDraftId,
    draft: UpdatableDraftContent,
    now: HelsinkiDateTime,
) {
    validateContentAnnotations(draft.content, draft.contentAnnotations)
    createUpdate {
        sql(
            """
UPDATE message_draft
SET
    account_id = ${bind(accountId)},
    title = ${bind(draft.title)},
    content = ${bind(draft.content)},
    content_annotations = ${bindJson(draft.contentAnnotations.takeIf { it.isNotEmpty() })},
    urgent = ${bind(draft.urgent)},
    sensitive = ${bind(draft.sensitive)},
    type = ${bind(draft.type)},
    recipients = ${bindJson(draft.recipients)},
    recipient_names = ${bind(draft.recipientNames)},
    modified_at = ${bind(now)}
WHERE id = ${bind(id)}
""",
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.deleteDraft(accountId: MessageAccountId, draftId: MessageDraftId) {
    createUpdate {
        sql(
            "DELETE FROM message_draft WHERE id = ${bind(draftId)} AND account_id = ${bind(accountId)}",
        )
    }
        .execute()
}
