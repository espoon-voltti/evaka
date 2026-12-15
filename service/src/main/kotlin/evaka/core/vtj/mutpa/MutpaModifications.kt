// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

data class MutpaModificationsRequest(val viimeisinKirjausavain: Long, val hetulista: List<String>)

@JsonIgnoreProperties(ignoreUnknown = true)
data class MutpaModificationsResponse(
    val viimeisinKirjausavain: String,
    val muutokset: List<MutpaModification>,
    val ajanTasalla: Boolean,
)

data class MutpaModification(
    val muutospv: String?,
    val henkilotunnus: String,
    val tietoryhmat: List<Tietoryhma>,
)

data class MutpaBasicInfoRequest(val hetulista: List<String>, val tietoryhmat: List<String>)

data class MutpaBasicInfoResponse(val perustiedot: List<MutpaBasicInfo>, val ajanTasalla: Boolean?)

data class MutpaBasicInfo(val henkilotunnus: String, val tietoryhmat: List<Tietoryhma>)
