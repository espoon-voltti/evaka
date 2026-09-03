// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import orderBy from 'lodash/orderBy'
import React, { useCallback, useMemo, useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import { combine } from 'lib-common/api'
import DateRange from 'lib-common/date-range'
import { boolean, openEndedLocalDateRange } from 'lib-common/form/fields'
import { object, oneOf, required, validated } from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import type { Action } from 'lib-common/generated/action'
import type { JoinableCaseProcess } from 'lib-common/generated/api-types/caseprocess'
import type {
  ChildDocumentSummary,
  ChildDocumentSummaryWithPermittedActions,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type {
  CaseProcessId,
  ChildId,
  DocumentTemplateId
} from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import {
  constantQuery,
  useMutationResult,
  useQueryResult
} from 'lib-common/query'
import type { UUID } from 'lib-common/types'
import DisableableLink from 'lib-components/atoms/DisableableLink'
import Tooltip from 'lib-components/atoms/Tooltip'
import { AddButtonRow } from 'lib-components/atoms/buttons/AddButton'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { CheckboxF } from 'lib-components/atoms/form/Checkbox'
import Radio from 'lib-components/atoms/form/Radio'
import { ChildDocumentStateChip } from 'lib-components/document-templates/ChildDocumentStateChip'
import type { ChildDocumentCategory } from 'lib-components/document-templates/documents'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import { Table, Tbody, Td, Th, Thead, Tr } from 'lib-components/layout/Table'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { AsyncFormModal } from 'lib-components/molecules/modals/FormModal'
import { H3, Label } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { featureFlags } from 'lib-customizations/employee'
import { faFile, faPen } from 'lib-icons'

import { useTranslation } from '../../state/i18n'
import { renderResult } from '../async-rendering'
import { activeDocumentTemplateSummariesQuery } from '../document-templates/queries'

import {
  childDocumentsQuery,
  createChildDecisionDocumentMutation,
  createChildDocumentMutation,
  joinableCasesQuery,
  updateChildDocumentDecisionValidityMutation
} from './queries'

const WiderTh = styled(Th)`
  width: 40%;
`

const WiderTd = styled(Td)`
  width: 40%;
`

const StatusTd = styled(Td)`
  text-align: right;
  width: 150px;
`

const InternalChildDocuments = React.memo(function InternalChildDocuments({
  childId,
  documents
}: {
  childId: UUID
  documents: ChildDocumentSummaryWithPermittedActions[]
}) {
  const { i18n } = useTranslation()

  return (
    <div>
      <Table data-qa="table-of-internal-child-documents">
        <Thead>
          <Tr>
            <WiderTh>
              {i18n.childInformation.childDocuments.table.document}
            </WiderTh>
            <Th>{i18n.childInformation.childDocuments.table.modified}</Th>
            <Th>{i18n.childInformation.childDocuments.table.published}</Th>
            <Th>{i18n.childInformation.childDocuments.table.status}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {orderBy(
            documents,
            (document) => document.data.modifiedAt,
            'desc'
          ).map(({ data: document, permittedActions }) => (
            <Tr key={document.id} data-qa="child-document-row">
              <WiderTd data-qa={`child-document-${document.id}`}>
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
              </WiderTd>
              <Td data-qa="document-modified-at">
                <Tooltip
                  tooltip={i18n.childInformation.childDocuments.table.modifiedBy(
                    document.modifiedBy
                  )}
                >
                  {document.modifiedAt.format()}
                </Tooltip>
              </Td>
              <Td data-qa="document-published-at">
                {document.publishedAt && document.publishedBy ? (
                  <Tooltip
                    tooltip={i18n.childInformation.childDocuments.table.publishedBy(
                      document.publishedBy
                    )}
                  >
                    {document.publishedAt.format()}
                  </Tooltip>
                ) : (
                  '-'
                )}
              </Td>
              <StatusTd data-qa="document-status">
                <ChildDocumentStateChip
                  status={document.decision?.status ?? document.status}
                />
              </StatusTd>
            </Tr>
          ))}
        </Tbody>
      </Table>
    </div>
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

const DecisionValidityCell = React.memo(function DecisionValidityCell({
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
    <FixedSpaceRow $justifyContent="space-between">
      <div data-qa="decision-validity">
        {document.decision.validity.format()}
      </div>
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

const DecisionChildDocuments = React.memo(function DecisionChildDocuments({
  childId,
  documents
}: {
  childId: ChildId
  documents: ChildDocumentSummaryWithPermittedActions[]
}) {
  const { i18n } = useTranslation()

  return (
    <div>
      <Table data-qa="table-of-decision-child-documents">
        <Thead>
          <Tr>
            <WiderTh>
              {i18n.childInformation.childDocuments.table.document}
            </WiderTh>
            <Th>{i18n.childInformation.childDocuments.table.modified}</Th>
            <Th>{i18n.childInformation.childDocuments.table.sent}</Th>
            <Th>{i18n.childInformation.childDocuments.table.unit}</Th>
            <Th>{i18n.childInformation.childDocuments.table.valid}</Th>
            <Th>{i18n.childInformation.childDocuments.table.status}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {orderBy(
            documents,
            (document) => document.data.modifiedAt,
            'desc'
          ).map(({ data: document, permittedActions }) => (
            <Tr key={document.id} data-qa="child-document-row">
              <WiderTd data-qa={`child-document-${document.id}`}>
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
              </WiderTd>
              <Td>
                <Tooltip
                  tooltip={i18n.childInformation.childDocuments.table.modifiedBy(
                    document.modifiedBy
                  )}
                >
                  {document.modifiedAt.format()}
                </Tooltip>
              </Td>
              <Td data-qa="document-sent-at">
                {document.publishedAt !== null ? (
                  <Tooltip
                    tooltip={i18n.childInformation.childDocuments.table.publishedBy(
                      document.publishedBy ?? ''
                    )}
                  >
                    {document.publishedAt.format()}
                  </Tooltip>
                ) : (
                  i18n.childInformation.childDocuments.table.notSent
                )}
              </Td>
              <Td>{document.decision?.daycareName ?? ''}</Td>
              <Td>
                <DecisionValidityCell
                  document={document}
                  childId={childId}
                  permittedActions={permittedActions}
                />
              </Td>
              <StatusTd data-qa="document-status">
                <ChildDocumentStateChip
                  status={document.decision?.status ?? document.status}
                />
              </StatusTd>
            </Tr>
          ))}
        </Tbody>
      </Table>
    </div>
  )
})

const ExternalChildDocuments = React.memo(function ExternalChildDocuments({
  childId,
  documents
}: {
  childId: UUID
  documents: ChildDocumentSummaryWithPermittedActions[]
}) {
  const { i18n } = useTranslation()

  return (
    <div>
      <Table data-qa="table-of-external-child-documents">
        <Thead>
          <Tr>
            <WiderTh>
              {i18n.childInformation.childDocuments.table.document}
            </WiderTh>
            <Th>{i18n.childInformation.childDocuments.table.sent}</Th>
            <Th>{i18n.childInformation.childDocuments.table.answered}</Th>
            <Th>{i18n.childInformation.childDocuments.table.status}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {orderBy(
            documents,
            (document) => document.data.modifiedAt,
            'desc'
          ).map(({ data: document, permittedActions }) => (
            <Tr key={document.id} data-qa="child-document-row">
              <WiderTd data-qa={`child-document-${document.id}`}>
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
              </WiderTd>
              <Td data-qa="document-sent-at">
                {document.publishedAt !== null ? (
                  <span>{document.publishedAt.toLocalDate().format()}</span>
                ) : (
                  <span>
                    {i18n.childInformation.childDocuments.table.notSent}
                  </span>
                )}
              </Td>
              <Td data-qa="document-answered-at">
                {document.answeredAt !== null ? (
                  <>
                    <span>{document.answeredAt?.toLocalDate().format()}</span>
                    {document.answeredBy !== null && (
                      <span>, {document.answeredBy.name}</span>
                    )}
                  </>
                ) : (
                  <span>
                    {i18n.childInformation.childDocuments.table.unanswered}
                  </span>
                )}
              </Td>
              <StatusTd data-qa="document-status">
                <ChildDocumentStateChip
                  status={document.decision?.status ?? document.status}
                />
              </StatusTd>
            </Tr>
          ))}
        </Tbody>
      </Table>
    </div>
  )
})

/**
 * Hearing invitations behave differently from decisions but belong to the same case, so the two
 * are listed together even though they are separate categories.
 */
type ChildDocumentSection = 'internal' | 'decision' | 'external'

const sectionCategories: Record<ChildDocumentSection, ChildDocumentCategory[]> =
  {
    internal: ['internal'],
    decision: ['decision', 'hearing'],
    external: ['external']
  }

const mapSections = <T,>(
  f: (categories: ChildDocumentCategory[]) => T
): Record<ChildDocumentSection, T> => ({
  internal: f(sectionCategories.internal),
  decision: f(sectionCategories.decision),
  external: f(sectionCategories.external)
})

const ChildDocumentTables = ({
  childId,
  hasCreateDocumentPermission,
  hasCreateDecisionDocumentPermission,
  documents,
  templates
}: {
  childId: ChildId
  hasCreateDocumentPermission: boolean
  hasCreateDecisionDocumentPermission: boolean
  documents: ChildDocumentSummaryWithPermittedActions[]
  templates: DocumentTemplateSummary[]
}) => {
  const { i18n } = useTranslation()
  const [creationModalSection, setCreationModalSection] = useState<
    ChildDocumentSection | undefined
  >(undefined)

  const creatableTemplates = useMemo(
    () =>
      templates.filter(
        (template) =>
          !documents.some(
            ({ data: doc }) =>
              doc.templateId === template.id && doc.status !== 'COMPLETED'
          ) && !template.type.startsWith('MIGRATED_')
      ),
    [documents, templates]
  )

  const hasPermissionForCategory = useCallback(
    (category: ChildDocumentCategory) =>
      category === 'decision' || category === 'hearing'
        ? hasCreateDecisionDocumentPermission
        : hasCreateDocumentPermission,
    [hasCreateDocumentPermission, hasCreateDecisionDocumentPermission]
  )

  const validTemplatesBySection: Record<
    ChildDocumentSection,
    DocumentTemplateSummary[]
  > = useMemo(
    () =>
      mapSections((categories) =>
        creatableTemplates.filter(
          (t) =>
            categories.includes(getDocumentCategory(t.type)) &&
            hasPermissionForCategory(getDocumentCategory(t.type))
        )
      ),
    [creatableTemplates, hasPermissionForCategory]
  )

  const documentsBySection: Record<
    ChildDocumentSection,
    ChildDocumentSummaryWithPermittedActions[]
  > = useMemo(
    () =>
      mapSections((categories) =>
        documents.filter((d) =>
          categories.includes(getDocumentCategory(d.data.type))
        )
      ),
    [documents]
  )

  const enabledSections: ChildDocumentSection[] = [
    'internal',
    ...(featureFlags.decisionChildDocumentTypes ? ['decision' as const] : []),
    ...(featureFlags.citizenChildDocumentTypes ? ['external' as const] : [])
  ]

  return (
    <FixedSpaceColumn $spacing="L">
      {creationModalSection && (
        <CreationModal
          childId={childId}
          title={
            i18n.childInformation.childDocuments.addNew[creationModalSection]
          }
          templates={validTemplatesBySection[creationModalSection]}
          onClose={() => setCreationModalSection(undefined)}
          requireConfirmation={creationModalSection === 'internal'}
        />
      )}

      {enabledSections.map((section) => (
        <FixedSpaceColumn $spacing="zero" key={section}>
          <FixedSpaceRow $justifyContent="space-between">
            <H3 data-qa={`child-documents-title-${section}`}>
              {i18n.childInformation.childDocuments.title[section]}
            </H3>
            {(section === 'decision'
              ? hasCreateDecisionDocumentPermission
              : hasCreateDocumentPermission) && (
              <AddButtonRow
                text={i18n.childInformation.childDocuments.addNew[section]}
                onClick={() => setCreationModalSection(section)}
                disabled={validTemplatesBySection[section].length === 0}
                data-qa={`create-${section}-document`}
              />
            )}
          </FixedSpaceRow>
          {section === 'internal' && (
            <InternalChildDocuments
              childId={childId}
              documents={documentsBySection[section]}
            />
          )}
          {section === 'decision' && (
            <DecisionChildDocuments
              childId={childId}
              documents={documentsBySection[section]}
            />
          )}
          {section === 'external' && (
            <ExternalChildDocuments
              childId={childId}
              documents={documentsBySection[section]}
            />
          )}
        </FixedSpaceColumn>
      ))}
    </FixedSpaceColumn>
  )
}

const CreationModal = React.memo(function CreationModal({
  childId,
  title,
  templates,
  onClose,
  requireConfirmation
}: {
  childId: ChildId
  title: string
  templates: DocumentTemplateSummary[]
  onClose: () => void
  requireConfirmation?: boolean
}) {
  const { i18n } = useTranslation()
  const { mutateAsync: createChildDocument } = useMutationResult(
    createChildDocumentMutation
  )
  const { mutateAsync: createChildDecisionDocument } = useMutationResult(
    createChildDecisionDocumentMutation
  )
  const [, navigate] = useLocation()

  const formModel = object({
    templateId: required(oneOf<DocumentTemplateId>()),
    confirmation: validated(boolean(), (value) =>
      !value ? 'required' : undefined
    )
  })
  const form = useForm(
    formModel,
    () => ({
      templateId: {
        domValue: templates[0]?.id,
        options: templates.map((t) => ({
          domValue: t.id,
          value: t.id,
          label: t.name
        }))
      },
      confirmation: !requireConfirmation
    }),
    i18n.validationErrors
  )

  const { templateId, confirmation } = useFormFields(form)

  const selectedTemplate = templates.find((t) => t.id === templateId.value())
  const isDecision =
    selectedTemplate !== undefined &&
    getDocumentCategory(selectedTemplate.type) === 'decision'

  const [caseProcessId, setCaseProcessId] = useState<CaseProcessId | null>(null)
  const joinableCasesResult = useQueryResult(
    isDecision && selectedTemplate
      ? joinableCasesQuery({ childId, templateId: selectedTemplate.id })
      : constantQuery([])
  )

  const submit = async () => {
    const res = isDecision
      ? await createChildDecisionDocument({
          body: { childId, templateId: templateId.value(), caseProcessId }
        })
      : await createChildDocument({
          body: { childId, templateId: templateId.value() }
        })
    if (res.isSuccess) {
      navigate(`/child-documents/${res.value}`)
    }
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
      resolveDisabled={!form.isValid()}
    >
      <FixedSpaceColumn>
        <Label>{i18n.childInformation.childDocuments.select}</Label>
        <SelectF bind={templateId} data-qa="template-select" />
        {isDecision &&
          renderResult(joinableCasesResult, (joinableCases) =>
            joinableCases.length === 0 ? null : (
              <CaseProcessSelect
                joinableCases={joinableCases}
                value={caseProcessId}
                onChange={setCaseProcessId}
              />
            )
          )}
        {requireConfirmation && (
          <CheckboxF
            bind={confirmation}
            label={i18n.childInformation.childDocuments.confirmation}
            data-qa="confirmation"
          />
        )}
      </FixedSpaceColumn>
    </AsyncFormModal>
  )
})

const CaseProcessSelect = React.memo(function CaseProcessSelect({
  joinableCases,
  value,
  onChange
}: {
  joinableCases: JoinableCaseProcess[]
  value: CaseProcessId | null
  onChange: (value: CaseProcessId | null) => void
}) {
  const { i18n } = useTranslation()
  return (
    <FixedSpaceColumn $spacing="xs" data-qa="case-process-select">
      <Label>{i18n.childInformation.childDocuments.selectCase}</Label>
      <Radio
        label={i18n.childInformation.childDocuments.newCase}
        checked={value === null}
        onChange={() => onChange(null)}
        data-qa="new-case"
      />
      {joinableCases.map((caseProcess) => (
        <Radio
          key={caseProcess.id}
          label={`${caseProcess.caseIdentifier} (${caseProcess.documents
            .map((d) => `${d.name} ${d.createdAt.toLocalDate().format()}`)
            .join(', ')})`}
          checked={value === caseProcess.id}
          onChange={() => onChange(caseProcess.id)}
          data-qa="existing-case"
        />
      ))}
    </FixedSpaceColumn>
  )
})

export default React.memo(function ChildDocumentsList({
  childId,
  hasCreateDocumentPermission,
  hasCreateDecisionDocumentPermission
}: {
  childId: ChildId
  hasCreateDocumentPermission: boolean
  hasCreateDecisionDocumentPermission: boolean
}) {
  const documentsResult = useQueryResult(childDocumentsQuery({ childId }))
  const documentTemplatesResult = useQueryResult(
    hasCreateDocumentPermission || hasCreateDecisionDocumentPermission
      ? activeDocumentTemplateSummariesQuery({ childId })
      : constantQuery([])
  )

  return renderResult(
    combine(documentsResult, documentTemplatesResult),
    ([documents, templates]) => (
      <ChildDocumentTables
        childId={childId}
        hasCreateDocumentPermission={hasCreateDocumentPermission}
        hasCreateDecisionDocumentPermission={
          hasCreateDecisionDocumentPermission
        }
        documents={documents}
        templates={templates}
      />
    )
  )
})
