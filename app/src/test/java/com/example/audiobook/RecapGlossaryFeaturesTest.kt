package com.example.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapGlossaryFeaturesTest {

    private fun audioBook(id: String, title: String, author: String = "Author", series: String = ""): Audiobook {
        return Audiobook(id = id, title = title, author = author, series = series, tracks = emptyList())
    }

    @Test
    fun ebookSpoilerProtection_neverIncludesChaptersOrHighlightsPastCurrentChapter() {
        val chapters = listOf(
            EbookChapter(0, "Chapter 1", "Across the ridge, Kaladin watched Syl drift above the Shattered Plains. Later, Kaladin spoke to Syl again."),
            EbookChapter(1, "Chapter 2", "In the camp, Dalinar Kholin met Kaladin near the Shattered Plains."),
            EbookChapter(2, "Chapter 3", "SPOILER_SECRET_VILLAIN Taravangian betrayed everyone in Urithiru! Taravangian laughed.")
        )

        // User is on Chapter 2 (index 1) — Chapter 3 (index 2) must NEVER leak
        val allowed = filterEbookChaptersUpTo(chapters, currentChapterIndex = 1)
        assertEquals(2, allowed.size)
        assertEquals(listOf(0, 1), allowed.map { it.index })

        val glossary = extractOfflineGlossaryFromChapters(chapters, maxChapterIndex = 1)
        val terms = glossary.map { it.term }
        assertTrue("Expected Kaladin in glossary, got $terms", terms.any { it.equals("Kaladin", ignoreCase = true) })
        assertTrue("Expected Shattered Plains in glossary, got $terms", terms.any { it.contains("Shattered Plains", ignoreCase = true) })
        assertFalse("Future spoiler character leaked into glossary!", terms.any { it.contains("Taravangian", ignoreCase = true) })
        assertFalse("Future spoiler place leaked into glossary!", terms.any { it.contains("Urithiru", ignoreCase = true) })

        val kaladin = glossary.first { it.term.equals("Kaladin", ignoreCase = true) }
        assertEquals(3, kaladin.mentionCount)
        assertEquals(0, kaladin.firstSeenChapterIndex)
        assertEquals("Chapter 1", kaladin.firstSeenLabel)
        assertTrue(kaladin.contextLines.size in 1..2)
        assertTrue(kaladin.contextLines.none { it.contains("Taravangian") })

        // Highlights past chapter 1 must be excluded
        val highlights = listOf(
            EbookHighlight(ebookId = "eb1", bookTitle = "Book", bookAuthor = "Auth", chapterIndex = 0, chapterTitle = "Ch 1", text = "Early note"),
            EbookHighlight(ebookId = "eb1", bookTitle = "Book", bookAuthor = "Auth", chapterIndex = 1, chapterTitle = "Ch 2", text = "Current note"),
            EbookHighlight(ebookId = "eb1", bookTitle = "Book", bookAuthor = "Auth", chapterIndex = 2, chapterTitle = "Ch 3", text = "Future spoiler highlight")
        )
        val allowedHl = filterHighlightsUpToChapter(highlights, "eb1", currentChapterIndex = 1)
        assertEquals(2, allowedHl.size)
        assertTrue(allowedHl.none { it.text.contains("Future spoiler") })
    }

    @Test
    fun offlineGlossary_ignoresSentenceStartingCommonWordsAndFillers() {
        val chapters = listOf(
            EbookChapter(
                0,
                "Chapter 1",
                "However, the wind blew fiercely. However, they kept walking. Suddenly, a horn sounded. Suddenly, everyone froze. Meanwhile, Vin stepped quietly beside Kelsier in Luthadel. Later, Kelsier warned Vin about Luthadel."
            )
        )
        val glossary = extractOfflineGlossaryFromChapters(chapters, maxChapterIndex = 0)
        val lowerTerms = glossary.map { it.term.lowercase() }
        assertFalse(lowerTerms.contains("however"))
        assertFalse(lowerTerms.contains("suddenly"))
        assertFalse(lowerTerms.contains("meanwhile"))
        assertTrue(lowerTerms.contains("kelsier"))
        assertTrue(lowerTerms.contains("luthadel"))
        assertTrue(lowerTerms.contains("vin"))
    }

    @Test
    fun audiobookSpoilerProtection_filtersBookmarksChaptersAndGlossaryUpToCurrentPosition() {
        val chapters = listOf(
            Chapter("Prologue: Szeth", startMs = 0L, trackIndex = 0),
            Chapter("Chapter 1: Stormblessed", startMs = 60_000L, trackIndex = 0),
            Chapter("Chapter 2: Honor Is Dead", startMs = 120_000L, trackIndex = 0),
            Chapter("Chapter 3: Future Twist", startMs = 10_000L, trackIndex = 1)
        )
        val bookmarks = listOf(
            Bookmark(trackIndex = 0, positionMs = 30_000L, chapterTitle = "Prologue: Szeth", note = "Szeth wears white in Kholinar."),
            Bookmark(trackIndex = 0, positionMs = 70_000L, chapterTitle = "Chapter 1: Stormblessed", note = "Kaladin leads Bridge Four in Kholinar."),
            Bookmark(trackIndex = 0, positionMs = 150_000L, chapterTitle = "Chapter 2", note = "Future spoiler about Sadeas!"),
            Bookmark(trackIndex = 1, positionMs = 5_000L, chapterTitle = "Chapter 3", note = "Track 1 future spoiler about Amaram!")
        )

        val heard = filterAudioChaptersUpToPosition(chapters, currentTrackIndex = 0, currentPositionMs = 90_000L)
        assertEquals(2, heard.size)
        assertTrue(heard.none { it.title.contains("Future") || it.title.contains("Honor Is Dead") })

        val allowedBms = filterBookmarksUpToPosition(bookmarks, currentTrackIndex = 0, currentPositionMs = 90_000L)
        assertEquals(2, allowedBms.size)
        assertTrue(allowedBms.none { it.note.contains("Sadeas") || it.note.contains("Amaram") })

        val audioGlossary = extractOfflineGlossaryFromAudioSources(heard, allowedBms)
        val terms = audioGlossary.map { it.term }
        assertTrue(terms.any { it.equals("Szeth", ignoreCase = true) })
        assertTrue(terms.any { it.equals("Kholinar", ignoreCase = true) })
        assertFalse(terms.any { it.equals("Sadeas", ignoreCase = true) })
        assertFalse(terms.any { it.equals("Amaram", ignoreCase = true) })
    }

    @Test
    fun unifiedSeriesSpoilerProtection_returnsOnlyStrictlyEarlierBooks() {
        val b1 = audioBook("a1", "The Way of Kings", series = "Stormlight Archive")
        val b2 = audioBook("a2", "Words of Radiance", series = "Stormlight Archive")
        val novella = audioBook("a25", "Edgedancer")
        val b3 = audioBook("a3", "Oathbringer", series = "Stormlight Archive")

        val meta = mapOf(
            "a1" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 1.0),
            "a2" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 2.0),
            "a25" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 2.5),
            "a3" to CustomBookMeta(aiSeries = "Stormlight Archive", aiSeriesOrder = 3.0)
        )

        // When reading Book 2.5 (Edgedancer), ONLY Book 1 and Book 2 may appear — NEVER Edgedancer or Book 3!
        val (seriesName, earlier) = findEarlierBooksInSeries(
            currentItemId = "a25",
            currentRawSeries = "",
            currentTitle = "Edgedancer",
            audiobooks = listOf(b3, novella, b1, b2),
            ebooks = emptyList(),
            customMetaMap = meta
        )
        assertEquals("Stormlight Archive", seriesName)
        assertEquals(listOf("a1", "a2"), earlier.map { it.id })

        // On Book 1, no earlier books exist
        val (_, earlierForBook1) = findEarlierBooksInSeries(
            currentItemId = "a1",
            currentRawSeries = "Stormlight Archive",
            currentTitle = "The Way of Kings",
            audiobooks = listOf(b1, b2, b3),
            ebooks = emptyList(),
            customMetaMap = meta
        )
        assertTrue(earlierForBook1.isEmpty())
    }

    @Test
    fun seriesDetailFilter_excludesUnreadLaterBooks() {
        val b1 = audioBook("a1", "Book 1", series = "Red Rising")
        val b2 = audioBook("a2", "Book 2", series = "Red Rising")
        val b3 = audioBook("a3", "Book 3", series = "Red Rising")
        val meta = mapOf(
            "a1" to CustomBookMeta(customSeries = "Red Rising", seriesOrder = 1.0),
            "a2" to CustomBookMeta(customSeries = "Red Rising", seriesOrder = 2.0),
            "a3" to CustomBookMeta(customSeries = "Red Rising", seriesOrder = 3.0)
        )
        val statuses = mapOf("a1" to "FINISHED", "a2" to "READING", "a3" to "UNREAD")

        val allowed = findStartedOrFinishedBooksInSeries(
            seriesKey = "red rising",
            audiobooks = listOf(b3, b1, b2),
            ebooks = emptyList(),
            customMetaMap = meta,
            audioStatusOf = { statuses[it.id] ?: "UNREAD" },
            ebookStatusOf = { "UNREAD" }
        )
        assertEquals(listOf("a1", "a2"), allowed.map { it.id })
    }

    @Test
    fun recapPromptBuilder_enforces24kCharacterCapAndCacheKeysAreDeterministic() {
        val hugeChapters = (0 until 15).map { idx ->
            EbookChapter(idx, "Chapter ${idx + 1}", "Kaladin walked across the chasm. ".repeat(300))
        }
        val prompt = buildSpoilerFreeBookRecapPrompt(
            bookTitle = "The Way of Kings",
            bookAuthor = "Brandon Sanderson",
            seriesName = "Stormlight Archive",
            currentLocationLabel = "Chapter 15",
            readChapters = hugeChapters,
            audioHeardChapterTitles = emptyList(),
            storyNotesUpToNow = listOf(
                StoryNoteEntry("n1", "The Way of Kings", "Ch. 1", "Bridge Four rises.", "Key moment")
            )
        )
        assertTrue("Prompt exceeded 24,000 char cap: ${prompt.length}", prompt.length <= MAX_RECAP_PROMPT_CHARS)
        assertTrue(prompt.contains("Previously in The Way of Kings"))
        assertTrue(prompt.contains("CRITICAL SPOILER RULE"))

        assertEquals("book:eb_42:ch:7", buildBookRecapCacheKey("eb_42", 7))
        assertEquals("series:stormlight archive:upto:2.5", buildSeriesRecapCacheKey("Stormlight Archive", 2.5, 2))
    }
}
