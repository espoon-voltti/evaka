// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type {
  ChildId,
  DaycareId,
  PersonId
} from 'lib-common/generated/api-types/shared'
import { Queries } from 'lib-common/query'

import {
  acceptAbsenceApplication,
  getAbsenceApplications,
  rejectAbsenceApplication
} from '../../generated/api-clients/absence'
import {
  createPaperApplication,
  getChildApplicationSummaries
} from '../../generated/api-clients/application'
import {
  createAssistanceAction,
  createAssistanceFactor,
  createDaycareAssistance,
  createOtherAssistanceMeasure,
  createPreschoolAssistance,
  deleteAssistanceAction,
  deleteAssistanceFactor,
  deleteDaycareAssistance,
  deleteOtherAssistanceMeasure,
  deletePreschoolAssistance,
  getChildAssistance,
  updateAssistanceAction,
  updateAssistanceFactor,
  updateDaycareAssistance,
  updateOtherAssistanceMeasure,
  updatePreschoolAssistance
} from '../../generated/api-clients/assistance'
import {
  createAssistanceNeedVoucherCoefficient,
  deleteAssistanceNeedVoucherCoefficient,
  getAssistanceNeedVoucherCoefficients,
  updateAssistanceNeedVoucherCoefficient
} from '../../generated/api-clients/assistanceneed'
import {
  createBackupCare,
  deleteBackupCare,
  getChildBackupCares,
  updateBackupCare
} from '../../generated/api-clients/backupcare'
import {
  createBackupPickup,
  deleteBackupPickup,
  getBackupPickups,
  updateBackupPickup
} from '../../generated/api-clients/backuppickup'
import { getChildDocumentMetadata } from '../../generated/api-clients/caseprocess'
import {
  deleteDailyServiceTimes,
  getDailyServiceTimes,
  postDailyServiceTimes,
  putDailyServiceTimes,
  putDailyServiceTimesEnd
} from '../../generated/api-clients/dailyservicetimes'
import {
  getAdditionalInfo,
  getChild,
  updateAdditionalInfo
} from '../../generated/api-clients/daycare'
import {
  createDocument,
  deleteDraftDocument,
  getDocument,
  getDocuments,
  nextDocumentStatus,
  prevDocumentStatus,
  publishDocument,
  takeDocumentWriteLock,
  updateDocumentContent,
  planArchiveChildDocument,
  getChildDocumentDecisionMakers,
  acceptChildDocumentDecision,
  annulChildDocumentDecision,
  rejectChildDocumentDecision,
  proposeChildDocumentDecision,
  getAcceptedChildDocumentDecisions,
  updateChildDocumentDecisionValidity,
  createDecisionDocument,
  getCases,
  getCaseDocumentTemplateOptions,
  closeCase,
  getChildDocumentAttachments,
  getChildDocumentAttachmentCandidates,
  createChildDocumentAttachment,
  deleteChildDocumentAttachment
} from '../../generated/api-clients/document'
import {
  getFamilyContactSummary,
  getFosterParents,
  updateFamilyContactDetails,
  updateFamilyContactPriority
} from '../../generated/api-clients/family'
import {
  createFeeAlteration,
  deleteFeeAlteration,
  getFeeAlterations,
  updateFeeAlteration
} from '../../generated/api-clients/invoicing'
import {
  createPedagogicalDocument,
  deletePedagogicalDocument,
  getChildPedagogicalDocuments,
  updatePedagogicalDocument
} from '../../generated/api-clients/pedagogicaldocument'
import {
  getPersonGuardians,
  updateGuardianEvakaRights
} from '../../generated/api-clients/person'
import {
  createPlacement,
  deletePlacement,
  getChildPlacements,
  updatePlacementById
} from '../../generated/api-clients/placement'
import {
  acceptServiceApplication,
  deleteServiceNeed,
  getChildServiceApplications,
  postServiceNeed,
  putServiceNeed,
  rejectServiceApplication
} from '../../generated/api-clients/serviceneed'
import { childDocumentDecisionsReportNotificationCountQuery } from '../../queries'
import { unitGroupDetailsQuery, unitNotificationsQuery } from '../unit/queries'

const q = new Queries()

export const childQuery = q.query(getChild)

export const guardiansQuery = q.query(getPersonGuardians)

export const updateGuardianEvakaRightsMutation = q.mutation(
  updateGuardianEvakaRights,
  [({ childId }) => guardiansQuery({ personId: childId })]
)

export const placementsQuery = q.query(getChildPlacements)

