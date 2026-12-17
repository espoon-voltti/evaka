// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import isEqual from 'lodash/isEqual'
import React, { useContext, useMemo, useState } from 'react'
import styled from 'styled-components'
import { useLocation } from 'wouter'

import { combine } from 'lib-common/api'
import type { DecisionDraftGroup } from 'lib-common/generated/api-types/application'
import type {
  DecisionDraft,
  DecisionDraftUpdate,
  DecisionType,
  DecisionUnit
} from 'lib-common/generated/api-types/decision'
import type {
  ApplicationId,
  DaycareId,
  OfficialLanguage
} from 'lib-common/generated/api-types/shared'
import { formatPersonName } from 'lib-common/names'
import { useQueryResult } from 'lib-common/query'
import { useIdRouteParam } from 'lib-common/useRouteParams'
import Title from 'lib-components/atoms/Title'
import UnorderedList from 'lib-components/atoms/UnorderedList'
import { Button } from 'lib-components/atoms/buttons/Button'
import { MutateButton } from 'lib-components/atoms/buttons/MutateButton'
import { Container, ContentArea } from 'lib-components/layout/Container'
import { FixedSpaceColumn } from 'lib-components/layout/flex-helpers'
import { AlertBox, InfoBox } from 'lib-components/molecules/MessageBoxes'
import InfoModal from 'lib-components/molecules/modals/InfoModal'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { faEnvelope, faQuestion } from 'lib-icons'

import { useTranslation } from '../../state/i18n'
import { UserContext } from '../../state/user'
import { useTitle } from '../../utils/useTitle'
import { useWarnOnUnsavedChanges } from '../../utils/useWarnOnUnsavedChanges'
import { renderResult } from '../async-rendering'
import StickyActionBar from '../common/StickyActionBar'

import ApplicationHeaderCard from './ApplicationHeaderCard'
import DecisionCard from './DecisionCard'
import {
  decisionDraftsQuery,
  decisionUnitsQuery,
  updateDecisionDraftsMutation
} from './queries'

const decisionTypesRequiringDaycareDecisionName = new Set<DecisionType>([
  'DAYCARE',
  'DAYCARE_PART_TIME'
])

const decisionTypesRequiringPreschoolDecisionName = new Set<DecisionType>([
  'PRESCHOOL',
  'PREPARATORY_EDUCATION',
  'PRESCHOOL_DAYCARE',
  'PRESCHOOL_CLUB'
])

const SectionHeading = styled.div`
  margin-bottom: ${defaultMargins.xs};
  display: flex;
  flex-direction: column;
  gap: ${defaultMargins.xxs};
`

const DecisionCardWrapper = styled.div`
  display: flex;
  flex-direction: row;
  margin-top: ${defaultMargins.m};
  gap: ${defaultMargins.m};

  & > * {
    flex: 1;
  }
`

function redirectToMainPage(navigate: (location: string) => void) {
  navigate('/applications')
}

type DecisionUnitField =
  | 'unit'
  | 'daycareDecisionName'
  | 'preschoolDecisionName'
  | 'manager'
  | 'streetAddress'
  | 'postalCode'
  | 'postOffice'
  | 'decisionHandler'
  | 'decisionHandlerAddress'

function getMissingUnitFields(
  decision: DecisionDraft,
  units: DecisionUnit[],
  isClubDecision: boolean
): DecisionUnitField[] {
  const u = units.find((o) => o.id === decision.unitId)
  if (!u) return ['unit']

  const requiresDaycareDecisionName =
    decisionTypesRequiringDaycareDecisionName.has(decision.type)
  const requiresPreschoolDecisionName =
    decisionTypesRequiringPreschoolDecisionName.has(decision.type)

  const missing: DecisionUnitField[] = []
  if (requiresDaycareDecisionName && !u.daycareDecisionName)
    missing.push('daycareDecisionName')
  if (requiresPreschoolDecisionName && !u.preschoolDecisionName)
    missing.push('preschoolDecisionName')
  if (!u.manager) missing.push('manager')
  if (!u.streetAddress) missing.push('streetAddress')
  if (!u.postalCode) missing.push('postalCode')
  if (!u.postOffice) missing.push('postOffice')
  if (!isClubDecision) {
    if (!u.decisionHandler) missing.push('decisionHandler')
    if (!u.decisionHandlerAddress) missing.push('decisionHandlerAddress')
  }
  return missing
}

export default React.memo(function DecisionDraftRedesign() {
  const applicationId = useIdRouteParam<ApplicationId>('id')
  const draftGroupResult = useQueryResult(
    decisionDraftsQuery({ applicationId }),
    {
      refetchOnWindowFocus: false,
      refetchOnReconnect: false
    }
  )
  const unitsResult = useQueryResult(decisionUnitsQuery(), {
    refetchOnWindowFocus: false,
    refetchOnReconnect: false
  })

  return renderResult(
    combine(draftGroupResult, unitsResult),
    ([draftGroup, units], isReloading) =>
      isReloading ? null : (
        <DecisionDraftRedesignInner
          applicationId={applicationId}
          decisionDraftGroup={draftGroup}
          units={units}
        />
      )
  )
})

