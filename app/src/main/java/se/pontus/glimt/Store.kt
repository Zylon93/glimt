package se.pontus.glimt

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Hur långt man har kommit i en film eller ett avsnitt. */
data class Progress(
    val entry: Entry,
    val position: Long,
    val duration: Long,
    val updated: Long,
    /** Ett nytt avsnitt som kommit ut sedan man såg ikapp serien. */
    val isNew: Boolean = false,
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val minutesLeft: Long get() = if (duration > 0) ((duration - position) / 60_000).coerceAtLeast(1) else 0
    /** Nästa avsnitt i en serie man just sett klart (inte påbörjat än). */
    val upNext: Boolean get() = duration == 0L && position == 0L
}

/** Favoriter och "Fortsätt titta", sparat lokalt på TV:n. */
object Store {
    private const val MAX_HISTORY = 60

    private lateinit var prefs: SharedPreferences

    private val _favMovies = MutableStateFlow<List<Entry>>(emptyList())
    val favMovies: StateFlow<List<Entry>> = _favMovies

    private val _favSeries = MutableStateFlow<List<Series>>(emptyList())
    val favSeries: StateFlow<List<Series>> = _favSeries

    private val _history = MutableStateFlow<List<Progress>>(emptyList())
    /** Senast sedda först. */
    val history: StateFlow<List<Progress>> = _history

    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    /** Dolda språkgrupper ("p:DK") och kategorier ("c:<namn>"). */
    val hidden: StateFlow<Set<String>> = _hidden

    fun setHidden(keys: Set<String>) {
        _hidden.value = keys
        prefs.edit().putStringSet("hidden", HashSet(keys)).apply()
    }

    fun toggleHidden(key: String) = setHidden(if (key in _hidden.value) _hidden.value - key else _hidden.value + key)

    private val _showAdult = MutableStateFlow(false)
    /** Visa kategorier med vuxeninnehåll (av som standard). */
    val showAdult: StateFlow<Boolean> = _showAdult

    fun setShowAdult(v: Boolean) {
        _showAdult.value = v
        prefs.edit().putBoolean("show_adult", v).apply()
    }

    private val _genreMode = MutableStateFlow(true)
    /** Filmer/Serier sorterade efter genre (på) eller leverantörens kategorier (av). */
    val genreMode: StateFlow<Boolean> = _genreMode
    fun setGenreMode(v: Boolean) {
        _genreMode.value = v
        prefs.edit().putBoolean("genre_mode", v).apply()
    }

    private val _tmdbKey = MutableStateFlow("")
    val tmdbKey: StateFlow<String> = _tmdbKey
    fun setTmdbKey(v: String) {
        _tmdbKey.value = v.trim()
        prefs.edit().putString("tmdb_key", v.trim()).apply()
    }

    private val _sort = MutableStateFlow(Sort.NEWEST)
    val sort: StateFlow<Sort> = _sort
    fun setSort(v: Sort) {
        _sort.value = v
        prefs.edit().putString("sort", v.name).apply()
    }

    // ---------- Ljud och undertext per serie ----------

    /** Sparat val för en serie: ljudspråk och om undertexter ska vara av. */
    data class SeriesPref(val audio: String?, val subsOff: Boolean)

    private val seriesPrefs = HashMap<String, SeriesPref>()

    fun seriesPrefKey(e: Entry): String? =
        if (e.kind == Kind.EPISODE && e.series != null) "s:" + (e.xtreamId ?: e.series) else null

    fun seriesPref(e: Entry): SeriesPref? = seriesPrefKey(e)?.let { synchronized(seriesPrefs) { seriesPrefs[it] } }

    fun setSeriesAudio(e: Entry, lang: String?) = updateSeriesPref(e) { it.copy(audio = lang) }
    fun setSeriesSubsOff(e: Entry, off: Boolean) = updateSeriesPref(e) { it.copy(subsOff = off) }

