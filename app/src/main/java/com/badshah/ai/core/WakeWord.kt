
package com.badshah.ai.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import org.vosk.android.RecognitionListener as VoskListener

/**
 * Offline "Hey Badshah" detector (Vosk, small Hindi model).
 * One continuous mic stream: no restarts, no beeps.
 * The model (~40 MB) is downloaded once on first use.
 */
object WakeWord {

    private const val MODEL = "vosk-model-small-hi-0.22"
    private const val MODEL_URL =
        "https://alphacephei.com/vosk/models/$MODEL.zip"

    // Internal Compose state. No JVM setter-name conflict.
    private var _status by mutableStateOf("")

    // Public read-only status for Compose UI.
    val status: String
        get() = _status

    @Volatile
    var installing = false

    @Volatile
    private var starting = false

    @Volatile
    private var wanted = false

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var svc: SpeechService? = null

    private var lastFire = 0L

    private val re = Regex("बाद\\s*(शा|सा)")

    fun setStatus(s: String) {
        Assistant.main.post {
            _status = s
        }
    }

    private fun modelDir(ctx: Context) =
        File(ctx.filesDir, "vosk/$MODEL")

    fun isInstalled(ctx: Context) =
        File(modelDir(ctx), "am").exists()

    /** Blocking. Call from a background thread. */
    fun install(
        ctx: Context,
        progress: (String) -> Unit
    ): Boolean = try {

        val root = File(ctx.filesDir, "vosk")
        root.mkdirs()

        val zip = File(ctx.cacheDir, "vosk-hi.zip")

        val c = URL(MODEL_URL).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000

        val total = c.contentLength

        c.inputStream.use { ins ->
            zip.outputStream().use { out ->

                val buf = ByteArray(65536)
                var done = 0L
                var lastStep = -1

                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break

                    out.write(buf, 0, n)
                    done += n

                    if (total > 0) {
                        val step = (done * 10 / total).toInt()

                        if (step != lastStep) {
                            lastStep = step
                            progress("Wake model download: ${step * 10}%")
                        }
                    }
                }
            }
        }

        progress("Wake model unzip ho raha hai…")

        val rootPath = root.canonicalPath

        ZipInputStream(zip.inputStream()).use { zin ->

            var e = zin.nextEntry

            while (e != null) {

                val f = File(root, e.name)

                if (!f.canonicalPath.startsWith(rootPath + File.separator) &&
                    f.canonicalPath != rootPath
                ) {
                    throw SecurityException("bad zip entry")
                }

                if (e.isDirectory) {
                    f.mkdirs()
                } else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zin.copyTo(it) }
                }

                zin.closeEntry()
                e = zin.nextEntry
            }
        }

        zip.delete()

        isInstalled(ctx)

    } catch (e: Exception) {
        false
    }

    fun start(ctx: Context, onHeard: () -> Unit) {

        if (svc != null || starting) return

        starting = true
        wanted = true

        thread(name = "wake-start") {

            try {

                val m = model ?: Model(
                    modelDir(ctx).absolutePath
                ).also {
                    model = it
                }

                val rec = recognizer ?: Recognizer(
                    m,
                    16000.0f
                ).also {
                    recognizer = it
                }

                rec.reset()

                val s = SpeechService(rec, 16000.0f)

                s.startListening(object : VoskListener {

                    override fun onPartialResult(hypothesis: String?) {
                        heard(hypothesis, "partial", onHeard)
                    }

                    override fun onResult(hypothesis: String?) {
                        heard(hypothesis, "text", onHeard)
                    }

                    override fun onFinalResult(hypothesis: String?) {
                    }

                    override fun onError(exception: Exception?) {
                        setStatus(
                            "Wake error: ${exception?.message}"
                        )
                    }

                    override fun onTimeout() {
                    }
                })

                if (!wanted) {

                    try {
                        s.stop()
                    } catch (_: Exception) {
                    }

                    try {
                        s.shutdown()
                    } catch (_: Exception) {
                    }

                } else {

                    svc = s

                    setStatus(
                        "Wake word ON: \"Hey Badshah\" sun raha hoon (offline)"
                    )
                }

            } catch (e: Exception) {

                setStatus(
                    "Wake word start nahi hua: ${e.message}"
                )

            } finally {
                starting = false
            }
        }
    }

    private fun heard(
        h: String?,
        key: String,
        cb: () -> Unit
    ) {

        if (h == null) return

        val txt = try {
            JSONObject(h).optString(key)
        } catch (_: Exception) {
            ""
        }

        if (txt.isNotEmpty() && re.containsMatchIn(txt)) {

            val now = System.currentTimeMillis()

            if (now - lastFire > 3000) {

                lastFire = now

                Assistant.main.post {
                    cb()
                }
            }
        }
    }

    /** Releases the mic completely. */
    fun pause() {

        wanted = false

        val s = svc
        svc = null

        if (s != null) {

            try {
                s.stop()
            } catch (_: Exception) {
            }

            try {
                s.shutdown()
            } catch (_: Exception) {
            }
        }
    }
}