export const createPlacementMutation = q.mutation(createPlacement, [
  ({ body }) => placementsQuery({ childId: body.childId }),
  // Refresh permitted actions
  ({ body }) => childQuery({ childId: body.childId })
])

export const backupCaresQuery = q.query(getChildBackupCares)

export const createBackupCareMutation = q.mutation(createBackupCare, [
  backupCaresQuery.prefix
])

export const updateBackupCareMutation = q.parametricMutation<{
  unitId: DaycareId
}>()(updateBackupCare, [
  ({ unitId }) => unitNotificationsQuery({ daycareId: unitId }),
  unitGroupDetailsQuery.prefix,
  backupCaresQuery.prefix
])

export const deleteBackupCareMutation = q.mutation(deleteBackupCare, [
  backupCaresQuery.prefix
])

export const updatePlacementMutation = q.mutation(updatePlacementById, [
  placementsQuery.prefix,
  backupCaresQuery.prefix,
  // Refresh permitted actions
  childQuery.prefix
])

export const deletePlacementMutation = q.mutation(deletePlacement, [
  placementsQuery.prefix,
  backupCaresQuery.prefix,
  // Refresh permitted actions
  childQuery.prefix
])

export const createServiceNeedMutation = q.mutation(postServiceNeed, [
  placementsQuery.prefix
])

export const updateServiceNeedMutation = q.mutation(putServiceNeed, [
  placementsQuery.prefix
])

export const deleteServiceNeedMutation = q.mutation(deleteServiceNeed, [
  placementsQuery.prefix
])

export const childDocumentsQuery = q.query(getDocuments)

export const childDocumentCasesQuery = q.query(getCases)

export const caseDocumentTemplateOptionsQuery = q.query(
  getCaseDocumentTemplateOptions
)

export const childDocumentQuery = q.query(getDocument, {
  refetchOnMount: 'always',
  refetchOnWindowFocus: false
})

export const childDocumentAttachmentsQuery = q.query(
  getChildDocumentAttachments
)

export const childDocumentAttachmentCandidatesQuery = q.query(
  getChildDocumentAttachmentCandidates
)

export const createChildDocumentAttachmentMutation = q.parametricMutation<{
  childId: ChildId
}>()(createChildDocumentAttachment, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ documentId }) => childDocumentAttachmentsQuery({ documentId }),
  ({ documentId }) => childDocumentAttachmentCandidatesQuery({ documentId })
])

export const deleteChildDocumentAttachmentMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteChildDocumentAttachment, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ documentId }) => childDocumentAttachmentsQuery({ documentId }),
  ({ documentId }) => childDocumentAttachmentCandidatesQuery({ documentId })
])

export const childDocumentDecisionMakersQuery = q.query(
  getChildDocumentDecisionMakers
)

export const acceptedChildDocumentDecisionsQuery = q.query(
  getAcceptedChildDocumentDecisions
)

export const childDocumentMetadataQuery = q.query(getChildDocumentMetadata)

export const childDocumentWriteLockQuery = q.query(takeDocumentWriteLock, {
  refetchOnMount: 'always',
  refetchOnWindowFocus: false
})

export const createChildDocumentMutation = q.mutation(createDocument, [
  ({ body: { childId } }) => childDocumentsQuery({ childId }),
  ({ body: { childId } }) => childDocumentCasesQuery({ childId }),
  ({ body: { childId } }) => caseDocumentTemplateOptionsQuery({ childId })
])

export const createChildDecisionDocumentMutation = q.mutation(
  createDecisionDocument,
  [
    ({ body: { childId } }) => childDocumentsQuery({ childId }),
    ({ body: { childId } }) => childDocumentCasesQuery({ childId }),
    ({ body: { childId } }) => caseDocumentTemplateOptionsQuery({ childId })
  ]
)

export const closeCaseMutation = q.parametricMutation<{
  childId: ChildId
}>()(closeCase, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId })
])

export const updateChildDocumentContentMutation = q.mutation(
  updateDocumentContent
  // do not invalidate automatically because of auto-save
)

export const publishChildDocumentMutation = q.parametricMutation<{
  childId: ChildId
}>()(publishDocument, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  ({ documentId }) => childDocumentAttachmentsQuery({ documentId })
])

export const childDocumentNextStatusMutation = q.parametricMutation<{
  childId: ChildId
}>()(nextDocumentStatus, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  ({ documentId }) => childDocumentAttachmentsQuery({ documentId })
])

export const childDocumentPrevStatusMutation = q.parametricMutation<{
  childId: ChildId
}>()(prevDocumentStatus, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  ({ documentId }) => childDocumentAttachmentsQuery({ documentId })
])

