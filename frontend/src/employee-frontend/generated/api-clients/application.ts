// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// GENERATED FILE: no manual modifications

import type { AcceptDecisionRequest } from 'lib-common/generated/api-types/application'
import type { AcceptPlacementProposalRequest } from 'lib-common/generated/api-types/application'
import type { ApplicationId } from 'lib-common/generated/api-types/shared'
import type { ApplicationNote } from 'lib-common/generated/api-types/application'
import type { ApplicationNoteId } from 'lib-common/generated/api-types/shared'
import type { ApplicationNoteResponse } from 'lib-common/generated/api-types/application'
import type { ApplicationResponse } from 'lib-common/generated/api-types/application'
import type { ApplicationUpdate } from 'lib-common/generated/api-types/application'
import type { AttachmentId } from 'lib-common/generated/api-types/shared'
import type { DaycareId } from 'lib-common/generated/api-types/shared'
import type { DaycarePlacementPlan } from 'lib-common/generated/api-types/application'
import type { DecisionDraftGroup } from 'lib-common/generated/api-types/application'
import type { DecisionDraftUpdate } from 'lib-common/generated/api-types/decision'
import type { DecisionId } from 'lib-common/generated/api-types/shared'
import type { DecisionIndividualReasoningId } from 'lib-common/generated/api-types/shared'
import type { JsonCompatible } from 'lib-common/json'
import type { JsonOf } from 'lib-common/json'
import LocalDate from 'lib-common/local-date'
import type { NoteRequest } from 'lib-common/generated/api-types/application'
import type { PagedApplicationSummaries } from 'lib-common/generated/api-types/application'
import type { PaperApplicationCreateRequest } from 'lib-common/generated/api-types/application'
import type { PersonApplicationSummary } from 'lib-common/generated/api-types/application'
import type { PersonId } from 'lib-common/generated/api-types/shared'
import type { PlacementDesktopDaycare } from 'lib-common/generated/api-types/application'
import type { PlacementDraftUpdateRequest } from 'lib-common/generated/api-types/application'
import type { PlacementDraftUpdateResponse } from 'lib-common/generated/api-types/application'
import type { PlacementPlanDraft } from 'lib-common/generated/api-types/placement'
import type { PlacementProposalConfirmationUpdate } from 'lib-common/generated/api-types/application'
import type { PlacementToolValidation } from 'lib-common/generated/api-types/application'
import type { PreschoolTerm } from 'lib-common/generated/api-types/daycare'
import type { RejectDecisionRequest } from 'lib-common/generated/api-types/application'
import type { SearchApplicationRequest } from 'lib-common/generated/api-types/application'
import type { SimpleApplicationAction } from 'lib-common/generated/api-types/application'
import type { SimpleBatchRequest } from 'lib-common/generated/api-types/application'
import type { UnitApplications } from 'lib-common/generated/api-types/application'
import type { Uri } from 'lib-common/uri'
import { AxiosProgressEvent } from 'axios'
import { client } from '../../api/client'
import { createFormData } from 'lib-common/api'
import { createUrlSearchParams } from 'lib-common/api'
import { deserializeJsonApplicationNote } from 'lib-common/generated/api-types/application'
import { deserializeJsonApplicationNoteResponse } from 'lib-common/generated/api-types/application'
import { deserializeJsonApplicationResponse } from 'lib-common/generated/api-types/application'
import { deserializeJsonDecisionDraftGroup } from 'lib-common/generated/api-types/application'
import { deserializeJsonPagedApplicationSummaries } from 'lib-common/generated/api-types/application'
import { deserializeJsonPersonApplicationSummary } from 'lib-common/generated/api-types/application'
import { deserializeJsonPlacementDesktopDaycare } from 'lib-common/generated/api-types/application'
import { deserializeJsonPlacementDraftUpdateResponse } from 'lib-common/generated/api-types/application'
import { deserializeJsonPlacementPlanDraft } from 'lib-common/generated/api-types/placement'
import { deserializeJsonPreschoolTerm } from 'lib-common/generated/api-types/daycare'
import { deserializeJsonUnitApplications } from 'lib-common/generated/api-types/application'
import { uri } from 'lib-common/uri'


