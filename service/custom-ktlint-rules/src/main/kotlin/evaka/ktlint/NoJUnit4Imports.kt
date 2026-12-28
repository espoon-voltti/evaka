// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.ktlint

import com.intellij.lang.ASTNode
import org.jetbrains.kotlin.psi.KtImportDirective

class NoJUnit4Imports : EvakaRule("no-old-junit-imports") {
    override fun afterVisitChildNodes(node: ASTNode) {
        val importDirective = (node.psi as? KtImportDirective) ?: return
        val path = importDirective.importPath?.pathStr ?: return
        if (path.contains("org.junit") && !path.contains("jupiter")) {
            emit(
                node.startOffset,
                "Importing from JUnit 4, use org.junit.jupiter.* for JUnit 5 instead.",
            )
        }

        if (path.contains("org.junit.jupiter.api.Assertions.")) {
            emit(
                node.startOffset,
                "Use kotlin.test assertions instead of junit assertions for better type-safety",
            )
        }
    }
}
