package se.pontus.glimt

import android.app.Application
import android.os.Build
import android.util.Log
import java.io.File
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** Sparar kraschrapporter så att de kan visas nästa gång appen startar. */
class GlimtApp : Application(), coil.ImageLoaderFactory {
    /**
     * Bilder: mindre minne per omslag (RGB_565), begränsat minnescache och 300 MB på disk,
     * så att stora listor scrollar mjukt utan att appen tar slut på minne.
     */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .allowRgb565(true)
        .crossfade(150)
        .respectCacheHeaders(false)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.20).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(300L * 1024 * 1024).build() }
        .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) coil.Coil.imageLoader(this).memoryCache?.trimMemory(level)
    }

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        // Fortsätt titta på Google TV:s hemskärm, uppdateras (med lite fördröjning) när historiken ändras
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            Store.history.debounce(3_000).collect { h -> runCatching { WatchNext.sync(this@GlimtApp, h) } }
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(filesDir, CRASH_FILE).writeText(
                    "Glimt ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}\n\n" +
                        "Grundorsak:\n" + rootCause(error) + "\n\nHela rapporten:\n" +
                        Log.getStackTraceString(error)
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun rootCause(error: Throwable): String {
        var e = error
        while (e.cause != null && e.cause !== e) e = e.cause!!
        return e.toString() + "\n" + e.stackTrace.take(6).joinToString("\n") { "  at $it" }
    }

    companion object {
        const val CRASH_FILE = "crash.txt"
    }
}
