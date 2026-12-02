<!--
SPDX-FileCopyrightText: 2017-2026 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# Finance Decisions

eVaka generates fee decisions (maksupäätös, one per family) and voucher value decisions (arvopäätös, one per child in a service voucher unit) as drafts from family, income, placement and price data. Finance staff approve the drafts, and the monthly invoices are built from the approved fee decisions. The functional rules and the calculation steps are in the wiki pages [Talouspäätökset](https://github.com/espoon-voltti/evaka/wiki/Talousp%C3%A4%C3%A4t%C3%B6kset) and [Laskutus](https://github.com/espoon-voltti/evaka/wiki/Laskutus). This document covers how the code carries them out across files, and why.

## How Generation Works

A *run* regenerates the drafts of one head of family (fee decisions) or one child (voucher value decisions). An *effective* decision is one in a status of `FeeDecisionStatus.effective` or `VoucherValueDecisionStatus.effective`: approved, whether sent yet or not.

### What Starts a Run

Code that changes a decision input plans `AsyncJob.GenerateFinanceDecisions` for the adult or the child whose data changed. `FeeDecisionGenerationJobProcessor` hands the job to `FinanceDecisionGenerator`, which does all its runs in one transaction. The job carries a date range, but nothing reads it: every run regenerates the whole timeline from the min date.

Fee thresholds, voucher values and unit settings plan no job, so their changes reach the drafts only through the nightly `ScheduledJob.GenerateFinanceDecisions`. It inserts one adult job for every head of a child and every head of family on any decision, and each of those jobs skips propagation.

### How a Change Spreads

The fee decision generator sees the family from the target adult only. In a period where the partner is chosen as head of family, the target adult's draft has no children. So every adult whose decision may change needs a run of their own. The wiki lists who counts as affected. In code (`getAllPossiblyAffectedAdultsByAdult`, `getAllPossiblyAffectedAdultsByChild`), the people on decisions come from every decision that is not a draft or ignored, annulled ones included. So a person named on such a decision is reached even after their partnership or parentship row is deleted.

An adult job runs fee decisions for every affected adult, and voucher value decisions for every child that any of them has ever been head of family for. A child job runs fee decisions for every affected adult, but voucher value decisions only for that child. A sibling's voucher value decision, whose sibling discount can change too, catches up in the nightly run.

### Min Date

`financeDecisionMinDate` is the later of `EvakaEnv.feeDecisionMinDate` and the finance freeze date, today minus `FINANCE_FREEZE_PERIOD`. The freeze date moves forward every day.

The "create retroactive" actions call the generator directly in the request transaction, for one head of family and without propagation. They may start before `feeDecisionMinDate`, but never before the freeze date. The next ordinary run for that family uses the normal min date again and cuts those drafts back to it. So retroactive drafts last at most until the nightly run, unless someone approves them first.

### Splitting the Timeline

`generateAndInsertFeeDecisionsV2` and `generateAndInsertVoucherValueDecisionsV2` (in `invoicing/service/generator/`) load every input as date ranges. `getDatesOfChange` turns each range into its start and the day after its end. The boundaries of the existing effective decisions are dates of change too, so each period lies either inside or outside each of them. Each period between two consecutive dates becomes one basis, which picks every input whose range `contains` the period. The last period is open-ended. Since [#5827](https://github.com/espoon-voltti/evaka/pull/5827) every decision must have an end date, so the generators drop that period. Nothing is lost, because placements always end.

### Comparing With Existing Decisions

`filterAndMergeDrafts` in `SharedLogic.kt` carries out the wiki's Vaihe II. "Identical" there means `contentEquals`, which is true when `FeeDecisionDifference.getDifference` or `VoucherValueDecisionDifference.getDifference` finds no differences. The same enum fills the `difference` column that the UI shows as change markers. `getDifferencesToPrevious` compares a draft first with the neighbouring new drafts, and with the neighbouring effective decisions only when the drafts show no differences. Empty drafts get no markers. For fee decisions, the differences compare the inputs, not the calculated fees. So a change that alters only a calculated fee, such as a service need option's own fee (`service_need_option_fee`), produces no new draft where an effective decision already covers the period. `existsActiveDuplicateThatWillRemainEffective` drops a draft only if its identical effective decision would still cover it after the other drafts are approved. It decides this by replaying the annul-or-shorten rule of approval.

An ignored draft stays in the table with status `IGNORED`, and the generator writes no new draft with the same content and validity. Unignoring deletes that row and plans a job, so the next run writes the draft again.

### Writing the Drafts

A run deletes all drafts of its head of family or child and inserts the new set. A new draft takes the id and creation time of an old draft with the same content and validity, or with the same end when the old draft started before the min date. The second case exists because the freeze date moves daily. Without it, a draft whose start the freeze cuts would become a new draft every night, and an ignored draft would stop being ignored ([#9929](https://github.com/espoon-voltti/evaka/pull/9929)). Nothing else carries over: a decision type set on a draft is back to `NORMAL` after the next run.

A run reads the existing decisions of its head of family or child `FOR UPDATE`, and approval locks the same rows, so a run and an approval for the same family wait for each other.

### Where Fee and Voucher Value Decisions Differ

- The voucher value decision generator builds the family from the child's heads of family and picks the head of family itself. Its result does not depend on which adult started the job.
- It writes nothing for a period in which the child has no head of family.
- Of the children, it reads only its own child's income and fee alterations.
- Fee decisions take the base fee and sibling discount from a service need option's own fee (`service_need_option_fee`) when one exists. Voucher co-payments always use the fee thresholds, although the voucher value decision generator still splits periods at those fees' boundaries.

## Rules That Protect the Data

**One decision per day.** Exclusion constraints allow one draft and one effective decision per head of family (fee) or per child (voucher) on any day. Ignored and annulled rows are outside both. The constraints do not see partners, although a family gets one fee decision whichever partner is its head ([#2740](https://github.com/espoon-voltti/evaka/pull/2740): "always make only one decision for each fridge family"). Ending the partner's own overlapping decision is left to approval: `FeeDecisionService.confirmDrafts` also loads the decisions where the partner is head of family. `FeeDecision.overlapsWith` matches the same head of family, or any shared adult when both decisions have a partner. A partner's own decision without a partner is not matched, and it ends through that partner's own empty draft.

**Conflicts are resolved only at approval.** Approval (`FeeDecisionService.confirmDrafts`, `sendVoucherValueDecisions` in `VoucherValueDecisionController.kt`) annuls or shortens overlapping effective decisions with `updateEndDatesOrAnnulConflictingDecisions`, as the wiki describes. Approval sets the status `WAITING_FOR_SENDING` and plans `NotifyFeeDecisionApproved` or `NotifyVoucherValueDecisionApproved`. Those jobs create the PDF, and the `*PdfGenerated` job sends the decision or moves it to `WAITING_FOR_MANUAL_SENDING`. Creating the PDF and sending it do not touch other decisions. Approval never annuls or shortens a decision that is still waiting for sending. Fee decision approval then skips the drafts whose head of family is the head of the waiting decision, and only writes a log line. A waiting decision where the partner is head is left alone, and the draft is still approved. The skip exists so that one family does not fail the whole batch and the skipped drafts stay in the draft list ([#2396](https://github.com/espoon-voltti/evaka/pull/2396)). Voucher value decision approval fails the whole request instead. For a decision waiting for manual sending it returns 409 with the error code `WAITING_FOR_MANUAL_SENDING`, which the UI shows. For a decision still waiting for sending it fails with a plain error (HTTP 500).

**Empty drafts end old decisions.** Generation never changes an effective decision, so the last decision of a family ends through an empty draft (no children, or voucher value 0). Approval resolves conflicts with it and then deletes it instead of sending it.

**Voucher value decision changes are stamped.** Annulling or shortening a voucher value decision sets `annulled_at` or `validity_updated_at`. The service voucher report compares these and `approved_at` with its latest snapshot to find past months to refund and pay again (`ServiceVoucherValueReport.kt`). Fee decisions have no such stamps. Replacement invoices recompute the totals instead.

**The finance freeze lets data retention delete finance data.** Before the freeze, decisions could be generated for any period, so their inputs could never be deleted ([#9929](https://github.com/espoon-voltti/evaka/pull/9929)). Now an input row expires once no decision that can still be generated needs it, with a one-month margin (`dataremoval/data-retention.md`, section 6.4). `financeInputTables` lists the tables that the generators read, and `DataRetentionTables.kt` checks that each of them waits for the freeze.

## Invoices

Draft invoice generation (`InvoiceGenerator.generateAllDraftInvoices`) reads only the effective fee decisions that overlap the month, so drafts never reach an invoice. Voucher value decisions do not feed invoices. They feed the service voucher report and the payments. For each child on a decision, the invoice row takes the unit, placement type, fee, fee alteration effects and final fee from the decision. The billed days and the codebtor follow the rules on the [Laskutus](https://github.com/espoon-voltti/evaka/wiki/Laskutus) page. Each invoice records the decisions it was built from in `invoiced_fee_decision`.

When approval annuls or shortens a decision in a month that is already invoiced, the nightly replacement invoice run, if enabled, recomputes that month from the current effective decisions.

Each municipality plugs in its own logic as Spring beans in its configuration under `service/src/main/kotlin/evaka/instance/<municipality>/`. `InvoiceProductProvider` maps placement types and fee alterations to products, `InvoiceIntegrationClient` sends the invoices, `InvoiceNumberProvider` numbers them and `InvoiceGenerationLogicChooser` picks children who are not invoiced for the month. The decision generators read incomes through `IncomeTypesProvider` and `IncomeCoefficientMultiplierProvider`.

Draft generation takes `LOCK TABLE invoice IN EXCLUSIVE MODE`. A second generation started at the same time waits up to the 15-second lock timeout and then fails, instead of creating duplicate drafts ([#1424](https://github.com/espoon-voltti/evaka/pull/1424); the UI also disables the button while it runs). Replacement draft generation takes no table lock, because no UI button starts it for all families (commit `c398934a7f`). Sending locks the selected invoices (`FOR UPDATE` on `invoice`) before it checks that they are still drafts.

## Changing This Code

- **A new decision input.** Add its ranges to `getDatesOfChange`. A basis finds its inputs with `contains`, so an input whose boundaries are not dates of change disappears from every period that crosses them. Add its table to `financeInputTables`. Plan `GenerateFinanceDecisions` wherever the input is written, or the drafts follow it only in the nightly run.
- **A new field on a decision.** If a change in it should produce a new draft, add a value to the difference enum: the Kotlin enum, the database enum type through a migration, and the Finnish and Swedish labels in `frontend/src/lib-customizations/defaults/employee/i18n/`. Merging, dropping duplicates and matching ignored drafts see only the differences. If users set the field on drafts, copy it in `withMetadataFromExisting`, or the next run loses it.
- **Approval rules.** `existsActiveDuplicateThatWillRemainEffective` replays `updateEndDatesOrAnnulConflictingDecisions`. Change both together, or the generator drops drafts that approval needs.
- **Voucher value decision validity or status.** Set `validity_updated_at` or `annulled_at` whenever you change them, or the service voucher report misses the correction.
- **Missing configuration fails whole jobs.** The generators throw when no fee thresholds cover a period, when a placement type has no default service need option, or when a voucher placement's service need option has no voucher value. The job then fails for everyone it covers, and their drafts stay as they were. The fee generator looks up thresholds also for the open-ended last period that it drops, so the latest fee threshold row must have no end date, although the finance basics UI accepts one.
- **Tests.** Pure generator logic has unit tests in `service/src/test/kotlin/evaka/core/invoicing/service/generator/`. Integration tests are in `service/src/integrationTest/kotlin/evaka/core/invoicing/`. The `*GenerationForDataChangesIntegrationTest` classes cover regeneration after edits, ignored drafts and the freeze. `FeeDecisionIntegrationTest` and `VoucherValueDecisionIntegrationTest` cover approval and conflicts. Controllers only plan jobs, so call `asyncJobRunner.runPendingJobsSync(clock)` with a mocked clock: the min date and the freeze depend on today. E2E tests are in `frontend/src/e2e-test/specs/4_finance/`.
