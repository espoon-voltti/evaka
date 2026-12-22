// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback, useContext, useMemo } from 'react'

import type DateRange from 'lib-common/date-range'
import { openEndedLocalDateRange } from 'lib-common/form/fields'
import type { BoundForm } from 'lib-common/form/hooks'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import type { DocumentConfidentiality } from 'lib-common/generated/api-types/caseprocess'
import type {
  ChildDocumentType,
  DocumentDeletionBasis,
  DocumentTemplate,
  ExportedDocumentTemplate
} from 'lib-common/generated/api-types/document'
import { childDocumentTypes } from 'lib-common/generated/api-types/document'
import type { PlacementType } from 'lib-common/generated/api-types/placement'
import type {
  DocumentProcessId,
  UiLanguage
} from 'lib-common/generated/api-types/shared'
import { uiLanguages } from 'lib-common/generated/api-types/shared'
import { useQueryResult } from 'lib-common/query'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { CheckboxF } from 'lib-components/atoms/form/Checkbox'
import { InputFieldF } from 'lib-components/atoms/form/InputField'
import MultiSelect from 'lib-components/atoms/form/MultiSelect'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import LabelValueList from 'lib-components/molecules/LabelValueList'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { Label } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { placementTypes as placementTypeValues } from 'lib-customizations/common'
import {
  additionalPlacementTypesForDocumentTemplates,
  featureFlags
} from 'lib-customizations/employee'

import { useTranslation } from '../../../state/i18n'
import { UserContext } from '../../../state/user'
import { caseManagementRequired, documentTemplateForm } from '../forms'
import { documentProcessesQuery } from '../queries'

import DeletionRulesEditor, {
  useDeletionBasisOptions
} from './DeletionRulesEditor'

export interface TemplateBasicsValues {
  name: string
  type: ChildDocumentType
  confidential: boolean
  confidentiality: DocumentConfidentiality | null
  legalBasis: string
  validity: DateRange | null
  endDecisionWhenUnitChanges: boolean | null
  attachmentsAllowed: boolean
  deletionRetentionDays: number | null
  deletionRetentionBasis: DocumentDeletionBasis | null
  language: UiLanguage
  placementTypes: PlacementType[]
  processId: DocumentProcessId | null
}

export const newTemplateBasics = (): TemplateBasicsValues => ({
  name: '',
  type: 'PEDAGOGICAL_ASSESSMENT',
  confidential: true,
  confidentiality: null,
  legalBasis: '',
  validity: null,
  endDecisionWhenUnitChanges: true,
  attachmentsAllowed: false,
  deletionRetentionDays: null,
  deletionRetentionBasis: null,
  language: 'FI',
  placementTypes: [],
  processId: null
})

export const templateBasicsFromTemplate = (
  template: DocumentTemplate
): TemplateBasicsValues => ({
  name: template.name,
  type: template.type,
  confidential: template.confidential,
  confidentiality: template.confidentiality,
  legalBasis: template.legalBasis,
  validity: template.validity,
  endDecisionWhenUnitChanges: template.endDecisionWhenUnitChanges,
  attachmentsAllowed: template.attachmentsAllowed,
  deletionRetentionDays: template.deletionRetentionDays,
  deletionRetentionBasis: template.deletionRetentionBasis,
  language: template.language,
  placementTypes: template.placementTypes,
  processId: template.process?.id ?? null
})

/**
 * Files exported before the separate confidential flag only have the confidentiality metadata, and
 * files exported before attachments have no attachment setting
 */
export const templateBasicsFromExport = (
  exported: ExportedDocumentTemplate
): TemplateBasicsValues => ({
  name: exported.name,
  type: exported.type,
  confidential: exported.confidential ?? exported.confidentiality !== null,
  confidentiality: exported.confidentiality,
  legalBasis: exported.legalBasis,
  validity: exported.validity,
  endDecisionWhenUnitChanges: exported.endDecisionWhenUnitChanges,
  attachmentsAllowed: exported.attachmentsAllowed ?? false,
  deletionRetentionDays: exported.deletionRetentionDays,
  deletionRetentionBasis: exported.deletionRetentionBasis,
  language: exported.language,
  placementTypes: exported.placementTypes,
  processId: null
})

