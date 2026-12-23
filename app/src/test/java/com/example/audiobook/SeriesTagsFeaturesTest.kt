package com.example.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTagsFeaturesTest {

    private fun audioBook(id: String, title: String, author: String = "Author", series: String = ""): Audiobook {
        return Audiobook(
            id = id,
            title = title,
            author = author,
            series = series,
            tracks = emptyList()
        )
    }

    @Test
    fun parseAndFormatSeriesOrder_handlesIntegersNovellasAndInvalidInput() {
        assertEquals(1.0, parseSeriesOrderInput("1")!!, 0.0001)
        assertEquals(1.5, parseSeriesOrderInput("1.5")!!, 0.0001)
        assertEquals(2.5, parseSeriesOrderInput(" 2,5 ")!!, 0.0001)
        assertNull(parseSeriesOrderInput(""))
        assertNull(parseSeriesOrderInput("abc"))
        assertNull(parseSeriesOrderInput("-1"))

        assertEquals("1", formatSeriesOrderNumber(1.0))
        assertEquals("1.5", formatSeriesOrderNumber(1.5))
        assertEquals("#2", formatSeriesOrderBadge(2.0))
        assertEquals("#2.5", formatSeriesOrderBadge(2.5))
        assertEquals("", formatSeriesOrderBadge(null))
    }

    @Test
    fun normalizeBookTags_trimsAndDeduplicatesCaseInsensitively() {
        val cleaned = normalizeBookTags(listOf("  Favorites ", "sci-fi", "SCI-FI", "", "   ", "Re-read", "favorites"))
        assertEquals(listOf("Favorites", "sci-fi", "Re-read"), cleaned)
    }

    @Test
    fun manualCustomSeries_overridesDetectedSeriesAndTitleGuessing() {
        val meta = mapOf(
            "b1" to CustomBookMeta(customSeries = "Cosmere", seriesOrder = 1.0)
        )
        assertEquals(
            "Cosmere",
            resolveEffectiveSeriesName("b1", rawSeries = "Old Tag", rawTitle = "Wrong Prefix: Title", customMetaMap = meta)
        )
        assertEquals(
            "Stormlight Archive",
            resolveEffectiveSeriesName("b2", rawSeries = "", rawTitle = "Stormlight Archive Book 2", customMetaMap = meta)
        )
    }

    @Test
    fun findNextAudiobookInSeries_sortsByManualSeriesOrderIncludingNovellas() {
        val b1 = audioBook("id1", "The Way of Kings", series = "Stormlight Archive")
        val b2 = audioBook("id2", "Words of Radiance", series = "Stormlight Archive")
        val novella = audioBook("id_novella", "Edgedancer") // no embedded series or number in title
        val b3 = audioBook("id3", "Oathbringer", series = "Stormlight Archive")

        val meta = mapOf(
            "id1" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 1.0),
            "id2" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 2.0),
            "id_novella" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 2.5),
            "id3" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 3.0)
        )
        val library = listOf(b3, novella, b1, b2) // shuffled order

        assertEquals("id2", findNextAudiobookInSeries(b1, library, meta)?.id)
        assertEquals("id_novella", findNextAudiobookInSeries(b2, library, meta)?.id)
        assertEquals("id3", findNextAudiobookInSeries(novella, library, meta)?.id)
        assertNull(findNextAudiobookInSeries(b3, library, meta))
    }

    @Test
    fun compareBooksWithinSeries_slotsManualNovellaBetweenAutoNumberedTitles() {
        val meta = mapOf(
            "novella" to CustomBookMeta(customSeries = "Expanse", seriesOrder = 1.5)
        )
        val items = listOf(
            "b2" to "Expanse Book 2",
            "novella" to "The Butcher of Anderson Station",
            "b1" to "Expanse Book 1",
            "unnumbered" to "Expanse Companion"
        )
        val sorted = items.sortedWith { a, b ->
            compareBooksWithinSeries(a.first, a.second, b.first, b.second, meta)
        }.map { it.first }

        assertEquals(listOf("b1", "novella", "b2", "unnumbered"), sorted)
    }

    @Test
    fun crossShelfSeries_detectsSeriesSpanningBothAudiobooksAndEbooks() {
        val meta = mapOf(
            "audio_1" to CustomBookMeta(customSeries = "Dune Saga", seriesOrder = 1.0),
            "ebook_2" to CustomBookMeta(customSeries = "dune saga", seriesOrder = 2.0),
            "audio_only" to CustomBookMeta(customSeries = "Audio Exclusive", seriesOrder = 1.0)
        )
        val crossShelf = computeCrossShelfSeriesKeysFromItems(
            audioItems = listOf(
                Triple("audio_1", "", "Dune"),
                Triple("audio_only", "", "Solo Audio")
            ),
            ebookItems = listOf(
                "ebook_2" to "Dune Messiah",
                "ebook_only" to "Standalone Book"
            ),
            customMetaMap = meta
        )
        assertTrue(crossShelf.contains("dune saga"))
        assertFalse(crossShelf.contains("audio exclusive"))
    }

    @Test
    fun tagsCollectionAndMatching_worksAcrossLibraryCaseInsensitively() {
        val meta = mapOf(
            "a1" to CustomBookMeta(tags = listOf("Favorites", "Sci-Fi")),
            "e1" to CustomBookMeta(tags = listOf("sci-fi", "Re-read"))
        )
        val allTags = collectAllKnownTags(meta)
        assertEquals(listOf("Favorites", "Re-read", "Sci-Fi"), allTags)
        assertTrue(itemHasTag("e1", "SCI-FI", meta))
        assertTrue(itemHasTag("a1", "favorites", meta))
        assertFalse(itemHasTag("a1", "Re-read", meta))
    }
}
