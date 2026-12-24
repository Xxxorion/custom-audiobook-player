package com.example.audiobook

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Shader
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// -----------------------------------------------------------------------------
// SharedPreferences keys & constants for the 3 new eBook reader features
// -----------------------------------------------------------------------------
const val PREF_EBOOK_READING_MODE = "ebook_reading_mode"
const val READING_MODE_PAGE_CURL = "PAGE_CURL"
const val READING_MODE_SIMPLE_SLIDE = "SIMPLE_SLIDE"
const val READING_MODE_CONTINUOUS_SCROLL = "CONTINUOUS_SCROLL"

const val PREF_EBOOK_FOOTER_MODE = "ebook_footer_mode"
const val FOOTER_MODE_CHAPTER_TIME = "CHAPTER_TIME"
const val FOOTER_MODE_BOOK_TIME = "BOOK_TIME"
const val FOOTER_MODE_CHAPTER_PAGES = "CHAPTER_PAGES"

const val PREF_READING_PACE_CPM = "ebook_reading_pace_cpm"
const val PREF_READING_PACE_SAMPLES = "ebook_reading_pace_samples"

const val PREF_VOLUME_KEY_PAGE_TURN = "volume_key_page_turn"

const val DEFAULT_READING_CHARS_PER_MIN = 1200f
const val MIN_READING_CHARS_PER_MIN = 250f
const val MAX_READING_CHARS_PER_MIN = 4500f
const val MAX_ACTIVE_READING_INTERVAL_MS = 120_000L // 2-minute idle pause cutoff
const val MIN_ACTIVE_READING_INTERVAL_MS = 1_500L
const val MIN_PACE_SAMPLE_CHARS = 40

// -----------------------------------------------------------------------------
// 1. Adaptive "Time Left in Chapter & Book" logic (pure & unit-testable)
// -----------------------------------------------------------------------------
data class ReadingPaceState(
    val charsPerMinute: Float = DEFAULT_READING_CHARS_PER_MIN,
    val sampleCount: Int = 0
)

data class BookReadingProgress(
    val chapterRemainingChars: Int,
    val bookRemainingChars: Int,
    val totalBookChars: Int,
    val bookPercent: Int
)

fun loadReadingPaceState(prefs: SharedPreferences): ReadingPaceState {
    val savedCpm = prefs.getFloat(PREF_READING_PACE_CPM, DEFAULT_READING_CHARS_PER_MIN)
        .coerceIn(MIN_READING_CHARS_PER_MIN, MAX_READING_CHARS_PER_MIN)
    val samples = prefs.getInt(PREF_READING_PACE_SAMPLES, 0).coerceAtLeast(0)
    return ReadingPaceState(charsPerMinute = savedCpm, sampleCount = samples)
}

fun saveReadingPaceState(prefs: SharedPreferences, state: ReadingPaceState) {
    prefs.edit()
        .putFloat(
            PREF_READING_PACE_CPM,
            state.charsPerMinute.coerceIn(MIN_READING_CHARS_PER_MIN, MAX_READING_CHARS_PER_MIN)
        )
        .putInt(PREF_READING_PACE_SAMPLES, state.sampleCount.coerceAtLeast(0))
        .apply()
}

/**
 * Updates the rolling average reading speed from an observed reading interval.
 * Ignores idle pauses longer than 2 minutes (120,000 ms), ultra-fast skimming (<1.5s),
 * and tiny page/scroll deltas (<40 chars).
 */
fun recordReadingPaceSample(
    current: ReadingPaceState,
    charsRead: Int,
    elapsedMs: Long
): ReadingPaceState {
    if (charsRead < MIN_PACE_SAMPLE_CHARS) return current
    if (elapsedMs < MIN_ACTIVE_READING_INTERVAL_MS || elapsedMs > MAX_ACTIVE_READING_INTERVAL_MS) {
        return current
    }
    val rawCpm = (charsRead.toFloat() * 60_000f) / elapsedMs.toFloat()
    val clampedSample = rawCpm.coerceIn(MIN_READING_CHARS_PER_MIN, MAX_READING_CHARS_PER_MIN)

    // Smooth rolling EMA: start blending gently until enough samples are collected
    val alpha = if (current.sampleCount < 4) 0.25f else 0.18f
    val blendedCpm = (current.charsPerMinute * (1f - alpha) + clampedSample * alpha)
        .coerceIn(MIN_READING_CHARS_PER_MIN, MAX_READING_CHARS_PER_MIN)

    return ReadingPaceState(
        charsPerMinute = blendedCpm,
        sampleCount = (current.sampleCount + 1).coerceAtMost(100_000)
    )
}

