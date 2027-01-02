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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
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

private const val W = 300f
private const val H = 128f
private const val GAP_X = 60f
private const val GAP_Y = 140f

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
                TextStyle(color = colors.onSurface, fontSize = 14.sp, lineHeight = 18.sp),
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
                        val next = (scale * zoom).coerceIn(0.15f, 3f)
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
                val branchColor = Color(0xFF668B55)
                val trunkColor = Color(0xFF79543A)
                val rootX = W / 2f
                val topY = H / 2f
                val bottomY = maxGen * (H + GAP_Y) + H + 90f

                // Main trunk ascending from root at the bottom toward descendants above
                val trunk = Path().apply {
                    moveTo(rootX, bottomY)
                    cubicTo(
                        rootX - 24f, (topY + bottomY) * 2f / 3f,
                        rootX + 28f, (topY + bottomY) / 3f,
                        rootX, topY
                    )
                }
                drawPath(trunk, trunkColor.copy(alpha = .78f), style = Stroke(width = 13f, cap = StrokeCap.Round))

                // Botanical roots flaring below the oldest generation
                val leftRoot = Path().apply {
                    moveTo(rootX, bottomY - 12f)
                    cubicTo(rootX - 40f, bottomY + 18f, rootX - 90f, bottomY + 28f, rootX - 140f, bottomY + 46f)
                }
                val rightRoot = Path().apply {
                    moveTo(rootX, bottomY - 12f)
                    cubicTo(rootX + 40f, bottomY + 18f, rootX + 90f, bottomY + 28f, rootX + 140f, bottomY + 46f)
                }
                drawPath(leftRoot, trunkColor.copy(alpha = .72f), style = Stroke(width = 8f, cap = StrokeCap.Round))
                drawPath(rightRoot, trunkColor.copy(alpha = .72f), style = Stroke(width = 8f, cap = StrokeCap.Round))

                // Parent (bottom) -> Child (top) branches
                val validLinks = f.links.filter { it.parentId in nodes && it.childId in nodes }
                validLinks.forEach { link ->
                    val parent = pos(link.parentId) + Offset(W / 2f, 0f)
                    val child = pos(link.childId) + Offset(W / 2f, H)
                    val middleY = (parent.y + child.y) / 2f
                    val branch = Path().apply {
                        moveTo(parent.x, parent.y)
                        cubicTo(parent.x, middleY, child.x, middleY, child.x, child.y)
                    }
                    val stroke = if (link.adopted) {
                        Stroke(width = 5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
                    } else {
                        Stroke(width = 5f, cap = StrokeCap.Round)
                    }
                    drawPath(branch, branchColor, style = stroke)
                    drawOval(
                        branchColor.copy(alpha = .8f),
                        topLeft = Offset((parent.x + child.x) / 2f - 13f, middleY - 12f),
                        size = Size(26f, 12f)
                    )
                }

                // Unions (marriages) with status styling
                f.unions.filter { it.husbandId in nodes && it.wifeId in nodes }.forEach { u ->
                    val a = pos(u.husbandId) + Offset(W / 2f, H / 2f)
                    val b = pos(u.wifeId) + Offset(W / 2f, H / 2f)
                    val marriage = Path().apply {
                        moveTo(a.x, a.y)
                        cubicTo(a.x, a.y - 18f, b.x, b.y - 18f, b.x, b.y)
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

                // Person cards
                nodes.keys.forEach { id ->
                    val at = pos(id)
                    val fill = if (id == focus) colors.primaryContainer else Color(0xFFE5F0DD)
                    drawRoundRect(fill, at, Size(W, H), CornerRadius(42f))
                    drawRoundRect(branchColor.copy(alpha = .85f), at, Size(W, H), CornerRadius(42f), style = Stroke(width = 2.5f))
                    labels[id]?.let {
                        drawText(it, topLeft = at + Offset((W - it.size.width) / 2f, (H - it.size.height) / 2f))
                    }
                }
            }
        }
    }
}
