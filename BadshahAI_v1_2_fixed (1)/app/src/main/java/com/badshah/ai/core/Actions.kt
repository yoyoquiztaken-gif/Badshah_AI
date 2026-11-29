package com.badshah.ai.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.view.KeyEvent
import android.accessibilityservice.AccessibilityService
import androidx.core.app.NotificationManagerCompat
import com.badshah.ai.MainActivity
import com.badshah.ai.service.BadshahAccessibilityService
import com.badshah.ai.service.BadshahAdminReceiver
import com.badshah.ai.service.BadshahNotificationListener
import java.net.HttpURLConnection
import java.net.URL

data class Contact(val name: String, val number: String)

/** Every action here uses a normal Android API / intent. Nothing is faked. */
object Actions {

    fun start(ctx: Context, i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    // ---------- apps ----------
    private val aliases = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "youtube" to listOf("com.google.android.youtube"),
        "chrome" to listOf("com.android.chrome"),
        "instagram" to listOf("com.instagram.android"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "telegram" to listOf("org.telegram.messenger")
    )

    private fun installed(ctx: Context, pkgs: List<String>): String? =
        pkgs.firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }

    fun whatsappPkg(ctx: Context): String? = installed(ctx, aliases["whatsapp"]!!)

    private fun launch(ctx: Context, pkg: String, label: String): String? {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return null
        return if (start(ctx, i)) label else null
    }

    private fun pretty(n: String) = when (n) {
        "whatsapp" -> "WhatsApp"
        "youtube" -> "YouTube"
        else -> n.replaceFirstChar { it.uppercase() }
    }

    /** Returns the app label that was opened, or null. */
    fun openApp(ctx: Context, name: String): String? {
        val n = name.lowercase().trim()
        when (n) {
            "phone", "dialer", "dialpad" -> return if (start(ctx, Intent(Intent.ACTION_DIAL))) "Phone" else null
            "settings", "setting" -> return if (start(ctx, Intent(Settings.ACTION_SETTINGS))) "Settings" else null
            "camera" -> return if (start(ctx, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) "Camera" else null
            "contacts", "contact" ->
                return if (start(ctx, Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI))) "Contacts" else null
        }
        aliases[n]?.let { list -> installed(ctx, list)?.let { return launch(ctx, it, pretty(n)) } }
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        val hit = apps.firstOrNull { it.first.lowercase() == n }
            ?: apps.firstOrNull { it.first.lowercase().contains(n) && n.length >= 3 }
        return hit?.let { launch(ctx, it.second, it.first) }
    }

