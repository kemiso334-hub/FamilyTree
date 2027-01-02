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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.family.tree.R
import com.family.tree.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2

private const val W = 250f
private const val H = 176f
private const val GAP_X = 64f
private const val GAP_Y = 260f

internal fun ancestorDepthMap(f: Family, startId: Long): Map<Long, Int> {
    val depths = linkedMapOf<Long, Int>()
    val queue = ArrayDeque<Pair<Long, Int>>()
    queue.add(startId to 0)
    while (queue.isNotEmpty()) {
        val (cur, d) = queue.removeFirst()
        f.links.filter { it.childId == cur }.forEach { link ->
            if (link.parentId !in depths) {
                depths[link.parentId] = d + 1
                queue.add(link.parentId to d + 1)
            }
        }
    }
    return depths
}

@Composable
internal fun ancestorLabel(depth: Int, male: Boolean): String = when (depth) {
    1 -> stringResource(if (male) R.string.rel_parent_m else R.string.rel_parent_f)
    2 -> stringResource(if (male) R.string.rel_grand_m else R.string.rel_grand_f)
    3 -> stringResource(if (male) R.string.rel_great_grand_m else R.string.rel_great_grand_f)
    4 -> stringResource(if (male) R.string.rel_third_grand_m else R.string.rel_third_grand_f)
    else -> stringResource(if (male) R.string.rel_ancestor_m else R.string.rel_ancestor_f, depth)
}

