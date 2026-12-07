package immo.customizer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.roundToInt

internal class ModulePageMotion(val anchor: ModuleCardFrame?, opening: Boolean) {
    private val animation = Animatable(if (opening) 0f else 1f)
    private val pageReady = CompletableDeferred<Unit>()
    val progress get() = animation.value

    fun onPageDrawn() {
        pageReady.complete(Unit)
    }

    suspend fun seek(progress: Float) = animation.snapTo(progress.coerceIn(0f, 1f))

    suspend fun settle(open: Boolean) {
        if (open && progress == 0f) {
            pageReady.await()
            withFrameNanos { }
        }
        val target = if (open) 1f else 0f
        val baseDuration = if (anchor == null) {
            if (open) 280 else 240
        } else {
            if (open) 450 else 500
        }
        val remaining = kotlin.math.abs(target - progress)
        if (remaining < .001f) return
        val duration = (baseDuration * remaining).roundToInt().coerceAtLeast(80)
        animation.animateTo(target, tween(duration, easing = if (open) openEasing else closeEasing))
    }

    companion object {
        private val openEasing = CubicBezierEasing(.30f, 0f, .30f, 1f)
        private val closeEasing = CubicBezierEasing(.30f, .12f, .25f, 1f)
    }
}

internal class ModuleCardFrame(val bounds: Rect, val image: GraphicsLayer?)

internal class ModuleCardAnchor(private val image: GraphicsLayer) {
    var coordinates: LayoutCoordinates? = null

    fun frameIn(host: LayoutCoordinates?): ModuleCardFrame? {
        val card = coordinates ?: return null
        if (host?.isAttached != true || !card.isAttached) return null
        val hostBounds = host.boundsInWindow()
        val visible = card.boundsInWindow().intersect(hostBounds)
        if (visible.width <= 0f || visible.height <= 0f) return null
        val bounds = visible.translate(-hostBounds.left, -hostBounds.top)
        val fullCard = visible.width >= card.size.width - 1f && visible.height >= card.size.height - 1f
        return ModuleCardFrame(bounds, image.takeIf { fullCard })
    }
}

@Composable
internal fun <Key> rememberModuleCardAnchor(
    anchors: MutableMap<Key, ModuleCardAnchor>,
    key: Key,
): Modifier {
    val image = rememberGraphicsLayer()
    val anchor = remember(image) { ModuleCardAnchor(image) }
    DisposableEffect(anchors, key, anchor) {
        anchors[key] = anchor
        onDispose { if (anchors[key] === anchor) anchors.remove(key) }
    }
    return Modifier.onGloballyPositioned { anchor.coordinates = it }.drawWithContent {
        image.record {
            this@drawWithContent.drawContent()
        }
        drawLayer(image)
    }
}

internal fun Modifier.modulePageMotion(
    motion: ModulePageMotion,
    cardColor: Color,
    pageColor: Color,
) = drawWithCache {
    val path = Path()
    val opacity = Paint()
    onDrawWithContent {
        val t = motion.progress
        if (t <= 0f) {
            clipRect(right = 0f) { this@onDrawWithContent.drawContent() }
            motion.onPageDrawn()
            return@onDrawWithContent
        }
        if (t >= 1f) {
            drawContent()
            return@onDrawWithContent
        }
        val frame = motion.anchor
        if (frame == null) {
            translate(left = 24.dp.toPx() * (1f - t)) {
                drawIntoCanvas { canvas ->
                    opacity.alpha = t
                    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), opacity)
                    try { this@onDrawWithContent.drawContent() } finally { canvas.restore() }
                }
            }
        } else {
            val anchor = frame.bounds
            drawRect(Color.Black.copy(alpha = t * (68f / 255f)))
            val bounds = Rect(
                lerp(anchor.left, 0f, t), lerp(anchor.top, 0f, t),
                lerp(anchor.right, size.width, t), lerp(anchor.bottom, size.height, t),
            )
            val shape = SquircleShape(22.dp * (1f - t))
            val outline = shape.createOutline(bounds.size, layoutDirection, this)
            path.apply {
                rewind()
                when (outline) {
                    is Outline.Generic -> addPath(outline.path)
                    is Outline.Rounded -> addRoundRect(outline.roundRect)
                    is Outline.Rectangle -> addRect(outline.rect)
                }
                translate(bounds.topLeft)
            }
            clipPath(path) {
                val image = frame.image?.takeIf { !it.isReleased && it.size.width > 0 && it.size.height > 0 }
                val reveal = ((t - .06f) / .60f).coerceIn(0f, 1f)
                val revealPage = reveal * reveal * (3f - 2f * reveal)
                val shellAlpha = if (image == null) (t / .22f).coerceAtMost(1f) else 1f
                drawRect(lerp(cardColor, pageColor, (t / .75f).coerceAtMost(1f)).copy(alpha = shellAlpha))
                if (image != null && revealPage < 1f) {
                    val imageScale = minOf(bounds.width / image.size.width, bounds.height / image.size.height)
                    translate(
                        bounds.center.x - image.size.width * imageScale / 2f,
                        bounds.center.y - image.size.height * imageScale / 2f,
                    ) {
                        scale(imageScale, imageScale, Offset.Zero) { drawLayer(image) }
                    }
                }
                if (revealPage >= 1f) {
                    translate(top = bounds.top * .72f) { this@onDrawWithContent.drawContent() }
                } else if (revealPage > 0f) {
                    drawIntoCanvas { canvas ->
                        opacity.alpha = revealPage
                        canvas.saveLayer(bounds, opacity)
                        try {
                            translate(top = bounds.top * .72f) { this@onDrawWithContent.drawContent() }
                        } finally {
                            canvas.restore()
                        }
                    }
                }
            }
        }
    }
}
