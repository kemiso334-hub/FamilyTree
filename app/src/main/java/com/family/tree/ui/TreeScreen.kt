package com.family.tree.ui

import android.graphics.Bitmap
import android.graphics.RectF
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.family.tree.R
import com.family.tree.domain.Family
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** A rendered piece of the tree: [area] is where it belongs in the drawing. */
private class Picture(val bitmap: Bitmap, val area: RectF, val scale: Float, val focus: Long)

private fun picture(tree: TreeRenderer, focus: Long, area: RectF, scale: Float): Picture {
    val bitmap = Bitmap.createBitmap(
        (area.width() * scale).toInt().coerceAtLeast(1),
        (area.height() * scale).toInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    )
    val canvas = android.graphics.Canvas(bitmap)
    canvas.scale(scale, scale)
    canvas.translate(-area.left, -area.top)
    tree.draw(canvas, focus, area)
    return Picture(bitmap, area, scale, focus)
}

/*
 * Moving and zooming never redraws the tree: it only moves ready-made pictures, so it stays
 * smooth however detailed the drawing is. A sharp picture of the visible part is prepared
 * in the background once the fingers rest.
 */
@Composable
fun TreeScreen(f: Family, start: Long, open: (Long) -> Unit) {
    val context = LocalContext.current
    val tree = remember(f) { treeRenderer(context, f) }
    var focus by rememberSaveable(start) {
        mutableLongStateOf(if (f.byId.containsKey(start)) start else f.people.firstOrNull()?.id ?: 0L)
    }
    // saved, so coming back from a person's page keeps the same view; 0 = not placed yet
    var scale by rememberSaveable { mutableFloatStateOf(0f) }
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var whole by remember(tree) { mutableStateOf<Picture?>(null) }
    var sharp by remember(tree) { mutableStateOf<Picture?>(null) }
    var motion by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun fitScale() = minOf(size.width / tree.bounds.width(), size.height / tree.bounds.height())
    fun place(newScale: Float, worldX: Float, worldY: Float) {
        scale = newScale
        panX = size.width / 2f - worldX * newScale
        panY = size.height / 2f - worldY * newScale
    }
    /** Glides to a new zoom and centre. */
    fun moveTo(newScale: Float, worldX: Float, worldY: Float) {
        motion?.cancel()
        val fromScale = scale
        val fromX = (size.width / 2f - panX) / fromScale
        val fromY = (size.height / 2f - panY) / fromScale
        motion = scope.launch {
            animate(0f, 1f, animationSpec = tween(450)) { t, _ ->
                place(fromScale + (newScale - fromScale) * t, fromX + (worldX - fromX) * t, fromY + (worldY - fromY) * t)
            }
        }
    }
    fun fit() {
        if (size.width == 0 || tree.isEmpty) return
        moveTo(fitScale().coerceAtMost(1.2f), tree.bounds.centerX(), tree.bounds.centerY())
    }

    LaunchedEffect(size, tree) {
        if (scale == 0f && size.width > 0 && !tree.isEmpty)
            place(fitScale().coerceAtMost(1.2f), tree.bounds.centerX(), tree.bounds.centerY())
    }
    // the whole tree at a modest resolution: always available while moving
    LaunchedEffect(tree, focus) {
        if (!tree.isEmpty) whole = withContext(Dispatchers.Default) {
            val area = tree.bounds
            picture(tree, focus, area, minOf(1f, 2560f / maxOf(area.width(), area.height())))
        }
    }
    // then the visible part at full resolution, when the view stops changing
    LaunchedEffect(tree, focus) {
        snapshotFlow { listOf(scale, panX, panY, size.width.toFloat(), size.height.toFloat()) }.collectLatest { view ->
            val (s, x, y, w, h) = view
            if (s <= 0f || w <= 0f || tree.isEmpty) return@collectLatest
            delay(160)
            val area = RectF(-x / s, -y / s, (w - x) / s, (h - y) / s)
            sharp = withContext(Dispatchers.Default) { picture(tree, focus, area, s) }
        }
    }

    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            Toast.makeText(context, R.string.saving, Toast.LENGTH_SHORT).show()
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
            TextButton({ savePng.launch("family_tree.png") }) { Text(stringResource(R.string.image)) }
            TextButton({ savePdf.launch("family_tree.pdf") }) { Text(stringResource(R.string.export_pdf)) }
            TextButton({ fit() }) { Text(stringResource(R.string.reset_view)) }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
                    .pointerInput(tree) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            motion?.cancel() // a finger stops any gliding
                            val tracker = VelocityTracker()
                            var travelled = Offset.Zero
                            var zoomed = 1f
                            var moving = false
                            var pinched = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) pinched = true
                                val zoom = event.calculateZoom()
                                val move = event.calculatePan()
                                if (!moving) {
                                    travelled += move
                                    zoomed *= zoom
                                    moving = travelled.getDistance() > viewConfiguration.touchSlop || abs(1f - zoomed) > 0.02f
                                }
                                if (moving && scale > 0f) {
                                    val centre = event.calculateCentroid(useCurrent = false)
                                    if (zoom != 1f && centre != Offset.Unspecified) {
                                        val next = (scale * zoom).coerceIn(minOf(0.05f, fitScale()), 3f)
                                        val ratio = next / scale
                                        panX = centre.x - (centre.x - panX) * ratio
                                        panY = centre.y - (centre.y - panY) * ratio
                                        scale = next
                                    }
                                    panX += move.x
                                    panY += move.y
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                                event.changes.firstOrNull { it.id == down.id }?.let {
                                    if (it.pressed) tracker.addPosition(it.uptimeMillis, it.position)
                                }
                            } while (event.changes.any { it.pressed })
                            if (moving && !pinched) {
                                val speed = tracker.calculateVelocity()
                                val glide = Animatable(Offset(panX, panY), Offset.VectorConverter)
                                motion = scope.launch {
                                    glide.animateDecay(Offset(speed.x, speed.y), exponentialDecay(frictionMultiplier = 1.6f)) {
                                        panX = value.x
                                        panY = value.y
                                    }
                                }
                            }
                        }
                    }
                    .pointerInput(tree) {
                        detectTapGestures { tap ->
                            if (scale <= 0f) return@detectTapGestures
                            val id = tree.hit((tap.x - panX) / scale, (tap.y - panY) / scale) ?: return@detectTapGestures
                            if (id == focus) open(id) else {
                                focus = id
                                tree.centreOf(id)?.let { moveTo(maxOf(scale, 0.6f), it.first, it.second) }
                            }
                        }
                    }
            ) {
                drawRect(androidx.compose.ui.graphics.Color(SKY))
                drawIntoCanvas {
                    val canvas = it.nativeCanvas
                    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    fun show(p: Picture) = canvas.drawBitmap(p.bitmap, null, RectF(
                        p.area.left * scale + panX, p.area.top * scale + panY,
                        p.area.right * scale + panX, p.area.bottom * scale + panY), paint)
                    whole?.let { p -> show(p) }
                    sharp?.let { p -> if (p.focus == focus && p.scale > (whole?.scale ?: 0f)) show(p) }
                }
            }
            if (whole == null && !tree.isEmpty) CircularProgressIndicator()
        }
    }
}
