// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useMemo } from 'react'
import styled from 'styled-components'
import { Link } from 'wouter'

import type DateRange from 'lib-common/date-range'
import { openEndedLocalDateRange } from 'lib-common/form/fields'
import { required } from 'lib-common/form/form'
import { useForm } from 'lib-common/form/hooks'
import type { DocumentTemplateSummary } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateId } from 'lib-common/generated/api-types/shared'
import { useMutationResult } from 'lib-common/query'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { Table, Td, Tr } from 'lib-components/layout/Table'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import {
  faCheck,
  faCopy,
  faFileExport,
  faPen,
  faTimes,
  faTrash
} from 'lib-icons'

import { exportTemplate } from '../../../generated/api-clients/document'
import { useTranslation } from '../../../state/i18n'
import {
  deleteDocumentTemplateMutation,
  updateDocumentTemplateValidityMutation
} from '../queries'

const validityForm = required(openEndedLocalDateRange())

const ValidityEditor = React.memo(function ValidityEditor({
  id,
  validity,
  onClose
}: {
  id: DocumentTemplateId
  validity: DateRange
  onClose: () => void
}) {
  const { i18n, lang } = useTranslation()
  const { mutateAsync: updateDocumentTemplateValidity, isIdle } =
    useMutationResult(updateDocumentTemplateValidityMutation)
  const form = useForm(
    validityForm,
    () => openEndedLocalDateRange.fromRange(validity),
    i18n.validationErrors
  )

  return (
    <FixedSpaceRow $alignItems="center">
      <DateRangePickerF bind={form} locale={lang} />
      <IconOnlyButton
        icon={faCheck}
        aria-label={i18n.common.save}
        onClick={async () => {
          const result = await updateDocumentTemplateValidity({
            templateId: id,
            body: form.value()
          })
          if (result.isSuccess) {
            onClose()
          }
        }}
        disabled={!form.isValid() || !isIdle}
      />
      <IconOnlyButton
        icon={faTimes}
        aria-label={i18n.common.cancel}
        onClick={onClose}
        disabled={!isIdle}
      />
    </FixedSpaceRow>
  )
})

export default React.memo(function TemplateRow({
  template,
  showType = true,
  showLanguage,
  onDuplicate,
  editingValidity,
  onEditValidity,
  onCloseEditValidity
}: {
  template: DocumentTemplateSummary
  /** A process step already tells the type of its templates */
  showType?: boolean
  showLanguage: boolean
  onDuplicate: () => void
  editingValidity: boolean
  onEditValidity: () => void
  onCloseEditValidity: () => void
}) {
  const { i18n } = useTranslation()
  const { mutateAsync: deleteDocumentTemplate } = useMutationResult(
    deleteDocumentTemplateMutation
  )
  const exportUrl = useMemo(
    () => exportTemplate({ templateId: template.id }).url.toString(),
    [template.id]
  )

  return (
    <Tr key={template.id} data-qa="template-row">
      <Td data-qa="name">
        <Link to={`/document-templates/${template.id}`}>{template.name}</Link>
      </Td>
      {showType && (
        <Td>{i18n.documentTemplates.documentTypes[template.type]}</Td>
      )}
      {showLanguage && (
        <Td>{i18n.documentTemplates.languages[template.language]}</Td>
      )}
      <Td>
        {editingValidity ? (
          <ValidityEditor
            id={template.id}
            validity={template.validity}
            onClose={onCloseEditValidity}
          />
        ) : (
          <FixedSpaceRow $alignItems="center">
            <ValidityText>{template.validity.format()}</ValidityText>
            <IconOnlyButton
              icon={faPen}
              aria-label={i18n.common.edit}
              onClick={onEditValidity}
            />
          </FixedSpaceRow>
        )}
      </Td>
      <Td>{template.documentCount}</Td>
      <Td>
        {template.published
          ? i18n.documentTemplates.templatesPage.published
          : i18n.documentTemplates.templatesPage.draft}
      </Td>
      <Td>
        <FixedSpaceRow>
          <IconOnlyButton
            icon={faCopy}
            aria-label={i18n.common.copy}
            onClick={onDuplicate}
            data-qa="duplicate"
          />
          <IconOnlyButton
            icon={faTrash}
            aria-label={i18n.common.remove}
            disabled={template.documentCount > 0}
            onClick={() => deleteDocumentTemplate({ templateId: template.id })}
          />
          <a data-qa="export" href={exportUrl} target="_blank" rel="noreferrer">
            <FontAwesomeIcon icon={faFileExport} fontSize="20px" />
          </a>
        </FixedSpaceRow>
      </Td>
    </Tr>
  )
})

/**
 * The template tables of processes share fixed column widths, so the tables of different processes
 * and steps line up with each other
 */
const ValidityText = styled.span`
  white-space: nowrap;
`

export const TemplateTable = styled(Table)`
  table-layout: fixed;
`

export const TemplateColumns = React.memo(function TemplateColumns() {
  return (
    <colgroup>
      <col />
      <col style={{ width: '270px' }} />
      <col style={{ width: '140px' }} />
      <col style={{ width: '110px' }} />
      <col style={{ width: '140px' }} />
    </colgroup>
  )
})
