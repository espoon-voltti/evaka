// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import styled, { css } from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import Title from 'lib-components/atoms/Title'
import { AsyncButton } from 'lib-components/atoms/buttons/AsyncButton'
import { Button } from 'lib-components/atoms/buttons/Button'
import { MutateButton } from 'lib-components/atoms/buttons/MutateButton'
import { fontWeights } from 'lib-components/typography'
import type { SpacingSize } from 'lib-components/white-space'
import { defaultMargins, isSpacingSize } from 'lib-components/white-space'

const wideButtonCss = css`
  @media screen and (max-width: 1023px) {
    margin-bottom: ${defaultMargins.s};
    width: 100%;
    white-space: normal;
    height: 64px;
  }
`

export const WideAsyncButton = styled(AsyncButton)`
  ${wideButtonCss}
`

export const WideMutateButton = styled(MutateButton)`
  ${wideButtonCss}
` as typeof MutateButton

export const InlineWideAsyncButton = styled(WideAsyncButton)`
  border: none;
`

export const FlexColumn = styled.div<{
  // oxlint-disable-next-line typescript/no-redundant-type-constituents
  $paddingHorizontal?: SpacingSize | string
}>`
  @media screen and (max-width: 1023px) {
    justify-content: space-between;
  }
  display: flex;
  flex-direction: column;
  flex-wrap: wrap;
  padding: ${(p) =>
    `0 ${
      p.$paddingHorizontal
        ? isSpacingSize(p.$paddingHorizontal)
          ? defaultMargins[p.$paddingHorizontal]
          : p.$paddingHorizontal
        : 0
    }`};
`

export const ArrivalTime = styled.span`
  font-family: 'Open Sans', sans-serif;
  font-size: 16px;
  font-style: normal;
  font-weight: ${fontWeights.medium};
  line-height: 27px;
  letter-spacing: 0;
  display: flex;
  flex-direction: row;
  color: ${colors.grayscale.g70};

  span:first-child {
    margin-right: ${defaultMargins.xs};
    font-weight: ${fontWeights.semibold};
  }
`

export const ServiceTime = styled.div`
  padding: ${defaultMargins.xxs};
  color: ${colors.grayscale.g70};
  text-align: center;
`

export const Actions = styled.div`
  width: 100%;
  display: flex;

  * > button {
    flex-grow: 1;
  }
`

export const CustomTitle = styled(Title)`
  margin-top: 0;
  margin-bottom: 0;
  text-align: center;
`

export const BackButtonInline = styled(Button).attrs({
  appearance: 'inline'
})`
  color: ${colors.main.m1};
  margin-top: ${defaultMargins.s};
  margin-left: ${defaultMargins.s};
  margin-bottom: ${defaultMargins.s};
  overflow-x: hidden;
  width: calc(100vw - 16px);
  display: flex;
  justify-content: flex-start;
`

export const TimeWrapper = styled.div`
  display: flex;
  flex-direction: column;
  align-items: center;
  font-size: 60px;
  color: ${colors.main.m1};
  font-weight: ${fontWeights.semibold};

  input {
    font-size: 60px;
    color: ${colors.main.m1};
    font-family: Montserrat, sans-serif;
    font-weight: ${fontWeights.light};
    border-bottom: none;
  }
`
