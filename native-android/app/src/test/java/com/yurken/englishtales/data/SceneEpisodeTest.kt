package com.yurken.englishtales.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SceneEpisodeTest {
    private val folder = File("src/main/assets/scenes/the_magic_box")
    private val json = folder.resolve("episode.json").readText()
    private val episode = SceneParser.parse(json)
    private val languages = setOf("en", "tr", "es", "pt", "id", "ar", "vi", "hi", "ru", "bn", "ur", "th", "fa")

    private val bundled get() = folder.parentFile!!.listFiles()!!.map { it.resolve("episode.json") }
        .filter { it.isFile }.map { SceneParser.parse(it.readText()) }

    @Test fun allBundledEpisodesHaveArtAndCompleteTranslations() {
        folder.parentFile!!.listFiles()!!.forEach { base ->
            val game = SceneParser.parse(base.resolve("episode.json").readText())
            assertEquals(base.name, game.id)
            val art = base.resolveSibling(game.art)
            for (file in game.files) assertTrue(file, art.resolve(file).length() > 0)
            game.video?.let { assertTrue(base.resolve(it.file).length() > 0) }
            fun checkText(text: SceneText) {
                assertEquals(languages, text.values.keys)
                assertTrue(text.values.values.none(String::isBlank))
            }
            checkText(game.title)
            game.nodes.values.forEach { node ->
                checkText(node.description)
                checkText(node.line.text)
                node.hint?.let(::checkText)
                node.goal?.let(::checkText)
                node.choices.forEach { checkText(it.line.text) }
            }
        }
    }

    @Test fun sharedCastEpisodesReuseTheMagicBoxArt() {
        val shared = bundled.filter { it.art != it.id }
        assertTrue(shared.size >= 3)
        assertTrue(shared.all { it.art == "the_magic_box" && it.video == null })
        val video = JsonParser.parseString(folder.parentFile!!.resolve("bored_or_boring/episode.json").readText()).asJsonObject
        video.getAsJsonObject("assets").addProperty("from", "the_magic_box")
        assertThrows(IllegalArgumentException::class.java) { SceneParser.parse(video.toString()) }
    }

    @Test fun videoRoutesCoverTheMovieInOrder() {
        for (game in bundled) {
            val video = game.video ?: continue
            var run = SceneRun(game)
            var end = 0
            for (node in game.nodes.values) {
                val clip = node.video as? VideoFrame.Clip ?: continue
                assertTrue(clip.from >= 0 && clip.from < clip.to && clip.to <= video.durationMs)
                assertTrue(requireNotNull(node.durationMs) >= clip.to - clip.from)
            }
            while (!run.finished) {
                when (val frame = requireNotNull(run.node?.video)) {
                    is VideoFrame.Clip -> {
                        assertEquals(end, frame.from)
                        end = frame.to
                        run = run.advance()
                    }
                    is VideoFrame.Still -> {
                        assertTrue(end - frame.at in 41..42)
                        run = run.choose(run.options.single { it.correct }.id)
                    }
                }
            }
            assertEquals(video.durationMs, end)
        }
    }

    @Test fun rejectsBrokenVideo() {
        val source = folder.parentFile!!.resolve("bored_or_boring/episode.json").readText()
        fun reject(id: String, edit: JsonObject.() -> Unit) {
            val root = JsonParser.parseString(source).asJsonObject
            root.getAsJsonArray("nodes").single { it.asJsonObject["id"].asString == id }.asJsonObject.edit()
            assertThrows(IllegalArgumentException::class.java) { SceneParser.parse(root.toString()) }
        }
        for (clip in listOf("[]", "[-1,2500]", "[0,0]", "[0,15001]", "[0,2400]", "[0,2500,5]", "[0,1.5]")) {
            reject("pip_boring") { add("clip", JsonParser.parseString(clip)) }
        }
        reject("tali_not") { remove("clip") }
        reject("q1") { addProperty("at", 4167) }
        reject("q1") { addProperty("still", "../q1.webp") }
        reject("q1") { add("clip", JsonParser.parseString("[0,2500]")) }
        reject("q1_retry1") { getAsJsonObject("hint").remove("tr") }
        reject("pip_party") { addProperty("speaker", "unknown") }
    }

    @Test fun rejectsBrokenGraphs() {
        fun reject(index: Int, edit: JsonObject.() -> Unit) {
            val root = JsonParser.parseString(json).asJsonObject
            root["nodes"].asJsonArray[index].asJsonObject.edit()
            assertThrows(IllegalArgumentException::class.java) { SceneParser.parse(root.toString()) }
        }
        reject(0) { remove("next") }
        reject(0) { addProperty("next", "missing") }
        reject(0) { addProperty("next", "wish_hide") } // unreachable rules
        reject(1) { addProperty("next", "curtain") }
        reject(4) { addProperty("next", "wave") }
        reject(4) { addProperty("next", "dance") }
        reject(0) { addProperty("action", "fly") }
        reject(0) { getAsJsonArray("characters")[0].asJsonObject.addProperty("pose", "flying") }
        reject(0) { getAsJsonArray("characters")[2].asJsonObject.addProperty("position", "sky") }
        reject(3) { getAsJsonArray("choices")[0].asJsonObject.addProperty("correct", true) }
        reject(3) { getAsJsonArray("choices")[2].asJsonObject.addProperty("correct", false) }
        reject(3) { getAsJsonArray("choices")[0].asJsonObject.addProperty("next", "missing") }
        reject(3) { getAsJsonArray("choices").remove(0) }
    }

    @Test fun everyLegalPlayThroughIncludingBothOrdersOfTwoMisses() {
        bundled.forEach(::checkPaths)
    }

    private fun checkPaths(episode: SceneEpisode) {
        val visited = mutableSetOf<String>()
        val totals = IntArray(4)
        fun walk(run: SceneRun, solved: Int, stars: Int) {
            assertEquals(solved, run.answered)
            assertEquals(stars, run.stars)
            val restored = requireNotNull(SceneRun.restore(episode, run.encode()))
            assertEquals(run.options, restored.options)
            assertEquals(run.tried, restored.tried)
            assertEquals(run.stars, restored.stars)
            assertEquals(run.answered, restored.answered)
            assertEquals(run.node, restored.node)
            if (run.finished) {
                assertEquals(3, solved)
                totals[stars]++
                return
            }
            visited.add(run.node!!.id)
            if (run.options.isEmpty()) return walk(run.advance(), solved, stars)
            assertSame(run, run.advance())
            for (option in run.options) {
                val next = run.choose(option.id)
                if (option.id in run.tried) {
                    assertSame(run, next)
                } else if (option.correct) {
                    walk(next, solved + 1, stars + if (run.tried.isEmpty()) 1 else 0)
                } else {
                    assertEquals("retry", next.node!!.feedback)
                    val retry = next.advance()
                    assertEquals(run.node, retry.node)
                    assertEquals(run.options, retry.options)
                    assertEquals(run.tried + option.id, retry.tried)
                    assertEquals(run.cue, retry.cue)
                    walk(next, solved, stars)
                }
            }
        }
        walk(SceneRun(episode, 5), 0, 0)
        assertArrayEquals(intArrayOf(64, 48, 12, 1), totals)
        assertEquals(episode.nodes.keys, visited)
    }

    @Test fun allSlotsArePossibleAndBadCheckpointsAreIgnored() {
        for (game in bundled) {
            val slots = (0..50).map {
                var run = SceneRun(game, it)
                while (run.options.isEmpty()) run = run.advance()
                run.options.indexOfFirst { o -> o.correct }
            }
            assertEquals(setOf(0, 1, 2), slots.toSet())
            assertNull(SceneRun.restore(game, "0||missing"))
        }
        assertNull(SceneRun.restore(episode, "0||hide_in"))
        assertNull(SceneRun.restore(episode, "7|hide|hide_on|hide_on"))
    }

    @Test fun scopesAreIsolatedAndOwnerPrefixedForDeletion() {
        bundled.forEach(::checkScope)
    }

    private fun checkScope(episode: SceneEpisode) {
        val guest = episode.scope("guest").key
        assertTrue(guest.startsWith("guest:"))
        assertNotEquals(guest, episode.scope("account").key)
        assertNotEquals(guest, episode.copy(revision = "2").scope("guest").key)
        assertNotEquals(guest, episode.copy(id = "another").scope("guest").key)
    }

    @Test fun interpolationAndPlaybackGates() {
        val enter = episode.nodes.getValue("curtain").tracks.single()
        assertEquals(-0.75f, enter.at(0).x, 0.001f)
        assertEquals(-0.375f, enter.at(260).x, 0.001f)
        assertEquals(0f, enter.at(4000).x, 0.001f)
        val bounce = episode.nodes.getValue("wave").tracks.single()
        assertEquals(-0.06f, bounce.at(130).y, 0.001f)
        assertTrue(sceneCanAdvance(true, false, false, false))
        assertFalse(sceneCanAdvance(false, false, false, false))
        assertFalse(sceneCanAdvance(true, true, false, false))
        assertFalse(sceneCanAdvance(true, false, true, false))
        assertFalse(sceneCanAdvance(true, false, false, true))
    }
}
