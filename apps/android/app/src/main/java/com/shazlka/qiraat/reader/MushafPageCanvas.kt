package com.shazlka.qiraat.reader

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shazlka.qiraat.R
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.LaidOutLineContent
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.PageLayout
import com.shazlka.qiraat.core.QcfFontStore
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.core.PageLayoutConstants
import com.shazlka.qiraat.core.Point
import com.shazlka.qiraat.core.QiraatColor
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.QiraatMarks
import com.shazlka.qiraat.core.QiraatPageTint
import com.shazlka.qiraat.core.QiraatUnderline
import com.shazlka.qiraat.core.WordMarks
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.settings.AppLanguage
import com.shazlka.qiraat.settings.MushafAppearance
import com.shazlka.qiraat.ui.MushafPageAccessibility
import com.shazlka.qiraat.ui.PageAccessibilityKind
import com.shazlka.qiraat.ui.PageAccessibilityNode
import com.shazlka.qiraat.ui.ReaderAccessibility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MushafPageCanvas(context: Context) : View(context) {
    private val readerSettings = context.applicationContext.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
    private var surahBannerStyle = SurahBannerStyle.from(readerSettings.getString(SurahBannerStyle.STORAGE_KEY, null))
    private val bannerStyleListener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
        if (key == SurahBannerStyle.STORAGE_KEY) {
            surahBannerStyle = SurahBannerStyle.from(preferences.getString(key, null))
            postInvalidateOnAnimation()
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        surahBannerStyle = SurahBannerStyle.from(readerSettings.getString(SurahBannerStyle.STORAGE_KEY, null))
        readerSettings.registerOnSharedPreferenceChangeListener(bannerStyleListener)
        // Decode the chosen banner ahead of the first page that has a surah header.
        SurahBannerBitmapCache.request(context, surahBannerStyle.art?.asset ?: SurahBannerBitmapCache.CLASSIC_ASSET, this)
    }

    override fun onDetachedFromWindow() {
        readerSettings.unregisterOnSharedPreferenceChangeListener(bannerStyleListener)
        // A page turn can take the page away mid-hold without an end of the touch being reported.
        cancelPress()
        super.onDetachedFromWindow()
    }

    var page: MushafPage? = null
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var fontStore: QcfFontStore? = null
        set(value) { field = value; invalidate() }
    var surahAyahCounts: Map<Int, Int> = emptyMap()
        set(value) { field = value; invalidate() }
    var surahNames: Map<Int, String> = emptyMap()
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var qiraatMarks: QiraatMarks? = null
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var qiraatFilter: QiraatFilter = QiraatFilter.All
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var qiraatEnabled: Boolean = true
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var highlightedWordIDs: Set<String> = emptySet()
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var appearance: MushafAppearance = MushafAppearance.SYSTEM
        set(value) { field = value; invalidate() }
    var isSystemDark: Boolean = false
        set(value) { field = value; invalidate() }
    var showsAyahMarker: Boolean = false
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var ayahStatuses: Map<AyahKey, MemorizationStatus> = emptyMap()
        set(value) { field = value; cachedA11yNodes = null; invalidate() }
    var isPageBookmarked: Boolean = false
        set(value) { if (field != value) { field = value; cachedA11yNodes = null; invalidate() } }
    var bookmarkedAyahs: Set<AyahKey> = emptySet()
        set(value) { if (field != value) { field = value; cachedA11yNodes = null; invalidate() } }
    var language: AppLanguage = AppLanguage.ARABIC
        set(value) { if (field != value) { field = value; cachedA11yNodes = null } }
    var onWordTap: ((com.shazlka.qiraat.core.MushafWord) -> Unit)? = null
    var onPageTap: (() -> Unit)? = null
    /** A hold on an ayah, or the lift of a hold that stayed on its marked word. */
    var onAyahOptions: ((AyahKey) -> Unit)? = null
    /** TalkBack page turn (`true` = next page in reading order). */
    var onTurnPage: ((forward: Boolean) -> Boolean)? = null
    /** TalkBack custom action to open the surah/juz index. */
    var onOpenIndex: (() -> Unit)? = null
    /** The marked word under a held finger and its frame in window pixels; null ends the peek. */
    var onPeek: ((com.shazlka.qiraat.core.MushafWord?, RectF?) -> Unit)? = null
    /** Replaces the layout hit test in tests. */
    internal var hitTestOverride: ((Float, Float) -> PressHit)? = null

    private var currentLayout: PageLayout? = null
    private var cachedA11yNodes: List<PageAccessibilityNode>? = null
    private var focusedVirtualId: Int = View.NO_ID
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val press = PagePressMachine(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
    private val longPressTimer = Runnable { perform(press.longPress()) }

    private fun accessibilityNodes(): List<PageAccessibilityNode> {
        cachedA11yNodes?.let { return it }
        val currentPage = page ?: return emptyList()
        return MushafPageAccessibility.buildNodes(
            page = currentPage,
            layout = currentLayout,
            width = width.toFloat(),
            height = height.toFloat(),
            surahNames = surahNames,
            isPageBookmarked = isPageBookmarked,
            bookmarkedAyahs = bookmarkedAyahs,
            isWordMarked = ::isMarked,
            highlightedWordIDs = highlightedWordIDs,
            showsAyahMarker = showsAyahMarker,
            ayahStatuses = ayahStatuses,
            language = language,
        ).also { cachedA11yNodes = it }
    }

    private val pageAccessibilityProvider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == HOST_VIEW_ID) {
                val node = AccessibilityNodeInfo.obtain(this@MushafPageCanvas)
                onInitializeAccessibilityNodeInfo(node)
                for (child in accessibilityNodes()) {
                    node.addChild(this@MushafPageCanvas, child.id)
                }
                return node
            }
            val item = accessibilityNodes().firstOrNull { it.id == virtualViewId } ?: return null
            val node = AccessibilityNodeInfo.obtain(this@MushafPageCanvas, virtualViewId)
            val compat = AccessibilityNodeInfoCompat.wrap(node)
            compat.setParent(this@MushafPageCanvas)
            compat.packageName = context.packageName
            compat.className = if (item.isClickable) "android.widget.Button" else "android.widget.TextView"
            compat.contentDescription = item.label
            item.stateDescription?.let { compat.stateDescription = it }
            item.hint?.let { compat.hintText = it }
            compat.isHeading = item.isHeading
            compat.isVisibleToUser = true
            compat.isEnabled = true
            compat.isFocusable = true
            compat.isAccessibilityFocused = focusedVirtualId == virtualViewId

            val origin = IntArray(2).also(::getLocationOnScreen)
            compat.setBoundsInScreen(
                AndroidRect(
                    origin[0] + item.bounds.left.roundToInt(),
                    origin[1] + item.bounds.top.roundToInt(),
                    origin[0] + item.bounds.right.roundToInt(),
                    origin[1] + item.bounds.bottom.roundToInt(),
                )
            )

            compat.addAction(AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS)
            compat.addAction(AccessibilityNodeInfoCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
            if (item.isClickable) {
                compat.isClickable = true
                compat.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            }
            when (item.kind) {
                is PageAccessibilityKind.Page -> {
                    compat.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.a11y_action_next_page,
                            ReaderAccessibility.nextPageAction(language),
                        )
                    )
                    compat.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.a11y_action_previous_page,
                            ReaderAccessibility.previousPageAction(language),
                        )
                    )
                    compat.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.a11y_action_toggle_chrome,
                            ReaderAccessibility.toggleChromeAction(language),
                        )
                    )
                    compat.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.a11y_action_open_index,
                            ReaderAccessibility.openIndexAction(language),
                        )
                    )
                }
                is PageAccessibilityKind.Ayah -> {
                    compat.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.a11y_action_ayah_options,
                            ReaderAccessibility.ayahOptionsAction(language),
                        )
                    )
                }
                else -> Unit
            }
            return node
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId == HOST_VIEW_ID) {
                return performAccessibilityAction(action, arguments)
            }
            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                if (focusedVirtualId == virtualViewId) return false
                focusedVirtualId = virtualViewId
                invalidate()
                sendVirtualEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                return true
            }
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                if (focusedVirtualId != virtualViewId) return false
                focusedVirtualId = View.NO_ID
                invalidate()
                sendVirtualEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                return true
            }
            val item = accessibilityNodes().firstOrNull { it.id == virtualViewId } ?: return false
            return when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> when (val kind = item.kind) {
                    is PageAccessibilityKind.Page -> { onPageTap?.invoke() ?: return false; true }
                    is PageAccessibilityKind.Ayah -> { onAyahOptions?.invoke(kind.key) ?: return false; true }
                    is PageAccessibilityKind.QiraatWord -> { onWordTap?.invoke(kind.word) ?: return false; true }
                    else -> false
                }
                R.id.a11y_action_next_page -> onTurnPage?.invoke(true) ?: false
                R.id.a11y_action_previous_page -> onTurnPage?.invoke(false) ?: false
                R.id.a11y_action_toggle_chrome -> { onPageTap?.invoke() ?: return false; true }
                R.id.a11y_action_open_index -> { onOpenIndex?.invoke() ?: return false; true }
                R.id.a11y_action_ayah_options -> (item.kind as? PageAccessibilityKind.Ayah)?.let {
                    onAyahOptions?.invoke(it.key) ?: return false
                    true
                } ?: false
                else -> false
            }
        }
    }

    private fun sendVirtualEvent(virtualViewId: Int, eventType: Int) {
        val parentView = parent ?: return
        val event = AccessibilityEvent.obtain(eventType).apply {
            packageName = context.packageName
            setSource(this@MushafPageCanvas, virtualViewId)
        }
        parentView.requestSendAccessibilityEvent(this, event)
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = pageAccessibilityProvider

    private fun isMarked(word: com.shazlka.qiraat.core.MushafWord): Boolean =
        qiraatEnabled && qiraatMarks?.let {
            it.wordMarks(word, qiraatFilter) != null &&
                it.selection(word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah, qiraatFilter) != null
        } == true

    private fun hitAt(x: Float, y: Float): PressHit {
        hitTestOverride?.let { return it(x, y) }
        val layout = currentLayout ?: return PressHit()
        return PressHit(PageHitTest.markedWord(layout, x, y, ::isMarked), PageHitTest.ayahKey(layout, x, y))
    }

    private fun cancelPress() {
        removeCallbacks(longPressTimer)
        perform(press.cancel())
    }

    private fun perform(effects: List<PressEffect>) {
        effects.forEach { effect ->
            when (effect) {
                is PressEffect.Tap -> {
                    val word = effect.hit.marked
                    if (word != null && onWordTap != null) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onWordTap?.invoke(word)
                    } else {
                        onPageTap?.invoke()
                    }
                }
                PressEffect.ReleaseToPager -> {
                    removeCallbacks(longPressTimer)
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                PressEffect.PressHaptic -> performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                PressEffect.SelectionHaptic -> performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                is PressEffect.ShowPeek -> {
                    val frame = currentLayout?.let { PageHitTest.frameOf(it, effect.word.id) }
                    val origin = IntArray(2).also(::getLocationInWindow)
                    val inWindow = frame?.let {
                        RectF(it.left + origin[0], it.top + origin[1], it.right + origin[0], it.bottom + origin[1])
                    } ?: RectF()
                    onPeek?.invoke(effect.word, inWindow)
                }
                PressEffect.HidePeek -> onPeek?.invoke(null, null)
                is PressEffect.OpenAyah -> onAyahOptions?.invoke(effect.ayah)
            }
        }
    }

    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.rgb(34, 29, 22)
        hinting = Paint.HINTING_OFF
    }
    private val decorationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(82, 65, 39)
        textAlign = Paint.Align.CENTER
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(145, 116, 67)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val isDark = when (appearance) {
            MushafAppearance.SYSTEM -> isSystemDark
            MushafAppearance.DARK, MushafAppearance.BLACK_PAGE -> true
            MushafAppearance.LIGHT, MushafAppearance.SEPIA, MushafAppearance.WHITE_PAGE -> false
        }
        val basePaper = if (appearance == MushafAppearance.SYSTEM) {
            if (isDark) MushafAppearance.DARK.paperColor else MushafAppearance.LIGHT.paperColor
        } else {
            appearance.paperColor
        }
        val baseInk = if (appearance == MushafAppearance.SYSTEM) {
            if (isDark) MushafAppearance.DARK.inkColor else MushafAppearance.LIGHT.inkColor
        } else {
            appearance.inkColor
        }
        val baseBrown = if (appearance == MushafAppearance.SYSTEM) {
            if (isDark) MushafAppearance.DARK.brownColor else MushafAppearance.LIGHT.brownColor
        } else {
            appearance.brownColor
        }
        val baseGold = if (appearance == MushafAppearance.SYSTEM) {
            if (isDark) MushafAppearance.DARK.goldColor else MushafAppearance.LIGHT.goldColor
        } else {
            appearance.goldColor
        }

        val paper = QiraatColor(basePaper.red.toDouble(), basePaper.green.toDouble(), basePaper.blue.toDouble())
        val tint = if (qiraatEnabled) qiraatMarks?.catalog?.let { QiraatPageTint.readerColor(qiraatFilter, it) } else null
        val currentPaperColor = (tint?.let { QiraatPageTint.mixed(paper, it) } ?: paper).toArgb()
        canvas.drawColor(currentPaperColor)
        val currentPage = page ?: return
        val fonts = fontStore ?: return
        if (width <= 0 || height <= 0) return

        val layout = PageLayout(currentPage, width.toFloat(), height.toFloat(), surahAyahCounts) { word, size ->
            fonts.measureToken(word.glyph, currentPage.number, size, glyphPaint)
        }
        currentLayout = layout
        cachedA11yNodes = null
        glyphPaint.textSize = layout.fontSize
        val defaultInkArgb = baseInk.toArgb()
        decorationPaint.color = baseBrown.toArgb()
        linePaint.color = baseGold.toArgb()

        val goldArgb = baseGold.toArgb()
        val ribbonArgb = if (isPageBookmarked || bookmarkedAyahs.isNotEmpty()) {
            val pagePaper = tint?.let { QiraatPageTint.mixed(paper, it) } ?: paper
            val ink = QiraatColor(baseInk.red.toDouble(), baseInk.green.toDouble(), baseInk.blue.toDouble())
            PageDecorations.bookmarkRibbonColor(pagePaper, ink).toArgb()
        } else 0
        if (isPageBookmarked) drawPageBookmarkRibbon(canvas, currentPage.isRightHandPage, ribbonArgb, goldArgb)

        layout.lines.forEach { line ->
            when (val content = line.content) {
                is LaidOutLineContent.Words -> content.boxes.forEach { box ->
                    val wordMarks = if (qiraatEnabled) qiraatMarks?.wordMarks(box.word, qiraatFilter) else null
                    if (box.word.id in highlightedWordIDs) {
                        markPaint.color = Color.argb(92, 255, 193, 7)
                        markPaint.style = Paint.Style.FILL
                        canvas.drawRoundRect(RectF(box.frame.left, box.frame.top, box.frame.right, box.frame.bottom), layout.fontSize * .08f, layout.fontSize * .08f, markPaint)
                    }

                    glyphPaint.color = wordMarks?.textColor?.let(::parseColor) ?: defaultInkArgb
                    val natural = fonts.measureToken(box.word.glyph, currentPage.number, layout.fontSize, glyphPaint)
                    val scale = box.frame.width / max(natural, 1f)
                    val metrics = glyphPaint.fontMetrics
                    val baseline = line.rect.centerY - (metrics.ascent + metrics.descent) / 2
                    canvas.save()
                    canvas.scale(scale, 1f, box.frame.right, baseline)
                    fonts.drawToken(canvas, box.word.glyph, currentPage.number, box.frame.right - natural, baseline, glyphPaint)
                    canvas.restore()
                    if (box.word.charType == CharType.END && box.word.ayahKey in bookmarkedAyahs) {
                        drawAyahBookmark(canvas, box.frame, ribbonArgb, goldArgb)
                    }
                    PageDecorations.memorizationMarker(box.word, showsAyahMarker, ayahStatuses)?.let {
                        drawMemorizationMarker(canvas, it, box.frame, defaultInkArgb)
                    }
                    wordMarks?.let { drawMarks(canvas, box.frame, it, layout.fontSize) }
                }
                is LaidOutLineContent.SurahHeader -> drawSurahHeader(
                    canvas = canvas,
                    surah = content.surah,
                    rect = line.rect,
                    fontSize = layout.fontSize,
                    paperColor = currentPaperColor,
                    isDark = isDark,
                    goldColor = baseGold.toArgb(),
                    brownColor = baseBrown.toArgb(),
                    inkColor = defaultInkArgb,
                )
                LaidOutLineContent.Basmala -> drawBasmala(canvas, line.rect, layout.fontSize, fonts)
                LaidOutLineContent.Empty -> Unit
            }
        }

        decorationPaint.textSize = width * 0.028f
        canvas.drawText(toArabicDigits(currentPage.number), width / 2f, layout.verticalMetrics.pageNumberY, decorationPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                removeCallbacks(longPressTimer)
                press.down(event.x, event.y, hitAt(event.x, event.y))
                postDelayed(longPressTimer, GestureThresholds.LONG_PRESS_MILLIS)
            }
            MotionEvent.ACTION_MOVE -> {
                perform(press.move(event.x, event.y) { hitAt(event.x, event.y) })
                // Once the finger travels the touch belongs to the pager.
                return press.isAwaitingLongPress || press.isScrubbing
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressTimer)
                perform(press.up())
            }
            // A second finger, or the pager / a system edge gesture taking over.
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelPress()
        }
        return true
    }

    /** A swallow-tailed ribbon: a rectangle with a notch of [notch] cut into its lower edge. */
    private fun ribbonPath(left: Float, top: Float, right: Float, bottom: Float, notch: Float) = Path().apply {
        moveTo(left, top)
        lineTo(right, top)
        lineTo(right, bottom)
        lineTo((left + right) / 2, bottom - notch)
        lineTo(left, bottom)
        close()
    }

    private fun fillAndOutline(canvas: Canvas, path: Path, fill: Int, outline: Int, outlineWidth: Float) {
        markPaint.style = Paint.Style.FILL
        markPaint.color = fill
        canvas.drawPath(path, markPaint)
        markPaint.style = Paint.Style.STROKE
        markPaint.strokeWidth = outlineWidth
        markPaint.color = outline
        canvas.drawPath(path, markPaint)
    }

    private fun drawPageBookmarkRibbon(canvas: Canvas, isRightHandPage: Boolean, color: Int, gold: Int) {
        val density = resources.displayMetrics.density
        val ribbon = PageDecorations.pageRibbon(width.toFloat(), height.toFloat(), density, isRightHandPage)
        val notch = ribbon.height * 0.28f
        fillAndOutline(canvas, ribbonPath(ribbon.left, ribbon.top, ribbon.right, ribbon.bottom, notch), color, gold, 1.2f * density)
        // The inner stitch line.
        val inset = 2f * density
        markPaint.strokeWidth = 0.6f * density
        markPaint.color = (gold and 0x00FFFFFF) or (153 shl 24)
        canvas.drawPath(
            Path().apply {
                moveTo(ribbon.left + inset, ribbon.top)
                lineTo(ribbon.right - inset, ribbon.top)
                lineTo(ribbon.right - inset, ribbon.bottom - inset * 1.5f)
                lineTo(ribbon.centerX, ribbon.bottom - notch - inset)
                lineTo(ribbon.left + inset, ribbon.bottom - inset * 1.5f)
                close()
            },
            markPaint,
        )
    }

    private fun drawAyahBookmark(canvas: Canvas, frame: Rect, color: Int, gold: Int) {
        val density = resources.displayMetrics.density
        val ribbon = PageDecorations.ayahRibbon(frame, density)
        val path = ribbonPath(ribbon.left, ribbon.top, ribbon.right, ribbon.bottom, ribbon.width * 0.35f)
        fillAndOutline(canvas, path, color, gold, 0.8f * density)
    }

    /**
     * A monochrome shape under the ayah-end marker (iOS): a filled disc (mastered), a ring with a centre dot
     * (memorized with errors) or a plain ring (needs the Mushaf). No hue, so it is never read as a Qiraat colour.
     */
    private fun drawMemorizationMarker(canvas: Canvas, status: MemorizationStatus, frame: Rect, ink: Int) {
        val density = resources.displayMetrics.density
        val disc = PageDecorations.memorizationDisc(frame, density)
        val size = disc.width
        val cy = disc.centerY
        markPaint.color = (ink and 0x00FFFFFF) or (140 shl 24)
        markPaint.strokeWidth = max(0.9f * density, size * 0.14f)
        markPaint.style = if (status == MemorizationStatus.MASTERED) Paint.Style.FILL else Paint.Style.STROKE
        val radius = if (status == MemorizationStatus.MASTERED) size / 2 else size / 2 - 0.5f * density
        canvas.drawCircle(disc.centerX, cy, radius, markPaint)
        if (status == MemorizationStatus.MEMORIZED_WITH_ERRORS) {
            markPaint.style = Paint.Style.FILL
            canvas.drawCircle(disc.centerX, cy, size * 0.15f, markPaint)
        }
    }

    private fun drawMarks(canvas: Canvas, frame: Rect, marks: WordMarks, fontSize: Float) {
        val thickness = max(1.2f, fontSize * 0.06f)
        val dot = max(3f, fontSize * 0.16f)

        marks.underline?.let { drawUnderline(canvas, frame, frame.bottom + thickness / 2f, it, false, thickness) }
        marks.dottedUnderline?.let {
            drawUnderline(canvas, frame, frame.bottom + thickness * 2.6f, it, true, thickness)
        }
        marks.familyDotColor?.let {
            markPaint.color = parseColor(it)
            markPaint.style = Paint.Style.FILL
            val radius = dot / 2f
            canvas.drawCircle(frame.left - dot * 0.2f, frame.top + dot * 0.5f, radius, markPaint)
        }
        marks.imalahDot?.let {
            val color = parseColor(it.color)
            markPaint.color = color
            val radius = dot / 2f
            val cx = frame.left - dot * 0.2f
            val cy = frame.bottom + thickness * 3.6f + dot * 0.5f
            if (it.filled) {
                markPaint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, radius, markPaint)
            } else {
                markPaint.style = Paint.Style.STROKE
                markPaint.strokeWidth = max(1f, dot * 0.28f)
                canvas.drawCircle(cx, cy, radius - markPaint.strokeWidth / 2f, markPaint)
            }
        }
    }

    private fun drawUnderline(canvas: Canvas, frame: Rect, y: Float, underline: QiraatUnderline, dotted: Boolean, thickness: Float) {
        markPaint.style = Paint.Style.STROKE
        markPaint.strokeWidth = if (dotted) thickness * 0.9f else thickness
        markPaint.pathEffect = if (dotted) android.graphics.DashPathEffect(floatArrayOf(thickness, thickness * 1.3f), 0f) else null
        when (underline) {
            is QiraatUnderline.Solid -> {
                markPaint.color = parseColor(underline.color)
                canvas.drawLine(frame.left, y, frame.right, y, markPaint)
            }
            is QiraatUnderline.Segments -> {
                val segment = frame.width / max(underline.colors.size, 1)
                underline.colors.forEachIndexed { i, color ->
                    markPaint.color = parseColor(color)
                    canvas.drawLine(frame.left + i * segment, y, frame.left + (i + 1) * segment, y, markPaint)
                }
            }
        }
        markPaint.pathEffect = null
    }

    private fun parseColor(hex: String) = runCatching { Color.parseColor(hex) }.getOrDefault(Color.GRAY)

    private fun getUthmanicTypeface(): Typeface? {
        QcfFontStore.cachedUthmanicHafsTypeface()?.let { return it }
        requestUthmanicTypefaceAsync(context, this)
        return null
    }

    internal data class BannerSliceBounds(
        val wingWidth: Int,
        val rightWingStart: Int,
        val midX: Int,
        val midWidth: Int,
    )

    companion object {
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val assetLock = Any()

        @Volatile
        private var uthmanicLoadStarted: Boolean = false

        private val pendingUthmanicViews = mutableListOf<WeakReference<View>>()

        internal val canonicalSurahTitles: Map<Int, String> = mapOf(
            1 to "الفَاتِحَةِ",
            2 to "البَقَرَةِ",
            3 to "آلِ عِمْرَانَ",
            4 to "النِّسَاءِ",
            5 to "المَائِدَةِ",
            6 to "الأَنْعَامِ",
            7 to "الأَعْرَافِ",
            8 to "الأَنْفَالِ",
            9 to "التَّوْبَةِ",
            10 to "يُونُسَ",
            11 to "هُودٍ",
            12 to "يُوسُفَ",
            13 to "الرَّعْدِ",
            14 to "إِبْرَاهِيمَ",
            15 to "الحِجْرِ",
            16 to "النَّحْلِ",
            17 to "الإِسْرَاءِ",
            18 to "الكَهْفِ",
            19 to "مَرْيَمَ",
            20 to "طه",
            21 to "الأَنْبِيَاءِ",
            22 to "الحَجِّ",
            23 to "المُؤْمِنُونَ",
            24 to "النُّورِ",
            25 to "الفُرْقَانِ",
            26 to "الشُّعَرَاءِ",
            27 to "النَّمْلِ",
            28 to "القَصَصِ",
            29 to "العَنْكَبُوتِ",
            30 to "الرُّومِ",
            31 to "لُقْمَانَ",
            32 to "السَّجْدَةِ",
            33 to "الأَحْزَابِ",
            34 to "سَبَإٍ",
            35 to "فَاطِرٍ",
            36 to "يس",
            37 to "الصَّافَّاتِ",
            38 to "ص",
            39 to "الزُّمَرِ",
            40 to "غَافِرٍ",
            41 to "فُصِّلَتْ",
            42 to "الشُّورَى",
            43 to "الزُّخْرُفِ",
            44 to "الدُّخَانِ",
            45 to "الجَاثِيَةِ",
            46 to "الأَحْقَافِ",
            47 to "مُحَمَّدٍ",
            48 to "الفَتْحِ",
            49 to "الحُجُرَاتِ",
            50 to "ق",
            51 to "الذَّارِيَاتِ",
            52 to "الطُّورِ",
            53 to "النَّجْمِ",
            54 to "القَمَرِ",
            55 to "الرَّحْمَٰنِ",
            56 to "الوَاقِعَةِ",
            57 to "الحَدِيدِ",
            58 to "المُجَادَلَةِ",
            59 to "الحَشْرِ",
            60 to "المُمْتَحَنَةِ",
            61 to "الصَّفِّ",
            62 to "الجُمُعَةِ",
            63 to "المُنَافِقُونَ",
            64 to "التَّغَابُنِ",
            65 to "الطَّلَاقِ",
            66 to "التَّحْرِيمِ",
            67 to "المُلْكِ",
            68 to "القَلَمِ",
            69 to "الحَاقَّةِ",
            70 to "المَعَارِجِ",
            71 to "نُوحٍ",
            72 to "الجِنِّ",
            73 to "المُزَّمِّلِ",
            74 to "المُدَّثِّرِ",
            75 to "القِيَامَةِ",
            76 to "الإِنْسَانِ",
            77 to "المُرْسَلَاتِ",
            78 to "النَّبَإِ",
            79 to "النَّازِعَاتِ",
            80 to "عَبَسَ",
            81 to "التَّكْوِيرِ",
            82 to "الانْفِطَارِ",
            83 to "المُطَفِّفِينَ",
            84 to "الانْشِقَاقِ",
            85 to "البُرُوجِ",
            86 to "الطَّارِقِ",
            87 to "الأَعْلَى",
            88 to "الغَاشِيَةِ",
            89 to "الفَجْرِ",
            90 to "البَلَدِ",
            91 to "الشَّمْسِ",
            92 to "اللَّيْلِ",
            93 to "الضُّحَى",
            94 to "الشَّرْحِ",
            95 to "التِّينِ",
            96 to "العَلَقِ",
            97 to "القَدْرِ",
            98 to "البَيِّنَةِ",
            99 to "الزَّلْزَلَةِ",
            100 to "العَادِيَاتِ",
            101 to "القَارِعَةِ",
            102 to "التَّكَاثُرِ",
            103 to "العَصْرِ",
            104 to "الهُمَزَةِ",
            105 to "الفِيلِ",
            106 to "قُرَيْشٍ",
            107 to "المَاعُونِ",
            108 to "الكَوْثَرِ",
            109 to "الكَافِرُونَ",
            110 to "النَّصْرِ",
            111 to "المَسَدِ",
            112 to "الإِخْلَاصِ",
            113 to "الفَلَقِ",
            114 to "النَّاسِ",
        )

        internal fun computeBannerSliceBounds(width: Int, height: Int): BannerSliceBounds? {
            if (width < 4 || height <= 0) return null
            val scale = height / 60f
            val wingPx = (180f * scale).roundToInt().coerceAtMost(width / 2)
            if (wingPx <= 0) return null
            val midX = (220f * scale).roundToInt().coerceIn(0, width - 2)
            val midW = max(2, (20f * scale).roundToInt()).coerceAtMost(width - midX)
            if (midW <= 0) return null
            return BannerSliceBounds(
                wingWidth = wingPx,
                rightWingStart = width - wingPx,
                midX = midX,
                midWidth = midW,
            )
        }

        internal fun formatSurahBannerTitle(
            surah: Int,
            surahNames: Map<Int, String>,
            useCanonical: Boolean = true,
        ): String {
            val rawName = if (useCanonical) {
                canonicalSurahTitles[surah] ?: surahNames[surah] ?: surah.toString()
            } else {
                surahNames[surah] ?: canonicalSurahTitles[surah] ?: surah.toString()
            }
            return if (rawName.startsWith("سورة") || rawName.startsWith("سُورَة")) {
                rawName
            } else {
                "سُورَةُ $rawName"
            }
        }

        private fun requestUthmanicTypefaceAsync(context: Context, view: View) {
            val shouldStart = synchronized(assetLock) {
                if (QcfFontStore.cachedUthmanicHafsTypeface() != null) return
                pendingUthmanicViews.add(WeakReference(view))
                if (uthmanicLoadStarted) {
                    false
                } else {
                    uthmanicLoadStarted = true
                    true
                }
            }
            if (shouldStart) {
                val appContext = context.applicationContext
                ioScope.launch {
                    val loaded = runCatching {
                        QcfFontStore.uthmanicHafsTypeface(appContext.assets)
                    }.getOrNull()
                    val viewsToNotify = synchronized(assetLock) {
                        val snapshot = pendingUthmanicViews.toList()
                        pendingUthmanicViews.clear()
                        snapshot
                    }
                    if (loaded != null) {
                        viewsToNotify.forEach { it.get()?.postInvalidate() }
                    }
                }
            }
        }
    }

    private fun drawSurahHeader(
        canvas: Canvas,
        surah: Int,
        rect: Rect,
        fontSize: Float,
        paperColor: Int,
        isDark: Boolean,
        goldColor: Int,
        brownColor: Int,
        inkColor: Int,
    ) {
        val insetX = max(2f, width * 0.008f)
        val insetY = max(1.5f, rect.height * 0.08f)
        val frame = RectF(
            rect.left + insetX,
            rect.top + insetY,
            rect.right - insetX,
            rect.bottom - insetY,
        )
        val strokeColor = if (isDark) goldColor else brownColor

        markPaint.style = Paint.Style.FILL
        markPaint.color = paperColor
        canvas.drawRect(frame, markPaint)

        val art = surahBannerStyle.art
        if (art != null) {
            val prefix = "سُورَةُ "
            val drawn = SurahBannerRenderer.draw(
                canvas = canvas,
                view = this,
                art = art,
                frame = frame,
                title = formatSurahBannerTitle(surah, surahNames, useCanonical = true),
                prefixLength = prefix.length,
                surahNumber = surah,
                ayahCount = surahAyahCounts[surah] ?: 0,
                typeface = getUthmanicTypeface(),
            )
            if (drawn) return
            if (!SurahBannerBitmapCache.gaveUp(art.asset)) {
                drawFallbackSurahHeader(canvas, surah, frame, fontSize, strokeColor, inkColor, paperColor)
                return
            }
            // As iOS: a banner whose pieces cannot be loaded gives way to the classic one.
        }

        val parts = SurahBannerBitmapCache.request(context, SurahBannerBitmapCache.CLASSIC_ASSET, this)
        if (parts != null) {
            val wingWidth = frame.height() * 3.0f
            val leftWingRect = RectF(frame.left, frame.top, frame.left + wingWidth, frame.bottom)
            val rightWingRect = RectF(frame.right - wingWidth, frame.top, frame.right, frame.bottom)
            val midRect = RectF(leftWingRect.right, frame.top, max(leftWingRect.right, rightWingRect.left), frame.bottom)

            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(strokeColor, PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(parts.left, null, leftWingRect, tintPaint)
            canvas.drawBitmap(parts.right, null, rightWingRect, tintPaint)
            if (midRect.width() > 0f) {
                canvas.drawBitmap(parts.middle, null, midRect, tintPaint)
            }

            val rightOvalCenterX = frame.right - frame.height() * 1.9833333f
            drawHeaderNumber(canvas, surah, rightOvalCenterX, frame, inkColor)

            val ayahCount = surahAyahCounts[surah] ?: 0
            val leftOvalCenterX = frame.left + frame.height() * 1.95f
            drawHeaderNumber(canvas, ayahCount, leftOvalCenterX, frame, inkColor)

            val titleStr = formatSurahBannerTitle(surah, surahNames, useCanonical = true)
            val cartoucheMidX = frame.centerX()
            val maxCartoucheWidth = max(80f, rightWingRect.left - leftWingRect.right) * 0.88f
            val targetWidth = 0.82f * maxCartoucheWidth
            val baseSize = frame.height() * 0.52f

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textAlign = Paint.Align.CENTER
                typeface = getUthmanicTypeface() ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = baseSize
            }
            val initialWidth = titlePaint.measureText(titleStr)
            if (initialWidth > maxCartoucheWidth && initialWidth > 0f) {
                titlePaint.textSize = max(frame.height() * 0.34f, baseSize * (maxCartoucheWidth / initialWidth))
            } else if (initialWidth < targetWidth && initialWidth > 0f) {
                titlePaint.textSize = min(frame.height() * 0.58f, baseSize * (targetWidth / initialWidth))
            }

            val metrics = titlePaint.fontMetrics
            val baseline = frame.centerY() - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText(titleStr, cartoucheMidX, baseline, titlePaint)
        } else {
            drawFallbackSurahHeader(canvas, surah, frame, fontSize, strokeColor, inkColor, paperColor)
        }
    }

    private fun drawHeaderNumber(canvas: Canvas, value: Int, centerX: Float, frame: RectF, color: Int) {
        val text = toArabicDigits(value)
        val maxWidth = frame.height() * 0.5f
        val fontSize = frame.height() * 0.5f
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = fontSize
        }
        val measuredWidth = numPaint.measureText(text)
        if (measuredWidth > maxWidth && measuredWidth > 0f) {
            numPaint.textSize = fontSize * (maxWidth / measuredWidth)
        }
        val metrics = numPaint.fontMetrics
        val baseline = frame.centerY() - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, centerX, baseline, numPaint)
    }

    private fun drawFallbackSurahHeader(
        canvas: Canvas,
        surah: Int,
        frame: RectF,
        fontSize: Float,
        strokeColor: Int,
        titleColor: Int,
        paperColor: Int,
    ) {
        val cornerRadius = frame.height() * 0.22f
        markPaint.style = Paint.Style.FILL
        markPaint.color = paperColor
        canvas.drawRoundRect(frame, cornerRadius, cornerRadius, markPaint)

        val outerStroke = max(1.5f, width * 0.0035f)
        linePaint.strokeWidth = outerStroke
        linePaint.style = Paint.Style.STROKE
        linePaint.color = strokeColor
        canvas.drawRoundRect(frame, cornerRadius, cornerRadius, linePaint)

        val title = formatSurahBannerTitle(surah, surahNames, useCanonical = false)
        decorationPaint.typeface = getUthmanicTypeface() ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        decorationPaint.textSize = 0.65f * fontSize
        decorationPaint.color = titleColor
        val metrics = decorationPaint.fontMetrics
        val baseline = frame.centerY() - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(title, frame.centerX(), baseline, decorationPaint)
    }

    private fun drawIslamicDiamond(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val path = Path().apply {
            moveTo(cx, cy - size)
            lineTo(cx + size, cy)
            lineTo(cx, cy + size)
            lineTo(cx - size, cy)
            close()
        }
        val origStyle = paint.style
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.style = origStyle
    }

    private fun drawBasmala(canvas: Canvas, rect: Rect, fontSize: Float, fonts: QcfFontStore) {
        val size = fontSize * 1.05f
        val glyphs = listOf("\uFC41", "\uFC42", "\uFC43", "\uFC44")
        glyphPaint.textSize = size
        val widths = glyphs.map { fonts.measureToken(it, 1, size, glyphPaint) }
        val gap = fontSize * com.shazlka.qiraat.core.PageLayoutConstants.CENTRED_GAP_EM
        var x = rect.centerX + (widths.sum() + gap * (glyphs.size - 1)) / 2
        val metrics = glyphPaint.fontMetrics
        val baseline = rect.centerY - (metrics.ascent + metrics.descent) / 2
        glyphs.forEachIndexed { index, glyph ->
            fonts.drawToken(canvas, glyph, 1, x - widths[index], baseline, glyphPaint)
            x -= widths[index] + gap
        }
    }

    private fun toArabicDigits(number: Int): String = number.toString().map { "٠١٢٣٤٥٦٧٨٩"[it.digitToInt()] }.joinToString("")
}
