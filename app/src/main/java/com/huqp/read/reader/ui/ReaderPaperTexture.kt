package com.huqp.read.reader.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.huqp.read.reader.prefs.PaperTexture
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** 确定性 Mulberry32 随机数生成器（与 iOS `PaperTileRNG` 逐位一致）。 */
private class PaperTileRng(seed: UInt) {
    private var state: UInt = seed

    fun nextFloat(): Float {
        state += 0x6D2B79F5u
        var t = state
        t = (t xor (t shr 15)) * (t or 1u)
        t = t xor (t + ((t xor (t shr 7)) * (t or 61u)))
        val out = t xor (t shr 14)
        return (out.toDouble() / 4_294_967_296.0).toFloat()
    }
}

/**
 * 程序化无缝 256×256dp 纸张纹理生成器与 LRU 缓存（对齐 iOS `ReaderPaperTextureCache`）：
 * 纸浆自然云纹 + 哑光细砂粒 + 细短有机纸纤维 + 植物微点。
 */
internal object ReaderPaperTextureCache {
    private const val TILE_SIZE = 256
    private val cache = LruCache<String, Bitmap>(8)

    fun tileBitmap(palette: ReaderPalette): Bitmap? {
        val strength = palette.effectivePaperTexture
        if (strength == PaperTexture.None || palette.paperStyle == ReaderPaperStyle.None) {
            return null
        }
        val key = "${palette.backgroundHex}_${palette.paperStyle.name}_${strength.name}"
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        val generated = renderTile(palette.backgroundHex, palette.paperStyle, strength)
        synchronized(cache) {
            cache.put(key, generated)
        }
        return generated
    }

    private fun renderTile(
        bgHex: Int,
        style: ReaderPaperStyle,
        strength: PaperTexture,
    ): Bitmap {
        val size = TILE_SIZE
        val sizeF = size.toFloat()
        val scale = if (strength == PaperTexture.Book) 1.0f else 0.52f

        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF000000.toInt() or (bgHex and 0xFFFFFF))

        val seed: UInt = when (style) {
            ReaderPaperStyle.Antique -> 104_729u
            ReaderPaperStyle.Book -> 203_807u
            ReaderPaperStyle.EyeCare -> 319_993u
            ReaderPaperStyle.Clean -> 421_117u
            ReaderPaperStyle.None -> return bitmap
        }
        val rng = PaperTileRng(seed)

        val (cloudR, cloudG, cloudB) = when (style) {
            ReaderPaperStyle.Antique -> Triple(120, 92, 52)
            ReaderPaperStyle.Book -> Triple(114, 96, 68)
            ReaderPaperStyle.EyeCare -> Triple(74, 92, 74)
            ReaderPaperStyle.Clean -> Triple(132, 128, 118)
            ReaderPaperStyle.None -> return bitmap
        }
        val (fiberR, fiberG, fiberB) = when (style) {
            ReaderPaperStyle.Antique -> Triple(108, 82, 48)
            ReaderPaperStyle.Book -> Triple(102, 86, 60)
            ReaderPaperStyle.EyeCare -> Triple(76, 98, 78)
            ReaderPaperStyle.Clean -> Triple(126, 122, 114)
            ReaderPaperStyle.None -> return bitmap
        }

        fun wrapDraw(draw: () -> Unit) {
            var dx = -sizeF
            while (dx <= sizeF) {
                var dy = -sizeF
                while (dy <= sizeF) {
                    canvas.save()
                    canvas.translate(dx, dy)
                    draw()
                    canvas.restore()
                    dy += sizeF
                }
                dx += sizeF
            }
        }

        // Layer 1: 纸浆自然云纹（低频明暗起伏）
        val (cloudCount, cloudDarkAlpha, cloudLightAlpha) = when (style) {
            ReaderPaperStyle.Antique -> Triple(34, 0.068f, 0.062f)
            ReaderPaperStyle.Book -> Triple(26, 0.048f, 0.060f)
            ReaderPaperStyle.EyeCare -> Triple(24, 0.045f, 0.055f)
            ReaderPaperStyle.Clean -> Triple(18, 0.026f, 0.036f)
            ReaderPaperStyle.None -> Triple(0, 0f, 0f)
        }
        val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(cloudCount) {
            val cx = rng.nextFloat() * sizeF
            val cy = rng.nextFloat() * sizeF
            val rad = 32f + rng.nextFloat() * 58f
            val isDark = rng.nextFloat() > 0.45f
            val alphaInt = (((if (isDark) cloudDarkAlpha else cloudLightAlpha) * scale) * 255f)
                .roundToInt().coerceIn(0, 255)
            val centerColor = if (isDark) {
                android.graphics.Color.argb(alphaInt, cloudR, cloudG, cloudB)
            } else {
                android.graphics.Color.argb(alphaInt, 255, 253, 246)
            }
            cloudPaint.shader = RadialGradient(
                cx, cy, rad,
                centerColor, android.graphics.Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            wrapDraw { canvas.drawCircle(cx, cy, rad, cloudPaint) }
        }

        // Layer 2: 哑光纸面微粒（三角分布像素砂粒）
        val grainAmp = when (style) {
            ReaderPaperStyle.Antique -> 13.0f * scale
            ReaderPaperStyle.Book -> 11.5f * scale
            ReaderPaperStyle.EyeCare -> 9.0f * scale
            ReaderPaperStyle.Clean -> 6.5f * scale
            ReaderPaperStyle.None -> 0f
        }
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val n = ((rng.nextFloat() + rng.nextFloat()) - 1.0f) * grainAmp
            val pr = (((p ushr 16) and 0xFF) + (n * 1.02f).roundToInt()).coerceIn(0, 255)
            val pg = (((p ushr 8) and 0xFF) + (n * 0.98f).roundToInt()).coerceIn(0, 255)
            val pb = ((p and 0xFF) + (n * 0.90f).roundToInt()).coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (pr shl 16) or (pg shl 8) or pb
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)

