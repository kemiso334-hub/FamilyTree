package com.family.tree.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.family.tree.domain.*
import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val CARD_W = 240f
private const val CARD_H = 128f
private const val COL = 270f
private const val ROW = 500f
internal val SKY = Color.rgb(226, 240, 247)

internal fun ancestorDepthMap(f: Family, startId: Long): Map<Long, Int> {
    val depths = linkedMapOf<Long, Int>()
    val queue = ArrayDeque<Pair<Long, Int>>()
    queue.add(startId to 0)
    while (queue.isNotEmpty()) {
        val (current, d) = queue.removeFirst()
        f.links.filter { it.childId == current }.forEach {
            if (it.parentId !in depths) { depths[it.parentId] = d + 1; queue.add(it.parentId to d + 1) }
        }
    }
    return depths
}

private class Leaf(val x: Float, val y: Float, val angle: Float, val size: Float, val color: Int)
private class Crown(val x: Float, val y: Float, val leaves: List<Leaf>, val fruits: List<Pair<Float, Float>>)

/**
 * Draws the family as a Sidr tree. The same code paints the screen and the PDF.
 * World coordinates: x = 0 is the trunk, generations grow upward (negative y).
 */
class TreeRenderer(private val f: Family, private val badge: (depth: Int, male: Boolean) -> String) {
    private val nodes = layout(f).associateBy { it.id }
    private val people = f.people.filter { it.id in nodes }
    private val links = f.links.filter { it.parentId in nodes && it.childId in nodes }

    private fun x(n: Node) = n.column * COL
    private fun y(n: Node) = -(n.generation + n.lift) * ROW
    private fun cardOf(n: Node) = RectF(x(n) - CARD_W / 2, y(n) - CARD_H / 2, x(n) + CARD_W / 2, y(n) + CARD_H / 2)

    /** Descendants per person: decides how thick a branch is. */
    private val weight: Map<Long, Int> = run {
        val result = HashMap<Long, Int>()
        val children = links.groupBy({ it.parentId }, { it.childId })
        nodes.values.sortedByDescending { it.generation }.forEach { n ->
            result[n.id] = min(400, 1 + children[n.id].orEmpty().sumOf { result[it] ?: 1 })
        }
        result
    }

    private val greens = intArrayOf(
        Color.rgb(63, 112, 54), Color.rgb(86, 135, 62), Color.rgb(112, 158, 72), Color.rgb(140, 178, 88))

    private val crowns: List<Crown> = nodes.values.map { n ->
        val r = Random(n.id * 31 + 7)
        fun around(rx: Float, ry: Float) = Pair(
            x(n) + (r.nextGaussian().toFloat() * rx).coerceIn(-2 * rx, 2 * rx),
            y(n) - 20f + (r.nextGaussian().toFloat() * ry).coerceIn(-2 * ry, 2 * ry))
        val leaves = List(95) {
            val (lx, ly) = around(100f, 85f)
            Leaf(lx, ly, r.nextFloat() * 360f, 20f + r.nextFloat() * 14f, greens[r.nextInt(greens.size)])
        }
        Crown(x(n), y(n), leaves, List(4) { around(105f, 75f) })
    }

    /** Circles that together form the round, dense crown: around people and along the limbs. */
    private val shade: List<Pair<Float, Float>> = nodes.values.map { x(it) to y(it) - 30f } +
        links.flatMap { link ->
            val a = nodes.getValue(link.parentId)
            val b = nodes.getValue(link.childId)
            listOf(0.35f, 0.65f).map { t -> (x(a) + (x(b) - x(a)) * t) to (y(a) + (y(b) - y(a)) * t - 30f) }
        }.filter { it.second < -ROW * 0.45f }
    /** Extra foliage that fills the gaps between people. */
    private val filler: List<Leaf> = shade.flatMapIndexed { i, (cx, cy) ->
        val r = Random(i * 17L + 3)
        if (cy >= -ROW * 0.45f) emptyList() else List(26) {
            Leaf(cx + (r.nextFloat() * 2 - 1) * 210f, cy + (r.nextFloat() * 2 - 1) * 190f,
                r.nextFloat() * 360f, 18f + r.nextFloat() * 12f, greens[r.nextInt(greens.size)])
        }
    }

