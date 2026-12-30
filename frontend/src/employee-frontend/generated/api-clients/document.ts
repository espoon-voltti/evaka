// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// GENERATED FILE: no manual modifications

import type { AcceptChildDocumentDecisionRequest } from 'lib-common/generated/api-types/document'
import type { AcceptedChildDecisions } from 'lib-common/generated/api-types/document'
import type { AnnulChildDocumentDecisionRequest } from 'lib-common/generated/api-types/document'
import type { CaseDocumentTemplateOption } from 'lib-common/generated/api-types/document'
import type { CaseProcessId } from 'lib-common/generated/api-types/shared'
import type { ChildDocumentAttachmentCandidate } from 'lib-common/generated/api-types/document'
import type { ChildDocumentAttachmentRequest } from 'lib-common/generated/api-types/document'
import type { ChildDocumentAttachmentWithPermission } from 'lib-common/generated/api-types/document'
import type { ChildDocumentCase } from 'lib-common/generated/api-types/document'
import type { ChildDocumentCreateRequest } from 'lib-common/generated/api-types/document'
import type { ChildDocumentId } from 'lib-common/generated/api-types/shared'
import type { ChildDocumentPublishedVersionId } from 'lib-common/generated/api-types/shared'
import type { ChildDocumentSummaryWithPermittedActions } from 'lib-common/generated/api-types/document'
import type { ChildDocumentType } from 'lib-common/generated/api-types/document'
import type { ChildDocumentWithPermittedActions } from 'lib-common/generated/api-types/document'
import type { ChildDocumentsCreateRequest } from 'lib-common/generated/api-types/document'
import DateRange from 'lib-common/date-range'
import type { DocumentEditStatus } from 'lib-common/generated/api-types/document'
import type { DocumentLockResponse } from 'lib-common/generated/api-types/document'
import type { DocumentProcess } from 'lib-common/generated/api-types/document'
import type { DocumentProcessId } from 'lib-common/generated/api-types/shared'
import type { DocumentProcessRequest } from 'lib-common/generated/api-types/document'
import type { DocumentTemplate } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateBasicsRequest } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateContent } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateId } from 'lib-common/generated/api-types/shared'
import type { DocumentTemplateImportRequest } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateSummary } from 'lib-common/generated/api-types/document'
import type { Employee } from 'lib-common/generated/api-types/employee'
import type { GroupId } from 'lib-common/generated/api-types/shared'
import type { JsonCompatible } from 'lib-common/json'
import type { JsonOf } from 'lib-common/json'
import type { PersonId } from 'lib-common/generated/api-types/shared'
import type { ProposeChildDocumentDecisionRequest } from 'lib-common/generated/api-types/document'
import type { StatusChangeRequest } from 'lib-common/generated/api-types/document'
import type { UpdateChildDocumentContentRequest } from 'lib-common/generated/api-types/document'
import type { UpdateChildDocumentContentResponse } from 'lib-common/generated/api-types/document'
import type { UpdateChildDocumentDecisionValidityRequest } from 'lib-common/generated/api-types/document'
import type { Uri } from 'lib-common/uri'
import { client } from '../../api/client'
import { createUrlSearchParams } from 'lib-common/api'
import { deserializeJsonAcceptedChildDecisions } from 'lib-common/generated/api-types/document'
import { deserializeJsonChildDocumentAttachmentCandidate } from 'lib-common/generated/api-types/document'
import { deserializeJsonChildDocumentAttachmentWithPermission } from 'lib-common/generated/api-types/document'
import { deserializeJsonChildDocumentSummaryWithPermittedActions } from 'lib-common/generated/api-types/document'
import { deserializeJsonChildDocumentWithPermittedActions } from 'lib-common/generated/api-types/document'
import { deserializeJsonDocumentEditStatus } from 'lib-common/generated/api-types/document'
import { deserializeJsonDocumentLockResponse } from 'lib-common/generated/api-types/document'
import { deserializeJsonDocumentTemplate } from 'lib-common/generated/api-types/document'
import { deserializeJsonDocumentTemplateSummary } from 'lib-common/generated/api-types/document'
import { deserializeJsonEmployee } from 'lib-common/generated/api-types/employee'
import { uri } from 'lib-common/uri'