        // Layer 3: 有机纸张短纤维（3×3 无缝细曲线）
        val (fiberCount, darkFiberAlpha, lightFiberAlpha) = when (style) {
            ReaderPaperStyle.Antique -> Triple(175, 0.16f, 0.24f)
            ReaderPaperStyle.Book -> Triple(145, 0.12f, 0.24f)
            ReaderPaperStyle.EyeCare -> Triple(105, 0.11f, 0.22f)
            ReaderPaperStyle.Clean -> Triple(72, 0.06f, 0.18f)
            ReaderPaperStyle.None -> Triple(0, 0f, 0f)
        }
        val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val path = Path()
        repeat(fiberCount) {
            val x0 = rng.nextFloat() * sizeF
            val y0 = rng.nextFloat() * sizeF
            val angle = rng.nextFloat() * (2.0 * PI).toFloat()
            val len = 4.5f + rng.nextFloat() * 11.0f
            val x1 = x0 + cos(angle) * len
            val y1 = y0 + sin(angle) * len
            val bend = (rng.nextFloat() - 0.5f) * 4.2f
            val mx = (x0 + x1) * 0.5f - sin(angle) * bend
            val my = (y0 + y1) * 0.5f + cos(angle) * bend
            val isLight = rng.nextFloat() > 0.52f
            val alphaInt = (((if (isLight) lightFiberAlpha else darkFiberAlpha) * scale) * 255f)
                .roundToInt().coerceIn(0, 255)
            fiberPaint.strokeWidth = 0.55f + rng.nextFloat() * 0.55f
            fiberPaint.color = if (isLight) {
                android.graphics.Color.argb(alphaInt, 255, 253, 248)
            } else {
                android.graphics.Color.argb(alphaInt, fiberR, fiberG, fiberB)
            }
            path.reset()
            path.moveTo(x0, y0)
            path.quadTo(mx, my, x1, y1)
            wrapDraw { canvas.drawPath(path, fiberPaint) }
        }

        // Layer 4: 细微植物/矿物纸点（古籍纸与蒙肯书纸标志质感，净白省略）
        val (fleckCount, fleckAlpha) = when (style) {
            ReaderPaperStyle.Antique -> 42 to (0.15f * scale)
            ReaderPaperStyle.Book -> 26 to (0.10f * scale)
            ReaderPaperStyle.EyeCare -> 14 to (0.09f * scale)
            ReaderPaperStyle.Clean, ReaderPaperStyle.None -> 0 to 0f
        }
        if (fleckCount > 0) {
            val fleckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.FILL
                color = android.graphics.Color.argb(
                    (fleckAlpha * 255f).roundToInt().coerceIn(0, 255),
                    fiberR, fiberG, fiberB,
                )
            }
            repeat(fleckCount) {
                val fx = rng.nextFloat() * sizeF
                val fy = rng.nextFloat() * sizeF
                val fr = 0.55f + rng.nextFloat() * 0.95f
                canvas.drawCircle(fx, fy, fr, fleckPaint)
            }
        }

        return bitmap
    }
}

/**
 * 整页纸张背景修饰符：平铺 256×256dp 纸张纹理 + 可选书页边缘柔光/书脊微晕。
 * 直接绘制在 [FullPage] 底层，卷页/平移翻页时随整页纸自然运动。
 */
fun Modifier.readerPaperBackground(palette: ReaderPalette): Modifier = this.drawWithCache {
    val bmp = ReaderPaperTextureCache.tileBitmap(palette)
    val tilePaint = if (bmp != null) {
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val matrix = Matrix().apply { setScale(density, density) }
        shader.setLocalMatrix(matrix)
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
    } else {
        null
    }

    onDrawBehind {
        if (tilePaint != null) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, tilePaint)
            }
        } else {
            drawRect(palette.background)
        }

        if (!palette.effectivePageVignette || size.width <= 1f || size.height <= 1f) {
            return@onDrawBehind
        }

        val (edgeColor, spineColor) = when (palette.paperStyle) {
            ReaderPaperStyle.Antique ->
                Color(0x1C684C24L) to Color(0x175F441EL)
            ReaderPaperStyle.EyeCare ->
                Color(0x14384E3AL) to Color(0x11364A38L)
            ReaderPaperStyle.Book ->
                Color(0x13554B3AL) to Color(0x11464034L)
            ReaderPaperStyle.Clean ->
                Color(0x0D5C5850L) to Color(0x0B52504CL)
            ReaderPaperStyle.None -> return@onDrawBehind
        }

        // 径向柔光与边缘微暖暗角
        val center = Offset(size.width * 0.52f, size.height * 0.48f)
        val radius = hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 0.56f
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color(0x17FFFDF6L),
                0.48f to Color.Transparent,
                1.0f to edgeColor,
                center = center,
                radius = radius.coerceAtLeast(1f),
            ),
        )

        // 左右书脊微影
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to spineColor,
                0.06f to Color.Transparent,
                0.955f to Color.Transparent,
                1.0f to spineColor,
            ),
        )
    }
}
