// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import orderBy from 'lodash/orderBy'
import React, { useMemo, useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import { combine } from 'lib-common/api'
import DateRange from 'lib-common/date-range'
import { openEndedLocalDateRange } from 'lib-common/form/fields'
import { object, required } from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import type { Action } from 'lib-common/generated/action'
import type {
  CaseDocumentTemplateOption,
  ChildDocumentAttachmentWithPermission,
  ChildDocumentCase,
  ChildDocumentSummary,
  ChildDocumentSummaryWithPermittedActions,
  ChildDocumentType,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type {
  ChildDocumentId,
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
import Select from 'lib-components/atoms/dropdowns/Select'
import Checkbox from 'lib-components/atoms/form/Checkbox'
import { ChildDocumentStateChip } from 'lib-components/document-templates/ChildDocumentStateChip'
import type { ChildDocumentCategory } from 'lib-components/document-templates/documents'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import { Table, Tbody, Td, Th, Thead, Tr } from 'lib-components/layout/Table'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { AsyncFormModal } from 'lib-components/molecules/modals/FormModal'
import { H3, InformationText, Label } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { featureFlags } from 'lib-customizations/employee'
import { faChevronDown, faChevronUp, faFile, faPen } from 'lib-icons'

import { useTranslation } from '../../state/i18n'
import { renderResult } from '../async-rendering'
import { AttachmentLink } from '../child-documents/ChildDocumentAttachments'
import { activeDocumentTemplateSummariesQuery } from '../document-templates/queries'

import {
  caseDocumentTemplateOptionsQuery,
  childDocumentCasesQuery,
  childDocumentsQuery,
  closeCaseMutation,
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
  permittedActions,
  includeValidity
}: {
  childId: ChildId
  document: ChildDocumentSummary
  permittedActions: Action.ChildDocument[]
  includeValidity: boolean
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
      {includeValidity &&
        category === 'decision' &&
        document.decision?.validity && (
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

/**
 * The columns have fixed widths, so that the tables of open case cards line up whether or not
 * they show the validity column
 */
const CaseDocumentTable = React.memo(function CaseDocumentTable({
  childId,
  documents,
  showValidity
}: {
  childId: ChildId
  documents: ChildDocumentSummaryWithPermittedActions[]
  showValidity: boolean
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.table
  return (
    <CaseTable data-qa="case-documents">
      <Thead>
        <Tr>
          <CaseDocumentTh>{t.document}</CaseDocumentTh>
          <CaseDetailsTh>{t.details}</CaseDetailsTh>
          <Th>{showValidity && t.valid}</Th>
          <StatusTh>{t.status}</StatusTh>
        </Tr>
      </Thead>
      <Tbody>
        {orderBy(documents, (d) => d.data.createdAt).map(
          ({ data: document, permittedActions, attachments }) => (
            <React.Fragment key={document.id}>
              <Tr
                data-qa="child-document-row"
                data-qa-document-id={document.id}
              >
                <Td data-qa={`child-document-${document.id}`}>
                  <DocumentLink
                    childId={childId}
                    document={document}
                    permittedActions={permittedActions}
                  />
                </Td>
                <Td>
                  <DocumentDetails
                    childId={childId}
                    document={document}
                    permittedActions={permittedActions}
                    includeValidity={false}
                  />
                </Td>
                <Td>
                  {showValidity &&
                    (document.decision?.validity ? (
                      <DecisionValidity
                        document={document}
                        childId={childId}
                        permittedActions={permittedActions}
                      />
                    ) : (
                      '-'
                    ))}
                </Td>
                <StatusTd data-qa="document-status">
                  <ChildDocumentStateChip
                    status={document.decision?.status ?? document.status}
                  />
                </StatusTd>
              </Tr>
              <AttachmentRows
                documentId={document.id}
                attachments={attachments}
                columns={4}
              />
            </React.Fragment>
          )
        )}
      </Tbody>
    </CaseTable>
  )
})

const AttachmentRows = React.memo(function AttachmentRows({
  documentId,
  attachments,
  columns
}: {
  documentId: ChildDocumentId
  attachments: ChildDocumentAttachmentWithPermission[]
  columns: number
}) {
  return (
    <>
      {attachments.map((attachment) => (
        <Tr
          key={attachment.data.versionId}
          data-qa="child-document-attachment-row"
        >
          <AttachmentTd colSpan={columns}>
            <AttachmentLink documentId={documentId} attachment={attachment} />
          </AttachmentTd>
        </Tr>
      ))}
    </>
  )
})

const PlainDocumentTable = React.memo(function PlainDocumentTable({
  childId,
  documents
}: {
  childId: ChildId
  documents: ChildDocumentSummaryWithPermittedActions[]
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.table
  if (documents.length === 0) {
    return (
      <InformationText>
        {i18n.childInformation.childDocuments.plainDocuments.noDocuments}
      </InformationText>
    )
  }
  return (
    <Table data-qa="plain-child-documents">
      <Thead>
        <Tr>
          <DocumentTh>{t.document}</DocumentTh>
          <Th>{t.details}</Th>
          <StatusTh>{t.status}</StatusTh>
        </Tr>
      </Thead>
      <Tbody>
        {orderBy(documents, (d) => d.data.modifiedAt, 'desc').map(
          ({ data: document, permittedActions, attachments }) => (
            <React.Fragment key={document.id}>
              <Tr
                data-qa="child-document-row"
                data-qa-document-id={document.id}
              >
                <Td data-qa={`child-document-${document.id}`}>
                  <DocumentLink
                    childId={childId}
                    document={document}
                    permittedActions={permittedActions}
                  />
                </Td>
                <Td>
                  <DocumentDetails
                    childId={childId}
                    document={document}
                    permittedActions={permittedActions}
                    includeValidity
                  />
                </Td>
                <StatusTd data-qa="document-status">
                  <ChildDocumentStateChip
                    status={document.decision?.status ?? document.status}
                  />
                </StatusTd>
              </Tr>
              <AttachmentRows
                documentId={document.id}
                attachments={attachments}
                columns={3}
              />
            </React.Fragment>
          )
        )}
      </Tbody>
    </Table>
  )
})

const CaseCard = React.memo(function CaseCard({
  childCase,
  documents,
  templateOptions,
  canCloseCases
}: {
  childCase: ChildDocumentCase
  documents: ChildDocumentSummaryWithPermittedActions[]
  templateOptions: CaseDocumentTemplateOption[]
  canCloseCases: boolean
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments.cases
  const [open, setOpen] = useState(!childCase.closed)
  const [addingDocument, setAddingDocument] = useState(false)
  const title = childCase.processName ?? documents[0]?.data.templateName ?? '-'
  const canClose = canCloseCases && childCase.canClose

  return (
    <Card $closed={childCase.closed} data-qa="case-card">
      <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
        <FixedSpaceRow $alignItems="center" $spacing="s">
          <IconOnlyButton
            icon={open ? faChevronUp : faChevronDown}
            onClick={() => setOpen(!open)}
            aria-label={open ? t.collapse : t.expand}
            data-qa="toggle-case"
          />
          <CaseTitle data-qa="case-title">{title}</CaseTitle>
        </FixedSpaceRow>
        {childCase.closed && (
          <StaticChip
            $color={colors.grayscale.g15}
            $fitContent
            data-qa="case-closed"
          >
            {t.closedChip}
          </StaticChip>
        )}
      </FixedSpaceRow>
      {open && (
        <>
          <CaseDocumentTable
            childId={childCase.childId}
            documents={documents}
            showValidity={childCase.canIncludeDecision}
          />
          {(templateOptions.length > 0 || canClose) && (
            <FixedSpaceRow $alignItems="center" $spacing="m">
              {templateOptions.length > 0 && (
                <Button
                  primary
                  text={t.addDocument}
                  onClick={() => setAddingDocument(true)}
                  data-qa="add-case-document"
                />
              )}
              {canClose && (
                <ConfirmedMutation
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
        </>
      )}
      {addingDocument && (
        <CaseDocumentCreationModal
          childId={childCase.childId}
          title={t.addDocument}
          options={templateOptions}
          onClose={() => setAddingDocument(false)}
        />
      )}
    </Card>
  )
})

const ChildDocumentSections = React.memo(function ChildDocumentSections({
  childId,
  permissions,
  documents,
  cases,
  caseTemplateOptions,
  plainTemplates
}: {
  childId: ChildId
  permissions: Permissions
  documents: ChildDocumentSummaryWithPermittedActions[]
  cases: ChildDocumentCase[]
  caseTemplateOptions: CaseDocumentTemplateOption[]
  plainTemplates: DocumentTemplateSummary[]
}) {
  const { i18n } = useTranslation()
  const t = i18n.childInformation.childDocuments
  const [creationModal, setCreationModal] = useState<'case' | 'plain' | null>(
    null
  )

  const creatableCaseTemplates = useMemo(
    () =>
      orderBy(
        caseTemplateOptions.filter((option) =>
          isCategoryEnabled(getDocumentCategory(option.type))
        ),
        (option) => option.templateName
      ),
    [caseTemplateOptions]
  )
  const creatablePlainTemplates = useMemo(
    () =>
      plainTemplates.filter(
        (template) =>
          !template.type.startsWith('MIGRATED_') &&
          canCreateType(template.type, permissions) &&
          !documents.some(
            ({ data: doc }) =>
              doc.templateId === template.id && doc.status !== 'COMPLETED'
          )
      ),
    [plainTemplates, permissions, documents]
  )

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

  const canCreateAny =
    permissions.createDocument || permissions.createDecisionDocument

  return (
    <FixedSpaceColumn $spacing="L">
      {creationModal === 'case' && (
        <CaseDocumentCreationModal
          childId={childId}
          title={t.cases.createNew}
          options={creatableCaseTemplates}
          showCaseToJoin
          onClose={() => setCreationModal(null)}
        />
      )}
      {creationModal === 'plain' && (
        <PlainCreationModal
          childId={childId}
          templates={creatablePlainTemplates}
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
              text={t.cases.createNew}
              onClick={() => setCreationModal('case')}
              data-qa="create-case-document"
            />
          )}
        </FixedSpaceRow>
        {cases.length === 0 && (
          <InformationText>{t.cases.noCases}</InformationText>
        )}
        {cases.map((c) => (
          <CaseCard
            key={c.id}
            childCase={c}
            documents={documentsByCase.byCase(c.id)}
            templateOptions={creatableCaseTemplates.filter(
              (option) => option.joinsCaseId === c.id
            )}
            canCloseCases={permissions.closeCase}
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
              disabled={creatablePlainTemplates.length === 0}
              data-qa="create-plain-document"
            />
          )}
        </FixedSpaceRow>
        <PlainDocumentTable
          childId={childId}
          documents={documentsByCase.plain}
        />
      </FixedSpaceColumn>
    </FixedSpaceColumn>
  )
})

const CaseDocumentCreationModal = React.memo(
  function CaseDocumentCreationModal({
    childId,
    title,
    options,
    showCaseToJoin = false,
    onClose
  }: {
    childId: ChildId
    title: string
    options: CaseDocumentTemplateOption[]
    showCaseToJoin?: boolean
    onClose: () => void
  }) {
    const { i18n } = useTranslation()
    const t = i18n.childInformation.childDocuments
    const [option, setOption] = useState<CaseDocumentTemplateOption | null>(
      options.length === 1 ? options[0] : null
    )

    return (
      <DocumentCreationModal
        childId={childId}
        title={title}
        template={option ? { id: option.templateId, type: option.type } : null}
        onClose={onClose}
      >
        {options.length === 0 ? (
          <InformationText data-qa="no-case-templates">
            {t.cases.noTemplates}
          </InformationText>
        ) : (
          <>
            <Label>{t.select}</Label>
            <Select
              items={options}
              selectedItem={option}
              onChange={setOption}
              getItemValue={(option) => option.templateId}
              getItemLabel={(option) => option.templateName}
              placeholder={options.length > 1 ? i18n.common.select : undefined}
              data-qa="template-select"
            />
          </>
        )}
        {showCaseToJoin && option?.joinsCaseId && (
          <InfoBox
            message={t.cases.joinsCase(option.processName)}
            noMargin
            data-qa="joins-case-info"
          />
        )}
      </DocumentCreationModal>
    )
  }
)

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
  template: { id: DocumentTemplateId; type: ChildDocumentType } | null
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
      resolveLabel={i18n.childInformation.childDocuments.continue}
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
  const canCreate =
    hasCreateDocumentPermission || hasCreateDecisionDocumentPermission
  const documentsResult = useQueryResult(childDocumentsQuery({ childId }))
  const casesResult = useQueryResult(childDocumentCasesQuery({ childId }))
  const caseTemplateOptionsResult = useQueryResult(
    canCreate
      ? caseDocumentTemplateOptionsQuery({ childId })
      : constantQuery([])
  )
  const plainTemplatesResult = useQueryResult(
    canCreate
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
    combine(
      documentsResult,
      casesResult,
      caseTemplateOptionsResult,
      plainTemplatesResult
    ),
    ([documents, cases, caseTemplateOptions, plainTemplates]) => (
      <ChildDocumentSections
        childId={childId}
        permissions={permissions}
        documents={documents}
        cases={cases}
        caseTemplateOptions={caseTemplateOptions}
        plainTemplates={plainTemplates}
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

const DocumentTh = styled(Th)`
  width: 40%;
`

const CaseTable = styled(Table)`
  table-layout: fixed;
`

const CaseDocumentTh = styled(Th)`
  width: 30%;
`

const CaseDetailsTh = styled(Th)`
  width: 30%;
`

const StatusTh = styled(Th)`
  text-align: right;
  width: 150px;
`

const StatusTd = styled(Td)`
  text-align: right;
  width: 150px;
`

const AttachmentTd = styled(Td)`
  padding-left: ${defaultMargins.XL};
`

const Detail = styled.div`
  font-size: 0.9em;
`
