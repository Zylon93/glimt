package se.pontus.glimt

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.produceState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ENTRY = "entry"
        private const val EXTRA_RESUME = "resume"

        /** [resume] = fortsätt där man slutade (om det finns en sparad position). */
        fun intent(context: Context, e: Entry, resume: Boolean = true): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_ENTRY, Store.entryToJson(e).toString())
                .putExtra(EXTRA_RESUME, resume)
    }

    private lateinit var prefs: Prefs
    private lateinit var player: ExoPlayer
    private lateinit var entry: Entry
    private lateinit var baseItem: MediaItem
    private lateinit var query: SubQuery

    // ---- Tillstånd som gränssnittet läser ----
    private var title by mutableStateOf("")
    private var subtitleLine by mutableStateOf<String?>(null)
    private var position by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var playing by mutableStateOf(false)
    private var buffering by mutableStateOf(true)
    private var badges by mutableStateOf<List<String>>(emptyList())
    private var segments by mutableStateOf<List<IntroDb.Segment>>(emptyList())
    private var episodes by mutableStateOf<List<Entry>>(emptyList())
    private var currentUrl by mutableStateOf("")

    // ---- Undertexter ----
    private var results: List<SubResult> = emptyList()
    private var searchJob: Job? = null
    private var extrasJob: Job? = null
    private var activeIndex = -1
    private var cues by mutableStateOf<List<Cue>>(emptyList())
    /** Undertextsynk i ms. Positivt = texten visas senare. */
    private var subOffset by mutableLongStateOf(0L)
    private var syncMode by mutableStateOf(false)

    // ---- Spolning: vänster/höger samlar ihop en måltid och spolar när man släpper ----
    private var scrubTarget by mutableStateOf<Long?>(null)
    private var scrubJob: Job? = null

    // ---- Nedräkning till nästa avsnitt ----
    private var countdownCancelledFor by mutableStateOf<String?>(null)
    private var countdownLeft by mutableStateOf(10)

    // ---- Sovtimer ----
    /** Tid då uppspelningen ska stoppas, eller null. */
    private var sleepAt by mutableStateOf<Long?>(null)
    /** Stoppa när det här avsnittet/filmen är slut i stället för att gå vidare. */
    private var sleepAfterThis by mutableStateOf(false)
    private val autoSkipped = HashSet<String>()

    // ---- Liten tidslinje när man spolar med menyn dold ----
    private var seekHudAt by mutableLongStateOf(0L)
    private var seekHud by mutableStateOf(false)

    // ---- Live-TV ----
    private val isLive get() = ::entry.isInitialized && entry.kind == Kind.LIVE
    private var liveMode by mutableStateOf(false)
    private var channels by mutableStateOf<List<Entry>>(emptyList())
    private var epg by mutableStateOf<List<Xtream.Program>>(emptyList())
    private var epgJob: Job? = null
    private var liveRetries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Store.init(this)
        prefs = Prefs(this)
        val json = intent.getStringExtra(EXTRA_ENTRY) ?: return finish()
        val first = Store.entryFromJson(JSONObject(json))
        File(cacheDir, "subs").deleteRecursively()

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Live-strömmar avbryts ibland – försök igen några gånger innan felet visas
                if (isLive && liveRetries < 3) {
                    liveRetries++
                    lifecycleScope.launch {
                        delay(1500)
                        player.prepare()
                        player.playWhenReady = true
                    }
                    return
                }
                // Film/avsnitt: prova en annan version (t.ex. HD i stället för 4K) från en annan kategori
                if (!isLive) {
                    val alt = alternativeVersion()
                    if (alt != null) {
                        triedUrls += alt.url
                        toast("Strömmen fungerade inte – provar en annan version")
                        val pos = player.currentPosition
                        loadEntry(alt, resume = false)
                        if (pos > 5_000) player.seekTo(pos)
                        return
                    }
                }
                toast("Uppspelningsfel: ${error.errorCodeName}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                // Hackar strömmen (buffrar om flera gånger på kort tid): erbjud en annan version
                if (state == Player.STATE_READY) everReady = true
                if (state == Player.STATE_BUFFERING && everReady && !isLive) {
                    val now = System.currentTimeMillis()
                    stalls.removeAll { now - it > 120_000 }
                    stalls += now
                    if (stalls.size >= 3 && stutterOffer == null && now - stutterOfferedAt > 300_000) {
                        findAlternative()?.let { stutterOffer = it; stutterOfferedAt = now }
                    }
                }
                if (state == Player.STATE_READY) updateBadges()
                if (state == Player.STATE_ENDED) onEnded()
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateBadges()
            }
        })

        // Skärmtid i barnprofil: räkna uppspelad tid och stäng när dagens tid är slut
        if (Store.profile.value.kids) {
            if (Store.screenTimeUp()) {
                toast("Skärmtiden är slut för idag")
                finish()
                return
            }
            lifecycleScope.launch {
                while (true) {
                    delay(30_000)
                    if (player.isPlaying) Store.addUsage(30_000)
                    if (Store.screenTimeUp()) {
                        player.pause()
                        toast("Skärmtiden är slut för idag")
                        finish()
                        break
                    }
                }
            }
        }
        setContent {
            GlimtTheme { PlayerScreen() }
        }
        loadEntry(first, intent.getBooleanExtra(EXTRA_RESUME, true))
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized && ::entry.isInitialized) {
            saveProgress()
            player.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::player.isInitialized) player.release()
    }

    // ---------------------------------------------------------------- Uppspelning

    /** Kanalen man tittade på innan – vänster på fjärren hoppar tillbaka. */
    private var previousChannel: Entry? = null
    /** Versioner som redan provats för den här titeln. */
    private val triedUrls = HashSet<String>()

    private fun normalize(t: String) = displayTitle(t).lowercase().filter { it.isLetterOrDigit() }

    /** Kanallistan i live-TV (OK öppnar den). */
    private var channelPanel by mutableStateOf(false)
    private var everReady = false
    private val stalls = ArrayList<Long>()
    private var stutterOffer by mutableStateOf<Entry?>(null)
    private var stutterOfferedAt = 0L

    private fun alternativeVersion(): Entry? {
        triedUrls += entry.url
        return findAlternative()
    }

    /** Samma film i en annan kategori som inte provats än. */
    private fun findAlternative(): Entry? {
        val lib = Current.library ?: return null
        val e = entry
        return when (e.kind) {
            Kind.MOVIE -> {
                val key = normalize(e.title)
                if (key.length < 2) return null
                lib.movies.values.asSequence().flatten()
                    .firstOrNull { it.url !in triedUrls && normalize(it.title) == key && (e.year == 0 || it.year == 0 || it.year == e.year) }
            }
            else -> null
        }
    }

    private fun loadEntry(e: Entry, resume: Boolean) {
        if (::entry.isInitialized) {
            saveProgress()
            if (entry.kind == Kind.LIVE && e.kind == Kind.LIVE && entry.url != e.url) previousChannel = entry
            if (normalize(entry.title) != normalize(e.title)) triedUrls.clear()
        }
        everReady = false
        stalls.clear()
        stutterOffer = null
        entry = e
        currentUrl = e.url
        query = Subtitles.queryFor(e.title, e.series, e.season, e.episode)
        results = emptyList()
        activeIndex = -1
        cues = emptyList()
        syncMode = false
        segments = emptyList()
        badges = emptyList()
        searchJob?.cancel()
        title = if (e.kind == Kind.EPISODE && e.series != null) displayTitle(e.series) else displayTitle(e.title)
        subtitleLine = if (e.kind == Kind.EPISODE && e.season > 0) "S%02d E%02d · %s".format(e.season, e.episode, e.title) else null

        baseItem = MediaItem.Builder()
            .setUri(e.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(e.title).build())
            .build()
        // Ljudspråk och undertext som valts tidigare för samma serie
        val seriesPref = Store.seriesPref(e)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage(prefs.subLang)
            .setPreferredAudioLanguage(seriesPref?.audio ?: prefs.audioLang.ifBlank { null })
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        countdownCancelledFor = null
        scrubTarget = null
        liveMode = e.kind == Kind.LIVE
        liveRetries = 0
        if (liveMode) {
            loadLive(e)
            return
        }
        val saved = if (resume) Store.progressFor(e.url) else null
        if (saved != null && saved.position > 30_000) {
            player.setMediaItem(baseItem, saved.position)
        } else {
            player.setMediaItem(baseItem)
        }
        player.prepare()
        player.playWhenReady = true

        if (prefs.autoSubs && seriesPref?.subsOff != true) startSearch(auto = true)
        loadExtras()
    }

    /** Hämtar seriens avsnitt (för nästa/föregående) och tidsstämplar från TheIntroDB. */
    private fun loadExtras() {
        extrasJob?.cancel()
        val e = entry
        extrasJob = lifecycleScope.launch {
            val acc = Repo.account
            val id = e.xtreamId
            var details: Details? = null
            if (acc != null && id != null) {
                if (e.kind == Kind.MOVIE) {
                    details = runCatching { Xtream.vodInfo(acc, id) }.getOrNull()
                } else {
                    val s = Series(e.series ?: e.title, e.group, e.logo, emptyList(), id)
                    val r = runCatching { Xtream.seriesInfo(acc, s) }.getOrNull()
                    if (r != null) {
                        details = r.first
                        episodes = r.second
                    }
                }
            } else if (e.kind == Kind.EPISODE) {
                val lib = (Repo.state.value as? LoadState.Ready)?.library
                episodes = lib?.allSeries?.firstOrNull { it.name == e.series && it.group == e.group }?.episodes.orEmpty()
            }
            if (details?.tmdbId == null && details?.imdbId == null) return@launch
            // Vänta tills längden är känd – TheIntroDB matchar då rätt version bättre
            var waited = 0
            while (duration <= 0 && waited < 40) {
                delay(500)
                waited++
            }
            val isEp = e.kind == Kind.EPISODE && e.season > 0
            segments = IntroDb.fetch(
                details?.tmdbId,
                details?.imdbId,
                if (isEp) e.season else null,
                if (isEp) e.episode else null,
                duration.takeIf { it > 0 },
            )
        }
    }

    /** Nästa avsnitt, eller nästa kanal (runt) i live-TV. */
    private fun nextEpisode(): Entry? {
        if (liveMode) {
            val i = channels.indexOfFirst { it.url == currentUrl }
            return if (i >= 0 && channels.size > 1) channels[(i + 1) % channels.size] else null
        }
        val i = episodes.indexOfFirst { it.url == currentUrl }
        return if (i >= 0) episodes.getOrNull(i + 1) else null
    }

    private fun previousEpisode(): Entry? {
        if (liveMode) {
            val i = channels.indexOfFirst { it.url == currentUrl }
            return if (i >= 0 && channels.size > 1) channels[(i - 1 + channels.size) % channels.size] else null
        }
        val i = episodes.indexOfFirst { it.url == currentUrl }
        return if (i > 0) episodes[i - 1] else null
    }

    /** Startar en kanal: ingen återupptagning, inga nedladdade undertexter, tablå i stället. */
    private fun loadLive(e: Entry) {
        Store.channelWatched(e)
        player.setMediaItem(baseItem)
        player.prepare()
        player.playWhenReady = true
        title = e.title
        subtitleLine = null
        extrasJob?.cancel()
        // Kanallistan för upp/ner: favoriter om kanalen är en favorit och inte finns i kategorin
        val inGroup = Current.library?.live?.get(e.group).orEmpty()
        val favs = Store.favChannels.value
        channels = when {
            inGroup.any { it.url == e.url } -> inGroup
            favs.any { it.url == e.url } -> favs
            else -> listOf(e)
        }
        epg = emptyList()
        epgJob?.cancel()
        epgJob = lifecycleScope.launch {
            val acc = Repo.account ?: return@launch
            val id = e.xtreamId ?: return@launch
            while (true) {
                epg = runCatching { Xtream.shortEpg(acc, id) }.getOrDefault(emptyList())
                subtitleLine = epg.firstOrNull { it.start <= System.currentTimeMillis() }?.title
                delay(60_000)
            }
        }
    }

    private fun onEnded() {
        if (liveMode) {
            // En live-ström ska inte ta slut – starta om den
            player.prepare()
            player.playWhenReady = true
            return
        }
        val next = if (sleepAfterThis) null else nextEpisode()
        if (sleepAfterThis) toast("Sovtimern: stannar efter det här. God natt!")
        if (next != null) {
            loadEntry(next, resume = false) // sparar det här avsnittet som färdigsett
        } else {
            saveProgress()
            finish()
        }
    }

    /**
     * Färdigsett = slutet nått, mindre än 7 % kvar, eller inne i eftertexterna enligt TheIntroDB.
     * Då hamnar nästa avsnitt under "Fortsätt titta".
     */
    private fun saveProgress() {
        val d = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        val ended = player.playbackState == Player.STATE_ENDED
        val pos = if (ended) d else player.currentPosition
        val creditsStart = segments.firstOrNull { it.type == IntroDb.Type.CREDITS }?.start
        val finished = ended ||
            (d > 0 && pos > d * 0.93) ||
            (creditsStart != null && creditsStart > 60_000 && pos >= creditsStart)
        Store.saveProgress(entry, pos, d, finished, if (entry.kind == Kind.EPISODE) nextEpisode() else null)
    }

    private fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun seekBy(ms: Long) {
        val d = duration
        val target = (player.currentPosition + ms).coerceAtLeast(0L)
        player.seekTo(if (d > 0) target.coerceAtMost(d - 1000) else target)
        position = player.currentPosition
    }

    /** Spolar i steg som blir större ju längre knappen hålls inne (10 s → 30 s → 60 s). */
    private fun scrub(direction: Int, repeat: Int) {
        val step = when {
            repeat > 20 -> 60_000L
            repeat > 6 -> 30_000L
            else -> 10_000L
        }
        val d = duration
        var t = (scrubTarget ?: player.currentPosition) + direction * step
        t = t.coerceAtLeast(0L)
        if (d > 0) t = t.coerceAtMost(d - 1000)
        scrubTarget = t
        scrubJob?.cancel()
        scrubJob = lifecycleScope.launch {
            delay(650)
            player.seekTo(t)
            position = t
            scrubTarget = null
        }
    }

    /** Visa nedräkning till nästa avsnitt: under eftertexterna, eller de sista 25 sekunderna. */
    private fun countdownActive(): Boolean {
        val next = nextEpisode() ?: return false
        if (sleepAfterThis || countdownCancelledFor == currentUrl || duration <= 0 || scrubTarget != null) return false
        val credits = segments.firstOrNull { it.type == IntroDb.Type.CREDITS }
        return if (credits != null) position >= credits.start && next.url.isNotEmpty()
        else duration - position in 1..25_000
    }

    private fun activeSegment(): IntroDb.Segment? {
        val pos = position
        return segments.firstOrNull { s ->
            s.type != IntroDb.Type.PREVIEW && pos >= s.start && pos < (s.end ?: duration) - 1500
        }
    }

    private fun skip(s: IntroDb.Segment) {
        if (s.type == IntroDb.Type.CREDITS) {
            val next = nextEpisode()
            if (next != null) {
                loadEntry(next, resume = false)
            } else {
                saveProgress()
                finish()
            }
        } else {
            player.seekTo(s.end ?: duration)
        }
    }

    private fun skipLabel(s: IntroDb.Segment): String = when (s.type) {
        IntroDb.Type.INTRO -> "Hoppa över intro"
        IntroDb.Type.RECAP -> "Hoppa över återblick"
        IntroDb.Type.CREDITS -> if (nextEpisode() != null) "Nästa avsnitt  ▶" else "Hoppa över eftertexter"
        IntroDb.Type.PREVIEW -> "Hoppa över"
    }

    private fun updateBadges() {
        val list = ArrayList<String>()
        val v = player.videoFormat
        val h = player.videoSize.height.takeIf { it > 0 } ?: v?.height ?: 0
        if (h > 0) list += when {
            h >= 2000 -> "4K"
            h >= 1000 -> "FHD"
            h >= 700 -> "HD"
            else -> "SD"
        }
        when (v?.sampleMimeType) {
            MimeTypes.VIDEO_H264 -> list += "H.264"
            MimeTypes.VIDEO_H265 -> list += "HEVC"
            MimeTypes.VIDEO_AV1 -> list += "AV1"
            MimeTypes.VIDEO_VP9 -> list += "VP9"
        }
        when (player.audioFormat?.channelCount) {
            8 -> list += "7.1"
            6 -> list += "5.1"
            2 -> list += "Stereo"
            1 -> list += "Mono"
        }
        badges = list
    }

    // ---------------------------------------------------------------- Gränssnitt

    @Composable
    private fun PlayerScreen() {
        var overlay by remember { mutableStateOf(true) }
        var lastKey by remember { mutableLongStateOf(0L) }
        val rootFocus = remember { FocusRequester() }
        val playFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            while (true) {
                position = player.currentPosition
                duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                delay(100)
            }
        }
        // Dölj kontrollerna efter 5 sekunder utan knapptryck när filmen spelar
        LaunchedEffect(overlay, lastKey, playing) {
            if (overlay && playing) {
                delay(5_000)
                overlay = false
            }
        }
        LaunchedEffect(overlay) {
            runCatching { if (overlay) playFocus.requestFocus() else rootFocus.requestFocus() }
        }
        BackHandler(enabled = overlay || syncMode) {
            if (syncMode) syncMode = false else overlay = false
        }
        LaunchedEffect(channelPanel) {
            if (!channelPanel) runCatching { if (overlay) playFocus.requestFocus() else rootFocus.requestFocus() }
        }
        LaunchedEffect(syncMode) {
            if (syncMode) runCatching { rootFocus.requestFocus() } else prefs.subOffset = subOffset
        }

        val segment = activeSegment()
        // Hoppa över intro/återblick automatiskt om det är påslaget
        val autoSkip by Store.autoSkipIntro.collectAsState()
        LaunchedEffect(segment?.start, currentUrl, autoSkip) {
            val s = segment ?: return@LaunchedEffect
            if (!autoSkip || s.type == IntroDb.Type.CREDITS) return@LaunchedEffect
            val key = "$currentUrl@${s.start}"
            if (key in autoSkipped) return@LaunchedEffect
            autoSkipped += key
            toast(if (s.type == IntroDb.Type.INTRO) "Hoppar över intro" else "Hoppar över återblick")
            skip(s)
        }
        // Sovtimer
        LaunchedEffect(sleepAt) {
            val at = sleepAt ?: return@LaunchedEffect
            while (System.currentTimeMillis() < at) delay(5_000)
            sleepAt = null
            player.pause()
            toast("Sovtimern stoppade uppspelningen. God natt!")
            delay(1500)
            finish()
        }
        LaunchedEffect(seekHudAt) {
            if (seekHudAt == 0L) return@LaunchedEffect
            seekHud = true
            delay(2000)
            seekHud = false
        }
        val countdown = countdownActive()
        // Räkna ner 10 sekunder och starta sedan nästa avsnitt
        LaunchedEffect(countdown, currentUrl) {
            if (!countdown) return@LaunchedEffect
            for (n in 10 downTo 1) {
                countdownLeft = n
                delay(1000)
            }
            nextEpisode()?.let { loadEntry(it, resume = false) }
        }
        BackHandler(enabled = countdown && !overlay) { countdownCancelledFor = currentUrl }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    lastKey = System.currentTimeMillis()
                    val code = ev.nativeKeyEvent.keyCode
                    when {
                        code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); true }
                        code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_CAPTIONS -> { showSubtitleMenu(); true }
                        stutterOffer != null && !overlay && (ev.key == Key.DirectionCenter || ev.key == Key.Enter) -> {
                            val alt = stutterOffer!!
                            stutterOffer = null
                            triedUrls += entry.url
                            triedUrls += alt.url
                            val pos = player.currentPosition
                            loadEntry(alt, resume = false)
                            if (pos > 5_000) player.seekTo(pos)
                            true
                        }
                        syncMode -> {
                            when (ev.key) {
                                Key.DirectionLeft -> subOffset -= 100
                                Key.DirectionRight -> subOffset += 100
                                Key.DirectionUp -> subOffset += 500
                                Key.DirectionDown -> subOffset -= 500
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> syncMode = false
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        }
                        channelPanel -> false // fokusnavigering i kanallistan
                        overlay -> false // vanlig fokusnavigering bland knapparna
                        ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter -> {
                            val next = nextEpisode()
                            when {
                                countdown && next != null -> loadEntry(next, resume = false)
                                segment != null -> skip(segment)
                                liveMode && channels.size > 1 -> channelPanel = true
                                else -> overlay = true
                            }
                            true
                        }
                        liveMode && ev.key == Key.DirectionUp -> { nextEpisode()?.let { loadEntry(it, resume = false) }; true }
                        liveMode && ev.key == Key.DirectionDown -> { previousEpisode()?.let { loadEntry(it, resume = false) }; true }
                        liveMode && (ev.key == Key.DirectionLeft || code == KeyEvent.KEYCODE_LAST_CHANNEL || code == KeyEvent.KEYCODE_0) && previousChannel != null -> {
                            val p = previousChannel!!
                            toast("Förra kanalen: ${p.title}")
                            loadEntry(p, resume = false)
                            true
                        }
                        liveMode && code == KeyEvent.KEYCODE_CHANNEL_UP -> { nextEpisode()?.let { loadEntry(it, resume = false) }; true }
                        liveMode && code == KeyEvent.KEYCODE_CHANNEL_DOWN -> { previousEpisode()?.let { loadEntry(it, resume = false) }; true }
                        liveMode && (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight) -> { overlay = true; true }
                        // Spola utan att menyn kommer upp – bara en liten tidslinje visas en stund
                        ev.key == Key.DirectionLeft -> { scrub(-1, ev.nativeKeyEvent.repeatCount); seekHudAt = System.currentTimeMillis(); true }
                        ev.key == Key.DirectionRight -> { scrub(1, ev.nativeKeyEvent.repeatCount); seekHudAt = System.currentTimeMillis(); true }
                        ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> { overlay = true; true }
                        else -> false
                    }
                }
                .focusRequester(rootFocus)
                .focusable()
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = this@PlayerActivity.player
                        setKeepContentOnPlayerReset(true)
                        // Inbyggda undertexter i samma storlek och stil som de nedladdade
                        subtitleView?.apply {
                            val bgA = (Prefs.SUB_BG_ALPHA[prefs.subBg.coerceIn(0, 2)] * 255).toInt()
                            setStyle(
                                androidx.media3.ui.CaptionStyleCompat(
                                    android.graphics.Color.WHITE,
                                    android.graphics.Color.argb(bgA, 0, 0, 0),
                                    android.graphics.Color.TRANSPARENT,
                                    androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                    android.graphics.Color.BLACK,
                                    null,
                                )
                            )
                            setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * listOf(0.8f, 1f, 1.25f, 1.5f)[prefs.subSize.coerceIn(0, 3)])
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (buffering) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(56.dp))
            }
            // Egen undertextvisning (så att synken kan justeras direkt)
            val line = if (cues.isEmpty()) null else Srt.at(cues, position, subOffset)
            if (line != null) {
                Text(
                    line,
                    color = Color.White,
                    fontSize = Prefs.SUB_SP[prefs.subSize.coerceIn(0, 3)].sp,
                    lineHeight = (Prefs.SUB_SP[prefs.subSize.coerceIn(0, 3)] * 1.27f).sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = androidx.compose.ui.text.TextStyle(
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black, Offset(2f, 2f), 6f)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 80.dp, end = 80.dp, bottom = if (overlay) 230.dp else 56.dp)
                        .background(Color.Black.copy(alpha = Prefs.SUB_BG_ALPHA[prefs.subBg.coerceIn(0, 2)]), RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            if (syncMode) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 40.dp)
                        .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 28.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Undertextsynk: " + offsetLabel(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "◀ ▶ 0,1 s   ▲ ▼ 0,5 s   OK = klar\nTexten före ljudet? Tryck ▶ så visas den senare.",
                        color = TextBright,
                        fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            if (overlay && !syncMode) Controls(playFocus)
            if (!overlay && !syncMode && !liveMode && seekHud) SeekHud(Modifier.align(Alignment.BottomCenter))
            if (channelPanel) ChannelPanel(Modifier.align(Alignment.CenterStart))
            stutterOffer?.let { alt ->
                LaunchedEffect(alt) { delay(15_000); stutterOffer = null }
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(40.dp)
                        .background(Color(0xE6211F26), RoundedCornerShape(20.dp))
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                ) {
                    Text("Hackar det?", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tryck OK för att prova en annan version", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
                    Text(alt.group, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, maxLines = 1)
                }
            }
            if (countdown) {
                NextEpisodeCard(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (overlay) 210.dp else 60.dp))
            } else if (segment != null) {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (overlay) 210.dp else 60.dp)) {
                    PillButton(skipLabel(segment), primary = !overlay) { skip(segment) }
                }
            }
        }
    }

    @Composable
    private fun Controls(playFocus: FocusRequester) {
        val next = nextEpisode()
        val prev = previousEpisode()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(170.dp).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))))
            Box(Modifier.fillMaxWidth().height(300.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))

            Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 36.dp)) {
                Text(title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                subtitleLine?.let { Text(it, color = TextBright, fontSize = 16.sp) }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                badges.forEach { b ->
                    Text(
                        b,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 30.dp)) {
                if (liveMode) {
                    LiveInfo()
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        if (duration > 0) Text("−" + fmt(duration - position), color = Color.White, fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    SeekBar()
                    Spacer(Modifier.height(6.dp))
                    Text(fmt(position), color = Color.White, fontSize = 16.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (prev != null) RoundButton(onClick = { loadEntry(prev, resume = false) }) { c -> Ic(Icons.Rounded.SkipPrevious, c) }
                    if (!liveMode) RoundButton(onClick = { seekBy(-10_000) }) { c -> Ic(Icons.Rounded.Replay10, c) }
                    RoundButton(size = 78.dp, focusRequester = playFocus, onClick = { togglePlay() }) { c ->
                        Ic(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, c, 40.dp)
                    }
                    if (!liveMode) RoundButton(onClick = { seekBy(10_000) }) { c -> Ic(Icons.Rounded.Forward10, c) }
                    if (next != null) RoundButton(onClick = { loadEntry(next, resume = false) }) { c -> Ic(Icons.Rounded.SkipNext, c) }
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Row {
                            RoundButton(onClick = { showSubtitleMenu() }) { c -> Ic(Icons.Rounded.Subtitles, c) }
                            RoundButton(onClick = { showAudioMenu() }) { c -> Ic(Icons.Rounded.Audiotrack, c) }
                            RoundButton(onClick = { showSleepMenu() }) { c -> Ic(Icons.Rounded.Bedtime, c) }
                        }
                        val sa = sleepAt
                        if (sa != null || sleepAfterThis) {
                            Text(
                                if (sleepAfterThis) "Sovtimer: efter det här"
                                else "Sovtimer: ${((sa!! - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min",
                                color = Accent,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(top = 6.dp, end = 8.dp),
                            )
                        }
                        if (duration > 0) {
                            val ends = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() + duration - position))
                            Text("Slutar $ends", color = TextBright, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp, end = 8.dp))
                        }
                    }
                }
            }
        }
    }

    /** Live: LIVE-märke, programmet som går nu med förlopp, och vad som kommer sedan. */
    @Composable
    private fun LiveInfo() {
        val now = System.currentTimeMillis() + (position * 0) // läs position så att raden uppdateras
        val current = epg.firstOrNull { it.start <= now && it.end > now }
        val upcoming = epg.firstOrNull { it.start > now }
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "LIVE",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Color(0xFFE5484D), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
            )
            Spacer(Modifier.width(14.dp))
            if (current != null) {
                Text("${hm.format(Date(current.start))}–${hm.format(Date(current.end))}  ${current.title}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            } else {
                Text("Ingen tablå för den här kanalen", color = Muted, fontSize = 16.sp)
            }
        }
        if (current != null) {
            Spacer(Modifier.height(10.dp))
            val f = ((now - current.start).toFloat() / (current.end - current.start)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(f).height(5.dp).background(AccentBrush, RoundedCornerShape(3.dp)))
            }
            if (current.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(current.description, color = TextBright, fontSize = 14.sp, maxLines = 2)
            }
        }
        if (upcoming != null) {
            Spacer(Modifier.height(6.dp))
            Text("Sedan ${hm.format(Date(upcoming.start))}  ${upcoming.title}", color = Muted, fontSize = 15.sp, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Text("Upp/ner byter kanal när menyn är dold", color = Muted, fontSize = 13.sp)
    }

    /** Tidslinje. Står fokus på den spolar vänster/höger 10 sekunder. */
    @Composable
    private fun SeekBar() {
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        val shown = scrubTarget ?: position
        val fraction = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> { scrub(-1, ev.nativeKeyEvent.repeatCount); true }
                        Key.DirectionRight -> { scrub(1, ev.nativeKeyEvent.repeatCount); true }
                        Key.DirectionCenter, Key.Enter -> { togglePlay(); true }
                        else -> false
                    }
                }
                .focusable(interactionSource = source),
            contentAlignment = Alignment.CenterStart,
        ) {
            val barHeight = if (focused) 8.dp else 5.dp
            Box(Modifier.fillMaxWidth().height(barHeight).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(fraction).height(barHeight).background(AccentBrush, RoundedCornerShape(4.dp)))
            // Markera intro/eftertexter på tidslinjen
            if (duration > 0) {
                Canvas(Modifier.fillMaxWidth().height(barHeight)) {
                    segments.filter { it.type != IntroDb.Type.PREVIEW }.forEach { s ->
                        val x0 = size.width * (s.start.toFloat() / duration)
                        val x1 = size.width * (((s.end ?: duration).toFloat()) / duration)
                        drawRect(Color.White.copy(alpha = 0.35f), topLeft = Offset(x0, 0f), size = Size((x1 - x0).coerceAtLeast(2f), size.height))
                    }
                }
            }
            Box(Modifier.fillMaxWidth(fraction).height(24.dp), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .offset(x = 9.dp)
                        .size(if (focused) 20.dp else 14.dp)
                        .background(Color.White, CircleShape)
                )
                // Bubbla med tiden man spolar till
                val target = scrubTarget
                if (target != null) {
                    val diff = (target - position) / 1000
                    Text(
                        fmt(target) + "  (" + (if (diff >= 0) "+" else "−") + fmt(kotlin.math.abs(diff) * 1000) + ")",
                        color = OnAccent,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .offset(x = 40.dp, y = (-38).dp)
                            .wrapContentWidth(unbounded = true)
                            .background(Color.White, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }

    /** Diskret tidslinje längst ner medan man spolar med menyn dold. */
    @Composable
    private fun SeekHud(modifier: Modifier) {
        val shown = scrubTarget ?: position
        val fraction = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
        Column(
            modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val target = scrubTarget
                Text(fmt(shown), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (target != null) {
                    val diff = (target - position) / 1000
                    Spacer(Modifier.width(12.dp))
                    Text(
                        (if (diff >= 0) "+" else "−") + fmt(kotlin.math.abs(diff) * 1000),
                        color = OnAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (duration > 0) Text("−" + fmt(duration - shown), color = TextBright, fontSize = 16.sp)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(fraction).height(5.dp).background(Accent, RoundedCornerShape(3.dp)))
            }
        }
    }

    /** "Nästa avsnitt om 8 s" med förloppsring. OK = spela nu, Tillbaka = avbryt. */
    @Composable
    private fun NextEpisodeCard(modifier: Modifier) {
        val next = nextEpisode() ?: return
        Column(
            modifier
                .width(380.dp)
                .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(18.dp))
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = { countdownLeft / 10f },
                        color = Accent,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        strokeWidth = 4.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Text("$countdownLeft", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Nästa avsnitt", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        (if (next.season > 0) "S%02d E%02d · ".format(next.season, next.episode) else "") + next.title,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("OK = spela nu   ·   Tillbaka = avbryt", color = TextBright, fontSize = 13.sp)
        }
    }

    @Composable
    private fun RoundButton(
        size: Dp = 56.dp,
        focusRequester: FocusRequester? = null,
        onClick: () -> Unit,
        content: @Composable (Color) -> Unit,
    ) {
        val base = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
        FocusBox(onClick = onClick, modifier = base.padding(horizontal = 7.dp).size(size), shape = CircleShape, scale = 1.1f) { focused ->
            Box(
                Modifier.fillMaxSize().background(if (focused) Color.White else Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { content(if (focused) Color.Black else Color.White) }
        }
    }

    @Composable
    private fun Ic(icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, size: Dp = 28.dp) =
        Icon(icon, contentDescription = null, tint = c, modifier = Modifier.size(size))

    @Composable
    private fun PlayIcon(c: Color) = Canvas(Modifier.size(26.dp).offset(x = 2.dp)) {
        val p = Path().apply {
            moveTo(size.width * 0.15f, 0f)
            lineTo(size.width, size.height / 2)
            lineTo(size.width * 0.15f, size.height)
            close()
        }
        drawPath(p, c)
    }

    @Composable
    private fun PauseIcon(c: Color) = Canvas(Modifier.size(24.dp)) {
        val w = size.width * 0.3f
        drawRect(c, topLeft = Offset(size.width * 0.12f, 0f), size = Size(w, size.height))
        drawRect(c, topLeft = Offset(size.width * 0.58f, 0f), size = Size(w, size.height))
    }

    @Composable
    private fun SkipIcon(c: Color, forward: Boolean) = Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            if (forward) {
                moveTo(0f, 0f); lineTo(w * 0.75f, h / 2); lineTo(0f, h); close()
            } else {
                moveTo(w, 0f); lineTo(w * 0.25f, h / 2); lineTo(w, h); close()
            }
        }
        drawPath(p, c)
        val barX = if (forward) w * 0.78f else 0f
        drawRect(c, topLeft = Offset(barX, 0f), size = Size(w * 0.18f, h))
    }

    private fun fmt(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    // ---------------------------------------------------------------- Sovtimer

    private fun showSleepMenu() {
        val options = listOf<Pair<String, () -> Unit>>(
            ((if (sleepAt == null && !sleepAfterThis) "✓ " else "") + "Av") to { sleepAt = null; sleepAfterThis = false },
            "15 minuter" to { setSleep(15) },
            "30 minuter" to { setSleep(30) },
            "45 minuter" to { setSleep(45) },
            "60 minuter" to { setSleep(60) },
            "90 minuter" to { setSleep(90) },
            ((if (sleepAfterThis) "✓ " else "") + (if (entry.kind == Kind.EPISODE) "När avsnittet är slut" else "När filmen är slut")) to {
                sleepAt = null
                sleepAfterThis = true
            },
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Sovtimer")
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun setSleep(minutes: Int) {
        sleepAfterThis = false
        sleepAt = System.currentTimeMillis() + minutes * 60_000L
        toast("Stannar om $minutes minuter")
    }

    // ---------------------------------------------------------------- Ljudspår

    private fun showAudioMenu() {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val options = ArrayList<Pair<String, () -> Unit>>()
        groups.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val lang = f.language?.let { Locale(it).getDisplayLanguage(Locale("sv")).ifBlank { it } } ?: "Okänt språk"
                val ch = when (f.channelCount) { 8 -> " · 7.1"; 6 -> " · 5.1"; 2 -> " · Stereo"; else -> "" }
                val label = (f.label?.let { "$it – " } ?: "") + lang + ch
                val selected = g.isTrackSelected(i)
                options += ((if (selected) "✓ " else "") + label) to {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                        .build()
                    Store.setSeriesAudio(entry, f.language) // kom ihåg för resten av serien
                }
            }
        }
        if (options.isEmpty()) {
            toast("Inga andra ljudspår")
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Ljudspår")
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    // ---------------------------------------------------------------- Undertexter

    private fun langName(): String =
        Locale(prefs.subLang).getDisplayLanguage(Locale("sv")).ifBlank { prefs.subLang }

    private fun startSearch(auto: Boolean) {
        if (prefs.osKey.isBlank() && prefs.subdlKey.isBlank()) {
            if (!auto) toast("Lägg in en API-nyckel för OpenSubtitles eller SubDL under Inställningar")
            return
        }
        if (searchJob?.isActive == true) {
            if (!auto) toast("Söker redan…")
            return
        }
        val q = query
        searchJob = lifecycleScope.launch {
            if (!auto) toast("Söker ${langName()} undertext för \"${q.title}\"…")
            val (list, errors) = Subtitles.search(q, prefs.subLang, prefs.osKey, prefs.subdlKey)
            results = list
            when {
                list.isEmpty() -> {
                    val extra = if (errors.isEmpty()) "" else "\n" + errors.joinToString("\n")
                    toast("Hittade ingen ${langName()} undertext för \"${q.title}\"$extra")
                }
                auto -> applyResult(0)
                else -> showSubtitleMenu()
            }
        }
    }

    /**
     * Undertextmenyn visas alltid, även när inga undertexter hämtats: Av, filmens egna
     * (inbyggda) undertextspår, sök online, synk och de hittade undertexterna.
     */
    private fun showSubtitleMenu() {
        val textDisabled = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes
        val off = cues.isEmpty() && (textDisabled || player.currentTracks.groups.none { it.type == C.TRACK_TYPE_TEXT && it.isSelected })
        val options = ArrayList<Pair<String, () -> Unit>>()
        options += ((if (off) "✓ " else "") + "Av") to {
            setSubtitle(null)
            activeIndex = -1
            Store.setSeriesSubsOff(entry, true) // av för resten av serien
        }
        // Inbyggda undertextspår från leverantören
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val lang = f.language?.let { Locale(it).getDisplayLanguage(Locale("sv")).ifBlank { it } } ?: "Okänt språk"
                val selected = cues.isEmpty() && !textDisabled && g.isTrackSelected(i)
                options += ((if (selected) "✓ " else "") + "Inbyggd: " + (f.label?.let { "$it – " } ?: "") + lang) to {
                    cues = emptyList()
                    activeIndex = -1
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                        .build()
                    Store.setSeriesSubsOff(entry, false)
                }
            }
        }
        if (!liveMode) {
            options += (if (results.isEmpty()) "Sök ${langName()} undertext online" else "Sök igen online") to {
                results = emptyList()
                startSearch(auto = false)
            }
            if (cues.isNotEmpty()) options += "Justera synk (nu ${offsetLabel()})" to { syncMode = true }
            results.forEachIndexed { i, r -> options += ((if (i == activeIndex && cues.isNotEmpty()) "✓ " else "") + r.label) to { applyResult(i) } }
        }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Undertext – ${if (liveMode) title else query.title}")
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun applyResult(index: Int) {
        val r = results.getOrNull(index) ?: return
        val forUrl = currentUrl
        lifecycleScope.launch {
            try {
                val text = r.fetch()
                if (forUrl != currentUrl) return@launch
                val parsed = withContext(Dispatchers.Default) { Srt.parse(text) }
                if (parsed.isEmpty()) {
                    toast("Undertexten gick inte att läsa")
                    return@launch
                }
                setSubtitle(parsed)
                Store.setSeriesSubsOff(entry, false)
                activeIndex = index
                toast("Undertext: ${r.label}")
            } catch (e: Exception) {
                toast("Kunde inte hämta undertexten: ${e.message}")
            }
        }
    }

    /** Visar egna rader och stänger av inbäddade undertexter så att det inte blir dubbelt. */
    private fun setSubtitle(list: List<Cue>?) {
        cues = list.orEmpty()
        subOffset = prefs.subOffset
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    private fun offsetLabel(): String {
        val s = subOffset / 1000.0
        return (if (subOffset > 0) "+" else "") + String.format(Locale("sv", "SE"), "%.1f s", s)
    }

    /** Kanallistan till vänster: vad som går nu på varje kanal, OK byter. */
    @Composable
    private fun ChannelPanel(modifier: Modifier) {
        BackHandler { channelPanel = false }
        val list = channels
        val start = list.indexOfFirst { it.url == currentUrl }.coerceAtLeast(0)
        val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
        Column(
            modifier
                .fillMaxHeight()
                .width(520.dp)
                .background(Color(0xF20F0E13))
                .padding(start = 32.dp, end = 20.dp, top = 32.dp),
        ) {
            Text(list.firstOrNull()?.group ?: "Kanaler", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, maxLines = 1)
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.lazy.LazyColumn(
                state = state,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                itemsIndexed(list, key = { _, e -> e.url }) { i, e ->
                    val epgNow by produceState<String?>(null, e.url) {
                        val acc = Repo.account
                        val id = e.xtreamId
                        if (acc != null && id != null) {
                            val now = System.currentTimeMillis()
                            value = runCatching { Xtream.shortEpg(acc, id) }.getOrNull()
                                ?.firstOrNull { it.start <= now && it.end > now }
                                ?.let { "${hm.format(Date(it.start))}  ${it.title}" }
                        }
                    }
                    var focused by remember { mutableStateOf(false) }
                    val current = e.url == currentUrl
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .background(
                                when {
                                    focused -> Color.White
                                    current -> Color.White.copy(alpha = 0.12f)
                                    else -> Color.Transparent
                                },
                                RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                channelPanel = false
                                if (!current) loadEntry(e, resume = false)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", color = if (focused) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.5f), fontSize = 14.sp, modifier = Modifier.width(44.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.title, color = if (focused) Color.Black else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            epgNow?.let {
                                Text(it, color = if (focused) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