    fun openMusic(ctx: Context): Boolean {
        val i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        if (start(ctx, i)) return true
        mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY)
        return true
    }

    fun openScreen(ctx: Context, screen: String) {
        start(ctx, Intent(ctx, MainActivity::class.java).putExtra("screen", screen)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    // ---------- contacts + calls ----------
    private val devCons = mapOf(
        'क' to 'k', 'ख' to 'k', 'ग' to 'g', 'घ' to 'g', 'च' to 'c', 'छ' to 'c', 'ज' to 'j', 'झ' to 'j',
        'ट' to 't', 'ठ' to 't', 'ड' to 'd', 'ढ' to 'd', 'ण' to 'n', 'त' to 't', 'थ' to 't', 'द' to 'd',
        'ध' to 'd', 'न' to 'n', 'प' to 'p', 'फ' to 'p', 'ब' to 'b', 'भ' to 'b', 'म' to 'm', 'य' to 'y',
        'र' to 'r', 'ल' to 'l', 'व' to 'v', 'श' to 's', 'ष' to 's', 'स' to 's', 'ह' to 'h', 'ं' to 'n', 'ँ' to 'n'
    )

    /** Consonant skeleton so "राहुल" matches "Rahul" and "Rahool". */
    fun skeleton(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            val c = devCons[ch] ?: ch
            val m = when (c) { 'f' -> 'p'; 'w' -> 'v'; 'z' -> 'j'; 'q', 'x' -> 'k'; else -> c }
            if (m !in 'a'..'z' || m in "aeiouyh") continue
            if (sb.isNotEmpty() && sb.last() == m) continue
            sb.append(m)
        }
        return sb.toString()
    }

    fun findContacts(ctx: Context, query: String): List<Contact> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val ql = query.lowercase().trim()
        val key = skeleton(ql)
        val byName = LinkedHashMap<String, Contact>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                byName.putIfAbsent(n.lowercase(), Contact(n, num))
            }
        }
        fun score(name: String): Int {
            val nl = name.lowercase()
            val toks = nl.split(" ")
            return when {
                nl == ql -> 100
                ql in toks -> 85
                nl.contains(ql) -> 80
                key.isNotEmpty() && skeleton(nl) == key -> 70
                key.length >= 2 && toks.any { skeleton(it) == key } -> 65
                else -> 0
            }
        }
        val scored = byName.values.map { it to score(it.name) }.filter { it.second > 0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second == best }.map { it.first }
    }

    /** PhoneAccountHandle of SIM slot [slot] (0 = SIM 1). Null if unknown, then Android uses its default SIM. */
    @SuppressLint("MissingPermission")
    fun simHandle(ctx: Context, slot: Int): PhoneAccountHandle? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val accounts = ctx.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
            if (accounts.isEmpty()) return null
            val sub = ctx.getSystemService(SubscriptionManager::class.java)
                .activeSubscriptionInfoList?.firstOrNull { it.simSlotIndex == slot }
            val byId = if (sub != null) accounts.firstOrNull { it.id == sub.subscriptionId.toString() || (sub.iccId != null && it.id == sub.iccId) } else null
            byId ?: accounts.getOrNull(slot)
        } catch (e: Exception) {
            null
        }
    }

    /** Calls with the chosen SIM (slot 0 = SIM 1, default). */
    fun call(ctx: Context, number: String, slot: Int = 0): Boolean {
        val granted = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val i = Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
        if (granted) simHandle(ctx, slot)?.let { i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        return start(ctx, i)
    }

    /**
     * WhatsApp voice / video call seedha shuru karta hai (contact ke WhatsApp "call" entry se, jaise Contacts app mein hota hai).
     * Returns: true = WhatsApp ne call screen khol di. false = is contact ke liye WhatsApp call entry nahi mili.
     */
    fun waCall(ctx: Context, number: String, video: Boolean): Boolean {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return false
        val pkg = whatsappPkg(ctx) ?: return false
        return try {
            val lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val ids = ArrayList<Long>()
            ctx.contentResolver.query(lookup, arrayOf(ContactsContract.PhoneLookup.CONTACT_ID), null, null, null)?.use { c ->
                while (c.moveToNext()) ids.add(c.getLong(0))
            }
            val suffix = if (video) "video.call" else "voip.call"
            for (id in ids) {
                ctx.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE),
                    "${ContactsContract.Data.CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE} LIKE ?", arrayOf(id.toString(), "%whatsapp%$suffix"), null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val mime = c.getString(1) ?: continue
                        val isBiz = mime.contains("w4b")
                        if (isBiz != pkg.endsWith("w4b")) continue
                        val i = Intent(Intent.ACTION_VIEW)
                            .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, c.getLong(0)), mime)
                            .setPackage(pkg)
                        if (start(ctx, i)) return true
                    }
                }
            }
            false
        } catch (e: Exception) {
            false
        }
    }

    fun waNumber(num: String, cc: String): String {
        val digits = num.filter { it.isDigit() }
        return when {
            num.trim().startsWith("+") -> digits
            digits.length == 10 -> cc + digits
            digits.length == 11 && digits.startsWith("0") -> cc + digits.drop(1)
            else -> digits
        }
    }

    // ---------- system ----------
    fun battery(ctx: Context): Pair<Int, Boolean> {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return (if (lvl < 0) 0 else lvl * 100 / scale) to charging
    }

    fun torch(ctx: Context, on: Boolean): Boolean = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) false else { cm.setTorchMode(id, on); true }
    } catch (e: Exception) {
        false
    }

    fun setAlarm(ctx: Context, hour: Int, min: Int, label: String): Boolean = start(
        ctx,
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, min)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    )

    fun setTimer(ctx: Context, seconds: Int, label: String): Boolean = start(
        ctx,
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    )

    fun mediaKey(ctx: Context, code: Int) {
        val am = ctx.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun musicActive(ctx: Context): Boolean = ctx.getSystemService(AudioManager::class.java).isMusicActive

    fun volume(ctx: Context, dir: Int) {
        ctx.getSystemService(AudioManager::class.java)
            .adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    fun youtubeSearch(ctx: Context, q: String): Boolean {
        val yt = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra(SearchManager.QUERY, q)
        if (start(ctx, yt)) return true
        return start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
    }

    /** Finds the first real video for [q] on YouTube (needs internet; call from a background thread). */
    fun youtubeFirstVideoId(q: String): String? = try {
        val url = URL("https://www.youtube.com/results?search_query=" + Uri.encode(q) + "&sp=EgIQAQ%253D%253D")
        val c = url.openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
            c.setRequestProperty("Accept-Language", "en-IN,en;q=0.8,hi;q=0.6")
            c.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
            val html = c.inputStream.bufferedReader().use { it.readText() }
            Regex("\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(html)?.groupValues?.get(1)
                ?: Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(html)?.groupValues?.get(1)
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    /** Opens the video in the YouTube app; it starts playing straight away (no results page). */
    fun youtubePlay(ctx: Context, videoId: String): Boolean {
        val u = Uri.parse("https://www.youtube.com/watch?v=$videoId")
        if (start(ctx, Intent(Intent.ACTION_VIEW, u).setPackage("com.google.android.youtube"))) return true
        return start(ctx, Intent(Intent.ACTION_VIEW, u))
    }

    // ---------- songs stored on the phone (Music app / downloads) ----------
    data class Song(val id: Long, val title: String, val artist: String)

    fun audioPermOk(ctx: Context): Boolean = ctx.checkSelfPermission(
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED

    /** Best title/artist/file-name match for [q] among audio files on the phone, or null. */
    fun findLocalSong(ctx: Context, q: String): Song? {
        if (!audioPermOk(ctx)) return null
        val words = q.lowercase().split(" ").filter { it.length >= 2 || it.all { ch -> ch.isDigit() } }.filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        var best: Song? = null
        var bestScore = 0.0
        try {
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DISPLAY_NAME),
                "${MediaStore.Audio.Media.DURATION} > 30000", null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(1) ?: ""
                    val artist = c.getString(2) ?: ""
                    val file = c.getString(3) ?: ""
                    val hay = "$title $artist $file".lowercase()
                    val sk = hay.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { skeleton(it) }.toSet()
                    val hits = words.count { w -> hay.contains(w) || (skeleton(w).length >= 2 && skeleton(w) in sk) }
                    val score = hits.toDouble() / words.size - title.length / 100000.0   // tiny bias to shorter titles
                    if (score > bestScore) { bestScore = score; best = Song(c.getLong(0), title.ifBlank { file }, artist) }
                }
            }
        } catch (e: Exception) {
            return null
        }
        return if (bestScore >= 0.6) best else null
    }

    /**
     * Phone ka default music player apni library mein [q] dhundkar bajaye (Gemini / internet ki zaroorat nahi).
     * YouTube / Google app jaise online handlers jaan-boojhkar chhode jaate hain. Returns true agar koi music app mila aur khula.
     */
    fun playFromSearch(ctx: Context, q: String): Boolean {
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(SearchManager.QUERY, q)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        return try {
            val pm = ctx.packageManager
            val skip = listOf("youtube", "googlequicksearchbox", "assistant")
            val h = pm.queryIntentActivities(i, 0).firstOrNull { r -> skip.none { r.activityInfo.packageName.contains(it) } } ?: return false
            i.setPackage(h.activityInfo.packageName)
            start(ctx, i)
        } catch (e: Exception) {
            false
        }
    }

    /** Default music player kholkar bajana shuru karta hai (koi gaana naam na ho to). */
    fun playDefaultMusic(ctx: Context): Boolean {
        val ok = start(ctx, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
        Assistant.main.postDelayed({ mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY) }, 1500)
        return ok
    }

    fun playLocal(ctx: Context, s: Song): Boolean {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, s.id)
        return start(ctx, Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    fun settings(ctx: Context, action: String): Boolean = start(ctx, Intent(action))

    // ---------- access checks ----------
    fun listenerEnabled(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun adminComponent(ctx: Context) = ComponentName(ctx, BadshahAdminReceiver::class.java)

    fun adminActive(ctx: Context): Boolean =
        ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent(ctx))

    fun requestAdmin(ctx: Context) {
        start(
            ctx,
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(ctx))
                .putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Sirf 'phone lock karo' command par screen lock karne ke liye. Aap kabhi bhi Settings > Device admin apps se band kar sakte hain."
                )
        )
    }

    fun callScreeningHeld(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING)

    /** Really locks the phone: Device Admin first, Accessibility as fallback. */
    fun lock(ctx: Context): String {
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        if (dpm.isAdminActive(adminComponent(ctx))) {
            dpm.lockNow()
            return "Phone lock kar diya."
        }
        val svc = BadshahAccessibilityService.instance
        if (Build.VERSION.SDK_INT >= 28 && svc != null) {
            return if (svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) "Phone lock kar diya."
            else "Lock action phone ne accept nahi kiya."
        }
        requestAdmin(ctx)
        return "Lock ke liye Device Admin permission chahiye. Screen par Activate dabaiye, phir dobara bolein."
    }
}
