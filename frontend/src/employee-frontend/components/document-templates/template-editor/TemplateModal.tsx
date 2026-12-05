// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useMemo } from 'react'

import type {
  DocumentTemplate,
  ExportedDocumentTemplate
} from 'lib-common/generated/api-types/document'
import { deserializeJsonExportedDocumentTemplate } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateId } from 'lib-common/generated/api-types/shared'
import type { JsonOf } from 'lib-common/json'
import {
  constantQuery,
  useMutationResult,
  useQueryResult
} from 'lib-common/query'
import { AlertBox } from 'lib-components/molecules/MessageBoxes'
import { AsyncFormModal } from 'lib-components/molecules/modals/FormModal'

import { useTranslation } from '../../../state/i18n'
import { renderResult } from '../../async-rendering'
import { caseManagementRequired } from '../forms'
import {
  createDocumentTemplateMutation,
  documentTemplateQuery,
  duplicateDocumentTemplateMutation,
  importDocumentTemplateMutation
} from '../queries'

import type { TemplateStep } from './TemplateBasicsFields'
import TemplateBasicsFields, {
  newTemplateBasics,
  templateBasicsFromExport,
  templateBasicsFromTemplate,
  useTemplateBasicsForm
} from './TemplateBasicsFields'

/**
 * A new or imported template goes either to the plain templates (step null) or into a process
 * step. A copy stays where the original is.
 */
export type TemplateModalMode =
  | { type: 'new'; step: TemplateStep | null }
  | { type: 'duplicate'; from: DocumentTemplateId }
  | {
      type: 'import'
      data: JsonOf<ExportedDocumentTemplate>
      step: TemplateStep | null
    }

interface Props {
  onClose: () => void
  mode: TemplateModalMode
}

export default React.memo(function TemplateModal({ onClose, mode }: Props) {
  const templateToDuplicate = useQueryResult(
    mode.type === 'duplicate'
      ? documentTemplateQuery({ templateId: mode.from })
      : constantQuery(null)
  )

  if (mode.type === 'duplicate') {
    return renderResult(templateToDuplicate, (template) =>
      template !== null ? (
        <TemplateModalInner
          onClose={onClose}
          mode={{ type: 'duplicate', template }}
        />
      ) : null
    )
  }

  return <TemplateModalInner onClose={onClose} mode={mode} />
})

type InternalMode =
  | { type: 'new'; step: TemplateStep | null }
  | { type: 'duplicate'; template: DocumentTemplate }
  | {
      type: 'import'
      data: JsonOf<ExportedDocumentTemplate>
      step: TemplateStep | null
    }

const TemplateModalInner = React.memo(function TemplateModalInner({
  onClose,
  mode
}: {
  onClose: () => void
  mode: InternalMode
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.templateModal

  const { mutateAsync: createDocumentTemplate } = useMutationResult(
    createDocumentTemplateMutation
  )
  const { mutateAsync: importDocumentTemplate } = useMutationResult(
    importDocumentTemplateMutation
  )
  const { mutateAsync: duplicateDocumentTemplate } = useMutationResult(
    duplicateDocumentTemplateMutation
  )

  const imported = useMemo(
    () =>
      mode.type === 'import'
        ? deserializeJsonExportedDocumentTemplate(mode.data)
        : null,
    [mode]
  )

  // an imported template must fit where it goes
  const importError =
    mode.type === 'import' && imported
      ? mode.step
        ? imported.type !== mode.step.type
          ? t.typeMismatch(
              i18n.documentTemplates.documentTypes[imported.type],
              i18n.documentTemplates.documentTypes[mode.step.type]
            )
          : null
        : caseManagementRequired.has(imported.type)
          ? t.requiresProcess
          : null
      : null

  const form = useTemplateBasicsForm(
    mode.type === 'import' && imported
      ? templateBasicsFromExport(imported, mode.step)
      : mode.type === 'duplicate'
        ? templateBasicsFromTemplate(mode.template)
        : newTemplateBasics(mode.type === 'new' ? mode.step : null),
    { includeMigratedTypes: mode.type === 'import' }
  )

  return (
    <AsyncFormModal
      data-qa="template-modal"
      title={
        mode.type === 'import'
          ? i18n.documentTemplates.templatesPage.import
          : t.title
      }
      resolveAction={() => {
        if (mode.type === 'duplicate') {
          return duplicateDocumentTemplate({
            templateId: mode.template.id,
            body: form.value()
          })
        } else if (mode.type === 'import') {
          return importDocumentTemplate({
            body: { basics: form.value(), content: mode.data.content }
          })
        } else {
          return createDocumentTemplate({ body: form.value() })
        }
      }}
      onSuccess={onClose}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      resolveDisabled={!form.isValid() || importError !== null}
    >
      {importError !== null ? (
        <AlertBox message={importError} data-qa="import-error" />
      ) : (
        <TemplateBasicsFields form={form} />
      )}
    </AsyncFormModal>
  )
})