const DecisionDraftRedesignInner = React.memo(
  function DecisionDraftRedesignInner({
    applicationId,
    decisionDraftGroup,
    units
  }: {
    applicationId: ApplicationId
    decisionDraftGroup: DecisionDraftGroup
    units: DecisionUnit[]
  }) {
    const { i18n } = useTranslation()
    const { featureConfig } = useContext(UserContext)
    const svEnabled =
      featureConfig?.placementDecisionSwedishLanguageEnabled ?? false
    const [, navigate] = useLocation()

    const {
      child,
      primaryDecision: initialPrimaryDecision,
      connectedDecision: initialConnectedDecision,
      guardian,
      otherGuardian,
      placementUnit
    } = decisionDraftGroup

    const [primaryDecision, setPrimaryDecision] = useState<DecisionDraft>(
      initialPrimaryDecision
    )
    const [connectedDecision, setConnectedDecision] =
      useState<DecisionDraft | null>(initialConnectedDecision)
    const [pendingUnitChange, setPendingUnitChange] =
      useState<DaycareId | null>(null)
    const [saving, setSaving] = useState(false)

    useTitle(
      `${formatPersonName(child, 'Last First')} | ${i18n.titles.decision}`
    )

    const updateState = (
      type: 'primary' | 'connected' | 'both',
      values: Partial<DecisionDraft>
    ) => {
      if (type === 'primary' || type === 'both') {
        setPrimaryDecision((prev) => ({ ...prev, ...values }))
      }
      if (type === 'connected' || type === 'both') {
        setConnectedDecision((prev) => (prev ? { ...prev, ...values } : null))
      }
    }

    const decisionLanguage = (unitId: DaycareId): OfficialLanguage =>
      units.find((u) => u.id === unitId)?.language === 'sv' ? 'SV' : 'FI'
    const misconfigured = (unitId: DaycareId) =>
      decisionLanguage(unitId) === 'SV' && !svEnabled

    const toDraftUpdate = (d: DecisionDraft): DecisionDraftUpdate => ({
      id: d.id,
      unitId: d.unitId,
      startDate: d.startDate,
      endDate: d.endDate,
      planned: d.planned,
      individualReasoningIds:
        misconfigured(d.unitId) ||
        (featureConfig?.decisionsWithoutReasonings.includes(d.type) ?? false)
          ? []
          : d.individualReasoningIds
    })

    const applyUnit = (unitId: DaycareId) => {
      const language = decisionLanguage(unitId)
      // Individual reasonings exist separately per language, so the ones picked
      // for the old language cannot be carried over to the new unit.
      const withUnit = (decision: DecisionDraft): DecisionDraft =>
        decisionLanguage(decision.unitId) === language
          ? { ...decision, unitId }
          : { ...decision, unitId, individualReasoningIds: [] }
      setPrimaryDecision(withUnit)
      setConnectedDecision((prev) => (prev ? withUnit(prev) : null))
    }

    const selectUnit = (unitId: DaycareId) => {
      const clearsReasonings = [
        primaryDecision,
        ...(connectedDecision ? [connectedDecision] : [])
      ].some(
        (decision) =>
          decision.individualReasoningIds.length > 0 &&
          decisionLanguage(decision.unitId) !== decisionLanguage(unitId)
      )
      if (clearsReasonings) {
        setPendingUnitChange(unitId)
      } else {
        applyUnit(unitId)
      }
    }

    const isClubDecision = primaryDecision.type === 'CLUB'
    const incompleteUnit = useMemo(() => {
      const decisions = [
        primaryDecision,
        ...(connectedDecision ? [connectedDecision] : [])
      ]
      const fields = new Set<DecisionUnitField>()
      for (const decision of decisions) {
        getMissingUnitFields(decision, units, isClubDecision).forEach((field) =>
          fields.add(field)
        )
      }
      if (fields.size === 0) return null
      const unit = units.find((u) => u.id === primaryDecision.unitId)
      return { unitName: unit?.name ?? null, fields: [...fields] }
    }, [primaryDecision, connectedDecision, units, isClubDecision])
    const dataIncomplete = incompleteUnit !== null

    const hasUnsavedChanges =
      !isEqual(primaryDecision, initialPrimaryDecision) ||
      !isEqual(connectedDecision, initialConnectedDecision)
    useWarnOnUnsavedChanges(
      hasUnsavedChanges && !saving,
      i18n.decisionDraft.unsavedChangesWarning
    )

    const noDecisionsPlanned =
      !primaryDecision.planned && !connectedDecision?.planned
    // A lone decision is always sent, so it needs no checkbox — unless it arrived
    // unplanned, which would otherwise leave nothing that can be planned.
    const showPrimaryPlannedCheckbox =
      connectedDecision !== null || !primaryDecision.planned
    const childName = formatPersonName(child, 'First Last')

    return (
      <>
        <Container>
          <ContentArea $opaque>
            <Title size={1}>
              {connectedDecision !== null
                ? i18n.decisionDraft.titlePlural
                : i18n.decisionDraft.titleSingle}
            </Title>
            <Gap $size="xs" />
            <ApplicationHeaderCard
              child={child}
              guardian={guardian}
              otherGuardian={otherGuardian}
              placementUnitName={placementUnit.name}
              units={units}
              selectedUnitId={primaryDecision.unitId}
              onSelectUnit={selectUnit}
            />

            {!(guardian.ssn && child.ssn) && (
              <InfoBox
                title={i18n.decisionDraft.ssnInfo1}
                message={i18n.decisionDraft.ssnInfo2}
                icon={faEnvelope}
              />
            )}
            {!guardian.isVtjGuardian && (
              <AlertBox
                title={i18n.decisionDraft.notGuardianInfo1}
                message={i18n.decisionDraft.notGuardianInfo2}
              />
            )}

            <SectionHeading>
              <Title size={2}>
                {connectedDecision !== null
                  ? i18n.decisionDraft.decisionsHeading
                  : i18n.decisionDraft.decisionsHeadingSingle}
              </Title>
              {connectedDecision !== null && (
                <span>{i18n.decisionDraft.decisionsSubtitle}</span>
              )}
            </SectionHeading>

            <DecisionCardWrapper>
              <DecisionCard
                applicationId={applicationId}
                decision={primaryDecision}
                draftUpdate={toDraftUpdate(primaryDecision)}
                primaryDecisionType={primaryDecision.type}
                showPlannedCheckbox={showPrimaryPlannedCheckbox}
                childName={childName}
                language={decisionLanguage(primaryDecision.unitId)}
                unitLanguageUnsupported={misconfigured(primaryDecision.unitId)}
                onPlannedChange={(planned) =>
                  updateState('primary', { planned })
                }
                onReasoningIdsChange={(ids) =>
                  updateState('primary', {
                    individualReasoningIds: Array.from(ids)
                  })
                }
              />
              {connectedDecision && (
                <DecisionCard
                  applicationId={applicationId}
                  decision={connectedDecision}
                  draftUpdate={toDraftUpdate(connectedDecision)}
                  primaryDecisionType={primaryDecision.type}
                  showPlannedCheckbox={true}
                  childName={childName}
                  language={decisionLanguage(connectedDecision.unitId)}
                  unitLanguageUnsupported={misconfigured(
                    connectedDecision.unitId
                  )}
                  onPlannedChange={(planned) =>
                    updateState('connected', { planned })
                  }
                  onReasoningIdsChange={(ids) =>
                    updateState('connected', {
                      individualReasoningIds: Array.from(ids)
                    })
                  }
                />
              )}
            </DecisionCardWrapper>

            {incompleteUnit !== null && (
              <AlertBox
                wide
                title={i18n.decisionDraft.unitInfo1}
                message={
                  <FixedSpaceColumn $spacing="s">
                    <div>
                      <strong>
                        {incompleteUnit.unitName ??
                          i18n.decisionDraft.unitFieldsMissingUnitName}
                      </strong>
                      <Gap $size="xs" />
                      <UnorderedList $spacing="xxs">
                        {incompleteUnit.fields.map((field) => (
                          <li key={field}>
                            {i18n.decisionDraft.unitFields[field]}
                          </li>
                        ))}
                      </UnorderedList>
                    </div>
                    <div>{i18n.decisionDraft.unitInfo2}</div>
                  </FixedSpaceColumn>
                }
              />
            )}
          </ContentArea>
        </Container>
        {pendingUnitChange !== null && (
          <InfoModal
            type="warning"
            icon={faQuestion}
            data-qa="reasonings-cleared-modal"
            title={i18n.decisionDraft.reasonings.unitLanguageChangeModal.title}
            text={i18n.decisionDraft.reasonings.unitLanguageChangeModal.text}
            resolve={{
              action: () => {
                applyUnit(pendingUnitChange)
                setPendingUnitChange(null)
              },
              label:
                i18n.decisionDraft.reasonings.unitLanguageChangeModal.resolve
            }}
            reject={{
              action: () => setPendingUnitChange(null),
              label:
                i18n.decisionDraft.reasonings.unitLanguageChangeModal.reject
            }}
          />
        )}
        <StickyActionBar align="right">
          {hasUnsavedChanges && (
            <>
              <AlertBox
                thin
                noMargin
                message={i18n.decisionDraft.unsavedChanges}
                data-qa="unsaved-changes-warning"
              />
              <Gap $size="s" $horizontal />
            </>
          )}
          <Button
            onClick={() => redirectToMainPage(navigate)}
            text={i18n.common.cancel}
            data-qa="cancel-decisions-button"
          />
          <Gap $size="s" $horizontal />
          <MutateButton
            primary
            data-qa="save-decisions-button"
            disabled={dataIncomplete || noDecisionsPlanned}
            mutation={updateDecisionDraftsMutation}
            onClick={() => {
              setSaving(true)
              return {
                applicationId,
                body: [
                  primaryDecision,
                  ...(connectedDecision ? [connectedDecision] : [])
                ].map(toDraftUpdate)
              }
            }}
            onSuccess={() => redirectToMainPage(navigate)}
            onFailure={() => setSaving(false)}
            text={i18n.common.save}
          />
        </StickyActionBar>
      </>
    )
  }
)
