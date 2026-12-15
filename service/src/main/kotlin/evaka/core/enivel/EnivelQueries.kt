// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.Sensitive
import evaka.core.assistance.PreschoolAssistanceLevel
import evaka.core.shared.AssistanceActionId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.PlacementId
import evaka.core.shared.db.Database
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import java.time.LocalDate

data class EnivelCandidate(val childId: ChildId, val ssn: Sensitive<String>)

/**
 * Children with a henkilötunnus and a pre-primary placement overlapping [today - 12 months, today].
 * Children with a non-disclosure order and deceased children are left out.
 */
fun Database.Read.getEnivelCandidates(today: LocalDate): List<EnivelCandidate> = createQuery {
    sql(
        """
SELECT p.id, p.social_security_number
FROM person p
WHERE p.social_security_number IS NOT NULL
AND NOT p.restricted_details_enabled
AND p.date_of_death IS NULL
AND EXISTS (
    SELECT FROM placement pl
    WHERE pl.child_id = p.id
    AND pl.type = ANY(${bind(enivelPrePrimaryPlacementTypes)})
    AND daterange(pl.start_date, pl.end_date, '[]') && ${bind(FiniteDateRange(today.minusMonths(12), today))}
)
ORDER BY p.id
""",
    )
}
    .toList {
        EnivelCandidate(
            childId = column("id"),
            ssn = Sensitive(column<String>("social_security_number")),
        )
    }

data class EnivelDueDocument(
    val id: ChildDocumentId,
    val title: String,
    val documentDate: LocalDate,
    val versionNumber: Int,
    val documentKey: String,
)

/**
 * The child's documents to push: completed, of a template with eNivel push on, with a PDF of the
 * latest published version, and not pushed since that version or since their last status change.
 */
fun Database.Read.getChildDocumentsDueForEnivel(childId: ChildId): List<EnivelDueDocument> =
    createQuery {
        sql(
            """
SELECT
    cd.id,
    dt.name AS title,
    (cd.status_modified_at AT TIME ZONE 'Europe/Helsinki')::date AS document_date,
    latest.version_number,
    latest.document_key
FROM child_document cd
JOIN document_template dt ON dt.id = cd.template_id
JOIN LATERAL (
    SELECT v.version_number, v.document_key
    FROM child_document_published_version v
    WHERE v.child_document_id = cd.id
    ORDER BY v.version_number DESC
    LIMIT 1
) latest ON true
LEFT JOIN enivel_child_document_push ep ON ep.child_document_id = cd.id
WHERE cd.child_id = ${bind(childId)}
AND dt.enivel_push
AND cd.status = 'COMPLETED'
AND latest.document_key IS NOT NULL
AND (
    ep.id IS NULL
    OR ep.published_version_number < latest.version_number
    OR cd.status_modified_at > ep.pushed_at
)
ORDER BY cd.status_modified_at, cd.id
""",
        )
    }
    .toList<EnivelDueDocument>()

/** Records the push of [versionNumber] at [now], replacing the document's earlier record. */
fun Database.Transaction.markChildDocumentPushedToEnivel(
    id: ChildDocumentId,
    versionNumber: Int,
    now: HelsinkiDateTime,
) {
    createUpdate {
        sql(
            """
INSERT INTO enivel_child_document_push (child_document_id, published_version_number, pushed_at)
VALUES (${bind(id)}, ${bind(versionNumber)}, ${bind(now)})
ON CONFLICT (child_document_id) DO UPDATE SET
    published_version_number = excluded.published_version_number,
    pushed_at = excluded.pushed_at
""",
        )
    }
        .updateExactlyOne()
}

/**
 * Null when the child's data is not sent: there is no such person or henkilötunnus, or the child
 * has a non-disclosure order or is deceased.
 */
fun Database.Read.getEnivelStudentSource(childId: ChildId): EnivelStudentSource? {
    val person = createQuery {
        sql(
            """
SELECT social_security_number, first_name, last_name, date_of_birth
FROM person
WHERE id = ${bind(childId)}
AND NOT restricted_details_enabled
AND date_of_death IS NULL
""",
        )
    }
        .exactlyOneOrNull {
            PersonRow(
                socialSecurityNumber = column("social_security_number"),
                firstName = column("first_name"),
                lastName = column("last_name"),
                dateOfBirth = column("date_of_birth"),
            )
        }
    val ssn = person?.socialSecurityNumber ?: return null

    return EnivelStudentSource(
        ssn = Sensitive(ssn),
        firstName = person.firstName,
        lastName = person.lastName,
        dateOfBirth = person.dateOfBirth,
        placements = getEnivelPlacements(childId),
        supportLevels = getEnivelSupportLevels(childId),
        supportMeasures = getEnivelSupportMeasures(childId),
    )
}

