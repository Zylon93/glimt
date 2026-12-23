package se.pontus.glimt

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import java.net.URLEncoder

/**
 * Lägger Fortsätt titta i Google TV:s egen rad "Fortsätt titta" på hemskärmen.
 * Raderna byts ut varje gång historiken ändras; vid klick öppnas glimt://play?u=… .
 */
object WatchNext {
    private const val PREF_IDS = "watch_next_ids"
    private const val MAX = 10

    fun sync(context: Context, history: List<Progress>) {
        val cr = context.contentResolver
        val prefs = context.getSharedPreferences("glimt_store", Context.MODE_PRIVATE)
        // Ta bort det vi lagt in förra gången
        prefs.getString(PREF_IDS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.forEach { id ->
            runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) }
        }
        val ids = ArrayList<Long>()
        for (p in history.take(MAX)) {
            val e = p.entry
            val b = WatchNextProgram.Builder()
            val episode = e.kind == Kind.EPISODE
            b.setType(if (episode) TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE else TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
                .setWatchNextType(
                    if (p.position <= 0) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                    else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                )
                .setLastEngagementTimeUtcMillis(p.updated)
                .setTitle(displayTitle(if (episode) e.series ?: e.title else e.title))
                .setInternalProviderId(e.url)
                .setIntentUri(Uri.parse("glimt://play?u=" + URLEncoder.encode(e.url, "UTF-8")))
            if (episode && e.season > 0) {
                b.setSeasonNumber(e.season).setEpisodeNumber(e.episode).setEpisodeTitle(e.title)
            }
            e.logo?.let { b.setPosterArtUri(Uri.parse(it)).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3) }
            if (p.duration > 0) {
                b.setDurationMillis(p.duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                b.setLastPlaybackPositionMillis(p.position.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            val uri = runCatching { cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues()) }.getOrNull()
            if (uri != null) ids += ContentUris.parseId(uri)
        }
        prefs.edit().putString(PREF_IDS, ids.joinToString(",")).apply()
    }
}
