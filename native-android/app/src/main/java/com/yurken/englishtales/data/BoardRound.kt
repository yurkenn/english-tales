package com.yurken.englishtales.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject

internal enum class Board { STACK, FILM, ROUTE }
internal data class BoardPoint(val x: Float, val y: Float)
internal data class FrameLayer(val image: String, val center: BoardPoint, val width: Float, val visible: Boolean)
internal data class FilmFrame(val caption: SceneText, val shade: Float, val layers: List<FrameLayer>)
internal data class BoardItem(val id: String, val name: SceneText, val at: BoardPoint?)
internal data class BoardStep(
    val speaker: String, val cue: SceneLine, val hint: SceneText, val success: SceneText,
    val accepted: List<List<String>>, val exclusive: Set<String>, val start: List<String>,
    val reactions: List<SceneText?>
)

internal class BoardRound(
    override val id: String, override val revision: String, override val title: SceneText, override val level: String,
    val board: Board, val actors: Map<String, SceneActor>, val hosts: List<String>, val mascot: String,
    val background: String, val base: String?, val items: Map<String, BoardItem>, val limit: Int,
    val ui: Map<String, SceneText>, val steps: List<BoardStep>, val frames: List<FilmFrame>, val origin: BoardPoint?
) : SceneContent {
    val files = listOfNotNull(background, base) + items.keys
    fun legal(answer: List<String>) = when (board) {
        Board.FILM -> answer.singleOrNull()?.let { value ->
            val frame = value.toIntOrNull()
            frame in 1..frames.size && value == frame.toString()
        } == true
        else -> answer.size in 1..limit && answer.all(items::containsKey) &&
            (board == Board.STACK || answer.distinct().size == answer.size)
    }
}

/** Coordinates in the authoring file are percentages of the physical 4:3 stage. */
internal object BoardParser : SceneJsonReader() {
    private val languages = setOf("en", "tr", "es", "pt", "id", "ar", "vi", "hi", "ru", "bn", "ur", "th", "fa")
    private val token = Regex("\\{[^}]*\\}")
    private fun JsonObject.text() = SceneText(languages.associateWith { str(it) }).also { text ->
        fun tokens(line: String) = token.findAll(line).map { it.value }.sorted().toList()
        require(text.values.values.all { tokens(it) == tokens(text["en"]) })
    }

    private fun JsonElement.point(): BoardPoint {
        require(asJsonArray.size() == 2)
        return BoardPoint(asJsonArray[0].number() / 100, asJsonArray[1].number() / 100).also {
            require(it.x in .14f.. .86f && it.y in .18f.. .82f)
        }
    }

    private fun film(root: JsonObject, items: Set<String>): List<FilmFrame> {
        val copies = root.entriesOf("copies") { it.string().also { id -> require(id in items) } }
        require(copies.keys.none { it in items })
        val sprites = items + copies.keys
        val edges = root.entriesOf("offstage") { it.asJsonObject }
        val frames = root.array("frames")
        require(frames.size() >= 2 && edges.keys == sprites)
        fun layer(id: String, row: JsonElement, visible: Boolean): FrameLayer {
            val (x, y, w) = row.asJsonArray.map { it.number() / 100 }.also { require(it.size == 3) }
            require(w > 0 && w <= 1 && (!visible || (x in 0f..1f && y in 0f..1f)))
            return FrameLayer(copies[id] ?: id, BoardPoint(x, y), w, visible)
        }
        val off = edges.mapValues { (id, edge) ->
            val split = edge["split"].int().also { require(it in 1..frames.size()) }
            Triple(split, layer(id, edge["before"], false), layer(id, edge["after"], false))
        }
        return frames.mapIndexed { i, frame ->
            val f = frame.asJsonObject
            val layers = f.obj("layers")
            require(layers.keySet().all { it in sprites })
            FilmFrame(f.obj("caption").text(), f["shade"].number().also { require(it in 0f..1f) },
                sprites.map { id ->
                    val (split, before, after) = off.getValue(id)
                    layers[id]?.let { layer(id, it, true) } ?: if (i + 1 < split) before else after
                })
        }
    }

    fun parse(json: String, cast: Map<String, SceneActor>): BoardRound = try {
        read(root(json), cast)
    } catch (e: Exception) {
        throw IllegalArgumentException("Invalid board round: ${e.message}", e)
    }