private data class PersonRow(
    val socialSecurityNumber: String?,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: LocalDate,
)

private data class PlacementGroupRow(
    val placementId: PlacementId,
    val unitName: String,
    val placementPeriod: FiniteDateRange,
    val groupName: String?,
    val groupPeriod: FiniteDateRange?,
)

private fun Database.Read.getEnivelPlacements(
    childId: ChildId,
): List<EnivelStudentSource.Placement> = createQuery {
    sql(
        """
SELECT
    pl.id AS placement_id,
    d.name AS unit_name,
    daterange(pl.start_date, pl.end_date, '[]') AS placement_period,
    g.name AS group_name,
    CASE WHEN dgp.id IS NOT NULL THEN daterange(dgp.start_date, dgp.end_date, '[]') END AS group_period
FROM placement pl
JOIN daycare d ON d.id = pl.unit_id
LEFT JOIN daycare_group_placement dgp ON dgp.daycare_placement_id = pl.id
LEFT JOIN daycare_group g ON g.id = dgp.daycare_group_id
WHERE pl.child_id = ${bind(childId)} AND pl.type = ANY(${bind(enivelPrePrimaryPlacementTypes)})
ORDER BY pl.start_date, pl.id, dgp.start_date
""",
    )
}
    .toList {
        PlacementGroupRow(
            placementId = column("placement_id"),
            unitName = column("unit_name"),
            placementPeriod = column("placement_period"),
            groupName = column("group_name"),
            groupPeriod = column("group_period"),
        )
    }
    .groupBy { it.placementId }
    .values
    .map { rows ->
        EnivelStudentSource.Placement(
            unitName = rows.first().unitName,
            period = rows.first().placementPeriod,
            groups =
                rows.mapNotNull { row ->
                    if (row.groupName != null && row.groupPeriod != null) {
                        EnivelStudentSource.Group(row.groupName, row.groupPeriod)
                    } else null
                },
        )
    }

private fun Database.Read.getEnivelSupportLevels(
    childId: ChildId,
): List<EnivelStudentSource.SupportLevel> = createQuery {
    sql(
        """
SELECT pa.level, pa.valid_during
FROM preschool_assistance pa
WHERE pa.child_id = ${bind(childId)}
AND EXISTS (
    SELECT FROM placement pl
    WHERE pl.child_id = pa.child_id
    AND pl.type = ANY(${bind(enivelPrePrimaryPlacementTypes)})
    AND daterange(pl.start_date, pl.end_date, '[]') && pa.valid_during
)
ORDER BY lower(pa.valid_during)
""",
    )
}
    .toList {
        EnivelStudentSource.SupportLevel(
            level = column<PreschoolAssistanceLevel>("level"),
            period = column("valid_during"),
        )
    }

private data class SupportMeasureRow(
    val actionId: AssistanceActionId,
    val period: FiniteDateRange,
    val optionName: String,
)

private fun Database.Read.getEnivelSupportMeasures(
    childId: ChildId,
): List<EnivelStudentSource.SupportMeasure> = createQuery {
    sql(
        """
SELECT aa.id AS action_id, daterange(aa.start_date, aa.end_date, '[]') AS period, o.name_fi AS option_name
FROM assistance_action aa
JOIN assistance_action_option_ref ref ON ref.action_id = aa.id
JOIN assistance_action_option o ON o.id = ref.option_id
WHERE aa.child_id = ${bind(childId)}
AND EXISTS (
    SELECT FROM placement pl
    WHERE pl.child_id = aa.child_id
    AND pl.type = ANY(${bind(enivelPrePrimaryPlacementTypes)})
    AND daterange(pl.start_date, pl.end_date, '[]') && daterange(aa.start_date, aa.end_date, '[]')
)
ORDER BY aa.start_date, aa.id, o.display_order NULLS LAST, o.name_fi
""",
    )
}
    .toList {
        SupportMeasureRow(
            actionId = column("action_id"),
            period = column("period"),
            optionName = column("option_name"),
        )
    }
    .groupBy { it.actionId }
    .values
    .map { rows ->
        EnivelStudentSource.SupportMeasure(
            optionNames = rows.map { it.optionName },
            period = rows.first().period,
        )
    }
