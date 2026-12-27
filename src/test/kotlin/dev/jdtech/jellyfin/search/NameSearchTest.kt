package dev.jdtech.jellyfin.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class NameSearchTest {
    private val dinghy = "Rebuilding a wooden dinghy, part 2"

    private fun outcome(typed: String, name: String): String =
        when (SearchQuery(typed).name(name)?.near) {
            null -> "no"
            true -> "near"
            false -> "yes"
        }

    /** The table of the request and of the coordinator's own tests. */
    @Test
    fun theExamples() {
        val harbour = "Harbour Workshop"
        listOf(
                Triple("harb", harbour, "yes"),
                Triple("harbor workshop", harbour, "near"),
                Triple("harbuor", harbour, "near"),
                Triple("hrabour worksop", harbour, "near"),
                Triple("harbourworkshop", harbour, "yes"),
                Triple("workshop harbour", harbour, "yes"),
                Triple("work shop", harbour, "yes"),
                Triple("harbuo", harbour, "near"),
                Triple("harbuo workshop", harbour, "no"),
                Triple("wrok shop", harbour, "near"),
                Triple("har wor", harbour, "yes"),
                Triple("wrk", harbour, "no"),
                Triple("cafe", "Café du Port", "yes"),
                Triple("dingy", dinghy, "near"),
                Triple("dinghy 2", dinghy, "yes"),
                Triple("dinghy 3", dinghy, "no"),
                Triple("wooden ship", dinghy, "no"),
                Triple("cat", "Car repair at home", "no"),
                Triple("cat food", "Car food", "no"),
                Triple("part 3", "Part 2", "no"),
                Triple("dont panic", "Don’t panic!", "yes"),
                Triple("strasse", "Große Straße", "yes"),
                Triple("rock n roll", "Rock 'n' Roll", "yes"),
                Triple("maker tech tips", "MakerTechTips", "yes"),
                Triple("東京", "日本、東京の散歩", "yes"),
                Triple("大阪", "日本、東京の散歩", "no"),
            )
            .forEach { (typed, name, wanted) ->
                assertEquals(wanted, outcome(typed, name), "$typed in $name")
            }
    }

    /**
     * What the coordinator's own search makes of a few hundred made-up names, some with typos: what
     * was typed, the name or title, the channel of a title, then typos, beginnings and apart, or
     * null for what isn't found. Made with its `media_coordinator/search.py`, 0.28.0.
     */
    @Test
    fun asTheCoordinatorDoes() {
        val text = assertNotNull(javaClass.getResource("/search-cases.json")).readText()
        val cases = Json.parseToJsonElement(text).jsonArray
        assertTrue(cases.size > 400)
        cases.forEach { case ->
            val fields = case.jsonArray.map { it.jsonPrimitive }
            val query = SearchQuery(fields[0].content)
            val channel = fields[2].contentOrNull
            val found =
                if (channel == null) query.name(fields[1].content)
                else query.title(fields[1].content, channel)
            val wanted =
                fields[3].intOrNull?.let {
                    SearchMatch(it, fields[4].content.toInt(), fields[5].booleanOrNull == true)
                }
            assertEquals(wanted, found, case.toString())
        }
    }

    @Test
    fun theBestComesFirst() {
        val titles =
            listOf(
                "wooden boat dinghy",
                "dinghy woodens",
                "a dinghy made of wooden planks",
                "dinghy wooden",
                "dinghi wooden",
                "wooden dingi",
            )
        assertEquals(
            listOf(
                "dinghy wooden",
                "wooden boat dinghy",
                "a dinghy made of wooden planks",
                "dinghy woodens",
                "dinghi wooden",
            ),
            SearchQuery("dinghy wooden").search(titles) { it }.map { it.first },
        )
    }

    @Test
    fun aVideoNeedsAWordInItsTitle() {
        assertNotNull(SearchQuery("harbour dinghy").title(dinghy, "Harbour Workshop"))
        assertNull(SearchQuery("harbour workshop").title(dinghy, "Harbour Workshop"))
        assertNull(SearchQuery("harbour dinghy").title(dinghy))
    }

    @Test
    fun nothingToSearchFor() {
        listOf("", "  ", "!?…", "🎉").forEach {
            assertTrue(SearchQuery(it).isEmpty, it)
            assertNull(SearchQuery(it).name("Harbour Workshop"))
        }
    }

    @Test
    fun namesAsTheyAreCompared() {
        assertEquals("cafe uber lete abc 12", searchText("  Café—Über   L'été: ＡＢＣ_1² "))
        assertEquals("lodz aero", searchText("Łódź Ærø"))
        assertEquals("한국어 ガイド", searchText("한국어 ガイド"))
    }
}