    /** The wide round canopy of a Sidr tree, behind everything above the first ancestors. */
    private val dome: RectF? = nodes.values.filter { it.generation + it.lift > 0.3f }.takeIf { it.isNotEmpty() }?.let { up ->
        val left = up.minOf { x(it) }
        val right = up.maxOf { x(it) }
        val top = up.minOf { y(it) }
        val cx = (left + right) / 2
        val half = (right - left) / 2 + 300f
        RectF(cx - half, top - 330f, cx + half, -ROW * 0.25f)
    }

    /** Scalloped edge: overlapping circles along the dome. */
    private val domeEdge: List<Pair<Float, Float>> = dome?.let { d ->
        val rx = d.width() / 2
        val ry = d.height() / 2
        val count = (3.2f * (rx + ry) / 150f).toInt().coerceIn(18, 220)
        List(count) { i ->
            val a = 2 * Math.PI * i / count
            (d.centerX() + rx * 0.9f * cos(a).toFloat()) to (d.centerY() + ry * 0.86f * sin(a).toFloat())
        }
    } ?: emptyList()

    private val domeLeaves: List<Leaf> = dome?.let { d ->
        val r = Random(99)
        val count = (d.width() * d.height() / 2600f).toInt().coerceAtMost(9000)
        List(count) {
            val a = r.nextFloat() * 2 * Math.PI.toFloat()
            val far = sqrt(r.nextFloat()) * 1.02f
            val ly = sin(a) * far
            // lighter on top where the sun falls, darker underneath
            val tone = ((ly + 1f) * 1.6f + r.nextFloat()).toInt().coerceIn(0, 3)
            Leaf(d.centerX() + cos(a) * far * d.width() / 2, d.centerY() + ly * d.height() / 2,
                r.nextFloat() * 360f, 17f + r.nextFloat() * 13f, greens[3 - tone])
        }
    } ?: emptyList()

    val isEmpty get() = nodes.isEmpty()
    private val groundY = CARD_H / 2 + 250f

    /** Everything that is drawn, trunk and crown included. */
    val bounds: RectF = if (nodes.isEmpty()) RectF(0f, 0f, 1f, 1f) else RectF(
        min(nodes.values.minOf { x(it) } - 320f, (dome?.left ?: 0f) - 120f),
        min(nodes.values.minOf { y(it) } - 320f, (dome?.top ?: 0f) - 120f),
        max(nodes.values.maxOf { x(it) } + 320f, (dome?.right ?: 0f) + 120f),
        groundY + 140f)

    fun hit(wx: Float, wy: Float): Long? = nodes.values.firstOrNull { cardOf(it).contains(wx, wy) }?.id

    fun centreOf(id: Long): Pair<Float, Float>? = nodes[id]?.let { x(it) to y(it) }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val leafShape = Path().apply {
        moveTo(0f, 0f); quadTo(0.5f, -0.46f, 1f, 0f); quadTo(0.5f, 0.46f, 0f, 0f); close()
    }

    private val midrib = Path().apply {
        moveTo(0.08f, 0f); quadTo(0.5f, -0.07f, 0.92f, 0f); quadTo(0.5f, 0.015f, 0.08f, 0f); close()
    }

    private val bark = Color.rgb(112, 82, 56)
    private val barkDark = Color.rgb(82, 58, 39)
    private val barkLight = Color.rgb(145, 112, 80)

