package com.family.tree.ui

import android.content.Context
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
