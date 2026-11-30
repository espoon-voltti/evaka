// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import classNames from 'classnames'
import React, { useContext, useEffect, useRef } from 'react'
import styled from 'styled-components'
import { Link } from 'wouter'

import { useBoolean } from 'lib-common/form/hooks'
import { colors } from 'lib-common/themes/evaka-theme'
import { useCloseOnOutsideEvent } from 'lib-common/utils/useCloseOnOutsideEvent'
import NavLink, { useIsRouteActive } from 'lib-components/atoms/NavLink'
import { desktopMin, desktopSmall } from 'lib-components/breakpoints'
import { PersonName } from 'lib-components/molecules/PersonNames'
import { fontWeights } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import {
  faLockAlt,
  farBars,
  farSignOut,
  farXmark,
  fasChevronDown,
  fasChevronUp,
  faSignIn
} from 'lib-icons'

import type { User } from '../auth/state'
import { AuthContext } from '../auth/state'
import { useTranslation } from '../localization'
import { getDuplicateChildInfo } from '../utils/duplicated-child-utils'

import AttentionIndicator from './AttentionIndicator'
import { hasSubMenuAttention } from './attention'
import { logoutUrl } from './const'
import {
  CircledChar,
  DropDown,
  DropDownButton,
  DropDownContainer,
  DropDownIcon,
  DropDownInfo,
  DropDownLink,
  DropDownLocalLink,
  LanguageMenu
} from './shared-components'
import {
  useChildrenWithOwnPage,
  useHasPersonalDetailsTasks,
  useUnreadChildNotifications,
  useDropdownMenuKeyboardNavigation,
  useMenubarKeyboardNavigation
} from './utils'

interface Props {
  unreadMessagesCount: number
  unreadDecisions: number
  hideLoginButton: boolean
}

export default React.memo(function DesktopNav({
  unreadMessagesCount,
  unreadDecisions,
  hideLoginButton
}: Props) {
  const t = useTranslation()
  const { user: userResult } = useContext(AuthContext)
  const user = userResult.getOrElse(undefined)
  const menubarRef = useRef<HTMLUListElement>(null)
  const handleMenubarKeyDown = useMenubarKeyboardNavigation(menubarRef)

  useEffect(() => {
    if (!menubarRef.current) return

    const menuItems = Array.from(
      menubarRef.current.querySelectorAll<HTMLElement>('[role="menuitem"]')
    ).filter((item) => {
      // Only get top-level menuitems, not items inside dropdown menus
      const parentMenu = item.closest('[role="menu"]')
      return !parentMenu
    })

    menuItems.forEach((item, index) => {
      item.tabIndex = index === 0 ? 0 : -1
    })
  }, [user])

  return (
    <Container data-qa="desktop-nav">
      <MenuBar
        ref={menubarRef}
        role="menubar"
        aria-label={t.header.nav.mainMenu}
        onKeyDown={handleMenubarKeyDown}
      >
        <MenuGroup>
          {user ? (
            <>
              {user.accessibleFeatures.reservations && (
                <MenuBarItem role="none">
                  <HeaderNavLink
                    to="/calendar"
                    data-qa="nav-calendar-desktop"
                    text={t.header.nav.calendar}
                  />
                </MenuBarItem>
              )}
              {user.accessibleFeatures.messages && (
                <MenuBarItem role="none">
                  <HeaderNavLink
                    to="/messages"
                    data-qa="nav-messages-desktop"
                    text={t.header.nav.messages}
                    notificationCount={unreadMessagesCount}
                  />
                </MenuBarItem>
              )}
              <MenuBarItem role="none">
                <ChildrenMenu />
              </MenuBarItem>
            </>
          ) : null}
        </MenuGroup>
        <MenuGroup>
          <MenuBarItem role="none">
            <LanguageMenu />
          </MenuBarItem>
          {user ? (
            <MenuBarItem role="none">
              <SubNavigationMenu
                user={user}
                unreadDecisions={unreadDecisions}
              />
            </MenuBarItem>
          ) : hideLoginButton ? null : (
            <MenuBarItem role="none">
              <Login to="/login" data-qa="login-btn">
                <Icon icon={faSignIn} />
                <Gap $size="xs" $horizontal />
                {t.header.login}
              </Login>
            </MenuBarItem>
          )}
        </MenuGroup>
      </MenuBar>
    </Container>
  )
})

