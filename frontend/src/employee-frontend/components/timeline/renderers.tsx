// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'
import { Link } from 'wouter'

import type DateRange from 'lib-common/date-range'
import FiniteDateRange from 'lib-common/finite-date-range'
import type { CreationModificationMetadata } from 'lib-common/generated/api-types/family'
import type {
  TimelineChildDetailed,
  TimelineFeeAlteration,
  TimelineFeeDecision,
  TimelineIncome,
  TimelinePartnerDetailed,
  TimelinePlacement,
  TimelineServiceNeed,
  TimelineValueDecision
} from 'lib-common/generated/api-types/timeline'
import type HelsinkiDateTime from 'lib-common/helsinki-date-time'
import { formatCents } from 'lib-common/money'
import { formatPersonName } from 'lib-common/names'
import { maxOf, minOf } from 'lib-common/ordered'
import { colors } from 'lib-common/themes/evaka-theme'
import { FixedSpaceColumn } from 'lib-components/layout/flex-helpers'
import { PersonName } from 'lib-components/molecules/PersonNames'
import { Gap } from 'lib-components/white-space'

import { useTranslation } from '../../state/i18n'

import TimelineGroup from './TimelineGroup'
import type { WithRange } from './common'

type SummaryRenderer<T extends WithRange> = (props: {
  elem: T
}) => React.ReactNode
type TooltipRenderer<T extends WithRange> = (props: {
  elem: T
}) => React.ReactNode
type MetadataRenderer<T extends WithRange> = (props: {
  elem: T
}) => React.ReactNode
type NestedContentRenderer<T extends WithRange> = (props: {
  elem: T
  timelineRange: FiniteDateRange
  zoom: number
}) => React.ReactNode
export interface EventRenderer<T extends WithRange> {
  Metadata?: MetadataRenderer<T>
  color: (elem: T) => string
  linkProvider?: (elem: T) => string
  Summary: SummaryRenderer<T>
  Tooltip?: TooltipRenderer<T>
  NestedContent?: NestedContentRenderer<T>
  eventType: string
}

const TlNestedContainer = styled.div`
  width: 100%;
  min-height: 30px;
  display: flex;
  flex-direction: column;
`

export const monthRenderer: EventRenderer<WithRange> = {
  color: () => colors.grayscale.g0,
  Summary: ({ elem }) => elem.range.start.format('MM/yyyy'),
  eventType: 'month'
}

export const feeDecisionRenderer: EventRenderer<TimelineFeeDecision> = {
  color: ({ status }) => {
    switch (status) {
      case 'SENT':
      case 'WAITING_FOR_SENDING':
      case 'WAITING_FOR_MANUAL_SENDING':
        return '#80f6ff'
      case 'DRAFT':
        return '#c3e1e0'
      case 'ANNULLED':
        return '#aeb6b7'
      case 'IGNORED':
        return '#e8e8e8'
    }
  },
  linkProvider: (elem) => `/employee/finance/fee-decisions/${elem.id}`,
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return `${i18n.timeline.feeDecision} ${
      i18n.feeDecision.status[elem.status]
    }`
  },
  Tooltip: ({ elem }) => {
    const { i18n } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>{i18n.feeDecision.status[elem.status]}</span>
        <span>{formatCents(elem.totalFee)} €</span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'fee-decision'
}

export const valueDecisionRenderer: EventRenderer<TimelineValueDecision> = {
  color: ({ status }) => {
    switch (status) {
      case 'SENT':
      case 'WAITING_FOR_SENDING':
      case 'WAITING_FOR_MANUAL_SENDING':
        return '#80f6ff'
      case 'DRAFT':
        return '#c3e1e0'
      case 'ANNULLED':
        return '#aeb6b7'
      case 'IGNORED':
        return '#e8e8e8'
    }
  },
  linkProvider: (elem) => `/employee/finance/value-decisions/${elem.id}`,
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return `${i18n.timeline.valueDecision} ${
      i18n.valueDecision.status[elem.status]
    }`
  },
  Tooltip: ({ elem }) => {
    const { i18n } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>{i18n.valueDecision.status[elem.status]}</span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'value-decision'
}

export const incomeRenderer: EventRenderer<TimelineIncome> = {
  color: () => '#99ff99',
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return i18n.personProfile.income.details.effectOptions[elem.effect]
  },
  Tooltip: ({ elem }) => {
    const { i18n } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>
          {i18n.personProfile.income.details.effectOptions[elem.effect]}
        </span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'income'
}

