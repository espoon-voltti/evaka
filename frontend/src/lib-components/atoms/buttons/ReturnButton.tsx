// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback } from 'react'
import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import { faAngleLeft } from 'lib-icons'

import { defaultMargins } from '../../white-space'

import { Button } from './Button'

interface WrapperProps {
  $margin?: string
}
export const ReturnButtonWrapper = styled.div<WrapperProps>`
  margin: ${(p) => p.$margin ?? defaultMargins.xs} 0;

  button {
    padding-left: 0;
    margin-left: 0;
    justify-content: flex-start;
  }

  @media (max-width: 1215px) {
    margin-left: ${defaultMargins.s};
  }

  @media print {
    display: none;
  }
`

const DarkerInlineButton = styled(Button)`
  color: ${colors.main.m1};

  &:hover {
    color: ${colors.main.m2Hover};
  }
`

type Props = {
  label: string
  'data-qa'?: string
  onClick?: () => void
}

export default React.memo(function ReturnButton({
  label,
  'data-qa': dataQa,
  onClick,
  margin
}: Props & { margin?: string }) {
  const defaultBehaviour = useCallback(() => history.go(-1), [])
  return onClick || history.length > 1 ? (
    <ReturnButtonWrapper $margin={margin}>
      <DarkerInlineButton
        appearance="inline"
        icon={faAngleLeft}
        text={label}
        onClick={onClick ?? defaultBehaviour}
        data-qa={dataQa}
      />
    </ReturnButtonWrapper>
  ) : null
})
