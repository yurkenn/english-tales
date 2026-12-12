package com.yurken.englishtales.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

internal data class SceneText(val values: Map<String, String>) {
    operator fun get(language: String) = values[language] ?: values.getValue("en")
}

internal data class SceneLine(val text: SceneText, val highlight: List<String>)
internal data class SceneOption(val id: String, val line: SceneLine, val correct: Boolean, val next: String)
internal data class SceneActor(val name: String, val sprite: String, val mouth: List<Int>, val pitch: Float) {
    fun image(pose: String) = sprite.replace("{pose}", pose)
}
internal data class SceneHost(val actor: SceneActor, val id: String, val left: Boolean, val pose: String)
internal data class SceneLayer(val id: String, val file: String, val x: Float, val y: Float, val width: Float)
internal data class SceneFrame(val ms: Int, val x: Float, val y: Float, val degrees: Float)
internal data class SceneTrack(val ids: Set<String>, val frames: List<SceneFrame>) {
    fun at(ms: Int): SceneFrame {
        val end = frames.indexOfFirst { it.ms > ms }
        if (end < 0) return frames.last()
        val a = frames.getOrNull(end - 1) ?: SceneFrame(0, 0f, 0f, 0f)
        val b = frames[end]
        val t = (ms - a.ms).toFloat() / (b.ms - a.ms)
        fun lerp(start: Float, finish: Float) = start + (finish - start) * t
        return SceneFrame(ms, lerp(a.x, b.x), lerp(a.y, b.y), lerp(a.degrees, b.degrees))
    }
}

internal data class SceneNode(
    val id: String, val background: String, val shot: String, val hosts: List<SceneHost>,
    val description: SceneText, val layers: List<SceneLayer>, val tracks: List<SceneTrack>,
    val speaker: String, val actor: SceneActor?, val line: SceneLine, val feedback: String,
    val durationMs: Int?, val next: String?, val goal: SceneText?, val choices: List<SceneOption>
)

internal sealed interface SceneContent {
    val id: String
    val revision: String
    val title: SceneText
    val level: String
    fun scope(owner: String) = QuizScope(owner, id, revision)
}

internal data class SceneEpisode(
    override val id: String, override val revision: String, override val title: SceneText, override val level: String,
    val start: String, val nodes: Map<String, SceneNode>, val questions: List<SceneNode>
) : SceneContent {
    val files = buildSet {
        for (node in nodes.values) {
            add(node.background)
            for (host in node.hosts) {
                add(host.actor.image(host.pose))
                if (host.pose == "talk") add(host.actor.image("neutral"))
            }
            node.layers.forEach { add(it.file) }
        }
    }
}

internal abstract class SceneJsonReader {
    protected val identifier = Regex("[a-zA-Z0-9_-]+")
    protected fun JsonElement.string() = asString.also { require(asJsonPrimitive.isString && it.isNotBlank()) }
    protected fun JsonObject.str(key: String) = get(key).string()
    protected fun JsonObject.id() = str("id").also { require(identifier.matches(it)) }
    protected fun JsonElement.number() = asFloat.also { require(asJsonPrimitive.isNumber && it.isFinite()) }
    protected fun JsonElement.int() = asBigDecimal.intValueExact().also { require(asJsonPrimitive.isNumber) }
    protected fun JsonObject.obj(key: String) = get(key).asJsonObject
    protected fun JsonObject.array(key: String) = get(key).asJsonArray
    protected fun <T> JsonObject.entriesOf(key: String, read: (JsonElement) -> T) =
        obj(key).entrySet().associate { (id, value) -> require(identifier.matches(id)); id to read(value) }

    protected fun root(json: String): JsonObject {
        val reader = JsonReader(json.reader()).apply { strictness = Strictness.STRICT }
        val root = JsonParser.parseReader(reader).asJsonObject
        require(reader.peek() == JsonToken.END_DOCUMENT)
        return root
    }
}

/** Version 1. Resolve all references before a scene can reach the renderer. */
internal object SceneParser : SceneJsonReader() {
    private val poses = setOf("neutral", "talk", "happy", "worried", "surprised", "confused")
    fun parse(json: String): SceneEpisode = try {
        read(root(json))
    } catch (error: Exception) {
        throw IllegalArgumentException("Invalid scene episode: ${error.message}", error)
    }

    // Boards share the cast, including the exact voice pitch and sprite paths.
    fun cast(json: String): Map<String, SceneActor> {
        val assets = root(json).obj("assets")
        return actors(assets) { assets.str("root") + it }
    }

    private fun actors(assets: JsonObject, file: (String) -> String) = assets.entriesOf("characters") {
        val actor = it.asJsonObject
        val mouth = actor.getAsJsonArray("mouth")?.map { v -> v.int() }.orEmpty()
        require(mouth.isEmpty() || (mouth.size == 4 && mouth[0] < mouth[2] && mouth[1] < mouth[3]))
        SceneActor(actor.str("name"), file(actor.str("sprite")), mouth, actor["pitch"]?.number() ?: 1f)
    }

