// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useMemo, useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import { combine } from 'lib-common/api'
import type {
  DocumentProcess,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type {
  DocumentProcessId,
  DocumentTemplateId
} from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import { useIdRouteParam } from 'lib-common/useRouteParams'
import AddButton from 'lib-components/atoms/buttons/AddButton'
import { Button } from 'lib-components/atoms/buttons/Button'
import { MutateButton } from 'lib-components/atoms/buttons/MutateButton'
import ReturnButton from 'lib-components/atoms/buttons/ReturnButton'
import Container, { ContentArea } from 'lib-components/layout/Container'
import { Tbody, Th, Thead, Tr } from 'lib-components/layout/Table'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import LabelValueList from 'lib-components/molecules/LabelValueList'
import { H1, H2, InformationText } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { faFileImport, faPen, faTrash } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import { renderResult } from '../../async-rendering'
import {
  deleteDocumentProcessMutation,
  deleteDocumentProcessStepMutation,
  documentProcessQuery,
  documentTemplateSummariesQuery,
  publishDocumentProcessMutation,
  updateDocumentProcessMutation
} from '../queries'
import type { TemplateStep } from '../template-editor/TemplateBasicsFields'
import TemplateImportModal from '../template-editor/TemplateImportModal'
import type { TemplateModalMode } from '../template-editor/TemplateModal'
import TemplateModal from '../template-editor/TemplateModal'
import TemplateRow, {
  TemplateColumns,
  TemplateTable
} from '../template-editor/TemplateRow'

import {
  ProcessFacts,
  ProcessStatusChip,
  ProcessWarnings,
  StepHeading
} from './ProcessComponents'
import {
  ProcessSettingsFields,
  useDocumentProcessForm
} from './ProcessSettings'
import ProcessStepModal from './ProcessStepModal'
import type { ProcessStep } from './process-steps'
import {
  processStatus,
  processSteps,
  processValidity,
  processWarnings
} from './process-steps'

export default React.memo(function ProcessPage() {
  const processId = useIdRouteParam<DocumentProcessId>('processId')
  const process = useQueryResult(documentProcessQuery({ processId }))
  const templates = useQueryResult(documentTemplateSummariesQuery())

  return (
    <Container>
      {renderResult(combine(process, templates), ([process, templates]) => (
        <ProcessView process={process} templates={templates} />
      ))}
    </Container>
  )
})

const ProcessView = React.memo(function ProcessView({
  process,
  templates
}: {
  process: DocumentProcess
  templates: DocumentTemplateSummary[]
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.processes
  const [, navigate] = useLocation()
  const [editing, setEditing] = useState(false)
  const [templateModalMode, setTemplateModalMode] =
    useState<TemplateModalMode | null>(null)
  const [editedStep, setEditedStep] = useState<ProcessStep | 'new' | null>(null)
  const [importStep, setImportStep] = useState<TemplateStep | null>(null)

  const today = LocalDate.todayInHelsinkiTz()
  const steps = useMemo(
    () => processSteps(process, templates),
    [process, templates]
  )
  const warnings = useMemo(() => processWarnings(steps, today), [steps, today])
  const validity = useMemo(() => processValidity(steps), [steps])
  const status = processStatus(process, validity, today)
  const languageLocked =
    process.published ||
    steps.some((s) => s.templates.some((template) => template.published))
  const canPublish =
    !process.published &&
    steps.length > 0 &&
    !warnings.some((w) => w.type === 'INCOMPLETE' || w.type === 'EMPTY_STEP')

  return (
    <>
      <ReturnButton
        label={i18n.common.goBack}
        onClick={() => navigate('/document-templates')}
        data-qa="return-to-templates"
      />
      <ContentArea $opaque>
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <FixedSpaceRow $alignItems="center">
            <H1 $noMargin data-qa="process-name">
              {process.name}
            </H1>
            <ProcessStatusChip status={status} />
          </FixedSpaceRow>
          <FixedSpaceRow>
            {!process.published && (
              <ConfirmedMutation
                buttonText={t.publish}
                primary
                disabled={!canPublish}
                confirmationTitle={t.publishConfirmTitle}
                confirmationText={t.publishConfirmText}
                mutation={publishDocumentProcessMutation}
                onClick={() => ({ processId: process.id })}
                data-qa="publish-process"
              />
            )}
            {steps.length === 0 && (
              <ConfirmedMutation
                buttonText={t.delete}
                confirmationTitle={t.deleteConfirmTitle}
                mutation={deleteDocumentProcessMutation}
                onClick={() => ({ processId: process.id })}
                onSuccess={() => navigate('/document-templates')}
                data-qa="delete-process"
              />
            )}
          </FixedSpaceRow>
        </FixedSpaceRow>
        <ProcessFacts
          process={process}
          stepCount={steps.length}
          validity={validity}
        />
      </ContentArea>
      <Gap />
      <ContentArea $opaque>
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <H2 $noMargin>{t.settings}</H2>
          {!editing && (
            <Button
              appearance="inline"
              icon={faPen}
              text={i18n.common.edit}
              onClick={() => setEditing(true)}
              data-qa="edit-process-settings"
            />
          )}
        </FixedSpaceRow>
        <Gap $size="s" />
        {editing ? (
          <ProcessSettingsEditor
            process={process}
            languageLocked={languageLocked}
            onClose={() => setEditing(false)}
          />
        ) : (
          <LabelValueList
            spacing="small"
            contents={[
              { label: t.name, value: process.name },
              {
                label: t.language,
                value: i18n.documentTemplates.languages[process.language]
              },
              {
                label: t.processDefinitionNumber,
                value: process.processDefinitionNumber
              },
              {
                label: t.archiveDurationMonths,
                value: process.archiveDurationMonths
              },
              {
                label: t.archiveExternally,
                value: process.archiveExternally
                  ? i18n.common.yes
                  : i18n.common.no
              },
              {
                label: t.placementTypes,
                value: process.placementTypes
                  .map((pt) => i18n.placement.type[pt])
                  .join(', ')
              }
            ]}
          />
        )}
      </ContentArea>
      <Gap />
      <ContentArea $opaque>
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <H2 $noMargin>{t.steps}</H2>
          {!process.published && (
            <AddButton
              flipped
              text={t.addStep}
              onClick={() => setEditedStep('new')}
              data-qa="add-step"
            />
          )}
        </FixedSpaceRow>
        <Gap $size="s" />
        <FixedSpaceColumn $spacing="L">
          {steps.length === 0 && <InformationText>{t.noSteps}</InformationText>}
          {steps.map((step) => (
            <StepBlock key={step.id} data-qa={`step-${step.step}`}>
              <FixedSpaceRow
                $justifyContent="space-between"
                $alignItems="flex-start"
              >
                <StepHeading step={step} />
                <FixedSpaceRow>
                  <Button
                    appearance="inline"
                    icon={faPen}
                    text={t.editStep}
                    onClick={() => setEditedStep(step)}
                    data-qa="edit-step"
                  />
                  {!process.published &&
                    step === steps.at(-1) &&
                    step.templates.length === 0 && (
                      <ConfirmedMutation
                        buttonStyle="INLINE"
                        icon={faTrash}
                        buttonText={t.deleteStep}
                        confirmationTitle={t.deleteStepConfirmTitle}
                        mutation={deleteDocumentProcessStepMutation}
                        onClick={() => ({
                          processId: process.id,
                          stepId: step.id
                        })}
                        data-qa="delete-step"
                      />
                    )}
                </FixedSpaceRow>
              </FixedSpaceRow>
              {step.templates.length > 0 ? (
                <StepTemplates
                  templates={step.templates}
                  onOpenTemplateModal={setTemplateModalMode}
                />
              ) : (
                <InformationText>{t.noTemplatesInStep}</InformationText>
              )}
              <FixedSpaceRow $spacing="L">
                <AddButton
                  text={t.addTemplate}
                  onClick={() =>
                    setTemplateModalMode({
                      type: 'new',
                      step: { id: step.id, type: step.type }
                    })
                  }
                  data-qa={`add-template-to-step-${step.step}`}
                />
                <AddButton
                  icon={faFileImport}
                  text={t.importTemplate}
                  onClick={() =>
                    setImportStep({ id: step.id, type: step.type })
                  }
                  data-qa={`import-template-to-step-${step.step}`}
                />
              </FixedSpaceRow>
            </StepBlock>
          ))}
          <ProcessWarnings warnings={warnings} />
        </FixedSpaceColumn>
      </ContentArea>
      {editedStep !== null && (
        <ProcessStepModal
          processId={process.id}
          step={editedStep === 'new' ? null : editedStep}
          typeLocked={
            editedStep !== 'new' &&
            (process.published || editedStep.templates.length > 0)
          }
          onClose={() => setEditedStep(null)}
        />
      )}
      {importStep && (
        <TemplateImportModal
          onClose={() => setImportStep(null)}
          onContinue={(data) => {
            setImportStep(null)
            setTemplateModalMode({ type: 'import', data, step: importStep })
          }}
        />
      )}
      {templateModalMode && (
        <TemplateModal
          mode={templateModalMode}
          onClose={() => setTemplateModalMode(null)}
        />
      )}
    </>
  )
})

const ProcessSettingsEditor = React.memo(function ProcessSettingsEditor({
  process,
  languageLocked,
  onClose
}: {
  process: DocumentProcess
  languageLocked: boolean
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const form = useDocumentProcessForm(process)
  return (
    <FixedSpaceColumn>
      <ProcessSettingsFields form={form} languageLocked={languageLocked} />
      <FixedSpaceRow $justifyContent="flex-end">
        <Button onClick={onClose} text={i18n.common.cancel} />
        <MutateButton
          primary
          mutation={updateDocumentProcessMutation}
          disabled={!form.isValid()}
          onClick={() => ({ processId: process.id, body: form.value() })}
          text={i18n.common.save}
          onSuccess={onClose}
          data-qa="save-process-settings"
        />
      </FixedSpaceRow>
    </FixedSpaceColumn>
  )
})

const StepTemplates = React.memo(function StepTemplates({
  templates,
  onOpenTemplateModal
}: {
  templates: DocumentTemplateSummary[]
  onOpenTemplateModal: (mode: TemplateModalMode) => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates.templatesPage
  const [editingValidityId, setEditingValidityId] =
    useState<DocumentTemplateId | null>(null)
  return (
    <TemplateTable>
      <TemplateColumns />
      <Thead>
        <Tr>
          <Th>{t.name}</Th>
          <Th>{t.validity}</Th>
          <Th>{t.documentCount}</Th>
          <Th>{t.status}</Th>
          <Th />
        </Tr>
      </Thead>
      <Tbody>
        {templates.map((template) => (
          <TemplateRow
            key={template.id}
            template={template}
            showType={false}
            showLanguage={false}
            onDuplicate={() =>
              onOpenTemplateModal({ type: 'duplicate', from: template.id })
            }
            editingValidity={editingValidityId === template.id}
            onEditValidity={() => setEditingValidityId(template.id)}
            onCloseEditValidity={() => setEditingValidityId(null)}
          />
        ))}
      </Tbody>
    </TemplateTable>
  )
})

const StepBlock = styled.div`
  display: flex;
  flex-direction: column;
  gap: ${defaultMargins.s};
  border: 1px solid ${colors.grayscale.g15};
  border-radius: 4px;
  padding: ${defaultMargins.s} ${defaultMargins.m};
`
