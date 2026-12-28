// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { SyntheticEvent } from 'react'
import React, { useCallback, useEffect, useState } from 'react'
import type { Crop } from 'react-image-crop'
import {
  ReactCrop,
  centerCrop,
  convertToPixelCrop,
  makeAspectCrop
} from 'react-image-crop'
import styled from 'styled-components'

import type { ChildId, DaycareId } from 'lib-common/generated/api-types/shared'
import { useMutationResult } from 'lib-common/query'
import { AsyncButton } from 'lib-components/atoms/buttons/AsyncButton'
import { Button } from 'lib-components/atoms/buttons/Button'
import StickyFooter from 'lib-components/layout/StickyFooter'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { InformationText } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'

import { uploadChildImageMutation } from '../child-attendance/queries'

import 'react-image-crop/dist/ReactCrop.css'

import { useTranslation } from '../common/i18n'

interface Props {
  unitId: DaycareId
  childId: ChildId
  image: string
  onReturn: () => void
}

export default React.memo(function ImageEditor({
  unitId,
  childId,
  image,
  onReturn
}: Props) {
  const { i18n } = useTranslation()
  const [crop, setCrop] = useState<Crop>()
  const [imageElem, setImageElem] = useState<HTMLImageElement | null>(null)
  const [submitting, setSubmitting] = useState(false)

  const { mutateAsync: uploadChildImage } = useMutationResult(
    uploadChildImageMutation
  )

  useEffect(() => {
    const htmlNode = document.querySelector('html')
    if (htmlNode) {
      htmlNode.style.overscrollBehavior = 'none'
    }

    const popStateHandler = (e: PopStateEvent) => {
      e.preventDefault()
      history.go(1)
      onReturn()
    }

    window.addEventListener('popstate', popStateHandler)

    return () => {
      if (htmlNode) {
        htmlNode.style.overscrollBehavior = 'auto'
      }
      window.removeEventListener('popstate', popStateHandler)
    }
  }, [onReturn])

  const onImageLoad = useCallback((e: SyntheticEvent<HTMLImageElement>) => {
    const image = e.currentTarget
    setImageElem(image)
    setCrop(
      centerCrop(
        makeAspectCrop(
          {
            // You don't need to pass a complete crop into
            // makeAspectCrop or centerCrop.
            unit: '%',
            width: 90
          },
          1,
          image.naturalWidth,
          image.naturalHeight
        ),
        image.naturalWidth,
        image.naturalHeight
      )
    )
  }, [])

  const onSave = useCallback(() => {
    if (!imageElem || !crop) return
    return cropImage(imageElem, crop).then((file) =>
      uploadChildImage({ unitId, childId, file })
    )
  }, [childId, crop, imageElem, unitId, uploadChildImage])

  const onSuccess = useCallback(() => {
    setSubmitting(false)
    onReturn()
  }, [onReturn])

  return (
    <div>
      <CropContainer>
        <CropWrapper>
          <ReactCrop
            aspect={1}
            crop={crop}
            onChange={(c) => setCrop(c)}
            circularCrop
            keepSelection
            // With keepSelection, a crop that shrinks to zero size disappears
            // and the user cannot draw a new one
            minWidth={32}
          >
            <img src={image} onLoad={onImageLoad} alt="" />
          </ReactCrop>
        </CropWrapper>
      </CropContainer>
      <Gap />
      <StickyFooter>
        <FooterContainer>
          <InformationText $centered>
            {i18n.childInfo.image.modalMenu.disclaimer}
          </InformationText>

          <ButtonRow>
            <Button
              text={i18n.common.cancel}
              onClick={onReturn}
              disabled={submitting}
            />
            <AsyncButton
              text={i18n.common.save}
              primary
              disabled={crop === undefined}
              onClick={onSave}
              onSuccess={onSuccess}
            />
          </ButtonRow>
        </FooterContainer>
      </StickyFooter>
    </div>
  )
})

const CropContainer = styled.div`
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  align-items: stretch;
  margin: ${defaultMargins.m};
`

const FooterContainer = styled.div`
  margin: ${defaultMargins.m};
`

const ButtonRow = styled(FixedSpaceRow)`
  width: 100%;
  justify-content: space-around;
  padding: ${defaultMargins.s};
`

const CropWrapper = styled.div`
  flex-grow: 1;
  flex-shrink: 1;

  /* The handle is an invisible touch target around the visible ::after marker */

  .ReactCrop__drag-handle,
  .ReactCrop__drag-handle:focus {
    width: 64px;
    height: 64px;
    background: none;
    border: none;
  }

  .ReactCrop__drag-handle::after {
    content: '';
    position: absolute;
    top: 50%;
    left: 50%;
    transform: translate(-50%, -50%);
    width: 12px;
    height: 12px;
    background: var(--rc-drag-handle-bg-colour);
    border: 1px solid var(--rc-border-color);
  }

  .ReactCrop__drag-handle:focus::after {
    background: var(--rc-focus-color);
  }
`

function cropImage(image: HTMLImageElement, crop: Crop): Promise<File> {
  let canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    throw new Error('Could not get canvas context')
  }
  const cropInPx =
    crop.unit === '%'
      ? convertToPixelCrop(crop, image.width, image.height)
      : crop

  const scaleX = image.naturalWidth / image.width
  const scaleY = image.naturalHeight / image.height
  const pixelRatio = window.devicePixelRatio

  canvas.width = cropInPx.width * pixelRatio
  canvas.height = cropInPx.height * pixelRatio

  ctx.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0)
  ctx.imageSmoothingQuality = 'high'

  ctx.drawImage(
    image,
    cropInPx.x * scaleX,
    cropInPx.y * scaleY,
    cropInPx.width * scaleX,
    cropInPx.height * scaleY,
    0,
    0,
    cropInPx.width,
    cropInPx.height
  )

  if (canvas.width > 512 || canvas.height > 512) {
    const resizedCanvas = document.createElement('canvas')
    resizedCanvas.width = Math.min((canvas.width / canvas.height) * 512, 512)
    resizedCanvas.height = Math.min((canvas.height / canvas.width) * 512, 512)
    resizedCanvas
      .getContext('2d')
      ?.drawImage(canvas, 0, 0, resizedCanvas.width, resizedCanvas.height)
    canvas = resizedCanvas
  }

  return new Promise<File>((resolve, reject) =>
    canvas.toBlob(
      (blob) => {
        if (blob) {
          resolve(
            new File([blob], 'cropped-image.jpeg', {
              type: blob.type
            })
          )
        } else {
          reject(new Error('Could not convert canvas to blob'))
        }
      },
      'image/jpeg',
      0.7
    )
  )
}
