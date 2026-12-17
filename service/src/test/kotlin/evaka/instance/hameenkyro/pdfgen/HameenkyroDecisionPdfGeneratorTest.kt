// SPDX-FileCopyrightText: 2026 Tampere region
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.instance.hameenkyro.pdfgen

import evaka.core.daycare.domain.ProviderType
import evaka.core.decision.DecisionType
import evaka.core.invoicing.domain.FeeDecisionType
import evaka.core.invoicing.domain.VoucherValueDecisionType
import evaka.core.pdfgen.AbstractDecisionPdfGeneratorTest
import evaka.core.pdfgen.DecisionScenario
import evaka.core.pdfgen.FeeDecisionScenario
import evaka.core.pdfgen.VoucherValueDecisionScenario
import evaka.core.setting.SettingType
import evaka.core.shared.template.ITemplateProvider
import evaka.instance.hameenkyro.template.config.HameenkyroTemplateProvider
import kotlin.test.assertContains

class HameenkyroDecisionPdfGeneratorTest : AbstractDecisionPdfGeneratorTest() {
    override val municipality = "hameenkyro"
    override val templateProvider: ITemplateProvider = HameenkyroTemplateProvider()
    override val settings = populatedSettings

    override fun reasoningVariants() = listOf(null, reasoning)

    override fun decisionScenarios() =
        listOf(
            DecisionScenario(
                "vaka",
                DecisionType.DAYCARE,
                serviceNeed = standardServiceNeed,
                checkText = { _, text ->
                    assertContains(
                        text,
                        "Päätöksentekijä ${manager.name} (allekirjoitettu koneellisesti)",
                    )
                },
            ),
            DecisionScenario(
                "esiopetus",
                DecisionType.PRESCHOOL,
                serviceNeed = standardServiceNeed,
            ),
            DecisionScenario(
                "vaka_liittyvä",
                DecisionType.PRESCHOOL_DAYCARE,
                serviceNeed = standardServiceNeed,
            ),
            DecisionScenario(
                "valmistava",
                DecisionType.PREPARATORY_EDUCATION,
                serviceNeed = standardServiceNeed,
            ),
            DecisionScenario(
                "vaka_siirto",
                DecisionType.DAYCARE,
                isTransferApplication = true,
                serviceNeed = standardServiceNeed,
            ),
            DecisionScenario(
                "vaka_palse",
                DecisionType.DAYCARE,
                providerType = ProviderType.PRIVATE_SERVICE_VOUCHER,
                serviceNeed = standardServiceNeed,
                checkText = { _, text ->
                    assertContains(
                        text,
                        "Päätöksentekijä ${settings[SettingType.DECISION_MAKER_NAME]} " +
                            "${settings[SettingType.DECISION_MAKER_TITLE]} " +
                            "(allekirjoitettu koneellisesti)",
                    )
                },
            ),
            DecisionScenario(
                "vaka_osa-aika",
                DecisionType.DAYCARE_PART_TIME,
                serviceNeed = standardServiceNeed,
            ),
            DecisionScenario(
                "vaka_liittyvä_kerho",
                DecisionType.PRESCHOOL_CLUB,
                serviceNeed = standardServiceNeed,
            ),
        )

    override fun feeDecisionScenarios() =
        listOf(
            FeeDecisionScenario("fee_normal"),
            FeeDecisionScenario("fee_relief_rejected", FeeDecisionType.RELIEF_REJECTED),
            FeeDecisionScenario("fee_relief_accepted", FeeDecisionType.RELIEF_ACCEPTED),
        ) + feeEdgeScenarios()

    override fun voucherValueDecisionScenarios() =
        listOf(
            VoucherValueDecisionScenario("voucher_value_normal"),
            VoucherValueDecisionScenario(
                "voucher_value_relief_rejected",
                VoucherValueDecisionType.RELIEF_REJECTED,
            ),
            VoucherValueDecisionScenario(
                "voucher_value_relief_accepted",
                VoucherValueDecisionType.RELIEF_ACCEPTED,
            ),
        ) + voucherEdgeScenarios()
}
