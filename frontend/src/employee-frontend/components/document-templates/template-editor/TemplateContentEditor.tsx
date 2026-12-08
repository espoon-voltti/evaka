// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import { swapElements } from 'lib-common/array'
import { useForm, useFormElems, useFormField } from 'lib-common/form/hooks'
import type { DocumentTemplate } from 'lib-common/generated/api-types/document'
import LocalDate from 'lib-common/local-date'
import { useMutationResult } from 'lib-common/query'
import { AddButtonRow } from 'lib-components/atoms/buttons/AddButton'
import { AsyncButton } from 'lib-components/atoms/buttons/AsyncButton'
import { Button } from 'lib-components/atoms/buttons/Button'
import { MutateButton } from 'lib-components/atoms/buttons/MutateButton'
import Checkbox from 'lib-components/atoms/form/Checkbox'
import {
  localeByTemplateLanguage,
  TemplateLanguageProvider
} from 'lib-components/document-templates/TemplateLanguageContext'
import { getDocumentCategory } from 'lib-components/document-templates/documents'
import { ContentArea } from 'lib-components/layout/Container'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import LabelValueList from 'lib-components/molecules/LabelValueList'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { H1, H2 } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { featureFlags } from 'lib-customizations/employee'
import { faPen } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import { getTemplateFormInitialState, templateContentForm } from '../forms'
import {
  forceUnpublishDocumentTemplateMutation,
  publishDocumentTemplateMutation,
  updateDocumentTemplateBasicsMutation,
  updateDocumentTemplateContentMutation
} from '../queries'

import TemplateBasicsFields, {
  ProcessLink,
  templateBasicsFromTemplate,
  useTemplateBasicsForm
} from './TemplateBasicsFields'
import TemplateSectionModal from './TemplateSectionModal'
import TemplateSectionView from './TemplateSectionView'

interface Props {
  template: DocumentTemplate
  readOnly: boolean
}

export default React.memo(function TemplateContentEditor({
  template,
  readOnly
}: Props) {
  const { i18n } = useTranslation()
  const [, navigate] = useLocation()

  const [creatingSection, setCreatingSection] = useState(false)
  const [readyToPublish, setReadyToPublish] = useState(false)

  const { mutateAsync: updateDocumentTemplateContent } = useMutationResult(
    updateDocumentTemplateContentMutation
  )
  const { mutateAsync: publishDocumentTemplate } = useMutationResult(
    publishDocumentTemplateMutation
  )

  const form = useForm(
    templateContentForm,
    () => getTemplateFormInitialState(template.content),
    {
      ...i18n.validationErrors
    }
  )
  const sections = useFormField(form, 'sections')
  const sectionElems = useFormElems(sections)
  const locale = localeByTemplateLanguage[template.language]

  return (
    <div>
      <ContentArea $opaque>
        <BasicsSection template={template} editingAllowed={!readOnly} />
      </ContentArea>
      <Gap />
      <ContentArea $opaque>
        <H1>{template.name}</H1>
        <H2>
          Essi Esimerkkiläinen (
          {LocalDate.todayInHelsinkiTz().subYears(5).format()})
        </H2>
        <TemplateLanguageProvider value={locale}>
          <FixedSpaceColumn $spacing="L">
            {sectionElems.map((section, index) => (
              <TemplateSectionView
                key={section.state.id}
                bind={section}
                onMoveUp={() =>
                  sections.update((old) => swapElements(old, index, index - 1))
                }
                onMoveDown={() =>
                  sections.update((old) => swapElements(old, index, index + 1))
                }
                onDelete={() =>
                  sections.update((old) => [
                    ...old.slice(0, index),
                    ...old.slice(index + 1)
                  ])
                }
                first={index === 0}
                last={index === sectionElems.length - 1}
                readOnly={readOnly}
              />
            ))}
          </FixedSpaceColumn>

          {!readOnly && (
            <AddButtonRow
              text={i18n.documentTemplates.templateEditor.addSection}
              onClick={() => setCreatingSection(true)}
              data-qa="create-section-button"
            />
          )}

          {creatingSection && (
            <TemplateSectionModal
              onSave={(newSection) => {
                sections.update((old) => [...old, newSection])
                setCreatingSection(false)
              }}
              onCancel={() => setCreatingSection(false)}
            />
          )}
        </TemplateLanguageProvider>
      </ContentArea>

      <Gap />
      <ContentArea $opaque>
        <FixedSpaceRow $justifyContent="space-between" $alignItems="center">
          <Button
            text={i18n.common.goBack}
            onClick={() => navigate('/document-templates')}
          />

          {featureFlags.forceUnpublishDocumentTemplate &&
            template.published && (
              <ConfirmedMutation
                buttonStyle="BUTTON"
                buttonText={
                  i18n.documentTemplates.templateEditor.forceUnpublish.button
                }
                confirmationTitle={
                  i18n.documentTemplates.templateEditor.forceUnpublish
                    .confirmationTitle
                }
                confirmationText={
                  i18n.documentTemplates.templateEditor.forceUnpublish
                    .confirmationText
                }
                mutation={forceUnpublishDocumentTemplateMutation}
                onClick={() => ({ templateId: template.id })}
              />
            )}

          {!readOnly && (
            <FixedSpaceRow $alignItems="center">
              <Checkbox
                label={i18n.documentTemplates.templateEditor.readyToPublish}
                checked={readyToPublish}
                onChange={setReadyToPublish}
                data-qa="ready-to-publish-checkbox"
              />
              <AsyncButton
                text={i18n.common.save}
                primary
                data-qa="save-template"
                onClick={() =>
                  updateDocumentTemplateContent({
                    templateId: template.id,
                    body: form.value()
                  }).then((res) =>
                    readyToPublish
                      ? publishDocumentTemplate({ templateId: template.id })
                      : res
                  )
                }
                onSuccess={() => navigate('/document-templates')}
              />
            </FixedSpaceRow>
          )}
        </FixedSpaceRow>
      </ContentArea>
    </div>
  )
})

