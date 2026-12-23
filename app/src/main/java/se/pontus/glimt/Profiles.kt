package se.pontus.glimt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Färger för profilernas cirklar (M3 tonala behållare och deras text). */
private val profileColors = listOf(
    Color(0xFF4F378B) to Color(0xFFEADDFF),
    Color(0xFF633B48) to Color(0xFFFFD8E4),
    Color(0xFF1F4D45) to Color(0xFF9EF2DE),
    Color(0xFF5C4A12) to Color(0xFFFFE08A),
    Color(0xFF2F4A6B) to Color(0xFFD1E4FF),
    Color(0xFF5B3A1A) to Color(0xFFFFDCC2),
)

@Composable
internal fun ProfileAvatar(p: Store.Profile, size: Int, focused: Boolean = false) {
    val (bg, fg) = profileColors[p.color.mod(profileColors.size)]
    Box(
        Modifier.size(size.dp).background(if (focused) Color.White else bg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (p.kids) {
            Icon(Icons.Rounded.ChildCare, contentDescription = null, tint = if (focused) OnAccent else fg, modifier = Modifier.size((size * 0.5f).dp))
        } else {
            Text(
                p.name.take(1).uppercase(),
                color = if (focused) OnAccent else fg,
                fontSize = (size * 0.42f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * "Vem tittar?" – visas när appen startar om det finns fler än en profil,
 * och när man trycker på profilbilden i toppmenyn. Håll in OK på en profil för att ta bort den.
 */
@Composable
internal fun ProfilePicker(onPicked: (Store.Profile) -> Unit, onAdd: () -> Unit, onDelete: (Store.Profile) -> Unit) {
    val profiles by Store.profiles.collectAsState()
    val current by Store.profile.collectAsState()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Vem tittar?", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(40.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                profiles.forEach { p ->
                    val mod = if (p.id == current.id) Modifier.focusRequester(first) else Modifier
                    FocusBox(
                        onClick = { onPicked(p) },
                        onLongClick = if (p.id != Store.DEFAULT_PROFILE) ({ onDelete(p) }) else null,
                        modifier = mod,
                        shape = RoundedCornerShape(24.dp),
                        scale = 1.08f,
                        glow = false,
                    ) { focused ->
                        Column(
                            Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ProfileAvatar(p, 120, focused)
                            Spacer(Modifier.height(12.dp))
                            Text(p.name, color = if (focused) Color.White else TextBright, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                            Text(if (p.kids) "Barn" else " ", color = Muted, fontSize = 13.sp)
                        }
                    }
                }
                if (profiles.size < 6) {
                    FocusBox(onClick = onAdd, shape = RoundedCornerShape(24.dp), scale = 1.08f, glow = false) { focused ->
                        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(120.dp).background(if (focused) Color.White else Surface1, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = if (focused) OnAccent else Muted, modifier = Modifier.size(48.dp))
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Lägg till", color = TextBright, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                            Text(" ", fontSize = 13.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(36.dp))
            Text("Håll in OK på en profil för att ta bort den", color = Muted, fontSize = 14.sp)
        }
    }
}

/** Ny profil: namn och om den är en barnprofil. */
@Composable
internal fun NewProfileScreen(onDone: (String, Boolean) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var kids by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
        Column(Modifier.width(620.dp)) {
            Text("Ny profil", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            GlimtTextField(name, { name = it }, label = "Namn", placeholder = "t.ex. Bella")
            Spacer(Modifier.height(16.dp))
            FocusBox(onClick = { kids = !kids }, scale = 1.02f, glow = false) { focused ->
                Row(
                    Modifier.background(if (focused) CardBg else Surface1).padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ChildCare, contentDescription = null, tint = Accent, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.width(440.dp)) {
                        Text("Barnprofil", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text("Visar bara barn- och familjeinnehåll, aldrig 18+", color = Muted, fontSize = 14.sp)
                    }
                    Box(
                        Modifier.width(52.dp).height(30.dp).background(if (kids) Accent else Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)),
                        contentAlignment = if (kids) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Box(Modifier.padding(4.dp).size(22.dp).background(if (kids) OnAccent else Color.White, CircleShape))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton("Skapa profil", primary = true, icon = Icons.Rounded.Check) { onDone(name, kids) }
                PillButton("Avbryt", primary = false) { onCancel() }
            }
        }
    }
}

/**
 * Knappsats för fyrsiffrig kod, styrd med fjärrkontrollen (siffertangenter fungerar också).
 * [expected] = null betyder att en ny kod väljs.
 */
@Composable
internal fun PinDialog(title: String, expected: String?, onResult: (String?) -> Unit) {
    var digits by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    fun press(d: String) {
        if (digits.length >= 4) return
        error = null
        digits += d
        if (digits.length == 4) {
            if (expected == null || digits == expected) {
                onResult(digits)
            } else {
                error = "Fel kod, försök igen"
                digits = ""
            }
        }
    }

    androidx.activity.compose.BackHandler { onResult(null) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val c = e.nativeKeyEvent.keyCode
                if (c in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                    press((c - android.view.KeyEvent.KEYCODE_0).toString())
                    true
                } else false
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.background(Surface1, RoundedCornerShape(28.dp)).padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { i ->
                    Box(Modifier.size(20.dp).background(if (i < digits.length) Accent else Color.White.copy(alpha = 0.2f), CircleShape))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(error ?: " ", color = Bad, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "×"))
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { key ->
                        val mod = if (key == "1") Modifier.focusRequester(first) else Modifier
                        FocusBox(
                            onClick = {
                                when (key) {
                                    "⌫" -> digits = digits.dropLast(1)
                                    "×" -> onResult(null)
                                    else -> press(key)
                                }
                            },
                            modifier = mod,
                            shape = CircleShape,
                            scale = 1.1f,
                            glow = false,
                        ) { focused ->
                            Box(
                                Modifier.size(72.dp).background(if (focused) Color.White else CardBg, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                val fg = if (focused) OnAccent else Color.White
                                if (key == "⌫") {
                                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Radera", tint = fg)
                                } else {
                                    Text(key, color = fg, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
