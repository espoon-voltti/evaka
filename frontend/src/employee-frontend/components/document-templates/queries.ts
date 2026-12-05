// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { Queries } from 'lib-common/query'

import {
  createDocumentProcess,
  createDocumentProcessStep,
  createTemplate,
  deleteDocumentProcess,
  deleteDocumentProcessStep,
  deleteDraftTemplate,
  duplicateTemplate,
  forceUnpublishTemplate,
  getActiveTemplates,
  getDocumentProcess,
  getDocumentProcesses,
  getTemplate,
  getTemplates,
  importTemplate,
  publishDocumentProcess,
  publishTemplate,
  updateDocumentProcess,
  updateDocumentProcessStep,
  updateDraftTemplateBasics,
  updateDraftTemplateContent,
  updateTemplateValidity
} from '../../generated/api-clients/document'

const q = new Queries()

export const documentTemplateSummariesQuery = q.query(getTemplates)

export const documentProcessesQuery = q.query(getDocumentProcesses)

export const documentProcessQuery = q.query(getDocumentProcess)

export const createDocumentProcessMutation = q.mutation(createDocumentProcess, [
  documentProcessesQuery
])

export const updateDocumentProcessMutation = q.mutation(updateDocumentProcess, [
  documentProcessesQuery,
  ({ processId }) => documentProcessQuery({ processId })
])

export const publishDocumentProcessMutation = q.mutation(
  publishDocumentProcess,
  [
    documentProcessesQuery,
    documentTemplateSummariesQuery,
    ({ processId }) => documentProcessQuery({ processId })
  ]
)

export const deleteDocumentProcessMutation = q.mutation(deleteDocumentProcess, [
  documentProcessesQuery
])

export const createDocumentProcessStepMutation = q.mutation(
  createDocumentProcessStep,
  [
    documentProcessesQuery,
    ({ processId }) => documentProcessQuery({ processId })
  ]
)

export const updateDocumentProcessStepMutation = q.mutation(
  updateDocumentProcessStep,
  [
    documentProcessesQuery,
    documentTemplateSummariesQuery,
    ({ processId }) => documentProcessQuery({ processId })
  ]
)

export const deleteDocumentProcessStepMutation = q.mutation(
  deleteDocumentProcessStep,
  [
    documentProcessesQuery,
    ({ processId }) => documentProcessQuery({ processId })
  ]
)

export const activeDocumentTemplateSummariesQuery = q.query(getActiveTemplates)

export const documentTemplateQuery = q.query(getTemplate)

export const createDocumentTemplateMutation = q.mutation(createTemplate, [
  documentTemplateSummariesQuery,
  documentProcessesQuery
])

export const duplicateDocumentTemplateMutation = q.mutation(duplicateTemplate, [
  documentTemplateSummariesQuery,
  documentProcessesQuery
])

export const importDocumentTemplateMutation = q.mutation(importTemplate, [
  documentTemplateSummariesQuery,
  documentProcessesQuery
])

export const updateDocumentTemplateBasicsMutation = q.mutation(
  updateDraftTemplateBasics,
  [
    documentTemplateSummariesQuery,
    documentProcessesQuery,
    ({ templateId }) => documentTemplateQuery({ templateId })
  ]
)

export const updateDocumentTemplateContentMutation = q.mutation(
  updateDraftTemplateContent,
  [
    documentTemplateSummariesQuery,
    ({ templateId }) => documentTemplateQuery({ templateId })
  ]
)

export const updateDocumentTemplateValidityMutation = q.mutation(
  updateTemplateValidity,
  [
    documentTemplateSummariesQuery,
    ({ templateId }) => documentTemplateQuery({ templateId })
  ]
)

export const publishDocumentTemplateMutation = q.mutation(publishTemplate, [
  documentTemplateSummariesQuery,
  ({ templateId }) => documentTemplateQuery({ templateId })
])

export const forceUnpublishDocumentTemplateMutation = q.mutation(
  forceUnpublishTemplate,
  [
    documentTemplateSummariesQuery,
    ({ templateId }) => documentTemplateQuery({ templateId })
  ]
)

export const deleteDocumentTemplateMutation = q.mutation(deleteDraftTemplate, [
  documentTemplateSummariesQuery
])
