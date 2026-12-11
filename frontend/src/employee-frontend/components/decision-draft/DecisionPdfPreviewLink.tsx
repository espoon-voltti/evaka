// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'

import type { DecisionDraft } from 'lib-common/generated/api-types/decision'
import type { ApplicationId } from 'lib-common/generated/api-types/shared'
import Tooltip from 'lib-components/atoms/Tooltip'
import { Button } from 'lib-components/atoms/buttons/Button'
import { InlineExternalLinkButton } from 'lib-components/atoms/buttons/InlineLinkButton'
import { faFilePdf } from 'lib-icons'

import { previewDecisionDraftPdf } from '../../generated/api-clients/application'
import { useTranslation } from '../../state/i18n'

interface Props {
  applicationId: ApplicationId
  decision: DecisionDraft
  hasUnsavedChanges: boolean
}

export default React.memo(function DecisionPdfPreviewLink({
  applicationId,
  decision,
  hasUnsavedChanges
}: Props) {
  const { i18n } = useTranslation()
  return (
    <Tooltip
      tooltip={
        hasUnsavedChanges ? i18n.decisionDraft.previewPdfSaveFirst : undefined
      }
      data-qa={`preview-pdf-tooltip-${decision.type}`}
    >
      {hasUnsavedChanges ? (
        <Button
          appearance="inline"
          icon={faFilePdf}
          text={i18n.decisionDraft.previewPdf}
          disabled
          data-qa={`preview-pdf-${decision.type}`}
        />
      ) : (
        <InlineExternalLinkButton
          href={previewDecisionDraftPdf({
            applicationId,
            decisionId: decision.id
          }).url.toString()}
          icon={faFilePdf}
          text={i18n.decisionDraft.previewPdf}
          data-qa={`preview-pdf-${decision.type}`}
        />
      )}
    </Tooltip>
  )
})
