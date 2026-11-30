// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { LatLngTuple, LeafletEventHandlerFnMap } from 'leaflet'
import leaflet from 'leaflet'
import 'leaflet/dist/leaflet.css'
import type { Dispatch, SetStateAction } from 'react'
import React, { useEffect, useMemo, useRef } from 'react'
import {
  MapContainer,
  Marker,
  Popup,
  TileLayer,
  useMap,
  ZoomControl
} from 'react-leaflet'
import styled from 'styled-components'

import type { PublicUnit } from 'lib-common/generated/api-types/daycare'
import { colors } from 'lib-common/themes/evaka-theme'
import { isAutomatedTest } from 'lib-common/utils/helpers'
import ExternalLink from 'lib-components/atoms/ExternalLink'
import { fontWeights } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { mapConfig } from 'lib-customizations/citizen'

import { FooterContent } from '../Footer'
import { useLang, useTranslation } from '../localization'

import type { MapAddress } from './MapView'
import { mapViewBreakpoint } from './const'
import type { UnitWithDistance } from './distances'
import { formatDistance } from './distances'
import { formatCareTypes } from './format'
import markerAddress from './marker-address.svg'
import markerUnitHighlight from './marker-unit-highlight.svg'
import markerUnit from './marker-unit.svg'

export interface Props {
  units: (UnitWithDistance | PublicUnit)[]
  selectedUnit: PublicUnit | null
  selectedAddress: MapAddress | null
  setSelectedUnit: Dispatch<SetStateAction<PublicUnit | null>>
}

export default React.memo(function MapBox(props: Props) {
  const t = useTranslation()
  const [lang] = useLang()
  return (
    <Wrapper className="map-box">
      <Map
        center={mapConfig.center}
        zoom={mapConfig.initialZoom}
        zoomControl={false}
      >
        <MapContents {...props} />
        <ZoomControl
          key={lang}
          position="bottomright"
          zoomInTitle={t.map.zoomIn}
          zoomOutTitle={t.map.zoomOut}
        />
      </Map>
      <FooterWrapper>
        <FooterContent />
      </FooterWrapper>
    </Wrapper>
  )
})

const addressIcon = new leaflet.Icon({
  iconUrl: markerAddress,
  iconSize: [20, 38],
  iconAnchor: [10, 38],
  popupAnchor: [0, -18]
})

const unitIcon = new leaflet.Icon({
  iconUrl: markerUnit,
  iconSize: [30, 30],
  popupAnchor: [0, -18]
})

const unitHighlightIcon = new leaflet.Icon({
  iconUrl: markerUnitHighlight,
  iconSize: [30, 30],
  popupAnchor: [0, -18]
})

function MapContents({
  units,
  selectedUnit,
  selectedAddress,
  setSelectedUnit
}: Props) {
  const t = useTranslation()
  const map = useMap()

  useEffect(() => {
    const container = map.getContainer()
    container.setAttribute('role', 'region')
    container.setAttribute('aria-label', t.map.title)
  }, [map, t])

  useEffect(() => {
    if (selectedAddress) {
      const { lat, lon } = selectedAddress.coordinates
      map.stop()
      map.flyTo([lat, lon], mapConfig.addressZoom, {
        animate: !isAutomatedTest
      })
    }
  }, [map, selectedAddress])

  useEffect(() => {
    if (selectedUnit && selectedUnit.location) {
      const { lat, lon } = selectedUnit.location
      map.stop()
      map.panTo([lat, lon], { animate: !isAutomatedTest })
    }
  }, [map, selectedUnit])

  return (
    <>
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        detectRetina={true}
      />
      {selectedAddress && <AddressMarker address={selectedAddress} />}
      {units.map((unit) => (
        <UnitMarker
          key={unit.id}
          unit={unit}
          onClick={setSelectedUnit}
          isSelected={selectedUnit?.id === unit.id}
        />
      ))}
    </>
  )
}

function AddressMarker({ address }: { address: MapAddress }) {
  const { lat, lon } = address.coordinates
  const markerRef = useRef<leaflet.Marker>(null)

  useEffect(() => {
    const element = markerRef.current?.getElement()
    if (element) {
      element.setAttribute('data-qa', 'map-marker-address')
    }
  }, [markerRef])

  return (
    <Marker
      title={address.streetAddress}
      alt={address.streetAddress}
      position={[lat, lon]}
      icon={addressIcon}
      zIndexOffset={20}
      ref={markerRef}
    />
  )
}

interface UnitMarkerProps {
  unit: PublicUnit | UnitWithDistance
  isSelected: boolean
  onClick: (unit: PublicUnit) => void
}