interface FridgeRelationMetadataProps {
  creationModificationMetadata: CreationModificationMetadata
  originApplicationAccessible: boolean
}

const FridgeRelationMetadata = React.memo(function PartnershipMetadata({
  creationModificationMetadata: {
    createdAt,
    createdBy,
    createdByName,
    createSource,
    createdFromApplication,
    createdFromApplicationType,
    createdFromApplicationCreated,
    modifySource,
    modifiedAt,
    modifiedByName
  },
  originApplicationAccessible
}: FridgeRelationMetadataProps) {
  const { i18n } = useTranslation()
  const formatDate = (date: HelsinkiDateTime | null) =>
    date ? date.format() : i18n.timeline.notAvailable
  const createInfo = (() => {
    if (createSource === 'USER') {
      return createdBy
        ? `${i18n.timeline.user} ${createdByName}`
        : i18n.timeline.notAvailable
    } else if (createSource === 'APPLICATION') {
      if (
        createdFromApplication &&
        createdFromApplicationType &&
        createdFromApplicationCreated
      ) {
        const applicationInfo = `${i18n.timeline.application}: ${
          i18n.common.types[createdFromApplicationType]
        }, ${createdFromApplicationCreated.format()}`
        if (originApplicationAccessible) {
          return (
            <Link to={`/applications/${createdFromApplication}`}>
              {applicationInfo}
            </Link>
          )
        } else {
          return applicationInfo
        }
      } else {
        return i18n.timeline.notAvailable
      }
    } else if (createSource === 'DVV') {
      return i18n.timeline.DVV
    } else {
      return i18n.timeline.unknownSource
    }
  })()
  const getModifyInfo = () => {
    if (modifySource === 'USER') {
      return modifiedByName
        ? `${i18n.timeline.user} ${modifiedByName}`
        : i18n.timeline.notAvailable
    } else if (modifySource === 'DVV') {
      return i18n.timeline.DVV
    } else {
      return i18n.timeline.unknownModification
    }
  }
  return (
    <div>
      <strong>{i18n.timeline.createdAtTitle}:</strong> {formatDate(createdAt)}
      {' - '}
      {createInfo}
      {modifiedAt && (
        <>
          <br />
          <strong>{i18n.timeline.modifiedAtTitle}:</strong>{' '}
          {formatDate(modifiedAt)} - {getModifyInfo()}
        </>
      )}
    </div>
  )
})
export const partnerRenderer: EventRenderer<TimelinePartnerDetailed> = {
  color: () => '#f4bcff',
  linkProvider: (elem) => `/employee/profile/${elem.partnerId}`,
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return `${i18n.timeline.partner} ${formatPersonName(elem, 'First Last')}`
  },
  Tooltip: ({ elem: partnerDetails }) => (
    <FixedSpaceColumn $spacing="xxs">
      <span>{partnerDetails.range.format()}</span>
      <PersonName person={partnerDetails} format="First Last" />
    </FixedSpaceColumn>
  ),
  Metadata: ({ elem: partnerDetails }) => (
    <FridgeRelationMetadata
      creationModificationMetadata={partnerDetails.creationModificationMetadata}
      originApplicationAccessible={partnerDetails.originApplicationAccessible}
    />
  ),
  NestedContent: ({ elem: partnerDetails, timelineRange, zoom }) => {
    const nestedRange = getNestedRange(partnerDetails.range, timelineRange)
    if (nestedRange === null)
      return (
        <FridgeRelationMetadata
          creationModificationMetadata={
            partnerDetails.creationModificationMetadata
          }
          originApplicationAccessible={
            partnerDetails.originApplicationAccessible
          }
        />
      )

    return (
      <TlNestedContainer>
        {/*Fee decisions grouped by statuses*/}
        <TimelineGroup
          data={partnerDetails.feeDecisions.filter((d) => d.status === 'SENT')}
          renderer={feeDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.feeDecisions.filter((d) =>
            ['WAITING_FOR_SENDING', 'WAITING_FOR_MANUAL_SENDING'].includes(
              d.status
            )
          )}
          renderer={feeDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.feeDecisions.filter((d) => d.status === 'DRAFT')}
          renderer={feeDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.feeDecisions.filter(
            (d) => d.status === 'ANNULLED'
          )}
          renderer={feeDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.feeDecisions.filter(
            (d) => d.status === 'IGNORED'
          )}
          renderer={feeDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        {/*Value decisions grouped by statuses*/}
        <TimelineGroup
          data={partnerDetails.valueDecisions.filter(
            (d) => d.status === 'SENT'
          )}
          renderer={valueDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.valueDecisions.filter((d) =>
            ['WAITING_FOR_SENDING', 'WAITING_FOR_MANUAL_SENDING'].includes(
              d.status
            )
          )}
          renderer={valueDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.valueDecisions.filter(
            (d) => d.status === 'DRAFT'
          )}
          renderer={valueDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
        <TimelineGroup
          data={partnerDetails.valueDecisions.filter(
            (d) => d.status === 'ANNULLED'
          )}
          renderer={valueDecisionRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        <TimelineGroup
          data={partnerDetails.incomes}
          renderer={incomeRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        <TimelineGroup
          data={partnerDetails.children}
          renderer={childRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
      </TlNestedContainer>
    )
  },
  eventType: 'partner'
}

export const childRenderer: EventRenderer<TimelineChildDetailed> = {
  color: () => '#ffffc1',
  linkProvider: (elem) => `/employee/child-information/${elem.childId}`,
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return `${i18n.timeline.child} ${formatPersonName(elem, 'First Last')}`
  },
  Tooltip: ({ elem }) => (
    <FixedSpaceColumn $spacing="xxs">
      <span>{elem.range.format()}</span>
      <PersonName person={elem} format="First Last" />
      <span>s. {elem.dateOfBirth.format()}</span>
    </FixedSpaceColumn>
  ),
  Metadata: ({ elem: childDetails }) => (
    <FridgeRelationMetadata
      creationModificationMetadata={childDetails.creationModificationMetadata}
      originApplicationAccessible={childDetails.originApplicationAccessible}
    />
  ),
  NestedContent: ({ elem, timelineRange, zoom }) => {
    const nestedRange = getNestedRange(elem.range, timelineRange)
    if (nestedRange === null) return null

    return (
      <TlNestedContainer>
        <TimelineGroup
          data={elem.placements}
          renderer={placementRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        <TimelineGroup
          data={elem.serviceNeeds}
          renderer={serviceNeedRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        <TimelineGroup
          data={elem.incomes}
          renderer={incomeRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />

        <Gap $size="xs" />

        <TimelineGroup
          data={elem.feeAlterations}
          renderer={feeAlterationRenderer}
          timelineRange={nestedRange}
          zoom={zoom}
        />
      </TlNestedContainer>
    )
  },
  eventType: 'child'
}

export const placementRenderer: EventRenderer<TimelinePlacement> = {
  color: () => '#ffb4b4',
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return `${i18n.placement.type[elem.type]} - ${elem.unit.name}`
  },
  Tooltip: ({ elem }) => {
    const { i18n } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>{i18n.placement.type[elem.type]}</span>
        <span>{elem.unit.name}</span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'placement'
}

export const serviceNeedRenderer: EventRenderer<TimelineServiceNeed> = {
  color: () => '#5fdaa3',
  Summary: ({ elem }) => {
    const { lang } = useTranslation()
    return lang === 'sv' ? elem.nameSv : elem.nameFi
  },
  Tooltip: ({ elem }) => {
    const { lang } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>{lang === 'sv' ? elem.nameSv : elem.nameFi}</span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'service-need'
}

const getNestedRange = (range: DateRange, parentRange: FiniteDateRange) => {
  const minDate = maxOf(range.start, parentRange.start)
  const maxDate = range.end
    ? minOf(range.end, parentRange.end)
    : parentRange.end
  if (maxDate.isBefore(minDate)) {
    console.warn('Issue calculating nested range', range, parentRange)
    return null
  }
  return new FiniteDateRange(minDate, maxDate)
}

export const feeAlterationRenderer: EventRenderer<TimelineFeeAlteration> = {
  color: () => '#bbde80',
  Summary: ({ elem }) => {
    const { i18n } = useTranslation()
    return i18n.feeAlteration[elem.type]
  },
  Tooltip: ({ elem }) => {
    const { i18n } = useTranslation()
    return (
      <FixedSpaceColumn $spacing="xxs">
        <span>{elem.range.format()}</span>
        <span>
          {i18n.feeAlteration[elem.type]} {elem.amount}{' '}
          {elem.absolute ? '€' : '%'}
        </span>
        <span>{elem.notes}</span>
      </FixedSpaceColumn>
    )
  },
  eventType: 'fee-alteration'
}
