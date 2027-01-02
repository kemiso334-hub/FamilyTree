package com.family.tree.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.family.tree.R
import com.family.tree.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2

private const val W = 240f
private const val H = 112f
private const val GAP_X = 48f
private const val GAP_Y = 320f // Extra vertical rise so branches separate clearly

internal fun ancestorChain(f: Family, startId: Long): Set<Long> {
    val result = linkedSetOf<Long>()
    val queue = ArrayDeque<Long>()
    queue.add(startId)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        f.links.filter { it.childId == cur }.forEach { link ->
            if (result.add(link.parentId)) queue.add(link.parentId)
        }
    }
    return result
}

@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val nodes = remember(f) { layout(f).associateBy { it.id } }
    val maxGen = remember(nodes) { nodes.values.maxOfOrNull { it.generation } ?: 0 }
    fun pos(id: Long) = nodes.getValue(id).let {
        Offset(it.column * (W + GAP_X), (maxGen - it.generation) * (H + GAP_Y))
    }

    var focus by remember { mutableLongStateOf(start) }
    val ancestors = remember(f, focus) { ancestorChain(f, focus) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()

    val labels = remember(f, colors) {
        f.people.associate { p ->
            val years = listOf(p.birth.take(4), p.death.take(4)).filter { it.isNotEmpty() }.joinToString(" - ")
            val display = if (years.isNotEmpty()) "${p.name}\n$years" else p.name
            p.id to measurer.measure(
                display,
                TextStyle(color = Color(0xFF1F2D1E), fontSize = 13.sp, lineHeight = 16.sp),
                TextOverflow.Ellipsis,
                maxLines = 3,
                constraints = Constraints(maxWidth = W.toInt() - 24)
            )
        }
    }

    fun center() = Offset(size.width / 2f, size.height / 2f)
    fun recenter(targetId: Long = focus, resetScale: Boolean = false) {
        if (resetScale) scale = 1f
        if (targetId in nodes) {
            pan = center() - (pos(targetId) + Offset(W / 2f, H / 2f)) * scale
        }
    }

    LaunchedEffect(focus, size, nodes) { recenter(focus, resetScale = false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveTree(context, f, uri, focus) }.isSuccess }
            Toast.makeText(context, if (ok) R.string.done else R.string.failed, Toast.LENGTH_SHORT).show()
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveTreePdf(context, f, uri, focus) }.isSuccess }
            Toast.makeText(context, if (ok) R.string.done else R.string.failed, Toast.LENGTH_SHORT).show()
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton({ savePng.launch("tree_4k.png") }) { Text(stringResource(R.string.image)) }
            TextButton({ savePdf.launch("family_tree.pdf") }) { Text("تصدير PDF") }
            TextButton({ recenter(start, resetScale = true) }) { Text("إعادة الضبط") }
        }
        Canvas(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
                .pointerInput(Unit) {
                    detectTransformGestures { c, move, zoom, _ ->
                        val next = (scale * zoom).coerceIn(0.12f, 3f)
                        pan = c - (c - pan) * (next / scale) + move
                        scale = next
                    }
                }
                .pointerInput(nodes) {
                    detectTapGestures { tap ->
                        val at = (tap - pan) / scale
                        nodes.keys.firstOrNull { Rect(pos(it), Size(W, H)).contains(at) }?.let {
                            if (it == focus) open(it) else focus = it
                        }
                    }
                }
        ) {
            withTransform({ translate(pan.x, pan.y); scale(scale, scale, Offset.Zero) }) {
                val rootX = W / 2f
                val topY = 0f
                val bottomY = maxGen * (H + GAP_Y) + H + 130f

                // Soft foliage canopy behind upper generations
                val canopyPaintColor = Color(0x2878A45F)
                val minX = nodes.values.minOfOrNull { pos(it.id).x } ?: 0f
                val maxX = nodes.values.maxOfOrNull { pos(it.id).x + W } ?: W
                val canopyCenterX = ((minX + maxX) / 2f)
                val canopyCenterY = (topY + bottomY * 0.45f) * 0.5f
                drawOval(
                    canopyPaintColor,
                    topLeft = Offset(canopyCenterX - (maxX - minX + 340f) / 2f, canopyCenterY - (bottomY * 0.34f)),
                    size = Size((maxX - minX + 340f).coerceAtLeast(520f), (bottomY * 0.68f).coerceAtLeast(560f))
                )

                // Tapered trunk rising from bottom roots
                val trunkDark = Color(0xFF5D3D27)
                val trunkMid = Color(0xFF7B5437)
                val trunkLight = Color(0xFF966C49)
                val baseHalf = 46f
                val topHalf = 11f
                val trunkShape = Path().apply {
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
                drawPath(
                    trunkShape,
                    brush = Brush.horizontalGradient(
                        listOf(trunkDark, trunkMid, trunkLight, trunkDark),
                        startX = rootX - baseHalf,
                        endX = rootX + baseHalf
                    )
                )

                // Deep flared roots
                listOf(
                    Triple(-1f, 1.0f, 18f), Triple(-0.65f, 0.72f, 13f),
                    Triple(0.0f, 0.45f, 11f), Triple(0.65f, 0.72f, 13f), Triple(1f, 1.0f, 18f)
                ).forEach { (dir, reach, thickness) ->
                    val rootPath = Path().apply {
                        moveTo(rootX + dir * 24f, bottomY - 18f)
                        cubicTo(
                            rootX + dir * 95f * reach, bottomY + 18f,
                            rootX + dir * 135f * reach, bottomY + 46f * reach,
                            rootX + dir * 210f * reach, bottomY + 85f * reach
                        )
                    }
                    drawPath(rootPath, trunkDark.copy(alpha = 0.88f), style = Stroke(width = thickness, cap = StrokeCap.Round))
                }

                // Parent (bottom) -> Child (top) branches with lineage highlighting
                val ancestorColor = Color(0xFFD9822B)
                val branchDark = Color(0xFF4F6F3E)
                val branchMid = Color(0xFF6B8E53)
                val leafLight = Color(0xFF8FB876)

                val validLinks = f.links.filter { it.parentId in nodes && it.childId in nodes }
                validLinks.forEach { link ->
                    val onLineage = (link.parentId in ancestors || link.parentId == focus) &&
                        (link.childId in ancestors || link.childId == focus)
                    val pGen = nodes.getValue(link.parentId).generation
                    val thickness = if (onLineage) 10f else (10f - pGen * 1.1f).coerceAtLeast(4.5f)
                    val parent = pos(link.parentId) + Offset(W / 2f, 6f)
                    val child = pos(link.childId) + Offset(W / 2f, H - 6f)

                    // Offset horizontal control slightly per child index to reduce visual tangling
                    val spread = ((link.childId % 3L) - 1L) * 26f
                    val ctrl1 = Offset(parent.x + spread, parent.y - (parent.y - child.y) * 0.62f)
                    val ctrl2 = Offset(child.x - spread * 0.5f, child.y + (parent.y - child.y) * 0.28f)
                    val branch = Path().apply {
                        moveTo(parent.x, parent.y)
                        cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, child.x, child.y)
                    }
                    val strokeColor = if (onLineage) ancestorColor else branchDark.copy(alpha = 0.88f)
                    val stroke = if (link.adopted) {
                        Stroke(width = thickness, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
                    } else {
                        Stroke(width = thickness, cap = StrokeCap.Round)
                    }
                    drawPath(branch, strokeColor, style = stroke)

                    // Small directional marker near child card bottom so parent->child is obvious
                    val angle = atan2(child.y - ctrl2.y, child.x - ctrl2.x) * (180f / PI.toFloat())
                    withTransform({
                        translate(child.x, child.y)
                        rotate(angle + 90f, Offset.Zero)
                    }) {
                        val tri = Path().apply {
                            moveTo(0f, -10f); lineTo(-7f, 4f); lineTo(7f, 4f); close()
                        }
                        drawPath(tri, strokeColor)
                    }

                    // Paired leaves on branch
                    val mid = Offset((parent.x + child.x) / 2f, (parent.y + child.y) / 2f)
                    for (side in listOf(-1f, 1f)) {
                        withTransform({
                            translate(mid.x, mid.y)
                            rotate(angle + side * 42f, Offset.Zero)
                        }) {
                            val leafPath = Path().apply {
                                moveTo(0f, 0f); quadraticBezierTo(12f, -10f, 26f, 0f); quadraticBezierTo(12f, 10f, 0f, 0f); close()
                            }
                            drawPath(leafPath, if (onLineage) Color(0xFFF2B866) else if (side > 0) branchMid else leafLight)
                        }
                    }
                }

                // Unions (marriages)
                f.unions.filter { it.husbandId in nodes && it.wifeId in nodes }.forEach { u ->
                    val a = pos(u.husbandId) + Offset(W / 2f, H / 2f)
                    val b = pos(u.wifeId) + Offset(W / 2f, H / 2f)
                    val marriage = Path().apply {
                        moveTo(a.x, a.y)
                        cubicTo(a.x, a.y - 22f, b.x, b.y - 22f, b.x, b.y)
                    }
                    val mColor = when (u.status) {
                        Status.MARRIED -> Color(0xFFB47A45)
                        Status.DIVORCED -> Color(0xFFA64B4B)
                        Status.WIDOWED -> Color(0xFF6E6E6E)
                    }
                    val mStroke = if (u.status == Status.MARRIED) {
                        Stroke(width = 4f, cap = StrokeCap.Round)
                    } else {
                        Stroke(width = 4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                    }
                    drawPath(marriage, mColor, style = mStroke)
                }

                // Person cards with distinct highlight for selected person & full ancestor chain
                nodes.keys.forEach { id ->
                    val at = pos(id)
                    val isFocus = id == focus
                    val isAncestor = id in ancestors
                    val fill = when {
                        isFocus -> Color(0xFFD0E7C0)
                        isAncestor -> Color(0xFFFFE6C2)
                        else -> Color(0xFFF3F7EC)
                    }
                    val borderC = when {
                        isFocus -> Color(0xFF2F5E24)
                        isAncestor -> ancestorColor
                        else -> branchDark
                    }
                    drawRoundRect(Color(0x1E000000), at + Offset(0f, 6f), Size(W, H), CornerRadius(32f))
                    drawRoundRect(fill, at, Size(W, H), CornerRadius(32f))
                    drawRoundRect(
                        borderC.copy(alpha = 0.95f),
                        at,
                        Size(W, H),
                        CornerRadius(32f),
                        style = Stroke(width = if (isFocus || isAncestor) 4f else 2f)
                    )
                    labels[id]?.let {
                        drawText(it, topLeft = at + Offset((W - it.size.width) / 2f, (H - it.size.height) / 2f))
                    }
                }
            }
        }
    }
}
