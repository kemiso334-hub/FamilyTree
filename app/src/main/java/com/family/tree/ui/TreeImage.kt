package com.family.tree.ui

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.family.tree.domain.*
import kotlin.math.PI
import kotlin.math.atan2

/**
 * Exports a tall, bottom-up botanical family tree with tapered trunk, flared roots,
 * foliage canopy, leaf-paired branches, and 4K-8K resolution with memory protection.
 */
fun saveTree(c: Context, f: Family, uri: Uri) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return

    val cardW = 230f
    val cardH = 104f
    val gapX = 28f   // Tighter horizontal spread
    val gapY = 230f  // Taller vertical growth
    val minColumn = placed.values.minOf { it.column }
    val maxColumn = placed.values.maxOf { it.column }
    val maxGen = placed.values.maxOf { it.generation }

    fun x(id: Long) = (placed.getValue(id).column - minColumn) * (cardW + gapX) + 80f
    fun y(id: Long) = (maxGen - placed.getValue(id).generation) * (cardH + gapY) + 120f

    val w = ((maxColumn - minColumn + 1f) * (cardW + gapX) + 160f).coerceAtLeast(1000f)
    val h = ((maxGen + 1) * (cardH + gapY) + 300f).coerceAtLeast(1400f)

    // High-resolution 4K+ export (4096px-8192px on longest side) within safe pixel budget
    val longest = maxOf(w, h)
    var targetMax = maxOf(4096f, longest).coerceAtMost(8192f)
    var scale = targetMax / longest
    val maxPixels = 48_000_000L
    while ((w * scale).toLong() * (h * scale).toLong() > maxPixels && targetMax > 2048f) {
        targetMax *= 0.85f
        scale = targetMax / longest
    }

    val bmpW = (w * scale).toInt().coerceAtLeast(1)
    val bmpH = (h * scale).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply {
        drawColor(Color.rgb(250, 249, 243))
        scale(scale, scale)
    }

    val rootX = (0f - minColumn) * (cardW + gapX) + cardW / 2f + 80f
    val topY = 80f
    val bottomY = maxGen * (cardH + gapY) + cardH + 170f

    // 1. Soft foliage canopy behind upper tree
    val canopyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 128, 172, 102) }
    val canopyCenterX = placed.keys.map { x(it) + cardW / 2f }.average().toFloat()
    val canopyCenterY = (topY + bottomY * 0.48f) * 0.5f
    canvas.drawOval(canopyCenterX - w * 0.42f, canopyCenterY - h * 0.28f, canopyCenterX + w * 0.42f, canopyCenterY + h * 0.28f, canopyPaint)
    canvas.drawOval(canopyCenterX - w * 0.34f, canopyCenterY - h * 0.18f, canopyCenterX + w * 0.12f, canopyCenterY + h * 0.24f, canopyPaint)
    canvas.drawOval(canopyCenterX - w * 0.12f, canopyCenterY - h * 0.18f, canopyCenterX + w * 0.34f, canopyCenterY + h * 0.24f, canopyPaint)

    // 2. Tapered organic trunk with gradient shading
    val baseHalf = 44f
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

    // 3. Flared organic roots
    val rootDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(93, 61, 39); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    val rootHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 150, 108, 73); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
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
        rootDark.strokeWidth = thickness
        rootHighlight.strokeWidth = thickness * 0.35f
        canvas.drawPath(rp, rootDark)
        canvas.drawPath(rp, rootHighlight)
    }

    // 4. Tapered branches with paired leaves
    val leafDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(107, 142, 83) }
    val leafLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(143, 184, 118) }
    f.links.filter { it.parentId in placed && it.childId in placed }.forEach { link ->
        val pGen = placed.getValue(link.parentId).generation
        val thickness = (12f - pGen * 1.4f).coerceAtLeast(4.5f)
        val sx = x(link.parentId) + cardW / 2f
        val sy = y(link.parentId) + 8f
        val ex = x(link.childId) + cardW / 2f
        val ey = y(link.childId) + cardH - 8f
        val path = Path().apply {
            moveTo(sx, sy)
            cubicTo(sx, sy - (sy - ey) * 0.55f, ex, ey + (sy - ey) * 0.35f, ex, ey)
        }
        val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(79, 111, 62); style = Paint.Style.STROKE; strokeWidth = thickness; strokeCap = Paint.Cap.ROUND
            if (link.adopted) pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
        }
        canvas.drawPath(path, bPaint)
        if (!link.adopted) {
            val hPaint = Paint(bPaint).apply { color = Color.argb(165, 107, 142, 83); strokeWidth = thickness * 0.45f }
            canvas.drawPath(path, hPaint)
        }

        val midX = (sx + ex) / 2f
        val midY = (sy + ey) / 2f
        val angle = atan2(ey - sy, ex - sx) * (180f / PI.toFloat())
        for (side in listOf(-1f, 1f)) {
            canvas.save()
            canvas.translate(midX, midY)
            canvas.rotate(angle + side * 42f)
            val lp = Path().apply {
                moveTo(0f, 0f); quadTo(12f, -10f, 26f, 0f); quadTo(12f, 10f, 0f, 0f); close()
            }
            canvas.drawPath(lp, if (side > 0) leafDark else leafLight)
            canvas.restore()
        }
    }

    // 5. Unions (marriages)
    f.unions.filter { it.husbandId in placed && it.wifeId in placed }.forEach { u ->
        val sx = x(u.husbandId) + cardW / 2f
        val sy = y(u.husbandId) + cardH / 2f
        val ex = x(u.wifeId) + cardW / 2f
        val ey = y(u.wifeId) + cardH / 2f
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

    // 6. Soft botanical person cards with shadows
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 0, 0, 0) }
    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(243, 247, 236) }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(79, 111, 62); style = Paint.Style.STROKE; strokeWidth = 2f
    }
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 48, 34); textSize = 26f }
    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(80, 96, 78); textSize = 20f; textAlign = Paint.Align.CENTER }

    f.people.filter { it.id in placed }.forEach { person ->
        val left = x(person.id)
        val top = y(person.id)
        canvas.drawRoundRect(RectF(left, top + 6f, left + cardW, top + cardH + 6f), 32f, 32f, shadowPaint)
        val rect = RectF(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rect, 32f, 32f, boxPaint)
        canvas.drawRoundRect(rect, 32f, 32f, borderPaint)

        val maxTextW = (cardW - 22f).toInt()
        val nameLayout = StaticLayout.Builder.obtain(person.name, 0, person.name.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        val years = listOf(person.birth.take(4), person.death.take(4)).filter { it.isNotEmpty() }.joinToString(" - ")
        val subH = if (years.isNotEmpty()) 24f else 0f
        val totalH = nameLayout.height + subH
        val startY = top + (cardH - totalH) / 2f

        canvas.save()
        canvas.translate(left + 11f, startY)
        nameLayout.draw(canvas)
        if (years.isNotEmpty()) {
            canvas.drawText(years, maxTextW / 2f, nameLayout.height + 18f, subPaint)
        }
        canvas.restore()
    }

    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG export failed" }
    }
    bitmap.recycle()
}