const BasicsSection = React.memo(function BasicsSection({
  template,
  editingAllowed
}: {
  template: DocumentTemplate
  editingAllowed: boolean
}) {
  const { i18n } = useTranslation()
  const [editing, setEditing] = useState(false)

  return editing ? (
    <BasicsEditor template={template} onClose={() => setEditing(false)} />
  ) : (
    <FixedSpaceColumn>
      <FixedSpaceRow $justifyContent="space-between">
        <H1>{template.name}</H1>
        {editingAllowed && (
          <Button
            appearance="inline"
            onClick={() => setEditing(true)}
            text={i18n.documentTemplates.templateEditor.editBasics}
            icon={faPen}
          />
        )}
      </FixedSpaceRow>
      <FixedSpaceRow $justifyContent="space-between" $alignItems="flex-start">
        <GrovingDiv>
          <LabelValueList
            spacing="small"
            contents={[
              {
                label: i18n.documentTemplates.templateModal.validity,
                value: template.validity.format()
              },
              {
                label: i18n.documentTemplates.templateModal.language,
                value: i18n.documentTemplates.languages[template.language]
              },
              {
                label: i18n.documentTemplates.templateModal.type,
                value: i18n.documentTemplates.documentTypes[template.type]
              },
              ...(getDocumentCategory(template.type) === 'decision'
                ? [
                    {
                      label:
                        i18n.documentTemplates.templateModal
                          .endDecisionWhenUnitChanges,
                      value: template.endDecisionWhenUnitChanges
                        ? i18n.common.yes
                        : i18n.common.no
                    }
                  ]
                : []),
              ...(template.process
                ? [
                    {
                      label: i18n.documentTemplates.templateModal.process,
                      value: (
                        <ProcessLink processId={template.process.id}>
                          {template.process.name}
                        </ProcessLink>
                      )
                    },
                    {
                      label: i18n.documentTemplates.templateModal.processStep,
                      value: `${i18n.documentTemplates.processes.step(template.process.step)} · ${template.process.documentShortName}`
                    }
                  ]
                : []),
              {
                label: i18n.documentTemplates.templateModal.placementTypes,
                value: template.placementTypes
                  .map((t) => i18n.placement.type[t])
                  .join(', ')
              },
              ...(template.process
                ? [
                    {
                      label:
                        i18n.documentTemplates.templateModal
                          .processDefinitionNumber,
                      value: template.processDefinitionNumber
                    },
                    {
                      label:
                        i18n.documentTemplates.templateModal
                          .archiveDurationMonths,
                      value: template.archiveDurationMonths ?? '-'
                    },
                    {
                      label:
                        i18n.documentTemplates.templateModal.archiveExternally,
                      value: template.archiveExternally
                        ? i18n.common.yes
                        : i18n.common.no
                    },
                    ...(template.confidentiality
                      ? [
                          {
                            label:
                              i18n.documentTemplates.templateModal
                                .confidentialityDuration,
                            value: template.confidentiality.durationYears
                          },
                          {
                            label:
                              i18n.documentTemplates.templateModal
                                .confidentialityBasis,
                            value: template.confidentiality.basis
                          }
                        ]
                      : [])
                  ]
                : []),
              {
                label: i18n.documentTemplates.templateModal.deletionRetention,
                value: `${template.deletionRetentionDays} ${i18n.common.days} ${
                  i18n.documentTemplates.templateModal.deletionRetentionBasis[
                    template.deletionRetentionBasis
                  ]
                }`
              }
            ]}
          />
          {template.type === 'CITIZEN_BASIC' && (
            <InfoBox
              message={i18n.documentTemplates.documentTypeInfos.CITIZEN_BASIC}
            />
          )}
          {template.type === 'OTHER_DECISION' && (
            <InfoBox
              message={i18n.documentTemplates.documentTypeInfos.OTHER_DECISION}
            />
          )}
          {template.type === 'OTHER' && (
            <InfoBox message={i18n.documentTemplates.documentTypeInfos.OTHER} />
          )}
        </GrovingDiv>
        <FixedSpaceColumn $spacing="xxs">
          <span>{template.legalBasis}</span>
          {template.confidential && (
            <span>{i18n.documentTemplates.templateEditor.confidential}</span>
          )}
        </FixedSpaceColumn>
      </FixedSpaceRow>
    </FixedSpaceColumn>
  )
})

const BasicsEditor = React.memo(function BasicsEditor({
  template,
  onClose
}: {
  template: DocumentTemplate
  onClose: () => void
}) {
  const { i18n } = useTranslation()
  const form = useTemplateBasicsForm(templateBasicsFromTemplate(template), {
    includeMigratedTypes: true
  })

  return (
    <FixedSpaceColumn>
      <TemplateBasicsFields form={form} />
      <FixedSpaceRow $justifyContent="flex-end">
        <Button onClick={onClose} text={i18n.common.cancel} />
        <MutateButton
          primary
          mutation={updateDocumentTemplateBasicsMutation}
          disabled={!form.isValid()}
          onClick={() => ({ templateId: template.id, body: form.value() })}
          text={i18n.common.save}
          onSuccess={onClose}
        />
      </FixedSpaceRow>
    </FixedSpaceColumn>
  )
})

const GrovingDiv = styled.div`
  flex-grow: 1;
`
