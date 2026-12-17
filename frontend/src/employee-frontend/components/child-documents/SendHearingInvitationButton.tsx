// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useState } from 'react'

import { useBoolean } from 'lib-common/form/hooks'
import type {
  ChildDocumentDetails,
  DocumentStatus
} from 'lib-common/generated/api-types/document'
import type { ChildDocumentId } from 'lib-common/generated/api-types/shared'
import { useQueryResult } from 'lib-common/query'
import { Button } from 'lib-components/atoms/buttons/Button'
import Checkbox from 'lib-components/atoms/form/Checkbox'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { MutateFormModal } from 'lib-components/molecules/modals/FormModal'
import { P } from 'lib-components/typography'

import { useTranslation } from '../../state/i18n'
import { renderResult } from '../async-rendering'
import {
  childDocumentAttachmentsQuery,
  childDocumentNextStatusMutation
} from '../child-information/queries'

import { AttachmentLink } from './ChildDocumentAttachments'

export default React.memo(function SendHearingInvitationButton({
  document,
  newStatus
}: {
  document: ChildDocumentDetails
  newStatus: DocumentStatus
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.editor.sendHearingInvitation
  const [confirming, { on: openConfirmation, off: closeConfirmation }] =
    useBoolean(false)
  const [understood, setUnderstood] = useState(false)

  return (
    <>
      <Button
        primary
        text={t.button}
        onClick={openConfirmation}
        data-qa="next-status-button"
      />
      {confirming && (
        <MutateFormModal
          title={t.confirmTitle}
          text={t.confirmText}
          resolveMutation={childDocumentNextStatusMutation}
          resolveAction={() => ({
            documentId: document.id,
            childId: document.child.id,
            body: { newStatus }
          })}
          resolveLabel={i18n.common.send}
          resolveDisabled={!understood}
          onSuccess={closeConfirmation}
          rejectAction={() => {
            closeConfirmation()
            setUnderstood(false)
          }}
          rejectLabel={i18n.common.cancel}
        >
          <FixedSpaceColumn $spacing="XL">
            {document.template.attachmentsAllowed && (
              <AttachmentsSentWithInvitation documentId={document.id} />
            )}
            <FixedSpaceRow $justifyContent="center">
              <Checkbox
                label={t.extraConfirm}
                checked={understood}
                onChange={setUnderstood}
                data-qa="modal-extra-confirmation"
              />
            </FixedSpaceRow>
          </FixedSpaceColumn>
        </MutateFormModal>
      )}
    </>
  )
})

const AttachmentsSentWithInvitation = React.memo(
  function AttachmentsSentWithInvitation({
    documentId
  }: {
    documentId: ChildDocumentId
  }) {
    const { i18n } = useTranslation()
    const t = i18n.childInformation.childDocuments.editor.sendHearingInvitation
    const attachmentsResult = useQueryResult(
      childDocumentAttachmentsQuery({ documentId })
    )
    return renderResult(attachmentsResult, (attachments) =>
      attachments.length === 0 ? (
        <InfoBox
          title={t.noAttachmentsTitle}
          message={t.noAttachmentsMessage}
          noMargin
          data-qa="hearing-invitation-no-attachments"
        />
      ) : (
        <FixedSpaceColumn
          $alignItems="center"
          $spacing="s"
          data-qa="hearing-invitation-attachments"
        >
          <P $centered $noMargin>
            {t.attachments(attachments.length)}
          </P>
          {attachments.map((attachment) => (
            <AttachmentLink
              key={attachment.data.versionId}
              documentId={documentId}
              attachment={attachment}
            />
          ))}
        </FixedSpaceColumn>
      )
    )
  }
)