fun calculateBookReadingProgress(
    chapters: List<EbookChapter>,
    currentChapterIndex: Int,
    currentCharOffset: Int
): BookReadingProgress {
    if (chapters.isEmpty()) {
        return BookReadingProgress(0, 0, 0, 0)
    }
    val safeChapIdx = currentChapterIndex.coerceIn(0, chapters.lastIndex)
    var totalBookChars = 0
    var charsBeforeCurrentChapter = 0

    for (i in chapters.indices) {
        val len = chapters[i].bodyText.length
        totalBookChars += len
        if (i < safeChapIdx) {
            charsBeforeCurrentChapter += len
        }
    }

    val currChapLen = chapters[safeChapIdx].bodyText.length
    val safeOffset = currentCharOffset.coerceIn(0, currChapLen)
    val chapterRemaining = (currChapLen - safeOffset).coerceAtLeast(0)
    val readBookChars = (charsBeforeCurrentChapter + safeOffset).coerceIn(0, totalBookChars)
    val bookRemaining = (totalBookChars - readBookChars).coerceAtLeast(0)

    val bookPct = if (totalBookChars > 0) {
        ((readBookChars.toFloat() / totalBookChars.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    } else {
        (((safeChapIdx + 1).toFloat() / chapters.size.toFloat()) * 100f).roundToInt().coerceIn(1, 100)
    }

    return BookReadingProgress(
        chapterRemainingChars = chapterRemaining,
        bookRemainingChars = bookRemaining,
        totalBookChars = totalBookChars,
        bookPercent = bookPct
    )
}

fun formatRemainingReadingTime(remainingChars: Int, charsPerMinute: Float): String {
    if (remainingChars <= 0) return "< 1m"
    val safeCpm = charsPerMinute.coerceIn(MIN_READING_CHARS_PER_MIN, MAX_READING_CHARS_PER_MIN)
    val exactMinutes = remainingChars.toDouble() / safeCpm.toDouble()
    if (exactMinutes < 1.0) return "< 1m"

    val totalMinutes = ceil(exactMinutes).toInt().coerceAtLeast(1)
    if (totalMinutes < 60) {
        return "${totalMinutes}m"
    }
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return if (mins == 0) "${hours}h" else "${hours}h ${mins}m"
}

fun nextEbookFooterMode(currentMode: String): String {
    return when (currentMode) {
        FOOTER_MODE_CHAPTER_TIME -> FOOTER_MODE_BOOK_TIME
        FOOTER_MODE_BOOK_TIME -> FOOTER_MODE_CHAPTER_PAGES
        else -> FOOTER_MODE_CHAPTER_TIME
    }
}

fun buildEbookFooterLabel(
    footerMode: String,
    isVisualPageMode: Boolean,
    pagesLeftLabel: String,
    progress: BookReadingProgress,
    charsPerMinute: Float,
    fallbackChapterPercent: Int
): String {
    if (isVisualPageMode) {
        return "$pagesLeftLabel ($fallbackChapterPercent%)"
    }
    val pct = if (progress.totalBookChars > 0) progress.bookPercent else fallbackChapterPercent
    return when (footerMode) {
        FOOTER_MODE_CHAPTER_TIME -> {
            val timeStr = formatRemainingReadingTime(progress.chapterRemainingChars, charsPerMinute)
            "$timeStr left in chapter • $pct%"
        }
        FOOTER_MODE_BOOK_TIME -> {
            val timeStr = formatRemainingReadingTime(progress.bookRemainingChars, charsPerMinute)
            "$timeStr left in book • $pct%"
        }
        else -> "$pagesLeftLabel ($pct%)"
    }
}

// -----------------------------------------------------------------------------
// 2. Volume-Key Page Turning interception guard (pure & unit-testable)
// -----------------------------------------------------------------------------
fun shouldInterceptVolumeKeyForEbook(
    settingEnabled: Boolean,
    isEbookReaderActive: Boolean,
    isAudiobookPlaying: Boolean,
    isEbookTtsPlaying: Boolean,
    isModalBlocking: Boolean = false
): Boolean {
    if (!settingEnabled) return false
    if (!isEbookReaderActive) return false
    if (isAudiobookPlaying) return false
    if (isEbookTtsPlaying) return false
    if (isModalBlocking) return false
    return true
}

// -----------------------------------------------------------------------------
// 3a. Simple Slide horizontal page transition renderer (no 3D curl mesh)
// -----------------------------------------------------------------------------
internal fun drawSimpleSlideTransition(
    nativeCanvas: AndroidCanvas,
    currentBitmap: Bitmap,
    neighborBitmap: Bitmap,
    width: Float,
    height: Float,
    direction: Int, // 1 = forward (sliding left), -1 = backward (sliding right)
    progress: Float, // 0f = current page centered, 1f = neighbor page centered
    isDarkReader: Boolean,
    paint: AndroidPaint,
    shadowPaint: AndroidPaint
) {
    val p = progress.coerceIn(0f, 1f)
    if (direction == 1) {
        val currentLeft = -width * p
        val nextLeft = width * (1f - p)
        nativeCanvas.drawBitmap(currentBitmap, currentLeft, 0f, paint)
        nativeCanvas.drawBitmap(neighborBitmap, nextLeft, 0f, paint)
        // Subtle vertical shadow along the incoming page's left edge
        val seamX = nextLeft
        val shadowW = 28f
        if (seamX > 0f && seamX < width) {
            val peakAlpha = if (isDarkReader) 0x58000000 else 0x26000000
            shadowPaint.shader = LinearGradient(
                seamX - shadowW, 0f, seamX, 0f,
                intArrayOf(0x00000000, peakAlpha),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            nativeCanvas.drawRect((seamX - shadowW).coerceAtLeast(0f), 0f, seamX, height, shadowPaint)
        }
    } else if (direction == -1) {
        val currentLeft = width * p
        val prevLeft = -width * (1f - p)
        nativeCanvas.drawBitmap(prevBitmapSafe(neighborBitmap), prevLeft, 0f, paint)
        nativeCanvas.drawBitmap(currentBitmap, currentLeft, 0f, paint)
        // Subtle vertical shadow along the outgoing current page's left edge
        val seamX = currentLeft
        val shadowW = 28f
        if (seamX > 0f && seamX < width) {
            val peakAlpha = if (isDarkReader) 0x58000000 else 0x26000000
            shadowPaint.shader = LinearGradient(
                seamX - shadowW, 0f, seamX, 0f,
                intArrayOf(0x00000000, peakAlpha),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            nativeCanvas.drawRect((seamX - shadowW).coerceAtLeast(0f), 0f, seamX, height, shadowPaint)
        }
    }
}

private fun prevBitmapSafe(bmp: Bitmap): Bitmap = bmp

// -----------------------------------------------------------------------------
// 3b. Continuous Scroll mode composable
// -----------------------------------------------------------------------------
private fun resolveComposeFontFamily(fontFamilyKey: String): FontFamily {
    return when (fontFamilyKey.uppercase()) {
        "SANS" -> FontFamily.SansSerif
        "BOOK", "SERIF" -> FontFamily.Serif
        else -> FontFamily.Serif
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContinuousScrollChapterView(
    chapterTitle: String,
    bodyText: String,
    scrollState: ScrollState,
    bgColor: Color,
    textColor: Color,
    accentColor: Color,
    linkColor: Color,
    fontSizeSp: Float,
    fontFamilyKey: String,
    lineHeightMultiplier: Float,
    marginScale: Float,
    paragraphSpacingDp: Float,
    isJustified: Boolean,
    isDarkReader: Boolean,
    chapterHighlights: List<EbookHighlight>,
    activeTtsSentence: String?,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    nextChapterTitle: String?,
    onToggleBars: () -> Unit,
    onSelectPassage: (String) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val composeFontFamily = remember(fontFamilyKey) { resolveComposeFontFamily(fontFamilyKey) }
    val horizontalPadDp = (22f * marginScale.coerceIn(0.6f, 1.6f)).dp
    val lineHeightSp = (fontSizeSp * lineHeightMultiplier.coerceIn(1.15f, 2.0f)).sp
    val textAlign = if (isJustified) TextAlign.Justify else TextAlign.Start

    val paragraphs = remember(bodyText) {
        bodyText.split(Regex("\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .pointerInput(onToggleBars) {
                detectTapGestures(
                    onTap = { onToggleBars() }
                )
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .widthIn(max = 760.dp)
                .padding(horizontal = horizontalPadDp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(paragraphSpacingDp.coerceIn(4f, 28f).dp)
        ) {
            if (hasPrevChapter) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onPrevChapter,
                        modifier = Modifier.testTag("scroll_prev_chapter_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Previous chapter",
                            tint = accentColor.copy(alpha = 0.78f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Previous Chapter",
                            fontSize = 13.sp,
                            color = accentColor.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            if (chapterTitle.isNotBlank()) {
                Text(
                    text = chapterTitle,
                    fontSize = (fontSizeSp * 1.32f).sp,
                    lineHeight = (fontSizeSp * 1.32f * 1.18f).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = composeFontFamily,
                    color = accentColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = (fontSizeSp * 0.55f).dp)
                )
            }

            if (paragraphs.isEmpty()) {
                Text(
                    text = bodyText.ifBlank { "No text available for this chapter." },
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    fontFamily = composeFontFamily,
                    color = textColor,
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                paragraphs.forEach { para ->
                    val annotatedPara = remember(para, chapterHighlights, activeTtsSentence, isDarkReader) {
                        buildAnnotatedString {
                            append(para)
                            for (hl in chapterHighlights) {
                                if (hl.text.length >= 4) {
                                    var idx = para.indexOf(hl.text, ignoreCase = true)
                                    while (idx >= 0) {
                                        val end = (idx + hl.text.length).coerceAtMost(para.length)
                                        val bgArgb = parseScrollHighlightArgb(hl.colorHex, isDarkReader)
                                        addStyle(
                                            style = SpanStyle(background = Color(bgArgb)),
                                            start = idx,
                                            end = end
                                        )
                                        idx = para.indexOf(hl.text, end, ignoreCase = true)
                                    }
                                }
                            }
                            if (!activeTtsSentence.isNullOrBlank() && activeTtsSentence.length >= 3) {
                                val ttsStart = para.indexOf(activeTtsSentence)
                                if (ttsStart >= 0) {
                                    val ttsEnd = (ttsStart + activeTtsSentence.length).coerceAtMost(para.length)
                                    val ttsBg = if (isDarkReader) Color(0x77D4AF37) else Color(0x88F5C542)
                                    addStyle(
                                        style = SpanStyle(background = ttsBg),
                                        start = ttsStart,
                                        end = ttsEnd
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = annotatedPara,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp,
                        fontFamily = composeFontFamily,
                        color = textColor,
                        textAlign = textAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                onClick = { onToggleBars() },
                                onLongClick = { onSelectPassage(para) }
                            )
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = accentColor.copy(alpha = 0.18f))
            Spacer(Modifier.height(10.dp))

            if (hasNextChapter) {
                Surface(
                    color = accentColor.copy(alpha = if (isDarkReader) 0.14f else 0.10f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .border(1.dp, accentColor.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                        .clickable { onNextChapter() }
                        .testTag("scroll_next_chapter_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "NEXT CHAPTER",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            if (!nextChapterTitle.isNullOrBlank()) {
                                Text(
                                    text = nextChapterTitle,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Advance to next chapter",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "End of Book",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = textColor.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            }

            // Generous bottom breathing room so the last lines & button clear floating bars
            Spacer(Modifier.height(64.dp))
        }
    }
}

private fun parseScrollHighlightArgb(colorHex: String, isDarkReader: Boolean): Int {
    val alpha = if (isDarkReader) 0x66 else 0x72
    return try {
        val raw = android.graphics.Color.parseColor(colorHex.trim())
        (alpha shl 24) or (raw and 0x00FFFFFF)
    } catch (_: Throwable) {
        (alpha shl 24) or 0x00F5C542
    }
}