const UnitMarker = React.memo(function UnitMarker({
  unit,
  isSelected,
  onClick
}: UnitMarkerProps) {
  const {
    id,
    name,
    type,
    location,
    providerType,
    streetAddress,
    url,
    clubApplyPeriod,
    daycareApplyPeriod,
    preschoolApplyPeriod
  } = unit

  const drivingDistance =
    'drivingDistance' in unit ? unit.drivingDistance : null

  const noApplying =
    providerType === 'PRIVATE' &&
    clubApplyPeriod === null &&
    daycareApplyPeriod === null &&
    preschoolApplyPeriod === null

  const t = useTranslation()
  const markerRef = useRef<leaflet.Marker>(null)

  useEffect(() => {
    const element = markerRef.current?.getElement()
    if (element) {
      element.setAttribute('data-qa', `map-marker-${id}`)
      element.setAttribute('title', name)
      element.setAttribute('alt', name)
    }
  }, [markerRef, id, name])

  const position = useMemo<LatLngTuple>(
    () => [location?.lat ?? 0, location?.lon ?? 0],
    [location]
  )
  const eventHandlers = useMemo<LeafletEventHandlerFnMap>(
    () => ({
      click: () => onClick(unit),
      // on popup open, move focus to the popup so that screen
      // readers can read the content without having to navigate
      // through all the markers first
      popupopen: (e) => {
        const element = e.popup.getElement()
        if (element) {
          element.setAttribute('role', 'dialog')
          element.setAttribute('aria-label', name)
          element
            .querySelector('.leaflet-popup-close-button')
            ?.setAttribute('aria-label', t.map.closePopup)
          element.setAttribute('tabindex', '-1')
          element.focus({ preventScroll: true })
        }
      },
      popupclose: () => {
        markerRef.current?.getElement()?.focus({ preventScroll: true })
      }
    }),
    [onClick, unit, name, t]
  )

  if (!location) return null

  return (
    <Marker
      title={name}
      alt={name}
      position={position}
      icon={isSelected ? unitHighlightIcon : unitIcon}
      zIndexOffset={isSelected ? 10 : 0}
      ref={markerRef}
      eventHandlers={eventHandlers}
    >
      <UnitPopup>
        <div data-qa={`map-popup-${id}`}>
          <UnitName data-qa="map-popup-name" translate="no">
            {name}
          </UnitName>
          <div>{t.common.unit.providerTypes[providerType]}</div>
          {noApplying && (
            <div data-qa="map-popup-no-applying">{t.map.noApplying}</div>
          )}
          <UnitDetails>
            <UnitDetailsLeft>
              {streetAddress}
              <br />
              {formatCareTypes(t, type).join(', ')}
            </UnitDetailsLeft>
            {drivingDistance !== null && (
              <UnitDetailsRight>
                {formatDistance(drivingDistance)}
              </UnitDetailsRight>
            )}
          </UnitDetails>
          {providerType === 'PRIVATE_SERVICE_VOUCHER' && (
            <>
              <Gap $size="s" />
              <ExternalLink
                text={t.common.unit.providerTypes.PRIVATE_SERVICE_VOUCHER}
                href={t.map.serviceVoucherLink}
                newTab
              />
            </>
          )}
          {!!url && (
            <>
              <Gap $size="xs" />
              <ExternalLink text={t.map.homepage} href={url} newTab />
            </>
          )}
        </div>
      </UnitPopup>
    </Marker>
  )
})

const Wrapper = styled.div`
  position: relative;
  z-index: 0;
  width: 100%;
  height: 100%;
  flex-grow: 100;
  flex-shrink: 0;

  display: flex;
  flex-direction: column;
  align-items: stretch;

  min-height: 500px;

  @media (max-width: ${mapViewBreakpoint}) {
    height: calc(100vh - 120px);
    min-height: unset;
  }

  .leaflet-popup-content-wrapper {
    border-radius: 2px;
  }
`

const Map = styled(MapContainer)`
  flex-grow: 1;
  width: 100%;
`

const FooterWrapper = styled.div`
  position: absolute;
  left: 0;
  bottom: 0;
  width: fit-content;
  background-color: ${colors.grayscale.g0};
  z-index: 999;
  margin-right: 250px;

  > div {
    margin: 0 ${defaultMargins.s} 0;
  }

  @media (max-width: 600px) {
    position: unset;
    width: 100%;
    display: flex;
    flex-wrap: wrap;
    justify-content: space-evenly;
    margin: 0;

    div:first-child {
      width: 100%;
      text-align: center;
    }
  }
`

const UnitPopup = styled(Popup)`
  font-family: 'Open Sans', sans-serif;
  font-size: 16px;
  line-height: 24px;

  .leaflet-popup-close-button {
    font-size: 24px !important;
    width: auto !important;
    height: auto !important;
    padding: 6px !important;
  }
`

const UnitName = styled.div`
  font-weight: ${fontWeights.semibold};
  margin-right: 20px;
`

const UnitDetails = styled.div`
  display: flex;
  font-size: 14px;
  font-weight: ${fontWeights.semibold};
  line-height: 21px;
  color: ${colors.grayscale.g70};
`

const UnitDetailsLeft = styled.div`
  flex: 1 1 auto;
`

const UnitDetailsRight = styled.div`
  margin-left: 20px;
  flex: 0 1 auto;
  white-space: nowrap;
`
