// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.messaging

import evaka.core.shared.domain.BadRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows

class MessageContentAnnotationTest {
    private val content = "See the menu and the map"

    private fun link(start: Int, end: Int, url: String = "https://example.com/") =
        MessageContentAnnotation.Link(start, end, url)

    @Test
    fun `adjacent links in content order are valid`() {
        assertDoesNotThrow {
            validateContentAnnotations(content, listOf(link(0, 3), link(3, 12), link(21, 24)))
        }
    }

    @Test
    fun `an empty, overlapping, unordered or out-of-bounds range is rejected`() {
        listOf(
                listOf(link(4, 4)),
                listOf(link(0, 8), link(7, 12)),
                listOf(link(8, 12), link(0, 3)),
                listOf(link(-1, 3)),
                listOf(link(21, 25)),
            )
            .forEach { annotations ->
                assertThrows<BadRequest> { validateContentAnnotations(content, annotations) }
            }
    }

    @Test
    fun `a link that is not a plain http or https URL is rejected`() {
        listOf(
                "javascript:alert(1)",
                "mailto:someone@example.com",
                "//example.com",
                "https://example.com/a b",
                "https://example.com/" + "a".repeat(2048),
            )
            .forEach { url ->
                assertThrows<BadRequest> {
                    validateContentAnnotations(content, listOf(link(0, 3, url)))
                }
            }
    }
}