    private fun read(root: JsonObject, cast: Map<String, SceneActor>): BoardRound {
        require(root["schemaVersion"].int() == 1)
        val locales = root.array("locales").map { it.string() }
        require(locales.size == languages.size && locales.toSet() == languages)
        val board = Board.valueOf(root.str("engine").uppercase())
        val assets = root.obj("assets")
        val hosts = assets.array("hosts").map { it.string() }
        val mascot = assets.str("mascot")
        require(hosts.size == 2 && hosts.distinct().size == 2 && mascot !in hosts)
        val actors = (hosts + mascot).associateWith { cast.getValue(it) }
        require(hosts.all { "{pose}" in actors.getValue(it).sprite } && "{pose}" !in actors.getValue(mascot).sprite)
        val items = root.array("items").map {
            val item = it.asJsonObject
            BoardItem(item.id(), item.obj("name").text(), if (board == Board.ROUTE) item["at"].point() else null)
        }
        val byId = items.associateBy { it.id }
        require(items.size >= 2 && byId.size == items.size && byId.keys.none { it in actors })
        val origin = if (board == Board.ROUTE) root["origin"].point() else null
        if (origin != null) {
            val stops = items.map { requireNotNull(it.at) }
            for ((i, a) in stops.withIndex()) for (b in stops.take(i) + origin) {
                require(kotlin.math.abs(a.x - b.x) >= .28f || kotlin.math.abs(a.y - b.y) >= .38f ||
                    (b == origin && (kotlin.math.abs(a.x - b.x) > .14f || kotlin.math.abs(a.y - b.y) > .19f)))
            }
        }
        val frames = if (board == Board.FILM) film(root, byId.keys) else emptyList()
        val reactions = if (board == Board.FILM) root.entriesOf("reactions") { it.asJsonObject.text() } else emptyMap()
        val ui = root.entriesOf("ui") { it.asJsonObject.text() }
        val required = when (board) {
            Board.STACK -> listOf("empty", "order", "short", "extra", "swap", "layer")
            Board.ROUTE -> listOf("empty", "order", "extra", "missing", "first", "last", "sequence", "both")
            Board.FILM -> listOf("back", "forward", "frame")
        }
        require(ui.keys.containsAll(required + listOf("how", "submit")))
        ui.forEach { (key, text) ->
            val field = when {
                board == Board.STACK && key in setOf("extra", "short") -> "{n}"
                key in setOf("swap", "extra", "missing", "first", "last", "sequence") -> "{name}"
                else -> null
            }
            require(token.findAll(text["en"]).map { it.value }.toList() == listOfNotNull(field))
        }
        val steps = root.array("steps").map {
            val step = it.asJsonObject
            val cue = step.obj("cue").text()
            val accent = step.array("accent").map { word -> word.string() }.distinct()
            require(accent.isNotEmpty() && accent.all { word ->
                Regex("\\b${Regex.escape(word)}\\b").containsMatchIn(cue["en"])
            })
            val accepted = step.array("accepted").map { answer ->
                if (board == Board.FILM) listOf(answer.int().toString()) else answer.asJsonArray.map { v -> v.string() }
            }
            require(accepted.isNotEmpty() && accepted.distinct().size == accepted.size)
            val exclusive = step["exclusive"]?.asJsonArray?.map { key -> key.string() }?.toSet().orEmpty()
            if (step.has("exclusive")) {
                require(board == Board.ROUTE && exclusive.size == 2 && exclusive.all(byId::containsKey))
                require(accepted.all { a -> a.count { id -> id in exclusive } == 1 })
            }
            val start = if (board == Board.FILM) listOf(step["start"].int().toString()) else emptyList()
            val misses = if (board != Board.FILM) emptyList() else step.array("miss").mapIndexed { i, value ->
                require(value.isJsonNull == (listOf((i + 1).toString()) in accepted))
                if (value.isJsonNull) null else reactions.getValue(value.string())
            }
            require(misses.size == frames.size)
            BoardStep(step.str("speaker").also { id -> require(id in actors) }, SceneLine(cue, accent),
                step.obj("hint").text(), step.obj("success").text(), accepted, exclusive, start, misses)
        }
        require(steps.size == 3)
        val limit = if (board == Board.STACK) root["limit"].int().also { require(it in 1..3) } else items.size
        val base = if (board == Board.STACK) assets.str("base") else null
        val game = BoardRound(root.id(), root["round"].int().also { require(it > 0) }.toString(),
            root.obj("title").text(), root.str("level"), board, actors, hosts, mascot, assets.str("background"),
            base, byId, limit, ui, steps, frames, origin)
        require(game.files.all(identifier::matches) && game.files.distinct().size == game.files.size)
        require(steps.all { it.accepted.all(game::legal) && (it.start.isEmpty() || game.legal(it.start)) })
        return game
    }
}
