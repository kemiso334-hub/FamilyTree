package com.family.tree.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.family.tree.R
import kotlinx.coroutines.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.family.tree.domain.*

private const val W = 300f
private const val H = 120f

@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val nodes = remember(f) { layout(f).associateBy { it.id } }
    fun pos(id: Long) = nodes.getValue(id).let { Offset(it.column * (W + 60), it.generation * (H + 140)) }
    var focus by remember { mutableLongStateOf(start) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labels = remember(f, colors) {
        f.people.associate { it.id to measurer.measure(it.name, TextStyle(color = colors.onSurface, fontSize = 14.sp),
            TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = W.toInt() - 20)) }
    }
    fun center() = Offset(size.width / 2f, size.height / 2f)
    LaunchedEffect(focus, size, nodes) { if (focus in nodes) pan = center() - (pos(focus) + Offset(W / 2, H / 2)) * scale }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveTree(context, f, uri) }.isSuccess }
            Toast.makeText(context, if (ok) R.string.done else R.string.failed, Toast.LENGTH_SHORT).show()
        }
    }
    Column {
    TextButton({ save.launch("tree.png") }) { Text(stringResource(R.string.image)) }
    Canvas(Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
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
                nodes.keys.firstOrNull { Rect(pos(it), Size(W, H)).contains(at) }?.let { if (it == focus) open(it) else focus = it }
            }
        }) {
        withTransform({ translate(pan.x, pan.y); scale(scale, scale, Offset.Zero) }) {
            // Botanical genealogy: every parent-child relation is drawn as a curved branch.
            // This remains a graph, so cousin-marriages and multiple parent paths are preserved.
            val branchColor = androidx.compose.ui.graphics.Color(0xFF668B55)
            val trunkColor = androidx.compose.ui.graphics.Color(0xFF79543A)
            val validLinks = f.links.filter { it.parentId in nodes && it.childId in nodes }
            val rootX = W / 2f // column 0 is the centered trunk; branches extend left and right
            val topY = (nodes.values.minOfOrNull { it.generation } ?: 0) * (H + 140) + H + 24
            val bottomY = (nodes.values.maxOfOrNull { it.generation } ?: 0) * (H + 140) + H + 80
            val trunk = Path().apply {
                moveTo(rootX, topY)
                cubicTo(rootX - 24f, (topY + bottomY) / 3f, rootX + 28f, (topY + bottomY) * 2f / 3f, rootX, bottomY)
            }
            drawPath(trunk, trunkColor.copy(alpha = .78f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 13f, cap = StrokeCap.Round))
            validLinks.forEach { link ->
                val parent = pos(link.parentId) + Offset(W / 2, H)
                val child = pos(link.childId) + Offset(W / 2, 0f)
                val middleY = (parent.y + child.y) / 2f
                val branch = Path().apply {
                    moveTo(parent.x, parent.y)
                    cubicTo(parent.x, middleY, child.x, middleY, child.x, child.y)
                }
                drawPath(branch, branchColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f, cap = StrokeCap.Round))
                // Small leaves on each branch make the organic tree motif clear without obscuring links.
                val leafY = middleY
                drawOval(branchColor.copy(alpha = .8f), topLeft = Offset((parent.x + child.x) / 2f - 13f, leafY - 12f), size = Size(26f, 12f))
            }
            f.unions.filter { it.husbandId in nodes && it.wifeId in nodes }.forEach { u ->
                val a = pos(u.husbandId) + Offset(W / 2, H / 2)
                val b = pos(u.wifeId) + Offset(W / 2, H / 2)
                val marriage = Path().apply { moveTo(a.x, a.y); cubicTo(a.x, a.y - 18f, b.x, b.y - 18f, b.x, b.y) }
                drawPath(marriage, androidx.compose.ui.graphics.Color(0xFFB47A45), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, cap = StrokeCap.Round))
            }
            nodes.keys.forEach { id ->
                val at = pos(id)
                val fill = if (id == focus) colors.primaryContainer else androidx.compose.ui.graphics.Color(0xFFE5F0DD)
                drawRoundRect(fill, at, Size(W, H), CornerRadius(42f))
                drawRoundRect(branchColor.copy(alpha = .8f), at, Size(W, H), CornerRadius(42f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                labels[id]?.let { drawText(it, topLeft = at + Offset((W - it.size.width) / 2, (H - it.size.height) / 2)) }
            }
        }
    }
    }
}