    /** [visible] limits drawing to the part of the world on screen; null draws everything. */
    @Synchronized // the screen renders on background threads and the paints are shared
    fun draw(canvas: Canvas, focusId: Long, visible: RectF? = null) {
        canvas.drawColor(SKY)
        if (nodes.isEmpty()) return
        val depths = ancestorDepthMap(f, focusId)
        fun seen(x: Float, y: Float, r: Float) =
            visible == null || x + r > visible.left && x - r < visible.right && y + r > visible.top && y - r < visible.bottom

        sky(canvas)
        ground(canvas)
        dome?.let { d ->
            fill.color = Color.rgb(207, 227, 196)
            canvas.drawOval(d, fill)
            domeEdge.forEach { if (seen(it.first, it.second, 190f)) canvas.drawCircle(it.first, it.second, 180f, fill) }
        }
        // the crown: two solid layers, then the foliage
        fill.color = Color.rgb(215, 231, 206)
        // opaque circles look like one shape, and stay cheap to draw even for huge trees
        val crown = shade.filter { it.second < -ROW * 0.45f }
        crown.forEach { if (seen(it.first, it.second, 250f)) canvas.drawCircle(it.first, it.second, 250f, fill) }
        fill.color = Color.rgb(193, 217, 178)
        crown.forEach { if (seen(it.first, it.second, 185f)) canvas.drawCircle(it.first, it.second, 185f, fill) }
        domeLeaves.forEach { if (seen(it.x, it.y, 60f)) leaf(canvas, it) }
        filler.forEach { if (seen(it.x, it.y, 60f)) leaf(canvas, it) }
        trunk(canvas)
        crowns.forEach { crown ->
            if (seen(crown.x, crown.y, 320f))
                crown.leaves.forEach { leaf(canvas, it) }
        }

        // one limb per child, starting between the parents
        links.groupBy { it.childId }.forEach { (childId, own) ->
            val child = nodes.getValue(childId)
            val from = own.map { nodes.getValue(it.parentId) }
            val sx = from.map { x(it) }.average().toFloat()
            val sy = from.map { y(it) }.average().toFloat()
            val lineage = (childId == focusId || childId in depths) && own.any { it.parentId in depths }
            limb(canvas, sx, sy, x(child), y(child), weight.getValue(childId), lineage, own.all { it.adopted })
        }
        marriages(canvas)
        crowns.forEach { crown ->
            crown.fruits.forEach { (fx, fy) -> if (seen(fx, fy, 20f)) fruit(canvas, fx, fy) }
        }
        people.forEach { p ->
            val n = nodes.getValue(p.id)
            if (seen(x(n), y(n), CARD_W)) card(canvas, p, n, p.id == focusId, depths[p.id])
        }
    }

    /** Soft sky fading to the horizon, with distant hills behind the trunk. */
    private fun sky(canvas: Canvas) {
        val top = bounds.top
        val band = (groundY - top) / 12f
        for (i in 0 until 12) {
            val t = i / 11f
            fill.color = Color.rgb((226 + 24 * t).toInt(), (240 + 4 * t).toInt(), (247 - 27 * t).toInt())
            canvas.drawRect(bounds.left, top + band * i, bounds.right, top + band * (i + 1) + 1f, fill)
        }
        val half = bounds.width() / 2
        val mid = bounds.centerX()
        fill.color = Color.rgb(222, 226, 190)
        canvas.drawOval(RectF(mid - half * 1.3f, groundY - 90f, mid + half * 0.2f, groundY + 190f), fill)
        fill.color = Color.rgb(210, 219, 178)
        canvas.drawOval(RectF(mid - half * 0.2f, groundY - 60f, mid + half * 1.3f, groundY + 200f), fill)
        fill.color = Color.rgb(233, 224, 190)
        canvas.drawRect(bounds.left, groundY + 25f, bounds.right, bounds.bottom, fill)
    }

    private fun ground(canvas: Canvas) {
        val wide = max(360f, min(900f, bounds.width() / 3))
        fill.color = Color.rgb(206, 190, 148)
        canvas.drawOval(RectF(-wide, groundY - 38f, wide, groundY + 58f), fill)
        line.color = Color.rgb(122, 150, 74); line.strokeWidth = 5f; line.pathEffect = null
        val r = Random(5)
        repeat(70) {
            val gx = (r.nextFloat() * 2 - 1) * wide * 0.9f
            val gy = groundY + r.nextFloat() * 34f - 8f
            canvas.drawLine(gx, gy, gx + r.nextFloat() * 16f - 8f, gy - 14f - r.nextFloat() * 14f, line)
        }
        repeat(22) {
            val fx = (r.nextFloat() * 2 - 1) * wide * 0.85f
            val fy = groundY + 8f + r.nextFloat() * 36f
            if (it % 2 == 0) fruit(canvas, fx, fy)
            else leaf(canvas, Leaf(fx, fy, r.nextFloat() * 360f, 16f, greens[r.nextInt(greens.size)]))
        }
    }

