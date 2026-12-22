// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'

import type {
  DecisionDraftUpdate,
  DecisionType
} from 'lib-common/generated/api-types/decision'
import type { ApplicationId } from 'lib-common/generated/api-types/shared'
import { Button } from 'lib-components/atoms/buttons/Button'
import { InlineExternalLinkButton } from 'lib-components/atoms/buttons/InlineLinkButton'
import { faFilePdf } from 'lib-icons'

import { previewDecisionDraftPdf } from '../../generated/api-clients/application'
import { useTranslation } from '../../state/i18n'

interface Props {
  applicationId: ApplicationId
  type: DecisionType
  draft: DecisionDraftUpdate
}

export default React.memo(function DecisionPdfPreviewLink({
  applicationId,
  type,
  draft
}: Props) {
  const { i18n } = useTranslation()
  return draft.planned ? (
    <InlineExternalLinkButton
      href={previewDecisionDraftPdf({
        applicationId,
        decisionId: draft.id,
        unitId: draft.unitId,
        startDate: draft.startDate,
        endDate: draft.endDate,
        individualReasoningIds: draft.individualReasoningIds
      }).url.toString()}
      newTab
      icon={faFilePdf}
      text={i18n.decisionDraft.previewPdf}
      data-qa={`preview-pdf-${type}`}
    />
  ) : (
    <Button
      appearance="inline"
      icon={faFilePdf}
      text={i18n.decisionDraft.previewPdf}
      disabled
      data-qa={`preview-pdf-${type}`}
    />
  )
})
