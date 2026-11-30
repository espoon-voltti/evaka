// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { IconDefinition } from '@fortawesome/fontawesome-svg-core'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useCallback } from 'react'
import styled from 'styled-components'

import type { Attachment } from 'lib-common/generated/api-types/attachment'
import type { AttachmentId } from 'lib-common/generated/api-types/shared'
import { colors } from 'lib-common/themes/evaka-theme'

import { FixedSpaceRow } from '../layout/flex-helpers'
import { useOpenFile } from '../utils/openFile'

import { fileIcon } from './FileUpload'

const DownloadButton = styled.button`
  background: none;
  border: none;
  color: ${colors.main.m1};
  cursor: pointer;
  font-size: 1rem;
  padding: 0;
  text-align: start;
  text-decoration: none;
`

interface FileDownloadButtonProps {
  file: Attachment
  getFileUrl: (fileId: AttachmentId, fileName: string) => string
  afterOpen?: () => void
  icon?: IconDefinition | boolean
  'data-qa'?: string
  text?: string
}

export default React.memo(function FileDownloadButton({
  file,
  getFileUrl,
  afterOpen,
  icon,
  'data-qa': dataQa,
  text
}: FileDownloadButtonProps) {
  const url = getFileUrl(file.id, file.name)
  const openFile = useOpenFile()

  const handleClick = useCallback(() => {
    void openFile(url).then((opened) => {
      if (opened) afterOpen?.()
    })
  }, [openFile, url, afterOpen])

  return (
    <DownloadButton onClick={handleClick} data-qa={dataQa}>
      <FixedSpaceRow $spacing="xs" $alignItems="center" key={file.id}>
        {icon && (
          <FontAwesomeIcon icon={icon === true ? fileIcon(file) : icon} />
        )}
        <div>{text ?? file.name}</div>
      </FixedSpaceRow>
    </DownloadButton>
  )
})
