package com.shazlka.qiraat.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.view.View
import androidx.compose.ui.graphics.toArgb
import com.shazlka.qiraat.core.QcfFontStore
import com.shazlka.qiraat.settings.MushafAppearance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class SurahBannerStyle(
    val rawValue: String,
    val titleAr: String,
    val titleEn: String,
    internal val art: SurahBannerArt?,
) {
    ROYAL("royal", "الأزرق الملكي والذهبي", "Royal blue and gold", SurahBannerArt.royal),
    EMERALD("emerald", "الزمردي والذهبي", "Emerald and gold", SurahBannerArt.emerald),
    MINIMAL("minimal", "العاجي والكحلي", "Ivory and navy", SurahBannerArt.minimal),
    NIGHT("night", "الليلي المضيء", "Night", SurahBannerArt.night),
    MARBLE("marble", "الرخام والذهب الوردي", "Marble and rose gold", SurahBannerArt.marble),
    CLASSIC("classic", "الكلاسيكي (بلون المظهر)", "Classic (follows the theme)", null);

    companion object {
        const val STORAGE_KEY = "mushaf:surahBanner:v1"
        val DEFAULT = ROYAL

        fun from(rawValue: String?): SurahBannerStyle =
            entries.firstOrNull { it.rawValue == rawValue } ?: DEFAULT
    }
}

internal sealed interface BannerPaint {
    data class Gradient(val colors: IntArray, val shadow: Int) : BannerPaint
    data class Solid(val color: Int, val shadow: Int, val blur: Float) : BannerPaint
}

internal data class SurahBannerArt(
    val asset: Int,
    val sourceHeight: Float,
    val medallionX: Float,
    val medallionRadius: Float,
    val titleInset: Float,
    val titlePaint: BannerPaint,
    val titlePrefix: Int? = null,
    val digitsPaint: BannerPaint,
) {
    companion object {
        val emerald = SurahBannerArt(
            asset = 1, sourceHeight = 255f, medallionX = 260f, medallionRadius = 60f, titleInset = 600f,
            titlePaint = BannerPaint.Gradient(intArrayOf(0xFFF7EBC0.toInt(), 0xFFE2C266.toInt(), 0xFFB8902F.toInt()), 0x8C000000.toInt()),
            digitsPaint = BannerPaint.Gradient(intArrayOf(0xFFF3E5AB.toInt(), 0xFFD4AF37.toInt()), 0x66000000),
        )
        val minimal = SurahBannerArt(
            asset = 2, sourceHeight = 256f, medallionX = 258f, medallionRadius = 60f, titleInset = 400f,
            titlePaint = BannerPaint.Solid(0xFF0F172A.toInt(), 0x1F0F172A, 2f),
            digitsPaint = BannerPaint.Solid(0xFFF4F5FA.toInt(), 0x40000000, 1.5f),
        )
        val night = SurahBannerArt(
            asset = 3, sourceHeight = 255f, medallionX = 316f, medallionRadius = 58f, titleInset = 510f,
            titlePaint = BannerPaint.Gradient(intArrayOf(Color.WHITE, 0xFFF4EAD2.toInt()), 0xBFC5A880.toInt()),
            digitsPaint = BannerPaint.Solid(0xFF3EF2DA.toInt(), 0xD900F5D4.toInt(), 6f),
        )
        val marble = SurahBannerArt(
            asset = 4, sourceHeight = 256f, medallionX = 320f, medallionRadius = 62f, titleInset = 436f,
            titlePaint = BannerPaint.Solid(0xFF333333.toInt(), 0x1F000000, 2f),
            titlePrefix = 0xFFB57B6B.toInt(),
            digitsPaint = BannerPaint.Solid(0xFF2B2B2B.toInt(), 0x99FFFFFF.toInt(), 1f),
        )
        val royal = SurahBannerArt(
            asset = 5, sourceHeight = 257f, medallionX = 318f, medallionRadius = 57f, titleInset = 531f,
            titlePaint = BannerPaint.Gradient(intArrayOf(0xFFF8E7A8.toInt(), 0xFFD4AF37.toInt(), 0xFF9C7A22.toInt()), 0x99000000.toInt()),
            digitsPaint = BannerPaint.Gradient(intArrayOf(0xFFF3E1A0.toInt(), 0xFFC9A034.toInt()), 0x80000000.toInt()),
        )
    }
}

