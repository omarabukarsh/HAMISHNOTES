// طبقة توافق iOS: تسجيل المحاضرة وتشغيلها (AVFoundation)، واتجاه الصور (ImageIO)
package android.media

import platform.darwin.NSObject
import kotlinx.cinterop.*
import platform.AVFAudio.*
import platform.CoreAudioTypes.*
import platform.Foundation.*
import platform.ImageIO.*
import platform.CoreFoundation.*
import java.net.toNSData

class MediaRecorder(context: android.content.Context? = null) {
    object AudioSource { const val MIC = 1 }
    object OutputFormat { const val MPEG_4 = 2; const val THREE_GPP = 1 }
    object AudioEncoder { const val AAC = 3 }
    private var path: String? = null
    private var bitRate = 64_000
    private var sampleRate = 44_100
    private var rec: AVAudioRecorder? = null

    fun setAudioSource(s: Int) {}
    fun setOutputFormat(f: Int) {}
    fun setAudioEncoder(e: Int) {}
    fun setAudioEncodingBitRate(b: Int) { bitRate = b }
    fun setAudioSamplingRate(r: Int) { sampleRate = r }
    fun setAudioChannels(n: Int) {}
    fun setOutputFile(p: String) { path = p }
    fun prepare() {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionCategoryOptionDefaultToSpeaker, null)
        session.setActive(true, null)
        val settings = mapOf<Any?, Any?>(
            AVFormatIDKey to kAudioFormatMPEG4AAC.toInt(),
            AVSampleRateKey to sampleRate.toDouble(),
            AVNumberOfChannelsKey to 1,
            AVEncoderBitRateKey to bitRate,
        )
        rec = AVAudioRecorder(NSURL.fileURLWithPath(path ?: throw IllegalStateException("no output")), settings, null)
            ?: throw IllegalStateException("recorder")
        if (rec?.prepareToRecord() != true) throw IllegalStateException("prepare")
    }
    fun start() { if (rec?.record() != true) throw IllegalStateException("record (microphone permission?)") }
    fun stop() { rec?.stop() }
    fun pause() { rec?.pause() }
    fun resume() { rec?.record() }
    fun reset() {}
    fun release() { rec = null }
    val maxAmplitude: Int get() = rec?.let { it.updateMeters(); ((it.peakPowerForChannel(0u) + 160f) / 160f * 32767).toInt() } ?: 0
}

class MediaPlayer {
    private var player: AVAudioPlayer? = null
    private var onDone: ((MediaPlayer) -> Unit)? = null
    private var delegate: NSObject? = null

    fun setDataSource(path: String) {
        player = AVAudioPlayer(NSURL.fileURLWithPath(path), null) ?: throw java.io.IOException("audio")
    }
    fun prepare() {
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, null)
        AVAudioSession.sharedInstance().setActive(true, null)
        player?.prepareToPlay()
    }
    fun start() { player?.play() }
    fun pause() { player?.pause() }
    fun stop() { player?.stop() }
    fun release() { player?.stop(); player = null }
    fun seekTo(ms: Int) { player?.currentTime = ms / 1000.0 }
    val currentPosition: Int get() = ((player?.currentTime ?: 0.0) * 1000).toInt()
    val duration: Int get() = ((player?.duration ?: 0.0) * 1000).toInt()
    val isPlaying: Boolean get() = player?.playing == true
    fun setOnCompletionListener(l: (MediaPlayer) -> Unit) {
        onDone = l
        val d = object : NSObject(), AVAudioPlayerDelegateProtocol {
            override fun audioPlayerDidFinishPlaying(player: AVAudioPlayer, successfully: Boolean) {
                com.hamishnotes.app.IosPlatform.runOnMain { onDone?.invoke(this@MediaPlayer) }
            }
        }
        delegate = d
        player?.delegate = d
    }
}

class ExifInterface(input: java.io.InputStream) {
    private val orientation: Int = runCatching {
        val data = input.readBytes().toNSData()
        val src = CGImageSourceCreateWithData(CFBridgingRetain(data) as CFDataRef?, null)
        val props = CGImageSourceCopyPropertiesAtIndex(src, 0u, null)
        @Suppress("UNCHECKED_CAST")
        val dict = CFBridgingRelease(props) as? Map<Any?, Any?>
        (dict?.get("Orientation") as? NSNumber)?.intValue ?: 1
    }.getOrDefault(1)

    constructor(path: String) : this(java.io.FileInputStream(path))
    fun getAttributeInt(tag: String, default: Int): Int = if (tag == TAG_ORIENTATION) orientation else default
    fun getAttribute(tag: String): String? = if (tag == TAG_ORIENTATION) orientation.toString() else null

    companion object {
        const val TAG_ORIENTATION = "Orientation"
        const val ORIENTATION_NORMAL = 1
        const val ORIENTATION_ROTATE_180 = 3
        const val ORIENTATION_ROTATE_90 = 6
        const val ORIENTATION_ROTATE_270 = 8
        const val ORIENTATION_UNDEFINED = 0
    }
}
