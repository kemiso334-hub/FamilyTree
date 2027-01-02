package com.family.tree.ui

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.family.tree.domain.*

/**
 * Exports the bottom-up botanical family tree in high resolution (4K+ up to 8K)
 * with memory guards to prevent OutOfMemoryError on constrained devices.
 */
fun saveTree(c: Context, f: Family, uri: Uri) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return

    val cardW = 300f
    val cardH = 128f
    val gapX = 60f
    val gapY = 140f
    val minColumn = placed.values.minOf { it.column }
    val maxColumn = placed.values.maxOf { it.column }
    val maxGen = placed.values.maxOf { it.generation }

    fun x(id: Long) = (placed.getValue(id).column - minColumn) * (cardW + gapX) + 40f
    fun y(id: Long) = (maxGen - placed.getValue(id).generation) * (cardH + gapY) + 40f

    val w = (maxColumn - minColumn + 1f) * (cardW + gapX) + 80f
    val h = (maxGen + 1) * (cardH + gapY) + 140f

    // Target 4K+ (at least 4096px on longest side, up to 8192px) within safe pixel budget
    val longest = maxOf(w, h)
    var targetMax = maxOf(4096f, longest).coerceAtMost(8192f)
    var scale = targetMax / longest
    val maxPixels = 48_000_000L // ~192 MB ARGB_8888 ceiling
    while ((w * scale).toLong() * (h * scale).toLong() > maxPixels && targetMax > 2048f) {
        targetMax *= 0.85f
        scale = targetMax / longest
    }

    val bmpW = (w * scale).toInt().coerceAtLeast(1)
    val bmpH = (h * scale).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply {
        drawColor(Color.rgb(250, 249, 244))
        scale(scale, scale)
    }

    val branch = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(102, 139, 85); style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND
    }
    val branchAdopted = Paint(branch).apply {
        pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
    }
    val trunk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(121, 84, 58); style = Paint.Style.STROKE; strokeWidth = 13f; strokeCap = Paint.Cap.ROUND
    }
    val rootPaint = Paint(trunk).apply { strokeWidth = 8f }
    val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(124, 158, 101) }
    val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(229, 240, 221); style = Paint.Style.FILL }
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(102, 139, 85); style = Paint.Style.STROKE; strokeWidth = 2.5f
    }
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(35, 48, 34); textSize = 30f
    }
    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(80, 96, 78); textSize = 22f
    }

    val rootX = (0f - minColumn) * (cardW + gapX) + cardW / 2f + 40f
    val topY = 40f + cardH / 2f
    val bottomY = maxGen * (cardH + gapY) + cardH + 90f

    // Ascending trunk
    val trunkPath = Path().apply {
        moveTo(rootX, bottomY)
        cubicTo(
            rootX - 24f, (topY + bottomY) * 2f / 3f,
            rootX + 28f, (topY + bottomY) / 3f,
            rootX, topY
        )
    }
    canvas.drawPath(trunkPath, trunk)

    // Botanical roots at the bottom
    canvas.drawPath(Path().apply {
        moveTo(rootX, bottomY - 12f)
        cubicTo(rootX - 40f, bottomY + 18f, rootX - 90f, bottomY + 28f, rootX - 140f, bottomY + 46f)
    }, rootPaint)
    canvas.drawPath(Path().apply {
        moveTo(rootX, bottomY - 12f)
        cubicTo(rootX + 40f, bottomY + 18f, rootX + 90f, bottomY + 28f, rootX + 140f, bottomY + 46f)
    }, rootPaint)

    // Parent (bottom) -> Child (top) branches
    f.links.filter { it.parentId in placed && it.childId in placed }.forEach {
        val sx = x(it.parentId) + cardW / 2f
        val sy = y(it.parentId)
        val ex = x(it.childId) + cardW / 2f
        val ey = y(it.childId) + cardH
        val mid = (sy + ey) / 2f
        val path = Path().apply { moveTo(sx, sy); cubicTo(sx, mid, ex, mid, ex, ey) }
        canvas.drawPath(path, if (it.adopted) branchAdopted else branch)
        canvas.drawOval((sx + ex) / 2f - 13f, mid - 12f, (sx + ex) / 2f + 13f, mid, leaf)
    }

    // Unions (marriages) with status styling
    f.unions.filter { it.husbandId in placed && it.wifeId in placed }.forEach { u ->
        val sx = x(u.husbandId) + cardW / 2f
        val sy = y(u.husbandId) + cardH / 2f
        val ex = x(u.wifeId) + cardW / 2f
        val ey = y(u.wifeId) + cardH / 2f
        val marriagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            color = when (u.status) {
                Status.MARRIED -> Color.rgb(180, 122, 69)
                Status.DIVORCED -> Color.rgb(166, 75, 75)
                Status.WIDOWED -> Color.rgb(110, 110, 110)
            }
            if (u.status != Status.MARRIED) pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        canvas.drawPath(Path().apply { moveTo(sx, sy); cubicTo(sx, sy - 18f, ex, ey - 18f, ex, ey) }, marriagePaint)
    }

    // Cards with wrapped multi-line name + optional years
    f.people.filter { it.id in placed }.forEach { person ->
        val left = x(person.id)
        val top = y(person.id)
        val rect = RectF(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rect, 42f, 42f, box)
        canvas.drawRoundRect(rect, 42f, 42f, border)

        val maxTextW = (cardW - 28f).toInt()
        val nameLayout = StaticLayout.Builder.obtain(person.name, 0, person.name.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        val years = listOf(person.birth.take(4), person.death.take(4)).filter { it.isNotEmpty() }.joinToString(" - ")
        val subH = if (years.isNotEmpty()) 26f else 0f
        val totalH = nameLayout.height + subH
        val startY = top + (cardH - totalH) / 2f

        canvas.save()
        canvas.translate(left + 14f, startY)
        nameLayout.draw(canvas)
        if (years.isNotEmpty()) {
            subPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(years, maxTextW / 2f, nameLayout.height + 20f, subPaint)
        }
        canvas.restore()
    }

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG export failed" }
    }
    bitmap.recycle()
}