const NavLinkText = React.memo(function NavLinkText({
  text
}: {
  text: string
}) {
  return (
    <div>
      <SpaceReservingText aria-hidden="true">{text}</SpaceReservingText>
      <div data-qa="nav-text">{text}</div>
    </div>
  )
})

const Container = styled.div`
  display: none;

  @media (min-width: ${desktopMin}) {
    margin-top: 16px;
    display: flex;
    flex-direction: row;
    justify-content: space-between;
  }
`

const MenuBar = styled.ul`
  display: flex;
  flex-direction: row;
  align-items: flex-start;
  justify-content: space-between;
  width: 100%;
  list-style: none;
  margin: 0;
  padding: 0;
  margin-left: ${defaultMargins.X3L};
`

const MenuGroup = styled.div`
  display: flex;
  flex-direction: row;
`

const MenuBarItem = styled.li`
  list-style: none;
`

const StyledNavLink = styled(NavLink)`
  color: inherit;
  text-decoration: none;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: ${defaultMargins.xs};
  font-family: Montserrat, sans-serif;
  font-weight: ${fontWeights.semibold};
  font-size: 1.125rem;
  line-height: 2rem;
  text-align: center;
  padding: ${defaultMargins.xs} ${defaultMargins.s};
  border-bottom: 4px solid transparent;

  @media screen and (min-width: ${desktopSmall}) {
    padding: ${defaultMargins.xs} ${defaultMargins.m};
  }

  &:hover {
    color: ${colors.main.m2Hover};

    .circled-char {
      border-color: ${colors.main.m2Hover};
    }
  }

  &.active {
    color: ${colors.main.m2};
    border-bottom-color: ${colors.main.m2};

    .circled-char {
      border-width: 2px;
      border-color: ${colors.main.m2};
      padding: 10px;
    }
  }
`

const SpaceReservingText = styled.span`
  font-weight: ${fontWeights.bold};
  display: block;
  height: 0;
  visibility: hidden;
`

const Login = styled(Link)`
  display: flex;
  flex-direction: row;
  justify-content: center;
  align-items: center;
  color: inherit;
  text-decoration: none;
  font-size: 1.125rem;
  font-weight: ${fontWeights.semibold};
  line-height: 2rem;
  padding: ${defaultMargins.xs} ${defaultMargins.m};
  border-bottom: 3px solid transparent;
`

const Icon = styled(FontAwesomeIcon)`
  font-size: 1.25rem;
`

