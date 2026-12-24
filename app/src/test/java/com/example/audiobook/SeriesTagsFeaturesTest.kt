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
    fun strictSeriesResolution_prioritizesManualThenAiThenEmbeddedAndExcludesStandalones() {
        val meta = mapOf(
            "b1" to CustomBookMeta(customSeries = "Cosmere", seriesOrder = 1.0, aiSeries = "AI Guess"),
            "b2" to CustomBookMeta(aiSeries = "Stormlight Archive", aiSeriesOrder = 2.0),
            "b4" to CustomBookMeta(excludeFromSeries = true)
        )
        // Manual override beats AI and embedded
        assertEquals(
            "Cosmere",
            resolveEffectiveSeriesName("b1", rawSeries = "Old Tag", rawTitle = "Wrong Prefix: Title", customMetaMap = meta)
        )
        // AI-detected series used when no manual override
        assertEquals(
            "Stormlight Archive",
            resolveEffectiveSeriesName("b2", rawSeries = "", rawTitle = "Words of Radiance", customMetaMap = meta)
        )
        // Embedded rawSeries used when no manual/AI metadata
        assertEquals(
            "Dune Chronicles",
            resolveEffectiveSeriesName("b3", rawSeries = "Dune Chronicles", rawTitle = "Dune", customMetaMap = meta)
        )
        // Explicit user removal hides even embedded rawSeries
        assertEquals(
            "",
            resolveEffectiveSeriesName("b4", rawSeries = "Wrong Embedded Series", rawTitle = "Standalone", customMetaMap = meta)
        )
        // Standalone book with colon/dash title is NOT dumped into Series
        assertEquals(
            "",
            resolveEffectiveSeriesName("b5", rawSeries = "", rawTitle = "Sapiens: A Brief History of Humankind", customMetaMap = meta)
        )
    }

    @Test
    fun collapsedSeriesGroups_ignoresStandalonesPicksFeaturedBookAndCountsCatalogTotals() {
        val books = listOf(
            audioBook("s1", "The Way of Kings", author = "Brandon Sanderson", series = "Stormlight Archive"),
            audioBook("s2", "Words of Radiance", author = "Brandon Sanderson", series = "Stormlight Archive"),
            audioBook("solo1", "Elantris", author = "Brandon Sanderson", series = ""),
            audioBook("solo2", "Warbreaker", author = "Brandon Sanderson", series = "")
        )
        val meta = mapOf(
            "s1" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 1.0),
            "s2" to CustomBookMeta(customSeries = "Stormlight Archive", seriesOrder = 2.0)
        )
        val catalog = mapOf(
            "stormlight archive" to listOf(
                SeriesCatalogEntry(1.0, "The Way of Kings", "Brandon Sanderson"),
                SeriesCatalogEntry(2.0, "Words of Radiance", "Brandon Sanderson"),
                SeriesCatalogEntry(3.0, "Oathbringer", "Brandon Sanderson")
            )
        )

        val groups = buildCollapsedSeriesGroups(
            items = books,
            idOf = { it.id },
            titleOf = { it.title },
            authorOf = { it.author },
            rawSeriesOf = { it.series },
            statusOf = { if (it.id == "s2") "READING" else "UNREAD" },
            activeItemId = "s2",
            customMetaMap = meta,
            seriesCatalog = catalog,
            crossShelfKeys = emptySet()
        )

        // Only the real series appears; standalones by the same author are excluded
        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals("Stormlight Archive", group.seriesName)
        assertEquals("s2", group.featuredItem.id)
        assertEquals(2.0, group.featuredBookNumber!!, 0.001)
        assertEquals(2, group.ownedCount)
        assertEquals(3, group.totalKnownCount)
        assertEquals("2 of 3 titles", formatSeriesCountLabel(group.ownedCount, group.totalKnownCount))
    }

    @Test
    fun mergeSeriesRowsWithCatalog_deduplicatesOwnedLooselyAndSlotsMissingBooksInOrder() {
        val owned = listOf(
            SeriesDetailRow.OwnedAudio(
                book = audioBook("a1", "The Way of Kings (Unabridged)", "Brandon Sanderson"),
                bookNumber = 1.0
            ),
            SeriesDetailRow.OwnedAudio(
                book = audioBook("a3", "Oathbringer: Book Three", "Brandon Sanderson"),
                bookNumber = 3.0
            )
        )
        val catalog = listOf(
            SeriesCatalogEntry(1.0, "Way of Kings", "Brandon Sanderson"),
            SeriesCatalogEntry(2.0, "Words of Radiance", "Brandon Sanderson"),
            SeriesCatalogEntry(2.5, "Edgedancer", "Brandon Sanderson"),
            SeriesCatalogEntry(3.0, "Oathbringer", "Brandon Sanderson")
        )

        val merged = mergeSeriesRowsWithCatalog(owned, catalog)
        assertEquals(4, merged.size)
        assertTrue(merged[0] is SeriesDetailRow.OwnedAudio)
        assertEquals(1.0, merged[0].bookNumber!!, 0.001)
        assertTrue(merged[1] is SeriesDetailRow.Missing)
        assertEquals("Words of Radiance", merged[1].sortTitle)
        assertTrue(merged[2] is SeriesDetailRow.Missing)
        assertEquals(2.5, merged[2].bookNumber!!, 0.001)
        assertTrue(merged[3] is SeriesDetailRow.OwnedAudio)
        assertEquals(3.0, merged[3].bookNumber!!, 0.001)
    }

    @Test
    fun applyAiSeriesOrganization_neverOverwritesManualOverridesAndMergesCatalog() {
        val existingMeta = mapOf(
            "manual_book" to CustomBookMeta(
                customSeries = "My Custom Saga",
                seriesOrder = 1.0,
                tags = listOf("Favorites")
            ),
            "stale_ai_book" to CustomBookMeta(
                tags = listOf("Sci-Fi"),
                aiSeries = "Wrong Old Series",
                aiSeriesOrder = 1.0
            )
        )
        val payload = AiSeriesOrganizationPayload(
            assignments = listOf(
                AiBookSeriesAssignment(id = "manual_book", seriesName = "AI Attempt", seriesOrder = 9.0),
                AiBookSeriesAssignment(id = "auto_book", seriesName = "Mistborn", seriesOrder = 1.0),
                AiBookSeriesAssignment(id = "stale_ai_book", seriesName = null, seriesOrder = null)
            ),
            seriesCatalog = mapOf(
                "mistborn" to listOf(
                    SeriesCatalogEntry(1.0, "The Final Empire", "Brandon Sanderson"),
                    SeriesCatalogEntry(2.0, "The Well of Ascension", "Brandon Sanderson")
                )
            )
        )

        val result = applyAiSeriesOrganization(existingMeta, emptyMap(), payload)
        // Manual override untouched
        assertEquals("My Custom Saga", result.updatedMetaMap["manual_book"]?.customSeries)
        assertEquals(1.0, result.updatedMetaMap["manual_book"]?.seriesOrder!!, 0.001)
        assertEquals("", result.updatedMetaMap["manual_book"]?.aiSeries)
        assertEquals(1, result.skippedManualCount)
        // Non-manual book organized
        assertEquals("Mistborn", result.updatedMetaMap["auto_book"]?.aiSeries)
        assertEquals(1.0, result.updatedMetaMap["auto_book"]?.aiSeriesOrder!!, 0.001)
        assertEquals(1, result.organizedBooksCount)
        // Stale AI guess cleared for confirmed standalone while preserving custom tag
        assertEquals("", result.updatedMetaMap["stale_ai_book"]?.aiSeries)
        assertEquals(listOf("Sci-Fi"), result.updatedMetaMap["stale_ai_book"]?.tags)
        // Catalog saved
        assertEquals(2, result.updatedSeriesCatalog["mistborn"]?.size)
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
