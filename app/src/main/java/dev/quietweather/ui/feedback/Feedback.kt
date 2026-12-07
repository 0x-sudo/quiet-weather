package dev.quietweather.ui.feedback

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants as Haptic
import android.view.View
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.findViewTreeLifecycleOwner
import dev.quietweather.data.FeedbackPrefs
import dev.quietweather.data.FeedbackSounds
import dev.quietweather.data.FeedbackSettings
import dev.quietweather.data.HapticIntensity
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

val LocalFeedback = staticCompositionLocalOf { Feedback.forView(null) }

@Composable
fun rememberFeedback(): Feedback {
    val view = LocalView.current
    val feedback = remember(view) { Feedback.forView(view) }
    LifecycleResumeEffect(feedback) { onPauseOrDispose { feedback.releaseSound() } }
    DisposableEffect(feedback) { onDispose { feedback.close() } }
    return feedback
}

/** One controller per UI host. Emit only from explicit user actions, on the main thread. */
@MainThread
class Feedback private constructor(private var view: View?) : AutoCloseable {
    private var sound: ConfirmationSound? = null
    @Volatile private var generation = 0
    private var nextTouch = 0L
    private var nextConfirmation = 0L
    private var nextScrub = 0L
    private var lastScrubIndex: Int? = null

    init {
        view?.context?.applicationContext?.let(FeedbackDevice::prepare)
    }

    companion object {
        /** Receivers without a UI host pass null. A background Context cannot produce feedback. */
        fun forView(view: View?): Feedback = Feedback(view)
    }

    fun tick() = emit(Cue.TICK)
    fun toggle(on: Boolean) = emit(if (on) Cue.ON else Cue.OFF)
    fun threshold() = emit(Cue.THRESHOLD)
    fun reject() = emit(Cue.REJECT)

    /** Manual refresh succeeded or a new place was saved. The only cue with sound. */
    fun confirm() = emit(Cue.CONFIRM)

    /** A refresh or save has become likely. Decode off the UI thread, without playing anything. */
    fun prepareConfirmation() {
        val host = activeView() ?: return
        if (!host.isSoundEffectsEnabled || FeedbackDevice.settings?.value?.sounds == FeedbackSounds.OFF) return
        val token = generation
        val app = host.context.applicationContext
        feedbackIO.launch { confirmationSound(app, token) }
    }

    /** From a user's slider change only. Drop intermediate frames; never queue a trailing tick. */
    fun scrub(index: Int) {
        if (index < 0 || index == lastScrubIndex) return
        lastScrubIndex = index
        val now = SystemClock.uptimeMillis()
        if (now < nextScrub) return
        nextScrub = now + 90
        emit(Cue.SCRUB)
    }

    private fun emit(cue: Cue) {
        val host = activeView() ?: return
        if (cue != Cue.SCRUB) lastScrubIndex = null
        val now = SystemClock.uptimeMillis()
        if (cue == Cue.CONFIRM) {
            if (now < nextConfirmation) return
            nextConfirmation = now + 350
        }
        val settings = FeedbackDevice.settings?.value ?: return
        if (now >= nextTouch && settings.haptics != HapticIntensity.OFF && host.isHapticFeedbackEnabled) {
            nextTouch = now + 40
            val subtle = settings.haptics == HapticIntensity.SUBTLE
            if (cue != Cue.CONFIRM || FeedbackDevice.confirmation?.invoke(subtle) != true) {
                host.performHapticFeedback(cue.effect(subtle))
            }
        }
        if (cue == Cue.CONFIRM && settings.sounds != FeedbackSounds.OFF && host.isSoundEffectsEnabled) {
            val token = generation
            val app = host.context.applicationContext
            feedbackIO.launch {
                val chime = confirmationSound(app, token) ?: return@launch
                val sample = withTimeoutOrNull(150) { chime.sample.await() } ?: return@launch
                if (sample == 0) {
                    if (sound === chime) { chime.release(); sound = null }
                    return@launch
                }
                if (SystemClock.uptimeMillis() - now > 150 || generation != token || !allowsSound(app)) return@launch
                val visible = withContext(Dispatchers.Main.immediate) { activeView()?.isSoundEffectsEnabled == true }
                if (visible && token == generation && SystemClock.uptimeMillis() - now <= 150) chime.play(sample)
            }
        }
    }

    private fun confirmationSound(context: Context, token: Int): ConfirmationSound? {
        if (generation != token || !allowsSound(context)) return null
        return sound ?: ConfirmationSound(context).also { sound = it }
    }

