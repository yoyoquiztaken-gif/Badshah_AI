package com.badshah.ai.core

import android.Manifest
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.media.AudioManager
import com.badshah.ai.service.BadshahNotificationListener
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Offline rule-based brain: Hindi + English + Hinglish. Optional Gemini fallback for open questions. */
object Commands {

    sealed class Pending {
        object AskReply : Pending()
        object ComposeReply : Pending()
        data class ConfirmReply(val text: String) : Pending()
        data class Choose(val list: List<Contact>, val action: String, val msg: String) : Pending()
        data class ComposeWa(val c: Contact) : Pending()
    }

    @Volatile private var pending: Pending? = null
    @Volatile private var pendingAt = 0L

    fun setPending(p: Pending?) { pending = p; pendingAt = System.currentTimeMillis() }

    /** Set when a reply asks Assistant to open the mic 2 s after speaking (read-message flow). */
    @Volatile private var replyWindow = false
    fun takeReplyWindow(): Boolean { val v = replyWindow; replyWindow = false; return v }

    @Volatile private var simSlot = 1

    // ---------- normalisation (Devanagari words -> Latin keywords) ----------
    private val devPairs = listOf(
        "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वॉट्सएप" to "whatsapp", "वाट्सएप" to "whatsapp", "व्हाट्सअप" to "whatsapp",
        "यूट्यूब" to "youtube", "क्रोम" to "chrome", "इंस्टाग्राम" to "instagram", "फोन" to "phone", "कैमरा" to "camera",
        "सेटिंग" to "settings", "सेटिंग्स" to "settings", "ब्लूटूथ" to "bluetooth", "वाईफाई" to "wifi", "वाई-फाई" to "wifi",
        "कॉन्टैक्ट" to "contacts", "कॉन्टैक्ट्स" to "contacts", "नोट" to "note", "नोट्स" to "notes",
        "बादशाह" to "badshah", "बादशा" to "badshah", "हे" to "hey", "हेलो" to "hello", "नमस्ते" to "namaste",
        "खोलो" to "open", "खोल" to "open", "कॉल" to "call", "करो" to "karo", "कर" to "kar", "दो" to "do", "लॉक" to "lock",
        "फ्लैशलाइट" to "flashlight", "टॉर्च" to "torch", "चालू" to "on", "ऑन" to "on", "बंद" to "off", "ऑफ" to "off",
        "अलार्म" to "alarm", "टाइमर" to "timer", "बैटरी" to "battery", "कितनी" to "kitni",
        "पढ़ो" to "padho", "पढ़" to "padh", "सुनाओ" to "sunao", "मैसेज" to "message", "संदेश" to "message",
        "भेजो" to "bhejo", "रिप्लाई" to "reply", "जवाब" to "reply", "रिमाइंडर" to "reminder", "रिमाइंड" to "remind",
        "याद" to "yaad", "रखो" to "rakho", "गाना" to "gaana", "गाने" to "gaana", "म्यूजिक" to "music", "संगीत" to "music",
        "बजाओ" to "bajao", "चलाओ" to "chalao", "रोको" to "roko", "रुको" to "ruko", "चुप" to "chup",
        "अगला" to "next", "पिछला" to "previous", "सर्च" to "search", "ढूंढो" to "search",
        "हाँ" to "haan", "हां" to "haan", "जी" to "ji", "नहीं" to "nahi",
        "को" to "ko", "की" to "ki", "का" to "ka", "के" to "ke", "कि" to "ki", "में" to "mein", "पर" to "par", "से" to "se",
        "मिनट" to "minute", "सेकंड" to "second", "घंटे" to "hour", "घंटा" to "hour", "बजे" to "baje",
        "सुबह" to "subah", "शाम" to "shaam", "रात" to "raat", "दोपहर" to "dopahar", "आवाज" to "awaaz",
        "बढ़ाओ" to "badhao", "कम" to "kam", "वॉल्यूम" to "volume", "ब्राइटनेस" to "brightness",
        "समय" to "time", "टाइम" to "time", "तारीख" to "date", "मेरा" to "mera", "मेरी" to "meri", "मुझे" to "mujhe",
        "एक" to "ek", "आखिरी" to "last", "नया" to "naya", "बताओ" to "batao", "दिखाओ" to "dikhao",
        "बनाओ" to "banao", "लगाओ" to "lagao", "लिखो" to "likho", "बोलो" to "bolo",
        "डेवलपर" to "developer", "किसने" to "kisne", "बनाया" to "banaya", "कौन" to "kaun", "सिम" to "sim"
    )
    private val dev: Map<String, String> =
        devPairs.associate { Normalizer.normalize(it.first, Normalizer.Form.NFC) to it.second }

