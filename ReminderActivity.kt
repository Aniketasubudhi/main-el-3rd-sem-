package com.senseway.karnataka

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class ReminderActivity : AppCompatActivity() {

    private lateinit var etReminderText: EditText
    private lateinit var etTime: EditText
    private lateinit var btnSetReminder: Button
    private lateinit var btnVoiceInput: ImageButton
    private lateinit var tvStatus: TextView

    private val voiceAssistant by lazy { VoiceAssistant.getInstance(this) }
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false

    // New states for the flow
    private enum class VoiceState { IDLE, ASKING_CONTENT, ASKING_MODE, ASKING_DURATION, ASKING_TIME }
    private var currentVoiceState = VoiceState.IDLE

    private val handler = Handler(Looper.getMainLooper())
    private var checkRunnable: Runnable? = null
    
    // To store intermediate data
    private var reminderContent: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reminder)

        etReminderText = findViewById(R.id.etReminderText)
        etTime = findViewById(R.id.etTime)
        btnSetReminder = findViewById(R.id.btnSetReminder)
        btnVoiceInput = findViewById(R.id.btnVoiceInput)
        tvStatus = findViewById(R.id.tvStatus)

        btnSetReminder.setOnClickListener {
            // Manual entry fallback - determine if it looks like a duration or time? 
            // For simplicity, manual button assumes "Duration" or tries to be smart.
            // Let's just use the existing simple parser for manual button to avoid breaking it,
            // or we could try to interpret. 
            parseAndSetReminder(isDuration = true) // Default behavior for manual button preservation
        }

        btnVoiceInput.setOnClickListener {
            startVoiceFlow()
        }

        initializeSpeechRecognizer()
        
        // Auto-start voice flow
        if (checkPermission()) {
            handler.postDelayed({
                startVoiceFlow()
            }, 1000)
        } else {
            requestPermission()
        }
    }

    private fun startVoiceFlow() {
        if (!checkPermission()) {
            requestPermission()
            return
        }
        
        currentVoiceState = VoiceState.ASKING_CONTENT
        voiceAssistant.speak("What is the reminder for?")
        updateStatus("Say reminder text...")
        waitForTtsAndListen()
    }

    private fun handleVoiceInput(text: String) {
        val lowerText = text.lowercase()
        updateStatus("Heard: $text")

        when (currentVoiceState) {
            VoiceState.ASKING_CONTENT -> {
                reminderContent = text
                etReminderText.setText(reminderContent)
                voiceAssistant.speak("Do you want to set a timer or an alarm?")
                currentVoiceState = VoiceState.ASKING_MODE
                waitForTtsAndListen()
            }
            VoiceState.ASKING_MODE -> {
                if (lowerText.contains("timer")) {
                    voiceAssistant.speak("For how long?")
                    currentVoiceState = VoiceState.ASKING_DURATION
                    waitForTtsAndListen()
                } else if (lowerText.contains("alarm")) {
                    voiceAssistant.speak("At what time?")
                    currentVoiceState = VoiceState.ASKING_TIME
                    waitForTtsAndListen()
                } else {
                    voiceAssistant.speak("Please say timer or alarm.")
                    waitForTtsAndListen()
                }
            }
            VoiceState.ASKING_DURATION -> {
                etTime.setText(text)
                parseAndSetReminder(isDuration = true, inputTime = text)
                currentVoiceState = VoiceState.IDLE
            }
            VoiceState.ASKING_TIME -> {
                etTime.setText(text)
                parseAndSetReminder(isDuration = false, inputTime = text)
                currentVoiceState = VoiceState.IDLE
            }
            else -> {}
        }
    }

    private fun parseAndSetReminder(isDuration: Boolean, inputTime: String = etTime.text.toString()) {
        val content = if (reminderContent.isNotEmpty()) reminderContent else etReminderText.text.toString().trim()
        val timeText = inputTime.trim()

        if (content.isEmpty() || timeText.isEmpty()) {
            voiceAssistant.speak("Please provide reminder details.")
            return
        }

        if (isDuration) {
            parseDurationAndSet(content, timeText)
        } else {
            parseAbsoluteTimeAndSet(content, timeText)
        }
    }

    private fun parseDurationAndSet(content: String, timeText: String) {
        var minutes = 0L
        val lowerTime = timeText.lowercase()
        val digits = lowerTime.filter { it.isDigit() }
        
        if (digits.isNotEmpty()) {
            try {
                val num = digits.toLong()
                if (lowerTime.contains("hour")) {
                    minutes = num * 60
                } else {
                    minutes = num // Default to minutes
                }
            } catch (e: Exception) {
                minutes = 0
            }
        }
        
        if (minutes <= 0) {
            voiceAssistant.speak("I couldn't understand the duration. Please say something like 5 minutes.")
            if (currentVoiceState == VoiceState.ASKING_DURATION) {
                 waitForTtsAndListen()
            }
            return
        }

        setAlarm(content, System.currentTimeMillis() + minutes * 60 * 1000)
    }

    private fun parseAbsoluteTimeAndSet(content: String, timeText: String) {
        // Simple logic to parse times like "5 pm", "17:00", "6:30 am"
        val calendar = java.util.Calendar.getInstance()
        val now = System.currentTimeMillis()
        
        val lowerTime = timeText.lowercase().replace(".", "").replace(":", " ")
        // Extract numbers
        val parts = lowerTime.split(" ").filter { it.isNotEmpty() }
        var hour = -1
        var minute = 0
        var isPm = lowerTime.contains("pm")
        var isAm = lowerTime.contains("am")
        
        // Try to find digits
        val digitParts = parts.filter { it.all { char -> char.isDigit() } }
        
        if (digitParts.isNotEmpty()) {
            try {
                hour = digitParts[0].toInt()
                if (digitParts.size > 1) {
                    minute = digitParts[1].toInt()
                }
            } catch (e: Exception) {
                // Parse error
            }
        }

        if (hour != -1) {
            // Adjust for AM/PM
            if (isPm && hour < 12) hour += 12
            if (isAm && hour == 12) hour = 0
            
            calendar.set(java.util.Calendar.HOUR_OF_DAY, hour)
            calendar.set(java.util.Calendar.MINUTE, minute)
            calendar.set(java.util.Calendar.SECOND, 0)
            calendar.set(java.util.Calendar.MILLISECOND, 0)
            
            if (calendar.timeInMillis <= now) {
                // If time has passed today, move to tomorrow
                calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            
            setAlarm(content, calendar.timeInMillis)
        } else {
            voiceAssistant.speak("I couldn't understand the time. Please say something like 5 PM.")
            if (currentVoiceState == VoiceState.ASKING_TIME) {
                 waitForTtsAndListen()
            }
        }
    }

    private fun setAlarm(content: String, triggerTime: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                 val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                 startActivity(intent)
                 Toast.makeText(this, "Please allow exact alarms", Toast.LENGTH_LONG).show()
                 return
            }
        }

        val intent = Intent(this, ReminderReceiver::class.java).apply {
            putExtra("REMINDER_TEXT", content)
        }
        
        val pendingIntent = PendingIntent.getBroadcast(
            this, 
            0, 
            intent, 
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        
        try {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTime,
                pendingIntent
            )
            
            val diff = triggerTime - System.currentTimeMillis()
            val minutes = diff / 60000
            val msg = if (minutes < 60) "Reminder set for $minutes minutes from now." else "Reminder set."
            
            voiceAssistant.speak("Set for $content.")
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            
            handler.postDelayed({ finish() }, 4000)
            
        } catch (e: Exception) {
            Log.e("ReminderActivity", "Error setting alarm", e)
            voiceAssistant.speak("Error setting reminder.")
        }
    }

    private fun waitForTtsAndListen() {
        // Clear any existing runnable to prevent double-scheduling
        checkRunnable?.let { handler.removeCallbacks(it) }
        
        val checkInterval = 200L
        checkRunnable = object : Runnable {
            override fun run() {
                if (isDestroyed || isFinishing) return // Safety check

                if (voiceAssistant.isSpeaking()) {
                    handler.postDelayed(this, checkInterval)
                } else {
                    // Small delay to ensure TTS fully releases audio focus (optional but helpful)
                    handler.postDelayed({ 
                        if (!isDestroyed && !isFinishing) { 
                            startListening() 
                        }
                    }, 300) 
                }
            }
        }
        handler.post(checkRunnable!!)
    }

    private fun startListening() {
        if (!checkPermission()) return
        
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN") // Use a specific locale if possible
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        
        try {
            // Ensure we don't start if already listening or invalid
            speechRecognizer?.startListening(intent)
            isListening = true
            updateStatus("Listening...")
        } catch (e: Exception) {
            Log.e("ReminderActivity", "Error starting listening", e)
            updateStatus("Error: ${e.message}")
            // Don't auto-retry endlessly on error here
        }
    }
    
    private fun initializeSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { isListening = false }
                
                override fun onError(error: Int) {
                    isListening = false
                    Log.d("ReminderActivity", "Speech Error: $error")
                    // Handle No Match specifically, avoid infinite loops on other errors
                    if (currentVoiceState != VoiceState.IDLE) {
                       if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                           voiceAssistant.speak("I didn't catch that.")
                           waitForTtsAndListen()
                       }
                    }
                }
                
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        handleVoiceInput(matches[0])
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun updateStatus(text: String) {
        tvStatus.text = text
    }

    private fun checkPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    
    private fun requestPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
    }
    
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
             handler.postDelayed({ startVoiceFlow() }, 1000)
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Stop background service to free mic
        val intent = Intent(this, VoiceService::class.java).apply {
            action = VoiceService.ACTION_STOP_LISTENING
        }
        startService(intent)
    }

    override fun onPause() {
        super.onPause()
        // Critical: Stop everything to prevent crashes and mic lock
        handler.removeCallbacksAndMessages(null) // Remove all pending runnables
        
        voiceAssistant.stop()
        
        speechRecognizer?.stopListening()
        speechRecognizer?.cancel() // Ensure it is cancelled
        isListening = false
        
        // Restart background service
        val intent = Intent(this, VoiceService::class.java).apply {
            action = VoiceService.ACTION_START_LISTENING
            putExtra(VoiceService.EXTRA_LANGUAGE, "en-IN")
        }
        startService(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
    }
}