    private fun updateSeriesPref(e: Entry, change: (SeriesPref) -> SeriesPref) {
        val key = seriesPrefKey(e) ?: return
        val o = JSONObject()
        synchronized(seriesPrefs) {
            seriesPrefs[key] = change(seriesPrefs[key] ?: SeriesPref(null, false))
            seriesPrefs.forEach { (k, v) -> o.put(k, JSONObject().put("audio", v.audio ?: "").put("off", v.subsOff)) }
        }
        prefs.edit().putString(k("series_prefs"), o.toString()).apply()
    }

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("glimt_store", Context.MODE_PRIVATE)
        _showAdult.value = prefs.getBoolean("show_adult", false)
        _sort.value = runCatching { Sort.valueOf(prefs.getString("sort", "NEWEST") ?: "NEWEST") }.getOrDefault(Sort.NEWEST)
        _genreMode.value = prefs.getBoolean("genre_mode", true)
        _tmdbKey.value = prefs.getString("tmdb_key", "").orEmpty()
        _hidden.value = prefs.getStringSet("hidden", emptySet())?.toSet() ?: emptySet()
        _autoSkipIntro.value = prefs.getBoolean("auto_skip_intro", false)
        _pin.value = prefs.getString("pin", "").orEmpty()
        _profiles.value = readProfiles()
        val current = prefs.getString("current_profile", DEFAULT_PROFILE) ?: DEFAULT_PROFILE
        pid = if (_profiles.value.any { it.id == current }) current else DEFAULT_PROFILE
        _profile.value = _profiles.value.first { it.id == pid }
        loadProfileData()
    }

    /** Läser favoriter, Fortsätt titta m.m. för den aktiva profilen. */
    private fun loadProfileData() {
        synchronized(seriesPrefs) {
            seriesPrefs.clear()
            runCatching {
                val o = JSONObject(prefs.getString(k("series_prefs"), "{}") ?: "{}")
                for (key in o.keys()) {
                    val v = o.getJSONObject(key)
                    seriesPrefs[key] = SeriesPref(v.optString("audio").ifBlank { null }, v.optBoolean("off", false))
                }
            }
        }
        _favChannels.value = readArray(k("fav_channels")) { entryFromJson(it) }
        _favMovies.value = readArray(k("fav_movies")) { entryFromJson(it) }
        _favSeries.value = readArray(k("fav_series")) { seriesFromJson(it) }
        _history.value = readArray(k("history")) { o ->
            Progress(entryFromJson(o.getJSONObject("entry")), o.optLong("pos"), o.optLong("dur"), o.optLong("t"), o.optBoolean("new", false))
        }
        _following.value = readArray(k("following")) { o -> Follow(entryFromJson(o.getJSONObject("entry")), o.optLong("t")) }
        _recentChannels.value = readArray(k("recent_channels")) { entryFromJson(it) }
        _watched.value = (prefs.getString(k("watched"), "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        _reminders.value = readArray(k("reminders")) { o ->
            Reminder(entryFromJson(o.getJSONObject("channel")), o.optString("title"), o.optLong("start"))
        }.filter { it.start > System.currentTimeMillis() - 10 * 60_000 }
        othersWatchedCache = null
    }

    // ---------- Senast sedda kanaler ----------

    private val _recentChannels = MutableStateFlow<List<Entry>>(emptyList())
    val recentChannels: StateFlow<List<Entry>> = _recentChannels

    fun channelWatched(e: Entry) {
        _recentChannels.value = (listOf(e) + _recentChannels.value.filterNot { it.url == e.url }).take(12)
        writeArray(k("recent_channels"), _recentChannels.value) { entryToJson(it) }
    }

    // ---------- Sett-logg (för bockar och "Sett av …") ----------

    private val _watched = MutableStateFlow<Set<String>>(emptySet())
    /** Adresser till filmer/avsnitt som profilen sett klart. */
    val watched: StateFlow<Set<String>> = _watched

    private fun markWatched(url: String) {
        if (url in _watched.value) return
        // Spara högst 3000 – de äldsta försvinner
        val list = (_watched.value.toList() + url).takeLast(3000)
        _watched.value = list.toSet()
        prefs.edit().putString(k("watched"), list.joinToString("\n")).apply()
    }

    /** Markera som sedd/osedd för hand. Sedd tar också bort den från Fortsätt titta. */
    fun setWatched(e: Entry, watched: Boolean) {
        if (watched) {
            markWatched(e.url)
            if (_history.value.any { it.entry.url == e.url }) {
                _history.value = _history.value.filterNot { it.entry.url == e.url }
                writeHistory()
            }
        } else if (e.url in _watched.value) {
            val list = _watched.value.filterNot { it == e.url }
            _watched.value = list.toSet()
            prefs.edit().putString(k("watched"), list.joinToString("\n")).apply()
        }
    }

    private var othersWatchedCache: Map<String, List<String>>? = null

    /** Vilka andra profiler som sett klart en viss adress: url -> namn. */
    fun othersWatched(): Map<String, List<String>> {
        othersWatchedCache?.let { return it }
        val out = HashMap<String, MutableList<String>>()
        for (p in _profiles.value) {
            if (p.id == pid) continue
            val key = if (p.id == DEFAULT_PROFILE) "watched" else "${p.id}:watched"
            (prefs.getString(key, "") ?: "").split('\n').filter { it.isNotBlank() }
                .forEach { out.getOrPut(it) { ArrayList() }.add(p.name) }
        }
        return out.also { othersWatchedCache = it }
    }

    // ---------- Påminnelser om program i live-TV ----------

    data class Reminder(val channel: Entry, val title: String, val start: Long)

    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders

    fun addReminder(r: Reminder) {
        _reminders.value = (_reminders.value.filterNot { it.channel.url == r.channel.url && it.start == r.start } + r).sortedBy { it.start }
        writeReminders()
    }

    fun removeReminder(r: Reminder) {
        _reminders.value = _reminders.value.filterNot { it.channel.url == r.channel.url && it.start == r.start }
        writeReminders()
    }

    private fun writeReminders() = writeArray(k("reminders"), _reminders.value) { r ->
        JSONObject().put("channel", entryToJson(r.channel)).put("title", r.title).put("start", r.start)
    }

    // ---------- Profiler ----------

    const val DEFAULT_PROFILE = "default"

    /** En profil med egna favoriter och egen Fortsätt titta. Barnprofiler visar bara barninnehåll. */
    data class Profile(val id: String, val name: String, val kids: Boolean, val color: Int)

    // ---------- Skärmtid (barnprofiler) ----------

    /** Daglig gräns i minuter för en profil, 0 = ingen gräns. */
    fun screenLimit(id: String): Int = prefs.getInt("limit:$id", 0)

    fun setScreenLimit(id: String, minutes: Int) = prefs.edit().putInt("limit:$id", minutes).apply()

    private fun usageKey() = "usage:$pid:" + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date())

    fun usedTodayMs(): Long = prefs.getLong(usageKey(), 0L)

    fun addUsage(ms: Long) = prefs.edit().putLong(usageKey(), usedTodayMs() + ms).apply()

    /** Sant om aktiv profil har en gräns och den är nådd för idag. */
    fun screenTimeUp(): Boolean {
        val limit = screenLimit(pid)
        return limit > 0 && usedTodayMs() >= limit * 60_000L
    }

    /** Aktiv profil. Standardprofilen använder de gamla nycklarna, så inget behöver flyttas. */
    private var pid = DEFAULT_PROFILE
    private fun k(name: String) = if (pid == DEFAULT_PROFILE) name else "$pid:$name"

    private val _profiles = MutableStateFlow(listOf(Profile(DEFAULT_PROFILE, "Jag", false, 0)))
    val profiles: StateFlow<List<Profile>> = _profiles

    private val _profile = MutableStateFlow(Profile(DEFAULT_PROFILE, "Jag", false, 0))
    val profile: StateFlow<Profile> = _profile

    private fun readProfiles(): List<Profile> {
        val list = readArray("profiles") { o ->
            Profile(o.optString("id"), o.optString("name"), o.optBoolean("kids", false), o.optInt("color"))
        }.filter { it.id.isNotBlank() }
        return if (list.none { it.id == DEFAULT_PROFILE }) listOf(Profile(DEFAULT_PROFILE, "Jag", false, 0)) + list else list
    }

    private fun writeProfiles() = writeArray("profiles", _profiles.value) { p ->
        JSONObject().put("id", p.id).put("name", p.name).put("kids", p.kids).put("color", p.color)
    }

    fun switchProfile(id: String) {
        val p = _profiles.value.firstOrNull { it.id == id } ?: return
        pid = p.id
        _profile.value = p
        prefs.edit().putString("current_profile", p.id).apply()
        loadProfileData()
    }

    fun addProfile(name: String, kids: Boolean): Profile {
        val p = Profile("p" + System.currentTimeMillis().toString(36), name.trim().ifBlank { "Profil" }, kids, _profiles.value.size % 6)
        _profiles.value = _profiles.value + p
        writeProfiles()
        return p
    }

    fun updateProfile(p: Profile) {
        _profiles.value = _profiles.value.map { if (it.id == p.id) p else it }
        writeProfiles()
        if (p.id == pid) _profile.value = p
    }

    /** Tar bort en profil och allt den sparat (standardprofilen går inte att ta bort). */
    fun deleteProfile(id: String) {
        if (id == DEFAULT_PROFILE) return
        _profiles.value = _profiles.value.filterNot { it.id == id }
        writeProfiles()
        val e = prefs.edit()
        listOf("fav_channels", "fav_movies", "fav_series", "history", "following", "series_prefs", "recent_channels", "watched", "reminders")
            .forEach { e.remove("$id:$it") }
        e.apply()
        if (pid == id) switchProfile(DEFAULT_PROFILE)
    }

    // ---------- Föräldra-PIN och övriga inställningar ----------

    private val _pin = MutableStateFlow("")
    /** Fyrsiffrig kod som krävs för vuxeninnehåll, för att lämna en barnprofil och för inställningar i barnprofil. Tom = ingen kod. */
    val pin: StateFlow<String> = _pin
    fun setPin(v: String) {
        _pin.value = v
        prefs.edit().putString("pin", v).apply()
    }

    private val _autoSkipIntro = MutableStateFlow(false)
    /** Hoppa över intro och återblick automatiskt (TheIntroDB). */
    val autoSkipIntro: StateFlow<Boolean> = _autoSkipIntro
    fun setAutoSkipIntro(v: Boolean) {
        _autoSkipIntro.value = v
        prefs.edit().putBoolean("auto_skip_intro", v).apply()
    }

    // ---------- Favoritkanaler (live-TV) ----------

    private val _favChannels = MutableStateFlow<List<Entry>>(emptyList())
    val favChannels: StateFlow<List<Entry>> = _favChannels

    fun toggleFavoriteChannel(e: Entry) {
        _favChannels.value =
            if (_favChannels.value.any { it.url == e.url }) _favChannels.value.filterNot { it.url == e.url }
            else _favChannels.value + e
        writeArray(k("fav_channels"), _favChannels.value) { entryToJson(it) }
    }

    // ---------- Favoriter ----------

    fun isFavorite(e: Entry) = _favMovies.value.any { it.url == e.url }
    fun isFavorite(s: Series) = _favSeries.value.any { seriesKey(it) == seriesKey(s) }

    fun toggleFavorite(e: Entry) {
        _favMovies.value = if (isFavorite(e)) _favMovies.value.filterNot { it.url == e.url } else listOf(e) + _favMovies.value
        writeArray(k("fav_movies"), _favMovies.value) { entryToJson(it) }
    }

    fun toggleFavorite(s: Series) {
        val light = s.copy(episodes = emptyList())
        _favSeries.value =
            if (isFavorite(s)) _favSeries.value.filterNot { seriesKey(it) == seriesKey(s) } else listOf(light) + _favSeries.value
        writeArray(k("fav_series"), _favSeries.value) { seriesToJson(it) }
    }

    private fun seriesKey(s: Series) = s.xtreamId ?: "${s.group}/${s.name}"

    // ---------- Fortsätt titta ----------

    fun progressFor(url: String): Progress? = _history.value.firstOrNull { it.entry.url == url }

    /** Senaste avsnittet man tittat på i en serie. */
    fun lastEpisodeOf(seriesName: String): Progress? =
        _history.value.firstOrNull { it.entry.kind == Kind.EPISODE && it.entry.series == seriesName }

    /**
     * Sparar hur långt man kommit. Är titeln färdigsedd och det finns ett [next] avsnitt
     * läggs det in under "Fortsätt titta" i stället, så att serien ligger kvar där.
     * Varje serie visas bara en gång (senaste avsnittet).
     */
    fun saveProgress(
        e: Entry,
        position: Long,
        duration: Long,
        finished: Boolean = duration > 0 && position > duration * 0.93,
        next: Entry? = null,
    ) {
        if (e.kind == Kind.LIVE) return // live-TV har ingen position att fortsätta från
        if (finished) markWatched(e.url)
        // Bara öppnad några sekunder: ändra ingenting
        if (!finished && position < 10_000) return
        var rest = _history.value.filterNot { it.entry.url == e.url }
        if (e.kind == Kind.EPISODE && e.series != null) {
            rest = rest.filterNot { it.entry.kind == Kind.EPISODE && it.entry.series == e.series && it.entry.xtreamId == e.xtreamId }
        }
        val now = System.currentTimeMillis()
        _history.value = when {
            finished && next != null -> (listOf(Progress(next, 0, 0, now)) + rest).take(MAX_HISTORY)
            finished -> rest
            else -> (listOf(Progress(e, position, duration, now)) + rest).take(MAX_HISTORY)
        }
        writeHistory()
        // Sett sista avsnittet som finns: vänta på nästa, så att serien kommer tillbaka när det släpps
        if (e.kind == Kind.EPISODE && e.series != null) {
            val others = _following.value.filterNot { sameSeries(it.lastEpisode, e) }
            setFollowing(if (finished && next == null) (listOf(Follow(e, now)) + others).take(60) else others)
        }
    }

    /** Tar bort alla avsnitt av en serie från "Fortsätt titta". */
    fun removeSeries(seriesName: String, xtreamId: String?) {
        _history.value = _history.value.filterNot {
            it.entry.kind == Kind.EPISODE && it.entry.series == seriesName && it.entry.xtreamId == xtreamId
        }
        writeHistory()
        // Bortplockad av användaren: sluta också vänta på nya avsnitt
        setFollowing(_following.value.filterNot { it.lastEpisode.series == seriesName && it.lastEpisode.xtreamId == xtreamId })
    }

    /** Tar bort en post från "Fortsätt titta" (hela serien om det är ett avsnitt). */
    fun remove(p: Progress) {
        val s = p.entry.series
        if (p.entry.kind == Kind.EPISODE && s != null) removeSeries(s, p.entry.xtreamId) else removeProgress(p.entry.url)
    }

    fun removeProgress(url: String) {
        _history.value = _history.value.filterNot { it.entry.url == url }
        writeHistory()
    }

    private fun writeHistory() = writeArray(k("history"), _history.value) { p ->
        JSONObject().put("entry", entryToJson(p.entry)).put("pos", p.position).put("dur", p.duration).put("t", p.updated)
            .put("new", p.isNew)
    }

    // ---------- Serier man sett ikapp (väntar på nästa avsnitt) ----------

    /** Senaste avsnittet man sett av en serie där det inte fanns något nästa avsnitt än. */
    data class Follow(val lastEpisode: Entry, val updated: Long)

    private val _following = MutableStateFlow<List<Follow>>(emptyList())
    val following: StateFlow<List<Follow>> = _following

    private fun sameSeries(a: Entry, b: Entry) = a.series == b.series && a.xtreamId == b.xtreamId

    private fun setFollowing(list: List<Follow>) {
        _following.value = list
        writeArray(k("following"), list) { f -> JSONObject().put("entry", entryToJson(f.lastEpisode)).put("t", f.updated) }
    }

    /** Ett nytt avsnitt har kommit ut: lägg det först under Fortsätt titta och sluta vänta. */
    fun newEpisodeFound(f: Follow, next: Entry) {
        setFollowing(_following.value.filterNot { sameSeries(it.lastEpisode, f.lastEpisode) })
        val rest = _history.value.filterNot { it.entry.kind == Kind.EPISODE && sameSeries(it.entry, next) }
        _history.value = (listOf(Progress(next, 0, 0, System.currentTimeMillis(), isNew = true)) + rest).take(MAX_HISTORY)
        writeHistory()
    }

    // ---------- JSON ----------

    fun entryToJson(e: Entry): JSONObject = JSONObject()
        .put("title", e.title)
        .put("group", e.group)
        .put("logo", e.logo ?: "")
        .put("url", e.url)
        .put("kind", e.kind.name)
        .put("series", e.series ?: "")
        .put("season", e.season)
        .put("episode", e.episode)
        .put("xid", e.xtreamId ?: "")
        .put("added", e.added)

    fun entryFromJson(o: JSONObject) = Entry(
        title = o.optString("title"),
        group = o.optString("group"),
        logo = o.optString("logo").ifBlank { null },
        url = o.optString("url"),
        kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrDefault(Kind.MOVIE),
        series = o.optString("series").ifBlank { null },
        season = o.optInt("season"),
        episode = o.optInt("episode"),
        xtreamId = o.optString("xid").ifBlank { null },
        added = o.optLong("added"),
    )

    private fun seriesToJson(s: Series): JSONObject = JSONObject()
        .put("name", s.name)
        .put("group", s.group)
        .put("logo", s.logo ?: "")
        .put("xid", s.xtreamId ?: "")

    private fun seriesFromJson(o: JSONObject) = Series(
        name = o.optString("name"),
        group = o.optString("group"),
        logo = o.optString("logo").ifBlank { null },
        episodes = emptyList(),
        xtreamId = o.optString("xid").ifBlank { null },
    )

    private fun <T> readArray(key: String, parse: (JSONObject) -> T): List<T> = try {
        val arr = JSONArray(prefs.getString(key, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { runCatching { parse(it) }.getOrNull() } }
    } catch (e: Exception) {
        emptyList()
    }

    private fun <T> writeArray(key: String, items: List<T>, toJson: (T) -> JSONObject) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
