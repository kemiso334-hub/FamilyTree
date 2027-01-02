package com.family.tree.ui

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import com.family.tree.domain.*

/** Exports the same botanical, curved-branch visual language used by the interactive tree. */
fun saveTree(c: Context, f: Family, uri: Uri) {
    val placed = layout(f).associateBy { it.id }
    if (placed.isEmpty()) return
    val cardW = 300f
    val cardH = 120f
    val gapX = 60f
    val gapY = 140f
    val minColumn = placed.values.minOf { it.column }
    val maxColumn = placed.values.maxOf { it.column }
    val maxGen = placed.values.maxOf { it.generation }
    fun x(id: Long) = (placed.getValue(id).column - minColumn) * (cardW + gapX) + 30f
    fun y(id: Long) = (maxGen - placed.getValue(id).generation) * (cardH + gapY) + 30f
    val w = (maxColumn - minColumn + 1f) * (cardW + gapX) + 60f
    val h = (maxGen + 1) * (cardH + gapY) + 90f
    // High-resolution 4K+ export (aims for at least 3840px on the longest side, capped at 8192px)
    val longest = maxOf(w, h)
    val targetMax = maxOf(4096f, longest).coerceAtMost(8192f)
    val scale = targetMax / longest
    val bitmap = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(250, 249, 244)); scale(scale, scale) }
    val branch = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(102, 139, 85); style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
    val trunk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(121, 84, 58); style = Paint.Style.STROKE; strokeWidth = 13f; strokeCap = Paint.Cap.ROUND }
    val marriage = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(180, 122, 69); style = Paint.Style.STROKE; strokeWidth = 4f }
    val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(229, 240, 221); style = Paint.Style.FILL }
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(102, 139, 85); style = Paint.Style.STROKE; strokeWidth = 2f }
    val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 48, 34); textSize = 32f; textAlign = Paint.Align.CENTER }

    val rootX = (0f - minColumn) * (cardW + gapX) + cardW / 2f + 30f
    val topY = 30f + cardH / 2f
    val bottomY = maxGen * (cardH + gapY) + cardH + 80f
    val trunkPath = Path().apply {
        moveTo(rootX, bottomY)
        cubicTo(rootX - 24f, (topY + bottomY) * 2f / 3f, rootX + 28f, (topY + bottomY) / 3f, rootX, topY)
    }
    canvas.drawPath(trunkPath, trunk)
    f.links.filter { it.parentId in placed && it.childId in placed }.forEach {
        val sx = x(it.parentId) + cardW / 2f; val sy = y(it.parentId)
        val ex = x(it.childId) + cardW / 2f; val ey = y(it.childId) + cardH
        val mid = (sy + ey) / 2f
        val path = Path().apply { moveTo(sx, sy); cubicTo(sx, mid, ex, mid, ex, ey) }
        canvas.drawPath(path, branch)
        val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(124, 158, 101) }
        canvas.drawOval((sx + ex) / 2f - 13f, mid - 12f, (sx + ex) / 2f + 13f, mid, leaf)
    }
    f.unions.filter { it.husbandId in placed && it.wifeId in placed }.forEach {
        val sx = x(it.husbandId) + cardW / 2f; val sy = y(it.husbandId) + cardH / 2f
        val ex = x(it.wifeId) + cardW / 2f; val ey = y(it.wifeId) + cardH / 2f
        canvas.drawPath(Path().apply { moveTo(sx, sy); cubicTo(sx, sy - 18f, ex, ey - 18f, ex, ey) }, marriage)
    }
    f.people.filter { it.id in placed }.forEach { person ->
        val left = x(person.id); val top = y(person.id)
        val rect = RectF(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rect, 42f, 42f, box)
        canvas.drawRoundRect(rect, 42f, 42f, border)
        val name = TextUtils.ellipsize(person.name, text, cardW - 24f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(name, left + cardW / 2f, top + cardH / 2f + 11f, text)
    }
    c.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG export failed" }
    }
    bitmap.recycle()
}
