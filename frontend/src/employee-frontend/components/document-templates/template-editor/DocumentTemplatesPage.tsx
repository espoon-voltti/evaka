// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import orderBy from 'lodash/orderBy'
import React, { useMemo, useState } from 'react'
import styled from 'styled-components'

import { combine } from 'lib-common/api'
import { array, object, oneOf, required, value } from 'lib-common/form/form'
import { useBoolean, useForm, useFormFields } from 'lib-common/form/hooks'
import type { ChildDocumentType } from 'lib-common/generated/api-types/document'
import { childDocumentTypes } from 'lib-common/generated/api-types/document'
import type { UiLanguage } from 'lib-common/generated/api-types/shared'
import { uiLanguages } from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { useQueryResult } from 'lib-common/query'
import AddButton from 'lib-components/atoms/buttons/AddButton'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { CheckboxF } from 'lib-components/atoms/form/Checkbox'
import MultiSelect from 'lib-components/atoms/form/MultiSelect'
import Container, { ContentArea } from 'lib-components/layout/Container'
import { Table, Tbody, Th, Thead, Tr } from 'lib-components/layout/Table'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { H1, H2, H3, InformationText, Label } from 'lib-components/typography'
import { Gap } from 'lib-components/white-space'
import { faFileImport } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import { renderResult } from '../../async-rendering'
import {
  documentProcessesQuery,
  documentTemplateSummariesQuery
} from '../queries'

import TemplateImportModal from './TemplateImportModal'
import type { TemplateModalMode } from './TemplateModal'
import TemplateModal from './TemplateModal'
import TemplateRow from './TemplateRow'

const SectionHeader = styled.div`
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
`

const FilterLabel = styled(Label)`
  min-width: 180px;
`

const MultiselectStaticWidth = styled.div`
  min-width: 520px;
`

const filtersForm = object({
  active: required(value<boolean>()),
  draft: required(value<boolean>()),
  future: required(value<boolean>()),
  past: required(value<boolean>()),
  type: oneOf<ChildDocumentType>(),
  language: array(value<UiLanguage>())
})

