// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import type DateRange from 'lib-common/date-range'
import type { DocumentProcess } from 'lib-common/generated/api-types/document'
import type { DocumentTemplateId } from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { colors } from 'lib-common/themes/evaka-theme'
import { StaticChip } from 'lib-components/atoms/Chip'
import Tooltip from 'lib-components/atoms/Tooltip'
import { Button } from 'lib-components/atoms/buttons/Button'
import { Tbody, Td, Th, Thead, Tr } from 'lib-components/layout/Table'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { AlertBox } from 'lib-components/molecules/MessageBoxes'
import { H3, InformationText } from 'lib-components/typography'
import { defaultMargins } from 'lib-components/white-space'
import { faExclamationTriangle, faPen } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import type { TemplateModalMode } from '../template-editor/TemplateModal'
import TemplateRow, {
  TemplateColumns,
  TemplateTable
} from '../template-editor/TemplateRow'

import type {
  ProcessStatus,
  ProcessStep,
  ProcessWarning
} from './process-steps'
import { processStatus, processValidity } from './process-steps'

export const ProcessStatusChip = React.memo(function ProcessStatusChip({
  status
}: {
  status: ProcessStatus
}) {
  const { i18n } = useTranslation()
  const color =
    status === 'ACTIVE'
      ? colors.status.success
      : status === 'FUTURE'
        ? colors.main.m3
        : status === 'ENDED' || status === 'NOT_VALID'
          ? colors.grayscale.g35
          : colors.status.warning
  return (
    <StaticChip $color={color} $nowrap data-qa="process-status">
      {i18n.documentTemplates.processes.status[status]}
    </StaticChip>
  )
})

export const ProcessFacts = React.memo(function ProcessFacts({
  process,
  stepCount,
  validity
}: {
  process: DocumentProcess
  stepCount: number
  validity: DateRange[]
}) {
  const { i18n } = useTranslation()
  return (
    <FactsRow>
      <span>{process.processDefinitionNumber}</span>
      <span>{i18n.documentTemplates.languages[process.language]}</span>
      <span>{i18n.documentTemplates.processes.stepCount(stepCount)}</span>
      {process.published && validity.length > 0 && (
        <span data-qa="process-validity">
          {i18n.documentTemplates.processes.validity}{' '}
          {validity.map((r) => r.format()).join(', ')}
        </span>
      )}
    </FactsRow>
  )
})

function useWarningText() {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.processes.warnings
  return (warning: ProcessWarning) =>
    warning.type === 'INCOMPLETE'
      ? t.incomplete(i18n.documentTemplates.documentTypes[warning.lastStepType])
      : warning.type === 'EMPTY_STEP'
        ? t.emptyStep(warning.step)
        : warning.type === 'NEVER_VALID'
          ? t.neverValid
          : t.gap(warning.step, warning.range.format())
}

/** The process page shows each warning in full */
export const ProcessWarnings = React.memo(function ProcessWarnings({
  warnings
}: {
  warnings: ProcessWarning[]
}) {
  const warningText = useWarningText()
  if (warnings.length === 0) return null
  return (
    <FixedSpaceColumn $spacing="xs" data-qa="process-warnings">
      {warnings.map((warning, i) => (
        <AlertBox key={i} thin noMargin message={warningText(warning)} />
      ))}
    </FixedSpaceColumn>
  )
})

/** The list only flags a process that has warnings, and shows them on hover */
export const ProcessWarningIcon = React.memo(function ProcessWarningIcon({
  warnings
}: {
  warnings: ProcessWarning[]
}) {
  const warningText = useWarningText()
  if (warnings.length === 0) return null
  return (
    <Tooltip
      tooltip={
        <FixedSpaceColumn $spacing="xs">
          {warnings.map((warning, i) => (
            <span key={i}>{warningText(warning)}</span>
          ))}
        </FixedSpaceColumn>
      }
      width="large"
    >
      <span data-qa="process-warning-icon">
        <FontAwesomeIcon
          icon={faExclamationTriangle}
          color={colors.status.warning}
          size="lg"
        />
      </span>
    </Tooltip>
  )
})

