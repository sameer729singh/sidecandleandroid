package com.sidecandle.app.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Coordinates distinctive sound playback, haptic vibration patterns, and Android Text-to-Speech
 * spoken voice alerts, honoring each user toggle independently.
 */
class AlertFeedbackPlayer(private val context: Context) {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var releaseToneRunnable: Runnable? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpokenText: String? = null
    private var pendingSpeechRate: Float = 1.0f
    private var activeRingtone: Ringtone? = null
    private var activeToneGenerator: ToneGenerator? = null

    fun playFeedback(
        alertType: TradingAlertType,
        priority: AlertPriority,
        spokenMessage: String,
        preferences: AlertPreferences
    ) {
        if (!preferences.masterEnabled) return

        if (preferences.soundEnabled) {
            playDistinctiveSound(alertType, priority)
        }
        if (preferences.vibrationEnabled) {
            vibrateForAlert(alertType, priority)
        }
        if (preferences.shouldSpeakVoice(alertType, priority) && spokenMessage.isNotBlank()) {
            speakMessage(spokenMessage, preferences.voiceSpeechRate)
        }
    }

    fun stopAll() {
        synchronized(lock) {
            releaseToneRunnable?.let { mainHandler.removeCallbacks(it) }
            releaseToneRunnable = null
            pendingSpokenText = null
            runCatching { tts?.stop() }
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
            runCatching {
                activeToneGenerator?.stopTone()
                activeToneGenerator?.release()
            }
            activeToneGenerator = null
            runCatching { getVibrator()?.cancel() }
        }
    }

    fun shutdown() {
        stopAll()
        synchronized(lock) {
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
        }
    }

    private fun playDistinctiveSound(alertType: TradingAlertType, priority: AlertPriority) {
        synchronized(lock) {
            releaseToneRunnable?.let { mainHandler.removeCallbacks(it) }
            releaseToneRunnable = null
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
            runCatching {
                activeToneGenerator?.stopTone()
                activeToneGenerator?.release()
            }
            activeToneGenerator = null

            // 1. Play distinctive tone burst via ToneGenerator for instant directional audio cue
            val toneType = when (alertType) {
                TradingAlertType.BUY -> ToneGenerator.TONE_PROP_ACK
                TradingAlertType.SELL -> ToneGenerator.TONE_PROP_BEEP2
                TradingAlertType.WARNING -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
                TradingAlertType.INFORMATION -> ToneGenerator.TONE_PROP_BEEP
            }
            val durationMs = when (priority) {
                AlertPriority.CRITICAL -> 450
                AlertPriority.HIGH -> 350
                AlertPriority.MEDIUM -> 250
                AlertPriority.LOW -> 180
            }
            runCatching {
                val stream = if (priority == AlertPriority.CRITICAL) {
                    AudioManager.STREAM_ALARM
                } else {
                    AudioManager.STREAM_NOTIFICATION
                }
                val tg = ToneGenerator(stream, 88)
                activeToneGenerator = tg
                tg.startTone(toneType, durationMs)
                val cleanup = Runnable {
                    synchronized(lock) {
                        if (activeToneGenerator === tg) {
                            runCatching {
                                tg.stopTone()
                                tg.release()
                            }
                            activeToneGenerator = null
                            releaseToneRunnable = null
                        }
                    }
                }
                releaseToneRunnable = cleanup
                mainHandler.postDelayed(cleanup, durationMs + 150L)
            }

            // 2. Also trigger system alert chime for critical/high alerts
            if (priority.isCriticalOrHigh) {
                runCatching {
                    val uri = RingtoneManager.getDefaultUri(
                        if (alertType == TradingAlertType.WARNING) RingtoneManager.TYPE_ALARM
                        else RingtoneManager.TYPE_NOTIFICATION
                    ) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    if (uri != null) {
                        val ringtone = RingtoneManager.getRingtone(context.applicationContext, uri)
                        ringtone?.audioAttributes = AudioAttributes.Builder()
                            .setUsage(
                                if (priority == AlertPriority.CRITICAL) AudioAttributes.USAGE_ALARM
                                else AudioAttributes.USAGE_NOTIFICATION_EVENT
                            )
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        ringtone?.play()
                        activeRingtone = ringtone
                    }
                }
            }
        }
    }

    private fun vibrateForAlert(alertType: TradingAlertType, priority: AlertPriority) {
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = when (alertType) {
                TradingAlertType.BUY -> longArrayOf(0, 180, 90, 260)
                TradingAlertType.SELL -> longArrayOf(0, 140, 80, 140, 80, 280)
                TradingAlertType.WARNING -> longArrayOf(0, 320, 120, 320, 120, 320)
                TradingAlertType.INFORMATION -> if (priority.isCriticalOrHigh) {
                    longArrayOf(0, 200, 100, 200)
                } else {
                    longArrayOf(0, 160)
                }
            }
            val effect = VibrationEffect.createWaveform(pattern, -1)
            vibrator.vibrate(effect)
        }
    }

    private fun speakMessage(message: String, speechRate: Float) {
        synchronized(lock) {
            pendingSpeechRate = speechRate.coerceIn(0.6f, 1.6f)
            if (ttsReady && tts != null) {
                speakNowLocked(message, pendingSpeechRate)
                return
            }
            pendingSpokenText = message
            if (tts == null) {
                tts = TextToSpeech(context.applicationContext) { status ->
                    synchronized(lock) {
                        if (status == TextToSpeech.SUCCESS) {
                            ttsReady = true
                            val localeRes = tts?.setLanguage(Locale.US)
                            if (localeRes == TextToSpeech.LANG_MISSING_DATA || localeRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                                tts?.setLanguage(Locale.getDefault())
                            }
                            tts?.setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            val queued = pendingSpokenText
                            pendingSpokenText = null
                            if (!queued.isNullOrBlank()) {
                                speakNowLocked(queued, pendingSpeechRate)
                            }
                        } else {
                            Log.w(TAG, "TextToSpeech initialization failed with status=$status")
                            ttsReady = false
                            pendingSpokenText = null
                        }
                    }
                }
            }
        }
    }

    private fun speakNowLocked(message: String, speechRate: Float) {
        runCatching {
            tts?.setSpeechRate(speechRate.coerceIn(0.6f, 1.6f))
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "side_candle_alert_${System.currentTimeMillis()}")
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(VibratorManager::class.java)
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    companion object {
        private const val TAG = "AlertFeedbackPlayer"
    }
}
