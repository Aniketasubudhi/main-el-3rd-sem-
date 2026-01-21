package com.senseway.karnataka

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class TransportModeActivity : AppCompatActivity() {

    private lateinit var etSource: EditText
    private lateinit var etDestination: EditText
    private lateinit var btnNavigate: Button
    private lateinit var btnVoiceInput: ImageButton
    private lateinit var tvStatus: TextView

    private val transportHelper by lazy { TransportHelper(this) }
    private val voiceAssistant by lazy { VoiceAssistant.getInstance(this) }

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false

    private enum class VoiceState { IDLE, ASKING_SOURCE_TYPE, LISTENING_SOURCE, LISTENING_DESTINATION }
    private var currentVoiceState = VoiceState.IDLE

    private val handler = Handler(Looper.getMainLooper())
    private var checkRunnable: Runnable? = null
    
    // Constants for string matching
    private val CURRENT_LOCATION_TEXT = "Current Location"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_transport_mode)

        etSource = findViewById(R.id.etSource)
        etDestination = findViewById(R.id.etDestination)
        btnNavigate = findViewById(R.id.btnNavigate)
        btnVoiceInput = findViewById(R.id.btnVoiceInput)
        tvStatus = findViewById(R.id.tvStatus)

        btnNavigate.setOnClickListener {
            startNavigation()
        }

        btnVoiceInput.setOnClickListener {
            startVoiceFlow()
        }

        initializeSpeechRecognizer()
        
        // Auto-start voice flow if permissions are granted
        if (checkPermission()) {
            // Small delay to let the activity settle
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

        // Reset fields if starting over
        if (etSource.text.toString() == CURRENT_LOCATION_TEXT) {
            // keep it
        } else {
             // Maybe don't transparently reset unless desired
        }
        
        currentVoiceState = VoiceState.ASKING_SOURCE_TYPE
        updateStatus("Listening...")
        voiceAssistant.speak("Transport mode. Do you want to start from your current location? Say Yes or No.")
        waitForTtsAndListen()
    }

    private fun startNavigation() {
        val source = etSource.text.toString().trim()
        val destination = etDestination.text.toString().trim()

        if (destination.isEmpty()) {
            voiceAssistant.speak("Please enter a destination.")
            return
        }

        if (source.isEmpty() || source.equals(CURRENT_LOCATION_TEXT, ignoreCase = true)) {
            voiceAssistant.speak("Navigating to $destination from current location.")
            transportHelper.openRouteToDestination(destination)
        } else {
            voiceAssistant.speak("Navigating to $destination from $source.")
            transportHelper.openTransportRoute(source, destination)
        }
        finish() // Close activity after launching maps? Or keep it open? Usually keep open or finish. Let's finish to return to app later.
        // Actually, better to keep it in back stack or finish. Let's not finish immediately in case user comes back.
    }

    private fun handleVoiceInput(text: String) {
        val lowerText = text.lowercase()
        updateStatus("Heard: $text")

        when (currentVoiceState) {
            VoiceState.ASKING_SOURCE_TYPE -> {
                if (lowerText.contains("yes") || lowerText.contains("sure") || lowerText.contains("yeah") || lowerText.contains("okay")) {
                    etSource.setText(CURRENT_LOCATION_TEXT)
                    voiceAssistant.speak("Okay, Current Location. Where do you want to go?")
                    currentVoiceState = VoiceState.LISTENING_DESTINATION
                    waitForTtsAndListen()
                } else if (lowerText.contains("no") || lowerText.contains("not") || lowerText.contains("change")) {
                    etSource.setText("")
                    voiceAssistant.speak("Okay, please say the starting location.")
                    currentVoiceState = VoiceState.LISTENING_SOURCE
                    waitForTtsAndListen()
                } else {
                    voiceAssistant.speak("Please say Yes for current location, or No to specify.")
                    waitForTtsAndListen()
                }
            }
            VoiceState.LISTENING_SOURCE -> {
                etSource.setText(text)
                voiceAssistant.speak("Got it, start from $text. Where do you want to go?")
                currentVoiceState = VoiceState.LISTENING_DESTINATION
                waitForTtsAndListen()
            }
            VoiceState.LISTENING_DESTINATION -> {
                etDestination.setText(text)
                // Proceed to navigate
                currentVoiceState = VoiceState.IDLE
                startNavigation()
            }
            else -> {}
        }
    }

    private fun waitForTtsAndListen() {
        // Stop any previous check
        checkRunnable?.let { handler.removeCallbacks(it) }
        
        val checkInterval = 200L
        checkRunnable = object : Runnable {
            override fun run() {
                if (voiceAssistant.isSpeaking()) {
                    handler.postDelayed(this, checkInterval)
                } else {
                    handler.postDelayed({
                        startListening()
                    }, 200)
                }
            }
        }
        handler.post(checkRunnable!!)
    }

    private fun startListening() {
        if (!checkPermission()) return
        
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        
        try {
            speechRecognizer?.startListening(intent)
            isListening = true
            updateStatus("Listening...")
        } catch (e: Exception) {
            e.printStackTrace()
            updateStatus("Error: ${e.message}")
        }
    }
    
    private fun initializeSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() { updateStatus("Listening...") }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { isListening = false; updateStatus("Processing...") }
                
                override fun onError(error: Int) {
                    isListening = false
                    if (currentVoiceState != VoiceState.IDLE) {
                         if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                             voiceAssistant.speak("I didn't hear that. Please try again.")
                             waitForTtsAndListen()
                         } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                             updateStatus("Mic busy, retrying...")
                             handler.postDelayed({ startListening() }, 1000)
                         } else {
                             updateStatus("Error: $error. Tap mic to retry.")
                             // Don't loop infinitely on other errors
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
            startVoiceFlow()
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Stop the background service while we are interacting here to avoid mic conflict
        val intent = Intent(this, VoiceService::class.java).apply {
            action = VoiceService.ACTION_STOP_LISTENING
        }
        startService(intent)
    }

    override fun onPause() {
        super.onPause()
        checkRunnable?.let { handler.removeCallbacks(it) }
        voiceAssistant.stop() // Stop TTS when leaving
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        checkRunnable?.let { handler.removeCallbacks(it) }
    }
}
