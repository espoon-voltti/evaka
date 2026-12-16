// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.pdfgen

import java.io.ByteArrayOutputStream
import org.openpdf.text.Document
import org.openpdf.text.pdf.PdfCopy
import org.openpdf.text.pdf.PdfReader

/** One PDF with the pages of [pdfs] in order */
fun mergePdfs(pdfs: List<ByteArray>): ByteArray {
    require(pdfs.isNotEmpty()) { "Nothing to merge" }
    val output = ByteArrayOutputStream()
    val document = Document()
    val copy = PdfCopy(document, output)
    document.open()
    pdfs.forEach { pdf ->
        PdfReader(pdf).use { reader ->
            (1..reader.numberOfPages).forEach { page ->
                copy.addPage(copy.getImportedPage(reader, page))
            }
            copy.freeReader(reader)
        }
    }
    document.close()
    return output.toByteArray()
}
