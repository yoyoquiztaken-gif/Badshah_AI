package com.badshah.ai.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.badshah.ai.core.Actions
import com.badshah.ai.core.Assistant
import com.badshah.ai.core.WakeWord
import com.badshah.ai.service.AssistantService
import com.badshah.ai.service.BadshahAccessibilityService

@Composable
fun BadshahApp() {
    val screen = Assistant.screen
    BackHandler(enabled = screen != "home") { Assistant.screen = "home" }
    Box(Modifier.fillMaxSize()) {
        LiquidBackground()
        when (screen) {
            "settings" -> SettingsScreen()
            "chat" -> ListScreen("chat", "Conversations")
            "notif" -> ListScreen("notif", "Notification history")
            "note" -> ListScreen("note", "Notes", canAdd = true)
            "memory" -> ListScreen("memory", "Memory (aap control karte hain)", canAdd = true)
            "call" -> ListScreen("call", "Calls (missed / busy mode)", callback = true)
            "voicemail" -> ListScreen("voicemail", "Voice messages")
            else -> HomeScreen()
        }
    }
}

@Composable
fun OrbCompose(modifier: Modifier) {
    AndroidView(
        factory = { OrbView(it) },
        modifier = modifier,
        update = { v -> v.state = Assistant.orb; v.level = Assistant.level }
    )
}

private data class QA(val icon: String, val label: String, val run: () -> Unit)

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    var input by remember { mutableStateOf("") }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Assistant.tick++ }
    val basePerms = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    fun micOk() = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    fun openApp(n: String) { if (Actions.openApp(ctx, n) == null) toast("$n khul nahi paya") }
    fun send() {
        val s = input.trim()
        if (s.isNotEmpty()) { input = ""; Assistant.process(s) }
    }
    fun onMic() {
        if (!micOk()) perms.launch(basePerms)
        else if (Assistant.orb == OrbState.LISTENING) Assistant.cancelListening()
        else Assistant.listenCommand()
    }

    val state = Assistant.orb
    val status = when (state) {
        OrbState.IDLE -> "Boliye, main sun raha hoon"
        OrbState.LISTENING -> Assistant.partial.ifBlank { "Sun raha hoon…" }
        OrbState.THINKING -> "Soch raha hoon…"
        OrbState.SPEAKING -> "Bol raha hoon…"
        OrbState.ERROR -> "Error, dobara try kijiye"
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "BADSHAH AI",
                        style = TextStyle(
                            brush = Brush.horizontalGradient(listOf(BColors.Saffron, Color(0xFF7CC4FF))),
                            fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp
                        )
                    )
                    Text("Your Phone. Your Assistant. Your Rules.", color = BColors.Soft, fontSize = 11.sp)
                }
                Box(
                    Modifier.size(44.dp).glass(22.dp).clickable { Assistant.screen = "settings" },
                    contentAlignment = Alignment.Center
                ) { Text("⚙️", fontSize = 20.sp) }
            }

            OrbCompose(Modifier.padding(top = 6.dp).size(290.dp))
            Text(
                status, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )

            // chat bubbles
            val recent = Assistant.chat.takeLast(3)
            Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                recent.forEach {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (it.fromUser) Arrangement.End else Arrangement.Start) {
                        Text(
                            it.text, fontSize = 14.sp, color = Color.White,
                            modifier = Modifier.widthIn(max = 290.dp).glass(18.dp)
                                .background(if (it.fromUser) Color(0x33F59E0B) else Color.Transparent)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
                if (recent.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text("Poori history →", color = BColors.Saffron, fontSize = 12.sp,
                            modifier = Modifier.clickable { Assistant.screen = "chat" }.padding(4.dp))
                    }
                }
            }

            // quick actions
            Spacer(Modifier.height(8.dp))
            val quick = listOf(
                QA("📞", "Phone") { openApp("phone") },
                QA("💬", "WhatsApp") { openApp("whatsapp") },
                QA("▶️", "YouTube") { openApp("youtube") },
                QA("🎵", "Music") { Actions.openMusic(ctx) },
                QA("👤", "Contacts") { openApp("contacts") },
                QA("🔔", "Alerts") { Assistant.screen = "notif" },
                QA("📝", "Notes") { Assistant.screen = "note" },
                QA("📼", "Voice msgs") { Assistant.screen = "voicemail" },
                QA("📲", "Calls") { Assistant.screen = "call" },
                QA("⚙️", "Settings") { Assistant.screen = "settings" }
            )
            quick.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { q ->
                        Column(
                            Modifier.weight(1f).glass(22.dp).clickable { q.run() }.padding(vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(q.icon, fontSize = 24.sp)
                            Text(q.label, fontSize = 11.sp, color = BColors.Soft, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            // service card
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().glass(26.dp).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Assistant service", fontWeight = FontWeight.Bold)
                        Text("\"Hey Badshah\" + floating orb. ON hone par mic indicator notification mein dikhega.", fontSize = 12.sp, color = BColors.Soft)
                    }
                    Switch(
                        checked = AssistantService.running, colors = switchColors(),
                        onCheckedChange = { on ->
                            if (on) { if (!AssistantService.start(ctx)) perms.launch(basePerms) } else AssistantService.stop(ctx)
                        }
                    )
                }
                if (WakeWord.status.isNotBlank()) {
                    Text(WakeWord.status, fontSize = 12.sp, color = BColors.Saffron, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(10.dp))
                GlassButton("⛔  Emergency stop (mic + voice + service)", Modifier.fillMaxWidth()) { Assistant.emergencyStop(ctx) }
            }

            Spacer(Modifier.height(10.dp))
            SetupCard { perms.launch(basePerms) }
            Spacer(Modifier.height(16.dp))
        }

        // command bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).glass(34.dp)
                .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = input, onValueChange = { input = it }, singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(BColors.Saffron),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (input.isEmpty()) Text("Badshah se kuch bhi kaho…", color = BColors.Soft, fontSize = 15.sp)
                        inner()
                    }
                }
            )
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(BColors.Saffron, Color(0xFFD97706))))
                    .clickable { if (input.isNotBlank()) send() else onMic() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (input.isNotBlank()) "➤" else if (state == OrbState.LISTENING) "■" else "🎙",
                    fontSize = 20.sp, color = Color.Black
                )
            }
        }
    }
}