internal data class BannerGeometry(
    val wingScale: Float,
    val leftWidth: Float,
    val rightWidth: Float,
    val wingHeight: Float,
) {
    companion object {
        fun calculate(
            frameWidth: Float,
            frameHeight: Float,
            sourceHeight: Float,
            leftBitmapWidth: Int,
            rightBitmapWidth: Int,
        ): BannerGeometry? {
            if (frameWidth <= 0f || frameHeight <= 0f || sourceHeight <= 0f || leftBitmapWidth <= 0 || rightBitmapWidth <= 0) return null
            val heightScale = frameHeight / sourceHeight
            val widthScale = frameWidth * 0.42f / max(leftBitmapWidth, rightBitmapWidth)
            val wingScale = min(heightScale, widthScale)
            return BannerGeometry(
                wingScale = wingScale,
                leftWidth = leftBitmapWidth * wingScale,
                rightWidth = rightBitmapWidth * wingScale,
                wingHeight = sourceHeight * wingScale,
            )
        }
    }
}

internal data class BannerImages(
    val left: Bitmap,
    val middle: Bitmap,
    val right: Bitmap,
    /** The classic banner's uncut template, for the Settings preview; null for the illuminated banners. */
    val whole: Bitmap? = null,
)

/** Which banner assets are being decoded, and how often each has been tried: one load at a time, two attempts. */
internal class BannerLoadLedger(private val maxAttempts: Int = 2) {
    private val attempts = mutableMapOf<Int, Int>()
    private val loading = mutableSetOf<Int>()

    fun start(asset: Int): Boolean {
        if (asset in loading || (attempts[asset] ?: 0) >= maxAttempts) return false
        attempts[asset] = (attempts[asset] ?: 0) + 1
        loading += asset
        return true
    }

    fun finish(asset: Int) {
        loading -= asset
    }

    fun gaveUp(asset: Int): Boolean = asset !in loading && (attempts[asset] ?: 0) >= maxAttempts
}

/** Decodes each banner's bitmaps once, on an IO thread, and redraws the views that asked for them. */
internal object SurahBannerBitmapCache {
    const val CLASSIC_ASSET = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val cached = mutableMapOf<Int, BannerImages>()
    private val ledger = BannerLoadLedger()
    private val waiting = mutableMapOf<Int, MutableList<WeakReference<View>>>()

    /** The pieces if already decoded; otherwise null, and [view] is invalidated when the load ends. */
    fun request(context: Context, asset: Int, view: View): BannerImages? {
        synchronized(lock) {
            cached[asset]?.let { return it }
            if (ledger.gaveUp(asset)) return null
            val views = waiting.getOrPut(asset) { mutableListOf() }
            views.removeAll { it.get() == null }
            if (views.none { it.get() === view }) views += WeakReference(view)
            if (!ledger.start(asset)) return null
        }

        val appContext = context.applicationContext
        scope.launch {
            val decoded = runCatching { decode(appContext, asset) }.getOrNull()
            val views = synchronized(lock) {
                decoded?.let { cached[asset] = it }
                ledger.finish(asset)
                waiting.remove(asset).orEmpty().mapNotNull { it.get() }
            }
            // A failed first attempt invalidates too, so drawing can trigger the one retry.
            views.forEach { it.postInvalidate() }
        }
        return null
    }

    fun gaveUp(asset: Int): Boolean = synchronized(lock) { ledger.gaveUp(asset) }

    private fun decode(context: Context, asset: Int): BannerImages? {
        if (asset == CLASSIC_ASSET) {
            val bitmap = decodeAsset(context, "SurahBannerTemplate.png") ?: return null
            val bounds = MushafPageCanvas.computeBannerSliceBounds(bitmap.width, bitmap.height) ?: return null
            return BannerImages(
                left = Bitmap.createBitmap(bitmap, 0, 0, bounds.wingWidth, bitmap.height),
                middle = Bitmap.createBitmap(bitmap, bounds.midX, 0, bounds.midWidth, bitmap.height),
                right = Bitmap.createBitmap(bitmap, bounds.rightWingStart, 0, bounds.wingWidth, bitmap.height),
                whole = bitmap,
            )
        }
        return BannerImages(
            left = decodeAsset(context, "SurahBanner${asset}Left.jpg") ?: return null,
            middle = decodeAsset(context, "SurahBanner${asset}Middle.jpg") ?: return null,
            right = decodeAsset(context, "SurahBanner${asset}Right.jpg") ?: return null,
        )
    }