/** The templates of a process in one table, each step under its own heading row */
export const StepTemplatesTable = React.memo(function StepTemplatesTable({
  steps,
  visibleTemplateIds,
  onOpenTemplateModal
}: {
  steps: ProcessStep[]
  visibleTemplateIds?: Set<DocumentTemplateId>
  onOpenTemplateModal: (mode: TemplateModalMode) => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates
  const [editingValidityId, setEditingValidityId] =
    useState<DocumentTemplateId | null>(null)

  return (
    <TemplateTable data-qa="process-steps-table">
      <TemplateColumns />
      <Thead>
        <Tr>
          <Th>{t.templatesPage.name}</Th>
          <Th>{t.templatesPage.validity}</Th>
          <Th>{t.templatesPage.documentCount}</Th>
          <Th>{t.templatesPage.status}</Th>
          <Th />
        </Tr>
      </Thead>
      <Tbody>
        {steps.flatMap((step) => {
          const visible = step.templates.filter(
            (template) =>
              !visibleTemplateIds || visibleTemplateIds.has(template.id)
          )
          return [
            <Tr key={step.id} data-qa="step-heading-row">
              <StepHeadingCell colSpan={5}>
                <StepHeading step={step} />
              </StepHeadingCell>
            </Tr>,
            ...(visible.length === 0
              ? [
                  <Tr key={`${step.id}-empty`} data-qa="empty-step-row">
                    <Td colSpan={5}>
                      <InformationText>
                        {t.processes.noTemplatesInStep}
                      </InformationText>
                    </Td>
                  </Tr>
                ]
              : visible.map((template) => (
                  <TemplateRow
                    key={template.id}
                    template={template}
                    showType={false}
                    showLanguage={false}
                    onDuplicate={() =>
                      onOpenTemplateModal({
                        type: 'duplicate',
                        from: template.id
                      })
                    }
                    editingValidity={editingValidityId === template.id}
                    onEditValidity={() => setEditingValidityId(template.id)}
                    onCloseEditValidity={() => setEditingValidityId(null)}
                  />
                )))
          ]
        })}
      </Tbody>
    </TemplateTable>
  )
})

/** The step's number, and its document's short name and type */
export const StepHeading = React.memo(function StepHeading({
  step
}: {
  step: ProcessStep
}) {
  const { i18n } = useTranslation()
  return (
    <FixedSpaceRow $alignItems="center" $spacing="s">
      <StepNumber>{step.step}</StepNumber>
      <strong data-qa="step-document-short-name">
        {step.documentShortName}
      </strong>
      <InformationText>
        {i18n.documentTemplates.documentTypes[step.type]}
      </InformationText>
    </FixedSpaceRow>
  )
})

export const ProcessCard = React.memo(function ProcessCard({
  process,
  steps,
  warnings,
  visibleTemplateIds,
  onOpenTemplateModal
}: {
  process: DocumentProcess
  steps: ProcessStep[]
  warnings: ProcessWarning[]
  visibleTemplateIds: Set<DocumentTemplateId>
  onOpenTemplateModal: (mode: TemplateModalMode) => void
}) {
  const { i18n } = useTranslation()
  const [, navigate] = useLocation()
  const validity = processValidity(steps)
  return (
    <Card data-qa={`process-card-${process.name}`}>
      <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
        <FixedSpaceRow $alignItems="center">
          <H3 $noMargin>{process.name}</H3>
          <ProcessStatusChip
            status={processStatus(
              process,
              validity,
              LocalDate.todayInHelsinkiTz()
            )}
          />
          <ProcessWarningIcon warnings={warnings} />
        </FixedSpaceRow>
        <Button
          appearance="inline"
          icon={faPen}
          text={i18n.documentTemplates.processes.editProcess}
          onClick={() =>
            navigate(`/document-templates/processes/${process.id}`)
          }
          data-qa="edit-process"
        />
      </FixedSpaceRow>
      <ProcessFacts
        process={process}
        stepCount={steps.length}
        validity={validity}
      />
      {steps.length > 0 && (
        <StepTemplatesTable
          steps={steps}
          visibleTemplateIds={visibleTemplateIds}
          onOpenTemplateModal={onOpenTemplateModal}
        />
      )}
    </Card>
  )
})

const Card = styled.div`
  display: flex;
  flex-direction: column;
  gap: ${defaultMargins.s};
  border: 1px solid ${colors.grayscale.g15};
  border-radius: 4px;
  padding: ${defaultMargins.s} ${defaultMargins.m};
`

const FactsRow = styled.div`
  display: flex;
  flex-wrap: wrap;
  gap: ${defaultMargins.xs} ${defaultMargins.m};
  color: ${colors.grayscale.g70};
`

const StepHeadingCell = styled(Td)`
  padding-top: ${defaultMargins.m};
  background-color: ${colors.grayscale.g4};
`

export const StepNumber = styled.span`
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: ${colors.main.m4};
  color: ${colors.main.m1};
  font-weight: 600;
`
