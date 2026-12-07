// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.dataremoval

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.shared.EvakaUserId
import evaka.core.shared.db.Database
import evaka.core.shared.db.psqlCause
import evaka.core.shared.domain.EvakaClock
import io.github.oshai.kotlinlogging.KotlinLogging
import org.jdbi.v3.core.JdbiException
import org.postgresql.util.PSQLState

private val logger = KotlinLogging.logger {}

private const val ANONYMISED_NAME = "-"

enum class EvakaUserRemoval {
    DELETED,
    ANONYMISED,
}

fun Database.Read.getEvakaUsersOfDeletedPersons(): List<EvakaUserId> = createQuery {
    sql(
        """
SELECT id
FROM evaka_user
WHERE type = 'CITIZEN'
  AND citizen_id IS NULL
  AND name <> ${bind(ANONYMISED_NAME)}
""",
    )
}
    .toList<EvakaUserId>()

@IgnorableReturnValue
fun deleteOrAnonymiseEvakaUsersOfDeletedPersons(
    dbc: Database.Connection,
    clock: EvakaClock,
): Map<EvakaUserId, EvakaUserRemoval> {
    val ids = dbc.read { it.getEvakaUsersOfDeletedPersons() }
    val removalById = ids.associateWith { id -> dbc.transaction { it.deleteOrAnonymise(id) } }

    logger.info {
        "Removed the citizen evaka_user rows that no longer point to a person: deleted ${removalById.count { it.value == EvakaUserRemoval.DELETED }}, anonymised ${removalById.count { it.value == EvakaUserRemoval.ANONYMISED }}"
    }
    removalById.forEach { (id, removal) ->
        AuditContext()
            .add(id)
            .addMeta("action", removal)
            .log(Audit.DataRemovalDeletedCitizenUserCleanUp, clock)
    }
    return removalById
}

private fun Database.Transaction.deleteOrAnonymise(id: EvakaUserId): EvakaUserRemoval =
    try {
        subTransaction { execute { sql("DELETE FROM evaka_user WHERE id = ${bind(id)}") } }
        EvakaUserRemoval.DELETED
    } catch (e: JdbiException) {
        if (e.psqlCause()?.sqlState != PSQLState.FOREIGN_KEY_VIOLATION.state) throw e
        execute {
            sql("UPDATE evaka_user SET name = ${bind(ANONYMISED_NAME)} WHERE id = ${bind(id)}")
        }
        EvakaUserRemoval.ANONYMISED
    }
