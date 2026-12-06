package se.pontus.glimt

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

// ---- Färger: Material 3, mörkt tema (samma ton som Hemmet-panelen) ----
internal val Bg = Color(0xFF110F14)            // surface dim
internal val SideBg = Color(0xFF141218)        // surface
internal val Surface1 = Color(0xFF1D1B20)      // surface container low – kort
internal val CardBg = Color(0xFF2B2930)        // surface container high – markerat/tonalt
internal val Accent = Color(0xFFD0BCFF)        // primary – lavendel
internal val AccentDeep = Color(0xFFD0BCFF)
internal val OnAccent = Color(0xFF381E72)      // on primary
internal val PrimaryContainer = Color(0xFF4F378B)
internal val SecondaryContainer = Color(0xFF4A4458)
internal val OnSecondaryContainer = Color(0xFFE8DEF8)
internal val Tertiary = Color(0xFFEFB8C8)      // rosa, som valda fliken i panelens meny
internal val TertiaryContainer = Color(0xFF633B48)
internal val OutlineVariant = Color(0xFF49454F)
internal val Muted = Color(0xFFB4ADBE)         // on surface variant (lite dämpad för TV)
internal val TextBright = Color(0xFFE6E0E9)    // on surface
internal val Good = Color(0xFF7ED6C3)          // turkos, som "Bra" i panelen
internal val Bad = Color(0xFFF2B8B5)           // error

/** M3 använder hela färger, inga övertoningar. */
internal val AccentBrush = Brush.horizontalGradient(listOf(Accent, Accent))

/** Google Sans (SIL Open Font License) – samma typsnittsfamilj som Material 3 på Android. */
internal val AppFont = FontFamily(
    Font(R.font.googlesans_regular, FontWeight.Normal),
    Font(R.font.googlesans_medium, FontWeight.Medium),
    Font(R.font.googlesans_semibold, FontWeight.SemiBold),
    Font(R.font.googlesans_bold, FontWeight.Bold),
)

private fun Typography.withFont(f: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = f)
    return copy(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}

/**
 * Gränssnittet ritas som om skärmen vore 1400 dp bred, oavsett TV:ns egen inställning.
 * Android TV räknar normalt med 960 dp på en 1080p-skärm, vilket gör allt väldigt stort.
 */
private const val DESIGN_WIDTH_DP = 1400f

@Composable
internal fun GlimtTheme(content: @Composable () -> Unit) {
    val metrics = LocalContext.current.resources.displayMetrics
    val density = Density(metrics.widthPixels / DESIGN_WIDTH_DP, fontScale = 1f)
    CompositionLocalProvider(LocalDensity provides density) {
        GlimtMaterial(content)
    }
}

@Composable
private fun GlimtMaterial(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = OnAccent,
            background = Bg,
            surface = Surface1,
            onSurface = TextBright,
        ),
        typography = Typography().withFont(AppFont),
        content = content,
    )
}
