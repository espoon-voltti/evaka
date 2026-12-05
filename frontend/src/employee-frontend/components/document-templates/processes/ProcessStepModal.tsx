// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useMemo } from 'react'

import { string } from 'lib-common/form/fields'
import { object, oneOf, required, validated } from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import { nonBlank } from 'lib-common/form/validators'
import type { ChildDocumentType } from 'lib-common/generated/api-types/document'
import { childDocumentTypes } from 'lib-common/generated/api-types/document'
import type {
  DocumentProcessId,
  DocumentProcessStepId
} from 'lib-common/generated/api-types/shared'
import { useMutationResult } from 'lib-common/query'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { InputFieldF } from 'lib-components/atoms/form/InputField'
import { AsyncFormModal } from 'lib-components/molecules/modals/FormModal'
import { Label } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { featureFlags } from 'lib-customizations/employee'

import { useTranslation } from '../../../state/i18n'
import {
  createDocumentProcessStepMutation,
  updateDocumentProcessStepMutation
} from '../queries'

const stepForm = object({
  type: required(oneOf<ChildDocumentType>()),
  documentShortName: validated(string(), nonBlank)
})

export default React.memo(function ProcessStepModal({
  processId,
  step,
  typeLocked,
  onClose
}: {
  processId: DocumentProcessId
  /** The step to edit, or null for a new step */
  step: {
    id: DocumentProcessStepId
    type: ChildDocumentType
    documentShortName: string
  } | null
  typeLocked: boolean
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.processes
  const { mutateAsync: createStep } = useMutationResult(
    createDocumentProcessStepMutation
  )
  const { mutateAsync: updateStep } = useMutationResult(
    updateDocumentProcessStepMutation
  )

  const typeOptions = useMemo(
    () =>
      childDocumentTypes
        .filter(
          (type) =>
            !type.startsWith('MIGRATED_') &&
            (featureFlags.citizenChildDocumentTypes ||
              type !== 'CITIZEN_BASIC') &&
            (featureFlags.decisionChildDocumentTypes ||
              (type !== 'OTHER_DECISION' && type !== 'HEARING_INVITATION'))
        )
        .map((type) => ({
          domValue: type,
          value: type,
          label: i18n.documentTemplates.documentTypes[type]
        })),
    [i18n.documentTemplates]
  )

  const form = useForm(
    stepForm,
    () => ({
      type: { domValue: step?.type ?? '', options: typeOptions },
      documentShortName: step?.documentShortName ?? ''
    }),
    i18n.validationErrors
  )
  const { type, documentShortName } = useFormFields(form)

  return (
    <AsyncFormModal
      title={step ? t.editStepTitle : t.addStepTitle}
      resolveAction={() =>
        step
          ? updateStep({ processId, stepId: step.id, body: form.value() })
          : createStep({ processId, body: form.value() }).then((result) =>
              result.map(() => undefined)
            )
      }
      onSuccess={onClose}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      resolveDisabled={!form.isValid()}
      data-qa="process-step-modal"
    >
      <Label>{t.stepType}</Label>
      <SelectF
        bind={type}
        disabled={typeLocked}
        placeholder={i18n.common.select}
        hideErrorsBeforeTouched
        data-qa="step-type-select"
      />
      <Gap />
      <Label>{t.documentShortName}</Label>
      <InputFieldF
        bind={documentShortName}
        placeholder={t.documentShortNamePlaceholder}
        hideErrorsBeforeTouched
        data-qa="step-document-short-name-input"
      />
    </AsyncFormModal>
  )
})
