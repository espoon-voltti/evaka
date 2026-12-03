// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { IconDefinition } from '@fortawesome/fontawesome-svg-core'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React from 'react'
import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import { faExclamationTriangle } from 'lib-icons'

import { fontWeights, H3, P } from '../../typography'
import { defaultMargins, Gap } from '../../white-space'

const Card = styled.div`
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;

  border: 1px solid ${colors.grayscale.g15};
  border-radius: 4px;
  background: ${colors.grayscale.g0};

  padding: ${defaultMargins.m} ${defaultMargins.L};
`

const IconContainer = styled.div<{ $color?: string }>`
  color: ${(p) => p.$color ?? colors.grayscale.g70};
  font-size: 40px;
  line-height: 1;
`

const Title = styled(H3)`
  font-weight: ${fontWeights.semibold};
`

export interface FailureMessage {
  title: string
  info?: string
}

interface ErrorSegmentProps extends FailureMessage {
  icon?: IconDefinition
  iconColor?: string
  children?: React.ReactNode
}

export default React.memo(function ErrorSegment({
  title,
  info,
  icon = faExclamationTriangle,
  iconColor,
  children
}: ErrorSegmentProps) {
  return (
    <Card role="status">
      <IconContainer $color={iconColor}>
        <FontAwesomeIcon icon={icon} />
      </IconContainer>
      <Gap $size="s" />
      <Title $noMargin>{title}</Title>
      {!!info && (
        <>
          <Gap $size="xs" />
          <P $noMargin>{info}</P>
        </>
      )}
      {!!children && (
        <>
          <Gap $size="m" />
          {children}
        </>
      )}
    </Card>
  )
})
