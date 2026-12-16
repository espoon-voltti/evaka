// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useState } from 'react'
import styled from 'styled-components'

import type {
  ChildDocumentAttachmentCandidate,
  ChildDocumentAttachmentWithPermission,
  ChildDocumentDetails
} from 'lib-common/generated/api-types/document'
import type { ChildDocumentId } from 'lib-common/generated/api-types/shared'
import { useMutationResult, useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import AddButton from 'lib-components/atoms/buttons/AddButton'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { cancelMutation } from 'lib-components/atoms/buttons/MutateButton'
import Select from 'lib-components/atoms/dropdowns/Select'
import { ContentArea } from 'lib-components/layout/Container'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { AlertBox } from 'lib-components/molecules/MessageBoxes'
import { MutateFormModal } from 'lib-components/molecules/modals/FormModal'
import { H2, InformationText, Label } from 'lib-components/typography'
import { faExclamationTriangle, faPaperclip, faTrash } from 'lib-icons'

import { downloadChildDocumentAttachment } from '../../generated/api-clients/document'
import { useTranslation } from '../../state/i18n'
import { renderResult } from '../async-rendering'
import {
  childDocumentAttachmentCandidatesQuery,
  childDocumentAttachmentsQuery,
  createChildDocumentAttachmentMutation,
  deleteChildDocumentAttachmentMutation
} from '../child-information/queries'

export const AttachmentLink = React.memo(function AttachmentLink({
  documentId,
  attachment
}: {
  documentId: ChildDocumentId
  attachment: ChildDocumentAttachmentWithPermission
}) {
  const { i18n } = useTranslation()
  const { data, canDownload } = attachment
  const name = (
    <>
      <FontAwesomeIcon icon={faPaperclip} />
      <span data-qa="attachment-name">{data.templateName}</span>
    </>
  )
  return (
    <FixedSpaceRow $spacing="xs" $alignItems="center">
      {canDownload && data.pdfAvailable ? (
        <a
          href={downloadChildDocumentAttachment({
            documentId,
            versionId: data.versionId
          }).url.toString()}
          target="_blank"
          rel="noreferrer"
          data-qa="attachment-link"
        >
          <FixedSpaceRow $spacing="xs" $alignItems="center">
            {name}
          </FixedSpaceRow>
        </a>
      ) : (
        name
      )}
      <Details data-qa="attachment-published">
        (
        {i18n.childInformation.childDocuments.attachments.published(
          data.publishedAt.toLocalDate().format()
        )}
        )
      </Details>
    </FixedSpaceRow>
  )
})

/**
 * The document's attachments in a content area of their own. In edit mode they can be added and
 * removed, otherwise the area is shown only when there are attachments.
 */
export default React.memo(function ChildDocumentAttachments({
  document,
  editable
}: {
  document: ChildDocumentDetails
  editable: boolean
}) {
  const attachmentsResult = useQueryResult(
    childDocumentAttachmentsQuery({ documentId: document.id })
  )
  return renderResult(attachmentsResult, (attachments) =>
    editable || attachments.length > 0 ? (
      <AttachmentList
        document={document}
        attachments={attachments}
        editable={editable}
      />
    ) : null
  )
})

const AttachmentList = React.memo(function AttachmentList({
  document,
  attachments,
  editable
}: {
  document: ChildDocumentDetails
  attachments: ChildDocumentAttachmentWithPermission[]
  editable: boolean
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.attachments
  const [adding, setAdding] = useState(false)
  const { mutateAsync: deleteAttachment, isPending: deleting } =
    useMutationResult(deleteChildDocumentAttachmentMutation)

  return (
    <ContentArea $opaque data-qa="document-attachments">
      <FixedSpaceColumn $spacing="s">
        <H2 $noMargin>{t.title}</H2>
        {editable && <InformationText>{t.info}</InformationText>}
        {attachments.length === 0 && (
          <InformationText data-qa="no-attachments">
            {t.noAttachments}
          </InformationText>
        )}
        {attachments.map((attachment) => (
          <FixedSpaceColumn
            key={attachment.data.versionId}
            $spacing="xxs"
            data-qa="document-attachment"
          >
            <FixedSpaceRow $alignItems="center" $spacing="s">
              <AttachmentLink
                documentId={document.id}
                attachment={attachment}
              />
              {editable && (
                <IconOnlyButton
                  icon={faTrash}
                  aria-label={t.remove}
                  disabled={deleting}
                  onClick={() =>
                    void deleteAttachment({
                      childId: document.child.id,
                      documentId: document.id,
                      attachedDocumentId: attachment.data.attachedDocumentId
                    })
                  }
                  data-qa="remove-attachment"
                />
              )}
            </FixedSpaceRow>
            {editable &&
              attachment.data.attachedDocumentHasUnpublishedChanges && (
                <Warning data-qa="attachment-unpublished-changes">
                  <FontAwesomeIcon
                    icon={faExclamationTriangle}
                    color={colors.status.warning}
                  />{' '}
                  {t.unpublishedChanges}
                </Warning>
              )}
          </FixedSpaceColumn>
        ))}
        {editable && (
          <AddButton
            text={t.add}
            onClick={() => setAdding(true)}
            data-qa="add-attachment"
          />
        )}
      </FixedSpaceColumn>
      {adding && (
        <AddAttachmentModal
          document={document}
          onClose={() => setAdding(false)}
        />
      )}
    </ContentArea>
  )
})

const AddAttachmentModal = React.memo(function AddAttachmentModal({
  document,
  onClose
}: {
  document: ChildDocumentDetails
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.attachments
  const candidatesResult = useQueryResult(
    childDocumentAttachmentCandidatesQuery({ documentId: document.id })
  )
  const [selected, setSelected] =
    useState<ChildDocumentAttachmentCandidate | null>(null)

  return (
    <MutateFormModal
      title={t.add}
      resolveMutation={createChildDocumentAttachmentMutation}
      resolveAction={() =>
        selected
          ? {
              childId: document.child.id,
              documentId: document.id,
              body: { attachedDocumentId: selected.id }
            }
          : cancelMutation
      }
      resolveLabel={t.add}
      resolveDisabled={selected === null}
      onSuccess={onClose}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      data-qa="add-attachment-modal"
    >
      {renderResult(candidatesResult, (candidates) =>
        candidates.length === 0 ? (
          <InformationText data-qa="no-attachment-candidates">
            {t.noCandidates}
          </InformationText>
        ) : (
          <FixedSpaceColumn>
            <Label>{t.select}</Label>
            <Select
              items={candidates}
              selectedItem={selected}
              onChange={setSelected}
              getItemValue={(candidate) => candidate.id}
              getItemLabel={(candidate) =>
                `${candidate.templateName}, ${t.published(candidate.publishedAt.toLocalDate().format())}`
              }
              placeholder={i18n.common.select}
              data-qa="attachment-select"
            />
            {selected?.hasUnpublishedChanges && (
              <AlertBox message={t.unpublishedChanges} noMargin />
            )}
          </FixedSpaceColumn>
        )
      )}
    </MutateFormModal>
  )
})

const Details = styled.span`
  color: ${colors.grayscale.g70};
`

const Warning = styled.div`
  font-size: 0.9em;
`
