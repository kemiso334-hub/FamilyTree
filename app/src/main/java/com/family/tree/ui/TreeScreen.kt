package com.family.tree.ui

import android.graphics.RectF
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.family.tree.R
import com.family.tree.domain.Family
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val context = LocalContext.current
    val tree = remember(f) { treeRenderer(context, f) }
    var focus by remember(start, f) {
        mutableLongStateOf(if (f.byId.containsKey(start)) start else f.people.firstOrNull()?.id ?: 0L)
    }
    var scale by remember { mutableFloatStateOf(0.5f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    /** Shows the whole tree; very large trees open on the selected person instead. */
    fun fit() {
        if (size.width == 0 || tree.isEmpty) return
        val area = tree.bounds
        val whole = minOf(size.width / area.width(), size.height / area.height())
        scale = whole.coerceIn(0.28f, 1.2f)
        val at = if (whole >= 0.28f) area.centerX() to area.centerY()
            else tree.centreOf(focus) ?: (area.centerX() to area.centerY())
        pan = Offset(size.width / 2f - at.first * scale, size.height / 2f - at.second * scale)
    }

    LaunchedEffect(size, tree) { fit() }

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
            TextButton({ fit() }) { Text(stringResource(R.string.reset_view)) }
        }
        Canvas(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
                .pointerInput(Unit) {
                    detectTransformGestures { c, move, zoom, _ ->
                        val next = (scale * zoom).coerceIn(0.05f, 3f)
                        pan = c - (c - pan) * (next / scale) + move
                        scale = next
                    }
                }
                .pointerInput(tree) {
                    detectTapGestures { tap ->
                        val at = (tap - pan) / scale
                        tree.hit(at.x, at.y)?.let { if (it == focus) open(it) else focus = it }
                    }
                }
        ) {
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                val visible = RectF(-pan.x / scale, -pan.y / scale,
                    (this.size.width - pan.x) / scale, (this.size.height - pan.y) / scale)
                canvas.save()
                canvas.translate(pan.x, pan.y)
                canvas.scale(scale, scale)
                tree.draw(canvas, focus, visible)
                canvas.restore()
            }
        }
    }
}
