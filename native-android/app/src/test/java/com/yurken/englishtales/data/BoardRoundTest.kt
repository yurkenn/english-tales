package com.yurken.englishtales.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BoardRoundTest {
    private val root = File("src/main/assets/boards")
    private val scene = File("src/main/assets/scenes/the_magic_box")
    private val cast = SceneParser.cast(scene.resolve("episode.json").readText())
    private fun json(id: String) = root.resolve("$id/round.json").readText()
    private fun round(id: String) = BoardParser.parse(json(id), cast)

    @Test fun artAndLanguagesForEveryBundledRound() {
        for (folder in root.listFiles()!!.filter { it.isDirectory }) {
            val game = round(folder.name)
            assertEquals(folder.name, game.id)
            assertEquals(setOf("tr","en","es","pt","id","ar","vi","hi","ru","bn","ur","th","fa"), game.title.values.keys)
            for (file in game.files) assertTrue(file, folder.resolve("$file.webp").length() > 0)
            for (actor in game.actors.values) for (pose in listOf("neutral", "happy", "surprised"))
                assertTrue(actor.name, scene.resolve(actor.image(pose)).length() > 0)
            assertTrue(game.scope("a").key.startsWith("a:"))
            assertNotEquals(game.scope("a"), game.scope("b"))
        }
    }

    @Test fun rejectsMalformedAndInconsistentData() {
        fun bad(id: String, edit: JsonObject.() -> Unit) {
            val data = JsonParser.parseString(json(id)).asJsonObject.apply(edit)
            assertThrows(IllegalArgumentException::class.java) { BoardParser.parse(data.toString(), cast) }
        }
        fun JsonObject.first() = getAsJsonArray("steps")[0].asJsonObject
        bad("scoops") { addProperty("schemaVersion", 2) }
        bad("scoops") { addProperty("limit", 2) }
        bad("scoops") { getAsJsonArray("steps").remove(2) }
        bad("scoops") { first().addProperty("speaker", "unknown") }
        bad("scoops") { first().getAsJsonObject("cue").remove("ur") }
        bad("scoops") { getAsJsonObject("ui").getAsJsonObject("swap").addProperty("th", "Missing") }
        bad("scoops") { first().getAsJsonArray("accepted")[0].asJsonArray.add("bad") }
        bad("scoops") { getAsJsonObject("assets").addProperty("base", "../bad") }
        bad("shutter") { first().addProperty("start", 11) }
        bad("shutter") { first().getAsJsonArray("miss").remove(1) }
        bad("shutter") { first().getAsJsonArray("accepted").remove(0) }
        bad("shutter") { getAsJsonObject("copies").addProperty("burst2", "absent") }
        bad("shutter") { getAsJsonArray("frames")[2].asJsonObject.addProperty("shade", -1) }
        bad("shutter") { getAsJsonArray("frames")[1].asJsonObject.getAsJsonObject("layers").addProperty("boat", 0) }
        bad("airmail") { getAsJsonArray("items")[0].asJsonObject.addProperty("id", "tent") }
        bad("airmail") { getAsJsonArray("items")[1].asJsonObject.add("at", get("origin")) }
        bad("airmail") { first().getAsJsonArray("accepted")[0].asJsonArray.add("tent") }
        bad("airmail") { getAsJsonArray("steps")[2].asJsonObject.getAsJsonArray("exclusive").add("mill") }
        assertThrows(IllegalArgumentException::class.java) { BoardParser.parse(json("scoops") + " {}", cast) }
    }

    private fun submissions(keys: List<String>, limit: Int, repeat: Boolean): List<List<String>> = buildList {
        fun visit(prefix: List<String>) {
            if (prefix.isNotEmpty()) add(prefix)
            if (prefix.size < limit) for (key in keys) if (repeat || key !in prefix) visit(prefix + key)
        }
        visit(emptyList())
    }

    private fun checkAll(game: BoardRound, inputs: List<List<String>>, rule: (Int, List<String>) -> Boolean) {
        var run = BoardRun(game)
        repeat(3) { index ->
            val winners = inputs.filter { rule(index, it) }
            for (input in inputs) {
                val edit = run.edit(input)
                assertEquals(input, edit.answer)
                val submitted = edit.submit()
                val feedback = requireNotNull(submitted.feedback)
                assertEquals("${game.id} $index $input", rule(index, input), feedback.correct)
                assertSame(submitted, submitted.submit())
                for (language in game.title.values.keys) {
                    val message = feedback.message(language)
                    assertTrue(message.isNotBlank() && '{' !in message)
                }
                val restored = requireNotNull(BoardRun.restore(game, submitted.encode()))
                assertEquals(feedback, restored.feedback)
                assertEquals(index + if (feedback.correct) 1 else 0, restored.stars)
                if (!feedback.correct) {
                    val retry = restored.advance()
                    assertEquals(input, retry.answer)
                    assertFalse(retry.hint)
                    val twice = retry.submit()
                    assertTrue(twice.hint)
                    val fixed = twice.advance().edit(winners.first()).submit()
                    assertTrue(fixed.hit)
                    assertEquals(index, fixed.stars)
                }
            }
            run = run.edit(winners.first()).submit().advance()
        }
        assertTrue(run.finished)
        assertEquals(3, BoardRun.restore(game, run.encode())?.stars)
    }

    @Test fun everyConeAgainstCountsAndOrder() {
        val inputs = submissions(listOf("choc", "berry", "lemon"), 3, true)
        assertEquals(39, inputs.size)
        checkAll(round("scoops"), inputs) { step, a ->
            when (step) {
                0 -> a.size == 2 && "berry" in a && "lemon" in a
                1 -> a.size == 3 && a.count { it == "lemon" } == 2 && "choc" in a
                else -> a == listOf("lemon", "choc", "berry")
            }
        }
    }

    @Test fun everyExposureAgainstActualVisibleLayers() {
        val game = round("shutter")
        assertEquals(10, game.frames.size)
        checkAll(game, (1..10).map { listOf(it.toString()) }) { step, a ->
            val n = a.single().toInt()
            val visible = game.frames[n - 1].layers.filter { it.visible }.map { it.image }
            val matches = when (step) {
                0 -> "boat" in visible && "sun" in visible
                1 -> "boat" in visible && "moon" !in visible && "sun" !in visible
                else -> "burst" in visible && "boat" !in visible
            }
            assertEquals(n in listOf(2..3, 4..5, 8..9)[step], matches)
            matches
        }
    }

    @Test fun everyItineraryAgainstDestinationsAndSequence() {
        val inputs = submissions(listOf("light", "mill", "castle", "tent"), 4, false)
        assertEquals(64, inputs.size)
        checkAll(round("airmail"), inputs) { step, a ->
            when (step) {
                0 -> a.size == 2 && "castle" in a && "tent" in a
                1 -> a.size == 3 && "mill" !in a
                else -> a.size == 3 && a.first() == "light" && a.last() == "mill" && a[1] in setOf("castle", "tent")
            }
        }
    }

    @Test fun wrongLayerWrongTimeAndExtraStop() {
        val cone = round("scoops").judge(0, listOf("choc","berry"))
        assertEquals("Lemon", cone.name?.get("en"))
        assertEquals(listOf(0), cone.marked)
        assertEquals("layer", round("scoops").judge(2, listOf("berry","choc","lemon")).kind)
        assertEquals("The sun has already set.", round("shutter").judge(0, listOf("7")).message("en"))
        val post = round("airmail")
        val route = post.judge(0, listOf("castle","light"))
        assertEquals(listOf(1), route.marked)
        assertEquals(listOf("tent"), route.waiting)
        assertEquals("both", post.judge(2, listOf("castle", "tent")).kind)
        assertEquals("first", post.judge(2, listOf("castle","light","mill")).kind)
        assertEquals("last", post.judge(2, listOf("light","mill","castle")).kind)
        assertTrue(post.judge(2, listOf("light","mill")).waiting.isEmpty())
    }

    @Test fun allStarCountsSurviveAndInvalidCheckpointsDoNot() {
        for (id in listOf("scoops", "airmail", "shutter")) {
            val game = round(id)
            for (stars in 0..3) {
                var run = BoardRun(game)
                repeat(3) { i ->
                    if (i >= stars) run = run.edit(if (game.board == Board.FILM) listOf("1") else listOf(game.items.keys.first())).submit().advance()
                    run = run.edit(run.step.accepted.first()).submit().advance()
                }
                assertEquals(stars, BoardRun.restore(game, run.encode())?.stars)
            }
            for (value in listOf("oops","0:bad|false","0:|true","1:|0:|false","3:|false"))
                assertNull(BoardRun.restore(game, value))
        }
    }
}