const ChildrenMenu = React.memo(function ChildrenMenu() {
  const t = useTranslation()
  const active = useIsRouteActive('/children')
  const childrenWithOwnPage = useChildrenWithOwnPage()
  const { unreadChildNotifications, totalUnreadChildNotifications } =
    useUnreadChildNotifications()
  const [open, { toggle: toggleOpen, off: close }] = useBoolean(false)
  const containerRef = useCloseOnOutsideEvent(open, close)
  const buttonRef = useRef<HTMLButtonElement>(null)
  const handleDropdownKeyDown = useDropdownMenuKeyboardNavigation(
    containerRef,
    open,
    close
  )

  const firstAnchorRef = useRef<HTMLAnchorElement | null>(null)

  useEffect(() => {
    if (open && firstAnchorRef.current) {
      firstAnchorRef.current.focus()
    }
  }, [open])

  if (childrenWithOwnPage.length === 0) {
    return null
  }

  if (childrenWithOwnPage.length === 1) {
    const childId = childrenWithOwnPage[0].id
    return (
      <HeaderNavLink
        to={`/children/${childId}`}
        data-qa="nav-children-desktop"
        text={t.header.nav.children}
        notificationCount={totalUnreadChildNotifications}
      />
    )
  }

  const duplicateChildInfo = getDuplicateChildInfo(
    childrenWithOwnPage,
    t,
    'long'
  )

  return (
    <DropDownContainer ref={containerRef} onKeyDown={handleDropdownKeyDown}>
      <DropDownButton
        ref={buttonRef}
        className={classNames({ active })}
        onClick={toggleOpen}
        aria-label={`${t.header.nav.children}${
          totalUnreadChildNotifications && totalUnreadChildNotifications > 0
            ? `, ${totalUnreadChildNotifications} ${t.header.notifications}`
            : ''
        }`}
        aria-expanded={open}
        aria-haspopup="true"
        data-qa="nav-children-desktop"
        role="menuitem"
        tabIndex={-1}
      >
        {t.header.nav.children}
        {totalUnreadChildNotifications > 0 && (
          <CircledChar
            aria-label={`${totalUnreadChildNotifications} ${t.header.notifications}`}
            data-qa="nav-children-desktop-notification-count"
          >
            {totalUnreadChildNotifications}
          </CircledChar>
        )}
        <DropDownIcon
          icon={open ? fasChevronUp : fasChevronDown}
          data-qa="drop-down-icon"
        />
      </DropDownButton>
      {open ? (
        <DropDown
          $align="left"
          data-qa="select-child"
          role="menu"
          aria-label={t.header.nav.children}
        >
          {childrenWithOwnPage.map((child, index) => (
            <MenuBarItem key={child.id} role="none">
              <DropDownLink
                ref={index === 0 ? firstAnchorRef : null}
                to={`/children/${child.id}`}
                onClick={close}
                data-qa={`children-menu-${child.id}`}
                role="menuitem"
              >
                <PersonName person={child} format="FirstFirst Last" />
                {unreadChildNotifications[child.id] ? (
                  <CircledChar
                    aria-label={`${unreadChildNotifications[child.id]} ${
                      t.header.notifications
                    }`}
                    data-qa={`children-menu-${child.id}-notification-count`}
                  >
                    {unreadChildNotifications[child.id]}
                  </CircledChar>
                ) : null}
                {duplicateChildInfo[child.id] !== undefined && (
                  <DropDownInfo>{duplicateChildInfo[child.id]}</DropDownInfo>
                )}
              </DropDownLink>
            </MenuBarItem>
          ))}
        </DropDown>
      ) : null}
    </DropDownContainer>
  )
})