export const deleteChildDocumentMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteDraftDocument, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId })
])

export const proposeChildDocumentDecisionMutation = q.parametricMutation<{
  childId: ChildId
}>()(proposeChildDocumentDecision, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  childDocumentDecisionsReportNotificationCountQuery
])

export const acceptChildDocumentDecisionMutation = q.parametricMutation<{
  childId: ChildId
}>()(acceptChildDocumentDecision, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  childDocumentDecisionsReportNotificationCountQuery
])

export const rejectChildDocumentDecisionMutation = q.parametricMutation<{
  childId: ChildId
}>()(rejectChildDocumentDecision, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId }),
  childDocumentDecisionsReportNotificationCountQuery
])

export const annulChildDocumentDecisionMutation = q.parametricMutation<{
  childId: ChildId
}>()(annulChildDocumentDecision, [
  ({ childId }) => childDocumentsQuery({ childId }),
  ({ childId }) => childDocumentCasesQuery({ childId }),
  ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
  ({ documentId }) => childDocumentQuery({ documentId })
])

export const updateChildDocumentDecisionValidityMutation =
  q.parametricMutation<{
    childId: ChildId
  }>()(updateChildDocumentDecisionValidity, [
    ({ childId }) => childDocumentsQuery({ childId }),
    ({ childId }) => childDocumentCasesQuery({ childId }),
    ({ childId }) => caseDocumentTemplateOptionsQuery({ childId }),
    ({ documentId }) => childDocumentQuery({ documentId })
  ])

export const planArchiveChildDocumentMutation = q.mutation(
  planArchiveChildDocument
)

export const getAbsenceApplicationsQuery = q.query(getAbsenceApplications)

export const acceptAbsenceApplicationMutation = q.mutation(
  acceptAbsenceApplication,
  [getAbsenceApplicationsQuery.prefix]
)

export const rejectAbsenceApplicationMutation = q.mutation(
  rejectAbsenceApplication,
  [getAbsenceApplicationsQuery.prefix]
)

export const childServiceApplicationsQuery = q.query(
  getChildServiceApplications
)

export const acceptServiceApplicationsMutation = q.parametricMutation<{
  childId: ChildId
}>()(acceptServiceApplication, [
  ({ childId }) => childServiceApplicationsQuery({ childId }),
  ({ childId }) => placementsQuery({ childId })
])

export const rejectServiceApplicationsMutation = q.parametricMutation<{
  childId: ChildId
}>()(rejectServiceApplication, [
  ({ childId }) => childServiceApplicationsQuery({ childId })
])

export const assistanceQuery = q.query(getChildAssistance)

export const createAssistanceActionMutation = q.mutation(
  createAssistanceAction,
  [({ childId }) => assistanceQuery({ child: childId })]
)

