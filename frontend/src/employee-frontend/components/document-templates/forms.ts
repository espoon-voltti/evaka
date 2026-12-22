// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import {
  boolean,
  openEndedLocalDateRange,
  string
} from 'lib-common/form/fields'
import {
  array,
  mapped,
  object,
  oneOf,
  required,
  transformed,
  union,
  validated,
  value
} from 'lib-common/form/form'
import {
  type StateOf,
  ValidationError,
  ValidationSuccess
} from 'lib-common/form/types'
import { nonBlank } from 'lib-common/form/validators'
import type { DocumentConfidentiality } from 'lib-common/generated/api-types/caseprocess'
import type {
  DocumentDeletionBasis,
  DocumentTemplateBasicsRequest,
  DocumentTemplateContent,
  ChildDocumentType,
  Question,
  QuestionType,
  TemplateCaseHandling
} from 'lib-common/generated/api-types/document'
import type { PlacementType } from 'lib-common/generated/api-types/placement'
import type {
  DocumentProcessId,
  UiLanguage
} from 'lib-common/generated/api-types/shared'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import CheckboxGroupQuestionDescriptor from 'lib-components/document-templates/question-descriptors/CheckboxGroupQuestionDescriptor'
import CheckboxQuestionDescriptor from 'lib-components/document-templates/question-descriptors/CheckboxQuestionDescriptor'
import DateQuestionDescriptor from 'lib-components/document-templates/question-descriptors/DateQuestionDescriptor'
import GroupedTextFieldsQuestionDescriptor from 'lib-components/document-templates/question-descriptors/GroupedTextFieldsQuestionDescriptor'
import RadioButtonGroupQuestionDescriptor from 'lib-components/document-templates/question-descriptors/RadioButtonGroupQuestionDescriptor'
import StaticTextDisplayQuestionDescriptor from 'lib-components/document-templates/question-descriptors/StaticTextDisplayQuestionDescriptor'
import TextQuestionDescriptor from 'lib-components/document-templates/question-descriptors/TextQuestionDescriptor'

/** Types whose documents must always belong to a case */
export const caseManagementRequired = new Set<ChildDocumentType>([
  'VASU',
  'HOJKS',
  'LEOPS',
  'OTHER_DECISION',
  'HEARING_INVITATION',
  'MIGRATED_DAYCARE_ASSISTANCE_NEED_DECISION',
  'MIGRATED_PRESCHOOL_ASSISTANCE_NEED_DECISION'
])

export const deletionRetentionDaysField = required(value<string>())
export const deletionRetentionBasisField =
  required(oneOf<DocumentDeletionBasis>())

const parsePositiveInt = (input: string): number | undefined => {
  const parsed = parseInt(input)
  return isNaN(parsed) || parsed < 1 ? undefined : parsed
}

/**
 * A template is either plain, with its own language and placement types, or belongs to a process,
 * which gives the rest of the shared settings. The confidentiality period and basis are case
 * metadata, so only process templates have them.
 */
export const documentTemplateForm = transformed(
  object({
    name: validated(string(), nonBlank),
    type: required(oneOf<ChildDocumentType>()),
    confidential: boolean(),
    confidentialityDurationYears: required(value<string>()),
    confidentialityBasis: required(value<string>()),
    legalBasis: string(),
    validity: required(openEndedLocalDateRange()),
    endDecisionWhenUnitChanges: boolean(),
    attachmentsAllowed: boolean(),
    deletionRetentionDays: deletionRetentionDaysField,
    deletionRetentionBasis: deletionRetentionBasisField,
    language: required(oneOf<UiLanguage>()),
    placementTypes: array(value<PlacementType>()),
    processId: value<DocumentProcessId | null>()
  }),
  (value) => {
    let caseHandling: TemplateCaseHandling
    let confidentiality: DocumentConfidentiality | null = null
    if (value.processId === null) {
      if (caseManagementRequired.has(value.type)) {
        return ValidationError.field('type', 'required')
      }
      if (value.placementTypes.length === 0) {
        return ValidationError.field('placementTypes', 'required')
      }
      caseHandling = {
        type: 'NO_CASE',
        language: value.language,
        placementTypes: value.placementTypes
      }
    } else {
      caseHandling = { type: 'IN_PROCESS', processId: value.processId }
      if (value.confidential) {
        const durationYears = parsePositiveInt(
          value.confidentialityDurationYears
        )
        if (durationYears === undefined) {
          return ValidationError.field(
            'confidentialityDurationYears',
            'integerFormat'
          )
        }
        if (value.confidentialityBasis.trim().length === 0) {
          return ValidationError.field('confidentialityBasis', 'required')
        }
        confidentiality = {
          durationYears,
          basis: value.confidentialityBasis.trim()
        }
      }
    }

    if (value.deletionRetentionDays.trim().length === 0) {
      return ValidationError.field('deletionRetentionDays', 'required')
    }
    const deletionRetentionDays = parsePositiveInt(value.deletionRetentionDays)
    if (deletionRetentionDays === undefined) {
      return ValidationError.field('deletionRetentionDays', 'integerFormat')
    }

    const output: DocumentTemplateBasicsRequest = {
      name: value.name,
      type: value.type,
      legalBasis: value.legalBasis,
      validity: value.validity,
      deletionRetentionDays,
      deletionRetentionBasis: value.deletionRetentionBasis,
      confidential: value.confidential,
      confidentiality,
      endDecisionWhenUnitChanges:
        getDocumentCategory(value.type) === 'decision'
          ? value.endDecisionWhenUnitChanges
          : null,
      attachmentsAllowed: value.attachmentsAllowed,
      caseHandling
    }
    return ValidationSuccess.of(output)
  }
)