const SubNavigationMenu = React.memo(function SubNavigationMenu({
  user,
  unreadDecisions
}: {
  user: User
  unreadDecisions: number
}) {
  const t = useTranslation()
  const [open, { toggle: toggleOpen, off: close }] = useBoolean(false)
  const containerRef = useCloseOnOutsideEvent(open, close)
  const buttonRef = useRef<HTMLButtonElement>(null)
  const handleDropdownKeyDown = useDropdownMenuKeyboardNavigation(
    containerRef,
    open,
    close
  )

  const hasPersonalDetailsTasks = useHasPersonalDetailsTasks()
  const weakAuth = user.authLevel !== 'STRONG'
  const maybeLockElem = weakAuth && (
    <FontAwesomeIcon icon={faLockAlt} size="xs" />
  )

  const firstAnchorRef = useRef<HTMLAnchorElement | null>(null)
  useEffect(() => {
    if (open && firstAnchorRef.current) {
      firstAnchorRef.current.focus()
    }
  }, [open])

  return (
    <DropDownContainer ref={containerRef} onKeyDown={handleDropdownKeyDown}>
      <DropDownButton
        ref={buttonRef}
        onClick={toggleOpen}
        data-qa="sub-nav-menu-desktop"
        aria-expanded={open}
        aria-haspopup="true"
        role="menuitem"
      >
        {t.header.nav.subNavigationMenu}
        <AttentionIndicator
          toggled={hasSubMenuAttention({
            hasPersonalDetailsTasks,
            unreadDecisions
          })}
          position="bottom"
          data-qa="attention-indicator-sub-menu-desktop"
        >
          <DropDownIcon icon={open ? farXmark : farBars} />
        </AttentionIndicator>
      </DropDownButton>
      {open ? (
        <DropDown
          $align="right"
          data-qa="user-menu"
          role="menu"
          aria-label={t.header.nav.subNavigationMenu}
        >
          <MenuBarItem role="none">
            <DropDownLink
              ref={firstAnchorRef}
              data-qa="sub-nav-menu-applications"
              to="/applications"
              onClick={close}
              aria-label={
                t.header.nav.applications +
                (weakAuth ? ` (${t.header.requiresStrongAuth})` : '')
              }
              role="menuitem"
            >
              {t.header.nav.applications} {maybeLockElem}
            </DropDownLink>
          </MenuBarItem>
          <MenuBarItem role="none">
            <AttentionIndicator
              toggled={unreadDecisions > 0}
              position="top"
              closerToText
              data-qa="decisions-notification"
            >
              <DropDownLink
                data-qa="sub-nav-menu-decisions"
                to="/decisions"
                onClick={close}
                aria-label={
                  t.header.nav.decisions +
                  (weakAuth ? ` (${t.header.requiresStrongAuth})` : '') +
                  (unreadDecisions
                    ? ` ${unreadDecisions} ${t.header.notifications}`
                    : '')
                }
                role="menuitem"
              >
                {t.header.nav.decisions} {maybeLockElem}
                {unreadDecisions ? (
                  <CircledChar data-qa="sub-nav-menu-decisions-notification-count">
                    {unreadDecisions}
                  </CircledChar>
                ) : null}
              </DropDownLink>
            </AttentionIndicator>
          </MenuBarItem>
          <MenuBarItem role="none">
            <DropDownLink
              data-qa="sub-nav-menu-income"
              to="/income"
              matchRoutes={['/income', '/child-income']}
              onClick={close}
              aria-label={
                t.header.nav.income +
                (weakAuth ? ` (${t.header.requiresStrongAuth})` : '')
              }
              role="menuitem"
            >
              {t.header.nav.income} {maybeLockElem}
            </DropDownLink>
          </MenuBarItem>
          <Separator role="separator" />
          <MenuBarItem role="none">
            <AttentionIndicator
              toggled={hasPersonalDetailsTasks}
              position="top"
              closerToText
              data-qa="personal-details-notification"
            >
              <DropDownLink
                data-qa="sub-nav-menu-personal-details"
                to="/personal-details"
                onClick={close}
                aria-label={
                  t.header.nav.personalDetails +
                  (hasPersonalDetailsTasks ? ` (${t.header.attention})` : '')
                }
                role="menuitem"
              >
                {t.header.nav.personalDetails}
              </DropDownLink>
            </AttentionIndicator>
          </MenuBarItem>
          <MenuBarItem role="none">
            <DropDownLocalLink
              data-qa="sub-nav-menu-logout"
              href={logoutUrl}
              role="menuitem"
            >
              {t.header.logout}
              <FontAwesomeIcon icon={farSignOut} />
            </DropDownLocalLink>
          </MenuBarItem>
        </DropDown>
      ) : null}
    </DropDownContainer>
  )
})

const Separator = styled(MenuBarItem)`
  border-top: 1px solid ${colors.grayscale.g15};
  margin: ${defaultMargins.s} -${defaultMargins.m};
  width: calc(100% + ${defaultMargins.m} + ${defaultMargins.m});
`

const HeaderNavLink = React.memo(function HeaderNavLink({
  notificationCount,
  text,
  lockElem,
  icon,
  ...props
}: {
  to: string
  notificationCount?: number
  text: string
  lockElem?: React.ReactNode
  onClick?: (e: React.MouseEvent<HTMLAnchorElement>) => void
  icon?: IconDefinition
  'data-qa': string
}) {
  const t = useTranslation()

  return (
    <StyledNavLink
      {...props}
      aria-label={`${text}${
        lockElem ? `, ${t.header.requiresStrongAuth}` : ''
      }${
        notificationCount && notificationCount > 0
          ? `, ${notificationCount} ${t.header.notifications}`
          : ''
      }`}
      role="menuitem"
    >
      <NavLinkText text={text} />
      {lockElem}
      {!!notificationCount && (
        <CircledChar
          aria-label={`${notificationCount} ${t.header.notifications}`}
          data-qa={`${props['data-qa']}-notification-count`}
        >
          {notificationCount}
        </CircledChar>
      )}
      {icon && <DropDownIcon icon={icon} data-qa="icon" />}
    </StyledNavLink>
  )
})
