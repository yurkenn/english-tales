package com.yurken.englishtales.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Sihirli Kutu scenes that reuse the shared cast; the first one, the_magic_box, has been on Play for longer. */
private val NEW_SCENES = listOf("hide_and_seek", "magic_jumps", "wake_up_mimo")
private val PipPurple = Color(0xFF7B3FD0)
private val SceneBlue = Color(0xFF1F7AE0)
private val SnowBlue = Color(0xFF1C3F86)

/** One game the home page introduces. [launch] is the Play mode it opens: "wheel", "snow", "pip" or "scene:<id>". */
private class NewGame(val key: String, val color: Color, val title: Int, val pitch: Int, val unit: Int, val count: Int, val launch: String,
    val tried: Boolean, val picture: @Composable BoxScope.() -> Unit)

/**
 * The home page's "new games" shelf: big cards that say what each new game is and open it in one tap.
 * A card counts as tried once the game has a saved result or checkpoint, and the shelf leaves the page when all are tried.
 */
@Composable
internal fun NewGamesShowcase(owner: String, open: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val results = remember(owner) { SceneResults(context, owner) }
    val pipTried = remember(owner) { PipResults(context, owner).best() != null }
    val snowTried = remember(owner) { SnowResults(context, owner).best() != null }
    val wheelTried = remember(owner) { WheelResults(context, owner).best() != null }
    val climbs by produceState<Int?>(null) {
        value = withContext(Dispatchers.IO) {
            SnowLadders.parse(context.assets.open("ladders/snow.json").bufferedReader().use { it.readText() }).stages.values.sumOf { it.size }
        }
    }
    val scenes by produceState<List<Pair<SceneEpisode, SceneArt>>?>(null, owner) {
        value = withContext(Dispatchers.IO) {
            with(context.assets) {
                list("scenes").orEmpty().map { it.substringBefore('/') }.distinct().sorted().filter { "episode.json" in list("scenes/$it").orEmpty() }
                    .map { sceneEpisode(it) }.filter { it.video != null || it.id in NEW_SCENES }.sortedBy { it.order }
                    .map { it to sceneArt(it, thumbnail = true) }
            }
        }
    }
    val loaded = scenes ?: return
    val climbCount = climbs ?: return
    fun played(episode: SceneEpisode) = results.best(episode) != null || results.resume(episode) != null
    // Each card opens the first episode of its group the learner has not finished yet.
    fun group(list: List<Pair<SceneEpisode, SceneArt>>) =
        list.firstOrNull { (results.best(it.first) ?: 0) < 3 } ?: list.firstOrNull()
    val videos = loaded.filter { it.first.video != null }
    val sprites = loaded.filter { it.first.video == null }
    val games = buildList {
        // The letter wheel is the newest, so it leads while it is untried.
        add(NewGame("wheel", WheelBlue, R.string.new_game_wheel_title, R.string.new_game_wheel_pitch, R.string.new_game_letters, 26, "wheel", wheelTried) {
            WheelArt(Modifier.fillMaxSize(), 64.dp)
        })
        add(NewGame("snow", SnowBlue, R.string.new_game_snow_title, R.string.new_game_snow_pitch, R.string.new_game_climbs, climbCount, "snow", snowTried) {
            val clock = rememberSnowClock()
            SnowBackdrop(Modifier.fillMaxSize(), clock) { 0f }
            TalesMascot(MascotMood.Idle, Modifier.size(76.dp).align(Alignment.BottomCenter).padding(bottom = 8.dp))
            SnowFall(Modifier.fillMaxSize(), clock)
        })
        add(NewGame("pip", PipPurple, R.string.new_game_pip_title, R.string.new_game_pip_pitch, R.string.new_game_sentences, PipMistakes.all.size, "pip", pipTried) {
            Image(painterResource(R.drawable.mascot_wave_friends), null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        })
        group(videos)?.let { (episode, art) ->
            add(NewGame("tali_pip", TaleOrange, R.string.new_game_videos_title, R.string.new_game_videos_pitch, R.string.new_game_episodes, videos.size,
                "scene:${episode.id}", videos.any { played(it.first) }) {
                VideoStill(art.getValue(episode.video!!.cover), Modifier.fillMaxSize())
            })
        }
        group(sprites)?.let { (episode, art) ->
            add(NewGame("magic_box", SceneBlue, R.string.new_game_scenes_title, R.string.new_game_scenes_pitch, R.string.new_game_scenes, sprites.size,
                "scene:${episode.id}", sprites.any { played(it.first) }) {
                SceneStage(episode.nodes.getValue(episode.start), art, Modifier.fillMaxSize())
            })
        }
    }
    if (games.all { it.tried }) return
    // Untried games lead; a tried one stays on the shelf without its "new" ribbon.
    val ordered = games.sortedBy { it.tried }
    Column(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.new_games_title), Modifier.padding(horizontal = 16.dp).semantics { heading() }, fontFamily = TaleDisplay,
            color = TaleInk, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 26.sp)
        Text(stringResource(R.string.new_games_subtitle), Modifier.padding(horizontal = 16.dp), color = TaleMuted,
            fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp, 10.dp).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (game in ordered) NewGameCard(game) { open(game.launch) }
        }
    }
}

@Composable
private fun NewRibbon() {
    Text(stringResource(R.string.new_badge).uppercase(AppLanguage.locale(LocalContext.current)), Modifier.background(TaleYellow, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        color = TaleOnYellow, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
}

@Composable
private fun NewGameCard(game: NewGame, open: () -> Unit) {
    ChunkyBox(game.color, Modifier.width(272.dp).fillMaxHeight().testTag("new_game_${game.key}"), onClick = open) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .18f))) {
                game.picture(this)
                if (!game.tried) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { NewRibbon() }
            }
            Text(stringResource(game.title), color = Color.White, fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp, lineHeight = 23.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(game.pitch), Modifier.weight(1f, fill = true), color = Color.White.copy(alpha = .92f),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (game.tried) R.string.new_game_again else R.string.new_game_try), Modifier.background(Color.White, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp), color = game.color, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold)
                Text(stringResource(game.unit, game.count), color = Color.White.copy(alpha = .85f), fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
