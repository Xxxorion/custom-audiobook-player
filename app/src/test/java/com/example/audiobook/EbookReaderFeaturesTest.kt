package com.example.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EbookReaderFeaturesTest {

    @Test
    fun readingPace_ignoresIdlePausesOverTwoMinutes() {
        val initial = ReadingPaceState(charsPerMinute = DEFAULT_READING_CHARS_PER_MIN, sampleCount = 2)
        val afterIdle = recordReadingPaceSample(
            current = initial,
            charsRead = 1500,
            elapsedMs = MAX_ACTIVE_READING_INTERVAL_MS + 1L
        )
        assertEquals(initial, afterIdle)
    }

    @Test
    fun readingPace_ignoresTooFastAndTinySamples() {
        val initial = ReadingPaceState(charsPerMinute = 1100f, sampleCount = 3)
        val tooFast = recordReadingPaceSample(initial, charsRead = 800, elapsedMs = 500L)
        val tooFewChars = recordReadingPaceSample(initial, charsRead = 20, elapsedMs = 20_000L)
        assertEquals(initial, tooFast)
        assertEquals(initial, tooFewChars)
    }

    @Test
    fun readingPace_updatesRollingAverageOnActiveReading() {
        val initial = ReadingPaceState(charsPerMinute = DEFAULT_READING_CHARS_PER_MIN, sampleCount = 0)
        // 1800 chars in 60s = 1800 chars/min; with alpha=0.25 -> 1200*0.75 + 1800*0.25 = 1350f
        val updated = recordReadingPaceSample(initial, charsRead = 1800, elapsedMs = 60_000L)
        assertEquals(1, updated.sampleCount)
        assertEquals(1350f, updated.charsPerMinute, 0.01f)
    }

    @Test
    fun readingPace_clampsOutlierSpeeds() {
        val initial = ReadingPaceState(charsPerMinute = DEFAULT_READING_CHARS_PER_MIN, sampleCount = 0)
        // 50,000 chars in 2s would be 1.5M cpm; clamped to MAX_READING_CHARS_PER_MIN (4500f)
        val fastUpdated = recordReadingPaceSample(initial, charsRead = 50_000, elapsedMs = 2_000L)
        assertTrue(fastUpdated.charsPerMinute <= MAX_READING_CHARS_PER_MIN)
        assertEquals(1200f * 0.75f + MAX_READING_CHARS_PER_MIN * 0.25f, fastUpdated.charsPerMinute, 0.1f)
    }

    @Test
    fun bookReadingProgress_calculatesRemainingCharsAndPercent() {
        val chapters = listOf(
            EbookChapter(0, "Chapter 1", "a".repeat(10_000)),
            EbookChapter(1, "Chapter 2", "b".repeat(20_000)),
            EbookChapter(2, "Chapter 3", "c".repeat(20_000))
        )
        // At chapter 1, offset 11,000 -> total read = 21,000 / 50,000 = 42%
        val progress = calculateBookReadingProgress(
            chapters = chapters,
            currentChapterIndex = 1,
            currentCharOffset = 11_000
        )
        assertEquals(9_000, progress.chapterRemainingChars)
        assertEquals(29_000, progress.bookRemainingChars)
        assertEquals(50_000, progress.totalBookChars)
        assertEquals(42, progress.bookPercent)
    }

    @Test
    fun formatRemainingReadingTime_formatsMinutesAndHoursCleanly() {
        assertEquals("< 1m", formatRemainingReadingTime(0, 1200f))
        assertEquals("< 1m", formatRemainingReadingTime(600, 1200f))
        assertEquals("12m", formatRemainingReadingTime(14_400, 1200f))
        assertEquals("2h", formatRemainingReadingTime(144_000, 1200f))
        assertEquals("4h 15m", formatRemainingReadingTime(306_000, 1200f))
    }

    @Test
    fun footerMode_cyclesAndFormatsLabels() {
        assertEquals(FOOTER_MODE_BOOK_TIME, nextEbookFooterMode(FOOTER_MODE_CHAPTER_TIME))
        assertEquals(FOOTER_MODE_CHAPTER_PAGES, nextEbookFooterMode(FOOTER_MODE_BOOK_TIME))
        assertEquals(FOOTER_MODE_CHAPTER_TIME, nextEbookFooterMode(FOOTER_MODE_CHAPTER_PAGES))

        val progress = BookReadingProgress(
            chapterRemainingChars = 14_400, // 12m at 1200 cpm
            bookRemainingChars = 306_000,   // 4h 15m at 1200 cpm
            totalBookChars = 527_586,
            bookPercent = 42
        )

        val chapterLabel = buildEbookFooterLabel(
            footerMode = FOOTER_MODE_CHAPTER_TIME,
            isVisualPageMode = false,
            pagesLeftLabel = "6 pages left in chapter",
            progress = progress,
            charsPerMinute = 1200f,
            fallbackChapterPercent = 50
        )
        assertEquals("12m left in chapter • 42%", chapterLabel)

        val bookLabel = buildEbookFooterLabel(
            footerMode = FOOTER_MODE_BOOK_TIME,
            isVisualPageMode = false,
            pagesLeftLabel = "6 pages left in chapter",
            progress = progress,
            charsPerMinute = 1200f,
            fallbackChapterPercent = 50
        )
        assertEquals("4h 15m left in book • 42%", bookLabel)

        val pagesLabel = buildEbookFooterLabel(
            footerMode = FOOTER_MODE_CHAPTER_PAGES,
            isVisualPageMode = false,
            pagesLeftLabel = "6 pages left in chapter",
            progress = progress,
            charsPerMinute = 1200f,
            fallbackChapterPercent = 50
        )
        assertEquals("6 pages left in chapter (42%)", pagesLabel)

        val visualLabel = buildEbookFooterLabel(
            footerMode = FOOTER_MODE_CHAPTER_TIME,
            isVisualPageMode = true,
            pagesLeftLabel = "Page 5 of 20",
            progress = progress,
            charsPerMinute = 1200f,
            fallbackChapterPercent = 25
        )
        assertEquals("Page 5 of 20 (25%)", visualLabel)
    }

    @Test
    fun volumeKeyInterception_respectsSettingReaderAndAudioPlaybackGuards() {
        // Intercepts only when setting is ON, reader is active, and neither audiobook nor TTS is playing
        assertTrue(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = true,
                isEbookReaderActive = true,
                isAudiobookPlaying = false,
                isEbookTtsPlaying = false
            )
        )
        // Disabled in settings -> do not intercept
        assertFalse(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = false,
                isEbookReaderActive = true,
                isAudiobookPlaying = false,
                isEbookTtsPlaying = false
            )
        )
        // Not on eBook reader screen -> do not intercept
        assertFalse(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = true,
                isEbookReaderActive = false,
                isAudiobookPlaying = false,
                isEbookTtsPlaying = false
            )
        )
        // Audiobook currently playing -> let volume keys control media volume
        assertFalse(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = true,
                isEbookReaderActive = true,
                isAudiobookPlaying = true,
                isEbookTtsPlaying = false
            )
        )
        // eBook TTS Read-Aloud currently playing -> let volume keys control media volume
        assertFalse(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = true,
                isEbookReaderActive = true,
                isAudiobookPlaying = false,
                isEbookTtsPlaying = true
            )
        )
        // Modal dialog or bottom sheet blocking reader -> do not intercept volume keys
        assertFalse(
            shouldInterceptVolumeKeyForEbook(
                settingEnabled = true,
                isEbookReaderActive = true,
                isAudiobookPlaying = false,
                isEbookTtsPlaying = false,
                isModalBlocking = true
            )
        )
    }
}
