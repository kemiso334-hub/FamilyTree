package com.family.tree.ui

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.family.tree.R
import com.family.tree.domain.*
import kotlin.math.PI
import kotlin.math.atan2

private data class TreeMetrics(
    val placed: Map<Long, Node>,
    val cardW: Float = 250f,
    val cardH: Float = 176f,
    val gapX: Float = 64f,
    val gapY: Float = 260f,
    val padX: Float = 140f,
    val padY: Float = 150f
) {
    val minColumn = placed.values.minOf { it.column }
    val maxColumn = placed.values.maxOf { it.column }
    val maxGen = placed.values.maxOf { it.generation }
    val width = ((maxColumn - minColumn + 1f) * (cardW + gapX) + padX * 2f).coerceAtLeast(1200f)
    val height = ((maxGen + 1) * (cardH + gapY) + padY * 2.2f).coerceAtLeast(1600f)
    fun x(id: Long) = (placed.getValue(id).column - minColumn) * (cardW + gapX) + padX
    fun y(id: Long) = (maxGen - placed.getValue(id).generation) * (cardH + gapY) + padY
}

private fun drawBotanicalTree(context: Context, canvas: Canvas, f: Family, m: TreeMetrics, focusId: Long) {
    val ancestorDepths = ancestorDepthMap(f, focusId)
    val placed = m.placed
    canvas.drawColor(Color.rgb(250, 249, 243))

    // Root anchor below oldest ancestor
    val rootNode = placed.values.minByOrNull { it.generation }
    if (rootNode != null) {
        val rx = m.x(rootNode.id) + m.cardW / 2f
        val ry = m.y(rootNode.id) + m.cardH
        val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 71, 46); style = Paint.Style.STROKE; strokeWidth = 18f; strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(rx, ry, rx, ry + 56f, trunkPaint)
        val rootPaint = Paint(trunkPaint).apply { color = Color.rgb(93, 61, 39); strokeWidth = 11f }
        listOf(-1f, -0.45f, 0.45f, 1f).forEach { dir ->
            val rp = Path().apply {
                moveTo(rx, ry + 48f); quadTo(rx + dir * 55f, ry + 78f, rx + dir * 105f, ry + 104f)
            }
            canvas.drawPath(rp, rootPaint)
        }
    }

    val ancestorColor = Color.rgb(217, 130, 43)
    val leafDark = Color.rgb(107, 142, 83)
    val leafLight = Color.rgb(143, 184, 118)

    f.links.filter { it.parentId in placed && it.childId in placed }.forEach { link ->
        val onLineage = (link.parentId in ancestorDepths || link.parentId == focusId) &&
            (link.childId in ancestorDepths || link.childId == focusId)
        val sx = m.x(link.parentId) + m.cardW / 2f
        val sy = m.y(link.parentId)
        val ex = m.x(link.childId) + m.cardW / 2f
        val ey = m.y(link.childId) + m.cardH
        val midY = (sy + ey) / 2f
        val path = Path().apply { moveTo(sx, sy); cubicTo(sx, midY, ex, midY, ex, ey) }

        val alpha = if (focusId == 0L || onLineage) 245 else 65
        val strokeColor = if (onLineage) ancestorColor else Color.rgb(79, 111, 62)
        val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(strokeColor), Color.green(strokeColor), Color.blue(strokeColor))
            style = Paint.Style.STROKE; strokeWidth = if (onLineage) 8.5f else 4.2f; strokeCap = Paint.Cap.ROUND
            if (link.adopted) pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
        }
        canvas.drawPath(path, bPaint)

        val angle = atan2(ey - midY, 0.001f) * (180f / PI.toFloat())
        canvas.save()
        canvas.translate(ex, ey)
        canvas.rotate(angle + 90f)
        val tri = Path().apply { moveTo(0f, -9f); lineTo(-6f, 4f); lineTo(6f, 4f); close() }
        canvas.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bPaint.color })
        canvas.restore()

        val midX = (sx + ex) / 2f
        for (side in listOf(-1f, 1f)) {
            canvas.save()
            canvas.translate(midX, midY)
            canvas.rotate(side * 38f)
            val lp = Path().apply { moveTo(0f, 0f); quadTo(11f, -9f, 22f, 0f); quadTo(11f, 9f, 0f, 0f); close() }
            val lc = if (onLineage) Color.rgb(242, 184, 102) else if (side > 0) leafDark else leafLight
            canvas.drawPath(lp, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(alpha, Color.red(lc), Color.green(lc), Color.blue(lc))
            })
            canvas.restore()
        }
    }

    f.unions.filter { it.husbandId in placed && it.wifeId in placed }.forEach { u ->
        val sx = m.x(u.husbandId) + m.cardW / 2f
        val sy = m.y(u.husbandId) + m.cardH / 2f
        val ex = m.x(u.wifeId) + m.cardW / 2f
        val ey = m.y(u.wifeId) + m.cardH / 2f
        val mPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4.5f; strokeCap = Paint.Cap.ROUND
            color = when (u.status) {
                Status.MARRIED -> Color.rgb(180, 122, 69)
                Status.DIVORCED -> Color.rgb(166, 75, 75)
                Status.WIDOWED -> Color.rgb(110, 110, 110)
            }
        }
        canvas.drawLine(sx, sy, ex, ey, mPaint)
    }

    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(34, 0, 0, 0) }
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(31, 45, 30); textSize = 30f; isFakeBoldText = true }
    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(80, 96, 78); textSize = 22f; textAlign = Paint.Align.CENTER }
    val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ancestorColor }
    val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    f.people.filter { it.id in placed }.forEach { person ->
        val left = m.x(person.id)
        val top = m.y(person.id)
        val isFocus = person.id == focusId
        val depth = ancestorDepths[person.id]
        val isAncestor = depth != null
        val alpha = if (isFocus || isAncestor) 255 else 190

        val boxColor = when {
            isFocus -> Color.rgb(200, 230, 184)
            isAncestor -> Color.rgb(255, 224, 178)
            else -> Color.rgb(245, 248, 240)
        }
        val borderColor = when {
            isFocus -> Color.rgb(37, 84, 28)
            isAncestor -> ancestorColor
            else -> Color.rgb(79, 111, 62)
        }
        canvas.drawRoundRect(RectF(left, top + 6f, left + m.cardW, top + m.cardH + 6f), 28f, 28f, shadowPaint)
        val rect = RectF(left, top, left + m.cardW, top + m.cardH)
        canvas.drawRoundRect(rect, 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(boxColor), Color.green(boxColor), Color.blue(boxColor))
        })
        canvas.drawRoundRect(rect, 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(borderColor), Color.green(borderColor), Color.blue(borderColor))
            style = Paint.Style.STROKE; strokeWidth = if (isFocus || isAncestor) 4.5f else 2f
        })

        val maxTextW = (m.cardW - 24f).toInt()
        val nameLayout = StaticLayout.Builder.obtain(person.name, 0, person.name.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        val years = listOf(person.birth.substringBefore('-'), person.death.substringBefore('-')).filter { it.isNotEmpty() }.joinToString(" - ")
        val subH = if (years.isNotEmpty()) 26f else 0f
        val totalH = nameLayout.height + subH
        val startY = top + (m.cardH - totalH) / 2f

        canvas.save()
        canvas.translate(left + 12f, startY)
        nameLayout.draw(canvas)
        if (years.isNotEmpty()) {
            canvas.drawText(years, maxTextW / 2f, nameLayout.height + 20f, subPaint)
        }
        canvas.restore()

        if (depth != null) {
            val badgeRect = RectF(left + m.cardW - 118f, top - 16f, left + m.cardW - 12f, top + 16f)
            canvas.drawRoundRect(badgeRect, 16f, 16f, badgePaint)
            canvas.drawText(context.getString(
                when (depth) {
                    1 -> if (f.byId[person.id]?.male != false) R.string.rel_parent_m else R.string.rel_parent_f
                    2 -> if (f.byId[person.id]?.male != false) R.string.rel_grand_m else R.string.rel_grand_f
                    3 -> if (f.byId[person.id]?.male != false) R.string.rel_great_grand_m else R.string.rel_great_grand_f
                    4 -> if (f.byId[person.id]?.male != false) R.string.rel_third_grand_m else R.string.rel_third_grand_f
                    else -> if (f.byId[person.id]?.male != false) R.string.rel_ancestor_m else R.string.rel_ancestor_f
                },
                depth
            ), badgeRect.centerX(), badgeRect.centerY() + 7f, badgeTextPaint)
        }
    }
}

