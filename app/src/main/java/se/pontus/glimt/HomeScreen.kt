package se.pontus.glimt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HomeScreen(
    lib: Library,
    onPlay: (Entry, Boolean) -> Unit,
    onOpen: (Detail) -> Unit,
    onSection: (Section) -> Unit,
) {
    val history by Store.history.collectAsState()
    val favMovies by Store.favMovies.collectAsState()
    val favSeries by Store.favSeries.collectAsState()
    val favChannels by Store.favChannels.collectAsState()
    val featured = remember(lib) { lib.newestMovies.filter { it.logo != null }.take(8) }
    val profile by Store.profile.collectAsState()
    // Extra rader: högst betyg (senaste 15 åren) och svenskt
    val topRated = remember(lib) {
        val minYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 15
        lib.allMovies.asSequence().filter { it.rating >= 7f && (it.year == 0 || it.year >= minYear) }
            .distinctBy { displayTitle(it.title).lowercase() }
            .sortedWith(compareByDescending<Entry> { it.rating }.thenByDescending { it.year }).take(40).toList()
    }
    val swedish = remember(lib) {
        (lib.allMovies.filter { isSwedish(it.title, it.group) }.sortedByDescending { it.added }.take(30).map { it as Any } +
            lib.allSeries.filter { isSwedish(it.name, it.group) }.sortedByDescending { it.added }.take(30))
    }
    val tmdbKey by Store.tmdbKey.collectAsState()
    // Barnprofil: större omslag och favoriterna först
    val posterW = if (profile.kids) 190.dp else 140.dp
    // "För att du såg …": de två senaste olika titlarna i historiken
    val recRows by produceState<List<Pair<String, List<Any>>>>(emptyList(), history.firstOrNull()?.entry?.url, lib, tmdbKey) {
        value = withContext(Dispatchers.Default) {
            val seen = HashSet<String>()
            val out = ArrayList<Pair<String, List<Any>>>()
            for (p in history) {
                if (out.size >= 2) break
                val e = p.entry
                val sname = e.series
                if (e.kind == Kind.EPISODE && sname != null) {
                    if (!seen.add("s:$sname")) continue
                    val s = Current.findSeries(sname) ?: continue
                    val recs = runCatching { Tmdb.extras(tmdbKey, true, s.tmdb, s.name)?.recommendations }.getOrNull().orEmpty()
                    val list = Current.similarSeries(s, recs).take(20)
                    if (list.size >= 3) out += displayTitle(s.name) to list
                } else if (e.kind == Kind.MOVIE) {
                    if (!seen.add("m:${e.url}")) continue
                    val m = Current.findMovie(e) ?: e
                    val recs = runCatching { Tmdb.extras(tmdbKey, false, m.tmdb, m.title)?.recommendations }.getOrNull().orEmpty()
                    val list = Current.similarMovies(m, recs).take(20)
                    if (list.size >= 3) out += displayTitle(m.title) to list
                }
            }
            out
        }
    }

    // När heron får fokus rullas listan alltid hela vägen upp, så att titeln inte hamnar under menyn
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        if (featured.isNotEmpty()) {
            item {
                Hero(featured, onPlay, onOpen) {
                    if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                        scope.launch { listState.animateScrollToItem(0) }
                    }
                }
            }
        }
        if (profile.kids) {
        if (favMovies.isNotEmpty() || favSeries.isNotEmpty()) {
            item(key = "favs") {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Favoriter")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(favSeries) { s ->
                            PosterCard(s.name, s.logo, "Serie", Modifier.width(posterW), badges = seriesBadges(s)) { onOpen(Detail.Show(s)) }
                        }
                        items(favMovies) { e ->
                            PosterCard(e.title, e.logo, null, Modifier.width(posterW), badges = entryBadges(e)) { onOpen(Detail.Movie(e)) }
                        }
                    }
                }
            }
        }
        }
        if (history.isNotEmpty()) {
            item {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Fortsätt titta", "Håll in OK för att ta bort")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(history.take(20)) { p ->
                            ContinueCard(p, Modifier.width(260.dp)) { onPlay(p.entry, true) }
                        }
                    }
                }
            }
        }
        if (favChannels.isNotEmpty()) {
            item {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Favoritkanaler", "Live-TV")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(favChannels) { c -> ChannelCard(c) { onPlay(c, false) } }
                    }
                }
            }
        }
        if (!profile.kids) {
        if (favMovies.isNotEmpty() || favSeries.isNotEmpty()) {
            item(key = "favs") {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Favoriter")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(favSeries) { s ->
                            PosterCard(s.name, s.logo, "Serie", Modifier.width(posterW), badges = seriesBadges(s)) { onOpen(Detail.Show(s)) }
                        }
                        items(favMovies) { e ->
                            PosterCard(e.title, e.logo, null, Modifier.width(posterW), badges = entryBadges(e)) { onOpen(Detail.Movie(e)) }
                        }
                    }
                }
            }
        }
        }
        recRows.forEachIndexed { idx, (title, list) ->
            item(key = "rec$idx") {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("För att du såg $title")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(list) { x ->
                            when (x) {
                                is Series -> PosterCard(x.name, x.logo, null, Modifier.width(posterW), badges = seriesBadges(x)) { onOpen(Detail.Show(x)) }
                                is Entry -> PosterCard(x.title, x.logo, null, Modifier.width(posterW), badges = entryBadges(x)) { onOpen(Detail.Movie(x)) }
                            }
                        }
                    }
                }
            }
        }
        if (lib.newestSeries.isNotEmpty()) {
            item {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Nyligen tillagda serier")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(lib.newestSeries.take(40)) { s ->
                            PosterCard(s.name, s.logo, null, Modifier.width(posterW), badges = seriesBadges(s), favorite = favSeries.any { (it.xtreamId ?: it.name) == (s.xtreamId ?: s.name) }) {
                                onOpen(Detail.Show(s))
                            }
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(start = 28.dp)) {
                SectionTitle("Nyligen tillagda filmer")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                    items(lib.newestMovies.take(40)) { e ->
                        PosterCard(e.title, e.logo, null, Modifier.width(posterW), badges = entryBadges(e), favorite = favMovies.any { it.url == e.url }) {
                            onOpen(Detail.Movie(e))
                        }
                    }
                }
            }
        }
        if (topRated.size >= 5) {
            item(key = "top") {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Högst betyg")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(topRated) { e ->
                            PosterCard(e.title, e.logo, "★ %.1f".format(e.rating), Modifier.width(posterW), badges = entryBadges(e)) { onOpen(Detail.Movie(e)) }
                        }
                    }
                }
            }
        }
        if (swedish.size >= 5) {
            item(key = "sv") {
                Column(Modifier.padding(start = 28.dp)) {
                    SectionTitle("Svenskt")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 32.dp, top = 6.dp, bottom = 6.dp)) {
                        items(swedish) { x ->
                            when (x) {
                                is Series -> PosterCard(x.name, x.logo, "Serie", Modifier.width(posterW), badges = seriesBadges(x)) { onOpen(Detail.Show(x)) }
                                is Entry -> PosterCard(x.title, x.logo, null, Modifier.width(posterW), badges = entryBadges(x)) { onOpen(Detail.Movie(x)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Stor bild överst som byter film var nionde sekund. */
@Composable
private fun Hero(featured: List<Entry>, onPlay: (Entry, Boolean) -> Unit, onOpen: (Detail) -> Unit, onFocused: () -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    var focusedInside by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    LaunchedEffect(featured) {
        while (true) {
            delay(9_000)
            if (!focusedInside) index = (index + 1) % featured.size
        }
    }
    val e = featured[index % featured.size]
    val details by produceState<Details?>(null, e.url) {
        value = null
        val acc = Repo.account
        val id = e.xtreamId
        if (acc != null && id != null) value = runCatching { Xtream.vodInfo(acc, id) }.getOrNull()
    }
    val heroKey by Store.tmdbKey.collectAsState()
    val heroExtras by produceState<Tmdb.Extras?>(null, e.url, heroKey, details) {
        value = null
        value = runCatching { Tmdb.extras(heroKey, false, e.tmdb ?: details?.tmdbId, e.title) }.getOrNull()
    }
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val subs = rememberSubState(e, prefs)

    Box(Modifier.fillMaxWidth().height(540.dp)) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(heroExtras?.backdrop ?: details?.backdrop ?: e.logo).crossfade(true).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to Bg, 0.45f to Bg.copy(alpha = 0.75f), 1f to Color.Transparent)
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.55f to Color.Transparent, 1f to Bg)
            )
        )
        Column(
            Modifier
                // Börjar alltid under toppmenyn (92 dp) så att titeln aldrig hamnar bakom flikarna
                .align(Alignment.TopStart)
                .padding(start = 40.dp, top = 120.dp)
                .widthIn(max = 620.dp)
                .onFocusChanged {
                    focusedInside = it.hasFocus
                    if (it.hasFocus) onFocused()
                },
        ) {
            Text(
                "NYTT I BIBLIOTEKET",
                color = Muted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.7.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                displayTitle(e.title),
                color = Color.White,
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 52.sp,
            )
            Spacer(Modifier.height(8.dp))
            MetaLine(details)
            if (subs != null) {
                Spacer(Modifier.height(12.dp))
                SubtitleBadge(subs, prefs.subLang)
            }
            val plot = details?.plot.orEmpty()
            if (plot.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(plot, color = TextBright, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 23.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Senast sedda först: OK direkt när appen startat fortsätter där du slutade
                val last = Store.history.collectAsState().value.firstOrNull()
                if (last != null) {
                    val le = last.entry
                    val name = displayTitle(if (le.kind == Kind.EPISODE) le.series ?: le.title else le.title).let { if (it.length > 26) it.take(25) + "…" else it }
                    val ep = if (le.kind == Kind.EPISODE && le.season > 0) " S%02dE%02d".format(le.season, le.episode) else ""
                    PillButton("Fortsätt $name$ep", primary = true, icon = Icons.Rounded.PlayArrow, modifier = Modifier.focusRequester(playFocus)) { onPlay(le, true) }
                    PillButton("Spela", primary = false, icon = Icons.Rounded.PlayArrow) { onPlay(e, true) }
                } else {
                    PillButton("Spela", primary = true, icon = Icons.Rounded.PlayArrow, modifier = Modifier.focusRequester(playFocus)) { onPlay(e, true) }
                }
                PillButton("Mer info", primary = false, icon = Icons.Rounded.Info) { onOpen(Detail.Movie(e)) }
                PillButton("Överraska mig", primary = false, icon = Icons.Rounded.Shuffle) { Current.surprise()?.let { onOpen(Detail.Movie(it)) } }
            }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            featured.indices.forEach { i ->
                Box(
                    Modifier
                        .size(width = if (i == index % featured.size) 22.dp else 7.dp, height = 7.dp)
                        .background(
                            if (i == index % featured.size) Accent else Color.White.copy(alpha = 0.3f),
                            CircleShape,
                        )
                )
            }
        }
    }
}

@Composable
internal fun MetaLine(d: Details?) {
    if (d == null) return
    val parts = listOfNotNull(d.year, d.duration, d.genre)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (parts.isNotEmpty()) Text(parts.joinToString("  ·  "), color = Muted, fontSize = 15.sp)
        if (d.rating != null) {
            if (parts.isNotEmpty()) Spacer(Modifier.width(14.dp))
            Row(
                Modifier.background(Accent.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(d.rating, color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}


/** Kanalkort med logga och vad som går nu. */
@Composable
private fun ChannelCard(e: Entry, onClick: () -> Unit) {
    val context = LocalContext.current
    val epg by produceState<List<Xtream.Program>>(emptyList(), e.url) {
        val acc = Repo.account
        val id = e.xtreamId
        if (acc != null && id != null) value = runCatching { Xtream.shortEpg(acc, id) }.getOrDefault(emptyList())
    }
    val now = System.currentTimeMillis()
    val current = epg.firstOrNull { it.start <= now && it.end > now }
    Column(Modifier.width(220.dp)) {
        FocusBox(onClick = onClick, modifier = Modifier.fillMaxWidth().height(124.dp)) {
            Box(Modifier.fillMaxSize().background(Surface1).padding(18.dp), contentAlignment = Alignment.Center) {
                if (e.logo != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(e.logo).size(300, 170).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(e.title, color = TextBright, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
                Text(
                    "LIVE",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(Color(0xFFE5484D), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(e.title, color = TextBright, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(current?.title ?: " ", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