export const updateAssistanceActionMutation = q.parametricMutation<{
  childId: ChildId
}>()(updateAssistanceAction, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const deleteAssistanceActionMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteAssistanceAction, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const createAssistanceFactorMutation = q.mutation(
  createAssistanceFactor,
  [({ child }) => assistanceQuery({ child })]
)

export const updateAssistanceFactorMutation = q.parametricMutation<{
  childId: ChildId
}>()(updateAssistanceFactor, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const deleteAssistanceFactorMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteAssistanceFactor, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const createDaycareAssistanceMutation = q.mutation(
  createDaycareAssistance,
  [({ child }) => assistanceQuery({ child })]
)

export const updateDaycareAssistanceMutation = q.parametricMutation<{
  childId: ChildId
}>()(updateDaycareAssistance, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const deleteDaycareAssistanceMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteDaycareAssistance, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const createPreschoolAssistanceMutation = q.mutation(
  createPreschoolAssistance,
  [({ child }) => assistanceQuery({ child })]
)

export const updatePreschoolAssistanceMutation = q.parametricMutation<{
  childId: ChildId
}>()(updatePreschoolAssistance, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const deletePreschoolAssistanceMutation = q.parametricMutation<{
  childId: ChildId
}>()(deletePreschoolAssistance, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const createOtherAssistanceMeasureMutation = q.mutation(
  createOtherAssistanceMeasure,
  [({ child }) => assistanceQuery({ child })]
)

export const updateOtherAssistanceMeasureMutation = q.parametricMutation<{
  childId: ChildId
}>()(updateOtherAssistanceMeasure, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const deleteOtherAssistanceMeasureMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteOtherAssistanceMeasure, [
  ({ childId }) => assistanceQuery({ child: childId })
])

export const getBackupPickupsQuery = q.query(getBackupPickups)

export const createBackupPickupMutation = q.mutation(createBackupPickup, [
  ({ childId }) => getBackupPickupsQuery({ childId })
])

export const updateBackupPickupMutation = q.parametricMutation<{
  childId: ChildId
}>()(updateBackupPickup, [({ childId }) => getBackupPickupsQuery({ childId })])

export const deleteBackupPickupMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteBackupPickup, [({ childId }) => getBackupPickupsQuery({ childId })])

export const getFosterParentsQuery = q.query(getFosterParents)

export const getFeeAlterationsQuery = q.query(getFeeAlterations)

export const createFeeAlterationMutation = q.mutation(createFeeAlteration, [
  ({ body: { personId } }) => getFeeAlterationsQuery({ personId })
])

export const updateFeeAlterationMutation = q.mutation(updateFeeAlteration, [
  ({ body: { personId } }) => getFeeAlterationsQuery({ personId })
])

export const deleteFeeAlterationMutation = q.parametricMutation<{
  personId: PersonId
}>()(deleteFeeAlteration, [
  ({ personId }) => getFeeAlterationsQuery({ personId })
])

export const getChildApplicationSummariesQuery = q.query(
  getChildApplicationSummaries
)

export const getAssistanceNeedVoucherCoefficientsQuery = q.query(
  getAssistanceNeedVoucherCoefficients
)

export const createAssistanceNeedVoucherCoefficientMutation = q.mutation(
  createAssistanceNeedVoucherCoefficient,
  [({ childId }) => getAssistanceNeedVoucherCoefficientsQuery({ childId })]
)

export const updateAssistanceNeedVoucherCoefficientMutation =
  q.parametricMutation<{ childId: ChildId }>()(
    updateAssistanceNeedVoucherCoefficient,
    [({ childId }) => getAssistanceNeedVoucherCoefficientsQuery({ childId })]
  )

export const deleteAssistanceNeedVoucherCoefficientMutation =
  q.parametricMutation<{ childId: ChildId }>()(
    deleteAssistanceNeedVoucherCoefficient,
    [({ childId }) => getAssistanceNeedVoucherCoefficientsQuery({ childId })]
  )

export const getDailyServiceTimesQuery = q.query(getDailyServiceTimes)

export const postDailyServiceTimesMutation = q.mutation(postDailyServiceTimes, [
  ({ childId }) => getDailyServiceTimesQuery({ childId })
])

export const putDailyServiceTimesMutation = q.parametricMutation<{
  childId: ChildId
}>()(putDailyServiceTimes, [
  ({ childId }) => getDailyServiceTimesQuery({ childId })
])

export const putDailyServiceTimesEndMutation = q.parametricMutation<{
  childId: ChildId
}>()(putDailyServiceTimesEnd, [
  ({ childId }) => getDailyServiceTimesQuery({ childId })
])

export const deleteDailyServiceTimesMutation = q.parametricMutation<{
  childId: ChildId
}>()(deleteDailyServiceTimes, [
  ({ childId }) => getDailyServiceTimesQuery({ childId })
])

export const getAdditionalInfoQuery = q.query(getAdditionalInfo)

export const updateAdditionalInfoMutation = q.mutation(updateAdditionalInfo, [
  ({ childId }) => getAdditionalInfoQuery({ childId })
])

export const familyContactSummaryQuery = q.query(getFamilyContactSummary)

export const updateFamilyContactDetailsMutation = q.mutation(
  updateFamilyContactDetails,
  [({ body: { childId } }) => familyContactSummaryQuery({ childId })]
)

export const updateFamilyContactPriorityMutation = q.mutation(
  updateFamilyContactPriority,
  [({ body: { childId } }) => familyContactSummaryQuery({ childId })]
)

export const childPedagogicalDocumentsQuery = q.query(
  getChildPedagogicalDocuments
)

export const createPedagogicalDocumentMutation = q.mutation(
  createPedagogicalDocument,
  [({ body: { childId } }) => childPedagogicalDocumentsQuery({ childId })]
)

export const updatePedagogicalDocumentMutation = q.mutation(
  updatePedagogicalDocument,
  [({ body: { childId } }) => childPedagogicalDocumentsQuery({ childId })]
)

export const deletePedagogicalDocumentMutation = q.parametricMutation<{
  childId: ChildId
}>()(deletePedagogicalDocument, [
  ({ childId }) => childPedagogicalDocumentsQuery({ childId })
])

export const createPaperApplicationMutation = q.mutation(createPaperApplication)
