// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import orderBy from 'lodash/orderBy'
import React, { useMemo, useState } from 'react'
import { useLocation } from 'wouter'

import { useBoolean } from 'lib-common/form/hooks'
import type {
  AbsenceApplicationId,
  ChildId
} from 'lib-common/generated/api-types/shared'
import { useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import { useScrollIntoView } from 'lib-common/utils/scrolling'
import { StaticChip } from 'lib-components/atoms/Chip'
import HorizontalLine from 'lib-components/atoms/HorizontalLine'
import { Button } from 'lib-components/atoms/buttons/Button'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import { H3, H4, Label, P } from 'lib-components/typography'
import { faExclamation } from 'lib-icons'
import { faPlus } from 'lib-icons'
import { faTrash } from 'lib-icons'

import { renderResult } from '../../../async-rendering'
import { useTranslation } from '../../../localization'
import ResponsiveWholePageCollapsible from '../../ResponsiveWholePageCollapsible'

import {
  deleteAbsenceApplicationMutation,
  getAbsenceApplicationsQuery
} from './queries'

interface Props {
  childId: ChildId
  linkedApplicationId: AbsenceApplicationId | null
}

export const AbsenceApplicationsSection = (
  props: Props & { startOpen: boolean }
) => {
  const i18n = useTranslation()
  const [open, { toggle: toggleOpen }] = useBoolean(props.startOpen)
  // Closing the section unmounts its contents, so the link must not apply when it opens again
  const [linkedApplicationId, setLinkedApplicationId] = useState(
    props.linkedApplicationId
  )
  const [, navigate] = useLocation()

  return (
    <ResponsiveWholePageCollapsible
      title={i18n.children.absenceApplication.title}
      open={open}
      toggleOpen={() => {
        toggleOpen()
        setLinkedApplicationId(null)
      }}
      scrollIntoView={props.startOpen && !props.linkedApplicationId}
      $opaque
      data-qa="collapsible-absence-applications"
    >
      <H3>{i18n.children.absenceApplication.header}</H3>
      <P>{i18n.children.absenceApplication.info}</P>
      <Button
        text={i18n.children.absenceApplication.new}
        onClick={() =>
          navigate(`/children/${props.childId}/absence-application`)
        }
        icon={faPlus}
        appearance="link"
        data-qa="create-absence-application"
      />
      <H4>{i18n.children.absenceApplication.list}</H4>
      <AbsenceApplicationList
        childId={props.childId}
        linkedApplicationId={linkedApplicationId}
      />
    </ResponsiveWholePageCollapsible>
  )
}

const AbsenceApplicationList = (props: Props) => {
  const i18n = useTranslation()
  const absenceApplicationsResult = useQueryResult(
    getAbsenceApplicationsQuery({ childId: props.childId })
  )
  const sortedAbsenceApplicationsResult = useMemo(
    () =>
      absenceApplicationsResult.map((applications) =>
        orderBy(applications, (application) => [application.data.createdAt], [
          'desc'
        ])
      ),
    [absenceApplicationsResult]
  )

  return (
    <div data-qa="absence-applications-table">
      {renderResult(sortedAbsenceApplicationsResult, (applications) => (
        <>
          {applications.map((application) => (
            <React.Fragment key={application.data.id}>
              <AbsenceApplicationRow
                scrollIntoView={
                  application.data.id === props.linkedApplicationId
                }
              >
                <FixedSpaceRow>
                  <div>
                    {application.data.startDate.format()} -{' '}
                    {application.data.endDate.format()}
                  </div>
                  <StaticChip $color={colors.main.m1}>
                    {
                      i18n.children.absenceApplication.status[
                        application.data.status
                      ]
                    }
                  </StaticChip>
                </FixedSpaceRow>
                <div>
                  <Label>{i18n.children.absenceApplication.description}</Label>
                  <div>{application.data.description}</div>
                </div>
                {application.data.rejectedReason !== null && (
                  <div>
                    <Label>
                      {i18n.children.absenceApplication.rejectedReason}
                    </Label>
                    <div>{application.data.rejectedReason}</div>
                  </div>
                )}
                {application.data.status === 'WAITING_DECISION' &&
                  application.actions.includes('DELETE') && (
                    <ConfirmedMutation
                      buttonStyle="INLINE"
                      buttonText={i18n.children.absenceApplication.cancel}
                      icon={faTrash}
                      confirmationTitle={
                        i18n.children.absenceApplication.cancelConfirmation
                      }
                      mutation={deleteAbsenceApplicationMutation}
                      onClick={() => ({ id: application.data.id })}
                      confirmLabel={i18n.common.yes}
                      cancelLabel={i18n.common.no}
                      modalIcon={faExclamation}
                      modalType="warning"
                      data-qa="delete-absence-application"
                      data-qa-modal="delete-absence-application-modal"
                    />
                  )}
              </AbsenceApplicationRow>
              <HorizontalLine $slim />
            </React.Fragment>
          ))}
        </>
      ))}
    </div>
  )
}

const AbsenceApplicationRow = ({
  scrollIntoView,
  children
}: {
  scrollIntoView: boolean
  children: React.ReactNode
}) => {
  const ref = useScrollIntoView<HTMLDivElement>(scrollIntoView)
  return (
    <FixedSpaceColumn ref={ref} data-qa="absence-application-row">
      {children}
    </FixedSpaceColumn>
  )
}
