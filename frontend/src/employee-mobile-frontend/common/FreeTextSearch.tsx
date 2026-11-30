// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { animated } from '@react-spring/web'
import { useCallback } from 'react'
import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { defaultMargins } from 'lib-components/white-space'
import { faArrowLeft, faTimes } from 'lib-icons'

import { zIndex } from '../constants'

import { useTranslation } from './i18n'

export const SearchContainer = animated(styled.div`
  position: fixed;
  top: 0;
  left: 0;
  background: ${colors.grayscale.g4};
  width: 100vw;
  overflow-y: auto;
  z-index: ${zIndex.searchBar};
`)

const SearchInputContainer = styled.div`
  height: 60px;
  display: flex;
  justify-content: center;
  align-items: center;
  margin-bottom: ${defaultMargins.xs};
  position: relative;
`

const SearchInput = styled.input<{ $background?: string; $showClose: boolean }>`
  width: 100%;
  border: none;
  font-size: 1rem;
  background: ${(p) => p.$background ?? colors.grayscale.g4};
  display: flex;
  flex-direction: row;
  flex-wrap: nowrap;
  padding: 0.75rem;
  padding-left: 55px;
  font-size: 17px;
  outline: none;
  padding-right: ${(p) => (p.$showClose ? '50px' : '0')};
  color: ${colors.grayscale.g100};
  height: 100%;

  &::placeholder {
    color: ${colors.grayscale.g70};
  }

  &:focus {
    border-width: 2px;
    border-radius: 2px;
    border-style: solid;
    border-color: ${colors.main.m2Focus};
    padding-left: 53px;
  }
`

const CustomIcon = styled(FontAwesomeIcon)`
  color: ${colors.grayscale.g70};
  margin: 0 0.5rem;
  position: absolute;
  left: 10px;
  font-size: 22px;
  cursor: pointer;
`

const CustomIconButton = styled(IconOnlyButton)`
  float: right;
  position: absolute;
  color: ${colors.grayscale.g35};
  right: 20px;
`

type FreeTextSearchProps = {
  value: string
  setValue: (s: string) => void
  placeholder: string
  background?: string
  setShowSearch: (show: boolean) => void
  resultCount: number
}

export default function FreeTextSearch({
  value,
  setValue,
  placeholder,
  background,
  setShowSearch,
  resultCount
}: FreeTextSearchProps) {
  const clear = useCallback(() => setValue(''), [setValue])
  const { i18n } = useTranslation()

  return (
    <SearchInputContainer>
      <CustomIcon icon={faArrowLeft} onClick={() => setShowSearch(false)} />
      <SearchInput
        placeholder={placeholder}
        value={value}
        onChange={(e) => setValue(e.target.value)}
        data-qa="free-text-search-input"
        $background={background}
        $showClose={resultCount > 1}
      />
      {resultCount > 1 && (
        <CustomIconButton
          icon={faTimes}
          onClick={clear}
          size="m"
          aria-label={i18n.common.clear}
        />
      )}
    </SearchInputContainer>
  )
}