@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val nodes = remember(f) { layout(f).associateBy { it.id } }
    val maxGen = remember(nodes) { nodes.values.maxOfOrNull { it.generation } ?: 0 }
    fun pos(id: Long) = nodes[id]?.let {
        Offset(it.column * (W + GAP_X), (maxGen - it.generation) * (H + GAP_Y))
    } ?: Offset.Zero

    var focus by remember(start, nodes) {
        mutableLongStateOf(if (start in nodes) start else nodes.keys.firstOrNull() ?: 0L)
    }
    val ancestorDepths = remember(f, focus) { ancestorDepthMap(f, focus) }
    // stringResource is composable, so resolve the badge texts outside the Canvas
    val badgeLabels = ancestorDepths.mapValues { (id, d) -> ancestorLabel(d, f.byId[id]?.male ?: true) }
    var scale by remember { mutableFloatStateOf(0.85f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()

    val labels = remember(f, colors) {
        f.people.associate { p ->
            val years = listOf(p.birth.substringBefore('-'), p.death.substringBefore('-')).filter { it.isNotEmpty() }.joinToString(" - ")
            val display = if (years.isNotEmpty()) "${p.name}\n$years" else p.name
            p.id to measurer.measure(
                display,
                TextStyle(color = Color(0xFF1F2D1E), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                TextOverflow.Ellipsis,
                maxLines = 3,
                constraints = Constraints(maxWidth = W.toInt() - 24)
            )
        }
    }

    fun center() = Offset(size.width / 2f, size.height / 2f)
    fun recenter(targetId: Long = focus, resetScale: Boolean = false) {
        if (resetScale) scale = 0.85f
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
            TextButton({ savePdf.launch("family_tree.pdf") }) { Text(stringResource(R.string.export_pdf)) }
            TextButton({ recenter(start, resetScale = true) }) { Text(stringResource(R.string.reset_view)) }
        }
        Canvas(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
                .pointerInput(Unit) {
                    detectTransformGestures { c, move, zoom, _ ->
                        val safeScale = if (scale <= 0.001f) 0.85f else scale
                        val next = (safeScale * zoom).coerceIn(0.10f, 3f)
                        val ratio = if (safeScale > 0f) next / safeScale else 1f
                        pan = c - (c - pan) * ratio + move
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
                val ancestorColor = Color(0xFFD9822B)
                val branchDark = Color(0xFF4F6F3E)
                val branchMid = Color(0xFF6B8E53)
                val leafLight = Color(0xFF8FB876)

                // Root base anchor under the lowest generation node(s)
                val rootNode = nodes.values.minByOrNull { it.generation }
                if (rootNode != null) {
                    val rPos = pos(rootNode.id)
                    val rx = rPos.x + W / 2f
                    val ry = rPos.y + H
                    drawLine(
                        color = Color(0xFF6B472E),
                        start = Offset(rx, ry),
                        end = Offset(rx, ry + 56f),
                        strokeWidth = 18f,
                        cap = StrokeCap.Round
                    )
                    listOf(-1f, -0.45f, 0.45f, 1f).forEach { dir ->
                        val rp = Path().apply {
                            moveTo(rx, ry + 48f)
                            quadraticTo(rx + dir * 55f, ry + 78f, rx + dir * 105f, ry + 104f)
                        }
                        drawPath(rp, Color(0xFF5D3D27), style = Stroke(width = 11f, cap = StrokeCap.Round))
                    }
                }

                // Parent (bottom) -> Child (top) clean orthogonal-curved connectors
                val validLinks = f.links.filter { nodes.containsKey(it.parentId) && nodes.containsKey(it.childId) }
                validLinks.forEach { link ->
                    val onLineage = (link.parentId in ancestorDepths || link.parentId == focus) &&
                        (link.childId in ancestorDepths || link.childId == focus)
                    val parent = pos(link.parentId) + Offset(W / 2f, 0f)
                    val child = pos(link.childId) + Offset(W / 2f, H)
                    val midY = (parent.y + child.y) / 2f

                    val connector = Path().apply {
                        moveTo(parent.x, parent.y)
                        cubicTo(parent.x, midY, child.x, midY, child.x, child.y)
                    }
                    val alpha = if (focus == 0L || onLineage) 0.95f else 0.25f
                    val strokeColor = if (onLineage) ancestorColor else branchDark
                    val thickness = if (onLineage) 8.5f else 4.2f
                    val stroke = if (link.adopted) {
                        Stroke(width = thickness, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
                    } else {
                        Stroke(width = thickness, cap = StrokeCap.Round)
                    }
                    drawPath(connector, strokeColor.copy(alpha = alpha), style = stroke)

                    // Small directional arrowhead entering child bottom
                    val angle = atan2(child.y - midY, child.x - child.x) * (180f / PI.toFloat())
                    withTransform({
                        translate(child.x, child.y)
                        rotate(angle + 90f, Offset.Zero)
                    }) {
                        val tri = Path().apply { moveTo(0f, -9f); lineTo(-6f, 4f); lineTo(6f, 4f); close() }
                        drawPath(tri, strokeColor.copy(alpha = alpha))
                    }

                    // Paired leaves along branch
                    val midPt = Offset((parent.x + child.x) / 2f, midY)
                    for (side in listOf(-1f, 1f)) {
                        withTransform({
                            translate(midPt.x, midPt.y)
                            rotate(side * 38f, Offset.Zero)
                        }) {
                            val leafPath = Path().apply {
                                moveTo(0f, 0f); quadraticBezierTo(11f, -9f, 22f, 0f); quadraticBezierTo(11f, 9f, 0f, 0f); close()
                            }
                            drawPath(
                                leafPath,
                                (if (onLineage) Color(0xFFF2B866) else if (side > 0) branchMid else leafLight).copy(alpha = alpha)
                            )
                        }
                    }
                }

                // Unions (marriages)
                f.unions.filter { nodes.containsKey(it.husbandId) && nodes.containsKey(it.wifeId) }.forEach { u ->
                    val a = pos(u.husbandId) + Offset(W / 2f, H / 2f)
                    val b = pos(u.wifeId) + Offset(W / 2f, H / 2f)
                    val mColor = when (u.status) {
                        Status.MARRIED -> Color(0xFFB47A45)
                        Status.DIVORCED -> Color(0xFFA64B4B)
                        Status.WIDOWED -> Color(0xFF6E6E6E)
                    }
                    drawLine(mColor, a, b, strokeWidth = 4.5f, cap = StrokeCap.Round)
                }

                // Person cards + lineage depth tags
                nodes.keys.forEach { id ->
                    val at = pos(id)
                    val isFocus = id == focus
                    val depth = ancestorDepths[id]
                    val isAncestor = depth != null
                    val cardAlpha = if (isFocus || isAncestor) 1f else 0.72f

                    val fill = when {
                        isFocus -> Color(0xFFC8E6B8)
                        isAncestor -> Color(0xFFFFE0B2)
                        else -> Color(0xFFF5F8F0)
                    }
                    val borderC = when {
                        isFocus -> Color(0xFF25541C)
                        isAncestor -> ancestorColor
                        else -> branchDark
                    }
                    drawRoundRect(Color(0x22000000), at + Offset(0f, 6f), Size(W, H), CornerRadius(28f))
                    drawRoundRect(fill.copy(alpha = cardAlpha), at, Size(W, H), CornerRadius(28f))
                    drawRoundRect(
                        borderC.copy(alpha = cardAlpha),
                        at,
                        Size(W, H),
                        CornerRadius(28f),
                        style = Stroke(width = if (isFocus || isAncestor) 4.5f else 2f)
                    )
                    labels[id]?.let {
                        drawText(it, topLeft = at + Offset((W - it.size.width) / 2f, (H - it.size.height) / 2f))
                    }
                    if (depth != null) {
                        val badgeW = 92f
                        val badgeH = 28f
                        val badgeTopLeft = Offset(at.x + W - badgeW - 10f, at.y - badgeH / 2f)
                        drawRoundRect(ancestorColor, badgeTopLeft, Size(badgeW, badgeH), CornerRadius(14f))
                        val badgeText = runCatching {
                            measurer.measure(
                                badgeLabels[id].orEmpty(),
                                TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            )
                        }.getOrNull()
                        badgeText?.let {
                            drawText(
                                it,
                                topLeft = badgeTopLeft + Offset((badgeW - it.size.width) / 2f, (badgeH - it.size.height) / 2f)
                            )
                        }
                    }
                }
            }
        }
    }
}
