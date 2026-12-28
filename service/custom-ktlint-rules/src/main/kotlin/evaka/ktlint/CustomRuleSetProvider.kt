// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.ktlint

import io.github.ktlint.core.cli.ruleset.core.api.RuleSetV2Provider
import io.github.ktlint.core.rule.engine.core.api.RuleSetId
import io.github.ktlint.core.rule.engine.core.api.RuleV2Provider

class CustomRuleSetProvider : RuleSetV2Provider(RuleSetId("evaka")) {
    override fun getRuleProviders(): Set<RuleV2Provider> =
        setOf(
            RuleV2Provider { NoJUnit4Imports() },
            RuleV2Provider { NoPrint() },
            RuleV2Provider { NoTripleEquals() },
        )
}