    /** Short, thick, gnarled trunk with spreading roots under the first ancestors. */
    private fun trunk(canvas: Canvas) {
        val w = min(150f, 55f + 13f * sqrt(people.size.toFloat()))
        val top = 0f
        val base = groundY + 6f
        fill.color = bark
        canvas.drawPath(Path().apply {
            moveTo(-w * 1.5f, base + 12f)
            cubicTo(-w * 0.55f, base - 30f, -w * 0.5f, base - 120f, -w * 0.46f, top)
            lineTo(w * 0.46f, top)
            cubicTo(w * 0.5f, base - 120f, w * 0.55f, base - 30f, w * 1.5f, base + 12f)
            quadTo(w * 0.7f, base - 4f, w * 0.4f, base + 30f)
            quadTo(w * 0.15f, base, 0f, base + 18f)
            quadTo(-w * 0.3f, base - 2f, -w * 0.6f, base + 28f)
            quadTo(-w * 0.8f, base - 2f, -w * 1.5f, base + 12f)
            close()
        }, fill)
        line.pathEffect = null; line.strokeWidth = 5f
        listOf(-0.27f, -0.08f, 0.13f, 0.3f).forEachIndexed { i, at ->
            line.color = if (i % 2 == 0) barkDark else barkLight
            canvas.drawPath(Path().apply {
                moveTo(at * w, base - 8f)
                cubicTo(at * w - 14f, base - 90f, at * w + 16f, base - 150f, at * w, top + 20f)
            }, line)
        }
    }

