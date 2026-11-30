// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'

import type {
  DraftContent,
  MessageAccount
} from 'lib-common/generated/api-types/messaging'
import { useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import { FixedSpaceColumn } from 'lib-components/layout/flex-helpers'
import { MessageTypeChip } from 'lib-components/messages/MessageCharacteristics'
import {
  Container,
  Header,
  TitleAndDate,
  Truncated
} from 'lib-components/messages/ThreadListItem'
import { defaultMargins } from 'lib-components/white-space'

import { renderResult } from '../async-rendering'
import { useTranslation } from '../common/i18n'

import { draftMessagesQuery } from './queries'

interface Props {
  account: MessageAccount
  onSelectDraft: (draft: DraftContent) => void
}

export default React.memo(function DraftMessagesList({
  account,
  onSelectDraft
}: Props) {
  const { i18n } = useTranslation()
  const draftMessages = useQueryResult(
    draftMessagesQuery({ accountId: account.id })
  )

  return renderResult(draftMessages, (messages) => (
    <div data-qa="draft-list">
      {messages.length > 0 ? (
        messages.map((message) => (
          <DraftMessagePreview
            key={message.id}
            message={message}
            onClick={() => onSelectDraft(message)}
          />
        ))
      ) : (
        <NoDrafts>{i18n.messages.noDrafts}</NoDrafts>
      )}
    </div>
  ))
})

const NoDrafts = styled.div`
  padding: ${defaultMargins.s};
  text-align: center;
`

const DraftMessagePreview = React.memo(function DraftMessagePreview({
  message,
  onClick
}: {
  message: DraftContent
  onClick: () => void
}) {
  const { i18n } = useTranslation()
  return (
    <Container
      $isRead={true}
      $active={false}
      data-qa="draft-message-preview"
      onClick={onClick}
    >
      <FixedSpaceColumn>
        <Header $isRead={true}>
          <Truncated data-qa="message-recipients">
            {message.recipientNames.join(', ')}
          </Truncated>
          <MessageTypeChip $color={colors.accents.a5orangeLight}>
            {i18n.messages.draft}
          </MessageTypeChip>
        </Header>
        <TitleAndDate $isRead={true}>
          <Truncated data-qa="message-preview-title">{message.title}</Truncated>
        </TitleAndDate>
        <Truncated>
          {message.content
            .substring(0, 200)
            .replace(new RegExp('\\n', 'g'), ' ')}
        </Truncated>
      </FixedSpaceColumn>
    </Container>
  )
})