export function useTemplateBasicsForm(
  initial: TemplateBasicsValues,
  { includeMigratedTypes }: { includeMigratedTypes: boolean }
) {
  const { i18n } = useTranslation()
  const { featureConfig } = useContext(UserContext)
  const allowEnglishForAllTypes =
    featureConfig?.allowEnglishChildDocumentsForAllTypes

  // a plain template can't be of a case-managed type
  const typeOptions = useMemo(
    () =>
      childDocumentTypes
        .filter(
          (type) =>
            type === initial.type ||
            ((initial.processId !== null ||
              !caseManagementRequired.has(type)) &&
              (!type.startsWith('MIGRATED_') || includeMigratedTypes) &&
              (featureFlags.citizenChildDocumentTypes ||
                type !== 'CITIZEN_BASIC'))
        )
        .map((option) => ({
          domValue: option,
          value: option,
          label: i18n.documentTemplates.documentTypes[option]
        })),
    [
      i18n.documentTemplates,
      includeMigratedTypes,
      initial.type,
      initial.processId
    ]
  )

  const deletionBasisOptions = useDeletionBasisOptions()

  const getLanguageOptions = useCallback(
    (type: ChildDocumentType) => {
      const englishAllowed = type === 'CITIZEN_BASIC' || allowEnglishForAllTypes
      return uiLanguages
        .filter((option) => option !== 'EN' || englishAllowed)
        .map((option) => ({
          domValue: option,
          value: option,
          label: i18n.documentTemplates.languages[option]
        }))
    },
    [i18n.documentTemplates, allowEnglishForAllTypes]
  )

  return useForm(
    documentTemplateForm,
    () => ({
      name: initial.name,
      type: { domValue: initial.type, options: typeOptions },
      confidential: initial.confidential,
      confidentialityDurationYears:
        initial.confidentiality?.durationYears?.toString() ??
        (initial.processId ? '100' : ''),
      confidentialityBasis: initial.confidentiality?.basis ?? '',
      legalBasis: initial.legalBasis,
      validity: initial.validity
        ? openEndedLocalDateRange.fromRange(initial.validity)
        : openEndedLocalDateRange.empty(),
      endDecisionWhenUnitChanges: initial.endDecisionWhenUnitChanges ?? true,
      attachmentsAllowed: initial.attachmentsAllowed,
      deletionRetentionDays: initial.deletionRetentionDays?.toString() ?? '',
      deletionRetentionBasis: {
        domValue: initial.deletionRetentionBasis ?? '',
        options: deletionBasisOptions
      },
      language: {
        domValue: initial.language,
        options: getLanguageOptions(initial.type)
      },
      placementTypes: initial.placementTypes,
      processId: initial.processId
    }),
    i18n.validationErrors,
    {
      onUpdate: (_, next, form) => {
        const type = form.shape().type.validate(next.type)
        if (!type.isValid) return next
        const options = getLanguageOptions(type.value)
        return {
          ...next,
          language: {
            options,
            domValue: options.some((o) => o.domValue === next.language.domValue)
              ? next.language.domValue
              : 'FI'
          }
        }
      }
    }
  )
}

export type TemplateBasicsForm = BoundForm<typeof documentTemplateForm>

export default React.memo(function TemplateBasicsFields({
  form
}: {
  form: TemplateBasicsForm
}) {
  const { i18n, lang } = useTranslation()
  const t = i18n.documentTemplates.templateModal
  const processes = useQueryResult(documentProcessesQuery())

  const {
    name,
    type,
    confidential,
    confidentialityDurationYears,
    confidentialityBasis,
    legalBasis,
    validity,
    endDecisionWhenUnitChanges,
    attachmentsAllowed,
    deletionRetentionDays,
    deletionRetentionBasis,
    language,
    placementTypes,
    processId
  } = useFormFields(form)

  const selectedType = type.isValid() ? type.value() : null
  const inProcess = processId.state !== null
  const process = processes.isSuccess
    ? processes.value.find((p) => p.id === processId.state)
    : undefined

  return (
    <div>
      {process && (
        <>
          <LabelValueList
            spacing="small"
            contents={[
              {
                label: t.process,
                value: process.name
              },
              {
                label: i18n.documentTemplates.processes.processDefinitionNumber,
                value: process.processDefinitionNumber
              },
              {
                label: i18n.documentTemplates.processes.archiveDurationMonths,
                value: process.archiveDurationMonths
              }
            ]}
          />
          <Gap />
        </>
      )}
      <Label>{t.name}</Label>
      <InputFieldF bind={name} hideErrorsBeforeTouched data-qa="name-input" />
      <Gap />
      <Label>{t.validity}</Label>
      <DateRangePickerF bind={validity} locale={lang} />
      <Gap />
      <Label>{t.type}</Label>
      <SelectF bind={type} data-qa="type-select" />
      <Gap />
      {selectedType !== null &&
        getDocumentCategory(selectedType) === 'decision' && (
          <>
            <CheckboxF
              bind={endDecisionWhenUnitChanges}
              label={t.endDecisionWhenUnitChanges}
            />
            <Gap />
          </>
        )}
      <CheckboxF
        bind={attachmentsAllowed}
        label={t.attachmentsAllowed}
        data-qa="attachments-allowed-checkbox"
      />
      <Gap />
      {!inProcess && (
        <>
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
            data-qa="placement-types-select"
          />
          <Gap />
          <Label>{t.language}</Label>
          <SelectF bind={language} data-qa="language-select" />
          <Gap />
        </>
      )}
      <Label>{t.legalBasis}</Label>
      <InputFieldF bind={legalBasis} hideErrorsBeforeTouched />
      <Gap />
      <CheckboxF bind={confidential} label={t.confidential} />
      {inProcess && confidential.state && (
        <>
          <Gap />
          <Label>{t.confidentialityDuration}</Label>
          <InputFieldF
            data-qa="confidentiality-duration-years"
            bind={confidentialityDurationYears}
            type="number"
            hideErrorsBeforeTouched
          />
          <Gap />
          <Label>{t.confidentialityBasis}</Label>
          <InputFieldF
            data-qa="confidentiality-basis"
            bind={confidentialityBasis}
            hideErrorsBeforeTouched
          />
        </>
      )}
      <Gap />
      <DeletionRulesEditor
        retentionDays={deletionRetentionDays}
        retentionBasis={deletionRetentionBasis}
      />
    </div>
  )
})