    private fun key(tok: String): String {
        val k = Normalizer.normalize(tok.lowercase(Locale.ROOT), Normalizer.Form.NFC)
            .trim('?', '!', '.', '।', ',', '"', '\'', ':', ';')
        return dev[k] ?: k
    }

    private fun norm(raw: String): String =
        raw.split(Regex("\\s+")).map { key(it) }.filter { it.isNotEmpty() }.joinToString(" ")

    private val stopWords = setOf(
        "hey", "hi", "please", "pls", "kar", "karo", "kro", "do", "dena", "de", "ko", "ka", "ki", "ke", "par", "pe",
        "on", "to", "the", "a", "an", "me", "mujhe", "mera", "meri", "mere", "my", "ek", "zara", "jara", "can", "you",
        "could", "just", "ab", "aur", "and", "bhi", "hai", "ho", "hain", "mein", "se"
    )

    private fun nameFrom(t: String, vararg extra: String): String {
        val ex = extra.toSet()
        return t.split(" ").filter { it.isNotBlank() && it !in stopWords && it !in ex }.joinToString(" ")
    }

    private fun stripWords(raw: String, drop: Set<String>): String =
        raw.split(Regex("\\s+")).filter { it.isNotBlank() && key(it) !in drop }.joinToString(" ")

    private val delims = setOf("ki", "that", "saying", "likho", "bolo")

    /** "papa ko message bhejo ki main aa raha hoon" -> ("papa ko message bhejo", "main aa raha hoon") */
    private fun splitMsg(raw: String): Pair<String, String> {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val idx = toks.indexOfFirst { key(it) in delims }
        if (idx < 0) return norm(raw) to ""
        return norm(toks.take(idx).joinToString(" ")) to toks.drop(idx + 1).joinToString(" ")
    }

