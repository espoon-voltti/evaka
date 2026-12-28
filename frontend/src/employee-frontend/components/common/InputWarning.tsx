// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import { fasExclamationTriangle } from 'lib-icons'

interface Props {
  text: string
  'data-qa'?: string
}

export function InputWarning({ text, 'data-qa': dataQa }: Props) {
  return (
    <div data-qa={dataQa}>
      <WarningText>{text}</WarningText>
      <WarningIcon />
    </div>
  )
}

const WarningText = styled.span`
  color: ${colors.grayscale.g70};
  font-style: italic;
  margin-right: 12px;
  font-size: 1em;
`

const WarningIcon = () => (
  <FontAwesomeIcon
    icon={fasExclamationTriangle}
    size="1x"
    color={colors.status.warning}
  />
)