    private fun decodeAsset(context: Context, name: String): Bitmap? =
        context.assets.open(name).use { stream -> BitmapFactory.decodeStream(stream) }
}

/** The title's size once it is measured at [size]: shrunk to [maxWidth], never below [minSize], never grown. */
internal fun fittedBannerTextSize(size: Float, width: Float, maxWidth: Float, minSize: Float): Float =
    if (width > maxWidth && width > 0f) max(minSize, size * maxWidth / width) else size

/** The room between the wings' ornaments that the title may take. */
internal fun bannerTitleMaxWidth(frameWidth: Float, titleInset: Float, wingScale: Float): Float =
    max(frameWidth * 0.3f, frameWidth - 2f * titleInset * wingScale)

/** iOS's shadow unit, `max(scale * 2, 0.5pt)`, with [scale] in pixels per reference pixel. */
internal fun bannerShadowUnit(scale: Float, density: Float): Float = max(scale * 2f, 0.5f * density)

/** Draws the illuminated banners; the classic banner stays in [MushafPageCanvas]. */
internal object SurahBannerRenderer {
    const val PREVIEW_ASPECT = 8.5f

    /** False while the pieces are not decoded yet. */
    fun draw(
        canvas: Canvas,
        view: View,
        art: SurahBannerArt,
        frame: RectF,
        title: String,
        prefixLength: Int,
        surahNumber: Int,
        ayahCount: Int,
        typeface: Typeface?,
    ): Boolean {
        val images = SurahBannerBitmapCache.request(view.context, art.asset, view) ?: return false
        val geometry = BannerGeometry.calculate(
            frame.width(), frame.height(), art.sourceHeight, images.left.width, images.right.width,
        ) ?: return false
        val density = view.resources.displayMetrics.density

        val wingTop = frame.centerY() - geometry.wingHeight / 2f
        val wingBottom = wingTop + geometry.wingHeight
        val corner = frame.height() * 0.04f
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val save = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(frame, corner, corner, Path.Direction.CW) })
        canvas.drawBitmap(
            images.middle,
            null,
            RectF(frame.left + geometry.leftWidth - 1f, frame.top, frame.right - geometry.rightWidth + 1f, frame.bottom),
            bitmapPaint,
        )
        canvas.drawBitmap(images.left, null, RectF(frame.left, wingTop, frame.left + geometry.leftWidth, wingBottom), bitmapPaint)
        canvas.drawBitmap(images.right, null, RectF(frame.right - geometry.rightWidth, wingTop, frame.right, wingBottom), bitmapPaint)
        canvas.restoreToCount(save)

        val radius = art.medallionRadius * geometry.wingScale
        val inset = art.medallionX * geometry.wingScale
        drawNumber(canvas, surahNumber, frame.right - inset, frame.centerY(), radius, art.digitsPaint, density)
        drawNumber(canvas, ayahCount, frame.left + inset, frame.centerY(), radius, art.digitsPaint, density)
        val maxWidth = bannerTitleMaxWidth(frame.width(), art.titleInset, geometry.wingScale)
        drawTitle(canvas, title, prefixLength, frame, maxWidth, typeface, art, density)
        return true
    }

    private fun drawNumber(
        canvas: Canvas,
        value: Int,
        cx: Float,
        cy: Float,
        radius: Float,
        bannerPaint: BannerPaint,
        density: Float,
    ) {
        val text = bannerDigits(value)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = radius * 1.3f
        }
        val width = paint.measureText(text)
        if (width > radius * 1.55f && width > 0f) paint.textSize *= radius * 1.55f / width
        val ink = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
        applyPaint(paint, bannerPaint, cy, ink.height().toFloat(), bannerShadowUnit(radius / 60f, density))
        canvas.drawText(text, cx - ink.exactCenterX(), cy - ink.exactCenterY(), paint)
    }

    /** «سورة <name>», its ink box centred on the banner. */
    private fun drawTitle(
        canvas: Canvas,
        title: String,
        prefixLength: Int,
        frame: RectF,
        maxWidth: Float,
        typeface: Typeface?,
        art: SurahBannerArt,
        density: Float,
    ) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = frame.height() * 0.62f
        }
        paint.textSize = fittedBannerTextSize(paint.textSize, paint.measureText(title), maxWidth, frame.height() * 0.32f)
        val ink = Rect().also { paint.getTextBounds(title, 0, title.length, it) }
        val unit = bannerShadowUnit(frame.height() / art.sourceHeight, density)
        applyPaint(paint, art.titlePaint, frame.centerY(), ink.height().toFloat(), unit)
        val x = frame.centerX() - ink.exactCenterX()
        val baseline = frame.centerY() - ink.exactCenterY()

        if (art.titlePrefix == null) {
            canvas.drawText(title, x, baseline, paint)
            return
        }
        // Two colours in one shaped line.
        val text = SpannableString(title).apply {
            setSpan(ForegroundColorSpan(art.titlePrefix), 0, min(prefixLength, length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(paint.measureText(title)).toInt() + 1)
            .setIncludePad(false)
            .setMaxLines(1)
            .build()
        val save = canvas.save()
        canvas.translate(x, baseline - layout.getLineBaseline(0))
        layout.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun applyPaint(paint: Paint, bannerPaint: BannerPaint, cy: Float, inkHeight: Float, unit: Float) {
        when (bannerPaint) {
            is BannerPaint.Gradient -> {
                paint.color = bannerPaint.colors.last()
                paint.shader = LinearGradient(
                    0f, cy - inkHeight / 2f, 0f, cy + inkHeight / 2f, bannerPaint.colors, null, Shader.TileMode.CLAMP,
                )
                paint.setShadowLayer(3f * unit, 0f, 1.5f * unit, bannerPaint.shadow)
            }
            is BannerPaint.Solid -> {
                paint.color = bannerPaint.color
                paint.setShadowLayer(bannerPaint.blur * unit, 0f, if (bannerPaint.blur > 3f) 0f else 1.2f * unit, bannerPaint.shadow)
            }
        }
    }
}

internal fun bannerDigits(value: Int): String =
    value.toString().map { "٠١٢٣٤٥٦٧٨٩"[it.digitToInt()] }.joinToString("")

/** One banner as it appears on the page (سورة الحشر, 59, 24 ayahs), for the Settings picker. */
internal class SurahBannerPreviewView(context: Context) : View(context) {
    var style: SurahBannerStyle = SurahBannerStyle.DEFAULT
        set(value) {
            field = value
            invalidate()
        }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var fontRequested = false

    init {
        // As on the page, so shadows and glows look the same.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val frame = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val typeface = QcfFontStore.cachedUthmanicHafsTypeface() ?: run {
            requestTypeface()
            null
        }
        val prefix = "سُورَةُ "
        val title = prefix + "الحَشْرِ"
        val art = style.art
        if (art != null) {
            SurahBannerRenderer.draw(canvas, this, art, frame, title, prefix.length, 59, 24, typeface)
        } else {
            drawClassic(canvas, frame, title, typeface)
        }
    }

    /** The classic banner is tinted to the page's theme; here in the light theme's colours, on its paper. */
    private fun drawClassic(canvas: Canvas, frame: RectF, title: String, typeface: Typeface?) {
        val template = SurahBannerBitmapCache.request(context, SurahBannerBitmapCache.CLASSIC_ASSET, this)?.whole ?: return
        canvas.drawColor(MushafAppearance.LIGHT.paperColor.toArgb())
        val tint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(MushafAppearance.LIGHT.brownColor.toArgb(), PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(template, null, frame, tint)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MushafAppearance.LIGHT.inkColor.toArgb()
            textAlign = Paint.Align.CENTER
            this.typeface = typeface ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = frame.height() * 0.5f
        }
        val metrics = paint.fontMetrics
        canvas.drawText(title, frame.centerX(), frame.centerY() - (metrics.ascent + metrics.descent) / 2f, paint)
    }

    private fun requestTypeface() {
        if (fontRequested) return
        fontRequested = true
        val assets = context.applicationContext.assets
        scope.launch {
            if (runCatching { QcfFontStore.uthmanicHafsTypeface(assets) }.isSuccess) postInvalidate()
        }
    }
}
