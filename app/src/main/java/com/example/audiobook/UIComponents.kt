package com.example.audiobook

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

fun formatTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val hours = minutes / 60L
    val remainingMinutes = minutes % 60L

    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, remainingMinutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", remainingMinutes, seconds)
    }
}

private fun speedAdjustedMs(remainingAudioMs: Long, speed: Float): Long {
    val safeSpeed = speed.coerceIn(0.5f, 3.0f)
    return (remainingAudioMs.coerceAtLeast(0L) / safeSpeed).toLong()
}

@Composable
fun SymmetricalSkipIcon(
    seconds: Int,
    isForward: Boolean,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    iconSize: Dp = 40.dp,
    fontSize: TextUnit = 10.5.sp
) {
    Box(
        modifier = Modifier.size(iconSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 2.4.dp.toPx()
            val pad = strokePx * 1.4f
            val arcDiameter = size.minDimension - (pad * 2f)
            val topLeft = Offset(pad, pad)
            val arcSize = Size(arcDiameter, arcDiameter)

            val startAngle = if (isForward) -65f else -115f
            val sweepAngle = if (isForward) 300f else -300f

            drawArc(
                color = tint,
                startAngle = startAngle,
                sweepAngle = sweepAngle,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            val cx = size.width / 2f
            val topY = pad
            val arrowW = 5.5.dp.toPx()
            val arrowH = 4.8.dp.toPx()
            val dir = if (isForward) 1f else -1f
            val tipX = cx + (dir * 2.5.dp.toPx())

            val headPath = Path().apply {
                moveTo(tipX, topY)
                lineTo(tipX - (dir * arrowW), topY - arrowH)
                lineTo(tipX - (dir * arrowW), topY + arrowH)
                close()
            }
            drawPath(path = headPath, color = tint)
        }
        Text(
            text = "$seconds",
            color = tint,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

data class ReadingStreakSnapshot(
    val streakDays: Int,
    val bestStreakDays: Int,
    val todayMinutes: Int,
    val todayPages: Int,
    val totalPagesRead: Int,
    val totalEbookMinutes: Int
)

private fun currentDayKey(cal: Calendar = Calendar.getInstance()): String {
    return String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )
}

private fun yesterdayDayKey(): String {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -1)
    return currentDayKey(cal)
}

fun loadReadingStreakSnapshot(prefs: SharedPreferences): ReadingStreakSnapshot {
    val today = currentDayKey()
    val yesterday = yesterdayDayKey()
    val lastDay = prefs.getString("stats_last_read_day", "") ?: ""

    var streak = prefs.getInt("stats_current_streak_days", 0)
    if (lastDay.isNotEmpty() && lastDay != today && lastDay != yesterday) {
        streak = 0
    }
    val best = prefs.getInt("stats_best_streak_days", streak).coerceAtLeast(streak)
    val todayMins = if (lastDay == today) prefs.getInt("stats_today_minutes", 0) else 0
    val todayPgs = if (lastDay == today) prefs.getInt("stats_today_pages", 0) else 0
    val totalPgs = prefs.getInt("stats_total_pages", 0)
    val totalMins = prefs.getInt("stats_total_ebook_minutes", 0)

    return ReadingStreakSnapshot(
        streakDays = streak,
        bestStreakDays = best,
        todayMinutes = todayMins,
        todayPages = todayPgs,
        totalPagesRead = totalPgs,
        totalEbookMinutes = totalMins
    )
}

fun recordReadingActivity(
    prefs: SharedPreferences,
    pagesAdded: Int = 0,
    minutesAdded: Int = 0
): ReadingStreakSnapshot {
    val today = currentDayKey()
    val yesterday = yesterdayDayKey()
    val lastDay = prefs.getString("stats_last_read_day", "") ?: ""

    var streak = prefs.getInt("stats_current_streak_days", 0)
    var todayMins = if (lastDay == today) prefs.getInt("stats_today_minutes", 0) else 0
    var todayPgs = if (lastDay == today) prefs.getInt("stats_today_pages", 0) else 0

    if (lastDay != today) {
        streak = if (lastDay == yesterday) streak + 1 else 1
    } else if (streak <= 0) {
        streak = 1
    }

    todayMins = (todayMins + minutesAdded).coerceAtLeast(0)
    todayPgs = (todayPgs + pagesAdded).coerceAtLeast(0)
    val totalPgs = (prefs.getInt("stats_total_pages", 0) + pagesAdded).coerceAtLeast(0)
    val totalMins = (prefs.getInt("stats_total_ebook_minutes", 0) + minutesAdded).coerceAtLeast(0)
    val best = max(prefs.getInt("stats_best_streak_days", 1), streak)

    prefs.edit()
        .putString("stats_last_read_day", today)
        .putInt("stats_current_streak_days", streak)
        .putInt("stats_best_streak_days", best)
        .putInt("stats_today_minutes", todayMins)
        .putInt("stats_today_pages", todayPgs)
        .putInt("stats_total_pages", totalPgs)
        .putInt("stats_total_ebook_minutes", totalMins)
        .apply()

    return ReadingStreakSnapshot(
        streakDays = streak,
        bestStreakDays = best,
        todayMinutes = todayMins,
        todayPages = todayPgs,
        totalPagesRead = totalPgs,
        totalEbookMinutes = totalMins
    )
}

@Composable
fun ReadingStreakStatsCard(
    snapshot: ReadingStreakSnapshot,
    totalAudioListenMs: Long,
    completedAudioBooks: Int,
    onClick: () -> Unit
) {
    val totalCombinedMinutes = snapshot.totalEbookMinutes + (totalAudioListenMs / 60_000L).toInt()
    val activeStreak = snapshot.streakDays.coerceAtLeast(1)

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "$activeStreak Day Reading Streak",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Today: ${snapshot.todayMinutes}m • ${snapshot.todayPages} pgs  |  Total: ${totalCombinedMinutes}m",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Reading Insights",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun ReadingInsightsDialog(
    snapshot: ReadingStreakSnapshot,
    totalAudioListenMs: Long,
    completedAudioBooks: Int,
    ebooksCount: Int,
    onDismiss: () -> Unit
) {
    val audioMins = (totalAudioListenMs / 60_000L).toInt()
    val combinedMins = snapshot.totalEbookMinutes + audioMins

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Reading Streak & Insights", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${snapshot.streakDays.coerceAtLeast(1)} Days",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text("Current Streak", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${snapshot.bestStreakDays.coerceAtLeast(1)} Days",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text("Best Streak", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                HorizontalDivider()

                Text("Today's Activity", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("• Reading Time Today: ${snapshot.todayMinutes} min")
                Text("• Pages Turned Today: ${snapshot.todayPages} pages")

                HorizontalDivider()

                Text("All-Time Library Totals", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("• Combined Reading & Listening: $combinedMins min")
                Text("• Total eBook Pages Turned: ${snapshot.totalPagesRead} pages")
                Text("• Audiobook Listen Time: ${formatTime(totalAudioListenMs)}")
                Text("• Completed Audiobooks: $completedAudioBooks  •  eBooks on Shelf: $ebooksCount")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        }
    )
}

private fun extractSentencesFromPage(leftText: String, rightText: String = ""): List<String> {
    val combined = if (rightText.isNotBlank()) "$leftText\n$rightText" else leftText
    if (combined.isBlank()) return emptyList()
    return combined
        .split(Regex("(?<=[.!?…])\\s+|\\n+"))
        .map { it.trim() }
        .filter { it.length >= 2 }
}

data class EbookHighlight(
    val id: String = UUID.randomUUID().toString(),
    val ebookId: String,
    val bookTitle: String,
    val bookAuthor: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val colorHex: String = "#F5C542",
    val note: String = "",
    val timestampStr: String = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date())
)

val HIGHLIGHT_COLOR_PALETTE = listOf(
    "#F5C542" to "Amber Gold",
    "#52B788" to "Sage Mint",
    "#4EA8DE" to "Sky Blue",
    "#F28482" to "Rose Coral"
)

data class QuoteCardTemplate(
    val id: String,
    val name: String,
    val bgTopArgb: Int,
    val bgBottomArgb: Int,
    val textArgb: Int,
    val accentArgb: Int,
    val useSerif: Boolean
)

val QUOTE_CARD_TEMPLATES = listOf(
    QuoteCardTemplate(
        id = "FOREST",
        name = "Fablewood",
        bgTopArgb = 0xFF0C1A14.toInt(),
        bgBottomArgb = 0xFF183528.toInt(),
        textArgb = 0xFFF2F6F4.toInt(),
        accentArgb = 0xFFD4AF37.toInt(),
        useSerif = true
    ),
    QuoteCardTemplate(
        id = "EDITORIAL",
        name = "Editorial",
        bgTopArgb = 0xFFF6EFE2.toInt(),
        bgBottomArgb = 0xFFE8DEC8.toInt(),
        textArgb = 0xFF2B221E.toInt(),
        accentArgb = 0xFF8B5A2B.toInt(),
        useSerif = true
    ),
    QuoteCardTemplate(
        id = "MIDNIGHT",
        name = "Midnight",
        bgTopArgb = 0xFF08090C.toInt(),
        bgBottomArgb = 0xFF161B22.toInt(),
        textArgb = 0xFFE6EDF3.toInt(),
        accentArgb = 0xFF58A6FF.toInt(),
        useSerif = false
    ),
    QuoteCardTemplate(
        id = "SUNSET",
        name = "Terracotta",
        bgTopArgb = 0xFF3D1E18.toInt(),
        bgBottomArgb = 0xFF1F110E.toInt(),
        textArgb = 0xFFFDF0E6.toInt(),
        accentArgb = 0xFFF4A261.toInt(),
        useSerif = true
    )
)

internal fun loadAllEbookHighlights(repository: AudiobookRepository): List<EbookHighlight> {
    val list = mutableListOf<EbookHighlight>()
    try {
        val arr = repository.loadHighlightsJsonArray()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(
                EbookHighlight(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    ebookId = obj.optString("ebookId", ""),
                    bookTitle = obj.optString("bookTitle", ""),
                    bookAuthor = obj.optString("bookAuthor", ""),
                    chapterIndex = obj.optInt("chapterIndex", 0),
                    chapterTitle = obj.optString("chapterTitle", ""),
                    text = obj.optString("text", ""),
                    colorHex = obj.optString("colorHex", "#F5C542"),
                    note = obj.optString("note", ""),
                    timestampStr = obj.optString("timestampStr", "")
                )
            )
        }
    } catch (_: Throwable) {}
    return list
}

private fun saveAllEbookHighlights(repository: AudiobookRepository, list: List<EbookHighlight>) {
    try {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("ebookId", item.ebookId)
                    put("bookTitle", item.bookTitle)
                    put("bookAuthor", item.bookAuthor)
                    put("chapterIndex", item.chapterIndex)
                    put("chapterTitle", item.chapterTitle)
                    put("text", item.text)
                    put("colorHex", item.colorHex)
                    put("note", item.note)
                    put("timestampStr", item.timestampStr)
                }
            )
        }
        repository.saveHighlightsJsonArray(arr)
    } catch (_: Throwable) {}
}

private fun renderShareableQuoteCardBitmap(
    quoteText: String,
    bookTitle: String,
    bookAuthor: String,
    template: QuoteCardTemplate
): Bitmap {
    val w = 1080
    val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)

    val bgPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            template.bgTopArgb, template.bgBottomArgb,
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

    val borderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.accentArgb
        alpha = 90
        style = AndroidPaint.Style.STROKE
        strokeWidth = 3f
    }
    canvas.drawRoundRect(RectF(56f, 56f, w - 56f, h - 56f), 36f, 36f, borderPaint)

    val quoteMarkPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.accentArgb
        alpha = 190
        textSize = 180f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    canvas.drawText("“", 110f, 270f, quoteMarkPaint)

    val cleanQuote = quoteText.trim().take(520)
    val dynamicFontSize = when {
        cleanQuote.length < 110 -> 54f
        cleanQuote.length < 220 -> 46f
        cleanQuote.length < 340 -> 39f
        else -> 34f
    }
    val bodyTypeface = if (template.useSerif) {
        Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    } else {
        Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    val bodyPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.textArgb
        textSize = dynamicFontSize
        typeface = bodyTypeface
    }
    val contentWidth = w - 240
    val quoteLayout = StaticLayout.Builder
        .obtain(cleanQuote, 0, cleanQuote.length, bodyPaint, contentWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(0f, 1.42f)
        .setIncludePad(true)
        .build()

    val quoteTopY = ((h - quoteLayout.height) * 0.44f).coerceIn(280f, 540f)
    canvas.save()
    canvas.translate(120f, quoteTopY)
    quoteLayout.draw(canvas)
    canvas.restore()

    val footerY = (quoteTopY + quoteLayout.height + 90f).coerceAtMost(h - 220f)
    val accentLinePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.accentArgb
        strokeWidth = 5f
    }
    canvas.drawLine(120f, footerY, 240f, footerY, accentLinePaint)

    val titlePaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.textArgb
        textSize = 36f
        typeface = Typeface.create(if (template.useSerif) Typeface.SERIF else Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val cleanTitle = if (bookTitle.length > 42) bookTitle.take(40) + "…" else bookTitle
    canvas.drawText(cleanTitle, 120f, footerY + 64f, titlePaint)

    val authorPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.accentArgb
        textSize = 30f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    canvas.drawText(bookAuthor, 120f, footerY + 112f, authorPaint)

    val brandPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = template.textArgb
        alpha = 120
        textSize = 24f
        letterSpacing = 0.15f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    canvas.drawText("FABLEWOOD", 120f, h - 100f, brandPaint)

    return bmp
}

