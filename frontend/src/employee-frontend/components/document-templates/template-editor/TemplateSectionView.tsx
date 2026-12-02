// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useState } from 'react'
import styled from 'styled-components'

import { swapElements } from 'lib-common/array'
import type { BoundForm } from 'lib-common/form/hooks'
import { useFormElems, useFormFields } from 'lib-common/form/hooks'
import { colors } from 'lib-common/themes/evaka-theme'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import ExpandingInfo from 'lib-components/molecules/ExpandingInfo'
import { H2 } from 'lib-components/typography'
import { defaultMargins } from 'lib-components/white-space'
import { faArrowDown, faArrowUp, faPen, faPlus, faTrash } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import type { templateSectionForm } from '../forms'

import TemplateQuestionModal from './TemplateQuestionModal'
import TemplateQuestionView from './TemplateQuestionView'
import TemplateSectionModal from './TemplateSectionModal'

const QuestionList = styled(FixedSpaceColumn)`
  padding: ${defaultMargins.m};
`

const Wrapper = styled.div<{ $readOnly: boolean }>`
  .section-actions {
    visibility: hidden;
  }

  border-style: dashed;
  border-width: 1px;
  border-color: transparent;
  &:hover {
    border-color: ${(p) =>
      p.$readOnly ? 'transparent' : colors.grayscale.g35};
    ${(p) => (p.$readOnly ? '' : `border: ${colors.grayscale.g35} 1px dashed;`)}

    .section-actions {
      visibility: visible;
    }
  }
`

const SectionTitleWrapper = styled.div`
  max-width: calc(100% - 280px);
`

const SectionActionsRow = styled(FixedSpaceRow)`
  position: absolute;
  right: ${defaultMargins.m};
  padding: ${defaultMargins.m};
  z-index: 1;
`

interface Props {
  bind: BoundForm<typeof templateSectionForm>
  onMoveUp: () => void
  onMoveDown: () => void
  onDelete: () => void
  first: boolean
  last: boolean
  readOnly: boolean
}

export default React.memo(function TemplateSectionView({
  bind,
  onMoveUp,
  onMoveDown,
  onDelete,
  first,
  last,
  readOnly
}: Props) {
  const { i18n } = useTranslation()
  const [editing, setEditing] = useState(false)
  const [creatingQuestion, setCreatingQuestion] = useState(false)
  const { label, questions, infoText } = useFormFields(bind)
  const questionElems = useFormElems(questions)

  return (
    <Wrapper $readOnly={readOnly} data-qa="template-section">
      <FixedSpaceRow $alignItems="baseline" $justifyContent="space-between">
        <SectionTitleWrapper>
          <ExpandingInfo info={infoText.state}>
            <H2>{label.value()}</H2>
          </ExpandingInfo>
        </SectionTitleWrapper>

        {!readOnly && (
          <SectionActionsRow
            $justifyContent="flex-end"
            className="section-actions"
          >
            <IconOnlyButton
              icon={faPlus}
              aria-label={i18n.documentTemplates.templateEditor.addQuestion}
              onClick={() => setCreatingQuestion(true)}
              data-qa="create-question-button"
            />
            <IconOnlyButton
              icon={faPen}
              aria-label={i18n.common.edit}
              onClick={() => setEditing(true)}
            />
            <IconOnlyButton
              icon={faArrowUp}
              aria-label={i18n.documentTemplates.templateEditor.moveUp}
              disabled={first}
              onClick={onMoveUp}
            />
            <IconOnlyButton
              icon={faArrowDown}
              aria-label={i18n.documentTemplates.templateEditor.moveDown}
              disabled={last}
              onClick={onMoveDown}
            />
            <IconOnlyButton
              icon={faTrash}
              aria-label={i18n.common.remove}
              disabled={questionElems.length > 0}
              onClick={onDelete}
            />
          </SectionActionsRow>
        )}
      </FixedSpaceRow>
      <QuestionList $spacing="L">
        {questionElems.map((question, index) => (
          <TemplateQuestionView
            key={question.state.state.id}
            bind={question}
            onMoveUp={() =>
              questions.update((old) => swapElements(old, index, index - 1))
            }
            onMoveDown={() =>
              questions.update((old) => swapElements(old, index, index + 1))
            }
            onDelete={() =>
              questions.update((old) => [
                ...old.slice(0, index),
                ...old.slice(index + 1)
              ])
            }
            first={index === 0}
            last={index === questionElems.length - 1}
            readOnly={readOnly}
          />
        ))}
      </QuestionList>
      {editing && (
        <TemplateSectionModal
          onSave={(s) => {
            bind.set(s)
            setEditing(false)
          }}
          onCancel={() => setEditing(false)}
          initialState={bind.state}
        />
      )}
      {creatingQuestion && (
        <TemplateQuestionModal
          onSave={(q) => {
            questions.update((old) => [...old, q])
            setCreatingQuestion(false)
          }}
          onCancel={() => setCreatingQuestion(false)}
        />
      )}
    </Wrapper>
  )
})