    // ---------- "X ko message bhejo ..." parser ----------
    private val callWords = setOf("call", "calling", "dial", "kol")
    private val msgVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "text", "sandesh")
    private val sendVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "bolo", "bol", "kaho", "keh", "batao", "sandesh", "text")
    private val coreVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "bolo", "bol", "kaho", "keh", "batao", "sandesh", "text")
    private val bodySkip = setOf("whatsapp", "pe", "par", "on", "ki", "ke", "that", "saying", "says", "karo", "kro", "kar", "dena", "please", "pls", "badshah", "hey") + coreVerbs
    private val softSkip = setOf("ye", "yeh", "this", "a", "ek")
    private val verbBeforeDo = setOf("bhejo", "bhej", "kar", "karo", "kro", "likho", "bolo", "kaho", "batao", "send", "bol")
    private val nameNoise = setOf("whatsapp", "message", "messages", "msg", "bhejo", "bhej", "send", "hey", "hi", "badshah", "please", "pls", "mujhe",
        "ek", "a", "text", "sandesh", "karo", "kar", "kro", "do", "likho", "bolo", "bol", "kaho", "ye", "yeh", "wa", "on", "pe", "par", "me", "my", "mera", "meri", "mere", "the", "an")

    /** Returns (contact name, message body) or null when this is not a "send a message" command. Body is empty if none was said. */
    private fun parseSend(ctx: Context, raw: String): Pair<String, String>? {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val keys = toks.map { key(it) }
        if (keys.none { it in sendVerbs || it == "whatsapp" }) return null
        // "X ko whatsapp call karo" message nahi hai (par message ke ANDAR "call" likha ho to wo message hi hai)
        val cut = keys.indexOfFirst { it in delims }
        val headKeys = if (cut < 0) keys else keys.take(cut)
        if (headKeys.any { it in callWords } && headKeys.none { it in msgVerbs }) return null
        if (keys.any { it in setOf("padho", "padh", "read", "sunao", "reply", "jawab", "jawaab", "dikhao", "show") }) return null

        val nameEnd: Int          // index of the first token of the message area
        val name: String
        val ko = keys.indexOf("ko")
        val firstVerb = keys.indexOfFirst { it in sendVerbs }
        val to = keys.indexOf("to")
        when {
            ko >= 0 -> {
                name = toks.take(ko).filterIndexed { i, _ -> keys[i] !in nameNoise }.joinToString(" ")
                nameEnd = ko + 1
            }
            to >= 0 && firstVerb in 0 until to && to + 1 < toks.size -> {
                val two = if (to + 2 < toks.size && keys[to + 2] !in bodySkip && Actions.findContacts(ctx, toks[to + 1] + " " + toks[to + 2]).isNotEmpty())
                    toks[to + 1] + " " + toks[to + 2] else toks[to + 1]
                name = two
                nameEnd = to + 1 + two.split(" ").size
            }
            else -> return null
        }

        // body = what remains after the filler words ("whatsapp pe message bhejo ki ...")
        var i = nameEnd
        var prevVerb = false
        while (i < toks.size) {
            val k = keys[i]
            when {
                k in bodySkip -> { prevVerb = k in verbBeforeDo; i++ }
                k == "do" && prevVerb -> { prevVerb = false; i++ }
                k in softSkip && i + 1 < toks.size && keys[i + 1] in coreVerbs -> { i++ }
                else -> break
            }
        }
        val body = toks.drop(i).joinToString(" ").trim().trim(':', '-', ',')
        return name to body
    }

    // ---------- wake phrase ----------
    private val wakeRe = Regex("ba+d+s?ha+h?")

    /** Returns the command after "(hey) badshah", "" if only the wake phrase was said, null if no wake phrase. */
    fun wakeCommand(raw: String): String? {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (i in 0..minOf(1, toks.size - 1)) {
            val k = key(toks[i])
            if (wakeRe.matches(k)) return toks.drop(i + 1).joinToString(" ")
            if (k == "bad" && i + 1 < toks.size && key(toks[i + 1]) in setOf("shah", "sha")) return toks.drop(i + 2).joinToString(" ")
        }
        return null
    }

    // ---------- parsing ----------
    private val clockRe = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?")

    private fun parseClock(t: String): Pair<Int, Int>? {
        val all = clockRe.findAll(t).toList()
        val m = all.firstOrNull { it.groupValues[2].isNotEmpty() || it.groupValues[3].isNotEmpty() } ?: all.firstOrNull() ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        val ap = m.groupValues[3]
        val pm = ap.startsWith("p") || (ap.isEmpty() && Regex("shaam|raat|evening|night|dopahar|afternoon").containsMatchIn(t))
        val am = ap.startsWith("a") || Regex("subah|morning").containsMatchIn(t)
        if (pm && h < 12) h += 12
        if (am && h == 12) h = 0
        if (pm && h == 12 && t.contains("raat")) h = 0
        return if (h in 0..23 && min in 0..59) h to min else null
    }

    private fun parseSeconds(t: String): Int? {
        val m = Regex("(\\d+)\\s*(second|sec|minute|min|mint|hour|ghanta|ghante)").find(t) ?: return null
        val n = m.groupValues[1].toInt()
        return when {
            m.groupValues[2].startsWith("sec") -> n
            m.groupValues[2].startsWith("min") -> n * 60
            else -> n * 3600
        }
    }

    private fun fmt(h: Int, m: Int) =
        String.format(Locale.getDefault(), "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")

    private fun isYes(w: Set<String>) = listOf("yes", "yeah", "haan", "han", "ha", "ok", "okay", "bhejo", "send", "sure", "theek", "bilkul", "confirm", "ji").any { it in w }
    private fun isNo(w: Set<String>) = listOf("no", "nahi", "nahin", "nope", "mat", "cancel", "na", "rehne").any { it in w }

    const val DEV_REPLY = "Mujhe Manmohan sir ne develop kiya hai, aur mera dimag Gemini ki API key hai."

    private const val HELP =
        "Main ye kar sakta hoon: app kholna (open WhatsApp), call (Papa ko call karo), WhatsApp call (Papa ko WhatsApp call karo), WhatsApp message bhejna, padhna aur reply, " +
            "flashlight, alarm/timer/reminder, battery, volume, YouTube search, music control (pause/next), " +
            "Bluetooth/Wi-Fi settings, notes, 'yaad rakho', busy mode, aur phone lock."

    // ---------- main entry ----------
    fun run(ctx: Context, rawIn: String): String {
        val a = Assistant
        val owner = a.prefs.owner
        val stripped = wakeCommand(rawIn)
        val raw = stripped ?: rawIn
        if (raw.isBlank()) return "Ji $owner, boliye."
        val t = norm(raw)
        val tokens = t.split(" ")
        val w = tokens.toSet()
        fun has(vararg k: String) = k.any { it in w }
        fun sub(vararg k: String) = k.any { t.contains(it) }

        if (pending != null && System.currentTimeMillis() - pendingAt > 120_000) pending = null

        // stop talking (not while a reply/message is being dictated: there "stop" means cancel)
        val composing = pending is Pending.ComposeReply || pending is Pending.ComposeWa
        if (!composing && ((has("stop", "ruko", "roko", "chup", "bas") && tokens.size <= 3) ||
                sub("stop speaking", "bolna band", "chup ho", "stop reading", "stop talking"))) {
            a.voice.stop()
            return ""
        }

        // follow-ups (reply flow, contact choice)
        val p = pending
        if (p != null) {
            val yes = isYes(w)
            val no = isNo(w)
            when (p) {
                is Pending.AskReply -> {
                    pending = null
                    if (yes) { setPending(Pending.ComposeReply); return "Boliye, kya reply bhejna hai?" }
                    if (no) return "Theek hai."
                }
                is Pending.ComposeReply -> {
                    pending = null
                    if ((no || has("stop")) && tokens.size <= 2) return "Reply cancel kar diya."
                    val txt = rawIn.trim()
                    if (a.prefs.confirmReply) {
                        setPending(Pending.ConfirmReply(txt))
                        return "Main ye bhejunga: \"$txt\". Bhej doon?"
                    }
                    return sendReply(ctx, txt)
                }
                is Pending.ConfirmReply -> {
                    pending = null
                    if (yes) return sendReply(ctx, p.text)
                    if (no) return "Theek hai, cancel kar diya."
                }
                is Pending.Choose -> {
                    pending = null
                    val idx = Regex("\\d+").find(t)?.value?.toIntOrNull()
                    val pick = if (idx != null && idx in 1..p.list.size) p.list[idx - 1]
                    else p.list.firstOrNull { c -> c.name.lowercase().split(" ").any { it.length > 2 && it in w } }
                    if (pick != null) return contactAction(ctx, pick, p.action, p.msg)
                    if (no) return "Theek hai, cancel."
                }
                is Pending.ComposeWa -> {
                    pending = null
                    if ((no || has("stop")) && tokens.size <= 2) return "Theek hai, cancel."
                    return openWa(ctx, p.c, rawIn.trim())
                }
            }
        }

        // who made you
        val lowRaw = raw.lowercase()
        if (t.contains("developer") || lowRaw.contains("creator") || lowRaw.contains("who made") || lowRaw.contains("who created") ||
            lowRaw.contains("who built") || lowRaw.contains("who developed") ||
            (t.contains("kisne") && (t.contains("banaya") || t.contains("bnaya") || t.contains("banai") || t.contains("develop") || t.contains("create")))) {
            return DEV_REPLY
        }

        // "<name> ko whatsapp call karo" / "video call" -> WhatsApp call (SIM call nahi, message nahi)
        val headW = splitMsg(raw).first.split(" ").toSet()      // sirf "ki" se pehle ka hissa
        val wantsCall = headW.any { it in callWords } && headW.none { it in msgVerbs }
        val wantsVideo = "video" in headW
        if (wantsCall && ("whatsapp" in headW || wantsVideo) && !sub("missed call", "call history", "call log")) {
            val name = nameFrom(t, "whatsapp", "call", "calling", "dial", "kol", "video", "voice", "audio", "normal", "karo", "kar", "lagao", "laga", "dikhao")
            if (name.isBlank()) { Actions.openApp(ctx, "whatsapp"); return "WhatsApp khol diya. Kisko call karna hai, naam ke saath bolein." }
            return contactFlow(ctx, name, if (wantsVideo) "wavideo" else "wacall", "")
        }

        // "<name> ko (whatsapp) message bhejo ..." -> goes first so words inside the message never trigger other commands
        parseSend(ctx, raw)?.let { (name, body) ->
            if (name.isBlank()) return "Kisko message bhejna hai? Naam ke saath bolein."
            return contactFlow(ctx, name, "wa", body)
        }

        if (has("help") || sub("kya kar sakte", "what can you do", "kya kya kar")) return HELP
        if (tokens.size <= 3 && has("hello", "hi", "hey", "namaste", "namaskar", "salaam")) return "Namaste $owner! Bataiye, main kya karoon?"
        if (sub("kaise ho", "how are you")) return "Main bilkul theek hoon, $owner. Aap bataiye?"
        if (sub("tum kaun", "who are you", "apna naam", "your name")) return "Main BADSHAH AI hoon, aapka personal Android assistant."

        // lock
        if (has("lock", "lok")) return Actions.lock(ctx)

        // flashlight
        if (has("flashlight", "torch", "flash")) {
            val off = has("off", "band", "bandh", "bujha", "bujhao")
            return if (Actions.torch(ctx, !off)) "Flashlight ${if (off) "band" else "on"} kar di."
            else "Flashlight nahi chal paayi (flash nahi mila ya camera busy hai)."
        }

        // battery
        if (has("battery", "charging", "charge")) {
            val (lvl, chg) = Actions.battery(ctx)
            return "Battery $lvl% hai${if (chg) ", charging ho rahi hai" else ""}."
        }

        // busy mode
        if (has("busy")) {
            val off = has("off", "band")
            a.prefs.busyMode = !off
            return if (off) "Busy mode band kar diya."
            else if (Actions.callScreeningHeld(ctx)) "Busy mode ON. Incoming calls silent hongi aur History mein save hongi."
            else "Busy mode ON, par call screening role abhi allow nahi hai. Setup card mein 'Call screening' allow kijiye."
        }

        // alarm / timer / reminder
        if (has("alarm")) {
            val tm = parseClock(t) ?: return "Kitne baje ka alarm lagaun? Jaise: 6 AM."
            return if (Actions.setAlarm(ctx, tm.first, tm.second, "BADSHAH AI")) "Alarm ${fmt(tm.first, tm.second)} ke liye set kar diya."
            else "Clock app alarm request accept nahi kar paaya."
        }
        if (has("timer")) {
            val s = parseSeconds(t) ?: return "Kitne minute ka timer lagaun? Jaise: 5 minute."
            return if (Actions.setTimer(ctx, s, "BADSHAH AI")) "Timer ${if (s >= 60) "${s / 60} minute" else "$s second"} ka set kar diya."
            else "Clock app timer request accept nahi kar paaya."
        }
        if (has("remind", "reminder") || sub("yaad dila")) {
            val tm = parseClock(t) ?: return "Kitne baje ka reminder? Jaise: 7 PM."
            val label = stripWords(
                raw.replace(clockRe, " "),
                setOf("remind", "me", "reminder", "set", "karo", "kar", "do", "at", "to", "ki", "baje", "ko", "yaad", "dilao", "dila",
                    "please", "badshah", "hey", "subah", "shaam", "raat", "dopahar", "morning", "evening", "night", "afternoon", "am", "pm", "a.m", "p.m")
            ).ifBlank { "Reminder" }
            val ok = Actions.setAlarm(ctx, tm.first, tm.second, "Reminder: $label")
            if (ok) a.store.add("note", "reminder", "$label @ ${fmt(tm.first, tm.second)}")
            return if (ok) "Reminder set: $label, ${fmt(tm.first, tm.second)} par (Clock app mein labelled alarm ke roop mein)."
            else "Clock app reminder request accept nahi kar paaya."
        }

        // date / time
        if ((has("time") && sub("kya", "what", "batao", "kitna")) || (sub("kitne baje") && !has("alarm", "reminder"))) {
            return "Abhi ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())} baje hain."
        }
        if (has("date", "tarikh", "tareekh") || sub("aaj kya din", "what day")) {
            return "Aaj ${SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())} hai."
        }

        // read WhatsApp / notifications
        if ((has("padho", "padh", "read", "sunao", "sunaao") &&
                has("message", "messages", "msg", "whatsapp", "notification", "notifications", "latest", "last", "new", "unread", "naya")) ||
            sub("dobara padho", "repeat last", "last message", "latest message")) {
            return readMessages(ctx, t, owner)
        }
        if (has("notification", "notifications") && has("dikhao", "show", "history", "open")) {
            Actions.openScreen(ctx, "notif"); return "Notification history khol raha hoon."
        }

        // reply to last WhatsApp
        if (has("reply", "jawab", "jawaab")) {
            val (_, m0) = splitMsg(raw)
            val msg = m0.ifBlank {
                stripWords(raw, setOf("reply", "jawab", "jawaab", "karo", "kar", "do", "please", "badshah", "hey", "it", "de", "dena", "to"))
            }
            if (BadshahNotificationListener.lastReply == null) return "Abhi koi reply-able WhatsApp notification nahi hai."
            if (msg.isBlank()) { setPending(Pending.ComposeReply); return "Boliye, kya reply bhejna hai?" }
            setPending(Pending.ConfirmReply(msg))
            return "Main ${BadshahNotificationListener.lastSender} ko bhejunga: \"$msg\". Bhej doon?"
        }

        // WhatsApp message with no recipient understood
        if (has("whatsapp") && has("message", "msg", "bhejo", "send", "likho")) return "Kisko message bhejna hai? Jaise: Papa ko message bhejo ki main aa raha hoon."

        // busy-mode call log screen
        if (sub("missed call", "call history", "busy calls")) { Actions.openScreen(ctx, "call"); return "Busy-mode calls ki list khol raha hoon." }

        // call (SIM 1 by default; "sim 2 se call karo" picks SIM 2)
        if (has("call", "dial") ||
            (has("lagao", "laga") && !has("gaana", "gana", "gaane", "song", "songs", "music", "youtube", "video", "videos")) ||
            (has("phone") && !has("open", "lock", "khol", "mein", "me", "se", "gaana", "gana", "gaane", "song", "songs", "music", "video", "videos",
                "play", "bajao", "chalao", "downloaded", "battery", "volume", "awaaz"))) {
            simSlot = when {
                sub("sim 2", "sim 2", "sim2", "second sim", "dusri sim", "sim do", "sim dusri") -> 2
                sub("sim 1", "sim1", "first sim", "pehli sim", "sim ek", "sim pehli") -> 1
                else -> a.prefs.callSim.toIntOrNull()?.coerceIn(1, 2) ?: 1
            }
            val name = nameFrom(t, "call", "dial", "phone", "lagao", "laga", "calling", "sim", "1", "2", "second", "first", "dusri", "pehli")
            if (name.isBlank()) { Actions.openApp(ctx, "phone"); return "Dialer khol diya." }
            return contactFlow(ctx, name, "call", "")
        }
        if (has("contacts", "contact") && has("open", "khol", "dikhao", "show")) {
            Actions.openApp(ctx, "contacts"); return "Contacts khol diye."
        }

        // YouTube / music
        val musicWords = setOf("music", "song", "songs", "gaana", "gana", "gaane", "video", "videos")
        val playLike = has("play", "baja", "bajao", "chalao", "chala", "lagao", "laga")
        if (has("pause") || (has("roko", "ruko") && sub("song", "music", "gaana", "video"))) {
            return if (Actions.musicActive(ctx)) { Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE); "Music pause kar diya." }
            else "Abhi koi music nahi chal raha."
        }
        if (has("next", "agla", "agle", "skip")) { Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT); return "Next song." }
        if (has("previous", "pichla", "prev", "pehle")) { Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS); return "Previous song." }
        if (has("resume", "continue")) { Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY); return "Music resume kar diya." }
        val searchOnly = has("search", "dhundo", "dhoondo", "find") && !playLike
        if (has("youtube") || playLike || (searchOnly && has(*musicWords.toTypedArray()))) {
            val noise = setOf("youtube", "search", "play", "baja", "bajao", "chalao", "chala", "lagao", "laga", "dhundo", "dhoondo", "find", "on", "for",
                "dekho", "open", "khol", "launch", "app", "phone", "mein", "me", "pe", "par", "downloaded", "download", "local", "offline", "memory", "from", "by") + musicWords
            // song names keep small words like "hi", "ho", "de" (e.g. "tum hi ho"), so only command words are removed
            val fillers = noise + setOf("please", "pls", "hey", "badshah", "kar", "karo", "kro", "dena", "zara", "jara", "mujhe", "se", "ko")
            val qTokens = tokens.filter { it.isNotBlank() && it !in fillers }.toMutableList()
            if (qTokens.size > 1 && qTokens.last() in setOf("do", "de")) qTokens.removeAt(qTokens.lastIndex)
            val q = qTokens.joinToString(" ")
            val localHint = sub("music app", "phone mein", "phone me", "downloaded", "download", "offline", "local", "memory")

            if (q.isBlank()) {
                if (has("youtube")) { Actions.openApp(ctx, "youtube"); return "Opening YouTube, $owner." }
                if (playLike) {
                    // "gaana bajao" bina naam ke: phone ka default music player khol ke bajao
                    return if (Actions.playDefaultMusic(ctx)) "Music player khol ke gaana chala raha hoon." else "Music player nahi mila."
                }
            } else if (searchOnly) {
                return if (Actions.youtubeSearch(ctx, q)) "YouTube par \"$q\" ke results khol diye." else "YouTube nahi khul paaya."
            } else {
                // "WhatsApp chalao" means open the app, not search a song
                if (!has("youtube") && has("chalao", "chala") && !has(*musicWords.toTypedArray())) {
                    Actions.openApp(ctx, q)?.let { return "Opening $it, $owner." }
                }
                // 1) phone ka default music player (unless YouTube was asked for by name)
                if (!has("youtube")) {
                    val song = Actions.findLocalSong(ctx, q)
                    if (song != null && Actions.playLocal(ctx, song)) return "Phone se \"${song.title}\" bajata hoon."
                    // permission na ho ya khud match na mila: default music player se uski apni library mein dhundwao
                    if (Actions.playFromSearch(ctx, q)) return "Music player mein \"$q\" bajata hoon."
                    if (localHint) return if (!Actions.audioPermOk(ctx)) "Gaane dhundne ke liye Setup mein 'Music files' allow kijiye."
                    else "Phone mein \"$q\" naam ka gaana nahi mila."
                }
                // 2) YouTube: straight to the first video, no results page
                val id = Actions.youtubeFirstVideoId(q)
                if (id != null && Actions.youtubePlay(ctx, id)) return "YouTube par \"$q\" bajata hoon."
                return if (Actions.youtubeSearch(ctx, q)) "Seedha play nahi ho paaya (internet check kijiye), isliye YouTube search khol di."
                else "YouTube nahi khul paaya."
            }
        }

        // volume / brightness
        if (has("volume", "awaaz")) {
            return when {
                has("up", "badhao", "badha", "increase", "zyada", "full", "loud", "high") -> { Actions.volume(ctx, AudioManager.ADJUST_RAISE); "Volume badha diya." }
                has("down", "kam", "low", "decrease", "ghatao") -> { Actions.volume(ctx, AudioManager.ADJUST_LOWER); "Volume kam kar diya." }
                has("mute") -> { Actions.volume(ctx, AudioManager.ADJUST_MUTE); "Mute kar diya." }
                else -> "Volume badhana ya kam karna bolein."
            }
        }
        if (has("brightness")) {
            Actions.settings(ctx, Settings.ACTION_DISPLAY_SETTINGS)
            return "Brightness direct badalne ki alag permission hoti hai, isliye Display settings khol di hain."
        }

        // settings
        if (has("bluetooth")) { Actions.settings(ctx, Settings.ACTION_BLUETOOTH_SETTINGS); return "Bluetooth settings khol di." }
        if (has("wifi", "wi-fi")) { Actions.settings(ctx, Settings.ACTION_WIFI_SETTINGS); return "Wi-Fi settings khol di." }
        if (has("settings") && (has("open", "khol") || tokens.size <= 2)) { Actions.openApp(ctx, "settings"); return "Settings khol di." }

        // notes + memory
        if (has("note", "notes")) {
            if (has("dikhao", "show", "open", "khol", "list")) { Actions.openScreen(ctx, "note"); return "Notes khol raha hoon." }
            val body = stripWords(raw, setOf("note", "notes", "kar", "karo", "lo", "likh", "likho", "save", "bana", "banao", "add", "ek", "new",
                "badshah", "hey", "please", "ki", "ke", "liye", "mera", "this", "that", "down", "take", "a", "make"))
            if (body.isBlank()) return "Note mein kya likhun?"
            a.store.add("note", "note", body)
            return "Note save kar liya: $body"
        }
        if ((has("yaad") && has("rakho", "rakh", "rakhna", "rakhlo")) || has("remember")) {
            val body = stripWords(raw, setOf("yaad", "rakho", "rakh", "rakhna", "rakhlo", "remember", "that", "ki", "ye", "yeh", "mera", "please", "badshah", "hey", "karo", "kar", "do", "this"))
            if (body.isBlank()) return "Kya yaad rakhun?"
            a.store.add("memory", "memory", body)
            return "Theek hai, yaad rakh liya."
        }
        if (has("memory") || sub("bhool jao", "forget")) {
            Actions.openScreen(ctx, "memory"); return "Memory screen khol raha hoon, wahan se kuch bhi edit ya delete kar sakte hain."
        }

        // open app
        if (has("open", "khol", "launch")) {
            val name = nameFrom(t, "open", "khol", "launch", "app", "application")
            if (name.isBlank()) return "Kaunsa app kholun?"
            val lbl = Actions.openApp(ctx, name)
            return if (lbl != null) "Opening $lbl, $owner." else "\"$name\" naam ka app nahi mila."
        }

        // open questions -> optional Gemini
        val gKey = a.prefs.geminiKey
        if (gKey.isNotBlank()) {
            return try {
                val mem = a.store.list("memory", 20).joinToString("; ") { it.body }
                // purani baatein DB se (current sawal alag se jata hai, isliye wo hata do)
                val past = a.store.list("chat", 8).reversed().map { (it.title == "user") to it.body }
                val hist = if (past.isNotEmpty() && past.last().first && past.last().second == raw.trim()) past.dropLast(1) else past
                Gemini.ask(
                    gKey, hist, raw.trim(),
                    "You are BADSHAH AI, a concise voice assistant. You are male: use masculine Hindi grammar (\"main kar sakta hoon\"). " +
                        "You were developed by Manmohan sir and your brain is the Gemini API. " +
                        "Reply in the user's language (Hindi/English/Hinglish), max 3 short sentences, plain text without markdown. " +
                        "User facts they approved: $mem"
                )
            } catch (e: Exception) {
                "Online jawab nahi mil paaya (${e.javaClass.simpleName}). Internet ya key check kijiye."
            }
        }
        return "Ye command mujhe samajh nahi aaya. 'help' bolkar dekhiye main kya kar sakta hoon, ya Settings mein free Gemini key daalein."
    }

    // ---------- helpers ----------
    private fun contactFlow(ctx: Context, name: String, action: String, msg: String): String {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "Contacts permission chahiye. App kholkar Setup mein allow kijiye."
        val m = Actions.findContacts(ctx, name)
        return when {
            m.isEmpty() -> "\"$name\" naam ka contact nahi mila."
            m.size == 1 -> contactAction(ctx, m[0], action, msg)
            else -> {
                val top = m.take(4)
                setPending(Pending.Choose(top, action, msg))
                "Kaun sa $name? " + top.mapIndexed { i, c -> "${i + 1}. ${c.name}" }.joinToString(", ") + ". Number ya naam bolein."
            }
        }
    }

    private fun contactAction(ctx: Context, c: Contact, action: String, msg: String): String = when (action) {
        "call" -> {
            val slot = simSlot - 1
            val viaSim = Actions.simHandle(ctx, slot) != null
            if (Actions.call(ctx, c.number, slot)) "${c.name} ko ${if (viaSim) "SIM $simSlot se " else ""}call laga raha hoon." else "Call shuru nahi ho paayi."
        }
        "wacall", "wavideo" -> {
            val video = action == "wavideo"
            if (Actions.waCall(ctx, c.number, video)) "${c.name} ko WhatsApp ${if (video) "video " else ""}call laga raha hoon."
            else {
                val pkg = Actions.whatsappPkg(ctx)
                if (pkg == null) "WhatsApp installed nahi hai."
                else {
                    val num = Actions.waNumber(c.number, Assistant.prefs.countryCode)
                    Actions.start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num")).setPackage(pkg))
                    "${c.name} ki WhatsApp chat khol di. Direct call option nahi mila, upar call button dabaiye."
                }
            }
        }
        else -> if (msg.isBlank()) { setPending(Pending.ComposeWa(c)); "${c.name} ko kya message bhejna hai?" } else openWa(ctx, c, msg)
    }

    /** Opens the chat with the text filled in; the accessibility service then taps Send (AutoSend). */
    private fun openWa(ctx: Context, c: Contact, msg: String): String {
        val pkg = Actions.whatsappPkg(ctx) ?: return "WhatsApp installed nahi hai."
        val num = Actions.waNumber(c.number, Assistant.prefs.countryCode)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=${Uri.encode(msg)}")).setPackage(pkg)
        val armed = AutoSend.arm(c.name)
        if (!Actions.start(ctx, i)) return "WhatsApp chat nahi khul paayi."
        return if (armed) "${c.name} ko message bhej raha hoon."
        else "${c.name} ki chat khol di, message likha hua hai. Turant bhejne ke liye Setup mein Accessibility allow kijiye; abhi Send dabaiye."
    }

    private fun sendReply(ctx: Context, text: String): String {
        val act = BadshahNotificationListener.lastReply ?: return "Reply option available nahi hai."
        val ris = act.remoteInputs ?: return "Reply option available nahi hai."
        return try {
            val intent = Intent()
            val b = Bundle()
            ris.forEach { b.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(ris, intent, b)
            act.actionIntent.send(ctx, 0, intent)
            val who = BadshahNotificationListener.lastSender
            BadshahNotificationListener.lastReply = null
            "$who ko reply bhej diya."
        } catch (e: Exception) {
            BadshahNotificationListener.lastReply = null
            Actions.openApp(ctx, "whatsapp")
            "Direct reply nahi ho paaya (notification hat chuka hai). WhatsApp khol diya hai, wahan se bhejiye."
        }
    }

    private fun readMessages(ctx: Context, t: String, owner: String): String {
        if (!Actions.listenerEnabled(ctx)) return "Notification access abhi band hai. Setup mein 'Notification access' allow kijiye."
        val w = t.split(" ").toSet()
        if (w.any { it in setOf("unread", "all", "sab", "notifications", "notification") }) {
            val watched = Assistant.prefs.readApps.split(",").map { it.trim() }
            val active = BadshahNotificationListener.instance?.activeNotifications?.filter { it.packageName in watched } ?: emptyList()
            val lines = active.mapNotNull { sbn ->
                val ex = sbn.notification.extras
                val title = ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
                val text = ex.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
                if (title.isNullOrBlank() || text.isNullOrBlank() || text.contains("new messages", true)) null else "$title: $text"
            }.take(5)
            return if (lines.isEmpty()) "Koi unread notification nahi mila." else "$owner, ${lines.size} notification: " + lines.joinToString(". ")
        }
        val name = nameFrom(t, "read", "padho", "padh", "sunao", "latest", "last", "new", "message", "messages", "msg", "whatsapp",
            "dobara", "again", "repeat", "naya", "batao", "notification")
        val all = Assistant.store.list("notif", 60)
        val item = if (name.isBlank()) all.firstOrNull()
        else all.firstOrNull { it.title.lowercase().contains(name) || Actions.skeleton(it.title.substringAfter(" • ")) == Actions.skeleton(name) }
        if (item == null) return "Koi message nahi mila."
        val sender = item.title.substringAfter(" • ")
        val isLatest = all.firstOrNull()?.id == item.id && BadshahNotificationListener.lastReply != null
        if (isLatest) replyWindow = true      // after speaking: 2 s gap, then the mic opens for your reply
        return "$sender ka message: ${item.body}"
    }
}
