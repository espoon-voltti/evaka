// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback, useContext, useEffect } from 'react'
import styled from 'styled-components'
import { useLocation, useSearchParams } from 'wouter'

import type DateRange from 'lib-common/date-range'
import { useBoolean, useForm } from 'lib-common/form/hooks'
import type { ChildDocumentCitizenDetails } from 'lib-common/generated/api-types/document'
import type { ChildDocumentId } from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { useMutation, useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import { useIdRouteParam } from 'lib-common/useRouteParams'
import { NotificationsContext } from 'lib-components/Notifications'
import { Button } from 'lib-components/atoms/buttons/Button'
import ReturnButton from 'lib-components/atoms/buttons/ReturnButton'
import {
  desktopMinPx,
  tabletMin,
  tabletMinPx,
  zoomedMobileMax
} from 'lib-components/breakpoints'
import { ChildDocumentStateChip } from 'lib-components/document-templates/ChildDocumentStateChip'
import DocumentView from 'lib-components/document-templates/DocumentView'
import {
  documentForm,
  getDocumentCategory,
  getDocumentFormInitialState
} from 'lib-components/document-templates/documents'
import Content, {
  Container,
  ContentArea
} from 'lib-components/layout/Container'
import {
  AlignRight,
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import { ConfirmedMutation } from 'lib-components/molecules/ConfirmedMutation'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { PersonName } from 'lib-components/molecules/PersonNames'
import { H1, H2, Label } from 'lib-components/typography'
import { useOpenFile } from 'lib-components/utils/openFile'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { faArrowDownToLine, faCheck, faPaperclip, faPrint } from 'lib-icons'

import Footer from '../Footer'
import { renderResult } from '../async-rendering'
import {
  downloadChildDocument,
  downloadChildDocumentAttachment
} from '../generated/api-clients/document'
import { useTranslation } from '../localization'
import useTitle from '../useTitle'

import {
  childDocumentDetailsQuery,
  childDocumentReadMutation,
  updateChildDocumentMutation
} from './queries'

const TopButtonRow = styled(FixedSpaceRow)`
  @media (max-width: 1215px) {
    margin-right: ${defaultMargins.s};
  }

  @media (max-width: ${zoomedMobileMax}) {
    width: max-content;
    gap: ${defaultMargins.m};
  }

  @media print {
    display: none;
  }
`

const StickyContainer = styled(Container)`
  position: sticky;
  bottom: 0;
  background-color: ${colors.grayscale.g0};
  box-shadow: 0 -2px 4px 0 rgba(0, 0, 0, 0.15);
  padding: ${defaultMargins.s} 0;

  @media (max-width: ${desktopMinPx - 1}px) {
    box-shadow: none;
    position: static;
  }

  > * {
    margin-right: ${defaultMargins.m};

    @media (min-width: ${tabletMin}) {
      margin: ${defaultMargins.s} ${defaultMargins.m} ${defaultMargins.s} 0;
    }

    @media (min-width: 1216px) {
      margin-left: ${defaultMargins.m};
    }
  }
`

const ResponsiveWrapper = styled(FixedSpaceRow)`
  @media (max-width: ${tabletMin}) {
    flex-direction: column;
    align-items: flex-start;
    gap: ${defaultMargins.s};
  }
`

const StatusColumn = styled(FixedSpaceColumn)`
  @media (min-width: ${tabletMinPx + 1}px) {
    align-items: flex-end;
  }
`

export default React.memo(function ChildDocumentPage() {
  const id = useIdRouteParam<ChildDocumentId>('id')

  const childDocument = useQueryResult(
    childDocumentDetailsQuery({ documentId: id })
  )
  const i18n = useTranslation()
  const openFile = useOpenFile()
  const [, navigate] = useLocation()
  const [searchParams] = useSearchParams()
  const parentPath =
    searchParams.get('returnTo') === 'calendar'
      ? '/calendar'
      : childDocument.map((d) => `/children/${d.child.id}`).getOrElse('/')
  const returnToParent = useCallback(
    () => navigate(parentPath),
    [navigate, parentPath]
  )

  return (
    <>
      <Content>
        <Gap $size="s" />
        <TopButtonRow $justifyContent="space-between">
          <ReturnButton
            label={i18n.common.return}
            onClick={returnToParent}
            data-qa="top-return-button"
          />
          <FixedSpaceRow>
            <Button
              appearance="inline"
              onClick={() => window.print()}
              icon={faPrint}
              text={i18n.common.print}
            />
            {childDocument.map((d) => d.downloadable).getOrElse(false) && (
              <Button
                appearance="inline"
                icon={faArrowDownToLine}
                text={i18n.common.download}
                onClick={() =>
                  openFile(
                    downloadChildDocument({ documentId: id }).url.toString()
                  )
                }
              />
            )}
          </FixedSpaceRow>
        </TopButtonRow>
        <Gap $size="s" />

        {renderResult(childDocument, (document) => (
          <ChildDocumentView document={document} onReturn={returnToParent} />
        ))}

        <Gap $size="s" />
      </Content>
      <Footer />
    </>
  )
})

const isTemplateValidityEnded = (validity: DateRange) =>
  validity.end !== null && validity.end.isBefore(LocalDate.todayInHelsinkiTz())

const ChildDocumentView = React.memo(function ChildDocumentView({
  document,
  onReturn
}: {
  document: ChildDocumentCitizenDetails
  onReturn: () => void
}) {
  const i18n = useTranslation()
  useTitle(i18n, document.template.name)
  const openFile = useOpenFile()

  const { mutateAsync: markRead } = useMutation(childDocumentReadMutation)
  useEffect(() => {
    void markRead({ documentId: document.id })
  }, [markRead, document.id])

  const bind = useForm(
    documentForm,
    () =>
      getDocumentFormInitialState(document.template.content, document.content),
    i18n.validationErrors
  )

  const [searchParams] = useSearchParams()

  const templateValidityEnded = isTemplateValidityEnded(
    document.template.validity
  )
  const fillable = document.status === 'CITIZEN_DRAFT' && !templateValidityEnded

  const initialReadOnly = !fillable || searchParams.get('readOnly') !== 'false'
  const [readOnly, { on: readOnlyOn, off: readOnlyOff }] =
    useBoolean(initialReadOnly)

  const { addNotification } = useContext(NotificationsContext)
  const [, navigate] = useLocation()
  const onSuccess = useCallback(() => {
    const returnTo = searchParams.get('returnTo')
    if (returnTo === 'calendar') {
      navigate('/calendar')
      addNotification({
        icon: faCheck,
        iconColor: colors.status.success,
        children: i18n.children.childDocuments.success,
        dataQa: `toast-child-document-${document.id}-success`
      })
    }
  }, [
    addNotification,
    document.id,
    i18n.children.childDocuments.success,
    navigate,
    searchParams
  ])

  return (
    <>
      <Container>
        <ContentArea $opaque>
          <ResponsiveWrapper $justifyContent="space-between">
            <FixedSpaceColumn>
              <H1 $noMargin>{document.template.name}</H1>
              <H2 $noMargin>
                <PersonName person={document.child} format="First Last" />
                {document.child.dateOfBirth
                  ? ` (${document.child.dateOfBirth.format()})`
                  : ''}
              </H2>
            </FixedSpaceColumn>
            <StatusColumn $spacing="xs">
              {document.decision && (
                <>
                  <div>
                    {i18n.children.childDocuments.decisionNumber}{' '}
                    {document.decision.decisionNumber}
                  </div>
                  <Gap $size="xs" />
                </>
              )}
              <ChildDocumentStateChip
                status={document.decision?.status ?? document.status}
              />
              {document.template.confidential && (
                <Label>{i18n.children.childDocuments.confidential}</Label>
              )}
              <span>{document.template.legalBasis}</span>
            </StatusColumn>
          </ResponsiveWrapper>
          <Gap />
          <DocumentView
            bind={bind}
            readOnly={readOnly}
            templateLanguage={document.template.language}
          />
          {getDocumentCategory(document.template.type) === 'external' &&
            document.status === 'COMPLETED' && (
              <InfoBox message={i18n.children.childDocuments.sentInfo} />
            )}
          {document.status === 'CITIZEN_DRAFT' && templateValidityEnded && (
            <InfoBox
              message={i18n.children.childDocuments.templateValidityEnded}
              data-qa="template-validity-ended-info"
            />
          )}
        </ContentArea>
        {document.attachments.length > 0 && (
          <>
            <Gap $size="s" />
            <ContentArea $opaque data-qa="document-attachments">
              <H2 $noMargin>{i18n.children.childDocuments.attachments}</H2>
              <Gap $size="s" />
              <FixedSpaceColumn $spacing="xs">
                {document.attachments.map((attachment) => (
                  <FixedSpaceRow
                    key={attachment.versionId}
                    $alignItems="center"
                    $spacing="xs"
                    data-qa="document-attachment"
                  >
                    <Button
                      appearance="inline"
                      icon={faPaperclip}
                      text={attachment.templateName}
                      onClick={() =>
                        openFile(
                          downloadChildDocumentAttachment({
                            documentId: document.id,
                            versionId: attachment.versionId
                          }).url.toString()
                        )
                      }
                      data-qa="attachment-link"
                    />
                    <span>
                      (
                      {i18n.children.childDocuments.attachmentPublished(
                        attachment.publishedAt.toLocalDate().format()
                      )}
                      )
                    </span>
                  </FixedSpaceRow>
                ))}
              </FixedSpaceColumn>
            </ContentArea>
          </>
        )}
      </Container>
      <Gap $size="m" />
      <StickyContainer>
        <FixedSpaceRow
          $justifyContent="space-between"
          $alignItems="center"
          $gap={defaultMargins.m}
        >
          <ReturnButton
            label={i18n.common.return}
            data-qa="return-button"
            onClick={onReturn}
          />
          {fillable && (
            <>
              {readOnly && (
                <Button
                  text={i18n.common.edit}
                  onClick={readOnlyOff}
                  data-qa="edit-button"
                />
              )}
              <AlignRight>
                {readOnly ? (
                  <ConfirmedMutation
                    mutation={updateChildDocumentMutation}
                    onClick={() => ({
                      documentId: document.id,
                      body: {
                        status: 'COMPLETED' as const,
                        content: bind.value()
                      }
                    })}
                    confirmationTitle={
                      i18n.children.childDocuments.sendingConfirmationTitle
                    }
                    confirmationText={
                      i18n.children.childDocuments.sendingConfirmationText
                    }
                    onSuccess={onSuccess}
                    onFailure={() =>
                      isTemplateValidityEnded(document.template.validity)
                        ? i18n.children.childDocuments.templateValidityEnded
                        : ''
                    }
                    buttonText={i18n.children.childDocuments.send}
                    primary
                    disabled={!bind.isValid()}
                    data-qa="send-button"
                  />
                ) : (
                  <Button
                    text={i18n.children.childDocuments.preview}
                    onClick={readOnlyOn}
                    primary
                    data-qa="preview-button"
                  />
                )}
              </AlignRight>
            </>
          )}
        </FixedSpaceRow>
      </StickyContainer>
    </>
  )
})
