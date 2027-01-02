package com.family.tree.ui

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.family.tree.domain.*
import kotlin.math.PI
import kotlin.math.atan2

private data class TreeMetrics(
    val placed: Map<Long, Node>,
    val cardW: Float = 240f,
    val cardH: Float = 112f,
    val gapX: Float = 48f,
    val gapY: Float = 320f,
    val padX: Float = 120f,
    val padY: Float = 140f
) {
    val minColumn = placed.values.minOf { it.column }
    val maxColumn = placed.values.maxOf { it.column }
    val maxGen = placed.values.maxOf { it.generation }
    val width = ((maxColumn - minColumn + 1f) * (cardW + gapX) + padX * 2f).coerceAtLeast(1200f)
    val height = ((maxGen + 1) * (cardH + gapY) + padY * 2.5f).coerceAtLeast(1800f)
    fun x(id: Long) = (placed.getValue(id).column - minColumn) * (cardW + gapX) + padX
    fun y(id: Long) = (maxGen - placed.getValue(id).generation) * (cardH + gapY) + padY
}

private fun drawBotanicalTree(canvas: Canvas, f: Family, m: TreeMetrics, focusId: Long) {
    val ancestors = ancestorChain(f, focusId)
    val placed = m.placed
    val w = m.width
    val h = m.height

    canvas.drawColor(Color.rgb(250, 249, 243))

    val rootX = (0f - m.minColumn) * (m.cardW + m.gapX) + m.cardW / 2f + m.padX
    val topY = m.padY * 0.6f
    val bottomY = m.maxGen * (m.cardH + m.gapY) + m.cardH + m.padY * 1.15f

    // Canopy
    val canopyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 128, 172, 102) }
    val cx = placed.keys.map { m.x(it) + m.cardW / 2f }.average().toFloat()
    val cy = (topY + bottomY * 0.45f) * 0.5f
    canvas.drawOval(cx - w * 0.42f, cy - h * 0.28f, cx + w * 0.42f, cy + h * 0.28f, canopyPaint)

    // Tapered trunk
    val baseHalf = 46f
    val topHalf = 11f
    val trunkPath = Path().apply {
        moveTo(rootX - baseHalf, bottomY)
        cubicTo(
            rootX - baseHalf * 0.65f, bottomY - (bottomY - topY) * 0.35f,
            rootX - topHalf * 1.9f, topY + (bottomY - topY) * 0.32f,
            rootX - topHalf, topY + 28f
        )
        lineTo(rootX + topHalf, topY + 28f)
        cubicTo(
            rootX + topHalf * 1.9f, topY + (bottomY - topY) * 0.32f,
            rootX + baseHalf * 0.65f, bottomY - (bottomY - topY) * 0.35f,
            rootX + baseHalf, bottomY
        )
        close()
    }
    val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            rootX - baseHalf, 0f, rootX + baseHalf, 0f,
            intArrayOf(Color.rgb(93, 61, 39), Color.rgb(123, 84, 55), Color.rgb(150, 108, 73), Color.rgb(93, 61, 39)),
            null, Shader.TileMode.CLAMP
        )
    }
    canvas.drawPath(trunkPath, trunkPaint)

    // Roots
    val rootPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(93, 61, 39); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    listOf(
        Triple(-1f, 1.0f, 18f), Triple(-0.65f, 0.72f, 13f),
        Triple(0.0f, 0.45f, 11f), Triple(0.65f, 0.72f, 13f), Triple(1f, 1.0f, 18f)
    ).forEach { (dir, reach, thickness) ->
        val rp = Path().apply {
            moveTo(rootX + dir * 24f, bottomY - 18f)
            cubicTo(
                rootX + dir * 95f * reach, bottomY + 18f,
                rootX + dir * 135f * reach, bottomY + 46f * reach,
                rootX + dir * 210f * reach, bottomY + 85f * reach
            )
        }
        rootPaint.strokeWidth = thickness
        canvas.drawPath(rp, rootPaint)
    }

    // Branches + directional arrows + leaves
    val ancestorColor = Color.rgb(217, 130, 43)
    val leafDark = Color.rgb(107, 142, 83)
    val leafLight = Color.rgb(143, 184, 118)
    f.links.filter { it.parentId in placed && it.childId in placed }.forEach { link ->
        val onLineage = (link.parentId in ancestors || link.parentId == focusId) &&
            (link.childId in ancestors || link.childId == focusId)
        val pGen = placed.getValue(link.parentId).generation
        val thickness = if (onLineage) 10f else (10f - pGen * 1.1f).coerceAtLeast(4.5f)
        val sx = m.x(link.parentId) + m.cardW / 2f
        val sy = m.y(link.parentId) + 6f
        val ex = m.x(link.childId) + m.cardW / 2f
        val ey = m.y(link.childId) + m.cardH - 6f
        val spread = ((link.childId % 3L) - 1L) * 26f
        val c1x = sx + spread
        val c1y = sy - (sy - ey) * 0.62f
        val c2x = ex - spread * 0.5f
        val c2y = ey + (sy - ey) * 0.28f
        val path = Path().apply { moveTo(sx, sy); cubicTo(c1x, c1y, c2x, c2y, ex, ey) }

        val strokeColor = if (onLineage) ancestorColor else Color.rgb(79, 111, 62)
        val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor; style = Paint.Style.STROKE; strokeWidth = thickness; strokeCap = Paint.Cap.ROUND
            if (link.adopted) pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
        }
        canvas.drawPath(path, bPaint)

        // Directional arrowhead into child
        val angle = atan2(ey - c2y, ex - c2x) * (180f / PI.toFloat())
        canvas.save()
        canvas.translate(ex, ey)
        canvas.rotate(angle + 90f)
        val tri = Path().apply { moveTo(0f, -10f); lineTo(-7f, 4f); lineTo(7f, 4f); close() }
        canvas.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = strokeColor })
        canvas.restore()

        // Leaves
        val midX = (sx + ex) / 2f
        val midY = (sy + ey) / 2f
        for (side in listOf(-1f, 1f)) {
            canvas.save()
            canvas.translate(midX, midY)
            canvas.rotate(angle + side * 42f)
            val lp = Path().apply { moveTo(0f, 0f); quadTo(12f, -10f, 26f, 0f); quadTo(12f, 10f, 0f, 0f); close() }
            canvas.drawPath(lp, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (onLineage) Color.rgb(242, 184, 102) else if (side > 0) leafDark else leafLight
            })
            canvas.restore()
        }
    }

    // Unions
    f.unions.filter { it.husbandId in placed && it.wifeId in placed }.forEach { u ->
        val sx = m.x(u.husbandId) + m.cardW / 2f
        val sy = m.y(u.husbandId) + m.cardH / 2f
        val ex = m.x(u.wifeId) + m.cardW / 2f
        val ey = m.y(u.wifeId) + m.cardH / 2f
        val mPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
            color = when (u.status) {
                Status.MARRIED -> Color.rgb(180, 122, 69)
                Status.DIVORCED -> Color.rgb(166, 75, 75)
                Status.WIDOWED -> Color.rgb(110, 110, 110)
            }
            if (u.status != Status.MARRIED) pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        canvas.drawPath(Path().apply { moveTo(sx, sy); cubicTo(sx, sy - 22f, ex, ey - 22f, ex, ey) }, mPaint)
    }

    // Cards
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 0, 0, 0) }
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(31, 45, 30); textSize = 27f }
    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(80, 96, 78); textSize = 20f; textAlign = Paint.Align.CENTER }

    f.people.filter { it.id in placed }.forEach { person ->
        val left = m.x(person.id)
        val top = m.y(person.id)
        val isFocus = person.id == focusId
        val isAncestor = person.id in ancestors
        val boxColor = when {
            isFocus -> Color.rgb(208, 231, 192)
            isAncestor -> Color.rgb(255, 230, 194)
            else -> Color.rgb(243, 247, 236)
        }
        val borderColor = when {
            isFocus -> Color.rgb(47, 94, 36)
            isAncestor -> ancestorColor
            else -> Color.rgb(79, 111, 62)
        }
        canvas.drawRoundRect(RectF(left, top + 6f, left + m.cardW, top + m.cardH + 6f), 32f, 32f, shadowPaint)
        val rect = RectF(left, top, left + m.cardW, top + m.cardH)
        canvas.drawRoundRect(rect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boxColor })
        canvas.drawRoundRect(rect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor; style = Paint.Style.STROKE; strokeWidth = if (isFocus || isAncestor) 4f else 2f
        })

        val maxTextW = (m.cardW - 24f).toInt()
        val nameLayout = StaticLayout.Builder.obtain(person.name, 0, person.name.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        val years = listOf(person.birth.take(4), person.death.take(4)).filter { it.isNotEmpty() }.joinToString(" - ")
        val subH = if (years.isNotEmpty()) 24f else 0f
        val totalH = nameLayout.height + subH
        val startY = top + (m.cardH - totalH) / 2f

        canvas.save()
        canvas.translate(left + 12f, startY)
        nameLayout.draw(canvas)
        if (years.isNotEmpty()) {
            canvas.drawText(years, maxTextW / 2f, nameLayout.height + 18f, subPaint)
        }
        canvas.restore()
    }
}

/** Exports high-resolution crisp PNG (4K+ up to 8K). */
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
    drawBotanicalTree(canvas, f, m, focusId)

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG export failed" }
    }
    bitmap.recycle()
}

/** Exports a high-resolution vector/print PDF document of the family tree. */
fun saveTreePdf(c: Context, f: Family, uri: Uri, focusId: Long = 0L) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return
    val m = TreeMetrics(placed)

    val doc = PdfDocument()
    val pageW = m.width.toInt().coerceAtLeast(1)
    val pageH = m.height.toInt().coerceAtLeast(1)
    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
    val page = doc.startPage(pageInfo)
    drawBotanicalTree(page.canvas, f, m, focusId)
    doc.finishPage(page)

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        doc.writeTo(output)
    }
    doc.close()
}
