// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import { useLocation } from 'wouter'

import { boolean, string } from 'lib-common/form/fields'
import {
  array,
  object,
  oneOf,
  required,
  transformed,
  validated,
  value
} from 'lib-common/form/form'
import type { BoundForm } from 'lib-common/form/hooks'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import { ValidationError, ValidationSuccess } from 'lib-common/form/types'
import { nonBlank } from 'lib-common/form/validators'
import type {
  DocumentProcess,
  DocumentProcessRequest
} from 'lib-common/generated/api-types/document'
import type { PlacementType } from 'lib-common/generated/api-types/placement'
import type { UiLanguage } from 'lib-common/generated/api-types/shared'
import { uiLanguages } from 'lib-common/generated/api-types/shared'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { CheckboxF } from 'lib-components/atoms/form/Checkbox'
import { InputFieldF } from 'lib-components/atoms/form/InputField'
import MultiSelect from 'lib-components/atoms/form/MultiSelect'
import ExpandingInfo from 'lib-components/molecules/ExpandingInfo'
import { MutateFormModal } from 'lib-components/molecules/modals/FormModal'
import { Label } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { placementTypes as placementTypeValues } from 'lib-customizations/common'
import { additionalPlacementTypesForDocumentTemplates } from 'lib-customizations/employee'

import { useTranslation } from '../../../state/i18n'
import { createDocumentProcessMutation } from '../queries'

export const documentProcessForm = transformed(
  object({
    name: validated(string(), nonBlank),
    language: required(oneOf<UiLanguage>()),
    processDefinitionNumber: validated(string(), nonBlank),
    archiveDurationMonths: required(value<string>()),
    placementTypes: validated(array(value<PlacementType>()), (arr) =>
      arr.length === 0 ? 'required' : undefined
    ),
    archiveExternally: boolean()
  }),
  (v) => {
    const archiveDurationMonths = parseInt(v.archiveDurationMonths)
    if (isNaN(archiveDurationMonths) || archiveDurationMonths < 1) {
      return ValidationError.field('archiveDurationMonths', 'integerFormat')
    }
    const output: DocumentProcessRequest = {
      name: v.name,
      language: v.language,
      processDefinitionNumber: v.processDefinitionNumber,
      archiveDurationMonths,
      placementTypes: v.placementTypes,
      archiveExternally: v.archiveExternally
    }
    return ValidationSuccess.of(output)
  }
)

export type DocumentProcessForm = BoundForm<typeof documentProcessForm>

export function useDocumentProcessForm(process: DocumentProcess | null) {
  const { i18n } = useTranslation()
  return useForm(
    documentProcessForm,
    () => ({
      name: process?.name ?? '',
      language: {
        domValue: process?.language ?? 'FI',
        options: uiLanguages.map((language) => ({
          domValue: language,
          value: language,
          label: i18n.documentTemplates.languages[language]
        }))
      },
      processDefinitionNumber: process?.processDefinitionNumber ?? '',
      archiveDurationMonths: (process?.archiveDurationMonths ?? 120).toString(),
      placementTypes: process?.placementTypes ?? [],
      archiveExternally: process?.archiveExternally ?? false
    }),
    i18n.validationErrors
  )
}

export const ProcessSettingsFields = React.memo(function ProcessSettingsFields({
  form,
  languageLocked
}: {
  form: DocumentProcessForm
  languageLocked: boolean
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.processes
  const {
    name,
    language,
    processDefinitionNumber,
    archiveDurationMonths,
    placementTypes,
    archiveExternally
  } = useFormFields(form)

  return (
    <div>
      <Label>{t.name}</Label>
      <InputFieldF
        bind={name}
        hideErrorsBeforeTouched
        data-qa="process-name-input"
      />
      <Gap />
      <Label>{t.language}</Label>
      <SelectF
        bind={language}
        disabled={languageLocked}
        data-qa="process-language-select"
      />
      <Gap />
      <ExpandingInfo
        info={i18n.documentTemplates.templateModal.processDefinitionNumberInfo}
        width="auto"
      >
        <Label>{t.processDefinitionNumber}</Label>
      </ExpandingInfo>
      <InputFieldF
        bind={processDefinitionNumber}
        hideErrorsBeforeTouched
        data-qa="process-definition-number"
      />
      <Gap />
      <Label>{t.archiveDurationMonths}</Label>
      <InputFieldF
        bind={archiveDurationMonths}
        type="number"
        hideErrorsBeforeTouched
        data-qa="archive-duration-months"
      />
      <Gap $size="s" />
      <CheckboxF
        bind={archiveExternally}
        label={t.archiveExternally}
        data-qa="process-archive-externally-checkbox"
      />
      <Gap />
      <Label>{t.placementTypes}</Label>
      <MultiSelect
        value={placementTypes.state}
        options={[
          ...placementTypeValues,
          ...(additionalPlacementTypesForDocumentTemplates ?? [])
        ]}
        onChange={placementTypes.set}
        getOptionId={(pt) => pt}
        getOptionLabel={(pt) => i18n.placement.type[pt]}
        placeholder={i18n.common.select}
        data-qa="process-placement-types-select"
      />
    </div>
  )
})

export const CreateProcessModal = React.memo(function CreateProcessModal({
  onClose
}: {
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const [, navigate] = useLocation()
  const form = useDocumentProcessForm(null)

  return (
    <MutateFormModal
      title={i18n.documentTemplates.processes.newProcessTitle}
      resolveMutation={createDocumentProcessMutation}
      resolveAction={() => ({ body: form.value() })}
      resolveLabel={i18n.common.confirm}
      resolveDisabled={!form.isValid()}
      onSuccess={(process) =>
        navigate(`/document-templates/processes/${process.id}`)
      }
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      data-qa="process-modal"
    >
      <ProcessSettingsFields form={form} languageLocked={false} />
    </MutateFormModal>
  )
})