private data class Req(val name: String, val why: String, val ok: Boolean, val fix: () -> Unit)

@Composable
fun SetupCard(onRuntime: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(true) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Assistant.tick++ }
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val rows = remember(Assistant.tick) {
        listOf(
            Req("Microphone", "Voice commands aur 'Hey Badshah' ke liye. Mic tabhi chalta hai jab notification dikhti hai.",
                granted(Manifest.permission.RECORD_AUDIO), onRuntime),
            Req("Contacts + Calls", "Naam se contact dhundhne aur call lagane ke liye.",
                granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.CALL_PHONE), onRuntime),
            Req("Phone state", "SIM chunkar call lagane aur call miss hui ya nahi ye jaanne ke liye. Badshah kabhi call utha nahi sakta.",
                granted(Manifest.permission.READ_PHONE_STATE), onRuntime),
            Req("Music files", "Phone mein download kiye gaane dhundne aur bajane ke liye.",
                if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_AUDIO) else granted(Manifest.permission.READ_EXTERNAL_STORAGE), onRuntime),
            Req("Notifications", "Assistant ki status notification dikhane ke liye.",
                if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else true, onRuntime),
            Req("Floating orb (overlay)", "Dusre apps ke upar orb dikhane aur background se app kholne ke liye.", Settings.canDrawOverlays(ctx)) {
                Actions.start(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            },
            Req("Notification access", "WhatsApp aur chune hue apps ke notifications padhne ke liye (sirf wahi jo Android dikhata hai).", Actions.listenerEnabled(ctx)) {
                Actions.settings(ctx, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            },
            Req("Device admin (phone lock)", "Sirf 'phone lock karo' ke liye. Kabhi bhi Settings > Security > Device admin apps se hata sakte hain.", Actions.adminActive(ctx)) {
                Actions.requestAdmin(ctx)
            },
            Req("Accessibility (WhatsApp turant send)", "WhatsApp message bina puche bhejne ke liye Send button dabata hai (sirf WhatsApp par). Lock fallback bhi isse hota hai.",
                BadshahAccessibilityService.instance != null) { Actions.settings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            Req("Call screening (caller ka naam)", "Incoming call par caller ka naam bolne, busy mode aur missed call ke liye zaroori.", Actions.callScreeningHeld(ctx)) {
                if (Build.VERSION.SDK_INT >= 29) {
                    roleLauncher.launch(ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                }
            }
        )
    }
    val okCount = rows.count { it.ok }
    Column(Modifier.fillMaxWidth().glass(26.dp).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("Setup & permissions", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("$okCount/${rows.size} ready  ${if (open) "▲" else "▼"}", color = BColors.Saffron, fontSize = 12.sp)
        }
        if (open) {
            rows.forEach { r ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (r.ok) "✅" else "⚠️", fontSize = 18.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(r.why, fontSize = 11.sp, color = BColors.Soft)
                    }
                    if (!r.ok) GlassButton("Allow", Modifier.padding(start = 8.dp), r.fix)
                }
            }
        }
    }
}
