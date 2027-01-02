package com.family.tree.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.family.tree.R
import com.family.tree.domain.Family
import kotlin.math.min

internal fun treeRenderer(c: Context, f: Family) = TreeRenderer(f) { depth, male ->
    c.getString(
        when (depth) {
            1 -> if (male) R.string.rel_parent_m else R.string.rel_parent_f
            2 -> if (male) R.string.rel_grand_m else R.string.rel_grand_f
            3 -> if (male) R.string.rel_great_grand_m else R.string.rel_great_grand_f
            4 -> if (male) R.string.rel_third_grand_m else R.string.rel_third_grand_f
            else -> if (male) R.string.rel_ancestor_m else R.string.rel_ancestor_f
        },
        depth - 1
    )
}

/** Pixels per drawing unit in the saved image: the same for a small family and a huge one. */
private const val PNG_SCALE = 2f
private const val STRIP = 256

/** The picture is drawn and compressed one strip at a time, so its size is not limited by memory. */
fun saveTree(c: Context, f: Family, uri: Uri, focusId: Long = 0L) {
    val tree = treeRenderer(c, f)
    check(!tree.isEmpty) { "Nothing to export" }
    val area = tree.bounds
    val width = (area.width() * PNG_SCALE).toInt().coerceAtLeast(1)
    val height = (area.height() * PNG_SCALE).toInt().coerceAtLeast(1)
    val strip = Bitmap.createBitmap(width, STRIP, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(strip)
    val pixels = IntArray(width)
    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        PngWriter(output.buffered(), width, height).use { png ->
            var top = 0
            while (top < height) {
                canvas.save()
                canvas.translate(0f, -top.toFloat())
                canvas.scale(PNG_SCALE, PNG_SCALE)
                canvas.translate(-area.left, -area.top)
                tree.draw(canvas, focusId, RectF(area.left, area.top + top / PNG_SCALE,
                    area.right, area.top + (top + STRIP) / PNG_SCALE))
                canvas.restore()
                for (row in 0 until min(STRIP, height - top)) {
                    strip.getPixels(pixels, 0, width, 0, row, width, 1)
                    png.row(pixels)
                }
                top += STRIP
            }
        }
    }
    strip.recycle()
}

fun saveTreePdf(c: Context, f: Family, uri: Uri, focusId: Long = 0L) {
    val tree = treeRenderer(c, f)
    if (tree.isEmpty) return
    val area = tree.bounds
    val scale = min(1f, 14000f / maxOf(area.width(), area.height())) // PDF page size limit
    val doc = PdfDocument()
    val info = PdfDocument.PageInfo.Builder(
        (area.width() * scale).toInt().coerceAtLeast(1), (area.height() * scale).toInt().coerceAtLeast(1), 1
    ).create()
    val page = doc.startPage(info)
    page.canvas.scale(scale, scale)
    page.canvas.translate(-area.left, -area.top)
    tree.draw(page.canvas, focusId)
    doc.finishPage(page)
    c.contentResolver.openOutputStream(uri, "wt")!!.use { doc.writeTo(it) }
    doc.close()
}
