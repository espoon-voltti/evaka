// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared.db

import evaka.core.PureJdbiTest
import evaka.core.shared.domain.Conflict
import java.sql.BatchUpdateException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.postgresql.util.PSQLState

class PGUtilsTest : PureJdbiTest(resetDbBeforeEach = false) {
    @Test
    fun `psqlCause finds the underlying PSQLException from a long chain of wrappers`() {
        val e =
            assertThrows<Exception> {
                db.transaction { tx ->
                    try {
                        try {
                            try {
                                try {
                                    tx.execute {
                                        // language=
                                        sql("Not valid SQL")
                                    }
                                } catch (e: Throwable) {
                                    throw Exception("Wrap", e)
                                }
                            } catch (e: Throwable) {
                                throw RuntimeException("Wrapper", e)
                            }
                        } catch (e: Throwable) {
                            throw Exception("Wrappest", e)
                        }
                    } catch (e: Throwable) {
                        throw Exception("More is more", e)
                    }
                }
            }
        assertEquals("More is more", e.message)
        val psql = e.psqlCause()
        assertEquals(PSQLState.SYNTAX_ERROR.state, psql?.sqlState)
    }

    @Test
    fun `mapPSQLException maps batch unique violation to Conflict`() {
        val e =
            assertThrows<Exception> {
                db.transaction { tx ->
                    tx.execute {
                        sql("CREATE TEMP TABLE test_unique (k int UNIQUE) ON COMMIT DROP")
                    }
                    tx.executeBatch(listOf(1, 1)) {
                        sql("INSERT INTO test_unique (k) VALUES (${bind { it }})")
                    }
                }
            }
        assertIs<BatchUpdateException>(e.cause)
        val mapped = mapPSQLException(e)
        assertIs<Conflict>(mapped)
        assertSame(e, mapped.cause)
    }

    @Test
    fun `mapPSQLException returns the original exception for non-constraint errors`() {
        val sqlError =
            assertThrows<Exception> {
                db.transaction { tx ->
                    tx.execute {
                        // language=
                        sql("Not valid SQL")
                    }
                }
            }
        assertSame(sqlError, mapPSQLException(sqlError))

        val nonSqlError = IllegalStateException("unrelated")
        assertSame(nonSqlError, mapPSQLException(nonSqlError))
    }
}
