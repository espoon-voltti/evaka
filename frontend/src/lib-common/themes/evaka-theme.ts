// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import {
  faBabyCarriage,
  faEuroSign,
  faThermometer,
  faTreePalm
} from 'lib-icons'

const blueColors = {
  /** Dark variant */
  m1: '#00358a',
  /** Primary */
  m2: '#0047b6',
  /** Light variant */
  m3: '#4d7fcc',
  /** Lighter variant */
  m4: '#e5eef8'
}

export const colors = {
  main: {
    ...blueColors,
    m2Hover: blueColors.m1,
    m2Active: blueColors.m1,
    m2Focus: blueColors.m3
  },
  grayscale: {
    g100: '#0f0f0f',
    g70: '#536076',
    g35: '#a9b0bb',
    g15: '#dadde2',
    g4: '#f7f7f7',
    g0: '#ffffff'
  },
  status: {
    danger: '#ff4f57',
    warning: '#f06c00',
    warningBackground: '#ffeee0',
    success: '#70c673',
    info: blueColors.m2
  },
  accents: {
    a1greenDark: '#014b30',
    a2orangeDark: '#ad581a',
    a3emerald: '#148190',
    a4violet: '#8f41b9',
    a5orangeLight: '#ffc386',
    a6turquoise: '#7ff6fc',
    a7mint: '#bcfdce',
    a8lightBlue: '#c9d4dd',
    a9pink: '#fca5c7',
    a10powder: '#fde6db'
  }
}

const { main, grayscale, accents, status } = colors

export const absenceColors = {
  UNKNOWN_ABSENCE: accents.a6turquoise,
  OTHER_ABSENCE: grayscale.g100,
  SICKLEAVE: accents.a9pink,
  PLANNED_ABSENCE: status.success,
  PARENTLEAVE: '#f4d240',
  FORCE_MAJEURE: status.danger,
  FREE_ABSENCE: '#8cc1b3',
  TEMPORARY_RELOCATION: status.warning,
  NO_ABSENCE: accents.a8lightBlue,
  UNAUTHORIZED_ABSENCE: '#4676be'
}

export const additionalLegendItemColors = {
  CONTRACT_DAYS: '#3c6100'
}

export const absenceIcons = {
  UNKNOWN_ABSENCE: '?',
  OTHER_ABSENCE: faTreePalm,
  SICKLEAVE: faThermometer,
  PLANNED_ABSENCE: 'P',
  PARENTLEAVE: faBabyCarriage,
  FORCE_MAJEURE: faEuroSign,
  FREE_ABSENCE: faEuroSign,
  TEMPORARY_RELOCATION: '-',
  UNAUTHORIZED_ABSENCE: '-',
  NO_ABSENCE: '-'
}

export const additionalLegendItemIcons = {
  CONTRACT_DAYS: 'S'
}

export const attendanceColors = {
  ABSENT: grayscale.g35,
  DEPARTED: main.m3,
  PRESENT: status.success,
  COMING: accents.a5orangeLight
}

export const applicationBasisColors = {
  ADDITIONAL_INFO: main.m1,
  ASSISTANCE_NEED: accents.a6turquoise,
  CLUB_CARE: accents.a2orangeDark,
  CONTINUATION: accents.a5orangeLight,
  DAYCARE: status.warning,
  DUPLICATE_APPLICATION: accents.a3emerald,
  EXTENDED_CARE: main.m3,
  HAS_ATTACHMENTS: accents.a9pink,
  SIBLING_BASIS: status.success,
  URGENT: status.danger
}

export const careTypeColors = {
  'backup-care': accents.a5orangeLight,
  'connected-daycare': status.success,
  club: grayscale.g15,
  daycare: status.success,
  daycare5yo: accents.a1greenDark,
  preparatory: accents.a6turquoise,
  preschool: main.m1,
  'school-shift-care': '#585857',
  temporary: accents.a4violet
}
