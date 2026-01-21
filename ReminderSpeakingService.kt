package com.senseway.karnataka

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

class ReminderSpeakingService : Service(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var reminderText: String = ""
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        reminderText = intent?.getStringExtra("REMINDER_TEXT") ?: "Reminder"
        
        // Start Foreground immediately to avoid ANR/Crash
        val notification = NotificationUtils.createNotification(this, "Reminder: $reminderText")
        startForeground(NotificationUtils.NOTIFICATION_ID + 1, notification)
        
        // If TTS is already ready (unlikely on fresh start, but possible if service reused), speak
        if (tts != null) {
            // Wait for onInit
        }
        
        return START_NOT_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            speakReminder()
        } else {
            Log.e("ReminderService", "TTS Init failed")
            stopSelf()
        }
    }

    private fun speakReminder() {
        if (reminderText.isNotEmpty()) {
            val textToSpeak = "Reminder. Reminder. $reminderText"
            
            // Speak 3 times effectively? Or just once clearly
            tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, "reminder")
            
            // Stop service after speaking (approximate duration)
            // Or use OnUtteranceProgressListener. simplified here with delay
            val delay = 10000L 
            handler.postDelayed({
                stopSelf()
            }, delay)
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
