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

private const val W = 230f
private const val H = 104f
private const val GAP_X = 28f   // Tighter horizontal spacing so the tree looks tall & stately
private const val GAP_Y = 230f  // Taller vertical rise between generations

@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val nodes = remember(f) { layout(f).associateBy { it.id } }
    val maxGen = remember(nodes) { nodes.values.maxOfOrNull { it.generation } ?: 0 }
    fun pos(id: Long) = nodes.getValue(id).let {
        Offset(it.column * (W + GAP_X), (maxGen - it.generation) * (H + GAP_Y))
    }

    var focus by remember { mutableLongStateOf(start) }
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
                TextStyle(color = Color(0xFF233022), fontSize = 13.sp, lineHeight = 16.sp),
                TextOverflow.Ellipsis,
                maxLines = 3,
                constraints = Constraints(maxWidth = W.toInt() - 22)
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
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveTree(context, f, uri) }.isSuccess }
            Toast.makeText(context, if (ok) R.string.done else R.string.failed, Toast.LENGTH_SHORT).show()
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton({ save.launch("tree_4k.png") }) { Text(stringResource(R.string.image)) }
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
                val bottomY = maxGen * (H + GAP_Y) + H + 110f

                // Soft painted foliage canopy halo behind the upper generations
                val canopyCenter = Offset(
                    nodes.values.map { pos(it.id).x + W / 2f }.average().toFloat().takeIf { !it.isNaN() } ?: rootX,
                    (topY + bottomY * 0.48f) * 0.5f
                )
                val minX = nodes.values.minOfOrNull { pos(it.id).x } ?: 0f
                val maxX = nodes.values.maxOfOrNull { pos(it.id).x + W } ?: W
                val canopyW = (maxX - minX + 260f).coerceAtLeast(480f)
                val canopyH = (bottomY - topY).coerceAtLeast(520f)
                val canopyOffsets = listOf(
                    Offset(0f, -canopyH * 0.08f) to Size(canopyW * 0.85f, canopyH * 0.62f),
                    Offset(-canopyW * 0.22f, canopyH * 0.02f) to Size(canopyW * 0.62f, canopyH * 0.52f),
                    Offset(canopyW * 0.22f, canopyH * 0.02f) to Size(canopyW * 0.62f, canopyH * 0.52f)
                )
                canopyOffsets.forEachIndexed { idx, (off, sz) ->
                    drawOval(
                        color = if (idx == 0) Color(0x308FB876) else Color(0x2878A45F),
                        topLeft = canopyCenter + off - Offset(sz.width / 2f, sz.height / 2f),
                        size = sz
                    )
                }

                // Organic tapered trunk ascending from root at bottom
                val trunkDark = Color(0xFF5D3D27)
                val trunkMid = Color(0xFF7B5437)
                val trunkLight = Color(0xFF966C49)
                val baseHalf = 44f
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

                // Deep flared organic roots anchoring the tree
                val rootDefs = listOf(
                    Triple(-1f, 1.0f, 18f),
                    Triple(-0.65f, 0.72f, 13f),
                    Triple(0.0f, 0.45f, 11f),
                    Triple(0.65f, 0.72f, 13f),
                    Triple(1f, 1.0f, 18f)
                )
                rootDefs.forEach { (dir, reach, thickness) ->
                    val endX = rootX + dir * 210f * reach
                    val endY = bottomY + 85f * reach
                    val rootPath = Path().apply {
                        moveTo(rootX + dir * 24f, bottomY - 18f)
                        cubicTo(
                            rootX + dir * 95f * reach, bottomY + 18f,
                            rootX + dir * 135f * reach, bottomY + 46f * reach,
                            endX, endY
                        )
                    }
                    drawPath(rootPath, trunkDark.copy(alpha = 0.88f), style = Stroke(width = thickness, cap = StrokeCap.Round))
                    drawPath(rootPath, trunkLight.copy(alpha = 0.35f), style = Stroke(width = thickness * 0.35f, cap = StrokeCap.Round))
                }

                // Parent (bottom) -> Child (top) tapered organic branches with leaves
                val branchDark = Color(0xFF4F6F3E)
                val branchMid = Color(0xFF6B8E53)
                val leafLight = Color(0xFF8FB876)
                val validLinks = f.links.filter { it.parentId in nodes && it.childId in nodes }
                validLinks.forEach { link ->
                    val pGen = nodes.getValue(link.parentId).generation
                    val thickness = (12f - pGen * 1.4f).coerceAtLeast(4.5f)
                    val parent = pos(link.parentId) + Offset(W / 2f, 8f)
                    val child = pos(link.childId) + Offset(W / 2f, H - 8f)
                    val ctrl1 = Offset(parent.x, parent.y - (parent.y - child.y) * 0.55f)
                    val ctrl2 = Offset(child.x, child.y + (parent.y - child.y) * 0.35f)
                    val branch = Path().apply {
                        moveTo(parent.x, parent.y)
                        cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, child.x, child.y)
                    }
                    val stroke = if (link.adopted) {
                        Stroke(width = thickness, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
                    } else {
                        Stroke(width = thickness, cap = StrokeCap.Round)
                    }
                    drawPath(branch, branchDark.copy(alpha = 0.9f), style = stroke)
                    if (!link.adopted) {
                        drawPath(branch, branchMid.copy(alpha = 0.65f), style = Stroke(width = thickness * 0.45f, cap = StrokeCap.Round))
                    }

                    // Draw small paired leaves along the branch
                    val mid = Offset((parent.x + child.x) / 2f, (parent.y + child.y) / 2f)
                    val angle = atan2(child.y - parent.y, child.x - parent.x) * (180f / PI.toFloat())
                    for (side in listOf(-1f, 1f)) {
                        withTransform({
                            translate(mid.x, mid.y)
                            rotate(angle + side * 42f, Offset.Zero)
                        }) {
                            val leafPath = Path().apply {
                                moveTo(0f, 0f)
                                quadraticBezierTo(12f, -10f, 26f, 0f)
                                quadraticBezierTo(12f, 10f, 0f, 0f)
                                close()
                            }
                            drawPath(leafPath, if (side > 0) branchMid else leafLight)
                        }
                    }
                }

                // Unions (marriages) with status styling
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

                // Person cards shaped like soft botanical leaf plaques
                nodes.keys.forEach { id ->
                    val at = pos(id)
                    val fill = if (id == focus) Color(0xFFD0E7C0) else Color(0xFFF3F7EC)
                    val borderC = if (id == focus) Color(0xFF3E6330) else branchDark
                    // Subtle drop shadow
                    drawRoundRect(Color(0x1E000000), at + Offset(0f, 6f), Size(W, H), CornerRadius(32f))
                    drawRoundRect(fill, at, Size(W, H), CornerRadius(32f))
                    drawRoundRect(borderC.copy(alpha = .9f), at, Size(W, H), CornerRadius(32f), style = Stroke(width = if (id == focus) 3.5f else 2f))
                    labels[id]?.let {
                        drawText(it, topLeft = at + Offset((W - it.size.width) / 2f, (H - it.size.height) / 2f))
                    }
                }
            }
        }
    }
}
