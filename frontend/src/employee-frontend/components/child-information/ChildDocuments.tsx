// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import orderBy from 'lodash/orderBy'
import uniqBy from 'lodash/uniqBy'
import React, { useMemo, useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import type { Result } from 'lib-common/api'
import { combine } from 'lib-common/api'
import DateRange from 'lib-common/date-range'
import { openEndedLocalDateRange } from 'lib-common/form/fields'
import { object, oneOf, required } from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import type { Action } from 'lib-common/generated/action'
import type {
  CaseStepAction,
  ChildDocumentCase,
  ChildDocumentSummary,
  ChildDocumentSummaryWithPermittedActions,
  ChildDocumentType,
  DocumentTemplateProcess,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type {
  ChildId,
  DocumentTemplateId
} from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import {
  constantQuery,
  useMutationResult,
  useQueryResult
} from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import { StaticChip } from 'lib-components/atoms/Chip'
import DisableableLink from 'lib-components/atoms/DisableableLink'
import Tooltip from 'lib-components/atoms/Tooltip'
import { AddButtonRow } from 'lib-components/atoms/buttons/AddButton'
import { Button } from 'lib-components/atoms/buttons/Button'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import Select, { SelectF } from 'lib-components/atoms/dropdowns/Select'
import Checkbox from 'lib-components/atoms/form/Checkbox'
import { ChildDocumentStateChip } from 'lib-components/document-templates/ChildDocumentStateChip'
import type { ChildDocumentCategory } from 'lib-components/document-templates/documents'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { AsyncFormModal } from 'lib-components/molecules/modals/FormModal'
import { H3, InformationText, Label } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { featureFlags } from 'lib-customizations/employee'
import { faFile, faPen } from 'lib-icons'

import { useTranslation } from '../../state/i18n'
import { renderResult } from '../async-rendering'
import { activeDocumentTemplateSummariesQuery } from '../document-templates/queries'

import {
  childDocumentCasesQuery,
  childDocumentsQuery,
  closeCaseMutation,
  createCaseDocumentMutation,
  createChildDecisionDocumentMutation,
  createChildDocumentMutation,
  updateChildDocumentDecisionValidityMutation
} from './queries'

const isCategoryEnabled = (category: ChildDocumentCategory) =>
  category === 'decision' || category === 'hearing'
    ? featureFlags.decisionChildDocumentTypes
    : category === 'external'
      ? featureFlags.citizenChildDocumentTypes
      : true

interface Permissions {
  createDocument: boolean
  createDecisionDocument: boolean
  closeCase: boolean
}

const canCreateType = (type: ChildDocumentType, permissions: Permissions) => {
  const category = getDocumentCategory(type)
  return (
    isCategoryEnabled(category) &&
    (category === 'decision' || category === 'hearing'
      ? permissions.createDecisionDocument
      : permissions.createDocument)
  )
}

const DocumentLink = React.memo(function DocumentLink({
  childId,
  document,
  permittedActions
}: {
  childId: ChildId
  document: ChildDocumentSummary
  permittedActions: Action.ChildDocument[]
}) {
  const { i18n } = useTranslation()
  return (
    <DisableableLink
      to={`/child-documents/${document.id}?childId=${childId}`}
      aria-label={i18n.childInformation.childDocuments.table.open}
      disabled={!permittedActions.includes('READ')}
      data-qa="open-document"
    >
      <FontAwesomeIcon icon={faFile} />
      <Gap $size="xs" $horizontal />
      <span>{document.templateName}</span>
    </DisableableLink>
  )
})

const validityForm = object({
  validity: required(openEndedLocalDateRange())
})

const DecisionValidityModal = React.memo(function DecisionValidityModal({
  onClose,
  document,
  childId,
  onSuccess
}: {
  onClose: () => void
  document: ChildDocumentSummary
  childId: ChildId
  onSuccess: () => void
}) {
  const { i18n, lang } = useTranslation()
  const { mutateAsync } = useMutationResult(
    updateChildDocumentDecisionValidityMutation
  )
  const form = useForm(
    validityForm,
    () => ({
      validity: openEndedLocalDateRange.fromRange(
        document.decision?.validity ??
          new DateRange(LocalDate.todayInHelsinkiTz(), null)
      )
    }),
    i18n.validationErrors
  )
  const { validity } = useFormFields(form)

  return (
    <AsyncFormModal
      title={i18n.childInformation.childDocuments.decisions.updateValidity}
      resolveAction={() =>
        mutateAsync({
          body: { newValidity: validity.value() },
          childId,
          documentId: document.id
        })
      }
      onSuccess={() => {
        onSuccess()
        onClose()
      }}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      resolveDisabled={!form.isValid()}
    >
      <FixedSpaceColumn>
        <Label>{i18n.childInformation.childDocuments.table.valid}</Label>
        <DateRangePickerF
          bind={validity}
          locale={lang}
          data-qa="decision-validity-picker"
        />
      </FixedSpaceColumn>
    </AsyncFormModal>
  )
})

const DecisionValidity = React.memo(function DecisionValidity({
  document,
  childId,
  permittedActions
}: {
  document: ChildDocumentSummary
  childId: ChildId
  permittedActions: Action.ChildDocument[]
}) {
  const { i18n } = useTranslation()
  const [modalOpen, setModalOpen] = useState(false)

  if (!document.decision?.validity) return null

  return (
    <FixedSpaceRow $alignItems="center" $spacing="xs">
      <span>
        {i18n.childInformation.childDocuments.table.valid}:{' '}
        <span data-qa="decision-validity">
          {document.decision.validity.format()}
        </span>
      </span>
      {document.decision.status === 'ACCEPTED' &&
        permittedActions.includes('UPDATE_DECISION_VALIDITY') && (
          <IconOnlyButton
            onClick={() => setModalOpen(true)}
            data-qa="edit-decision-validity"
            icon={faPen}
            aria-label={
              i18n.childInformation.childDocuments.decisions.updateValidity
            }
          />
        )}
      {modalOpen && (
        <DecisionValidityModal
          onClose={() => setModalOpen(false)}
          document={document}
          childId={childId}
          onSuccess={() => setModalOpen(false)}
        />
      )}
    </FixedSpaceRow>
  )
})

/** The dates and states that matter differ by document type */
const DocumentDetails = React.memo(function DocumentDetails({
  childId,
  document,
  permittedActions
}: {
  childId: ChildId
  document: ChildDocumentSummary
  permittedActions: Action.ChildDocument[]
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.table
  const category = getDocumentCategory(document.type)
  return (
    <FixedSpaceColumn $spacing="zero">
      <Detail>
        {t.modified}:{' '}
        <Tooltip tooltip={t.modifiedBy(document.modifiedBy)}>
          <span data-qa="document-modified-at">
            {document.modifiedAt.format()}
          </span>
        </Tooltip>
      </Detail>
      {category === 'internal' && (
        <Detail>
          {t.published}:{' '}
          <span data-qa="document-published-at">
            {document.publishedAt?.format() ?? '-'}
          </span>
        </Detail>
      )}
      {category !== 'internal' && (
        <Detail>
          {t.sent}:{' '}
          <span data-qa="document-sent-at">
            {document.publishedAt
              ? document.publishedAt.toLocalDate().format()
              : t.notSent}
          </span>
        </Detail>
      )}
      {category === 'external' && (
        <Detail>
          {t.answered}:{' '}
          <span data-qa="document-answered-at">
            {document.answeredAt
              ? `${document.answeredAt.toLocalDate().format()}${
                  document.answeredBy ? `, ${document.answeredBy.name}` : ''
                }`
              : t.unanswered}
          </span>
        </Detail>
      )}
      {category === 'decision' && document.decision?.validity && (
        <Detail>
          <DecisionValidity
            document={document}
            childId={childId}
            permittedActions={permittedActions}
          />
        </Detail>
      )}
    </FixedSpaceColumn>
  )
})

const StepActionButton = React.memo(function StepActionButton({
  childCase,
  action,
  label,
  dataQa
}: {
  childCase: ChildDocumentCase
  action: CaseStepAction
  label: string
  dataQa: string
}) {
  const [, navigate] = useLocation()
  const [choosing, setChoosing] = useState(false)
  const { mutateAsync: createCaseDocument } = useMutationResult(
    createCaseDocumentMutation
  )

  const create = async (templateId: DocumentTemplateId) => {
    const result = await createCaseDocument({
      childId: childCase.childId,
      caseId: childCase.id,
      body: { templateId }
    })
    if (result.isSuccess) navigate(`/child-documents/${result.value}`)
    return result
  }

  return (
    <>
      <Button
        primary={dataQa === 'next-step'}
        text={label}
        onClick={() =>
          action.templates.length === 1
            ? void create(action.templates[0].id)
            : setChoosing(true)
        }
        data-qa={dataQa}
      />
      {choosing && (
        <TemplateChoiceModal
          title={label}
          options={action.templates.map((t) => ({ id: t.id, name: t.name }))}
          onCreate={create}
          onClose={() => setChoosing(false)}
        />
      )}
    </>
  )
})

const TemplateChoiceModal = React.memo(function TemplateChoiceModal({
  title,
  options,
  onCreate,
  onClose
}: {
  title: string
  options: { id: DocumentTemplateId; name: string }[]
  onCreate: (templateId: DocumentTemplateId) => Promise<Result<unknown>>
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const form = useForm(
    object({ templateId: required(oneOf<DocumentTemplateId>()) }),
    () => ({
      templateId: {
        domValue: options[0]?.id ?? '',
        options: options.map((o) => ({
          domValue: o.id,
          value: o.id,
          label: o.name
        }))
      }
    }),
    i18n.validationErrors
  )
  const { templateId } = useFormFields(form)
  return (
    <AsyncFormModal
      title={title}
      resolveAction={() => onCreate(templateId.value())}
      onSuccess={onClose}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      resolveDisabled={!form.isValid()}
    >
      <Label>{i18n.childInformation.childDocuments.cases.selectTemplate}</Label>
      <SelectF bind={templateId} data-qa="case-template-select" />
    </AsyncFormModal>
  )
})

const CaseCard = React.memo(function CaseCard({
  childCase,
  documents,
  permissions
}: {
  childCase: ChildDocumentCase
  documents: ChildDocumentSummaryWithPermittedActions[]
  permissions: Permissions
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.cases
  const multiStep = childCase.stepCount > 1
  const title = childCase.processName ?? documents[0]?.data.templateName ?? '-'

  const sortedDocuments = orderBy(
    documents,
    [(d) => d.data.processStep ?? 1, (d) => d.data.modifiedAt],
    ['asc', 'asc']
  )

  const nextStep =
    childCase.nextStep && canCreateType(childCase.nextStep.type, permissions)
      ? childCase.nextStep
      : null
  const repeatStep =
    childCase.repeatStep &&
    canCreateType(childCase.repeatStep.type, permissions)
      ? childCase.repeatStep
      : null
  const canClose = permissions.closeCase && childCase.canClose

  return (
    <Card $closed={childCase.closed} data-qa="case-card">
      <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
        <FixedSpaceRow $alignItems="center" $spacing="s">
          <CaseTitle data-qa="case-title">{title}</CaseTitle>
          <Mono data-qa="case-identifier">{childCase.caseIdentifier}</Mono>
        </FixedSpaceRow>
        <StaticChip
          $color={
            childCase.state === 'COMPLETED'
              ? colors.grayscale.g35
              : colors.main.m3
          }
          $textColor={colors.grayscale.g100}
          data-qa="case-phase"
        >
          {t.phases[childCase.state]}
        </StaticChip>
      </FixedSpaceRow>
      <DocumentLines>
        {sortedDocuments.map(({ data: document, permittedActions }) => (
          <DocumentRow
            key={document.id}
            childId={childCase.childId}
            document={document}
            permittedActions={permittedActions}
          />
        ))}
      </DocumentLines>
      {multiStep && (nextStep || repeatStep || canClose) && (
        <FixedSpaceRow $alignItems="center" $spacing="m">
          {nextStep && (
            <StepActionButton
              childCase={childCase}
              action={nextStep}
              label={t.startStep(nextStep.documentShortName)}
              dataQa="next-step"
            />
          )}
          {repeatStep && (
            <StepActionButton
              childCase={childCase}
              action={repeatStep}
              label={t.repeatStep(repeatStep.documentShortName)}
              dataQa="repeat-step"
            />
          )}
          {canClose && (
            <ConfirmedMutation
              buttonStyle="INLINE"
              buttonText={t.close}
              confirmationTitle={t.closeConfirmTitle}
              confirmationText={t.closeConfirmText}
              mutation={closeCaseMutation}
              onClick={() => ({
                childId: childCase.childId,
                caseId: childCase.id
              })}
              data-qa="close-case"
            />
          )}
        </FixedSpaceRow>
      )}
    </Card>
  )
})

const DocumentRow = React.memo(function DocumentRow({
  childId,
  document,
  permittedActions
}: {
  childId: ChildId
  document: ChildDocumentSummary
  permittedActions: Action.ChildDocument[]
}) {
  return (
    <DocumentLine
      data-qa="child-document-row"
      data-qa-document-id={document.id}
    >
      <span data-qa={`child-document-${document.id}`}>
        <DocumentLink
          childId={childId}
          document={document}
          permittedActions={permittedActions}
        />
      </span>
      <DocumentDetails
        childId={childId}
        document={document}
        permittedActions={permittedActions}
      />
      <DocumentStatus data-qa="document-status">
        <ChildDocumentStateChip
          status={document.decision?.status ?? document.status}
        />
      </DocumentStatus>
    </DocumentLine>
  )
})

const PlainDocumentList = React.memo(function PlainDocumentList({
  childId,
  documents
}: {
  childId: ChildId
  documents: ChildDocumentSummaryWithPermittedActions[]
}) {
  const { i18n } = useTranslation()
  if (documents.length === 0) {
    return (
      <InformationText>
        {i18n.childInformation.childDocuments.plainDocuments.noDocuments}
      </InformationText>
    )
  }
  return (
    <PlainDocumentLines data-qa="plain-child-documents">
      {orderBy(documents, (d) => d.data.modifiedAt, 'desc').map(
        ({ data: document, permittedActions }) => (
          <DocumentRow
            key={document.id}
            childId={childId}
            document={document}
            permittedActions={permittedActions}
          />
        )
      )}
    </PlainDocumentLines>
  )
})

const ChildDocumentSections = React.memo(function ChildDocumentSections({
  childId,
  permissions,
  documents,
  cases,
  templates
}: {
  childId: ChildId
  permissions: Permissions
  documents: ChildDocumentSummaryWithPermittedActions[]
  cases: ChildDocumentCase[]
  templates: DocumentTemplateSummary[]
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments
  const [creationModal, setCreationModal] = useState<'case' | 'plain' | null>(
    null
  )

  const creatable = useMemo(
    () =>
      templates.filter(
        (template) =>
          !template.type.startsWith('MIGRATED_') &&
          canCreateType(template.type, permissions) &&
          (template.process
            ? !cases.some(
                (c) => !c.closed && c.processId === template.process?.id
              )
            : !documents.some(
                ({ data: doc }) =>
                  doc.templateId === template.id && doc.status !== 'COMPLETED'
              ))
      ),
    [templates, permissions, cases, documents]
  )
  const caseTemplates = creatable.filter((t) => t.process !== null)
  const plainTemplates = creatable.filter((t) => t.process === null)

  const documentsByCase = useMemo(() => {
    const caseIds = new Set(cases.map((c) => c.id))
    return {
      plain: documents.filter(
        (d) =>
          d.data.caseProcessId === null || !caseIds.has(d.data.caseProcessId)
      ),
      byCase: (caseId: string) =>
        documents.filter((d) => d.data.caseProcessId === caseId)
    }
  }, [cases, documents])

  const openCases = cases.filter((c) => !c.closed)
  const closedCases = cases.filter((c) => c.closed)
  const canCreateAny =
    permissions.createDocument || permissions.createDecisionDocument

  return (
    <FixedSpaceColumn $spacing="L">
      {creationModal === 'case' && (
        <CaseCreationModal
          childId={childId}
          templates={caseTemplates}
          onClose={() => setCreationModal(null)}
        />
      )}
      {creationModal === 'plain' && (
        <PlainCreationModal
          childId={childId}
          templates={plainTemplates}
          onClose={() => setCreationModal(null)}
        />
      )}
      <FixedSpaceColumn $spacing="s" data-qa="child-document-cases">
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <H3 $noMargin data-qa="child-documents-title-cases">
            {t.cases.title}
          </H3>
          {canCreateAny && (
            <AddButtonRow
              text={t.cases.openNew}
              onClick={() => setCreationModal('case')}
              disabled={caseTemplates.length === 0}
              data-qa="open-new-case"
            />
          )}
        </FixedSpaceRow>
        {cases.length === 0 && (
          <InformationText>{t.cases.noCases}</InformationText>
        )}
        {[...openCases, ...closedCases].map((c) => (
          <CaseCard
            key={c.id}
            childCase={c}
            documents={documentsByCase.byCase(c.id)}
            permissions={permissions}
          />
        ))}
      </FixedSpaceColumn>
      <FixedSpaceColumn $spacing="s">
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <H3 $noMargin data-qa="child-documents-title-plain">
            {t.plainDocuments.title}
          </H3>
          {canCreateAny && (
            <AddButtonRow
              text={t.plainDocuments.addNew}
              onClick={() => setCreationModal('plain')}
              disabled={plainTemplates.length === 0}
              data-qa="create-plain-document"
            />
          )}
        </FixedSpaceRow>
        <PlainDocumentList
          childId={childId}
          documents={documentsByCase.plain}
        />
      </FixedSpaceColumn>
    </FixedSpaceColumn>
  )
})

/** Opens a case by choosing the process first, and the template only when its first step has several */
const CaseCreationModal = React.memo(function CaseCreationModal({
  childId,
  templates,
  onClose
}: {
  childId: ChildId
  templates: DocumentTemplateSummary[]
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.cases
  const processes = useMemo(
    () =>
      orderBy(
        uniqBy(
          templates.flatMap((template) =>
            template.process ? [template.process] : []
          ),
          (process) => process.id
        ),
        (process) => process.name
      ),
    [templates]
  )
  const [process, setProcess] = useState<DocumentTemplateProcess | null>(
    processes[0] ?? null
  )
  const [chosenTemplate, setChosenTemplate] =
    useState<DocumentTemplateSummary | null>(null)
  const processTemplates = orderBy(
    templates.filter((template) => template.process?.id === process?.id),
    (template) => template.name
  )
  const template =
    processTemplates.length === 1
      ? processTemplates[0]
      : (processTemplates.find((t) => t.id === chosenTemplate?.id) ?? null)

  return (
    <DocumentCreationModal
      childId={childId}
      title={t.openNew}
      template={template}
      onClose={onClose}
    >
      <Label>{t.selectProcess}</Label>
      <Select
        items={processes}
        selectedItem={process}
        onChange={setProcess}
        getItemValue={(process) => process.id}
        getItemLabel={(process) => process.name}
        data-qa="process-select"
      />
      {processTemplates.length === 1 && (
        <>
          <Label>{t.document}</Label>
          <div data-qa="case-template-name">{processTemplates[0].name}</div>
        </>
      )}
      {processTemplates.length > 1 && (
        <>
          <Label>{t.document}</Label>
          <Select
            items={processTemplates}
            selectedItem={template}
            onChange={setChosenTemplate}
            getItemValue={(template) => template.id}
            getItemLabel={(template) => template.name}
            placeholder={i18n.common.select}
            data-qa="template-select"
          />
        </>
      )}
    </DocumentCreationModal>
  )
})

const PlainCreationModal = React.memo(function PlainCreationModal({
  childId,
  templates,
  onClose
}: {
  childId: ChildId
  templates: DocumentTemplateSummary[]
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments
  const [template, setTemplate] = useState<DocumentTemplateSummary | null>(
    templates[0] ?? null
  )

  return (
    <DocumentCreationModal
      childId={childId}
      title={t.plainDocuments.addNew}
      template={template}
      onClose={onClose}
    >
      <Label>{t.select}</Label>
      <Select
        items={templates}
        selectedItem={template}
        onChange={setTemplate}
        getItemValue={(template) => template.id}
        getItemLabel={(template) => template.name}
        data-qa="template-select"
      />
    </DocumentCreationModal>
  )
})

const DocumentCreationModal = React.memo(function DocumentCreationModal({
  childId,
  title,
  template,
  onClose,
  children
}: {
  childId: ChildId
  title: string
  template: DocumentTemplateSummary | null
  onClose: () => void
  children: React.ReactNode
}) {
  const { i18n } = useTranslation()
  const { mutateAsync: createChildDocument } = useMutationResult(
    createChildDocumentMutation
  )
  const { mutateAsync: createChildDecisionDocument } = useMutationResult(
    createChildDecisionDocumentMutation
  )
  const [, navigate] = useLocation()
  const [confirmed, setConfirmed] = useState(false)
  const category = template ? getDocumentCategory(template.type) : null

  const submit = async () => {
    if (!template) throw new Error('No template selected')
    const body = { childId, templateId: template.id }
    const res =
      category === 'decision'
        ? await createChildDecisionDocument({ body })
        : await createChildDocument({ body })
    if (res.isSuccess) navigate(`/child-documents/${res.value}`)
    return res
  }

  return (
    <AsyncFormModal
      title={title}
      resolveAction={submit}
      onSuccess={onClose}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
      resolveDisabled={!template || (category === 'internal' && !confirmed)}
    >
      <FixedSpaceColumn>
        {children}
        {category === 'internal' && (
          <Checkbox
            checked={confirmed}
            onChange={setConfirmed}
            label={i18n.childInformation.childDocuments.confirmation}
            data-qa="confirmation"
          />
        )}
      </FixedSpaceColumn>
    </AsyncFormModal>
  )
})

export default React.memo(function ChildDocumentsList({
  childId,
  hasCreateDocumentPermission,
  hasCreateDecisionDocumentPermission,
  hasCloseCasePermission
}: {
  childId: ChildId
  hasCreateDocumentPermission: boolean
  hasCreateDecisionDocumentPermission: boolean
  hasCloseCasePermission: boolean
}) {
  const documentsResult = useQueryResult(childDocumentsQuery({ childId }))
  const casesResult = useQueryResult(childDocumentCasesQuery({ childId }))
  const documentTemplatesResult = useQueryResult(
    hasCreateDocumentPermission || hasCreateDecisionDocumentPermission
      ? activeDocumentTemplateSummariesQuery({ childId })
      : constantQuery([])
  )
  const permissions = useMemo(
    () => ({
      createDocument: hasCreateDocumentPermission,
      createDecisionDocument: hasCreateDecisionDocumentPermission,
      closeCase: hasCloseCasePermission
    }),
    [
      hasCreateDocumentPermission,
      hasCreateDecisionDocumentPermission,
      hasCloseCasePermission
    ]
  )

  return renderResult(
    combine(documentsResult, casesResult, documentTemplatesResult),
    ([documents, cases, templates]) => (
      <ChildDocumentSections
        childId={childId}
        permissions={permissions}
        documents={documents}
        cases={cases}
        templates={templates}
      />
    )
  )
})

const Card = styled.div<{ $closed: boolean }>`
  display: flex;
  flex-direction: column;
  gap: ${defaultMargins.s};
  border: 1px solid ${colors.grayscale.g15};
  border-left: 4px solid
    ${(p) => (p.$closed ? colors.grayscale.g35 : colors.main.m2)};
  border-radius: 4px;
  padding: ${defaultMargins.s} ${defaultMargins.m};
`

const CaseTitle = styled.span`
  font-weight: 600;
  font-size: 1.1em;
`

const Mono = styled.span`
  font-family: monospace;
  color: ${colors.grayscale.g70};
`

const DocumentLines = styled.div`
  display: flex;
  flex-direction: column;
  border-top: 1px solid ${colors.grayscale.g15};
`

/** Fixed columns, so the details and statuses line up across lines and cases */
const DocumentLine = styled.div`
  display: grid;
  grid-template-columns: 1fr 300px 140px;
  align-items: center;
  gap: ${defaultMargins.m};
  padding: ${defaultMargins.xs} 0;
  border-bottom: 1px solid ${colors.grayscale.g15};
`

/** The same insets as a case card's border and padding, so the columns line up with the cards */
const PlainDocumentLines = styled(DocumentLines)`
  margin: 0 calc(${defaultMargins.m} + 1px) 0 calc(${defaultMargins.m} + 4px);
`

const DocumentStatus = styled.span`
  justify-self: end;
`

const Detail = styled.div`
  font-size: 0.9em;
  color: ${colors.grayscale.g70};
`
