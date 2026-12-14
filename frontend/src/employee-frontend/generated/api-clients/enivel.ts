// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// GENERATED FILE: no manual modifications

import type { JsonOf } from 'lib-common/json'
import { client } from '../../api/client'
import { uri } from 'lib-common/uri'


/**
* Generated from evaka.core.enivel.EnivelController.planEnivelPush
*/
export async function planEnivelPush(): Promise<void> {
  const { data: json } = await client.request<JsonOf<void>>({
    url: uri`/employee/enivel/push`.toString(),
    method: 'POST'
  })
  return json
}
