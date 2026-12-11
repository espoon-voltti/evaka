// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.pdfgen

import java.awt.Color
import java.io.ByteArrayOutputStream
import kotlin.math.atan2
import kotlin.math.hypot
import org.openpdf.text.Element
import org.openpdf.text.pdf.BaseFont
import org.openpdf.text.pdf.PdfGState
import org.openpdf.text.pdf.PdfReader
import org.openpdf.text.pdf.PdfStamper

/** Draws the text in large translucent letters diagonally across every page of the PDF. */
fun stampText(pdf: ByteArray, text: String): ByteArray {
    val font = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED)
    val translucent = PdfGState().apply { setFillOpacity(0.25f) }
    val output = ByteArrayOutputStream()
    val reader = PdfReader(pdf)
    try {
        val stamper = PdfStamper(reader, output)
        for (pageNumber in 1..reader.numberOfPages) {
            val page = reader.getPageSizeWithRotation(pageNumber)
            val diagonal = hypot(page.width, page.height)
            val angle = Math.toDegrees(atan2(page.height, page.width).toDouble()).toFloat()
            stamper.getOverContent(pageNumber).run {
                saveState()
                setGState(translucent)
                setColorFill(Color.GRAY)
                beginText()
                setFontAndSize(font, 0.7f * diagonal / font.getWidthPoint(text, 1f))
                showTextAligned(
                    Element.ALIGN_CENTER,
                    text,
                    page.left + page.width / 2,
                    page.bottom + page.height / 2,
                    angle,
                )
                endText()
                restoreState()
            }
        }
        stamper.close()
    } finally {
        reader.close()
    }
    return output.toByteArray()
}