/**
* Generated from evaka.core.application.ApplicationControllerV2.acceptDecision
*/
export async function acceptDecision(
  request: {
    applicationId: ApplicationId,
    body: AcceptDecisionRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/accept-decision`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<AcceptDecisionRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.acceptPlacementProposal
*/
export async function acceptPlacementProposal(
  request: {
    unitId: DaycareId,
    body: AcceptPlacementProposalRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/placement-proposals/${request.unitId}/accept`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<AcceptPlacementProposalRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.cancelApplication
*/
export async function cancelApplication(
  request: {
    applicationId: ApplicationId,
    confidential?: boolean | null
  }
): Promise<void> {
  const params = createUrlSearchParams(
    ['confidential', request.confidential?.toString()]
  )
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/cancel-application`.toString(),
    method: 'POST',
    params
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.createPaperApplication
*/
export async function createPaperApplication(
  request: {
    body: PaperApplicationCreateRequest
  }
): Promise<ApplicationId> {
  const { data: json } = await client.request<JsonOf<ApplicationId>>({
    url: uri`/employee/applications`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<PaperApplicationCreateRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.createPlacementPlan
*/
export async function createPlacementPlan(
  request: {
    applicationId: ApplicationId,
    body: DaycarePlacementPlan
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/create-placement-plan`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<DaycarePlacementPlan>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getApplicationDetails
*/
export async function getApplicationDetails(
  request: {
    applicationId: ApplicationId
  }
): Promise<ApplicationResponse> {
  const { data: json } = await client.request<JsonOf<ApplicationResponse>>({
    url: uri`/employee/applications/${request.applicationId}`.toString(),
    method: 'GET'
  })
  return deserializeJsonApplicationResponse(json)
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getApplicationSummaries
*/
export async function getApplicationSummaries(
  request: {
    body: SearchApplicationRequest
  }
): Promise<PagedApplicationSummaries> {
  const { data: json } = await client.request<JsonOf<PagedApplicationSummaries>>({
    url: uri`/employee/applications/search`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<SearchApplicationRequest>
  })
  return deserializeJsonPagedApplicationSummaries(json)
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getChildApplicationSummaries
*/
export async function getChildApplicationSummaries(
  request: {
    childId: PersonId
  }
): Promise<PersonApplicationSummary[]> {
  const { data: json } = await client.request<JsonOf<PersonApplicationSummary[]>>({
    url: uri`/employee/applications/by-child/${request.childId}`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonPersonApplicationSummary(e))
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getDecisionDrafts
*/
export async function getDecisionDrafts(
  request: {
    applicationId: ApplicationId
  }
): Promise<DecisionDraftGroup> {
  const { data: json } = await client.request<JsonOf<DecisionDraftGroup>>({
    url: uri`/employee/applications/${request.applicationId}/decision-drafts`.toString(),
    method: 'GET'
  })
  return deserializeJsonDecisionDraftGroup(json)
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getGuardianApplicationSummaries
*/
export async function getGuardianApplicationSummaries(
  request: {
    guardianId: PersonId
  }
): Promise<PersonApplicationSummary[]> {
  const { data: json } = await client.request<JsonOf<PersonApplicationSummary[]>>({
    url: uri`/employee/applications/by-guardian/${request.guardianId}`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonPersonApplicationSummary(e))
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getPlacementPlanDraft
*/
export async function getPlacementPlanDraft(
  request: {
    applicationId: ApplicationId
  }
): Promise<PlacementPlanDraft> {
  const { data: json } = await client.request<JsonOf<PlacementPlanDraft>>({
    url: uri`/employee/applications/${request.applicationId}/placement-draft`.toString(),
    method: 'GET'
  })
  return deserializeJsonPlacementPlanDraft(json)
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.getUnitApplications
*/
export async function getUnitApplications(
  request: {
    unitId: DaycareId
  }
): Promise<UnitApplications> {
  const { data: json } = await client.request<JsonOf<UnitApplications>>({
    url: uri`/employee/applications/units/${request.unitId}`.toString(),
    method: 'GET'
  })
  return deserializeJsonUnitApplications(json)
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.previewDecisionDraftPdf
*/
export function previewDecisionDraftPdf(
  request: {
    applicationId: ApplicationId,
    decisionId: DecisionId,
    unitId: DaycareId,
    startDate: LocalDate,
    endDate: LocalDate,
    individualReasoningIds?: DecisionIndividualReasoningId[] | null
  }
): { url: Uri } {
  const params = createUrlSearchParams(
    ['unitId', request.unitId],
    ['startDate', request.startDate.formatIso()],
    ['endDate', request.endDate.formatIso()],
    ...(request.individualReasoningIds?.map((e): [string, string | null | undefined] => ['individualReasoningIds', e]) ?? [])
  )
  return {
    url: uri`/employee/applications/${request.applicationId}/decision-drafts/${request.decisionId}/preview`.withBaseUrl(client.defaults.baseURL ?? '').appendQuery(params)
  }
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.rejectDecision
*/
export async function rejectDecision(
  request: {
    applicationId: ApplicationId,
    body: RejectDecisionRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/reject-decision`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<RejectDecisionRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.respondToPlacementProposal
*/
export async function respondToPlacementProposal(
  request: {
    applicationId: ApplicationId,
    body: PlacementProposalConfirmationUpdate
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/respond-to-placement-proposal`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<PlacementProposalConfirmationUpdate>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.sendApplication
*/
export async function sendApplication(
  request: {
    applicationId: ApplicationId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/send-application`.toString(),
    method: 'POST'
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.setApplicationVerified
*/
export async function setApplicationVerified(
  request: {
    applicationId: ApplicationId,
    confidential?: boolean | null
  }
): Promise<void> {
  const params = createUrlSearchParams(
    ['confidential', request.confidential?.toString()]
  )
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/set-verified`.toString(),
    method: 'POST',
    params
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.simpleApplicationAction
*/
export async function simpleApplicationAction(
  request: {
    applicationId: ApplicationId,
    action: SimpleApplicationAction
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/${request.action}`.toString(),
    method: 'POST'
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.simpleBatchAction
*/
export async function simpleBatchAction(
  request: {
    action: SimpleApplicationAction,
    body: SimpleBatchRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/batch/actions/${request.action}`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<SimpleBatchRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.updateAndSendApplication
*/
export async function updateAndSendApplication(
  request: {
    applicationId: ApplicationId,
    body: ApplicationUpdate
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/actions/update-and-send-application`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<ApplicationUpdate>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.updateApplication
*/
export async function updateApplication(
  request: {
    applicationId: ApplicationId,
    body: ApplicationUpdate
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<ApplicationUpdate>
  })
  return json
}


/**
* Generated from evaka.core.application.ApplicationControllerV2.updateDecisionDrafts
*/
export async function updateDecisionDrafts(
  request: {
    applicationId: ApplicationId,
    body: DecisionDraftUpdate[]
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/applications/${request.applicationId}/decision-drafts`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<DecisionDraftUpdate[]>
  })
  return json
}


/**
* Generated from evaka.core.application.PlacementToolController.createPlacementToolApplications
*/
export async function createPlacementToolApplications(
  request: {
    file: File
  },
  options?: {
    onUploadProgress?: (event: AxiosProgressEvent) => void
  }
): Promise<AttachmentId> {
  const data = createFormData(
    ['file', request.file]
  )
  const { data: json } = await client.request<JsonOf<AttachmentId>>({
    url: uri`/employee/placement-tool`.toString(),
    method: 'POST',
    headers: {
      'Content-Type': 'multipart/form-data'
    },
    onUploadProgress: options?.onUploadProgress,
    data
  })
  return json
}


/**
* Generated from evaka.core.application.PlacementToolController.getNextPreschoolTerm
*/
export async function getNextPreschoolTerm(): Promise<PreschoolTerm[]> {
  const { data: json } = await client.request<JsonOf<PreschoolTerm[]>>({
    url: uri`/employee/placement-tool/next-term`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonPreschoolTerm(e))
}


/**
* Generated from evaka.core.application.PlacementToolController.validatePlacementToolApplications
*/
export async function validatePlacementToolApplications(
  request: {
    file: File
  },
  options?: {
    onUploadProgress?: (event: AxiosProgressEvent) => void
  }
): Promise<PlacementToolValidation> {
  const data = createFormData(
    ['file', request.file]
  )
  const { data: json } = await client.request<JsonOf<PlacementToolValidation>>({
    url: uri`/employee/placement-tool/validation`.toString(),
    method: 'POST',
    headers: {
      'Content-Type': 'multipart/form-data'
    },
    onUploadProgress: options?.onUploadProgress,
    data
  })
  return json
}


/**
* Generated from evaka.core.application.notes.NoteController.createNote
*/
export async function createNote(
  request: {
    applicationId: ApplicationId,
    body: NoteRequest
  }
): Promise<ApplicationNote> {
  const { data: json } = await client.request<JsonOf<ApplicationNote>>({
    url: uri`/employee/note/application/${request.applicationId}`.toString(),
    method: 'POST',
    data: request.body satisfies JsonCompatible<NoteRequest>
  })
  return deserializeJsonApplicationNote(json)
}


/**
* Generated from evaka.core.application.notes.NoteController.deleteNote
*/
export async function deleteNote(
  request: {
    noteId: ApplicationNoteId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/note/${request.noteId}`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.application.notes.NoteController.getNotes
*/
export async function getNotes(
  request: {
    applicationId: ApplicationId
  }
): Promise<ApplicationNoteResponse[]> {
  const { data: json } = await client.request<JsonOf<ApplicationNoteResponse[]>>({
    url: uri`/employee/note/application/${request.applicationId}`.toString(),
    method: 'GET'
  })
  return json.map(e => deserializeJsonApplicationNoteResponse(e))
}


/**
* Generated from evaka.core.application.notes.NoteController.updateNote
*/
export async function updateNote(
  request: {
    noteId: ApplicationNoteId,
    body: NoteRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/note/${request.noteId}`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<NoteRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.notes.NoteController.updateServiceWorkerNote
*/
export async function updateServiceWorkerNote(
  request: {
    applicationId: ApplicationId,
    body: NoteRequest
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/note/service-worker/application/${request.applicationId}`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<NoteRequest>
  })
  return json
}


/**
* Generated from evaka.core.application.placementdesktop.PlacementDesktopController.deleteApplicationPlacementDraft
*/
export async function deleteApplicationPlacementDraft(
  request: {
    applicationId: ApplicationId
  }
): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/placement-desktop/applications/${request.applicationId}/placement-draft`.toString(),
    method: 'DELETE'
  })
  return json
}


/**
* Generated from evaka.core.application.placementdesktop.PlacementDesktopController.getPlacementDesktopDaycare
*/
export async function getPlacementDesktopDaycare(
  request: {
    unitId: DaycareId,
    occupancyStart?: LocalDate | null
  }
): Promise<PlacementDesktopDaycare> {
  const params = createUrlSearchParams(
    ['occupancyStart', request.occupancyStart?.formatIso()]
  )
  const { data: json } = await client.request<JsonOf<PlacementDesktopDaycare>>({
    url: uri`/employee/placement-desktop/daycares/${request.unitId}`.toString(),
    method: 'GET',
    params
  })
  return deserializeJsonPlacementDesktopDaycare(json)
}


/**
* Generated from evaka.core.application.placementdesktop.PlacementDesktopController.getPlacementDesktopDaycares
*/
export async function getPlacementDesktopDaycares(
  request: {
    unitIds?: DaycareId[] | null,
    occupancyStart?: LocalDate | null
  }
): Promise<PlacementDesktopDaycare[]> {
  const params = createUrlSearchParams(
    ...(request.unitIds?.map((e): [string, string | null | undefined] => ['unitIds', e]) ?? []),
    ['occupancyStart', request.occupancyStart?.formatIso()]
  )
  const { data: json } = await client.request<JsonOf<PlacementDesktopDaycare[]>>({
    url: uri`/employee/placement-desktop/daycares`.toString(),
    method: 'GET',
    params
  })
  return json.map(e => deserializeJsonPlacementDesktopDaycare(e))
}


/**
* Generated from evaka.core.application.placementdesktop.PlacementDesktopController.upsertApplicationPlacementDraft
*/
export async function upsertApplicationPlacementDraft(
  request: {
    applicationId: ApplicationId,
    body: PlacementDraftUpdateRequest
  }
): Promise<PlacementDraftUpdateResponse> {
  const { data: json } = await client.request<JsonOf<PlacementDraftUpdateResponse>>({
    url: uri`/employee/placement-desktop/applications/${request.applicationId}/placement-draft`.toString(),
    method: 'PUT',
    data: request.body satisfies JsonCompatible<PlacementDraftUpdateRequest>
  })
  return deserializeJsonPlacementDraftUpdateResponse(json)
}