    private fun activeView(): View? {
        val host = view ?: return null
        if (!host.isAttachedToWindow || !host.isShown || host.windowVisibility != View.VISIBLE ||
            !host.hasWindowFocus() || !FeedbackDevice.interactive
        ) return null
        val lifecycle = host.findViewTreeLifecycleOwner()?.lifecycle
        return host.takeUnless { lifecycle != null && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    }

    private fun allowsSound(context: Context): Boolean {
        val mode = FeedbackDevice.settings?.value?.sounds ?: return false
        if (mode == FeedbackSounds.OFF) return false
        if (mode == FeedbackSounds.AUTO &&
            Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 0) == 0
        ) return false
        return context.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter ==
            NotificationManager.INTERRUPTION_FILTER_ALL
    }

    internal fun releaseSound() {
        generation++
        feedbackIO.launch {
            sound?.release()
            sound = null
        }
    }

    override fun close() {
        view = null
        releaseSound()
    }
}

// Settings, system services and the pool share a serial IO dispatcher. View calls stay on main.
private val feedbackIO = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

private object FeedbackDevice : BroadcastReceiver() {
    private var started = false
    @Volatile var interactive = false
        private set
    @Volatile var settings: StateFlow<FeedbackSettings>? = null
        private set
    @Volatile var confirmation: ((Boolean) -> Boolean)? = null
        private set

    @MainThread
    fun prepare(app: Context) {
        if (started) return
        started = true
        feedbackIO.launch {
            settings = FeedbackPrefs.settings(app)
            app.registerReceiver(this@FeedbackDevice, IntentFilter().apply {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            })
            refreshPower(app)
            confirmation = confirmationEffect(app)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_SCREEN_OFF) interactive = false
        feedbackIO.launch { refreshPower(context) }
    }

    private fun refreshPower(context: Context) {
        val power = context.getSystemService(PowerManager::class.java)
        interactive = power?.isInteractive == true && !power.isPowerSaveMode
    }
}

private enum class Cue {
    TICK, SCRUB, ON, OFF, THRESHOLD, REJECT, CONFIRM;

    fun effect(subtle: Boolean): Int {
        val segments = Build.VERSION.SDK_INT >= 34
        return when (this) {
            TICK -> when {
                !segments -> if (subtle) Haptic.CLOCK_TICK else Haptic.KEYBOARD_TAP
                subtle -> Haptic.SEGMENT_FREQUENT_TICK
                else -> Haptic.SEGMENT_TICK
            }
            SCRUB -> if (segments) Haptic.SEGMENT_FREQUENT_TICK else Haptic.CLOCK_TICK
            ON -> if (segments) Haptic.TOGGLE_ON else Haptic.KEYBOARD_TAP
            OFF -> if (segments) Haptic.TOGGLE_OFF else Haptic.CLOCK_TICK
            THRESHOLD -> if (segments) Haptic.GESTURE_THRESHOLD_ACTIVATE else Haptic.CLOCK_TICK
            REJECT -> if (Build.VERSION.SDK_INT >= 30) Haptic.REJECT else Haptic.KEYBOARD_TAP
            CONFIRM -> if (Build.VERSION.SDK_INT >= 30) Haptic.CONFIRM else Haptic.KEYBOARD_TAP
        }
    }
}

@Suppress("DEPRECATION") // API 31–32 use the legacy touch setting and audio attributes.
private fun confirmationEffect(context: Context): ((Boolean) -> Boolean)? {
    if (Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.VIBRATE) != PackageManager.PERMISSION_GRANTED
    ) return null
    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return null
    val click = VibrationEffect.Composition.PRIMITIVE_CLICK
    val tail = VibrationEffect.Composition.PRIMITIVE_LOW_TICK
    if (!vibrator.areAllPrimitivesSupported(click)) return null
    val soft = VibrationEffect.startComposition().addPrimitive(click, 0.22f).compose()
    val normal = if (vibrator.areAllPrimitivesSupported(tail)) {
        VibrationEffect.startComposition().addPrimitive(click, 0.35f).addPrimitive(tail, 0.20f, 12).compose()
    } else null
    val play: (VibrationEffect) -> Unit = if (Build.VERSION.SDK_INT >= 33) {
        val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
        fun(effect: VibrationEffect) { vibrator.vibrate(effect, attributes) }
    } else {
        val resolver = context.contentResolver
        val enabled = AtomicBoolean(false)
        val setting = Settings.System.HAPTIC_FEEDBACK_ENABLED
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                enabled.set(Settings.System.getInt(resolver, setting, 1) != 0)
            }
        }
        resolver.registerContentObserver(Settings.System.getUriFor(setting), false, observer)
        observer.onChange(false)
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        fun(effect: VibrationEffect) { if (enabled.get()) vibrator.vibrate(effect, attributes) }
    }
    return { subtle ->
        val effect = if (subtle) soft else normal
        if (effect != null) play(effect)
        effect != null
    }
}