/**
* Generated from evaka.core.document.DocumentProcessController.createDocumentProcess
*/
export async function createDocumentProcess(
  request: {
    body: DocumentProcessRequest
  }
): Promise<DocumentProcess> {
  const { data: json } = await client.request<JsonOf<DocumentProcess>>({
    url: uri`/employee/document-processes`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<DocumentProcessRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentProcessController.deleteDocumentProcess
*/
export async function deleteDocumentProcess(
  request: {
    processId: DocumentProcessId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-processes/${request.processId}`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentProcessController.getDocumentProcess
*/
export async function getDocumentProcess(
  request: {
    processId: DocumentProcessId
  }
): Promise<DocumentProcess> {
  const { data: json } = await client.request<JsonOf<DocumentProcess>>({
    url: uri`/employee/document-processes/${request.processId}`.toString(),
    method: 'GET'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentProcessController.getDocumentProcesses
*/
export async function getDocumentProcesses(): Promise<DocumentProcess[]> {
  const { data: json } = await client.request<JsonOf<DocumentProcess[]>>({
    url: uri`/employee/document-processes`.toString(),
    method: 'GET'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentProcessController.updateDocumentProcess
*/
export async function updateDocumentProcess(
  request: {
    processId: DocumentProcessId,
    body: DocumentProcessRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-processes/${request.processId}`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<DocumentProcessRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.createTemplate
*/
export async function createTemplate(
  request: {
    body: DocumentTemplateBasicsRequest
  }
): Promise<DocumentTemplate> {
  const { data: json } = await client.request<JsonOf<DocumentTemplate>>({
    url: uri`/employee/document-templates`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<DocumentTemplateBasicsRequest>
  })
  return deserializeJsonDocumentTemplate(json)
}


/**
* Generated from evaka.core.document.DocumentTemplateController.deleteDraftTemplate
*/
export async function deleteDraftTemplate(
  request: {
    templateId: DocumentTemplateId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.duplicateTemplate
*/
export async function duplicateTemplate(
  request: {
    templateId: DocumentTemplateId,
    body: DocumentTemplateBasicsRequest
  }
): Promise<DocumentTemplate> {
  const { data: json } = await client.request<JsonOf<DocumentTemplate>>({
    url: uri`/employee/document-templates/${request.templateId}/duplicate`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<DocumentTemplateBasicsRequest>
  })
  return deserializeJsonDocumentTemplate(json)
}


/**
* Generated from evaka.core.document.DocumentTemplateController.exportTemplate
*/
export function exportTemplate(
  request: {
    templateId: DocumentTemplateId
  }
): { url: Uri } {
  return {
    url: uri`/employee/document-templates/${request.templateId}/export`.withBaseUrl(client.defaults.baseURL ?? '')
  }
}


/**
* Generated from evaka.core.document.DocumentTemplateController.forceUnpublishTemplate
*/
export async function forceUnpublishTemplate(
  request: {
    templateId: DocumentTemplateId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}/force-unpublish`.toString(),
    method: 'PUT'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.getActiveTemplates
*/
export async function getActiveTemplates(
  request: {
    childId: PersonId
  }
): Promise<DocumentTemplateSummary[]> {
  const params = createUrlSearchParams(
    ['childId', request.childId]
  )
  const { data: json } = await client.request<JsonOf<DocumentTemplateSummary[]>>({
    url: uri`/employee/document-templates/active`.toString(),
    method: 'GET',
    params
  })
  return json.map(e => deserializeJsonDocumentTemplateSummary(e))
}


/**
* Generated from evaka.core.document.DocumentTemplateController.getActiveTemplatesByGroupId
*/
export async function getActiveTemplatesByGroupId(
  request: {
    groupId: GroupId,
    types?: ChildDocumentType[] | null
  }
): Promise<DocumentTemplateSummary[]> {
  const params = createUrlSearchParams(
    ['groupId', request.groupId],
    ...(request.types?.map((e): [string, string | null | undefined] => ['types', e.toString()]) ?? [])
  )
  const { data: json } = await client.request<JsonOf<DocumentTemplateSummary[]>>({
    url: uri`/employee/document-templates/activeByGroupId`.toString(),
    method: 'GET',
    params
  })
  return json.map(e => deserializeJsonDocumentTemplateSummary(e))
}


/**
* Generated from evaka.core.document.DocumentTemplateController.getTemplate
*/
export async function getTemplate(
  request: {
    templateId: DocumentTemplateId
  }
): Promise<DocumentTemplate> {
  const { data: json } = await client.request<JsonOf<DocumentTemplate>>({
    url: uri`/employee/document-templates/${request.templateId}`.toString(),
    method: 'GET'
  })
  return deserializeJsonDocumentTemplate(json)
}


/**
* Generated from evaka.core.document.DocumentTemplateController.getTemplates
*/
export async function getTemplates(): Promise<DocumentTemplateSummary[]> {
  const { data: json } = await client.request<JsonOf<DocumentTemplateSummary[]>>({
    url: uri`/employee/document-templates`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonDocumentTemplateSummary(e))
}


/**
* Generated from evaka.core.document.DocumentTemplateController.importTemplate
*/
export async function importTemplate(
  request: {
    body: DocumentTemplateImportRequest
  }
): Promise<DocumentTemplate> {
  const { data: json } = await client.request<JsonOf<DocumentTemplate>>({
    url: uri`/employee/document-templates/import`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<DocumentTemplateImportRequest>
  })
  return deserializeJsonDocumentTemplate(json)
}


/**
* Generated from evaka.core.document.DocumentTemplateController.publishTemplate
*/
export async function publishTemplate(
  request: {
    templateId: DocumentTemplateId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}/publish`.toString(),
    method: 'PUT'
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.updateDraftTemplateBasics
*/
export async function updateDraftTemplateBasics(
  request: {
    templateId: DocumentTemplateId,
    body: DocumentTemplateBasicsRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<DocumentTemplateBasicsRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.updateDraftTemplateContent
*/
export async function updateDraftTemplateContent(
  request: {
    templateId: DocumentTemplateId,
    body: DocumentTemplateContent
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}/content`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<DocumentTemplateContent>
  })
  return json
}


/**
* Generated from evaka.core.document.DocumentTemplateController.updateTemplateValidity
*/
export async function updateTemplateValidity(
  request: {
    templateId: DocumentTemplateId,
    body: DateRange
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/document-templates/${request.templateId}/validity`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<DateRange>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.acceptChildDocumentDecision
*/
export async function acceptChildDocumentDecision(
  request: {
    documentId: ChildDocumentId,
    body: AcceptChildDocumentDecisionRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/accept`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<AcceptChildDocumentDecisionRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.annulChildDocumentDecision
*/
export async function annulChildDocumentDecision(
  request: {
    documentId: ChildDocumentId,
    body: AnnulChildDocumentDecisionRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/annul`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<AnnulChildDocumentDecisionRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.closeCase
*/
export async function closeCase(
  request: {
    caseId: CaseProcessId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/cases/${request.caseId}/close`.toString(),
    method: 'POST'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.createChildDocumentAttachment
*/
export async function createChildDocumentAttachment(
  request: {
    documentId: ChildDocumentId,
    body: ChildDocumentAttachmentRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/attachments`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<ChildDocumentAttachmentRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.createDecisionDocument
*/
export async function createDecisionDocument(
  request: {
    body: ChildDocumentCreateRequest
  }
): Promise<ChildDocumentId> {
  const { data: json } = await client.request<JsonOf<ChildDocumentId>>({
    url: uri`/employee/child-documents/decision`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<ChildDocumentCreateRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.createDocument
*/
export async function createDocument(
  request: {
    body: ChildDocumentCreateRequest
  }
): Promise<ChildDocumentId> {
  const { data: json } = await client.request<JsonOf<ChildDocumentId>>({
    url: uri`/employee/child-documents/document`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<ChildDocumentCreateRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.createDocuments
*/
export async function createDocuments(
  request: {
    body: ChildDocumentsCreateRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<ChildDocumentsCreateRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.deleteChildDocumentAttachment
*/
export async function deleteChildDocumentAttachment(
  request: {
    documentId: ChildDocumentId,
    attachedDocumentId: ChildDocumentId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/attachments/${request.attachedDocumentId}`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.deleteDraftDocument
*/
export async function deleteDraftDocument(
  request: {
    documentId: ChildDocumentId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.downloadChildDocument
*/
export function downloadChildDocument(
  request: {
    documentId: ChildDocumentId,
    version?: number | null
  }
): { url: Uri } {
  const params = createUrlSearchParams(
    ['version', request.version?.toString()]
  )
  return {
    url: uri`/employee/child-documents/${request.documentId}/pdf`.withBaseUrl(client.defaults.baseURL ?? '').appendQuery(params)
  }
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.downloadChildDocumentAttachment
*/
export function downloadChildDocumentAttachment(
  request: {
    documentId: ChildDocumentId,
    versionId: ChildDocumentPublishedVersionId
  }
): { url: Uri } {
  return {
    url: uri`/employee/child-documents/${request.documentId}/attachments/${request.versionId}/pdf`.withBaseUrl(client.defaults.baseURL ?? '')
  }
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getAcceptedChildDocumentDecisions
*/
export async function getAcceptedChildDocumentDecisions(
  request: {
    documentId: ChildDocumentId
  }
): Promise<AcceptedChildDecisions[]> {
  const params = createUrlSearchParams(
    ['documentId', request.documentId]
  )
  const { data: json } = await client.request<JsonOf<AcceptedChildDecisions[]>>({
    url: uri`/employee/child-documents/accepted-decisions`.toString(),
    method: 'GET',
    params
  })
  return json.map(e => deserializeJsonAcceptedChildDecisions(e))
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getCaseDocumentTemplateOptions
*/
export async function getCaseDocumentTemplateOptions(
  request: {
    childId: PersonId
  }
): Promise<CaseDocumentTemplateOption[]> {
  const params = createUrlSearchParams(
    ['childId', request.childId]
  )
  const { data: json } = await client.request<JsonOf<CaseDocumentTemplateOption[]>>({
    url: uri`/employee/child-documents/case-document-templates`.toString(),
    method: 'GET',
    params
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getCases
*/
export async function getCases(
  request: {
    childId: PersonId
  }
): Promise<ChildDocumentCase[]> {
  const params = createUrlSearchParams(
    ['childId', request.childId]
  )
  const { data: json } = await client.request<JsonOf<ChildDocumentCase[]>>({
    url: uri`/employee/child-documents/cases`.toString(),
    method: 'GET',
    params
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getChildDocumentAttachmentCandidates
*/
export async function getChildDocumentAttachmentCandidates(
  request: {
    documentId: ChildDocumentId
  }
): Promise<ChildDocumentAttachmentCandidate[]> {
  const { data: json } = await client.request<JsonOf<ChildDocumentAttachmentCandidate[]>>({
    url: uri`/employee/child-documents/${request.documentId}/attachment-candidates`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonChildDocumentAttachmentCandidate(e))
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getChildDocumentAttachments
*/
export async function getChildDocumentAttachments(
  request: {
    documentId: ChildDocumentId
  }
): Promise<ChildDocumentAttachmentWithPermission[]> {
  const { data: json } = await client.request<JsonOf<ChildDocumentAttachmentWithPermission[]>>({
    url: uri`/employee/child-documents/${request.documentId}/attachments`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonChildDocumentAttachmentWithPermission(e))
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getChildDocumentDecisionMakers
*/
export async function getChildDocumentDecisionMakers(
  request: {
    documentId: ChildDocumentId
  }
): Promise<Employee[]> {
  const { data: json } = await client.request<JsonOf<Employee[]>>({
    url: uri`/employee/child-documents/${request.documentId}/decision-makers`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonEmployee(e))
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getDocument
*/
export async function getDocument(
  request: {
    documentId: ChildDocumentId
  }
): Promise<ChildDocumentWithPermittedActions> {
  const { data: json } = await client.request<JsonOf<ChildDocumentWithPermittedActions>>({
    url: uri`/employee/child-documents/${request.documentId}`.toString(),
    method: 'GET'
  })
  return deserializeJsonChildDocumentWithPermittedActions(json)
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getDocumentEditStatus
*/
export async function getDocumentEditStatus(
  request: {
    documentId: ChildDocumentId
  }
): Promise<DocumentEditStatus> {
  const { data: json } = await client.request<JsonOf<DocumentEditStatus>>({
    url: uri`/employee/child-documents/${request.documentId}/edit-status`.toString(),
    method: 'GET'
  })
  return deserializeJsonDocumentEditStatus(json)
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getDocuments
*/
export async function getDocuments(
  request: {
    childId: PersonId
  }
): Promise<ChildDocumentSummaryWithPermittedActions[]> {
  const params = createUrlSearchParams(
    ['childId', request.childId]
  )
  const { data: json } = await client.request<JsonOf<ChildDocumentSummaryWithPermittedActions[]>>({
    url: uri`/employee/child-documents`.toString(),
    method: 'GET',
    params
  })
  return json.map(e => deserializeJsonChildDocumentSummaryWithPermittedActions(e))
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.getNonCompletedChildDocumentChildIds
*/
export async function getNonCompletedChildDocumentChildIds(
  request: {
    templateId: DocumentTemplateId,
    groupId: GroupId
  }
): Promise<PersonId[]> {
  const params = createUrlSearchParams(
    ['templateId', request.templateId],
    ['groupId', request.groupId]
  )
  const { data: json } = await client.request<JsonOf<PersonId[]>>({
    url: uri`/employee/child-documents/non-completed`.toString(),
    method: 'GET',
    params
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.nextDocumentStatus
*/
export async function nextDocumentStatus(
  request: {
    documentId: ChildDocumentId,
    body: StatusChangeRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/next-status`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<StatusChangeRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.planArchiveChildDocument
*/
export async function planArchiveChildDocument(
  request: {
    documentId: ChildDocumentId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/archive`.toString(),
    method: 'POST'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.prevDocumentStatus
*/
export async function prevDocumentStatus(
  request: {
    documentId: ChildDocumentId,
    body: StatusChangeRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/prev-status`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<StatusChangeRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.proposeChildDocumentDecision
*/
export async function proposeChildDocumentDecision(
  request: {
    documentId: ChildDocumentId,
    body: ProposeChildDocumentDecisionRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/propose-decision`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<ProposeChildDocumentDecisionRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.publishDocument
*/
export async function publishDocument(
  request: {
    documentId: ChildDocumentId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/publish`.toString(),
    method: 'PUT'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.rejectChildDocumentDecision
*/
export async function rejectChildDocumentDecision(
  request: {
    documentId: ChildDocumentId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/reject`.toString(),
    method: 'POST'
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.takeDocumentWriteLock
*/
export async function takeDocumentWriteLock(
  request: {
    documentId: ChildDocumentId
  }
): Promise<DocumentLockResponse> {
  const { data: json } = await client.request<JsonOf<DocumentLockResponse>>({
    url: uri`/employee/child-documents/${request.documentId}/lock`.toString(),
    method: 'PUT'
  })
  return deserializeJsonDocumentLockResponse(json)
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.updateChildDocumentDecisionValidity
*/
export async function updateChildDocumentDecisionValidity(
  request: {
    documentId: ChildDocumentId,
    body: UpdateChildDocumentDecisionValidityRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/child-documents/${request.documentId}/validity`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<UpdateChildDocumentDecisionValidityRequest>
  })
  return json
}


/**
* Generated from evaka.core.document.childdocument.ChildDocumentController.updateDocumentContent
*/
export async function updateDocumentContent(
  request: {
    documentId: ChildDocumentId,
    body: UpdateChildDocumentContentRequest
  }
): Promise<UpdateChildDocumentContentResponse> {
  const { data: json } = await client.request<JsonOf<UpdateChildDocumentContentResponse>>({
    url: uri`/employee/child-documents/${request.documentId}/content`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<UpdateChildDocumentContentRequest>
  })
  return json
}