fun saveTree(c: Context, f: Family, uri: Uri, focusId: Long = 0L) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return
    val m = TreeMetrics(placed)

    val longest = maxOf(m.width, m.height)
    var targetMax = maxOf(4096f, longest).coerceAtMost(8192f)
    var scale = targetMax / longest
    val maxPixels = 64_000_000L
    while ((m.width * scale).toLong() * (m.height * scale).toLong() > maxPixels && targetMax > 2048f) {
        targetMax *= 0.88f
        scale = targetMax / longest
    }

    val bitmap = Bitmap.createBitmap(
        (m.width * scale).toInt().coerceAtLeast(1),
        (m.height * scale).toInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(bitmap).apply { scale(scale, scale) }
    drawBotanicalTree(c, canvas, f, m, focusId)

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG export failed" }
    }
    bitmap.recycle()
}

fun saveTreePdf(c: Context, f: Family, uri: Uri, focusId: Long = 0L) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return
    val m = TreeMetrics(placed)

    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(m.width.toInt().coerceAtLeast(1), m.height.toInt().coerceAtLeast(1), 1).create()
    val page = doc.startPage(pageInfo)
    drawBotanicalTree(c, page.canvas, f, m, focusId)
    doc.finishPage(page)

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        doc.writeTo(output)
    }
    doc.close()
}
