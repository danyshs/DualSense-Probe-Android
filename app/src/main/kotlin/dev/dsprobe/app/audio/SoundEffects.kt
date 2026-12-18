package dev.dsprobe.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.dsprobe.app.route.boundary
import java.io.File

private const val MAX_STREAMS = 6
private const val PREFS_NAME = "dsprobe_prefs"
private const val KEY_SFX_ENABLED = "sfx_enabled"
private const val CACHE_DIR_NAME = "dsprobe-sfx-v1"
private const val RATE_MIN = 0.5f
private const val RATE_MAX = 2.0f

/** UI and pad sound feedback player; no-op in previews and tests. */
interface SfxPlayer {
    val enabled: Boolean

    fun toggle()

    fun setSuppressed(suppressed: Boolean)

    fun play(effect: SoundEffect, rate: Float = 1f, volume: Float = 1f)
}

object NoopSfxPlayer : SfxPlayer {
    override val enabled: Boolean = false

    override fun toggle() = Unit

    override fun setSuppressed(suppressed: Boolean) = Unit

    override fun play(effect: SoundEffect, rate: Float, volume: Float) = Unit
}

val LocalSfx = staticCompositionLocalOf<SfxPlayer> { NoopSfxPlayer }

/**
 * Low-latency synthesized sound player backed by [SoundPool]. Writes short WAV files to the app's
 * cache once and degrades silently if audio setup fails.
 */
class SoundEffects(context: Context, private val log: (String) -> Unit) : SfxPlayer {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cooldown = SfxCooldown(SystemClock::uptimeMillis)
    private val sampleIds = HashMap<SoundEffect, Int>()
    private var pool: SoundPool? = null
    private var suppressed = false

    override var enabled: Boolean by mutableStateOf(prefs.getBoolean(KEY_SFX_ENABLED, true))
        private set

    init {
        boundary("sfx init", log) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val built = SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(attrs)
                .build()
            val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            for (effect in SoundEffect.entries) {
                val file = File(dir, "${effect.name.lowercase()}.wav")
                if (!file.isFile || file.length() == 0L) {
                    file.writeBytes(encodeWav(synthesizeEffect(effect)))
                }
                sampleIds[effect] = built.load(file.absolutePath, 1)
            }
            pool = built
        }
    }

    override fun toggle() {
        val next = !enabled
        enabled = next
        prefs.edit().putBoolean(KEY_SFX_ENABLED, next).apply()
        if (next) play(SoundEffect.UI_TAP)
    }

    override fun setSuppressed(suppressed: Boolean) {
        this.suppressed = suppressed
    }

    override fun play(effect: SoundEffect, rate: Float, volume: Float) {
        if (!enabled || suppressed) return
        val soundPool = pool ?: return
        val id = sampleIds[effect] ?: return
        if (!cooldown.allow(effect)) return
        val clampedVol = volume.coerceIn(0f, 1f)
        val clampedRate = rate.coerceIn(RATE_MIN, RATE_MAX)
        soundPool.play(id, clampedVol, clampedVol, 1, 0, clampedRate)
    }

    fun release() {
        pool?.release()
        pool = null
        sampleIds.clear()
    }
}

/** Suppresses UI sound effects while an active audio test (mic or tone) owns the sound path. */
@Composable
fun SuppressSfxWhile(active: Boolean) {
    val sfx = LocalSfx.current
    DisposableEffect(sfx, active) {
        if (active) sfx.setSuppressed(true)
        onDispose { if (active) sfx.setSuppressed(false) }
    }
}