    private fun read(root: JsonObject): SceneEpisode {
        require(root["schemaVersion"].int() == 1 && root.str("language") == "en")
        val locales = root.array("locales").map { it.string() }
        fun localized(value: JsonObject, english: String = value.str("en")) =
            SceneText(locales.associateWith { value.str(it) } + ("en" to english))
        fun line(value: JsonObject) = SceneLine(localized(value.obj("translation"), value.str("text")),
            value.array("highlight").map { it.string() })

        val assets = root.obj("assets")
        val base = assets.str("root")
        fun file(name: String) = (base + name).also {
            require(!it.startsWith('/') && ".." !in it && it.endsWith(".webp"))
        }
        val backgrounds = assets.entriesOf("backgrounds") { file(it.string()) }
        val actors = actors(assets, ::file)
        val sprites = assets.entriesOf("props") { file(it.string()) } +
            actors.filterValues { "{pose}" !in it.sprite }.mapValues { it.value.sprite }
        val positions = root.entriesOf("positions") {
            val position = it.asJsonObject
            val layers = position.array("layers").map { item ->
                val row = item.asJsonArray
                require(row.size() == 4)
                val id = row[0].string()
                SceneLayer(id, sprites.getValue(id), row[1].number(), row[2].number(), row[3].number().also { w -> require(w > 0) })
            }
            require(layers.isNotEmpty() && layers.distinctBy { layer -> layer.id }.size == layers.size)
            localized(position) to layers
        }
        val actions = root.entriesOf("actions") {
            val tracks = it.asJsonArray.groupBy { item -> item.asJsonArray[0].string() }.map { (group, rows) ->
                val frames = rows.map { item ->
                    val row = item.asJsonArray
                    require(row.size() == 5)
                    SceneFrame(row[1].int(), row[2].number(), row[3].number(), row[4].number())
                }
                require(frames.first().ms >= 0 && frames.zipWithNext().all { (a, b) -> a.ms < b.ms })
                SceneTrack(group.split('+').toSet(), frames)
            }
            val ids = tracks.flatMap { track -> track.ids }
            require(ids.all { id -> id in sprites } && ids.distinct().size == ids.size)
            tracks
        }
        val list = root.array("nodes").map {
            val node = it.asJsonObject
            val cast = node.array("characters").map { item -> item.asJsonObject }
            require(cast.distinctBy { c -> c.id() }.size == cast.size)
            cast.forEach { c -> require(c.id() in actors && c.str("pose") in poses) }
            val (fixed, humans) = cast.partition { c -> c.id() in sprites }
            val (description, layers) = positions.getValue(fixed.single().str("position"))
            val hosts = humans.map { c ->
                require(c.str("position") in setOf("left", "right"))
                SceneHost(actors.getValue(c.id()), c.id(), c.str("position") == "left", c.str("pose"))
            }
            val shot = node.str("shot")
            require(shot == "wide" || shot == "prop" || humans.any { c -> c.id() == shot })
            val tracks = actions.getValue(node.str("action"))
            require(tracks.all { track -> track.ids.all { id -> layers.any { layer -> layer.id == id } } })
            val speaker = node.str("speaker")
            require(speaker == "player" || cast.any { c -> c.id() == speaker })
            val feedback = node.str("feedback")
            require(feedback in setOf("none", "correct", "retry"))
            val options = node.getAsJsonArray("choices")?.map { item ->
                val option = item.asJsonObject
                require(option["correct"].asJsonPrimitive.isBoolean)
                SceneOption(option.id(), line(option), option["correct"].asBoolean, option.str("next"))
            }.orEmpty()
            val duration = node["durationMs"].takeUnless { v -> v.isJsonNull }?.int()
            val next = node["next"].takeUnless { v -> v.isJsonNull }?.string()
            val goal = node.getAsJsonObject("goal")?.let { g -> localized(g) }
            if (node.has("choices")) {
                require(duration == null && next == null && goal != null)
                require(options.size == 3 && options.count { o -> o.correct } == 1)
                require(options.distinctBy { o -> o.id }.size == 3 && options.distinctBy { o -> o.next }.size == 3)
            } else require(duration != null && duration > 0 && goal == null)
            SceneNode(node.id(), backgrounds.getValue(node.str("background")), shot, hosts, description, layers,
                tracks, speaker, actors[speaker], line(node), feedback, duration, next, goal, options)
        }
        val nodes = list.associateBy { it.id }
        require(nodes.size == list.size)
        val start = root.str("start")
        // The winning route is acyclic. A miss may loop only to the question that offered it.
        val visited = mutableSetOf<String>()
        val questions = mutableListOf<SceneNode>()
        var id: String? = start
        while (id != null) {
            val node = nodes.getValue(id)
            require(visited.add(node.id)) { "Cycle at ${node.id}" }
            if (node.choices.isEmpty()) {
                id = node.next
                continue
            }
            questions.add(node)
            for (miss in node.choices.filterNot { it.correct }) {
                var reaction = nodes.getValue(miss.next)
                require(reaction.id != node.id)
                while (reaction != node) {
                    require(reaction.choices.isEmpty() && visited.add(reaction.id)) { "Invalid retry at ${reaction.id}" }
                    reaction = nodes.getValue(requireNotNull(reaction.next))
                }
            }
            id = node.choices.single { it.correct }.next
        }
        require(nodes.size == visited.size) { "Unreachable node" }
        require(questions.size == 3) { "A round has three decisions" }
        return SceneEpisode(root.id(), root["revision"]?.string() ?: "1", localized(root.obj("title")),
            root.str("level"), start, nodes, questions)
    }
}