private fun saveAndShareQuoteBitmap(context: Context, bitmap: Bitmap, shareImmediately: Boolean) {
    try {
        val filename = "Fablewood_Quote_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Fablewood")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (shareImmediately) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share Quote Card"))
            } else {
                Toast.makeText(context, "Quote Card saved to Pictures/Fablewood!", Toast.LENGTH_SHORT).show()
            }
        }
    } catch (t: Throwable) {
        Toast.makeText(context, "Could not save image: ${t.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private data class PageLinkHotspot(
    val rect: RectF,
    val targetChapterIndex: Int? = null,
    val label: String,
    val footnoteTitle: String? = null,
    val footnoteBody: String? = null
)

private data class PageParagraphBlock(
    val rect: RectF,
    val text: String
)

private data class RenderedBookPage(
    val bitmap: Bitmap,
    val hotspots: List<PageLinkHotspot>,
    val paragraphs: List<PageParagraphBlock> = emptyList()
)

private data class ReaderReturnBookmark(
    val chapterIndex: Int,
    val subPageIndex: Int,
    val label: String,
    val timestampMs: Long = System.currentTimeMillis()
)

private fun parseSafeHexColor(hexStr: String, fallback: Color): Color {
    return try {
        val cleaned = hexStr.trim().let { if (it.startsWith("#")) it else "#$it" }
        Color(AndroidColor.parseColor(cleaned))
    } catch (_: Throwable) {
        fallback
    }
}

private fun parseHighlightSpanArgb(hexStr: String, isDarkReader: Boolean): Int {
    return try {
        val cleaned = hexStr.trim().let { if (it.startsWith("#")) it else "#$it" }
        val base = AndroidColor.parseColor(cleaned)
        val alpha = if (isDarkReader) 0x66 else 0x88
        (alpha shl 24) or (base and 0x00FFFFFF)
    } catch (_: Throwable) {
        0x77F5C542
    }
}

private fun resolveNativeTypeface(fontFamilyKey: String, bold: Boolean): Typeface {
    val style = if (bold) Typeface.BOLD else Typeface.NORMAL
    return when (fontFamilyKey.uppercase(Locale.ROOT)) {
        "SANS" -> Typeface.create(Typeface.SANS_SERIF, style)
        "MONO" -> Typeface.create(Typeface.MONOSPACE, style)
        "BOOK" -> Typeface.create("serif", style)
        else -> Typeface.create(Typeface.SERIF, style)
    }
}

private fun extractHeroTintFromBitmap(bitmap: Bitmap?): Color? {
    val pal = extractCoverPaletteFromBitmap(bitmap) ?: return null
    val argb = AndroidColor.HSVToColor(
        floatArrayOf(
            pal.dominantHue.coerceIn(0f, 360f),
            (pal.dominantSat * 0.65f).coerceIn(0.25f, 0.72f),
            0.28f
        )
    )
    return Color(argb)
}

private fun deriveSeriesName(rawSeries: String, rawTitle: String): String {
    return inferFallbackSeriesName(rawSeries, rawTitle)
}

private fun findFootnoteDefinition(
    markerNumOrSymbol: String,
    currentChapter: EbookChapter?,
    allChapters: List<EbookChapter>
): String {
    val cleanKey = markerNumOrSymbol.trim('[', ']', '(', ')', ' ')
    val escaped = Regex.escape(cleanKey)
    val linePattern = Regex("(?m)^\\s*(?:\\[$escaped\\]|$escaped[.)]|\\*$escaped)\\s+(.+)$")

    if (currentChapter != null) {
        val lines = currentChapter.bodyText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (i in lines.indices.reversed()) {
            val line = lines[i]
            val match = linePattern.find(line)
            if (match != null) {
                val nextLine = lines.getOrNull(i + 1) ?: ""
                return if (nextLine.isNotEmpty() && !nextLine.startsWith("[")) {
                    "${match.groupValues[1]} $nextLine".trim()
                } else {
                    match.groupValues[1].trim()
                }
            }
        }
    }

    val notesChapters = allChapters.filter {
        it.title.contains("note", ignoreCase = true) ||
            it.title.contains("reference", ignoreCase = true) ||
            it.title.contains("glossary", ignoreCase = true)
    }
    for (chap in notesChapters) {
        val m = linePattern.find(chap.bodyText)
        if (m != null) {
            return m.groupValues[1].trim()
        }
    }

    return "Footnote [$cleanKey] referenced in ${currentChapter?.title ?: "this chapter"}."
}

@Composable
fun TactileBookCover(
    coverArt: ImageBitmap?,
    fallbackIcon: ImageVector,
    progress: Float,
    badgeText: String? = null,
    badgeIcon: ImageVector? = null,
    cornerRadius: Dp = 12.dp,
    shadowElevation: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(
        topStart = 4.dp,
        bottomStart = 4.dp,
        topEnd = cornerRadius,
        bottomEnd = cornerRadius
    )
    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.65f),
                spotColor = Color.Black.copy(alpha = 0.75f)
            )
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (coverArt != null) {
            Image(
                bitmap = coverArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(16.dp)
                .align(Alignment.CenterStart)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.42f),
                            Color.White.copy(alpha = 0.22f),
                            Color.Black.copy(alpha = 0.26f),
                            Color.Transparent
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 0.75.dp,
                    color = Color.White.copy(alpha = 0.14f),
                    shape = shape
                )
        )

        if (!badgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(badgeText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        } else if (badgeIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(4.dp)
            ) {
                Icon(badgeIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }

        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
fun CurrentlyReadingHeroCard(
    title: String,
    author: String,
    subtitle: String,
    progressFraction: Float,
    coverBitmap: Bitmap?,
    isAudio: Boolean,
    onContinueClick: () -> Unit
) {
    var dynamicTint by remember(coverBitmap) { mutableStateOf<Color?>(null) }

    LaunchedEffect(coverBitmap) {
        if (coverBitmap != null) {
            dynamicTint = withContext(Dispatchers.Default) {
                extractHeroTintFromBitmap(coverBitmap)
            }
        } else {
            dynamicTint = null
        }
    }

    val baseBg = dynamicTint ?: MaterialTheme.colorScheme.surfaceVariant
    val pct = (progressFraction.coerceIn(0f, 1f) * 100).roundToInt()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onContinueClick() },
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        colors = CardDefaults.cardColors(containerColor = baseBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            baseBg,
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileBookCover(
                    coverArt = coverBitmap?.asImageBitmap(),
                    fallbackIcon = if (isAudio) Icons.Default.Headphones else Icons.Default.MenuBook,
                    progress = progressFraction,
                    cornerRadius = 10.dp,
                    shadowElevation = 10.dp,
                    modifier = if (isAudio) {
                        Modifier.size(88.dp)
                    } else {
                        Modifier.width(72.dp).height(108.dp)
                    }
                )

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isAudio) "CURRENTLY LISTENING" else "CURRENTLY READING",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "$pct%",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(8.dp))

                    LinearProgressIndicator(
                        progress = { progressFraction.coerceIn(0.02f, 1f) },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isAudio) Icons.Default.PlayArrow else Icons.Default.AutoStories,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Continue",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmartShelfFilterRow(
    selectedFilter: String,
    onSelectFilter: (String) -> Unit,
    selectedTag: String? = null,
    availableTags: List<String> = emptyList(),
    onSelectTag: ((String?) -> Unit)? = null,
    onOpenQuotesHub: (() -> Unit)? = null
) {
    val filters = listOf(
        "ALL" to "All",
        "READING" to "Reading",
        "UNREAD" to "Unread",
        "FINISHED" to "Finished",
        "SERIES" to "Series"
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            filters.forEach { (key, label) ->
                val isSelected = selectedFilter == key
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectFilter(key) },
                    label = {
                        Text(
                            text = label,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("filter_chip_${key.lowercase(Locale.ROOT)}")
                )
            }
            val isTagsSelected = selectedFilter == "TAG"
            val tagsChipLabel = if (isTagsSelected && !selectedTag.isNullOrBlank()) {
                "Tag: $selectedTag"
            } else if (availableTags.isNotEmpty()) {
                "Tags (${availableTags.size})"
            } else {
                "Tags"
            }
            FilterChip(
                selected = isTagsSelected,
                onClick = { onSelectFilter("TAG") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Label,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                },
                label = {
                    Text(
                        text = tagsChipLabel,
                        fontSize = 12.5.sp,
                        fontWeight = if (isTagsSelected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag("filter_chip_tags")
            )
            if (onOpenQuotesHub != null) {
                AssistChip(
                    onClick = { onOpenQuotesHub() },
                    leadingIcon = {
                        Icon(
                            Icons.Default.FormatQuote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Quotes Hub",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    shape = RoundedCornerShape(50)
                )
            }
        }
        if (selectedFilter == "TAG" && onSelectTag != null) {
            ShelfTagFilterStrip(
                availableTags = availableTags,
                selectedTag = selectedTag,
                onSelectTag = onSelectTag
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalQuotesHubSheet(
    repository: AudiobookRepository,
    filterEbookId: String? = null,
    onDismiss: () -> Unit,
    onJumpToHighlight: ((EbookHighlight) -> Unit)? = null,
    onOpenQuoteCardStudio: (EbookHighlight) -> Unit
) {
    var allHighlights by remember { mutableStateOf(loadAllEbookHighlights(repository)) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedBookFilter by remember { mutableStateOf(filterEbookId ?: "ALL") }

    val distinctBooks = remember(allHighlights) {
        allHighlights.map { it.ebookId to it.bookTitle }.distinctBy { it.first }
    }

    val displayedHighlights = remember(allHighlights, searchQuery, selectedBookFilter) {
        allHighlights.filter { item ->
            val matchesBook = selectedBookFilter == "ALL" || item.ebookId == selectedBookFilter
            val matchesQuery = searchQuery.isBlank() ||
                item.text.contains(searchQuery, ignoreCase = true) ||
                item.note.contains(searchQuery, ignoreCase = true) ||
                item.bookTitle.contains(searchQuery, ignoreCase = true) ||
                item.bookAuthor.contains(searchQuery, ignoreCase = true)
            matchesBook && matchesQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 380.dp, max = 640.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FormatQuote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Quotes & Notes Hub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search highlights, notes, or books...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (distinctBooks.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedBookFilter == "ALL",
                        onClick = { selectedBookFilter = "ALL" },
                        label = { Text("All Books (${allHighlights.size})", fontSize = 12.sp) }
                    )
                    distinctBooks.forEach { (ebId, ebTitle) ->
                        FilterChip(
                            selected = selectedBookFilter == ebId,
                            onClick = { selectedBookFilter = ebId },
                            label = {
                                Text(
                                    text = ebTitle.take(24),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (displayedHighlights.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.FormatQuote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "No highlights or notes yet.\nLong-press any paragraph while reading an eBook to select specific sentences and share a quote card.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(count = displayedHighlights.size, key = { displayedHighlights[it].id }) { idx ->
                        val item = displayedHighlights[idx]
                        val swatchColor = parseSafeHexColor(item.colorHex, Color(0xFFF5C542))

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (onJumpToHighlight != null) {
                                        onJumpToHighlight(item)
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "${item.bookTitle} • ${item.chapterTitle}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = item.timestampStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(Modifier.height(8.dp))

                                Text(
                                    text = "“${item.text}”",
                                    fontFamily = FontFamily.Serif,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 14.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                if (item.note.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Note: ${item.note}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { onOpenQuoteCardStudio(item) }
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Quote Card", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }

                                    IconButton(
                                        onClick = {
                                            val updated = allHighlights.filterNot { it.id == item.id }
                                            allHighlights = updated
                                            saveAllEbookHighlights(repository, updated)
                                        }
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete Highlight",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShareableQuoteCardStudioDialog(
    quoteText: String,
    bookTitle: String,
    bookAuthor: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTemplate by remember { mutableStateOf(QUOTE_CARD_TEMPLATES.first()) }
    val previewBitmap = remember(quoteText, bookTitle, bookAuthor, selectedTemplate) {
        renderShareableQuoteCardBitmap(
            quoteText = quoteText,
            bookTitle = bookTitle,
            bookAuthor = bookAuthor,
            template = selectedTemplate
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Shareable Quote Card", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Quote Card Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1080f / 1350f)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QUOTE_CARD_TEMPLATES.forEach { tmpl ->
                        FilterChip(
                            selected = selectedTemplate.id == tmpl.id,
                            onClick = { selectedTemplate = tmpl },
                            label = { Text(tmpl.name, fontSize = 12.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            saveAndShareQuoteBitmap(context, previewBitmap, shareImmediately = false)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Image", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            saveAndShareQuoteBitmap(context, previewBitmap, shareImmediately = true)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share Card", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

private fun resolveSmartChapterTitles(
    rawChapters: List<EbookChapter>,
    bookTitle: String
): List<EbookChapter> {
    if (rawChapters.isEmpty()) return rawChapters
    val cleanBook = bookTitle.trim().lowercase(Locale.ROOT)

    return rawChapters.map { chap ->
        val nonBlankLines = chap.bodyText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val firstLine = nonBlankLines.firstOrNull() ?: ""
        val rawTitle = chap.title.trim()

        val isGenericTitle = rawTitle.isBlank() ||
            rawTitle.lowercase(Locale.ROOT) == cleanBook ||
            rawTitle.matches(Regex("(?i)^chapter\\s+\\d+$"))

        val looksLikeHeading = firstLine.length in 2..65 &&
            !firstLine.endsWith(".") &&
            !firstLine.endsWith("?”") &&
            !firstLine.endsWith("!”")

        val resolvedTitle = if (isGenericTitle && looksLikeHeading) {
            firstLine
        } else {
            rawTitle.ifBlank { "Chapter ${chap.index + 1}" }
        }

        var remainingLines = chap.bodyText.lines()
        while (remainingLines.isNotEmpty()) {
            val firstIdx = remainingLines.indexOfFirst { it.trim().isNotEmpty() }
            if (firstIdx != -1 && remainingLines[firstIdx].trim().equals(resolvedTitle.trim(), ignoreCase = true)) {
                remainingLines = remainingLines.drop(firstIdx + 1)
            } else {
                break
            }
        }

        chap.copy(title = resolvedTitle, bodyText = remainingLines.joinToString("\n").trim())
    }
}

private fun matchLineToTargetChapterIndex(
    rawLine: String,
    chapters: List<EbookChapter>,
    currentChapterIndex: Int,
    isTocChapter: Boolean
): Int? {
    if (chapters.size <= 1) return null

    val cleaned = rawLine.trim()
        .replace(Regex("[.…_\\s]+\\d+\\s*$"), "")
        .replace(Regex("^\\d+\\.\\s+"), "")
        .trim()

    if (cleaned.length !in 2..68) return null

    val looksLikeTocOrHeadingLink = cleaned.matches(
        Regex("(?i)^(cover|title\\s*page|dedication|epigraph|contents|table\\s+of\\s+contents|prologue|preface|foreword|introduction|chapter\\s+[0-9ivxlcdm]+.*|part\\s+[0-9ivxlcdm]+.*|book\\s+[0-9ivxlcdm]+.*|epilogue|afterword|acknowledgm?ents|about\\s+the\\s+author|about\\s+the\\s+publisher|copyright|index|glossary|notes|appendix.*)$")
    )
    if (!isTocChapter && !looksLikeTocOrHeadingLink) return null
    if (cleaned.endsWith(".") || cleaned.endsWith(",") || cleaned.endsWith(";") || cleaned.endsWith("\"") || cleaned.endsWith("”")) {
        return null
    }

    val lower = cleaned.lowercase(Locale.ROOT)
    if (lower == "contents" || lower == "table of contents") return null

    if (lower == "cover") return 0
    if (lower == "title page") {
        val titlePageIdx = chapters.indexOfFirst {
            it.title.contains("title", ignoreCase = true) || it.index == 0
        }
        return if (titlePageIdx != -1 && titlePageIdx != currentChapterIndex) titlePageIdx else 0
    }

    for (chap in chapters) {
        if (chap.index == currentChapterIndex) continue
        val cTitle = chap.title.trim().lowercase(Locale.ROOT)
        val firstLine = chap.bodyText.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.lowercase(Locale.ROOT) ?: ""

        if (cTitle == lower || firstLine == lower) {
            return chap.index
        }
        if (lower.length >= 4 && (cTitle.startsWith("$lower:") || cTitle.startsWith("$lower -") || cTitle.startsWith("$lower —"))) {
            return chap.index
        }
    }

    val chapNumMatch = Regex("(?i)^chapter\\s+(\\d+)\\b").find(cleaned)
    if (chapNumMatch != null) {
        val targetNum = chapNumMatch.groupValues[1].toIntOrNull()
        if (targetNum != null && targetNum > 0) {
            val explicitMatch = chapters.firstOrNull { chap ->
                if (chap.index == currentChapterIndex) false
                else {
                    val t = chap.title.trim()
                    val firstLines = chap.bodyText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(" ")
                    t.equals("Chapter $targetNum", ignoreCase = true) ||
                        t.startsWith("Chapter $targetNum:", ignoreCase = true) ||
                        t.startsWith("Chapter $targetNum ", ignoreCase = true) ||
                        t == targetNum.toString() ||
                        Regex("(?i)\\bchapter\\s+$targetNum\\b").containsMatchIn(firstLines)
                }
            }
            if (explicitMatch != null) return explicitMatch.index

            val firstStoryChapIdx = chapters.indexOfFirst {
                it.index > currentChapterIndex &&
                    !it.title.contains("prologue", ignoreCase = true) &&
                    !it.title.contains("dedication", ignoreCase = true) &&
                    !it.title.contains("contents", ignoreCase = true)
            }.takeIf { it >= 0 } ?: (currentChapterIndex + 1)

            val computedIdx = firstStoryChapIdx + (targetNum - 1)
            if (computedIdx in chapters.indices && computedIdx != currentChapterIndex) {
                return computedIdx
            }
        }
    }

    for (chap in chapters) {
        if (chap.index == currentChapterIndex) continue
        val cTitle = chap.title.trim().lowercase(Locale.ROOT)
        val headSample = chap.bodyText.take(240).lowercase(Locale.ROOT)
        if (cTitle.contains(lower) || (looksLikeTocOrHeadingLink && headSample.contains(lower))) {
            return chap.index
        }
    }

    return null
}

private fun formatBodyWithParagraphSpacing(rawBody: String, paragraphSpacingDp: Float): String {
    val clean = rawBody.replace("\r\n", "\n").trim()
    if (paragraphSpacingDp <= 4f) {
        return clean.replace(Regex("\\n\\s*\\n"), "\n")
    }
    return clean
}

fun paginateChapterByMeasuredLayout(
    bodyText: String,
    headingText: String,
    widthPx: Int,
    heightPx: Int,
    fontSizePx: Float,
    fontFamilyKey: String = "SERIF",
    lineHeightMultiplier: Float = 1.42f,
    marginScale: Float = 1.0f,
    isJustified: Boolean = true,
    paragraphSpacingDp: Float = 12f
): List<String> {
    val clean = formatBodyWithParagraphSpacing(bodyText, paragraphSpacingDp)
    if (clean.isEmpty()) return listOf("")

    val w = widthPx.coerceAtLeast(120)
    val h = heightPx.coerceAtLeast(160)
    val padH = (w * 0.068f * marginScale.coerceIn(0.6f, 1.6f)).coerceAtLeast(20f)
    val padTop = (h * 0.045f).coerceAtLeast(24f)
    val padBottom = (h * 0.055f).coerceAtLeast(34f)
    val contentWidth = (w - (padH * 2f)).toInt().coerceAtLeast(60)

    val headingTypeface = resolveNativeTypeface(fontFamilyKey, bold = true)
    val bodyTypeface = resolveNativeTypeface(fontFamilyKey, bold = false)

    val headingHeightPx = if (headingText.isNotBlank()) {
        val headingPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePx * 1.32f
            typeface = headingTypeface
        }
        val hLayout = StaticLayout.Builder
            .obtain(headingText, 0, headingText.length, headingPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.15f)
            .setIncludePad(false)
            .build()
        hLayout.height + (fontSizePx * 1.1f).toInt()
    } else 0

    val bodyPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        textSize = fontSizePx
        typeface = bodyTypeface
    }

    val extraSpacingPx = ((paragraphSpacingDp - 10f).coerceAtLeast(0f)) * 0.45f
    val fullLayoutBuilder = StaticLayout.Builder
        .obtain(clean, 0, clean.length, bodyPaint, contentWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(extraSpacingPx, lineHeightMultiplier.coerceIn(1.15f, 2.0f))
        .setIncludePad(true)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isJustified) {
        fullLayoutBuilder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        fullLayoutBuilder.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
    }

    val fullLayout = fullLayoutBuilder.build()
    val totalLines = fullLayout.lineCount
    if (totalLines <= 0) return listOf(clean)

    val fullAvailHeight = (h - padTop - padBottom - 10f).toInt().coerceAtLeast(80)
    val firstPageAvailHeight = (fullAvailHeight - headingHeightPx).coerceAtLeast(60)

    val pages = mutableListOf<String>()
    var startLine = 0
    var isFirstPage = true

    while (startLine < totalLines) {
        val maxPageHeight = if (isFirstPage) firstPageAvailHeight else fullAvailHeight
        val startTop = fullLayout.getLineTop(startLine)
        var endLine = startLine

        while (endLine + 1 < totalLines) {
            val nextBottom = fullLayout.getLineBottom(endLine + 1) - startTop
            if (nextBottom <= maxPageHeight) {
                endLine++
            } else {
                break
            }
        }

        val charStart = fullLayout.getLineStart(startLine)
        val charEnd = fullLayout.getLineEnd(endLine)
        val pageSlice = clean.substring(charStart, charEnd).trim()
        if (pageSlice.isNotEmpty()) {
            pages.add(pageSlice)
        }

        startLine = endLine + 1
        isFirstPage = false
    }

    return if (pages.isEmpty()) listOf(clean) else pages
}

fun paginateChapterText(
    bodyText: String,
    charsPerLine: Int,
    linesPerPage: Int
): List<String> {
    return paginateChapterByMeasuredLayout(
        bodyText = bodyText,
        headingText = "",
        widthPx = charsPerLine * 18,
        heightPx = linesPerPage * 44,
        fontSizePx = 32f
    )
}

private fun renderBookPageToBitmap(
    widthPx: Int,
    heightPx: Int,
    bgColorArgb: Int,
    textColorArgb: Int,
    accentColorArgb: Int,
    linkColorArgb: Int,
    headingText: String,
    showHeading: Boolean,
    bodyText: String,
    fontSizePx: Float,
    fontFamilyKey: String,
    lineHeightMultiplier: Float,
    marginScale: Float,
    isJustified: Boolean,
    paragraphSpacingDp: Float,
    visualBitmap: Bitmap?,
    allChapters: List<EbookChapter>,
    currentChapterIndex: Int,
    isTocChapter: Boolean,
    chapterHighlights: List<EbookHighlight> = emptyList(),
    isDarkReader: Boolean = true,
    activeTtsSentence: String? = null
): RenderedBookPage {
    val w = widthPx.coerceAtLeast(64)
    val h = heightPx.coerceAtLeast(64)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(bgColorArgb)
    val hotspots = mutableListOf<PageLinkHotspot>()
    val paragraphBlocks = mutableListOf<PageParagraphBlock>()

    val padH = (w * 0.068f * marginScale.coerceIn(0.6f, 1.6f)).coerceAtLeast(20f)
    val padTop = (h * 0.045f).coerceAtLeast(24f)
    val padBottom = (h * 0.045f).coerceAtLeast(26f)
    val contentWidth = (w - (padH * 2f)).toInt().coerceAtLeast(40)

    if (visualBitmap != null && bodyText.isBlank()) {
        val availH = (h - padTop - padBottom).coerceAtLeast(40f)
        val scale = min(contentWidth.toFloat() / visualBitmap.width.coerceAtLeast(1), availH / visualBitmap.height.coerceAtLeast(1))
        val drawW = visualBitmap.width * scale
        val drawH = visualBitmap.height * scale
        val left = (w - drawW) * 0.5f
        val top = padTop + (availH - drawH) * 0.5f
        val matrix = AndroidMatrix().apply {
            postScale(scale, scale)
            postTranslate(left, top)
        }
        val paint = AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG or AndroidPaint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(visualBitmap, matrix, paint)
    } else {
        var currentY = padTop
        val headingTypeface = resolveNativeTypeface(fontFamilyKey, bold = true)
        val bodyTypeface = resolveNativeTypeface(fontFamilyKey, bold = false)

        if (showHeading && headingText.isNotBlank()) {
            val headingPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = accentColorArgb
                textSize = fontSizePx * 1.32f
                typeface = headingTypeface
            }
            val headingLayout = StaticLayout.Builder
                .obtain(headingText, 0, headingText.length, headingPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.15f)
                .setIncludePad(false)
                .build()

            canvas.save()
            canvas.translate(padH, currentY)
            headingLayout.draw(canvas)
            canvas.restore()
            currentY += headingLayout.height + (fontSizePx * 1.1f)
        }

        if (bodyText.isNotBlank()) {
            val bodyPaint = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = textColorArgb
                textSize = fontSizePx
                typeface = bodyTypeface
            }

            val spannable = SpannableString(bodyText)

            for (hl in chapterHighlights) {
                if (hl.text.length >= 4) {
                    var startIdx = bodyText.indexOf(hl.text, ignoreCase = true)
                    while (startIdx >= 0) {
                        val endIdx = (startIdx + hl.text.length).coerceAtMost(bodyText.length)
                        val spanColor = parseHighlightSpanArgb(hl.colorHex, isDarkReader)
                        spannable.setSpan(
                            BackgroundColorSpan(spanColor),
                            startIdx,
                            endIdx,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        startIdx = bodyText.indexOf(hl.text, startIdx + hl.text.length, ignoreCase = true)
                    }
                }
            }

            if (!activeTtsSentence.isNullOrBlank() && activeTtsSentence.length >= 3) {
                val ttsIdx = bodyText.indexOf(activeTtsSentence)
                if (ttsIdx >= 0) {
                    val ttsEnd = (ttsIdx + activeTtsSentence.length).coerceAtMost(bodyText.length)
                    val ttsBgColor = if (isDarkReader) 0x77D4AF37 else 0x88F5C542.toInt()
                    spannable.setSpan(
                        BackgroundColorSpan(ttsBgColor),
                        ttsIdx,
                        ttsEnd,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }

            data class MatchedChapterSpan(val start: Int, val end: Int, val targetIdx: Int, val label: String)
            data class MatchedFootnoteSpan(val start: Int, val end: Int, val marker: String)
            val matchedChapters = mutableListOf<MatchedChapterSpan>()
            val matchedFootnotes = mutableListOf<MatchedFootnoteSpan>()

            var searchOffset = 0
            for (line in bodyText.split('\n')) {
                val lineStart = searchOffset
                val lineEnd = lineStart + line.length
                searchOffset = lineEnd + 1

                val targetChapIdx = matchLineToTargetChapterIndex(
                    rawLine = line,
                    chapters = allChapters,
                    currentChapterIndex = currentChapterIndex,
                    isTocChapter = isTocChapter
                )
                if (targetChapIdx != null && line.isNotBlank()) {
                    spannable.setSpan(
                        ForegroundColorSpan(linkColorArgb),
                        lineStart,
                        lineEnd,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    matchedChapters.add(MatchedChapterSpan(lineStart, lineEnd, targetChapIdx, line.trim()))
                }
            }

            val fnRegex = Regex("\\[(?:note\\s*)?(\\d{1,3}|[*†‡])\\]", RegexOption.IGNORE_CASE)
            for (fnMatch in fnRegex.findAll(bodyText)) {
                val s = fnMatch.range.first
                val e = fnMatch.range.last + 1
                spannable.setSpan(
                    ForegroundColorSpan(linkColorArgb),
                    s,
                    e,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                matchedFootnotes.add(MatchedFootnoteSpan(s, e, fnMatch.value))
            }

            val extraSpacingPx = ((paragraphSpacingDp - 10f).coerceAtLeast(0f)) * 0.45f
            val bodyLayoutBuilder = StaticLayout.Builder
                .obtain(spannable, 0, spannable.length, bodyPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(extraSpacingPx, lineHeightMultiplier.coerceIn(1.15f, 2.0f))
                .setIncludePad(true)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isJustified && !isTocChapter) {
                bodyLayoutBuilder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
                bodyLayoutBuilder.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
            }

            val bodyLayout = bodyLayoutBuilder.build()

            canvas.save()
            canvas.translate(padH, currentY)
            bodyLayout.draw(canvas)
            canvas.restore()

            var pOffset = 0
            for (rawPara in bodyText.split('\n')) {
                val pStart = pOffset
                val pEnd = pStart + rawPara.length
                pOffset = pEnd + 1
                val trimmed = rawPara.trim()
                if (trimmed.length >= 8) {
                    val sLine = bodyLayout.getLineForOffset(pStart.coerceIn(0, bodyText.length))
                    val eLine = bodyLayout.getLineForOffset(pEnd.coerceIn(0, bodyText.length))
                    val topY = currentY + bodyLayout.getLineTop(sLine) - 6f
                    val bottomY = currentY + bodyLayout.getLineBottom(eLine) + 6f
                    paragraphBlocks.add(
                        PageParagraphBlock(
                            rect = RectF(padH - 12f, topY, padH + contentWidth + 12f, bottomY),
                            text = trimmed
                        )
                    )
                }
            }

            for (ms in matchedChapters) {
                val startLine = bodyLayout.getLineForOffset(ms.start)
                val endLine = bodyLayout.getLineForOffset(ms.end.coerceAtLeast(ms.start))
                val topPx = currentY + bodyLayout.getLineTop(startLine) - 8f
                val bottomPx = currentY + bodyLayout.getLineBottom(endLine) + 8f
                hotspots.add(
                    PageLinkHotspot(
                        rect = RectF(padH - 12f, topPx, padH + contentWidth + 12f, bottomPx),
                        targetChapterIndex = ms.targetIdx,
                        label = ms.label
                    )
                )
            }

            val currChapObj = allChapters.getOrNull(currentChapterIndex)
            for (fn in matchedFootnotes) {
                val lineIdx = bodyLayout.getLineForOffset(fn.start)
                val leftX = padH + bodyLayout.getPrimaryHorizontal(fn.start) - 18f
                val rightX = padH + bodyLayout.getPrimaryHorizontal(fn.end.coerceAtMost(spannable.length)) + 18f
                val topY = currentY + bodyLayout.getLineTop(lineIdx) - 12f
                val bottomY = currentY + bodyLayout.getLineBottom(lineIdx) + 12f
                val resolvedNote = findFootnoteDefinition(fn.marker, currChapObj, allChapters)
                hotspots.add(
                    PageLinkHotspot(
                        rect = RectF(leftX, topY, rightX.coerceAtLeast(leftX + 44f), bottomY),
                        targetChapterIndex = null,
                        label = fn.marker,
                        footnoteTitle = "Footnote ${fn.marker}",
                        footnoteBody = resolvedNote
                    )
                )
            }
        }
    }

    return RenderedBookPage(bitmap = bmp, hotspots = hotspots, paragraphs = paragraphBlocks)
}

private fun renderDualSpreadBookPageToBitmap(
    totalWidthPx: Int,
    heightPx: Int,
    bgColorArgb: Int,
    textColorArgb: Int,
    accentColorArgb: Int,
    linkColorArgb: Int,
    headingText: String,
    showHeadingOnLeft: Boolean,
    leftBodyText: String,
    rightBodyText: String,
    fontSizePx: Float,
    fontFamilyKey: String,
    lineHeightMultiplier: Float,
    marginScale: Float,
    isJustified: Boolean,
    paragraphSpacingDp: Float,
    allChapters: List<EbookChapter>,
    currentChapterIndex: Int,
    isTocChapter: Boolean,
    chapterHighlights: List<EbookHighlight> = emptyList(),
    isDarkReader: Boolean = true,
    activeTtsSentence: String? = null
): RenderedBookPage {
    val totalW = totalWidthPx.coerceAtLeast(200)
    val h = heightPx.coerceAtLeast(120)
    val spineW = 24
    val pageW = ((totalW - spineW) / 2).coerceAtLeast(80)

    val leftRendered = renderBookPageToBitmap(
        widthPx = pageW,
        heightPx = h,
        bgColorArgb = bgColorArgb,
        textColorArgb = textColorArgb,
        accentColorArgb = accentColorArgb,
        linkColorArgb = linkColorArgb,
        headingText = headingText,
        showHeading = showHeadingOnLeft,
        bodyText = leftBodyText,
        fontSizePx = fontSizePx,
        fontFamilyKey = fontFamilyKey,
        lineHeightMultiplier = lineHeightMultiplier,
        marginScale = marginScale,
        isJustified = isJustified,
        paragraphSpacingDp = paragraphSpacingDp,
        visualBitmap = null,
        allChapters = allChapters,
        currentChapterIndex = currentChapterIndex,
        isTocChapter = isTocChapter,
        chapterHighlights = chapterHighlights,
        isDarkReader = isDarkReader,
        activeTtsSentence = activeTtsSentence
    )

    val rightRendered = renderBookPageToBitmap(
        widthPx = pageW,
        heightPx = h,
        bgColorArgb = bgColorArgb,
        textColorArgb = textColorArgb,
        accentColorArgb = accentColorArgb,
        linkColorArgb = linkColorArgb,
        headingText = "",
        showHeading = false,
        bodyText = rightBodyText,
        fontSizePx = fontSizePx,
        fontFamilyKey = fontFamilyKey,
        lineHeightMultiplier = lineHeightMultiplier,
        marginScale = marginScale,
        isJustified = isJustified,
        paragraphSpacingDp = paragraphSpacingDp,
        visualBitmap = null,
        allChapters = allChapters,
        currentChapterIndex = currentChapterIndex,
        isTocChapter = isTocChapter,
        chapterHighlights = chapterHighlights,
        isDarkReader = isDarkReader,
        activeTtsSentence = activeTtsSentence
    )

    val combinedBmp = Bitmap.createBitmap(totalW, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(combinedBmp)
    canvas.drawColor(bgColorArgb)

    val rightOffsetX = (pageW + spineW).toFloat()
    canvas.drawBitmap(leftRendered.bitmap, 0f, 0f, null)
    canvas.drawBitmap(rightRendered.bitmap, rightOffsetX, 0f, null)

    val spineLeft = (pageW - 14).toFloat()
    val spineRight = (pageW + spineW + 14).toFloat()
    val spinePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            spineLeft,
            0f,
            spineRight,
            0f,
            intArrayOf(
                0x00000000,
                0x44000000,
                0x77000000,
                0x44000000,
                0x00000000
            ),
            floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(spineLeft, 0f, spineRight, h.toFloat(), spinePaint)

    val combinedHotspots = ArrayList<PageLinkHotspot>(leftRendered.hotspots.size + rightRendered.hotspots.size)
    combinedHotspots.addAll(leftRendered.hotspots)
    for (spot in rightRendered.hotspots) {
        val shiftedRect = RectF(
            spot.rect.left + rightOffsetX,
            spot.rect.top,
            spot.rect.right + rightOffsetX,
            spot.rect.bottom
        )
        combinedHotspots.add(spot.copy(rect = shiftedRect))
    }

    val combinedParagraphs = ArrayList<PageParagraphBlock>(leftRendered.paragraphs.size + rightRendered.paragraphs.size)
    combinedParagraphs.addAll(leftRendered.paragraphs)
    for (para in rightRendered.paragraphs) {
        val shiftedRect = RectF(
            para.rect.left + rightOffsetX,
            para.rect.top,
            para.rect.right + rightOffsetX,
            para.rect.bottom
        )
        combinedParagraphs.add(para.copy(rect = shiftedRect))
    }

    return RenderedBookPage(bitmap = combinedBmp, hotspots = combinedHotspots, paragraphs = combinedParagraphs)
}

@Composable
fun ShelfModeTogglePill(
    shelfMode: String,
    onSelectMode: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isAudio = shelfMode == "AUDIO"
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clip(CircleShape)
                .background(if (isAudio) MaterialTheme.colorScheme.primary else Color.Transparent)
                .clickable { onSelectMode("AUDIO") }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Headphones,
                contentDescription = null,
                tint = if (isAudio) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Audio",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                color = if (isAudio) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clip(CircleShape)
                .background(if (!isAudio) MaterialTheme.colorScheme.primary else Color.Transparent)
                .clickable { onSelectMode("EBOOK") }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.MenuBook,
                contentDescription = null,
                tint = if (!isAudio) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "eBooks",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                color = if (!isAudio) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun FoldableSpineDivider() {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(10.dp)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.35f),
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        Color.Black.copy(alpha = 0.35f)
                    )
                )
            )
    )
}

@Composable
fun ContrastThemeIcon(
    tint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        val radius = (size.minDimension / 2f) - strokeWidth
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = tint, radius = radius, center = center, style = Stroke(width = strokeWidth))
        val innerRadius = (radius - (strokeWidth / 2f)).coerceAtLeast(0f)
        drawArc(
            color = tint,
            startAngle = 90f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(center.x - innerRadius, center.y - innerRadius),
            size = Size(innerRadius * 2f, innerRadius * 2f)
        )
    }
}

@Composable
fun MiniPlayerBar(
    book: Audiobook,
    coverArt: ImageBitmap?,
    chapterTitle: String,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .clickable { onOpenPlayer() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TactileBookCover(
                coverArt = coverArt,
                fallbackIcon = Icons.Default.Headphones,
                progress = 0f,
                cornerRadius = 8.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.size(48.dp)
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = chapterTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onPlayPause) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}

@Composable
fun CarModeScreen(
    book: Audiobook,
    chapterTitle: String,
    isPlaying: Boolean,
    skipIntervalSeconds: Int,
    onPlayPause: () -> Unit,
    onQuickRewind: () -> Unit,
    onQuickForward: () -> Unit,
    onAddBookmark: () -> Unit,
    onExitCarMode: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF08120E))
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.car_mode), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            }
            IconButton(
                onClick = onExitCarMode,
                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF1A3324))
            ) {
                Icon(Icons.Default.Close, contentDescription = "Exit Car Mode", tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = chapterTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onQuickRewind,
                modifier = Modifier.size(84.dp).clip(CircleShape).background(Color(0xFF12241C))
            ) {
                SymmetricalSkipIcon(
                    seconds = skipIntervalSeconds,
                    isForward = false,
                    tint = Color.White,
                    iconSize = 52.dp,
                    fontSize = 13.sp
                )
            }

            IconButton(onClick = onPlayPause, modifier = Modifier.size(128.dp)) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(96.dp)
                )
            }

            IconButton(
                onClick = onQuickForward,
                modifier = Modifier.size(84.dp).clip(CircleShape).background(Color(0xFF12241C))
            ) {
                SymmetricalSkipIcon(
                    seconds = skipIntervalSeconds,
                    isForward = true,
                    tint = Color.White,
                    iconSize = 52.dp,
                    fontSize = 13.sp
                )
            }
        }

        Button(
            onClick = onAddBookmark,
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A3324))
        ) {
            Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.drop_bookmark_pin), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

@Composable
fun BookshelfContent(
    books: List<Audiobook>,
    activeBookId: String,
    activeBookProgress: Float,
    activeBookSubtitle: String,
    hasSelectedFolder: Boolean,
    viewMode: String,
    viewModel: LibraryViewModel,
    onAutoScanDevice: () -> Unit,
    onChooseFolder: () -> Unit,
    onSelectBook: (Audiobook) -> Unit,
    onLongPressBook: (Audiobook) -> Unit,
    onOpenSeriesDetail: (seriesKey: String, seriesName: String) -> Unit = { _, _ -> },
    onOrganizeSeriesWithAi: () -> Unit = {}
) {
    var showQuotesHub by remember { mutableStateOf(false) }
    var studioQuoteHighlight by remember { mutableStateOf<EbookHighlight?>(null) }
    var showReadingInsightsDialog by remember { mutableStateOf(false) }
    val streakSnapshot = remember(viewModel.progressRevision, viewModel.totalListenMs) {
        loadReadingStreakSnapshot(viewModel.repository.getPreferences())
    }

    if (books.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.LibraryMusic,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = if (!hasSelectedFolder) {
                        stringResource(R.string.no_folder_selected)
                    } else {
                        stringResource(R.string.no_supported_audio_files)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onAutoScanDevice,
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    Icon(Icons.Default.LibraryMusic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.scan_device_audiobooks))
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onChooseFolder,
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.choose_audiobook_folder))
                }
            }
        }
        return
    }

    val heroBook = remember(books, activeBookId) {
        books.find { it.id == activeBookId } ?: books.firstOrNull()
    }

    val availableTags = remember(viewModel.customMetaRevision) {
        viewModel.allKnownTags()
    }
    val customMetaMap = viewModel.customMetaMap
    val seriesCatalog = viewModel.seriesCatalog

    val collapsedSeriesGroups = remember(
        books,
        activeBookId,
        viewModel.smartShelfFilter,
        viewModel.progressRevision,
        viewModel.completedBooksCount,
        viewModel.customMetaRevision,
        seriesCatalog
    ) {
        if (viewModel.smartShelfFilter != "SERIES") {
            emptyList()
        } else {
            buildCollapsedSeriesGroups(
                items = books,
                idOf = { it.id },
                titleOf = { it.title },
                authorOf = { it.author },
                rawSeriesOf = { it.series },
                statusOf = { viewModel.getAudiobookStatus(it) },
                activeItemId = activeBookId,
                customMetaMap = customMetaMap,
                seriesCatalog = seriesCatalog,
                crossShelfKeys = viewModel.crossShelfSeriesKeys()
            )
        }
    }

    val filteredBooks = remember(
        books,
        viewModel.smartShelfFilter,
        viewModel.selectedTagFilter,
        viewModel.progressRevision,
        viewModel.completedBooksCount,
        viewModel.customMetaRevision
    ) {
        when (viewModel.smartShelfFilter) {
            "READING" -> books.filter { viewModel.getAudiobookStatus(it) == "READING" }
            "UNREAD" -> books.filter { viewModel.getAudiobookStatus(it) == "UNREAD" }
            "FINISHED" -> books.filter { viewModel.getAudiobookStatus(it) == "FINISHED" }
            "SERIES" -> emptyList()
            "TAG" -> {
                val activeTag = viewModel.selectedTagFilter
                if (!activeTag.isNullOrBlank()) {
                    books.filter { itemHasTag(it.id, activeTag, customMetaMap) }
                } else {
                    books.filter { customMetaMap[it.id]?.tags?.isNotEmpty() == true }
                }
            }
            else -> books
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SmartShelfFilterRow(
            selectedFilter = viewModel.smartShelfFilter,
            onSelectFilter = { viewModel.updateSmartShelfFilter(it) },
            selectedTag = viewModel.selectedTagFilter,
            availableTags = availableTags,
            onSelectTag = { tag -> viewModel.updateSelectedTagFilter(tag) },
            onOpenQuotesHub = { showQuotesHub = true }
        )

        if (viewModel.smartShelfFilter == "SERIES") {
            if (collapsedSeriesGroups.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OrganizeSeriesAiBanner(
                        isOrganizing = viewModel.isOrganizingSeriesWithAi,
                        hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                        onClick = onOrganizeSeriesWithAi
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No book series found on your Audiobook shelf yet. Tap 'Organize Series with AI' above or long-press any book to set its Series Name & Order.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (viewMode == "GRID") {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "audio_series_ai_banner") {
                        OrganizeSeriesAiBanner(
                            isOrganizing = viewModel.isOrganizingSeriesWithAi,
                            hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                            onClick = onOrganizeSeriesWithAi
                        )
                    }
                    items(count = collapsedSeriesGroups.size, key = { idx -> "audio_series_${collapsedSeriesGroups[idx].seriesKey}" }) { index ->
                        val group = collapsedSeriesGroups[index]
                        CollapsedSeriesCard(
                            group = group,
                            isAudio = true,
                            viewMode = "GRID",
                            coverRevision = viewModel.coverRevision,
                            loadCover = { book -> viewModel.repository.getOrFetchCoverArt(book) },
                            onClick = { onOpenSeriesDetail(group.seriesKey, group.seriesName) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    item(key = "audio_series_ai_banner_list") {
                        OrganizeSeriesAiBanner(
                            isOrganizing = viewModel.isOrganizingSeriesWithAi,
                            hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                            onClick = onOrganizeSeriesWithAi
                        )
                    }
                    items(count = collapsedSeriesGroups.size, key = { idx -> "audio_series_list_${collapsedSeriesGroups[idx].seriesKey}" }) { index ->
                        val group = collapsedSeriesGroups[index]
                        CollapsedSeriesCard(
                            group = group,
                            isAudio = true,
                            viewMode = "LIST",
                            coverRevision = viewModel.coverRevision,
                            loadCover = { book -> viewModel.repository.getOrFetchCoverArt(book) },
                            onClick = { onOpenSeriesDetail(group.seriesKey, group.seriesName) }
                        )
                    }
                }
            }
        } else if (filteredBooks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        viewModel.smartShelfFilter == "TAG" && !viewModel.selectedTagFilter.isNullOrBlank() ->
                            "No audiobooks tagged '${viewModel.selectedTagFilter}' yet."
                        viewModel.smartShelfFilter == "TAG" ->
                            "No tagged audiobooks yet. Long-press any book to add custom tags."
                        else ->
                            "No audiobooks match the '${viewModel.smartShelfFilter.lowercase(Locale.ROOT)}' filter."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else if (viewMode == "GRID") {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 145.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (viewModel.smartShelfFilter == "ALL") {
                    if (heroBook != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "hero_${heroBook.id}") {
                            CurrentlyReadingHeroCard(
                                title = heroBook.title,
                                author = heroBook.author,
                                subtitle = activeBookSubtitle.ifBlank { "${heroBook.tracks.size} track(s)" },
                                progressFraction = activeBookProgress,
                                coverBitmap = viewModel.currentCoverArt,
                                isAudio = true,
                                onContinueClick = { onSelectBook(heroBook) }
                            )
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "streak_audio_card") {
                        ReadingStreakStatsCard(
                            snapshot = streakSnapshot,
                            totalAudioListenMs = viewModel.totalListenMs,
                            completedAudioBooks = viewModel.completedBooksCount,
                            onClick = { showReadingInsightsDialog = true }
                        )
                    }
                }

                items(count = filteredBooks.size, key = { idx -> filteredBooks[idx].id }) { index ->
                    val book = filteredBooks[index]
                    val isSelected = book.id == activeBookId
                    BookCardWrapper(
                        book = book,
                        isSelected = isSelected,
                        liveProgress = if (isSelected) activeBookProgress else null,
                        liveSubtitle = if (isSelected) activeBookSubtitle else null,
                        viewMode = "GRID",
                        viewModel = viewModel,
                        onSelectBook = onSelectBook,
                        onLongPressBook = onLongPressBook
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (viewModel.smartShelfFilter == "ALL") {
                    if (heroBook != null) {
                        item(key = "hero_${heroBook.id}") {
                            CurrentlyReadingHeroCard(
                                title = heroBook.title,
                                author = heroBook.author,
                                subtitle = activeBookSubtitle.ifBlank { "${heroBook.tracks.size} track(s)" },
                                progressFraction = activeBookProgress,
                                coverBitmap = viewModel.currentCoverArt,
                                isAudio = true,
                                onContinueClick = { onSelectBook(heroBook) }
                            )
                        }
                    }
                    item(key = "streak_audio_list") {
                        ReadingStreakStatsCard(
                            snapshot = streakSnapshot,
                            totalAudioListenMs = viewModel.totalListenMs,
                            completedAudioBooks = viewModel.completedBooksCount,
                            onClick = { showReadingInsightsDialog = true }
                        )
                    }
                }

                items(count = filteredBooks.size, key = { idx -> filteredBooks[idx].id }) { index ->
                    val book = filteredBooks[index]
                    val isSelected = book.id == activeBookId
                    BookCardWrapper(
                        book = book,
                        isSelected = isSelected,
                        liveProgress = if (isSelected) activeBookProgress else null,
                        liveSubtitle = if (isSelected) activeBookSubtitle else null,
                        viewMode = "LIST",
                        viewModel = viewModel,
                        onSelectBook = onSelectBook,
                        onLongPressBook = onLongPressBook
                    )
                }
            }
        }
    }

    if (showReadingInsightsDialog) {
        ReadingInsightsDialog(
            snapshot = streakSnapshot,
            totalAudioListenMs = viewModel.totalListenMs,
            completedAudioBooks = viewModel.completedBooksCount,
            ebooksCount = viewModel.ebooks.size,
            onDismiss = { showReadingInsightsDialog = false }
        )
    }

    if (showQuotesHub) {
        GlobalQuotesHubSheet(
            repository = viewModel.repository,
            onDismiss = { showQuotesHub = false },
            onOpenQuoteCardStudio = { hl ->
                showQuotesHub = false
                studioQuoteHighlight = hl
            }
        )
    }

    if (studioQuoteHighlight != null) {
        val hl = studioQuoteHighlight!!
        ShareableQuoteCardStudioDialog(
            quoteText = hl.text,
            bookTitle = hl.bookTitle,
            bookAuthor = hl.bookAuthor,
            onDismiss = { studioQuoteHighlight = null }
        )
    }
}

@Composable
fun EbookShelfContent(
    ebooks: List<Ebook>,
    activeEbookId: String,
    viewMode: String,
    viewModel: LibraryViewModel,
    onScanDeviceEbooks: () -> Unit,
    onImportEpubFiles: () -> Unit,
    onSelectEbook: (Ebook) -> Unit,
    onLongPressEbook: (Ebook) -> Unit,
    onOpenSeriesDetail: (seriesKey: String, seriesName: String) -> Unit = { _, _ -> },
    onOrganizeSeriesWithAi: () -> Unit = {}
) {
    var showQuotesHub by remember { mutableStateOf(false) }
    var studioQuoteHighlight by remember { mutableStateOf<EbookHighlight?>(null) }
    var showReadingInsightsDialog by remember { mutableStateOf(false) }
    val streakSnapshot = remember(viewModel.progressRevision, viewModel.totalListenMs) {
        loadReadingStreakSnapshot(viewModel.repository.getPreferences())
    }

    if (ebooks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Scan your Downloads & Books folders for eBooks (.epub, .azw3, .mobi, .pdf novels, .cbz & more), or import files directly.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onScanDeviceEbooks,
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan Device (Downloads & Books)")
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onImportEpubFiles,
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Import eBook File(s)")
                }
            }
        }
        return
    }

    val heroEbook = remember(ebooks, activeEbookId) {
        ebooks.find { it.id == activeEbookId } ?: ebooks.firstOrNull()
    }

    val heroTotalChaps = remember(heroEbook?.id, viewModel.progressRevision) {
        if (heroEbook != null) viewModel.repository.getEbookTotalChapters(heroEbook.id) else 0
    }
    val heroCurrChap = remember(heroEbook?.id, viewModel.progressRevision) {
        if (heroEbook != null) viewModel.repository.getEbookChapterIndex(heroEbook.id) else 0
    }
    val heroProgress = if (heroTotalChaps > 0) ((heroCurrChap + 1).toFloat() / heroTotalChaps).coerceIn(0.02f, 1f) else 0f
    val heroSubtitle = if (heroTotalChaps > 0) "Chapter ${heroCurrChap + 1} of $heroTotalChaps" else "${heroEbook?.format ?: "EPUB"} eBook"

    val availableTags = remember(viewModel.customMetaRevision) {
        viewModel.allKnownTags()
    }
    val customMetaMap = viewModel.customMetaMap
    val seriesCatalog = viewModel.seriesCatalog

    val collapsedSeriesGroups = remember(
        ebooks,
        activeEbookId,
        viewModel.smartShelfFilter,
        viewModel.progressRevision,
        viewModel.customMetaRevision,
        seriesCatalog
    ) {
        if (viewModel.smartShelfFilter != "SERIES") {
            emptyList()
        } else {
            buildCollapsedSeriesGroups(
                items = ebooks,
                idOf = { it.id },
                titleOf = { it.title },
                authorOf = { it.author },
                rawSeriesOf = { "" },
                statusOf = { viewModel.getEbookStatus(it) },
                activeItemId = activeEbookId,
                customMetaMap = customMetaMap,
                seriesCatalog = seriesCatalog,
                crossShelfKeys = viewModel.crossShelfSeriesKeys()
            )
        }
    }

    val filteredEbooks = remember(
        ebooks,
        viewModel.smartShelfFilter,
        viewModel.selectedTagFilter,
        viewModel.progressRevision,
        viewModel.customMetaRevision
    ) {
        when (viewModel.smartShelfFilter) {
            "READING" -> ebooks.filter { viewModel.getEbookStatus(it) == "READING" }
            "UNREAD" -> ebooks.filter { viewModel.getEbookStatus(it) == "UNREAD" }
            "FINISHED" -> ebooks.filter { viewModel.getEbookStatus(it) == "FINISHED" }
            "SERIES" -> emptyList()
            "TAG" -> {
                val activeTag = viewModel.selectedTagFilter
                if (!activeTag.isNullOrBlank()) {
                    ebooks.filter { itemHasTag(it.id, activeTag, customMetaMap) }
                } else {
                    ebooks.filter { customMetaMap[it.id]?.tags?.isNotEmpty() == true }
                }
            }
            else -> ebooks
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SmartShelfFilterRow(
            selectedFilter = viewModel.smartShelfFilter,
            onSelectFilter = { viewModel.updateSmartShelfFilter(it) },
            selectedTag = viewModel.selectedTagFilter,
            availableTags = availableTags,
            onSelectTag = { tag -> viewModel.updateSelectedTagFilter(tag) },
            onOpenQuotesHub = { showQuotesHub = true }
        )

        if (viewModel.smartShelfFilter == "SERIES") {
            if (collapsedSeriesGroups.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OrganizeSeriesAiBanner(
                        isOrganizing = viewModel.isOrganizingSeriesWithAi,
                        hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                        onClick = onOrganizeSeriesWithAi
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No book series found on your eBooks shelf yet. Tap 'Organize Series with AI' above or long-press any eBook to set its Series Name & Order.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (viewMode == "GRID") {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 145.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "ebook_series_ai_banner") {
                        OrganizeSeriesAiBanner(
                            isOrganizing = viewModel.isOrganizingSeriesWithAi,
                            hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                            onClick = onOrganizeSeriesWithAi
                        )
                    }
                    items(count = collapsedSeriesGroups.size, key = { idx -> "ebook_series_${collapsedSeriesGroups[idx].seriesKey}" }) { index ->
                        val group = collapsedSeriesGroups[index]
                        CollapsedSeriesCard(
                            group = group,
                            isAudio = false,
                            viewMode = "GRID",
                            coverRevision = viewModel.coverRevision,
                            loadCover = { eb -> viewModel.repository.getOrFetchEbookCoverArt(eb) },
                            onClick = { onOpenSeriesDetail(group.seriesKey, group.seriesName) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    item(key = "ebook_series_ai_banner_list") {
                        OrganizeSeriesAiBanner(
                            isOrganizing = viewModel.isOrganizingSeriesWithAi,
                            hasApiKey = viewModel.geminiApiKey.isNotBlank(),
                            onClick = onOrganizeSeriesWithAi
                        )
                    }
                    items(count = collapsedSeriesGroups.size, key = { idx -> "ebook_series_list_${collapsedSeriesGroups[idx].seriesKey}" }) { index ->
                        val group = collapsedSeriesGroups[index]
                        CollapsedSeriesCard(
                            group = group,
                            isAudio = false,
                            viewMode = "LIST",
                            coverRevision = viewModel.coverRevision,
                            loadCover = { eb -> viewModel.repository.getOrFetchEbookCoverArt(eb) },
                            onClick = { onOpenSeriesDetail(group.seriesKey, group.seriesName) }
                        )
                    }
                }
            }
        } else if (filteredEbooks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        viewModel.smartShelfFilter == "TAG" && !viewModel.selectedTagFilter.isNullOrBlank() ->
                            "No eBooks tagged '${viewModel.selectedTagFilter}' yet."
                        viewModel.smartShelfFilter == "TAG" ->
                            "No tagged eBooks yet. Long-press any eBook to add custom tags."
                        else ->
                            "No eBooks match the '${viewModel.smartShelfFilter.lowercase(Locale.ROOT)}' filter."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else if (viewMode == "GRID") {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 135.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (viewModel.smartShelfFilter == "ALL") {
                    if (heroEbook != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "hero_eb_${heroEbook.id}") {
                            CurrentlyReadingHeroCard(
                                title = heroEbook.title,
                                author = heroEbook.author,
                                subtitle = heroSubtitle,
                                progressFraction = heroProgress,
                                coverBitmap = viewModel.currentEbookCoverArt,
                                isAudio = false,
                                onContinueClick = { onSelectEbook(heroEbook) }
                            )
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "streak_ebook_card") {
                        ReadingStreakStatsCard(
                            snapshot = streakSnapshot,
                            totalAudioListenMs = viewModel.totalListenMs,
                            completedAudioBooks = viewModel.completedBooksCount,
                            onClick = { showReadingInsightsDialog = true }
                        )
                    }
                }

                items(count = filteredEbooks.size, key = { idx -> filteredEbooks[idx].id }) { index ->
                    val ebook = filteredEbooks[index]
                    EbookCardWrapper(
                        ebook = ebook,
                        isSelected = ebook.id == activeEbookId,
                        viewMode = "GRID",
                        viewModel = viewModel,
                        onSelectEbook = onSelectEbook,
                        onLongPressEbook = onLongPressEbook
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (viewModel.smartShelfFilter == "ALL") {
                    if (heroEbook != null) {
                        item(key = "hero_eb_${heroEbook.id}") {
                            CurrentlyReadingHeroCard(
                                title = heroEbook.title,
                                author = heroEbook.author,
                                subtitle = heroSubtitle,
                                progressFraction = heroProgress,
                                coverBitmap = viewModel.currentEbookCoverArt,
                                isAudio = false,
                                onContinueClick = { onSelectEbook(heroEbook) }
                            )
                        }
                    }
                    item(key = "streak_ebook_list") {
                        ReadingStreakStatsCard(
                            snapshot = streakSnapshot,
                            totalAudioListenMs = viewModel.totalListenMs,
                            completedAudioBooks = viewModel.completedBooksCount,
                            onClick = { showReadingInsightsDialog = true }
                        )
                    }
                }

                items(count = filteredEbooks.size, key = { idx -> filteredEbooks[idx].id }) { index ->
                    val ebook = filteredEbooks[index]
                    EbookCardWrapper(
                        ebook = ebook,
                        isSelected = ebook.id == activeEbookId,
                        viewMode = "LIST",
                        viewModel = viewModel,
                        onSelectEbook = onSelectEbook,
                        onLongPressEbook = onLongPressEbook
                    )
                }
            }
        }
    }

    if (showReadingInsightsDialog) {
        ReadingInsightsDialog(
            snapshot = streakSnapshot,
            totalAudioListenMs = viewModel.totalListenMs,
            completedAudioBooks = viewModel.completedBooksCount,
            ebooksCount = viewModel.ebooks.size,
            onDismiss = { showReadingInsightsDialog = false }
        )
    }

    if (showQuotesHub) {
        GlobalQuotesHubSheet(
            repository = viewModel.repository,
            onDismiss = { showQuotesHub = false },
            onJumpToHighlight = { hl ->
                showQuotesHub = false
                val targetEb = ebooks.find { it.id == hl.ebookId }
                if (targetEb != null) {
                    viewModel.repository.saveEbookProgress(targetEb.id, hl.chapterIndex, 100, 0)
                    onSelectEbook(targetEb)
                }
            },
            onOpenQuoteCardStudio = { hl ->
                showQuotesHub = false
                studioQuoteHighlight = hl
            }
        )
    }

    if (studioQuoteHighlight != null) {
        val hl = studioQuoteHighlight!!
        ShareableQuoteCardStudioDialog(
            quoteText = hl.text,
            bookTitle = hl.bookTitle,
            bookAuthor = hl.bookAuthor,
            onDismiss = { studioQuoteHighlight = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EbookCardWrapper(
    ebook: Ebook,
    isSelected: Boolean,
    viewMode: String,
    viewModel: LibraryViewModel,
    onSelectEbook: (Ebook) -> Unit,
    onLongPressEbook: (Ebook) -> Unit
) {
    var cardArt by remember(ebook.id, viewModel.coverRevision) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(ebook.id, viewModel.coverRevision) {
        val bmp = viewModel.repository.getOrFetchEbookCoverArt(ebook)
        cardArt = bmp?.asImageBitmap()
    }

    val totalChaps = remember(ebook.id, viewModel.progressRevision) {
        viewModel.repository.getEbookTotalChapters(ebook.id)
    }
    val currChap = remember(ebook.id, viewModel.progressRevision) {
        viewModel.repository.getEbookChapterIndex(ebook.id)
    }
    val progress = if (totalChaps > 0) ((currChap + 1).toFloat() / totalChaps).coerceIn(0.02f, 1f) else 0f
    val isVisualPageFormat = ebook.format.uppercase(Locale.ROOT) in VISUAL_PAGE_EBOOK_FORMATS
    val unitLabel = if (isVisualPageFormat) "Section" else "Chapter"
    val customMeta = remember(ebook.id, viewModel.customMetaRevision) {
        viewModel.getCustomMeta(ebook.id)
    }
    val seriesLabel = remember(ebook.id, ebook.title, viewModel.customMetaRevision) {
        resolveEffectiveSeriesName(ebook.id, "", ebook.title, viewModel.customMetaMap)
    }
    val seriesOrderBadge = remember(ebook.id, ebook.title, viewModel.customMetaRevision) {
        formatSeriesOrderBadge(resolveEffectiveSeriesOrder(ebook.id, ebook.title, viewModel.customMetaMap))
    }
    val isCrossShelfSeries = remember(seriesLabel, viewModel.books, viewModel.ebooks, viewModel.customMetaRevision) {
        seriesLabel.isNotBlank() && viewModel.crossShelfSeriesKeys().contains(seriesLabel.lowercase(Locale.ROOT))
    }
    val formattedSeriesDisplay = remember(seriesLabel, seriesOrderBadge) {
        when {
            seriesLabel.isNotBlank() && seriesOrderBadge.isNotBlank() -> "$seriesLabel $seriesOrderBadge"
            seriesLabel.isNotBlank() -> seriesLabel
            seriesOrderBadge.isNotBlank() -> "Book $seriesOrderBadge"
            else -> ""
        }
    }
    val subtitle = when {
        viewModel.smartShelfFilter == "SERIES" && formattedSeriesDisplay.isNotBlank() -> "Series: $formattedSeriesDisplay"
        totalChaps > 0 -> "$unitLabel ${currChap + 1} of $totalChaps"
        else -> "${ebook.format} eBook"
    }
    val authorLine = if (customMeta.customSeries.isNotBlank() && viewModel.smartShelfFilter != "SERIES") {
        "$formattedSeriesDisplay • ${ebook.author}"
    } else {
        ebook.author
    }

    if (viewMode == "GRID") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { onSelectEbook(ebook) },
                    onLongClick = { onLongPressEbook(ebook) }
                )
        ) {
            TactileBookCover(
                coverArt = cardArt,
                fallbackIcon = Icons.Default.MenuBook,
                progress = progress,
                badgeText = ebook.format,
                cornerRadius = 12.dp,
                shadowElevation = if (isSelected) 10.dp else 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.67f)
            )
            Spacer(Modifier.height(8.dp))
            Text(ebook.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(authorLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (isSelected || viewModel.smartShelfFilter == "SERIES") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isCrossShelfSeries) {
                Spacer(Modifier.height(3.dp))
                CrossShelfSeriesBadge()
            }
            BookTagPillsRow(tags = customMeta.tags)
        }
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { onSelectEbook(ebook) },
                    onLongClick = { onLongPressEbook(ebook) }
                ),
            colors = CardDefaults.cardColors(
                containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
            ),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TactileBookCover(
                    coverArt = cardArt,
                    fallbackIcon = Icons.Default.MenuBook,
                    progress = progress,
                    cornerRadius = 8.dp,
                    shadowElevation = 5.dp,
                    modifier = Modifier.width(54.dp).height(80.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(ebook.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(authorLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (isCrossShelfSeries) {
                        Spacer(Modifier.height(3.dp))
                        CrossShelfSeriesBadge()
                    }
                    BookTagPillsRow(tags = customMeta.tags)
                }
                Icon(Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(
    ebook: Ebook,
    repository: AudiobookRepository,
    chapters: List<EbookChapter>,
    currentChapterIndex: Int,
    isLoading: Boolean,
    fontSizeSp: Float,
    readerTheme: String,
    isEmbeddedPane: Boolean = false,
    isFullScreen: Boolean = false,
    onToggleFullScreen: (() -> Unit)? = null,
    onBackToShelf: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onUpdateFontSize: (Float) -> Unit,
    onUpdateTheme: (String) -> Unit,
    onReloadEbook: () -> Unit = {},
    volumeKeyPageTurnEvents: SharedFlow<Int>? = null,
    onReaderActiveChanged: (Boolean) -> Unit = {},
    onTtsPlayingChanged: (Boolean) -> Unit = {},
    onModalOverlayChanged: (Boolean) -> Unit = {},
    onOpenRecapGlossary: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { repository.getPreferences() }
    val fmtUpper = ebook.format.uppercase(Locale.ROOT)
    val resolvedChapters = remember(chapters, ebook.title) {
        resolveSmartChapterTitles(chapters, ebook.title)
    }
    val currentChapter = resolvedChapters.getOrNull(currentChapterIndex)
    val isVisualPageMode = (fmtUpper in VISUAL_PAGE_EBOOK_FORMATS) && (currentChapter?.bodyText.isNullOrBlank())

    var activePresetId by remember { mutableStateOf(prefs.getString("ebook_preset_id", "EDITORIAL") ?: "EDITORIAL") }
    var fontFamilyKey by remember { mutableStateOf(prefs.getString("ebook_font_family", "SERIF") ?: "SERIF") }
    var lineHeightMultiplier by remember { mutableFloatStateOf(prefs.getFloat("ebook_line_height_mult", 1.42f)) }
    var paragraphSpacingDp by remember { mutableFloatStateOf(prefs.getFloat("ebook_para_spacing_dp", 12f)) }
    var marginScale by remember { mutableFloatStateOf(prefs.getFloat("ebook_margin_scale", 1.0f)) }
    var isJustified by remember { mutableStateOf(prefs.getBoolean("ebook_text_justified", true)) }
    var respectPublisherCss by remember { mutableStateOf(prefs.getBoolean("ebook_respect_css", false)) }
    var customBgHex by remember { mutableStateOf(prefs.getString("ebook_custom_bg_hex", "#121E18") ?: "#121E18") }
    var customTextHex by remember { mutableStateOf(prefs.getString("ebook_custom_text_hex", "#E6EFEA") ?: "#E6EFEA") }
    var showCustomizeLayoutDrawer by remember { mutableStateOf(false) }
    var showCustomThemeBuilder by remember { mutableStateOf(false) }

    // Reading mode: PAGE_CURL (default), SIMPLE_SLIDE, or CONTINUOUS_SCROLL
    var readingMode by remember {
        mutableStateOf(prefs.getString(PREF_EBOOK_READING_MODE, READING_MODE_PAGE_CURL) ?: READING_MODE_PAGE_CURL)
    }
    val isContinuousScroll = readingMode == READING_MODE_CONTINUOUS_SCROLL && !isVisualPageMode
    val isSimpleSlide = readingMode == READING_MODE_SIMPLE_SLIDE
    var scrollChromeBarsVisible by remember { mutableStateOf(true) }

    // Adaptive Kindle-style reading pace & footer display mode
    var footerMode by remember {
        mutableStateOf(prefs.getString(PREF_EBOOK_FOOTER_MODE, FOOTER_MODE_CHAPTER_TIME) ?: FOOTER_MODE_CHAPTER_TIME)
    }
    var readingPaceState by remember { mutableStateOf(loadReadingPaceState(prefs)) }
    var lastPageTurnTimestampMs by remember(ebook.id, currentChapterIndex) {
        mutableLongStateOf(System.currentTimeMillis())
    }

    // Item 4: Search in this book state
    var showInBookSearchDialog by remember { mutableStateOf(false) }
    var inBookSearchQuery by remember { mutableStateOf("") }

    var dualPageSpreadEnabled by remember { mutableStateOf(prefs.getBoolean("ebook_dual_page_spread", true)) }
    var edgeBrightnessEnabled by remember { mutableStateOf(prefs.getBoolean("ebook_edge_brightness", true)) }
    var readerBrightness by remember { mutableFloatStateOf(prefs.getFloat("ebook_brightness_level", 0.80f)) }
    var isDraggingBrightness by remember { mutableStateOf(false) }
    var activeFootnotePopup by remember { mutableStateOf<Pair<String, String>?>(null) }
    var returnBookmark by remember { mutableStateOf<ReaderReturnBookmark?>(null) }

    var allHighlights by remember { mutableStateOf(loadAllEbookHighlights(repository)) }
    val currentChapterHighlights = remember(allHighlights, ebook.id, currentChapterIndex) {
        allHighlights.filter { it.ebookId == ebook.id && it.chapterIndex == currentChapterIndex }
    }
    var selectedPassageText by remember { mutableStateOf<String?>(null) }
    val passageSentences = remember(selectedPassageText) {
        val raw = selectedPassageText ?: ""
        if (raw.isBlank()) emptyList()
        else raw.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    var selectedSentenceIndices by remember(selectedPassageText) {
        mutableStateOf(passageSentences.indices.toSet())
    }
    val effectiveSelectedQuoteText = remember(passageSentences, selectedSentenceIndices, selectedPassageText) {
        if (passageSentences.size <= 1 || selectedSentenceIndices.isEmpty()) {
            selectedPassageText ?: ""
        } else {
            passageSentences.filterIndexed { index, _ -> index in selectedSentenceIndices }.joinToString(" ")
        }
    }

    var showAddNoteDialogForPassage by remember { mutableStateOf(false) }
    var noteDraftText by remember { mutableStateOf("") }
    var pendingHighlightColorHex by remember { mutableStateOf("#F5C542") }
    var showQuotesHubSheet by remember { mutableStateOf(false) }
    var activeQuoteStudioPassage by remember { mutableStateOf<String?>(null) }

    var isTtsBarVisible by remember { mutableStateOf(false) }
    var isTtsPlaying by remember { mutableStateOf(false) }
    var ttsSentenceIndex by remember { mutableIntStateOf(0) }
    var ttsSpeed by remember { mutableFloatStateOf(prefs.getFloat("ebook_tts_speed", 1.0f)) }
    var ttsSleepMinutesRemaining by remember { mutableIntStateOf(0) }
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsReady by remember { mutableStateOf(false) }
    var ttsAutoAdvancePageTrigger by remember { mutableIntStateOf(0) }
    var availableTtsVoices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    var selectedVoiceName by remember { mutableStateOf(prefs.getString("ebook_tts_voice_name", "") ?: "") }
    var showVoicePickerDialog by remember { mutableStateOf(false) }

    fun lookupWordInDictionary(word: String) {
        val cleanWord = word.trim(Char::isLetterOrDigit).trim()
        if (cleanWord.isBlank()) return
        try {
            val intent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, cleanWord)
                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return
            }
        } catch (_: Throwable) {}
        try {
            val dictIntent = Intent("android.intent.action.DEFINE").apply {
                putExtra("android.intent.extra.TEXT", cleanWord)
            }
            if (dictIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(dictIntent)
                return
            }
        } catch (_: Throwable) {}
        Toast.makeText(context, "No dictionary app installed for \"$cleanWord\".", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(ebook.id) {
        recordReadingActivity(prefs, pagesAdded = 0, minutesAdded = 0)
        while (true) {
            delay(60_000L)
            recordReadingActivity(prefs, pagesAdded = 0, minutesAdded = 1)
        }
    }

    LaunchedEffect(ttsSleepMinutesRemaining, isTtsPlaying) {
        if (isTtsPlaying && ttsSleepMinutesRemaining > 0) {
            delay(60_000L)
            ttsSleepMinutesRemaining = (ttsSleepMinutesRemaining - 1).coerceAtLeast(0)
            if (ttsSleepMinutesRemaining == 0) {
                isTtsPlaying = false
                ttsEngine?.stop()
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(context) {
        var engineRef: TextToSpeech? = null
        val tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engineRef?.let { eng ->
                    try {
                        eng.language = Locale.getDefault()
                        eng.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        val voicesList = eng.voices?.filter { v ->
                            v.locale.language.equals(Locale.getDefault().language, ignoreCase = true) ||
                                v.locale.language.equals("en", ignoreCase = true)
                        }?.sortedWith(
                            compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                                .thenBy { it.name }
                        )?.take(18) ?: emptyList()

                        availableTtsVoices = voicesList
                        if (selectedVoiceName.isNotBlank()) {
                            voicesList.firstOrNull { it.name == selectedVoiceName }?.let { eng.voice = it }
                        }

                        eng.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onError(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                coroutineScope.launch(Dispatchers.Main) {
                                    if (isTtsPlaying) {
                                        ttsAutoAdvancePageTrigger++
                                    }
                                }
                            }
                        })
                        isTtsReady = true
                    } catch (_: Throwable) {}
                }
            }
        }
        engineRef = tts
        ttsEngine = tts
        onDispose {
            try {
                tts.stop()
                tts.shutdown()
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(returnBookmark) {
        val currentBm = returnBookmark ?: return@LaunchedEffect
        delay(8000L)
        if (returnBookmark == currentBm) {
            returnBookmark = null
        }
    }

    LaunchedEffect(readerBrightness, isDraggingBrightness) {
        if (isDraggingBrightness) {
            val activity = context as? Activity
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = readerBrightness.coerceIn(0.05f, 1.0f)
                win.attributes = lp
            }
        }
    }

    val isTocChapter = remember(currentChapter, resolvedChapters) {
        val t = currentChapter?.title?.trim() ?: ""
        t.equals("Contents", ignoreCase = true) ||
            t.equals("Table of Contents", ignoreCase = true) ||
            (currentChapterIndex <= 4 && (currentChapter?.bodyText?.lines()?.count {
                it.trim().startsWith("Chapter ", ignoreCase = true)
            } ?: 0) >= 3)
    }

    val isDarkReader = readerTheme != "SEPIA" && readerTheme != "LIGHT"
    val bgColor = when (readerTheme) {
        "SEPIA" -> Color(0xFFF4ECD8)
        "LIGHT" -> Color(0xFFFAFAFA)
        "DUSK" -> Color(0xFF22272E)
        "OLED" -> Color(0xFF000000)
        "CUSTOM" -> parseSafeHexColor(customBgHex, Color(0xFF121E18))
        else -> Color(0xFF0A140F)
    }
    val textColor = when (readerTheme) {
        "SEPIA" -> Color(0xFF3B2F2F)
        "LIGHT" -> Color(0xFF1C2420)
        "DUSK" -> Color(0xFFD5DCE4)
        "OLED" -> Color(0xFFB5BDC4)
        "CUSTOM" -> parseSafeHexColor(customTextHex, Color(0xFFE6EFEA))
        else -> Color(0xFFE8F0EC)
    }
    val accentColor = when (readerTheme) {
        "SEPIA" -> Color(0xFF8B5A2B)
        "LIGHT" -> Color(0xFF2D5A27)
        "DUSK" -> Color(0xFF79C0FF)
        "OLED" -> Color(0xFFD4AF37)
        else -> Color(0xFFD4AF37)
    }
    val linkColor = when (readerTheme) {
        "SEPIA" -> Color(0xFF1B5E91)
        "LIGHT" -> Color(0xFF1558D6)
        else -> Color(0xFF58A6FF)
    }

    var showTocDialog by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var pdfOriginalPageMode by remember {
        mutableStateOf(prefs.getBoolean("pdf_original_page_mode", false))
    }

    var subPageIndex by remember(ebook.id, currentChapterIndex) { mutableIntStateOf(0) }
    var activeCharOffset by remember(ebook.id, currentChapterIndex) {
        mutableIntStateOf(repository.getEbookCharOffset(ebook.id))
    }
    var startAtLastSubPage by remember { mutableStateOf(false) }
    var pendingReturnSubPage by remember { mutableIntStateOf(-1) }

    var renderedPageBitmap by remember(ebook.id, currentChapterIndex, readerTheme) { mutableStateOf<Bitmap?>(null) }
    var nextPageBitmap by remember(ebook.id, currentChapterIndex, readerTheme) { mutableStateOf<Bitmap?>(null) }
    var prevPageBitmap by remember(ebook.id, currentChapterIndex, readerTheme) { mutableStateOf<Bitmap?>(null) }
    var isRenderingVisualPage by remember(ebook.id, currentChapterIndex) { mutableStateOf(false) }

    val curlBuffers = remember { CurlMeshBuffers() }
    var curlDirection by remember { mutableIntStateOf(0) } // 0 = idle, 1 = forward, -1 = backward
    var isCurlDragging by remember { mutableStateOf(false) }
    var curlAnchorYNorm by remember { mutableFloatStateOf(0.68f) }
    var liveTipXNorm by remember { mutableFloatStateOf(1f) }
    var liveTipYNorm by remember { mutableFloatStateOf(0.68f) }
    val curlTipXAnim = remember { Animatable(1f) }
    val curlTipYAnim = remember { Animatable(0.68f) }
    var liveSlideProgress by remember { mutableFloatStateOf(0f) }
    val slideProgressAnim = remember { Animatable(0f) }

    // Report TTS and internal modal overlay state to MainActivity for reliable hardware volume-key interception.
    // Reader visibility itself is tracked deterministically in MainActivity from isEbookReaderVisible
    // so pane transitions (embedded foldable pane <-> fullscreen) can never clear isEbookReaderActive.
    DisposableEffect(Unit) {
        onDispose {
            onTtsPlayingChanged(false)
            onModalOverlayChanged(false)
        }
    }
    LaunchedEffect(isTtsPlaying) {
        onTtsPlayingChanged(isTtsPlaying)
    }
    val hasInternalReaderModal = showInBookSearchDialog ||
        showVoicePickerDialog ||
        showAddNoteDialogForPassage ||
        showQuotesHubSheet ||
        activeQuoteStudioPassage != null ||
        activeFootnotePopup != null ||
        showTocDialog ||
        showReaderSettings ||
        showCustomizeLayoutDrawer ||
        showCustomThemeBuilder
    LaunchedEffect(hasInternalReaderModal) {
        onModalOverlayChanged(hasInternalReaderModal)
    }
    LaunchedEffect(isContinuousScroll) {
        if (!isContinuousScroll) {
            scrollChromeBarsVisible = true
        }
    }

    fun saveHighlightForPassage(passage: String, colorHex: String, noteText: String = "") {
        val clean = passage.trim()
        if (clean.isEmpty()) return
        val existingFiltered = allHighlights.filterNot {
            it.ebookId == ebook.id && it.chapterIndex == currentChapterIndex && it.text.equals(clean, ignoreCase = true)
        }
        val newEntry = EbookHighlight(
            ebookId = ebook.id,
            bookTitle = ebook.title,
            bookAuthor = ebook.author,
            chapterIndex = currentChapterIndex,
            chapterTitle = currentChapter?.title ?: "Chapter ${currentChapterIndex + 1}",
            text = clean,
            colorHex = colorHex,
            note = noteText.trim()
        )
        val updated = listOf(newEntry) + existingFiltered
        allHighlights = updated
        saveAllEbookHighlights(repository, updated)
    }

    LaunchedEffect(currentChapterIndex, ebook.id, isVisualPageMode, readerTheme) {
        if (isVisualPageMode) {
            isRenderingVisualPage = true
            renderedPageBitmap = repository.renderPdfPageBitmap(ebook, currentChapterIndex, 1400, readerTheme)
            isRenderingVisualPage = false
            if (currentChapterIndex + 1 < resolvedChapters.size) {
                nextPageBitmap = repository.renderPdfPageBitmap(ebook, currentChapterIndex + 1, 1200, readerTheme)
            }
            if (currentChapterIndex > 0) {
                prevPageBitmap = repository.renderPdfPageBitmap(ebook, currentChapterIndex - 1, 1200, readerTheme)
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .let { if (!isEmbeddedPane) it.windowInsetsPadding(WindowInsets.systemBars) else it }
    ) {
        val isWideScreen = maxWidth >= 580.dp
        val useDualSpread = isWideScreen && dualPageSpreadEnabled && !isVisualPageMode
        val pageStep = if (useDualSpread) 2 else 1

        val showTopAndBottomBars = !isContinuousScroll || scrollChromeBarsVisible

        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showTopAndBottomBars,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        color = bgColor,
                        tonalElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (!isEmbeddedPane) {
                                IconButton(onClick = onBackToShelf) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Back", tint = accentColor)
                                }
                            } else if (onToggleFullScreen != null) {
                                IconButton(onClick = onToggleFullScreen) {
                                    Icon(
                                        imageVector = if (isFullScreen) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                                        contentDescription = "Toggle Full Screen",
                                        tint = accentColor
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp)
                                    .clickable { showTocDialog = true },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = ebook.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = currentChapter?.title ?: if (isVisualPageMode) "Page ${currentChapterIndex + 1}" else "Loading...",
                                    fontSize = 11.sp,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!isVisualPageMode) {
                                    IconButton(onClick = { showInBookSearchDialog = true }) {
                                        Icon(Icons.Default.Search, contentDescription = "Search in book", tint = accentColor)
                                    }
                                    IconButton(
                                        onClick = {
                                            isTtsBarVisible = !isTtsBarVisible
                                            if (!isTtsBarVisible) {
                                                isTtsPlaying = false
                                                ttsEngine?.stop()
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VolumeUp,
                                            contentDescription = "Read Aloud (TTS)",
                                            tint = if (isTtsPlaying) MaterialTheme.colorScheme.primary else accentColor
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onOpenRecapGlossary,
                                    modifier = Modifier.testTag("ebook_recap_glossary_button")
                                ) {
                                    Icon(Icons.Default.AutoStories, contentDescription = "Recap & Glossary", tint = accentColor)
                                }
                                IconButton(onClick = { showQuotesHubSheet = true }) {
                                    Icon(Icons.Default.FormatQuote, contentDescription = "Quotes & Highlights Hub", tint = accentColor)
                                }
                                IconButton(onClick = { showTocDialog = true }) {
                                    Icon(Icons.Default.FormatListNumbered, contentDescription = "Chapters", tint = accentColor)
                                }
                                TextButton(
                                    onClick = { showReaderSettings = true },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("ebook_appearance_button")
                                ) {
                                    Text(
                                        text = "Aa",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Serif,
                                        color = accentColor
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = accentColor.copy(alpha = 0.14f))
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(bgColor)
            ) {
                val density = LocalDensity.current
                val bottomBarHeightDp = 48.dp
                val effectiveBottomBarDp = if (showTopAndBottomBars) bottomBarHeightDp else 0.dp
                val canvasWidthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(100) }
                val canvasHeightPx = with(density) { (maxHeight - effectiveBottomBarDp).toPx().toInt().coerceAtLeast(100) }
                val fontSizePx = with(density) { fontSizeSp.sp.toPx() }
                val singleColumnWidthPx = if (useDualSpread) ((canvasWidthPx - 24) / 2).coerceAtLeast(100) else canvasWidthPx

                val subPages = remember(
                    currentChapter?.bodyText,
                    currentChapter?.title,
                    singleColumnWidthPx,
                    canvasHeightPx,
                    fontSizePx,
                    fontFamilyKey,
                    lineHeightMultiplier,
                    marginScale,
                    isJustified,
                    paragraphSpacingDp,
                    isVisualPageMode
                ) {
                    if (isVisualPageMode) listOf("")
                    else paginateChapterByMeasuredLayout(
                        bodyText = currentChapter?.bodyText ?: "",
                        headingText = currentChapter?.title ?: "",
                        widthPx = singleColumnWidthPx,
                        heightPx = canvasHeightPx,
                        fontSizePx = fontSizePx,
                        fontFamilyKey = fontFamilyKey,
                        lineHeightMultiplier = lineHeightMultiplier,
                        marginScale = marginScale,
                        isJustified = isJustified,
                        paragraphSpacingDp = paragraphSpacingDp
                    )
                }

                val subPageCharOffsets = remember(subPages) {
                    val offsets = IntArray(subPages.size)
                    var running = 0
                    for (i in subPages.indices) {
                        offsets[i] = running
                        running += subPages[i].length + 1
                    }
                    offsets.toList()
                }

                LaunchedEffect(subPages, subPageCharOffsets, currentChapterIndex, useDualSpread) {
                    if (pendingReturnSubPage >= 0) {
                        val target = pendingReturnSubPage.coerceIn(0, subPages.lastIndex.coerceAtLeast(0))
                        subPageIndex = if (useDualSpread) (target / 2) * 2 else target
                        pendingReturnSubPage = -1
                        val charOff = subPageCharOffsets.getOrElse(subPageIndex) { 0 }
                        activeCharOffset = charOff
                        repository.saveEbookCharOffset(ebook.id, charOff)
                    } else if (startAtLastSubPage) {
                        val lastIdx = subPages.lastIndex.coerceAtLeast(0)
                        subPageIndex = if (useDualSpread) (lastIdx / 2) * 2 else lastIdx
                        startAtLastSubPage = false
                        val charOff = subPageCharOffsets.getOrElse(subPageIndex) { 0 }
                        activeCharOffset = charOff
                        repository.saveEbookCharOffset(ebook.id, charOff)
                    } else if (!isVisualPageMode && subPageCharOffsets.isNotEmpty()) {
                        val savedOffset = activeCharOffset.coerceAtLeast(0)
                        val matchedIdx = subPageCharOffsets.indexOfLast { it <= savedOffset }.coerceAtLeast(0)
                        val alignedIdx = if (useDualSpread) (matchedIdx / 2) * 2 else matchedIdx
                        subPageIndex = alignedIdx.coerceIn(0, subPages.lastIndex.coerceAtLeast(0))
                    } else if (subPageIndex > subPages.lastIndex) {
                        subPageIndex = subPages.lastIndex.coerceAtLeast(0)
                    }
                }

                val canGoNext = if (isContinuousScroll) {
                    currentChapterIndex + 1 < resolvedChapters.size
                } else {
                    (subPageIndex + pageStep < subPages.size) || (currentChapterIndex + 1 < resolvedChapters.size)
                }
                val canGoPrev = if (isContinuousScroll) {
                    currentChapterIndex > 0
                } else {
                    (subPageIndex > 0) || (currentChapterIndex > 0)
                }

                val chapterScrollState = remember(ebook.id, currentChapterIndex, readingMode) {
                    ScrollState(0)
                }
                var hasRestoredScrollOffset by remember(ebook.id, currentChapterIndex, readingMode) {
                    mutableStateOf(false)
                }

                LaunchedEffect(isContinuousScroll, ebook.id, currentChapterIndex, chapterScrollState.maxValue) {
                    if (isContinuousScroll && !hasRestoredScrollOffset && chapterScrollState.maxValue > 0) {
                        val chapLen = (currentChapter?.bodyText?.length ?: 0).coerceAtLeast(1)
                        val frac = (activeCharOffset.toFloat() / chapLen.toFloat()).coerceIn(0f, 1f)
                        val targetPx = (frac * chapterScrollState.maxValue).roundToInt().coerceIn(0, chapterScrollState.maxValue)
                        chapterScrollState.scrollTo(targetPx)
                        hasRestoredScrollOffset = true
                    } else if (isContinuousScroll && !hasRestoredScrollOffset && (currentChapter?.bodyText?.length ?: 0) > 0 && chapterScrollState.maxValue == 0) {
                        hasRestoredScrollOffset = true
                    }
                }

                LaunchedEffect(isContinuousScroll, ebook.id, currentChapterIndex) {
                    if (!isContinuousScroll) return@LaunchedEffect
                    var lastPaceSampleOffset = activeCharOffset
                    var lastPaceSampleMs = System.currentTimeMillis()
                    var lastSavedOffset = activeCharOffset
                    snapshotFlow { Pair(chapterScrollState.value, chapterScrollState.maxValue) }
                        .collect { (scrollVal, maxVal) ->
                            if (maxVal <= 0 || !hasRestoredScrollOffset) return@collect
                            val chapLen = currentChapter?.bodyText?.length ?: 0
                            if (chapLen <= 0) return@collect
                            val approxOffset = ((scrollVal.toFloat() / maxVal.toFloat()) * chapLen.toFloat())
                                .roundToInt()
                                .coerceIn(0, chapLen)
                            activeCharOffset = approxOffset

                            val nowMs = System.currentTimeMillis()
                            val elapsedMs = nowMs - lastPaceSampleMs
                            if (elapsedMs > MAX_ACTIVE_READING_INTERVAL_MS) {
                                lastPaceSampleMs = nowMs
                                lastPaceSampleOffset = approxOffset
                            } else {
                                val deltaChars = approxOffset - lastPaceSampleOffset
                                if (deltaChars >= 220 && elapsedMs >= MIN_ACTIVE_READING_INTERVAL_MS) {
                                    val updatedPace = recordReadingPaceSample(readingPaceState, deltaChars, elapsedMs)
                                    if (updatedPace != readingPaceState) {
                                        readingPaceState = updatedPace
                                        saveReadingPaceState(prefs, updatedPace)
                                    }
                                    lastPaceSampleMs = nowMs
                                    lastPaceSampleOffset = approxOffset
                                } else if (deltaChars < -220) {
                                    lastPaceSampleMs = nowMs
                                    lastPaceSampleOffset = approxOffset
                                }
                            }

                            if (abs(approxOffset - lastSavedOffset) >= 80 || scrollVal == 0 || scrollVal >= maxVal - 4) {
                                lastSavedOffset = approxOffset
                                repository.saveEbookProgress(
                                    ebook.id,
                                    currentChapterIndex,
                                    resolvedChapters.size.coerceAtLeast(1),
                                    approxOffset
                                )
                            }
                        }
                }

                DisposableEffect(isContinuousScroll, ebook.id, currentChapterIndex) {
                    onDispose {
                        if (isContinuousScroll) {
                            repository.saveEbookProgress(
                                ebook.id,
                                currentChapterIndex,
                                resolvedChapters.size.coerceAtLeast(1),
                                activeCharOffset
                            )
                        }
                    }
                }

                fun commitNextPage() {
                    selectedPassageText = null
                    ttsSentenceIndex = 0
                    if (!isVisualPageMode && !isContinuousScroll) {
                        val leftLen = subPages.getOrElse(subPageIndex) { "" }.length
                        val rightLen = if (useDualSpread) subPages.getOrElse(subPageIndex + 1) { "" }.length else 0
                        val charsOnPage = leftLen + rightLen
                        val nowMs = System.currentTimeMillis()
                        val updatedPace = recordReadingPaceSample(
                            current = readingPaceState,
                            charsRead = charsOnPage,
                            elapsedMs = nowMs - lastPageTurnTimestampMs
                        )
                        if (updatedPace != readingPaceState) {
                            readingPaceState = updatedPace
                            saveReadingPaceState(prefs, updatedPace)
                        }
                        lastPageTurnTimestampMs = nowMs
                    }
                    recordReadingActivity(prefs, pagesAdded = pageStep, minutesAdded = 0)
                    if (!isContinuousScroll && subPageIndex + pageStep < subPages.size) {
                        subPageIndex += pageStep
                        val newOffset = subPageCharOffsets.getOrElse(subPageIndex) { 0 }
                        activeCharOffset = newOffset
                        repository.saveEbookProgress(ebook.id, currentChapterIndex, resolvedChapters.size.coerceAtLeast(1), newOffset)
                    } else if (currentChapterIndex + 1 < resolvedChapters.size) {
                        startAtLastSubPage = false
                        subPageIndex = 0
                        activeCharOffset = 0
                        repository.saveEbookCharOffset(ebook.id, 0)
                        onSelectChapter(currentChapterIndex + 1)
                    } else {
                        isTtsPlaying = false
                        ttsEngine?.stop()
                    }
                }

                fun commitPrevPage() {
                    selectedPassageText = null
                    ttsSentenceIndex = 0
                    lastPageTurnTimestampMs = System.currentTimeMillis()
                    if (!isContinuousScroll && subPageIndex > 0) {
                        subPageIndex = (subPageIndex - pageStep).coerceAtLeast(0)
                        val newOffset = subPageCharOffsets.getOrElse(subPageIndex) { 0 }
                        activeCharOffset = newOffset
                        repository.saveEbookProgress(ebook.id, currentChapterIndex, resolvedChapters.size.coerceAtLeast(1), newOffset)
                    } else if (currentChapterIndex > 0) {
                        startAtLastSubPage = !isContinuousScroll
                        if (isContinuousScroll) {
                            activeCharOffset = 0
                            repository.saveEbookCharOffset(ebook.id, 0)
                        }
                        onSelectChapter(currentChapterIndex - 1)
                    }
                }

                fun animatePageTurnForward(tapYNorm: Float = 0.68f) {
                    if (isContinuousScroll) {
                        if (canGoNext) commitNextPage()
                        return
                    }
                    if (!canGoNext || curlDirection != 0 || curlTipXAnim.isRunning || slideProgressAnim.isRunning) return
                    if (isSimpleSlide) {
                        coroutineScope.launch {
                            isCurlDragging = false
                            slideProgressAnim.snapTo(0f)
                            curlDirection = 1
                            slideProgressAnim.animateTo(1f, tween(durationMillis = 250, easing = FastOutSlowInEasing))
                            commitNextPage()
                            curlDirection = 0
                            slideProgressAnim.snapTo(0f)
                        }
                        return
                    }
                    val startTapY = tapYNorm.coerceIn(0.12f, 0.88f)
                    val midArcY = if (abs(startTapY - 0.5f) < 0.12f) {
                        0.64f
                    } else {
                        startTapY
                    }
                    val endX = if (useDualSpread) 0f else -1.24f
                    coroutineScope.launch {
                        curlAnchorYNorm = startTapY
                        isCurlDragging = false
                        curlTipXAnim.snapTo(0.985f)
                        curlTipYAnim.snapTo(startTapY)
                        curlDirection = 1
                        val yJob = launch {
                            curlTipYAnim.animateTo(midArcY, tween(durationMillis = 180, easing = FastOutSlowInEasing))
                            curlTipYAnim.animateTo(0.50f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
                        }
                        curlTipXAnim.animateTo(endX, tween(durationMillis = 460, easing = FastOutSlowInEasing))
                        yJob.cancel()
                        commitNextPage()
                        curlDirection = 0
                        curlTipXAnim.snapTo(1f)
                    }
                }

                fun animatePageTurnBackward(tapYNorm: Float = 0.68f) {
                    if (isContinuousScroll) {
                        if (canGoPrev) commitPrevPage()
                        return
                    }
                    if (!canGoPrev || curlDirection != 0 || curlTipXAnim.isRunning || slideProgressAnim.isRunning) return
                    if (isSimpleSlide) {
                        coroutineScope.launch {
                            isCurlDragging = false
                            slideProgressAnim.snapTo(0f)
                            curlDirection = -1
                            slideProgressAnim.animateTo(1f, tween(durationMillis = 250, easing = FastOutSlowInEasing))
                            commitPrevPage()
                            curlDirection = 0
                            slideProgressAnim.snapTo(0f)
                        }
                        return
                    }
                    val startTapY = tapYNorm.coerceIn(0.12f, 0.88f)
                    val midArcY = if (abs(startTapY - 0.5f) < 0.12f) {
                        0.64f
                    } else {
                        startTapY
                    }
                    val startX = if (useDualSpread) 0.01f else -1.16f
                    coroutineScope.launch {
                        curlAnchorYNorm = startTapY
                        isCurlDragging = false
                        curlTipXAnim.snapTo(startX)
                        curlTipYAnim.snapTo(0.50f)
                        curlDirection = -1
                        val yJob = launch {
                            curlTipYAnim.animateTo(midArcY, tween(durationMillis = 200, easing = FastOutSlowInEasing))
                            curlTipYAnim.animateTo(startTapY, tween(durationMillis = 260, easing = FastOutSlowInEasing))
                        }
                        curlTipXAnim.animateTo(1f, tween(durationMillis = 460, easing = FastOutSlowInEasing))
                        yJob.cancel()
                        commitPrevPage()
                        curlDirection = 0
                        curlTipXAnim.snapTo(1f)
                    }
                }

                // Collect hardware Volume Down (+1) / Volume Up (-1) events from MainActivity
                val currentAnimateForward by rememberUpdatedState(::animatePageTurnForward)
                val currentAnimateBackward by rememberUpdatedState(::animatePageTurnBackward)
                val currentCommitNext by rememberUpdatedState(::commitNextPage)
                val currentCommitPrev by rememberUpdatedState(::commitPrevPage)
                val currentIsContinuousScroll by rememberUpdatedState(isContinuousScroll)
                val currentScrollState by rememberUpdatedState(chapterScrollState)
                val currentViewportHeightPx by rememberUpdatedState(canvasHeightPx)
                val currentCanGoNext by rememberUpdatedState(canGoNext)
                val currentCanGoPrev by rememberUpdatedState(canGoPrev)

                LaunchedEffect(volumeKeyPageTurnEvents) {
                    volumeKeyPageTurnEvents?.collect { direction ->
                        if (currentIsContinuousScroll) {
                            val stepPx = (currentViewportHeightPx * 0.82f).roundToInt().coerceAtLeast(180)
                            if (direction > 0) {
                                if (currentScrollState.value < currentScrollState.maxValue - 4) {
                                    currentScrollState.animateScrollTo(
                                        (currentScrollState.value + stepPx).coerceAtMost(currentScrollState.maxValue)
                                    )
                                } else if (currentCanGoNext) {
                                    currentCommitNext()
                                }
                            } else {
                                if (currentScrollState.value > 4) {
                                    currentScrollState.animateScrollTo(
                                        (currentScrollState.value - stepPx).coerceAtLeast(0)
                                    )
                                } else if (currentCanGoPrev) {
                                    currentCommitPrev()
                                }
                            }
                        } else {
                            if (direction > 0) {
                                currentAnimateForward(0.68f)
                            } else {
                                currentAnimateBackward(0.68f)
                            }
                        }
                    }
                }

                fun animateJumpToChapter(targetIdx: Int, targetSubPage: Int = 0, recordReturnPill: Boolean = true) {
                    if (targetIdx !in resolvedChapters.indices || curlDirection != 0 || curlTipXAnim.isRunning || slideProgressAnim.isRunning) return
                    selectedPassageText = null
                    ttsSentenceIndex = 0
                    lastPageTurnTimestampMs = System.currentTimeMillis()
                    if (recordReturnPill && abs(targetIdx - currentChapterIndex) >= 1) {
                        returnBookmark = ReaderReturnBookmark(
                            chapterIndex = currentChapterIndex,
                            subPageIndex = subPageIndex,
                            label = "Ch ${currentChapterIndex + 1} • Pg ${subPageIndex + 1}"
                        )
                    }
                    if (isContinuousScroll) {
                        startAtLastSubPage = false
                        pendingReturnSubPage = targetSubPage
                        subPageIndex = targetSubPage
                        activeCharOffset = 0
                        repository.saveEbookCharOffset(ebook.id, 0)
                        onSelectChapter(targetIdx)
                        return
                    }
                    coroutineScope.launch {
                        if (isSimpleSlide) {
                            isCurlDragging = false
                            slideProgressAnim.snapTo(0f)
                            curlDirection = if (targetIdx >= currentChapterIndex) 1 else -1
                            slideProgressAnim.animateTo(1f, tween(durationMillis = 250, easing = FastOutSlowInEasing))
                            startAtLastSubPage = false
                            pendingReturnSubPage = targetSubPage
                            subPageIndex = targetSubPage
                            activeCharOffset = 0
                            repository.saveEbookCharOffset(ebook.id, 0)
                            onSelectChapter(targetIdx)
                            curlDirection = 0
                            slideProgressAnim.snapTo(0f)
                            return@launch
                        }
                        val anchorY = 0.62f
                        curlAnchorYNorm = anchorY
                        isCurlDragging = false
                        curlTipYAnim.snapTo(anchorY)
                        if (targetIdx >= currentChapterIndex) {
                            val endX = if (useDualSpread) 0f else -1.24f
                            curlTipXAnim.snapTo(0.985f)
                            curlDirection = 1
                            val yJob = launch {
                                curlTipYAnim.animateTo(0.46f, tween(180, easing = FastOutSlowInEasing))
                                curlTipYAnim.animateTo(anchorY, tween(200, easing = FastOutSlowInEasing))
                            }
                            curlTipXAnim.animateTo(endX, tween(durationMillis = 380, easing = FastOutSlowInEasing))
                            yJob.cancel()
                        } else {
                            val startX = if (useDualSpread) 0.01f else -1.16f
                            curlTipXAnim.snapTo(startX)
                            curlDirection = -1
                            val yJob = launch {
                                curlTipYAnim.animateTo(0.46f, tween(180, easing = FastOutSlowInEasing))
                                curlTipYAnim.animateTo(anchorY, tween(200, easing = FastOutSlowInEasing))
                            }
                            curlTipXAnim.animateTo(1f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
                            yJob.cancel()
                        }
                        startAtLastSubPage = false
                        pendingReturnSubPage = targetSubPage
                        subPageIndex = targetSubPage
                        activeCharOffset = 0
                        repository.saveEbookCharOffset(ebook.id, 0)
                        onSelectChapter(targetIdx)
                        curlDirection = 0
                        curlTipXAnim.snapTo(1f)
                    }
                }

                val currLeftText = subPages.getOrElse(subPageIndex) { "" }
                val currRightText = if (useDualSpread) subPages.getOrElse(subPageIndex + 1) { "" } else ""

                val pageSentences = remember(currLeftText, currRightText) {
                    extractSentencesFromPage(currLeftText, currRightText)
                }
                val activeTtsSentence = if (isTtsBarVisible && isTtsPlaying) {
                    pageSentences.getOrNull(ttsSentenceIndex)
                } else null

                LaunchedEffect(ttsAutoAdvancePageTrigger) {
                    if (ttsAutoAdvancePageTrigger > 0 && isTtsPlaying) {
                        if (ttsSentenceIndex + 1 < pageSentences.size) {
                            ttsSentenceIndex++
                        } else if (canGoNext) {
                            commitNextPage()
                        } else {
                            isTtsPlaying = false
                        }
                    }
                }

                LaunchedEffect(isTtsPlaying, ttsSentenceIndex, subPageIndex, currentChapterIndex, ttsSpeed, selectedVoiceName, isTtsReady) {
                    val eng = ttsEngine ?: return@LaunchedEffect
                    if (!isTtsReady) return@LaunchedEffect
                    if (isTtsPlaying && pageSentences.isNotEmpty()) {
                        val safeIdx = ttsSentenceIndex.coerceIn(0, pageSentences.lastIndex)
                        if (safeIdx != ttsSentenceIndex) ttsSentenceIndex = safeIdx
                        val sentenceToSpeak = pageSentences[safeIdx]
                        if (selectedVoiceName.isNotBlank()) {
                            availableTtsVoices.firstOrNull { it.name == selectedVoiceName }?.let { eng.voice = it }
                        }
                        eng.setSpeechRate(ttsSpeed.coerceIn(0.75f, 2.0f))
                        val params = Bundle().apply {
                            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "fablewood_tts_$safeIdx")
                        }
                        eng.speak(sentenceToSpeak, TextToSpeech.QUEUE_FLUSH, params, "fablewood_tts_$safeIdx")
                    } else if (!isTtsPlaying) {
                        eng.stop()
                    }
                }

                val nextChapSubPages = remember(
                    currentChapterIndex, resolvedChapters, singleColumnWidthPx, canvasHeightPx,
                    fontSizePx, fontFamilyKey, lineHeightMultiplier, marginScale, isJustified, paragraphSpacingDp
                ) {
                    if (currentChapterIndex + 1 < resolvedChapters.size) {
                        val nextChap = resolvedChapters[currentChapterIndex + 1]
                        paginateChapterByMeasuredLayout(
                            bodyText = nextChap.bodyText,
                            headingText = nextChap.title,
                            widthPx = singleColumnWidthPx,
                            heightPx = canvasHeightPx,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp
                        )
                    } else emptyList()
                }

                val prevChapSubPages = remember(
                    currentChapterIndex, resolvedChapters, singleColumnWidthPx, canvasHeightPx,
                    fontSizePx, fontFamilyKey, lineHeightMultiplier, marginScale, isJustified, paragraphSpacingDp
                ) {
                    if (currentChapterIndex > 0) {
                        val prevChap = resolvedChapters[currentChapterIndex - 1]
                        paginateChapterByMeasuredLayout(
                            bodyText = prevChap.bodyText,
                            headingText = prevChap.title,
                            widthPx = singleColumnWidthPx,
                            heightPx = canvasHeightPx,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp
                        )
                    } else emptyList()
                }

                val bgArgb = bgColor.toArgb()
                val textArgb = textColor.toArgb()
                val accentArgb = accentColor.toArgb()
                val linkArgb = linkColor.toArgb()

                val currentFooter = if (isVisualPageMode) {
                    "Page ${currentChapterIndex + 1} of ${resolvedChapters.size}"
                } else {
                    val pagesLeftInChap = (subPages.size - 1 - (subPageIndex + pageStep - 1)).coerceAtLeast(0)
                    if (pagesLeftInChap == 0) {
                        "Last page of chapter  •  Ch ${currentChapterIndex + 1}/${resolvedChapters.size}"
                    } else {
                        "$pagesLeftInChap pg left in chapter  •  Ch ${currentChapterIndex + 1}/${resolvedChapters.size}"
                    }
                }

                val currentRenderedPage = remember(
                    canvasWidthPx, canvasHeightPx, bgArgb, textArgb, accentArgb, linkArgb,
                    currentChapter?.title, subPageIndex, currLeftText, currRightText, useDualSpread,
                    fontSizePx, fontFamilyKey, lineHeightMultiplier, marginScale, isJustified, paragraphSpacingDp,
                    renderedPageBitmap, resolvedChapters, currentChapterIndex, isTocChapter,
                    currentChapterHighlights, isDarkReader, activeTtsSentence
                ) {
                    if (useDualSpread) {
                        renderDualSpreadBookPageToBitmap(
                            totalWidthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = currentChapter?.title ?: "",
                            showHeadingOnLeft = subPageIndex == 0,
                            leftBodyText = currLeftText,
                            rightBodyText = currRightText,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            allChapters = resolvedChapters,
                            currentChapterIndex = currentChapterIndex,
                            isTocChapter = isTocChapter,
                            chapterHighlights = currentChapterHighlights,
                            isDarkReader = isDarkReader,
                            activeTtsSentence = activeTtsSentence
                        )
                    } else {
                        renderBookPageToBitmap(
                            widthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = currentChapter?.title ?: "",
                            showHeading = subPageIndex == 0,
                            bodyText = currLeftText,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            visualBitmap = if (isVisualPageMode) renderedPageBitmap else null,
                            allChapters = resolvedChapters,
                            currentChapterIndex = currentChapterIndex,
                            isTocChapter = isTocChapter,
                            chapterHighlights = currentChapterHighlights,
                            isDarkReader = isDarkReader,
                            activeTtsSentence = activeTtsSentence
                        )
                    }
                }

                val nextRenderedPage = remember(
                    canvasWidthPx, canvasHeightPx, bgArgb, textArgb, accentArgb, linkArgb,
                    currentChapterIndex, subPageIndex, subPages, nextChapSubPages, useDualSpread,
                    fontSizePx, fontFamilyKey, lineHeightMultiplier, marginScale, isJustified, paragraphSpacingDp,
                    nextPageBitmap, resolvedChapters, isTocChapter, currentChapterHighlights, isDarkReader
                ) {
                    val isNextNewChapter = subPageIndex + pageStep >= subPages.size
                    val nextHeading = if (isNextNewChapter && currentChapterIndex + 1 < resolvedChapters.size) {
                        resolvedChapters[currentChapterIndex + 1].title
                    } else ""
                    val nextLeft = if (!isNextNewChapter) {
                        subPages.getOrElse(subPageIndex + pageStep) { "" }
                    } else {
                        nextChapSubPages.firstOrNull() ?: ""
                    }
                    val nextRight = if (useDualSpread) {
                        if (!isNextNewChapter) subPages.getOrElse(subPageIndex + pageStep + 1) { "" }
                        else nextChapSubPages.getOrElse(1) { "" }
                    } else ""

                    if (useDualSpread) {
                        renderDualSpreadBookPageToBitmap(
                            totalWidthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = nextHeading,
                            showHeadingOnLeft = isNextNewChapter,
                            leftBodyText = nextLeft,
                            rightBodyText = nextRight,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            allChapters = resolvedChapters,
                            currentChapterIndex = if (isNextNewChapter) currentChapterIndex + 1 else currentChapterIndex,
                            isTocChapter = isTocChapter && !isNextNewChapter,
                            chapterHighlights = if (isNextNewChapter) emptyList() else currentChapterHighlights,
                            isDarkReader = isDarkReader
                        )
                    } else {
                        renderBookPageToBitmap(
                            widthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = nextHeading,
                            showHeading = isNextNewChapter,
                            bodyText = nextLeft,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            visualBitmap = if (isVisualPageMode) (nextPageBitmap ?: renderedPageBitmap) else null,
                            allChapters = resolvedChapters,
                            currentChapterIndex = if (isNextNewChapter) currentChapterIndex + 1 else currentChapterIndex,
                            isTocChapter = isTocChapter && !isNextNewChapter,
                            chapterHighlights = if (isNextNewChapter) emptyList() else currentChapterHighlights,
                            isDarkReader = isDarkReader
                        )
                    }
                }

                val prevRenderedPage = remember(
                    canvasWidthPx, canvasHeightPx, bgArgb, textArgb, accentArgb, linkArgb,
                    currentChapterIndex, subPageIndex, subPages, prevChapSubPages, useDualSpread,
                    fontSizePx, fontFamilyKey, lineHeightMultiplier, marginScale, isJustified, paragraphSpacingDp,
                    prevPageBitmap, resolvedChapters, isTocChapter, currentChapterHighlights, isDarkReader
                ) {
                    val isPrevChap = subPageIndex == 0
                    val prevStartIdx = if (!isPrevChap) {
                        (subPageIndex - pageStep).coerceAtLeast(0)
                    } else {
                        val lastIdx = (prevChapSubPages.size - 1).coerceAtLeast(0)
                        if (useDualSpread) (lastIdx / 2) * 2 else lastIdx
                    }
                    val prevHeading = if (!isPrevChap) {
                        currentChapter?.title ?: ""
                    } else if (currentChapterIndex > 0) {
                        resolvedChapters[currentChapterIndex - 1].title
                    } else ""
                    val prevLeft = if (!isPrevChap) {
                        subPages.getOrElse(prevStartIdx) { "" }
                    } else {
                        prevChapSubPages.getOrElse(prevStartIdx) { "" }
                    }
                    val prevRight = if (useDualSpread) {
                        if (!isPrevChap) subPages.getOrElse(prevStartIdx + 1) { "" }
                        else prevChapSubPages.getOrElse(prevStartIdx + 1) { "" }
                    } else ""

                    if (useDualSpread) {
                        renderDualSpreadBookPageToBitmap(
                            totalWidthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = prevHeading,
                            showHeadingOnLeft = prevStartIdx == 0,
                            leftBodyText = prevLeft,
                            rightBodyText = prevRight,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            allChapters = resolvedChapters,
                            currentChapterIndex = if (isPrevChap) (currentChapterIndex - 1).coerceAtLeast(0) else currentChapterIndex,
                            isTocChapter = isTocChapter,
                            chapterHighlights = if (isPrevChap) emptyList() else currentChapterHighlights,
                            isDarkReader = isDarkReader
                        )
                    } else {
                        renderBookPageToBitmap(
                            widthPx = canvasWidthPx,
                            heightPx = canvasHeightPx,
                            bgColorArgb = bgArgb,
                            textColorArgb = textArgb,
                            accentColorArgb = accentArgb,
                            linkColorArgb = linkArgb,
                            headingText = prevHeading,
                            showHeading = prevStartIdx == 0,
                            bodyText = prevLeft,
                            fontSizePx = fontSizePx,
                            fontFamilyKey = fontFamilyKey,
                            lineHeightMultiplier = lineHeightMultiplier,
                            marginScale = marginScale,
                            isJustified = isJustified,
                            paragraphSpacingDp = paragraphSpacingDp,
                            visualBitmap = if (isVisualPageMode) (prevPageBitmap ?: renderedPageBitmap) else null,
                            allChapters = resolvedChapters,
                            currentChapterIndex = currentChapterIndex,
                            isTocChapter = isTocChapter,
                            chapterHighlights = if (isPrevChap) emptyList() else currentChapterHighlights,
                            isDarkReader = isDarkReader
                        )
                    }
                }

                if (isLoading || (isVisualPageMode && isRenderingVisualPage && renderedPageBitmap == null)) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accentColor)
                    }
                } else if (isContinuousScroll) {
                    val nextChapterTitle = resolvedChapters.getOrNull(currentChapterIndex + 1)?.title
                    ContinuousScrollChapterView(
                        chapterTitle = currentChapter?.title ?: "",
                        bodyText = currentChapter?.bodyText ?: "",
                        scrollState = chapterScrollState,
                        bgColor = bgColor,
                        textColor = textColor,
                        accentColor = accentColor,
                        linkColor = linkColor,
                        fontSizeSp = fontSizeSp,
                        fontFamilyKey = fontFamilyKey,
                        lineHeightMultiplier = lineHeightMultiplier,
                        marginScale = marginScale,
                        paragraphSpacingDp = paragraphSpacingDp,
                        isJustified = isJustified,
                        isDarkReader = isDarkReader,
                        chapterHighlights = currentChapterHighlights,
                        activeTtsSentence = activeTtsSentence,
                        hasPrevChapter = currentChapterIndex > 0,
                        hasNextChapter = currentChapterIndex + 1 < resolvedChapters.size,
                        nextChapterTitle = nextChapterTitle,
                        onToggleBars = {
                            if (selectedPassageText != null) {
                                selectedPassageText = null
                            } else {
                                scrollChromeBarsVisible = !scrollChromeBarsVisible
                            }
                        },
                        onSelectPassage = { passage -> selectedPassageText = passage },
                        onPrevChapter = { commitPrevPage() },
                        onNextChapter = { commitNextPage() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { canvasHeightPx.toDp() })
                    )
                } else {
                    val dualBitmaps = rememberDualSpreadCurlBitmaps(
                        useDualSpread = useDualSpread && !isSimpleSlide,
                        currentBitmap = currentRenderedPage.bitmap,
                        nextBitmap = nextRenderedPage.bitmap,
                        prevBitmap = prevRenderedPage.bitmap
                    )
                    val leftEdgeThresholdPx = with(density) { 42.dp.toPx() }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { canvasHeightPx.toDp() })
                            .pointerInput(
                                currentChapterIndex, subPageIndex, subPages.size,
                                resolvedChapters.size, currentRenderedPage.hotspots,
                                currentRenderedPage.paragraphs, edgeBrightnessEnabled, useDualSpread, isSimpleSlide
                            ) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (curlTipXAnim.isRunning || slideProgressAnim.isRunning || (curlDirection != 0 && !isCurlDragging)) {
                                        return@awaitEachGesture
                                    }
                                    val downTimeMs = System.currentTimeMillis()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val startX = down.position.x
                                    val startY = down.position.y
                                    val startXNorm = (startX / w).coerceIn(0f, 1f)
                                    val startYNorm = (startY / h).coerceIn(0.06f, 0.94f)

                                    var totalDragX = 0f
                                    var totalDragY = 0f
                                    var gestureMode = 0
                                    var emaDx = 0f
                                    var lastSmoothFingerX = 1f
                                    var hasSeededSmoothCurl = false
                                    var smoothedTipX = 0.996f
                                    var smoothedTipY = startYNorm

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        if (!change.pressed) break

                                        val delta = change.positionChange()
                                        val dx = delta.x
                                        val dy = delta.y
                                        if (abs(dx) > 0.05f) {
                                            emaDx = emaDx * 0.62f + dx * 0.38f
                                        }
                                        totalDragX += dx
                                        totalDragY += dy

                                        if (gestureMode == 0) {
                                            val rightEdgeInteractive = !isSimpleSlide && startX >= w * 0.74f && canGoNext && abs(totalDragY) > 14f && totalDragX <= 6f
                                            if (edgeBrightnessEnabled && startX <= leftEdgeThresholdPx && abs(totalDragY) > 12f && abs(totalDragY) > abs(totalDragX) * 1.25f) {
                                                gestureMode = 2
                                                isDraggingBrightness = true
                                            } else if (rightEdgeInteractive) {
                                                curlAnchorYNorm = startYNorm
                                                isCurlDragging = true
                                                curlDirection = 1
                                                gestureMode = 1
                                            } else if (abs(totalDragX) > 7f && abs(totalDragX) > abs(totalDragY) * 0.45f) {
                                                gestureMode = if (totalDragX < 0f && canGoNext) {
                                                    curlAnchorYNorm = startYNorm
                                                    isCurlDragging = true
                                                    curlDirection = 1
                                                    1
                                                } else if (totalDragX > 0f && canGoPrev) {
                                                    curlAnchorYNorm = startYNorm
                                                    isCurlDragging = true
                                                    curlDirection = -1
                                                    -1
                                                } else {
                                                    0
                                                }
                                            }
                                        }

                                        when (gestureMode) {
                                            2 -> {
                                                change.consume()
                                                val deltaBrightness = -dy / (h * 0.75f)
                                                readerBrightness = (readerBrightness + deltaBrightness).coerceIn(0.05f, 1.0f)
                                            }
                                            1 -> if (canGoNext) {
                                                change.consume()
                                                if (isSimpleSlide) {
                                                    val slideP = (-totalDragX / w).coerceIn(0f, 1f)
                                                    liveSlideProgress = slideP
                                                    lastSmoothFingerX = 1f - slideP
                                                } else {
                                                    val curXNorm = (change.position.x / w).coerceIn(-0.08f, 1.02f)
                                                    val dragDistNorm = (-totalDragX / w).coerceAtLeast(0f)
                                                    val grabMargin = (1f - startXNorm).coerceAtLeast(0f)
                                                    val blend = (dragDistNorm / 0.24f).coerceIn(0f, 1f)
                                                    var smoothFingerX = (curXNorm + grabMargin * (1f - blend)).coerceIn(0f, 0.996f)
                                                    // Keep a tactile corner lift while sliding vertically along the right edge
                                                    val verticalSlideNorm = (abs(totalDragY) / (h * 0.22f)).coerceIn(0f, 1f)
                                                    if (startX >= w * 0.70f && verticalSlideNorm > 0.05f) {
                                                        val minPeelCap = 1f - (0.055f * verticalSlideNorm)
                                                        smoothFingerX = smoothFingerX.coerceAtMost(minPeelCap)
                                                    }
                                                    lastSmoothFingerX = smoothFingerX
                                                    val targetTipX = if (useDualSpread) {
                                                        smoothFingerX.coerceIn(0.004f, 0.996f)
                                                    } else {
                                                        (-1.12f + 2.12f * smoothFingerX).coerceIn(-1.12f, 0.996f)
                                                    }
                                                    val targetTipY = (change.position.y / h).coerceIn(0.03f, 0.97f)
                                                    if (!hasSeededSmoothCurl) {
                                                        smoothedTipX = targetTipX
                                                        smoothedTipY = targetTipY
                                                        hasSeededSmoothCurl = true
                                                    } else {
                                                        smoothedTipX = smoothedTipX * 0.36f + targetTipX * 0.64f
                                                        smoothedTipY = smoothedTipY * 0.36f + targetTipY * 0.64f
                                                    }
                                                    liveTipXNorm = smoothedTipX
                                                    liveTipYNorm = smoothedTipY
                                                }
                                            }
                                            -1 -> if (canGoPrev) {
                                                change.consume()
                                                if (isSimpleSlide) {
                                                    val slideP = (totalDragX / w).coerceIn(0f, 1f)
                                                    liveSlideProgress = slideP
                                                    lastSmoothFingerX = slideP
                                                } else {
                                                    val curXNorm = (change.position.x / w).coerceIn(0f, 1.05f)
                                                    val dragDistNorm = (totalDragX / w).coerceAtLeast(0f)
                                                    val blend = (dragDistNorm / 0.24f).coerceIn(0f, 1f)
                                                    val smoothFingerX = (curXNorm - startXNorm * (1f - blend)).coerceIn(0.002f, 0.998f)
                                                    lastSmoothFingerX = smoothFingerX
                                                    val targetTipX = if (useDualSpread) {
                                                        smoothFingerX.coerceIn(0.004f, 0.996f)
                                                    } else {
                                                        (-1.12f + 2.12f * smoothFingerX).coerceIn(-1.12f, 0.996f)
                                                    }
                                                    val targetTipY = (change.position.y / h).coerceIn(0.03f, 0.97f)
                                                    if (!hasSeededSmoothCurl) {
                                                        smoothedTipX = targetTipX
                                                        smoothedTipY = targetTipY
                                                        hasSeededSmoothCurl = true
                                                    } else {
                                                        smoothedTipX = smoothedTipX * 0.36f + targetTipX * 0.64f
                                                        smoothedTipY = smoothedTipY * 0.36f + targetTipY * 0.64f
                                                    }
                                                    liveTipXNorm = smoothedTipX
                                                    liveTipYNorm = smoothedTipY
                                                }
                                            }
                                        }
                                    }

                                    val pressDurationMs = System.currentTimeMillis() - downTimeMs

                                    if (gestureMode == 2) {
                                        prefs.edit().putFloat("ebook_brightness_level", readerBrightness).apply()
                                        coroutineScope.launch {
                                            delay(650L)
                                            isDraggingBrightness = false
                                        }
                                    } else if (gestureMode == 0 && abs(totalDragX) < 16f && abs(totalDragY) < 18f) {
                                        val tappedHotspot = currentRenderedPage.hotspots.firstOrNull { spot ->
                                            spot.rect.contains(startX, startY)
                                        }
                                        val tappedPara = currentRenderedPage.paragraphs.firstOrNull { para ->
                                            para.rect.contains(startX, startY)
                                        }

                                        if (pressDurationMs >= 360L && tappedPara != null) {
                                            // Single-word long-press dictionary lookup + passage selection
                                            val fracX = ((startX - tappedPara.rect.left) / (tappedPara.rect.width().coerceAtLeast(1f))).coerceIn(0f, 1f)
                                            val words = tappedPara.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                                            if (words.isNotEmpty()) {
                                                val wordIdx = (fracX * words.size).toInt().coerceIn(0, words.lastIndex)
                                                lookupWordInDictionary(words[wordIdx])
                                            }
                                            selectedPassageText = tappedPara.text
                                        } else if (tappedHotspot != null) {
                                            if (tappedHotspot.footnoteBody != null) {
                                                activeFootnotePopup = Pair(
                                                    tappedHotspot.footnoteTitle ?: "Footnote",
                                                    tappedHotspot.footnoteBody
                                                )
                                            } else if (tappedHotspot.targetChapterIndex != null) {
                                                animateJumpToChapter(tappedHotspot.targetChapterIndex, 0, recordReturnPill = true)
                                            }
                                        } else if (selectedPassageText != null) {
                                            selectedPassageText = null
                                        } else if (startX > w * 0.70f && canGoNext) {
                                            animatePageTurnForward(tapYNorm = startYNorm)
                                        } else if (startX < w * 0.30f && canGoPrev) {
                                            animatePageTurnBackward(tapYNorm = startYNorm)
                                        } else if (tappedPara != null) {
                                            selectedPassageText = tappedPara.text
                                        }
                                    } else if (gestureMode == 1 || gestureMode == -1) {
                                        val activeMode = gestureMode
                                        val finalSmoothX = lastSmoothFingerX
                                        val finalVelocity = emaDx
                                        if (isSimpleSlide) {
                                            val releaseSlide = liveSlideProgress
                                            coroutineScope.launch {
                                                slideProgressAnim.snapTo(releaseSlide)
                                                isCurlDragging = false
                                                val shouldComplete = if (activeMode == 1) {
                                                    canGoNext && when {
                                                        finalVelocity < -6.5f -> true
                                                        finalVelocity > 6.5f -> false
                                                        else -> releaseSlide > 0.28f
                                                    }
                                                } else {
                                                    canGoPrev && when {
                                                        finalVelocity > 6.5f -> true
                                                        finalVelocity < -6.5f -> false
                                                        else -> releaseSlide > 0.28f
                                                    }
                                                }
                                                val targetSlide = if (shouldComplete) 1f else 0f
                                                val remaining = abs(targetSlide - releaseSlide).coerceIn(0f, 1f)
                                                val durationMs = (140 + (remaining * 160f)).toInt().coerceIn(130, 280)
                                                slideProgressAnim.animateTo(targetSlide, tween(durationMs, easing = FastOutSlowInEasing))
                                                if (shouldComplete) {
                                                    if (activeMode == 1) commitNextPage() else commitPrevPage()
                                                }
                                                curlDirection = 0
                                                slideProgressAnim.snapTo(0f)
                                            }
                                        } else {
                                            val releaseX = liveTipXNorm
                                            val releaseY = liveTipYNorm
                                            coroutineScope.launch {
                                                curlTipXAnim.snapTo(releaseX)
                                                curlTipYAnim.snapTo(releaseY)
                                                isCurlDragging = false
                                                if (activeMode == 1) {
                                                    val progressFrac = 1f - finalSmoothX
                                                    val shouldComplete = canGoNext && when {
                                                        finalVelocity < -6.5f -> true
                                                        finalVelocity > 6.5f -> false
                                                        else -> progressFrac > 0.30f
                                                    }
                                                    val targetX = if (shouldComplete) {
                                                        if (useDualSpread) 0f else -1.24f
                                                    } else {
                                                        1f
                                                    }
                                                    val targetY = if (shouldComplete) 0.50f else releaseY
                                                    val remaining = if (shouldComplete) (1f - progressFrac).coerceIn(0f, 1f) else progressFrac.coerceIn(0f, 1f)
                                                    val durationMs = (170 + (remaining * 230f)).toInt().coerceIn(160, 390)
                                                    val yJob = launch {
                                                        curlTipYAnim.animateTo(targetY, tween(durationMs, easing = FastOutSlowInEasing))
                                                    }
                                                    curlTipXAnim.animateTo(targetX, tween(durationMs, easing = FastOutSlowInEasing))
                                                    yJob.cancel()
                                                    if (shouldComplete) {
                                                        commitNextPage()
                                                    }
                                                } else {
                                                    val progressFrac = finalSmoothX
                                                    val shouldComplete = canGoPrev && when {
                                                        finalVelocity > 6.5f -> true
                                                        finalVelocity < -6.5f -> false
                                                        else -> progressFrac > 0.30f
                                                    }
                                                    val targetX = if (shouldComplete) {
                                                        1f
                                                    } else {
                                                        if (useDualSpread) 0f else -1.24f
                                                    }
                                                    val targetY = if (shouldComplete) releaseY else 0.50f
                                                    val remaining = if (shouldComplete) (1f - progressFrac).coerceIn(0f, 1f) else progressFrac.coerceIn(0f, 1f)
                                                    val durationMs = (170 + (remaining * 230f)).toInt().coerceIn(160, 390)
                                                    val yJob = launch {
                                                        curlTipYAnim.animateTo(targetY, tween(durationMs, easing = FastOutSlowInEasing))
                                                    }
                                                    curlTipXAnim.animateTo(targetX, tween(durationMs, easing = FastOutSlowInEasing))
                                                    yJob.cancel()
                                                    if (shouldComplete) {
                                                        commitPrevPage()
                                                    }
                                                }
                                                curlDirection = 0
                                                curlTipXAnim.snapTo(1f)
                                            }
                                        }
                                    }
                                }
                            }
                    ) {
                        val dir = curlDirection
                        val activeTipXNorm = if (isCurlDragging) liveTipXNorm else curlTipXAnim.value
                        val activeTipYNorm = if (isCurlDragging) liveTipYNorm else curlTipYAnim.value
                        val activeAnchorYNorm = curlAnchorYNorm
                        val activeSlideProgress = if (isCurlDragging) liveSlideProgress else slideProgressAnim.value

                        drawIntoCanvas { composeCanvas ->
                            val native = composeCanvas.nativeCanvas
                            val w = size.width
                            val h = size.height

                            when {
                                dir == 0 -> {
                                    native.drawBitmap(currentRenderedPage.bitmap, 0f, 0f, curlBuffers.bitmapPaint)
                                }
                                isSimpleSlide -> {
                                    val neighborBmp = if (dir == 1) nextRenderedPage.bitmap else prevRenderedPage.bitmap
                                    drawSimpleSlideTransition(
                                        nativeCanvas = native,
                                        currentBitmap = currentRenderedPage.bitmap,
                                        neighborBitmap = neighborBmp,
                                        width = w,
                                        height = h,
                                        direction = dir,
                                        progress = activeSlideProgress,
                                        isDarkReader = isDarkReader,
                                        paint = curlBuffers.bitmapPaint,
                                        shadowPaint = curlBuffers.shadePaint
                                    )
                                }
                                dir == 1 -> {
                                    if (useDualSpread && dualBitmaps != null) {
                                        drawDualSpreadBase(
                                            nativeCanvas = native,
                                            leftHalfBmp = dualBitmaps.currLeft,
                                            rightHalfBmp = dualBitmaps.nextRight,
                                            totalWidth = w,
                                            height = h,
                                            buffers = curlBuffers
                                        )
                                        drawAppleBooksPageCurl(
                                            nativeCanvas = native,
                                            frontLeafBitmap = dualBitmaps.currRight,
                                            backLeafBitmap = dualBitmaps.nextLeftFlipped,
                                            leafOffsetX = w * 0.5f,
                                            leafWidth = w * 0.5f,
                                            height = h,
                                            tipX = activeTipXNorm * w,
                                            tipY = activeTipYNorm * h,
                                            anchorY = activeAnchorYNorm * h,
                                            bgColorArgb = bgArgb,
                                            isDarkReader = isDarkReader,
                                            isDualSpread = true,
                                            buffers = curlBuffers
                                        )
                                    } else {
                                        native.drawBitmap(nextRenderedPage.bitmap, 0f, 0f, curlBuffers.bitmapPaint)
                                        drawAppleBooksPageCurl(
                                            nativeCanvas = native,
                                            frontLeafBitmap = currentRenderedPage.bitmap,
                                            backLeafBitmap = null,
                                            leafOffsetX = 0f,
                                            leafWidth = w,
                                            height = h,
                                            tipX = activeTipXNorm * w,
                                            tipY = activeTipYNorm * h,
                                            anchorY = activeAnchorYNorm * h,
                                            bgColorArgb = bgArgb,
                                            isDarkReader = isDarkReader,
                                            isDualSpread = false,
                                            buffers = curlBuffers
                                        )
                                    }
                                }
                                else -> {
                                    if (useDualSpread && dualBitmaps != null) {
                                        drawDualSpreadBase(
                                            nativeCanvas = native,
                                            leftHalfBmp = dualBitmaps.prevLeft,
                                            rightHalfBmp = dualBitmaps.currRight,
                                            totalWidth = w,
                                            height = h,
                                            buffers = curlBuffers
                                        )
                                        drawAppleBooksPageCurl(
                                            nativeCanvas = native,
                                            frontLeafBitmap = dualBitmaps.prevRight,
                                            backLeafBitmap = dualBitmaps.currLeftFlipped,
                                            leafOffsetX = w * 0.5f,
                                            leafWidth = w * 0.5f,
                                            height = h,
                                            tipX = activeTipXNorm * w,
                                            tipY = activeTipYNorm * h,
                                            anchorY = activeAnchorYNorm * h,
                                            bgColorArgb = bgArgb,
                                            isDarkReader = isDarkReader,
                                            isDualSpread = true,
                                            buffers = curlBuffers
                                        )
                                    } else {
                                        native.drawBitmap(currentRenderedPage.bitmap, 0f, 0f, curlBuffers.bitmapPaint)
                                        drawAppleBooksPageCurl(
                                            nativeCanvas = native,
                                            frontLeafBitmap = prevRenderedPage.bitmap,
                                            backLeafBitmap = null,
                                            leafOffsetX = 0f,
                                            leafWidth = w,
                                            height = h,
                                            tipX = activeTipXNorm * w,
                                            tipY = activeTipYNorm * h,
                                            anchorY = activeAnchorYNorm * h,
                                            bgColorArgb = bgArgb,
                                            isDarkReader = isDarkReader,
                                            isDualSpread = false,
                                            buffers = curlBuffers
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (readerBrightness < 0.25f) {
                    val dimAlpha = ((0.25f - readerBrightness) / 0.20f * 0.62f).coerceIn(0f, 0.65f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { canvasHeightPx.toDp() })
                            .background(Color.Black.copy(alpha = dimAlpha))
                    )
                }

                if (isDraggingBrightness) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 18.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(50),
                            tonalElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (readerBrightness < 0.3f) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                                    contentDescription = null,
                                    tint = Color(0xFFD4AF37),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Brightness ${(readerBrightness * 100).roundToInt()}%",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (isTtsBarVisible && selectedPassageText == null) {
                    val currentSpokenLine = pageSentences.getOrNull(ttsSentenceIndex) ?: "Ready to read aloud"
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 14.dp)
                            .padding(bottom = bottomBarHeightDp + 10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(22.dp),
                            tonalElevation = 10.dp,
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "READ ALOUD",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = currentSpokenLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            isTtsPlaying = false
                                            isTtsBarVisible = false
                                            ttsEngine?.stop()
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Close TTS", modifier = Modifier.size(16.dp))
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AssistChip(
                                            onClick = {
                                                val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
                                                val nextIdx = (speeds.indexOfFirst { abs(it - ttsSpeed) < 0.05f } + 1) % speeds.size
                                                ttsSpeed = speeds[nextIdx]
                                                prefs.edit().putFloat("ebook_tts_speed", ttsSpeed).apply()
                                            },
                                            label = {
                                                Text(
                                                    text = String.format(Locale.US, "%.2gx", ttsSpeed),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        )

                                        AssistChip(
                                            onClick = { showVoicePickerDialog = true },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Default.RecordVoiceOver,
                                                    contentDescription = "Choose Voice",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = "Voice",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                if (ttsSentenceIndex > 0) {
                                                    ttsSentenceIndex--
                                                } else if (canGoPrev) {
                                                    commitPrevPage()
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Sentence")
                                        }

                                        FilledIconButton(
                                            onClick = { isTtsPlaying = !isTtsPlaying },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isTtsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = "Play/Pause Read Aloud"
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                if (ttsSentenceIndex + 1 < pageSentences.size) {
                                                    ttsSentenceIndex++
                                                } else if (canGoNext) {
                                                    commitNextPage()
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.SkipNext, contentDescription = "Next Sentence")
                                        }
                                    }

                                    AssistChip(
                                        onClick = {
                                            ttsSleepMinutesRemaining = when (ttsSleepMinutesRemaining) {
                                                0 -> 15
                                                15 -> 30
                                                30 -> 45
                                                else -> 0
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Alarm,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = if (ttsSleepMinutesRemaining > 0) "${ttsSleepMinutesRemaining}m" else "Sleep",
                                                fontSize = 11.sp
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                val activePassage = selectedPassageText
                if (activePassage != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 14.dp)
                            .padding(bottom = bottomBarHeightDp + 10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(22.dp),
                            tonalElevation = 10.dp,
                            shadowElevation = 14.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (passageSentences.size > 1) {
                                            "Tap sentences below to select exact quote (${selectedSentenceIndices.size}/${passageSentences.size})"
                                        } else {
                                            "Selected Quote"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (passageSentences.size > 1) {
                                            TextButton(
                                                onClick = {
                                                    selectedSentenceIndices = if (selectedSentenceIndices.size == passageSentences.size) {
                                                        setOf(0)
                                                    } else {
                                                        passageSentences.indices.toSet()
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                modifier = Modifier.height(26.dp)
                                            ) {
                                                Text(
                                                    text = if (selectedSentenceIndices.size == passageSentences.size) "1st Only" else "Select All",
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { selectedPassageText = null },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                if (passageSentences.size > 1) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 150.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        passageSentences.forEachIndexed { idx, sentence ->
                                            val isSelectedSent = idx in selectedSentenceIndices
                                            Surface(
                                                color = if (isSelectedSent) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (isSelectedSent) MaterialTheme.colorScheme.primary else Color.Transparent,
                                                        shape = RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable {
                                                        val mutable = selectedSentenceIndices.toMutableSet()
                                                        if (mutable.contains(idx)) {
                                                            if (mutable.size > 1) mutable.remove(idx)
                                                        } else {
                                                            mutable.add(idx)
                                                        }
                                                        selectedSentenceIndices = mutable.sorted().toSet()
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSelectedSent) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                                        contentDescription = null,
                                                        tint = if (isSelectedSent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        text = sentence,
                                                        fontSize = 12.5.sp,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "“$effectiveSelectedQuoteText”",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        HIGHLIGHT_COLOR_PALETTE.forEach { (hex, label) ->
                                            val swatchColor = parseSafeHexColor(hex, Color(0xFFF5C542))
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .background(swatchColor)
                                                    .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                                    .clickable {
                                                        pendingHighlightColorHex = hex
                                                        saveHighlightForPassage(effectiveSelectedQuoteText, hex)
                                                        Toast.makeText(context, "Highlighted ($label)", Toast.LENGTH_SHORT).show()
                                                        selectedPassageText = null
                                                    }
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                noteDraftText = ""
                                                showAddNoteDialogForPassage = true
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.EditNote, contentDescription = "Add Note", modifier = Modifier.size(18.dp))
                                        }

                                        FilledTonalIconButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                clipboard?.setPrimaryClip(
                                                    ClipData.newPlainText("Book Quote", "“$effectiveSelectedQuoteText” — ${ebook.title}, ${ebook.author}")
                                                )
                                                Toast.makeText(context, "Quote copied to clipboard", Toast.LENGTH_SHORT).show()
                                                selectedPassageText = null
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                                        }

                                        Button(
                                            onClick = {
                                                val passageToShare = effectiveSelectedQuoteText
                                                selectedPassageText = null
                                                saveHighlightForPassage(passageToShare, pendingHighlightColorHex)
                                                activeQuoteStudioPassage = passageToShare
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("Share Quote", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val activeReturnBm = returnBookmark
                if (activeReturnBm != null && selectedPassageText == null && !isTtsBarVisible) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomBarHeightDp + 12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(50),
                            shadowElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable {
                                        val targetChap = activeReturnBm.chapterIndex
                                        val targetSub = activeReturnBm.subPageIndex
                                        returnBookmark = null
                                        animateJumpToChapter(targetChap, targetSub, recordReturnPill = false)
                                    }
                                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Undo,
                                    contentDescription = "Return",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Return to ${activeReturnBm.label}",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(6.dp))
                                IconButton(
                                    onClick = { returnBookmark = null },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                val bookReadingProgress = remember(resolvedChapters, currentChapterIndex, activeCharOffset) {
                    calculateBookReadingProgress(resolvedChapters, currentChapterIndex, activeCharOffset)
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showTopAndBottomBars,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(bottomBarHeightDp)
                            .background(bgColor),
                        verticalArrangement = Arrangement.Center
                    ) {
                        HorizontalDivider(color = accentColor.copy(alpha = 0.14f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { animatePageTurnBackward() },
                                enabled = canGoPrev,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = if (canGoPrev) accentColor else textColor.copy(alpha = 0.3f))
                                Text("Prev", color = if (canGoPrev) accentColor else textColor.copy(alpha = 0.3f))
                            }

                            val fallbackPct = if (resolvedChapters.isNotEmpty()) {
                                (((currentChapterIndex + 1).toFloat() / resolvedChapters.size) * 100).toInt().coerceIn(1, 100)
                            } else 0

                            val footerLabel = buildEbookFooterLabel(
                                footerMode = footerMode,
                                isVisualPageMode = isVisualPageMode,
                                pagesLeftLabel = currentFooter,
                                progress = bookReadingProgress,
                                charsPerMinute = readingPaceState.charsPerMinute,
                                fallbackChapterPercent = fallbackPct
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        if (isVisualPageMode) {
                                            showTocDialog = true
                                        } else {
                                            val nextMode = nextEbookFooterMode(footerMode)
                                            footerMode = nextMode
                                            prefs.edit().putString(PREF_EBOOK_FOOTER_MODE, nextMode).apply()
                                        }
                                    }
                                    .testTag("ebook_footer_mode_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = footerLabel,
                                    fontSize = 11.5.sp,
                                    color = textColor.copy(alpha = 0.80f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            TextButton(
                                onClick = { animatePageTurnForward() },
                                enabled = canGoNext,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Next", color = if (canGoNext) accentColor else textColor.copy(alpha = 0.3f))
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = if (canGoNext) accentColor else textColor.copy(alpha = 0.3f))
                            }
                        }
                    }
                }
            }
        }
    }

    // Item 4: Search in this book dialog
    if (showInBookSearchDialog) {
        val hits = remember(inBookSearchQuery, resolvedChapters) {
            val q = inBookSearchQuery.trim()
            if (q.length < 2) emptyList()
            else {
                val found = mutableListOf<Triple<Int, String, Int>>()
                resolvedChapters.forEach { chap ->
                    val idx = chap.bodyText.indexOf(q, ignoreCase = true)
                    if (idx >= 0) {
                        val start = (idx - 35).coerceAtLeast(0)
                        val end = (idx + q.length + 55).coerceAtMost(chap.bodyText.length)
                        val snippet = chap.bodyText.substring(start, end).replace('\n', ' ').trim()
                        found.add(Triple(chap.index, "${chap.title}: …$snippet…", idx))
                    }
                }
                found.take(25)
            }
        }
        AlertDialog(
            onDismissRequest = { showInBookSearchDialog = false },
            title = { Text("Search in This Book", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = inBookSearchQuery,
                        onValueChange = { inBookSearchQuery = it },
                        placeholder = { Text("Find word or phrase...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (inBookSearchQuery.trim().length >= 2 && hits.isEmpty()) {
                        Text("No matches in loaded chapters.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(
                            modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            hits.forEach { (chapIdx, snippet, charOffset) ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        showInBookSearchDialog = false
                                        activeCharOffset = charOffset
                                        repository.saveEbookProgress(ebook.id, chapIdx, resolvedChapters.size, charOffset)
                                        onSelectChapter(chapIdx)
                                    },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Text(
                                        text = snippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInBookSearchDialog = false }) { Text("Close") }
            }
        )
    }

    if (showVoicePickerDialog) {
        AlertDialog(
            onDismissRequest = { showVoicePickerDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Select Read-Aloud Voice", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                if (availableTtsVoices.isEmpty()) {
                    Text(
                        text = "Using system default voice. Install additional voices in Android Settings > Accessibility > Text-to-speech output.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTtsVoices.forEachIndexed { idx, voiceObj ->
                            val isSelectedVoice = voiceObj.name == selectedVoiceName ||
                                (selectedVoiceName.isBlank() && idx == 0)
                            val country = voiceObj.locale.displayCountry.ifBlank { voiceObj.locale.displayLanguage }
                            val qualityTag = if (voiceObj.isNetworkConnectionRequired) "HD Network" else "Local"
                            val friendlyLabel = "Narrator ${idx + 1} ($country • $qualityTag)"

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedVoiceName = voiceObj.name
                                        ttsEngine?.voice = voiceObj
                                        prefs.edit().putString("ebook_tts_voice_name", voiceObj.name).apply()
                                        showVoicePickerDialog = false
                                    }
                                    .padding(vertical = 8.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = isSelectedVoice, onClick = null)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(friendlyLabel, fontWeight = if (isSelectedVoice) FontWeight.Bold else FontWeight.Normal)
                                    Text(
                                        text = voiceObj.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVoicePickerDialog = false }) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showAddNoteDialogForPassage && selectedPassageText != null) {
        val passage = effectiveSelectedQuoteText
        AlertDialog(
            onDismissRequest = { showAddNoteDialogForPassage = false },
            title = { Text("Add Note to Highlight", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "“${passage.take(120)}${if (passage.length > 120) "…" else ""}”",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = noteDraftText,
                        onValueChange = { noteDraftText = it },
                        label = { Text("Your thoughts or note") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        saveHighlightForPassage(passage, pendingHighlightColorHex, noteDraftText)
                        showAddNoteDialogForPassage = false
                        selectedPassageText = null
                        Toast.makeText(context, "Highlight & note saved!", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Save Note")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddNoteDialogForPassage = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showQuotesHubSheet) {
        GlobalQuotesHubSheet(
            repository = repository,
            filterEbookId = ebook.id,
            onDismiss = { showQuotesHubSheet = false },
            onJumpToHighlight = { hl ->
                showQuotesHubSheet = false
                if (hl.ebookId == ebook.id && hl.chapterIndex in resolvedChapters.indices) {
                    subPageIndex = 0
                    activeCharOffset = 0
                    repository.saveEbookCharOffset(ebook.id, 0)
                    onSelectChapter(hl.chapterIndex)
                }
            },
            onOpenQuoteCardStudio = { hl ->
                showQuotesHubSheet = false
                activeQuoteStudioPassage = hl.text
            }
        )
    }

    if (activeQuoteStudioPassage != null) {
        ShareableQuoteCardStudioDialog(
            quoteText = activeQuoteStudioPassage!!,
            bookTitle = ebook.title,
            bookAuthor = ebook.author,
            onDismiss = { activeQuoteStudioPassage = null }
        )
    }

    if (activeFootnotePopup != null) {
        val (fnTitle, fnBody) = activeFootnotePopup!!
        AlertDialog(
            onDismissRequest = { activeFootnotePopup = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(fnTitle, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Text(
                    text = fnBody,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 22.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { activeFootnotePopup = null }) {
                    Text("Close")
                }
            }
        )
    }

    if (showTocDialog) {
        val listHeader = if (isVisualPageMode) "Pages (${resolvedChapters.size})" else "Chapters (${resolvedChapters.size})"
        AlertDialog(
            onDismissRequest = { showTocDialog = false },
            title = { Text(listHeader) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    resolvedChapters.forEachIndexed { idx, chap ->
                        val isCurr = idx == currentChapterIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (abs(idx - currentChapterIndex) >= 1) {
                                        returnBookmark = ReaderReturnBookmark(
                                            chapterIndex = currentChapterIndex,
                                            subPageIndex = subPageIndex,
                                            label = "Ch ${currentChapterIndex + 1} • Pg ${subPageIndex + 1}"
                                        )
                                    }
                                    subPageIndex = 0
                                    activeCharOffset = 0
                                    repository.saveEbookCharOffset(ebook.id, 0)
                                    onSelectChapter(idx)
                                    showTocDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isVisualPageMode) chap.title else "${idx + 1}. ${chap.title}",
                                fontWeight = if (isCurr) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurr) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTocDialog = false }) { Text("Close") }
            }
        )
    }

    if (showReaderSettings) {
        ModalBottomSheet(
            onDismissRequest = { showReaderSettings = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reading Appearance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { showReaderSettings = false }) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    text = "DESIGNER PRESETS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DESIGNER_READER_PRESETS.forEach { preset ->
                        val isSelected = activePresetId == preset.id
                        val cardBg = when (preset.themeKey) {
                            "SEPIA" -> Color(0xFFF4ECD8)
                            "LIGHT" -> Color(0xFFFAFAFA)
                            "OLED" -> Color(0xFF050505)
                            else -> Color(0xFF0C1A14)
                        }
                        val cardFg = when (preset.themeKey) {
                            "SEPIA" -> Color(0xFF3B2F2F)
                            "LIGHT" -> Color(0xFF1C2420)
                            else -> Color(0xFFE0E6E3)
                        }

                        Surface(
                            color = cardBg,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .width(142.dp)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    activePresetId = preset.id
                                    fontFamilyKey = preset.fontFamilyKey
                                    lineHeightMultiplier = preset.lineHeightMultiplier
                                    paragraphSpacingDp = preset.paragraphSpacingDp
                                    marginScale = preset.marginScale
                                    isJustified = preset.isJustified
                                    onUpdateFontSize(preset.fontSizeSp)
                                    onUpdateTheme(preset.themeKey)
                                    prefs.edit()
                                        .putString("ebook_preset_id", preset.id)
                                        .putString("ebook_font_family", preset.fontFamilyKey)
                                        .putFloat("ebook_line_height_mult", preset.lineHeightMultiplier)
                                        .putFloat("ebook_para_spacing_dp", preset.paragraphSpacingDp)
                                        .putFloat("ebook_margin_scale", preset.marginScale)
                                        .putBoolean("ebook_text_justified", preset.isJustified)
                                        .apply()
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Aa",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = if (preset.fontFamilyKey == "SANS") FontFamily.SansSerif else FontFamily.Serif,
                                    color = cardFg
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = preset.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = cardFg,
                                    maxLines = 1
                                )
                                Text(
                                    text = preset.subtitle,
                                    fontSize = 10.5.sp,
                                    color = cardFg.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "COLOR THEME",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val coreThemes = listOf(
                        Triple("LIGHT", "Day", Color(0xFFFAFAFA) to Color(0xFF1C2420)),
                        Triple("SEPIA", "Paper", Color(0xFFF4ECD8) to Color(0xFF3B2F2F)),
                        Triple("DUSK", "Dusk", Color(0xFF22272E) to Color(0xFFD5DCE4)),
                        Triple("FOREST", "Forest", Color(0xFF0C1A14) to Color(0xFFE8F0EC)),
                        Triple("OLED", "OLED", Color(0xFF000000) to Color(0xFFB5BDC4))
                    )
                    coreThemes.forEach { (key, label, colors) ->
                        val selected = readerTheme == key
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    activePresetId = "CUSTOM"
                                    onUpdateTheme(key)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(colors.first)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Aa", color = colors.second, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = { showCustomThemeBuilder = !showCustomThemeBuilder },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (readerTheme == "CUSTOM") "Custom Hex Theme Active" else "Custom Theme Builder")
                }

                if (showCustomThemeBuilder) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = customBgHex,
                                    onValueChange = { customBgHex = it },
                                    label = { Text("Paper Hex") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customTextHex,
                                    onValueChange = { customTextHex = it },
                                    label = { Text("Ink Hex") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    prefs.edit()
                                        .putString("ebook_custom_bg_hex", customBgHex)
                                        .putString("ebook_custom_text_hex", customTextHex)
                                        .apply()
                                    onUpdateTheme("CUSTOM")
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Apply Custom Palette")
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            activePresetId = "CUSTOM"
                            onUpdateFontSize((fontSizeSp - 1.5f).coerceAtLeast(13f))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("A-", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "${fontSizeSp.roundToInt()} pt",
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    FilledTonalButton(
                        onClick = {
                            activePresetId = "CUSTOM"
                            onUpdateFontSize((fontSizeSp + 1.5f).coerceAtMost(30f))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("A+", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "READING MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val readingModes = listOf(
                            Triple(READING_MODE_PAGE_CURL, "Page Curl", Icons.Default.AutoStories),
                            Triple(READING_MODE_SIMPLE_SLIDE, "Simple Slide", Icons.Default.Swipe),
                            Triple(READING_MODE_CONTINUOUS_SCROLL, "Continuous Scroll", Icons.Default.SwapVert)
                        )
                        readingModes.forEach { (modeKey, modeLabel, modeIcon) ->
                            val isSelected = readingMode == modeKey
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 60.dp)
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.28f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        readingMode = modeKey
                                        prefs.edit().putString(PREF_EBOOK_READING_MODE, modeKey).apply()
                                    }
                                    .testTag("reading_mode_${modeKey.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = modeIcon,
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = modeLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        lineHeight = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCustomizeLayoutDrawer = !showCustomizeLayoutDrawer },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text("Customize Typography & Layout", fontWeight = FontWeight.Bold)
                            }
                            Icon(
                                imageVector = if (showCustomizeLayoutDrawer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null
                            )
                        }

                        if (showCustomizeLayoutDrawer) {
                            Column(
                                modifier = Modifier.padding(top = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text("Typeface", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "SERIF" to "Classic Serif",
                                        "BOOK" to "Bookerly",
                                        "SANS" to "Clean Sans"
                                    ).forEach { (key, label) ->
                                        FilterChip(
                                            selected = fontFamilyKey == key,
                                            onClick = {
                                                fontFamilyKey = key
                                                activePresetId = "CUSTOM"
                                                prefs.edit().putString("ebook_font_family", key).apply()
                                            },
                                            label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("2-Column Foldable Spread", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Open-book 2-page spread when unfolded or in landscape",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = dualPageSpreadEnabled,
                                        onCheckedChange = { enabled ->
                                            dualPageSpreadEnabled = enabled
                                            prefs.edit().putBoolean("ebook_dual_page_spread", enabled).apply()
                                        }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Left-Edge Brightness Swipe", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Slide up/down on the far-left edge for brightness & extra-dim",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = edgeBrightnessEnabled,
                                        onCheckedChange = {
                                            edgeBrightnessEnabled = it
                                            prefs.edit().putBoolean("ebook_edge_brightness", it).apply()
                                        }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Justified Book Alignment", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Crisp right edges with automatic hyphenation",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = isJustified,
                                        onCheckedChange = {
                                            isJustified = it
                                            activePresetId = "CUSTOM"
                                            prefs.edit().putBoolean("ebook_text_justified", it).apply()
                                        }
                                    )
                                }

                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Line Spacing", fontWeight = FontWeight.SemiBold)
                                        Text(String.format(Locale.US, "%.2fx", lineHeightMultiplier), color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = lineHeightMultiplier,
                                        onValueChange = {
                                            lineHeightMultiplier = it
                                            activePresetId = "CUSTOM"
                                            prefs.edit().putFloat("ebook_line_height_mult", it).apply()
                                        },
                                        valueRange = 1.15f..1.90f
                                    )
                                }

                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Paragraph Spacing", fontWeight = FontWeight.SemiBold)
                                        Text("${paragraphSpacingDp.roundToInt()} pt", color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = paragraphSpacingDp,
                                        onValueChange = {
                                            paragraphSpacingDp = it
                                            activePresetId = "CUSTOM"
                                            prefs.edit().putFloat("ebook_para_spacing_dp", it).apply()
                                        },
                                        valueRange = 0f..24f
                                    )
                                }

                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Page Margins", fontWeight = FontWeight.SemiBold)
                                        Text("${(marginScale * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = marginScale,
                                        onValueChange = {
                                            marginScale = it
                                            activePresetId = "CUSTOM"
                                            prefs.edit().putFloat("ebook_margin_scale", it).apply()
                                        },
                                        valueRange = 0.65f..1.50f
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Respect Publisher Styles (CSS)", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Use book's native paragraph and spacing defaults",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = respectPublisherCss,
                                        onCheckedChange = {
                                            respectPublisherCss = it
                                            if (it) {
                                                lineHeightMultiplier = 1.38f
                                                paragraphSpacingDp = 10f
                                                marginScale = 1.0f
                                            }
                                            prefs.edit().putBoolean("ebook_respect_css", it).apply()
                                        }
                                    )
                                }

                                if (fmtUpper == "PDF") {
                                    HorizontalDivider()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Reflow PDF like ePub", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Extract text for custom fonts, or turn off for auto-cropped page view",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = !pdfOriginalPageMode,
                                            onCheckedChange = { reflowEnabled ->
                                                pdfOriginalPageMode = !reflowEnabled
                                                prefs.edit()
                                                    .putBoolean("pdf_original_page_mode", pdfOriginalPageMode)
                                                    .apply()
                                                onReloadEbook()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BookCardWrapper(
    book: Audiobook,
    isSelected: Boolean,
    liveProgress: Float?,
    liveSubtitle: String?,
    viewMode: String,
    viewModel: LibraryViewModel,
    onSelectBook: (Audiobook) -> Unit,
    onLongPressBook: (Audiobook) -> Unit
) {
    var cardArt by remember(book.id, viewModel.coverRevision) { mutableStateOf<ImageBitmap?>(null) }
    var savedProgress by remember(book.id, viewModel.progressRevision) { mutableFloatStateOf(0f) }
    var savedSubtitle by remember(book.id, viewModel.progressRevision) { mutableStateOf("") }

    LaunchedEffect(book.id, viewModel.coverRevision) {
        val bmp = viewModel.repository.getOrFetchCoverArt(book)
        cardArt = bmp?.asImageBitmap()
    }

    LaunchedEffect(book.id, viewModel.progressRevision) {
        val isCompleted = viewModel.repository.loadCompletedBookIds().contains(book.id)
        if (isCompleted) {
            savedProgress = 1f
            savedSubtitle = "Completed"
        } else {
            val savedPos = viewModel.repository.getBookPosition(book.id)
            val savedTrackIdx = viewModel.repository.getBookTrackIndex(book.id)
            val cachedDurations = viewModel.repository.getCachedTrackDurations(book.id)
            var totalDur = viewModel.repository.getCachedBookDuration(book.id)

            if (totalDur <= 0L && (savedPos > 0L || savedTrackIdx > 0)) {
                val computed = viewModel.repository.getOrComputeTrackDurations(book)
                totalDur = bookDurationMs(computed)
            }

            if (savedPos > 0L || savedTrackIdx > 0) {
                if (totalDur > 0L) {
                    val offsetMs = if (book.tracks.size > 1 && cachedDurations.isNotEmpty()) {
                        bookOffsetMs(cachedDurations, savedTrackIdx, savedPos)
                    } else {
                        savedPos
                    }
                    savedProgress = (offsetMs.toFloat() / totalDur).coerceIn(0.01f, 0.99f)
                    val remaining = (totalDur - offsetMs).coerceAtLeast(0L)
                    savedSubtitle = "${formatTime(remaining)} left"
                } else if (book.tracks.size > 1) {
                    savedProgress = (savedTrackIdx.toFloat() / book.tracks.size).coerceIn(0.01f, 0.99f)
                    savedSubtitle = "Part ${savedTrackIdx + 1} of ${book.tracks.size}"
                } else {
                    savedProgress = 0.05f
                    savedSubtitle = "In Progress"
                }
            } else {
                savedProgress = 0f
                savedSubtitle = if (book.tracks.size == 1 && book.tracks.first().isM4b) "M4B Audiobook" else "${book.tracks.size} tracks"
            }
        }
    }

    val customMeta = remember(book.id, viewModel.customMetaRevision) {
        viewModel.getCustomMeta(book.id)
    }
    val seriesName = remember(book.id, book.series, book.title, viewModel.customMetaRevision) {
        resolveEffectiveSeriesName(book.id, book.series, book.title, viewModel.customMetaMap)
    }
    val seriesOrderBadge = remember(book.id, book.title, viewModel.customMetaRevision) {
        formatSeriesOrderBadge(resolveEffectiveSeriesOrder(book.id, book.title, viewModel.customMetaMap))
    }
    val isCrossShelfSeries = remember(seriesName, viewModel.books, viewModel.ebooks, viewModel.customMetaRevision) {
        seriesName.isNotBlank() && viewModel.crossShelfSeriesKeys().contains(seriesName.lowercase(Locale.ROOT))
    }
    val formattedSeriesDisplay = remember(seriesName, seriesOrderBadge) {
        when {
            seriesName.isNotBlank() && seriesOrderBadge.isNotBlank() -> "$seriesName $seriesOrderBadge"
            seriesName.isNotBlank() -> seriesName
            seriesOrderBadge.isNotBlank() -> "Book $seriesOrderBadge"
            else -> ""
        }
    }
    val displayProgress = if (isSelected && liveProgress != null && liveProgress > 0f) liveProgress else savedProgress
    val displaySubtitle = when {
        viewModel.smartShelfFilter == "SERIES" && formattedSeriesDisplay.isNotBlank() -> "Series: $formattedSeriesDisplay"
        isSelected && !liveSubtitle.isNullOrEmpty() -> liveSubtitle
        else -> savedSubtitle
    }

    if (viewMode == "GRID") {
        GridBookCard(
            book = book,
            coverArt = cardArt,
            progress = displayProgress,
            subtitleText = displaySubtitle,
            effectiveSeriesDisplay = formattedSeriesDisplay,
            isCrossShelfSeries = isCrossShelfSeries,
            tags = customMeta.tags,
            isSelected = isSelected,
            onClick = { onSelectBook(book) },
            onLongClick = { onLongPressBook(book) }
        )
    } else {
        ListBookCard(
            book = book,
            coverArt = cardArt,
            progress = displayProgress,
            subtitleText = displaySubtitle,
            effectiveSeriesDisplay = formattedSeriesDisplay,
            isCrossShelfSeries = isCrossShelfSeries,
            tags = customMeta.tags,
            isSelected = isSelected,
            onClick = { onSelectBook(book) },
            onLongClick = { onLongPressBook(book) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GridBookCard(
    book: Audiobook,
    coverArt: ImageBitmap?,
    progress: Float,
    subtitleText: String,
    effectiveSeriesDisplay: String = book.series,
    isCrossShelfSeries: Boolean = false,
    tags: List<String> = emptyList(),
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        TactileBookCover(
            coverArt = coverArt,
            fallbackIcon = Icons.Default.Book,
            progress = progress,
            badgeIcon = Icons.Default.Headphones,
            cornerRadius = 12.dp,
            shadowElevation = if (isSelected) 10.dp else 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )

        Spacer(Modifier.height(8.dp))
        Text(book.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = if (effectiveSeriesDisplay.isNotBlank()) "$effectiveSeriesDisplay • ${book.author}" else book.author,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitleText.isNotEmpty()) {
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodySmall,
                color = if (progress == 1f || isSelected || subtitleText.startsWith("Series:")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isCrossShelfSeries) {
            Spacer(Modifier.height(3.dp))
            CrossShelfSeriesBadge()
        }
        BookTagPillsRow(tags = tags)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListBookCard(
    book: Audiobook,
    coverArt: ImageBitmap?,
    progress: Float,
    subtitleText: String,
    effectiveSeriesDisplay: String = book.series,
    isCrossShelfSeries: Boolean = false,
    tags: List<String> = emptyList(),
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TactileBookCover(
                coverArt = coverArt,
                fallbackIcon = Icons.Default.Book,
                progress = progress,
                cornerRadius = 10.dp,
                shadowElevation = 5.dp,
                modifier = Modifier.size(64.dp)
            )

            Spacer(Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(book.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = if (effectiveSeriesDisplay.isNotBlank()) "$effectiveSeriesDisplay • ${book.author}" else book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleText.isNotEmpty()) {
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (progress == 1f || isSelected || subtitleText.startsWith("Series:")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isCrossShelfSeries) {
                    Spacer(Modifier.height(3.dp))
                    CrossShelfSeriesBadge()
                }
                BookTagPillsRow(tags = tags)
            }

            Icon(
                imageVector = Icons.Default.Headphones,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun NowPlayingScreen(
    book: Audiobook,
    coverArt: ImageBitmap?,
    chapterTitle: String,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    bookPositionMs: Long,
    bookDurationMs: Long,
    skipIntervalSeconds: Int,
    silenceTrimEnabled: Boolean,
    sleepTimerActive: Boolean,
    sleepTimeRemaining: Long,
    sleepEndAtChapter: Boolean,
    isDarkTheme: Boolean,
    playerVolume: Float,
    playbackSpeed: Float,
    repeatPointAMs: Long? = null,
    repeatPointBMs: Long? = null,
    repeatABEnabled: Boolean = false,
    nextInSeriesBook: Audiobook? = null,
    isEmbeddedPane: Boolean = false,
    onOpenDrawer: () -> Unit,
    onBackToBookshelf: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekLive: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit,
    onSkipPrevChapter: () -> Unit,
    onSkipNextChapter: () -> Unit,
    onQuickRewind: () -> Unit,
    onQuickForward: () -> Unit,
    onSetRepeatA: () -> Unit = {},
    onSetRepeatB: () -> Unit = {},
    onClearRepeatAB: () -> Unit = {},
    onPlayNextInSeries: (Audiobook) -> Unit = {},
    onToggleSilenceTrim: () -> Unit,
    onOpenSleepMenu: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenAudioFX: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSpeed: () -> Unit,
    onEnterCarMode: () -> Unit,
    onOpenRecapGlossary: () -> Unit = {},
    onVolumeChange: (Float) -> Unit,
    chapterStartMs: Long = 0L,
    chapterDurationMs: Long = 0L
) {
    val totalDur = if (bookDurationMs > 0L) bookDurationMs else duration
    val totalRead = if (bookDurationMs > 0L) bookPositionMs else currentPosition
    val percentRead = if (totalDur > 0L) ((totalRead.toDouble() / totalDur.toDouble()) * 100).toInt().coerceIn(0, 100) else 0

    val useChapterScrubber = chapterDurationMs > 0L
    val sliderPositionMs = if (useChapterScrubber) {
        (currentPosition - chapterStartMs).coerceIn(0L, chapterDurationMs)
    } else {
        currentPosition.coerceAtLeast(0L)
    }
    val sliderDurationMs = if (useChapterScrubber) {
        chapterDurationMs.coerceAtLeast(1L)
    } else {
        duration.coerceAtLeast(1L)
    }

    val chapterRemainingClockMs = speedAdjustedMs((sliderDurationMs - sliderPositionMs).coerceAtLeast(0L), playbackSpeed)
    val bookRemainingClockMs = speedAdjustedMs((totalDur - totalRead).coerceAtLeast(0L), playbackSpeed)

    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragSliderValue by remember { mutableFloatStateOf(0f) }
    val activeSliderValue = if (isDraggingSlider) dragSliderValue else sliderPositionMs.toFloat()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .let { if (!isEmbeddedPane) it.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)) else it }
            .padding(16.dp)
    ) {
        val useBookSpread = !isEmbeddedPane && maxWidth >= 600.dp

        @Composable
        fun ControlsCard() {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = chapterTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onOpenChapters() }
                    )

                    Spacer(Modifier.height(6.dp))

                    Slider(
                        value = activeSliderValue.coerceIn(0f, sliderDurationMs.toFloat()),
                        onValueChange = { newSliderVal ->
                            isDraggingSlider = true
                            dragSliderValue = newSliderVal
                            val targetMs = if (useChapterScrubber) {
                                chapterStartMs + newSliderVal.toLong()
                            } else {
                                newSliderVal.toLong()
                            }
                            onSeekLive(targetMs)
                        },
                        onValueChangeFinished = {
                            val finalMs = if (useChapterScrubber) {
                                chapterStartMs + dragSliderValue.toLong()
                            } else {
                                dragSliderValue.toLong()
                            }
                            isDraggingSlider = false
                            onSeekFinished(finalMs)
                        },
                        valueRange = 0f..sliderDurationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Item 1: Speed-adjusted chapter & book remaining clock time
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(activeSliderValue.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "Ch -${formatTime(chapterRemainingClockMs)} • Book -${formatTime(bookRemainingClockMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onSkipPrevChapter) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Prev Chapter", modifier = Modifier.size(32.dp))
                        }

                        IconButton(onClick = onQuickRewind, modifier = Modifier.size(48.dp)) {
                            SymmetricalSkipIcon(
                                seconds = skipIntervalSeconds,
                                isForward = false,
                                tint = MaterialTheme.colorScheme.onSurface,
                                iconSize = 38.dp,
                                fontSize = 10.sp
                            )
                        }

                        IconButton(onClick = onPlayPause, modifier = Modifier.size(64.dp)) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(54.dp)
                            )
                        }

                        IconButton(onClick = onQuickForward, modifier = Modifier.size(48.dp)) {
                            SymmetricalSkipIcon(
                                seconds = skipIntervalSeconds,
                                isForward = true,
                                tint = MaterialTheme.colorScheme.onSurface,
                                iconSize = 38.dp,
                                fontSize = 10.sp
                            )
                        }

                        IconButton(onClick = onSkipNextChapter) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next Chapter", modifier = Modifier.size(32.dp))
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Item 2: Single-row session-only A-B Repeat controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = repeatPointAMs != null,
                            onClick = onSetRepeatA,
                            label = {
                                Text(
                                    text = if (repeatPointAMs != null) "A: ${formatTime(repeatPointAMs)}" else "Set A",
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = repeatABEnabled,
                            onClick = onSetRepeatB,
                            label = {
                                Text(
                                    text = if (repeatPointBMs != null) "B: ${formatTime(repeatPointBMs)}" else "Set B",
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (repeatPointAMs != null || repeatPointBMs != null || repeatABEnabled) {
                            IconButton(onClick = onClearRepeatAB, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear A-B Loop", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    // Item 6: Next in series button when another book in the series exists
                    if (nextInSeriesBook != null) {
                        Spacer(Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = { onPlayNextInSeries(nextInSeriesBook) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Next in series: ${nextInSeriesBook.title}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.5.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onOpenSpeed) {
                            Text(
                                text = String.format(Locale.US, "%.1fx", playbackSpeed),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        IconButton(
                            onClick = onToggleSilenceTrim,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (silenceTrimEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCut,
                                contentDescription = "Trim Silence",
                                tint = if (silenceTrimEnabled) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = onOpenSleepMenu) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = "Sleep Timer",
                                    tint = if (sleepTimerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (sleepTimerActive) {
                                    Badge(modifier = Modifier.offset(x = 10.dp, y = (-10).dp)) {
                                        Text(if (sleepEndAtChapter) "End" else "${TimeUnit.MILLISECONDS.toMinutes(sleepTimeRemaining) + 1}m")
                                    }
                                }
                            }
                        }

                        IconButton(onClick = onToggleTheme) {
                            ContrastThemeIcon(tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                        }

                        IconButton(onClick = onOpenAudioFX) {
                            Icon(Icons.Default.GraphicEq, contentDescription = stringResource(R.string.audio_fx), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (useBookSpread) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(end = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(Icons.Default.Menu, contentDescription = "Open Drawer Menu")
                        }
                        IconButton(onClick = onBackToBookshelf) {
                            Icon(Icons.Default.CloseFullscreen, contentDescription = "Split View", tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    TactileBookCover(
                        coverArt = coverArt,
                        fallbackIcon = Icons.Default.Headphones,
                        progress = percentRead / 100f,
                        cornerRadius = 22.dp,
                        shadowElevation = 16.dp,
                        modifier = Modifier.size(280.dp)
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                        Text(
                            text = if (book.series.isNotEmpty()) "${book.series} • ${book.author}" else book.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Total: ${formatTime(totalDur)} • Read: $percentRead%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }

                FoldableSpineDivider()

                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        OutlinedButton(onClick = onEnterCarMode) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Car")
                        }
                        OutlinedButton(onClick = onOpenChapters) {
                            Icon(Icons.Default.FormatListNumbered, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Chapters")
                        }
                        OutlinedButton(onClick = onOpenBookmarks) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pins")
                        }
                        OutlinedButton(
                            onClick = onOpenRecapGlossary,
                            modifier = Modifier.testTag("audio_recap_glossary_button")
                        ) {
                            Icon(Icons.Default.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Recap")
                        }
                    }

                    ControlsCard()
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isEmbeddedPane) {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(Icons.Default.Menu, contentDescription = "Open Drawer Menu")
                        }
                    } else {
                        Spacer(Modifier.width(12.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onEnterCarMode) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = "Car Mode", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = onOpenChapters) {
                            Icon(Icons.Default.FormatListNumbered, contentDescription = "Chapters", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = onOpenBookmarks) {
                            Icon(Icons.Default.Bookmark, contentDescription = "Bookmarks", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(
                            onClick = onOpenRecapGlossary,
                            modifier = Modifier.testTag("audio_recap_glossary_button")
                        ) {
                            Icon(Icons.Default.AutoStories, contentDescription = "Recap & Glossary", tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    IconButton(onClick = onBackToBookshelf) {
                        Icon(
                            imageVector = if (isEmbeddedPane) Icons.Default.OpenInFull else Icons.Default.Book,
                            contentDescription = "Toggle Player View",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (book.series.isNotEmpty()) "${book.series} • ${book.author}" else book.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TactileBookCover(
                    coverArt = coverArt,
                    fallbackIcon = Icons.Default.Headphones,
                    progress = percentRead / 100f,
                    cornerRadius = 22.dp,
                    shadowElevation = 16.dp,
                    modifier = Modifier.size(if (isEmbeddedPane) 250.dp else 300.dp)
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Total Book: ${formatTime(totalDur)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Read: ${formatTime(totalRead)} ( $percentRead% )", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                ControlsCard()
            }
        }
    }
}
// END OF FILE