    /** A tapered, slightly curved limb; the lineage of the selected person is traced in gold. */
    private fun limb(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, weight: Int, lineage: Boolean, adopted: Boolean) {
        val start = min(70f, 12f + 8f * sqrt(weight.toFloat()))
        val end = max(7f, start * 0.45f)
        val rise = sy - ey
        // climb along the stem first, then fork out to the child
        val c1x = sx; val c1y = sy - rise * 0.75f
        val c2x = sx + (ex - sx) * 0.3f; val c2y = ey + min(rise * 0.4f, ROW * 0.45f)
        val steps = 18
        val left = ArrayList<Pair<Float, Float>>(steps + 1)
        val right = ArrayList<Pair<Float, Float>>(steps + 1)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val u = 1 - t
            val px = u * u * u * sx + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * ex
            val py = u * u * u * sy + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * ey
            var dx = 3 * u * u * (c1x - sx) + 6 * u * t * (c2x - c1x) + 3 * t * t * (ex - c2x)
            var dy = 3 * u * u * (c1y - sy) + 6 * u * t * (c2y - c1y) + 3 * t * t * (ey - c2y)
            val length = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
            dx /= length; dy /= length
            val half = (start + (end - start) * t) / 2
            left.add(px - dy * half to py + dx * half)
            right.add(px + dy * half to py - dx * half)
        }
        fill.color = if (adopted) barkLight else bark
        canvas.drawPath(Path().apply {
            moveTo(left[0].first, left[0].second)
            left.drop(1).forEach { lineTo(it.first, it.second) }
            right.asReversed().forEach { lineTo(it.first, it.second) }
            close()
        }, fill)
        canvas.drawCircle(sx, sy, start / 2, fill)
        val spine = Path().apply { moveTo(sx, sy); cubicTo(c1x, c1y, c2x, c2y, ex, ey) }
        line.pathEffect = if (adopted) DashPathEffect(floatArrayOf(18f, 14f), 0f) else null
        line.color = when { lineage -> Color.rgb(240, 174, 60); adopted -> barkDark; else -> barkLight }
        line.strokeWidth = if (lineage) max(7f, end * 0.6f) else 3f
        canvas.drawPath(spine, line)
        line.pathEffect = null
    }

    private fun marriages(canvas: Canvas) {
        f.unions.forEach { u ->
            val a = nodes[u.husbandId] ?: return@forEach
            val b = nodes[u.wifeId] ?: return@forEach
            line.pathEffect = null
            line.strokeWidth = 9f
            line.color = when (u.status) {
                Status.MARRIED -> Color.rgb(150, 100, 55)
                Status.DIVORCED -> Color.rgb(170, 70, 70)
                Status.WIDOWED -> Color.rgb(120, 120, 120)
            }
            canvas.drawLine(x(a), y(a), x(b), y(b), line)
        }
    }

    private fun leaf(canvas: Canvas, leaf: Leaf) {
        canvas.save()
        canvas.translate(leaf.x, leaf.y)
        canvas.rotate(leaf.angle)
        canvas.scale(leaf.size * 1.5f, leaf.size * 1.5f)
        fill.color = leaf.color
        canvas.drawPath(leafShape, fill)
        fill.color = Color.argb(90, 240, 250, 200)
        canvas.drawPath(midrib, fill)
        canvas.restore()
    }

    /** Nabq, the fruit of the Sidr tree. */
    private fun fruit(canvas: Canvas, x: Float, y: Float) {
        fill.color = Color.rgb(214, 143, 42); canvas.drawCircle(x, y, 9f, fill)
        fill.color = Color.rgb(248, 204, 96); canvas.drawCircle(x - 2.5f, y - 2.5f, 3.5f, fill)
    }

    private fun shorten(text: String, max: Float): String {
        if (words.measureText(text) <= max) return text
        var cut = text
        while (cut.length > 1 && words.measureText("$cut…") > max) cut = cut.dropLast(1)
        return "$cut…"
    }

    /** At most two lines, split between words. */
    private fun nameLines(name: String, max: Float): List<String> {
        if (words.measureText(name) <= max) return listOf(name)
        val parts = name.split(' ')
        var first = parts[0]
        var used = 1
        while (used < parts.size && words.measureText("$first ${parts[used]}") <= max) first += " " + parts[used++]
        val rest = parts.drop(used).joinToString(" ")
        return if (rest.isEmpty()) listOf(shorten(first, max)) else listOf(shorten(first, max), shorten(rest, max))
    }

    private fun card(canvas: Canvas, p: Person, n: Node, focus: Boolean, depth: Int?) {
        val r = cardOf(n)
        fill.color = Color.argb(55, 20, 40, 10)
        canvas.drawRoundRect(RectF(r.left, r.top + 8f, r.right, r.bottom + 8f), 34f, 34f, fill)
        fill.color = when {
            focus -> Color.rgb(255, 238, 190)
            p.death.isNotEmpty() -> Color.rgb(233, 231, 224)
            else -> Color.rgb(255, 252, 241)
        }
        canvas.drawRoundRect(r, 34f, 34f, fill)
        line.pathEffect = null
        line.strokeWidth = if (focus || depth != null) 7f else 4f
        line.color = when {
            focus || depth != null -> Color.rgb(217, 140, 40)
            p.male -> Color.rgb(62, 108, 148)
            else -> Color.rgb(170, 84, 112)
        }
        canvas.drawRoundRect(r, 34f, 34f, line)

        words.color = Color.rgb(40, 52, 30); words.textSize = 34f; words.isFakeBoldText = true
        val lines = nameLines(p.name, CARD_W - 26f)
        val years = listOf(p.birth.substringBefore('-'), p.death.substringBefore('-')).filter { it.isNotEmpty() }.joinToString(" - ")
        val total = lines.size * 40f + if (years.isNotEmpty()) 32f else 0f
        var baseline = r.centerY() - total / 2 + 31f
        lines.forEach { canvas.drawText(it, r.centerX(), baseline, words); baseline += 40f }
        if (years.isNotEmpty()) {
            words.textSize = 25f; words.isFakeBoldText = false; words.color = Color.rgb(100, 106, 88)
            canvas.drawText(years, r.centerX(), baseline - 4f, words)
        }
        if (depth != null) {
            words.textSize = 24f; words.isFakeBoldText = true
            val text = badge(depth, p.male)
            val half = words.measureText(text) / 2 + 18f
            fill.color = Color.rgb(217, 140, 40)
            canvas.drawRoundRect(RectF(r.centerX() - half, r.top - 22f, r.centerX() + half, r.top + 16f), 19f, 19f, fill)
            words.color = Color.WHITE
            canvas.drawText(text, r.centerX(), r.top + 5f, words)
        }
    }
}
