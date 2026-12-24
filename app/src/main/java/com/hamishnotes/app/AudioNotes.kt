package com.hamishnotes.app

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * تسجيل صوت المحاضرة مربوطًا بالكتابة: كل خط يُحفظ معه وقت كتابته،
 * فالنقر على خط كُتب أثناء التسجيل يشغّل الصوت من تلك اللحظة.
 */
object AudioNotes {
    class Rec(val id: String, val docId: String, val start: Long, val durationMs: Long)

    private lateinit var ctx: Context
    private val recs = mutableStateMapOf<String, List<Rec>>()

    var recordingDoc by mutableStateOf<String?>(null)
        private set
    var recElapsed by mutableStateOf(0L)
        private set
    /** مستوى الصوت (0..1) في آخر اللحظات، الأحدث أخيرًا: يرسمه مؤشر نافذة التسجيل. */
    val levels = mutableStateListOf<Float>()
    private var recStart = 0L
    private var recId = ""
    private var recorder: MediaRecorder? = null
    private var tickJob: Job? = null

    var playing by mutableStateOf<Rec?>(null)
        private set
    var playPos by mutableStateOf(0L)
        private set
    var paused by mutableStateOf(false)
        private set
    private var player: MediaPlayer? = null
    private var playJob: Job? = null

    fun init(context: Context) {
        ctx = context.applicationContext
    }

    private fun dir(docId: String) = File(File(ctx.filesDir, "audio"), docId).also { it.mkdirs() }
    private fun fileOf(r: Rec) = File(dir(r.docId), r.id + ".m4a")

    private fun read(docId: String): List<Rec> = try {
        val a = JSONArray(File(dir(docId), "index.json").readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Rec(o.getString("id"), docId, o.getLong("s"), o.getLong("d"))
        }
    } catch (t: Throwable) {
        emptyList()
    }

    fun list(docId: String): List<Rec> {
        if (!recs.containsKey(docId)) recs[docId] = read(docId)
        return recs[docId] ?: emptyList()
    }

    /** ما حُمّل من تسجيلات المستند، دون قراءة من القرص؛ null = لم يُحمَّل بعد. */
    fun known(docId: String): List<Rec>? = recs[docId]

    /** يحمّل تسجيلات المستند خارج الخيط الرئيسي. */
    suspend fun loadList(docId: String) {
        if (recs.containsKey(docId) || !::ctx.isInitialized) return
        val l = withContext(Dispatchers.IO) { read(docId) }
        if (!recs.containsKey(docId)) recs[docId] = l
    }

    private fun save(docId: String, l: List<Rec>) {
        recs[docId] = l
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("s", it.start).put("d", it.durationMs)) }
        try {
            File(dir(docId), "index.json").writeText(a.toString())
        } catch (t: Throwable) {
        }
    }

    // ---------- التسجيل ----------

    fun start(docId: String): Boolean {
        if (recordingDoc != null || !Premium.confirm()) return false
        stopPlayback()
        recId = UUID.randomUUID().toString()
        val out = File(dir(docId), "$recId.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recStart = System.currentTimeMillis()
            recordingDoc = docId
            recElapsed = 0L
            levels.clear()
            repeat(LEVELS) { levels.add(0f) }
            tickJob = AppController.scope.launch {
                while (isActive) {
                    // الوقت يُعرض بالثواني: لا يتغير إلا معها كي لا يعاد رسم الشريط عشر مرات في الثانية
                    val ms = System.currentTimeMillis() - recStart
                    if (ms / 1000 != recElapsed / 1000) recElapsed = ms
                    val peak = try {
                        r.maxAmplitude
                    } catch (t: Throwable) {
                        0
                    }
                    levels.removeAt(0)
                    levels.add(soundLevel(peak))
                    delay(100)
                }
            }
            true
        } catch (t: Throwable) {
            try {
                r.release()
            } catch (e: Throwable) {
            }
            out.delete()
            false
        }
    }

    /** ينهي التسجيل ويحفظه؛ false إن كان أقصر من ثانية ونصف فأُهمل. */
    fun stop(): Boolean {
        val docId = recordingDoc ?: return false
        tickJob?.cancel()
        val dur = System.currentTimeMillis() - recStart
        try {
            recorder?.stop()
        } catch (t: Throwable) {
        }
        try {
            recorder?.release()
        } catch (t: Throwable) {
        }
        recorder = null
        recordingDoc = null
        val keep = dur > 1500
        if (keep) save(docId, list(docId) + Rec(recId, docId, recStart, dur))
        else File(dir(docId), "$recId.m4a").delete()
        return keep
    }

    fun delete(r: Rec) {
        if (playing?.id == r.id) stopPlayback()
        fileOf(r).delete()
        save(r.docId, list(r.docId).filter { it.id != r.id })
    }

    // ---------- التشغيل ----------

    /** التسجيل الذي كان يعمل وقت كتابة خط (t)، إن وُجد. */
    fun recAt(docId: String, t: Long): Rec? =
        if (t <= 0) null else list(docId).firstOrNull { t >= it.start && t <= it.start + it.durationMs }

    fun play(r: Rec, fromMs: Long) {
        stopPlayback()
        val p = MediaPlayer()
        try {
            p.setDataSource(fileOf(r).absolutePath)
            p.prepare()
            p.seekTo(fromMs.coerceIn(0L, (r.durationMs - 500).coerceAtLeast(0L)).toInt())
            p.start()
            p.setOnCompletionListener { stopPlayback() }
            player = p
            playing = r
            paused = false
            playJob = AppController.scope.launch {
                while (isActive) {
                    playPos = try {
                        p.currentPosition.toLong()
                    } catch (t: Throwable) {
                        0L
                    }
                    delay(400)
                }
            }
        } catch (t: Throwable) {
            p.release()
            AppController.say(MsgKind.ERROR, L("تعذر تشغيل التسجيل", "Could not play the recording"))
        }
    }

    fun togglePause() {
        val p = player ?: return
        if (paused) p.start() else p.pause()
        paused = !paused
    }

    fun seekBy(ms: Long) {
        val p = player ?: return
        p.seekTo((p.currentPosition + ms).coerceAtLeast(0L).toInt())
    }

    fun stopPlayback() {
        playJob?.cancel()
        try {
            player?.stop()
        } catch (t: Throwable) {
        }
        player?.release()
        player = null
        playing = null
        paused = false
    }
}

/** عدد أعمدة مؤشر الصوت. */
internal const val LEVELS = 26

/** ذروة الميكروفون (0..32767) إلى ارتفاع مرئي (0..1) بمقياس الديسيبل: الهمس يظهر والصراخ لا يتجاوز الحد. */
internal fun soundLevel(peak: Int): Float {
    if (peak <= 0) return 0f
    val db = 20.0 * kotlin.math.log10(peak / 32767.0)
    return ((db + 50.0) / 50.0).toFloat().coerceIn(0f, 1f)
}

fun mmss(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}