export const templateQuestionForm = mapped(
  union({
    TEXT: TextQuestionDescriptor.template.form,
    CHECKBOX: CheckboxQuestionDescriptor.template.form,
    CHECKBOX_GROUP: CheckboxGroupQuestionDescriptor.template.form,
    RADIO_BUTTON_GROUP: RadioButtonGroupQuestionDescriptor.template.form,
    STATIC_TEXT_DISPLAY: StaticTextDisplayQuestionDescriptor.template.form,
    DATE: DateQuestionDescriptor.template.form,
    GROUPED_TEXT_FIELDS: GroupedTextFieldsQuestionDescriptor.template.form
  }),
  (output): Question => {
    switch (output.branch) {
      case 'TEXT':
        return {
          type: output.branch,
          ...output.value
        }
      case 'CHECKBOX':
        return {
          type: output.branch,
          ...output.value
        }
      case 'CHECKBOX_GROUP':
        return {
          type: output.branch,
          ...output.value
        }
      case 'RADIO_BUTTON_GROUP':
        return {
          type: output.branch,
          ...output.value
        }
      case 'STATIC_TEXT_DISPLAY':
        return {
          type: output.branch,
          ...output.value
        }
      case 'DATE':
        return {
          type: output.branch,
          ...output.value
        }
      case 'GROUPED_TEXT_FIELDS':
        return {
          type: output.branch,
          ...output.value
        }
    }
  }
)

export const templateSectionForm = object({
  id: validated(string(), nonBlank),
  label: validated(string(), nonBlank),
  questions: array(templateQuestionForm),
  infoText: string()
})

export const templateContentForm = object({
  sections: array(templateSectionForm)
})

export const getTemplateQuestionInitialState = (question: Question) => {
  switch (question.type) {
    case 'TEXT':
      return TextQuestionDescriptor.template.getInitialState(question)
    case 'CHECKBOX':
      return CheckboxQuestionDescriptor.template.getInitialState(question)
    case 'CHECKBOX_GROUP':
      return CheckboxGroupQuestionDescriptor.template.getInitialState(question)
    case 'RADIO_BUTTON_GROUP':
      return RadioButtonGroupQuestionDescriptor.template.getInitialState(
        question
      )
    case 'STATIC_TEXT_DISPLAY':
      return StaticTextDisplayQuestionDescriptor.template.getInitialState(
        question
      )
    case 'DATE':
      return DateQuestionDescriptor.template.getInitialState(question)
    case 'GROUPED_TEXT_FIELDS':
      return GroupedTextFieldsQuestionDescriptor.template.getInitialState(
        question
      )
  }
}

export const getTemplateQuestionInitialStateByType = (type: QuestionType) => {
  switch (type) {
    case 'TEXT':
      return TextQuestionDescriptor.template.getInitialState()
    case 'CHECKBOX':
      return CheckboxQuestionDescriptor.template.getInitialState()
    case 'CHECKBOX_GROUP':
      return CheckboxGroupQuestionDescriptor.template.getInitialState()
    case 'RADIO_BUTTON_GROUP':
      return RadioButtonGroupQuestionDescriptor.template.getInitialState()
    case 'STATIC_TEXT_DISPLAY':
      return StaticTextDisplayQuestionDescriptor.template.getInitialState()
    case 'DATE':
      return DateQuestionDescriptor.template.getInitialState()
    case 'GROUPED_TEXT_FIELDS':
      return GroupedTextFieldsQuestionDescriptor.template.getInitialState()
  }
}

export const getTemplateFormInitialState = (
  template: DocumentTemplateContent
): StateOf<typeof templateContentForm> => ({
  sections: template.sections.map((section) => ({
    id: section.id,
    label: section.label,
    questions: section.questions.map(getTemplateQuestionInitialState),
    infoText: section.infoText
  }))
})