export default React.memo(function DocumentTemplatesPage() {
  const { i18n } = useTranslation()
  const t = i18n.documentTemplates

  const templates = useQueryResult(documentTemplateSummariesQuery())
  const processes = useQueryResult(documentProcessesQuery())

  const [importModalOpen, { on: openImportModal, off: closeImportModal }] =
    useBoolean(false)
  const [templateModalMode, setTemplateModalMode] =
    useState<TemplateModalMode | null>(null)
  const [editingValidityId, setEditingValidityId] = useState<string | null>(
    null
  )

  const form = useForm(
    filtersForm,
    () => ({
      active: true,
      draft: true,
      future: true,
      past: false,
      type: {
        domValue: '',
        options: childDocumentTypes.map((t) => ({
          value: t,
          domValue: t,
          label: i18n.documentTemplates.documentTypes[t]
        }))
      },
      language: [...uiLanguages]
    }),
    i18n.validationErrors
  )

  const { active, draft, future, past, type, language } = useFormFields(form)

  const filteredTemplates = useMemo(
    () =>
      templates.map((templates) =>
        templates.filter((template) => {
          const today = LocalDate.todayInHelsinkiTz()
          if (
            !active.value() &&
            template.validity.includes(today) &&
            template.published
          )
            return false
          if (!draft.value() && !template.published) return false
          if (
            !future.value() &&
            template.validity.start.isAfter(today) &&
            template.published
          )
            return false
          if (
            !past.value() &&
            template.validity.end &&
            template.validity.end.isBefore(today)
          )
            return false
          if (type.value() !== undefined && type.value() !== template.type)
            return false
          if (
            language.value().length > 0 &&
            !language.value().includes(template.language)
          )
            return false

          return true
        })
      ),
    [templates, active, draft, future, past, type, language]
  )

  return (
    <Container>
      <ContentArea $opaque>
        <H1>{t.title}</H1>
        <FixedSpaceColumn>
          <FixedSpaceRow $alignItems="center">
            <FilterLabel>
              {i18n.documentTemplates.templatesPage.filters.validity}
            </FilterLabel>
            <FixedSpaceRow>
              <CheckboxF
                bind={active}
                label={i18n.documentTemplates.templatesPage.filters.active}
              />
              <CheckboxF
                bind={draft}
                label={i18n.documentTemplates.templatesPage.filters.draft}
              />
              <CheckboxF
                bind={future}
                label={i18n.documentTemplates.templatesPage.filters.future}
              />
              <CheckboxF
                bind={past}
                label={i18n.documentTemplates.templatesPage.filters.past}
              />
            </FixedSpaceRow>
          </FixedSpaceRow>
          <FixedSpaceRow $alignItems="center">
            <FilterLabel>
              {i18n.documentTemplates.templatesPage.filters.type}
            </FilterLabel>
            <SelectF
              bind={type}
              placeholder={i18n.documentTemplates.templatesPage.filters.all}
            />
          </FixedSpaceRow>
          <FixedSpaceRow $alignItems="center">
            <FilterLabel>
              {i18n.documentTemplates.templatesPage.filters.language}
            </FilterLabel>
            <MultiselectStaticWidth>
              <MultiSelect
                value={language.state}
                options={uiLanguages}
                onChange={language.set}
                getOptionId={(lang) => lang}
                getOptionLabel={(lang) =>
                  i18n.documentTemplates.languages[lang]
                }
                placeholder={i18n.documentTemplates.templatesPage.filters.all}
              />
            </MultiselectStaticWidth>
          </FixedSpaceRow>
        </FixedSpaceColumn>
        <Gap />
        {templateModalMode && (
          <TemplateModal
            mode={templateModalMode}
            onClose={() => setTemplateModalMode(null)}
          />
        )}
        {importModalOpen && (
          <TemplateImportModal
            onClose={closeImportModal}
            onContinue={(data) => {
              closeImportModal()
              setTemplateModalMode({ type: 'import', data })
            }}
          />
        )}
        {renderResult(
          combine(processes, filteredTemplates),
          ([allProcesses, visibleTemplates]) => {
            const processesWithTemplates = orderBy(allProcesses, (p) => p.name)
              .map((process) => ({
                process,
                templates: visibleTemplates.filter(
                  (t) => t.process?.id === process.id
                )
              }))
              .filter(({ templates }) => templates.length > 0)
            const plainTemplates = visibleTemplates.filter(
              (t) => t.process === null
            )
            return (
              <>
                <Gap />
                <H2>{t.processes.title}</H2>
                <FixedSpaceColumn $spacing="L" data-qa="process-list">
                  {processesWithTemplates.length === 0 && (
                    <InformationText>{t.processes.noProcesses}</InformationText>
                  )}
                  {processesWithTemplates.map(({ process, templates }) => (
                    <div key={process.id} data-qa="process">
                      <H3 $noMargin>
                        {process.name} · {process.processDefinitionNumber}
                      </H3>
                      <Table>
                        <Thead>
                          <Tr>
                            <Th>{t.templatesPage.name}</Th>
                            <Th>{t.templatesPage.type}</Th>
                            <Th>{t.templatesPage.validity}</Th>
                            <Th>{t.templatesPage.documentCount}</Th>
                            <Th>{t.templatesPage.status}</Th>
                            <Th />
                          </Tr>
                        </Thead>
                        <Tbody>
                          {orderBy(
                            templates,
                            [(t) => t.validity.start, (t) => t.name],
                            ['desc', 'asc']
                          ).map((template) => (
                            <TemplateRow
                              key={template.id}
                              template={template}
                              showLanguage={false}
                              onDuplicate={() =>
                                setTemplateModalMode({
                                  type: 'duplicate',
                                  from: template.id
                                })
                              }
                              editingValidity={
                                editingValidityId === template.id
                              }
                              onEditValidity={() =>
                                setEditingValidityId(template.id)
                              }
                              onCloseEditValidity={() =>
                                setEditingValidityId(null)
                              }
                            />
                          ))}
                        </Tbody>
                      </Table>
                    </div>
                  ))}
                </FixedSpaceColumn>
                <Gap $size="XXL" />
                <SectionHeader>
                  <H2 $noMargin>{t.processes.plainTemplatesTitle}</H2>
                  <FixedSpaceRow $spacing="L">
                    <AddButton
                      flipped
                      onClick={openImportModal}
                      icon={faFileImport}
                      text={t.templatesPage.import}
                      data-qa="import-template"
                    />
                    <AddButton
                      flipped
                      onClick={() => setTemplateModalMode({ type: 'new' })}
                      text={t.templatesPage.add}
                      data-qa="create-template-button"
                    />
                  </FixedSpaceRow>
                </SectionHeader>
                <Table data-qa="plain-templates-table">
                  <Thead>
                    <Tr>
                      <Th>{t.templatesPage.name}</Th>
                      <Th>{t.templatesPage.type}</Th>
                      <Th>{t.templatesPage.language}</Th>
                      <Th>{t.templatesPage.validity}</Th>
                      <Th>{t.templatesPage.documentCount}</Th>
                      <Th>{t.templatesPage.status}</Th>
                      <Th />
                    </Tr>
                  </Thead>
                  <Tbody>
                    {orderBy(
                      plainTemplates,
                      [(t) => t.validity.start, (t) => t.name],
                      ['desc', 'asc']
                    ).map((template) => (
                      <TemplateRow
                        key={template.id}
                        template={template}
                        showLanguage
                        onDuplicate={() =>
                          setTemplateModalMode({
                            type: 'duplicate',
                            from: template.id
                          })
                        }
                        editingValidity={editingValidityId === template.id}
                        onEditValidity={() => setEditingValidityId(template.id)}
                        onCloseEditValidity={() => setEditingValidityId(null)}
                      />
                    ))}
                  </Tbody>
                </Table>
              </>
            )
          }
        )}
      </ContentArea>
    </Container>
  )
})
