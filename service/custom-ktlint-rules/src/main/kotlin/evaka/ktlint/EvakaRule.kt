// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.ktlint

import io.github.ktlint.core.rule.engine.core.api.RuleId
import io.github.ktlint.core.rule.engine.core.api.RuleV2

private val about =
    RuleV2.About(
        maintainer = "eVaka core team",
        repositoryUrl = "https://github.com/espoon-voltti/evaka",
    )

open class EvakaRule(name: String) : RuleV2(RuleId("evaka:$name"), about)
