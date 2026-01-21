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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

/**
 * EmergencyContactActivity allows users to set emergency contact
 */
class EmergencyContactActivity : AppCompatActivity() {
    
    private lateinit var etContactName: EditText
    private lateinit var etContactPhone: EditText
    private lateinit var btnSaveContact: Button
    private lateinit var btnVoiceAdd: ImageButton
    private lateinit var rvContacts: RecyclerView
    
    private val contactStorage by lazy { EmergencyContactStorage(this) }
    private val contactsAdapter = ContactsAdapter()
    
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private val voiceAssistant by lazy { VoiceAssistant.getInstance(this) }
    
    // Voice Input State Machine
    private enum class VoiceState { IDLE, LISTENING_NAME, LISTENING_PHONE, CONFIRMING_PHONE }
    private var currentVoiceState = VoiceState.IDLE
    private var tempName = ""
    private var tempPhone = ""
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_emergency_contact)
        
        etContactName = findViewById(R.id.etContactName)
        etContactPhone = findViewById(R.id.etContactPhone)
        btnSaveContact = findViewById(R.id.btnSaveContact)
        btnVoiceAdd = findViewById(R.id.btnVoiceAdd)
        rvContacts = findViewById(R.id.rvContacts)
        
        rvContacts.adapter = contactsAdapter
        
        loadContacts()
        
        btnSaveContact.setOnClickListener {
            saveContact()
        }
        
        btnVoiceAdd.setOnClickListener {
            startVoiceAddFlow()
        }
        
        initializeSpeechRecognizer()
    }
    
    private fun loadContacts() {
        val contacts = contactStorage.getEmergencyContacts()
        contactsAdapter.submitList(contacts)
    }
    
    private fun saveContact() {
        val name = if (tempName.isNotEmpty()) tempName else etContactName.text.toString().trim()
        val phone = if (tempPhone.isNotEmpty()) tempPhone else etContactPhone.text.toString().trim()
        
        if (name.isEmpty() || phone.isEmpty()) {
            voiceAssistant.speak("Please enter both name and phone number")
            Toast.makeText(this, "Please fill all fields", Toast.LENGTH_SHORT).show()
            return
        }
        
        val contact = EmergencyContact(name, phone)
        contactStorage.saveEmergencyContact(contact)
        
        etContactName.text.clear()
        etContactPhone.text.clear()
        tempName = ""
        tempPhone = ""
        
        loadContacts()
        voiceAssistant.speak("Contact $name added successfully", flush = true)
        Toast.makeText(this, "Contact added", Toast.LENGTH_SHORT).show()
    }
    
    private fun startVoiceAddFlow() {
        if (!checkPermission()) {
            requestPermission()
            return
        }
        
        currentVoiceState = VoiceState.LISTENING_NAME
        voiceAssistant.speak("Please say the contact name")
        
        waitForTtsAndListen(isLongInput = false)
    }
    
    private val handler = Handler(Looper.getMainLooper())
    private var checkRunnable: Runnable? = null
    
    private fun waitForTtsAndListen(isLongInput: Boolean) {
        val checkInterval = 200L
        
        // Remove existing runnable if any
        checkRunnable?.let { handler.removeCallbacks(it) }
        
        checkRunnable = object : Runnable {
            override fun run() {
                if (voiceAssistant.isSpeaking()) {
                    handler.postDelayed(this, checkInterval)
                } else {
                    // Small delay to ensure noOverlap
                    handler.postDelayed({
                        startListening(isLongInput)
                    }, 200)
                }
            }
        }
        handler.post(checkRunnable!!)
    }
    
    private fun initializeSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { 
                    isListening = false 
                }
                
                override fun onError(error: Int) {
                    isListening = false
                    if (currentVoiceState != VoiceState.IDLE) {
                        // Don't loop infinitely on error, ask to try again once or reset
                         if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                             voiceAssistant.speak("I didn't hear anything. Please try again.")
                             waitForTtsAndListen(currentVoiceState == VoiceState.LISTENING_PHONE)
                         } else {
                             voiceAssistant.speak("There was an error. Please try adding manually.")
                             currentVoiceState = VoiceState.IDLE
                         }
                    }
                }
                
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0]
                        handleVoiceInput(text)
                    }
                }
                
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }
    
    private fun startListening(isLongInput: Boolean) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            
            if (isLongInput) {
                // Give user more time to think and speak digits
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2000L)
            }
        }
        try {
            speechRecognizer?.startListening(intent)
            isListening = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    
    private fun handleVoiceInput(text: String) {
        when (currentVoiceState) {
            VoiceState.LISTENING_NAME -> {
                tempName = text
                etContactName.setText(tempName)
                voiceAssistant.speak("Got it. Now say the phone number.")
                currentVoiceState = VoiceState.LISTENING_PHONE
                waitForTtsAndListen(isLongInput = true)
            }
            VoiceState.LISTENING_PHONE -> {
                // Relaxed regex to catch more natural speech, then filter
                val phoneDigits = text.filter { it.isDigit() }
                
                if (phoneDigits.length < 3) {
                     voiceAssistant.speak("That didn't sound like a phone number. Please say it again.")
                     waitForTtsAndListen(isLongInput = true)
                     return
                }
                
                tempPhone = phoneDigits
                etContactPhone.setText(tempPhone)
                
                // Read back with pauses for clarity? No, just natural reading.
                val spacedPhone = tempPhone.split("").joinToString(" ")
                voiceAssistant.speak("I heard $spacedPhone. Do you want to change it? Say Yes or No.")
                
                currentVoiceState = VoiceState.CONFIRMING_PHONE
                waitForTtsAndListen(isLongInput = false)
            }
            VoiceState.CONFIRMING_PHONE -> {
                val lowerText = text.lowercase()
                if (lowerText.contains("yes") || lowerText.contains("change")) {
                    voiceAssistant.speak("Okay, please say the phone number again.")
                    etContactPhone.text.clear()
                    currentVoiceState = VoiceState.LISTENING_PHONE
                    waitForTtsAndListen(isLongInput = true)
                } else if (lowerText.contains("no") || lowerText.contains("save") || lowerText.contains("good") || lowerText.contains("okay")) {
                    voiceAssistant.speak("Saving contact.")
                    currentVoiceState = VoiceState.IDLE
                    saveContact()
                } else {
                    voiceAssistant.speak("Please say Yes to change the number, or No to save it.")
                    waitForTtsAndListen(isLongInput = false)
                }
            }
            else -> {}
        }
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
            startVoiceAddFlow()
        }
    }
    
    override fun onPause() {
        super.onPause()
        checkRunnable?.let { handler.removeCallbacks(it) }
        voiceAssistant.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        checkRunnable?.let { handler.removeCallbacks(it) }
        voiceAssistant.stop()
    }
    
    // --- End Voice Input Logic ---
    
    private fun deleteContact(contact: EmergencyContact) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Delete Contact")
            .setMessage("Remove ${contact.name}?")
            .setPositiveButton("Delete") { _, _ ->
                contactStorage.deleteEmergencyContact(contact)
                loadContacts()
                voiceAssistant.speak("Contact deleted")
                Toast.makeText(this, "Contact deleted", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    inner class ContactsAdapter : RecyclerView.Adapter<ContactsAdapter.ContactViewHolder>() {
        private var list: List<EmergencyContact> = emptyList()

        fun submitList(newList: List<EmergencyContact>) {
            list = newList
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContactViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(android.R.layout.simple_list_item_2, parent, false)
            return ContactViewHolder(view)
        }

        override fun onBindViewHolder(holder: ContactViewHolder, position: Int) {
            val contact = list[position]
            holder.bind(contact)
        }

        override fun getItemCount() = list.size

        inner class ContactViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val text1: TextView = itemView.findViewById(android.R.id.text1)
            private val text2: TextView = itemView.findViewById(android.R.id.text2)

            fun bind(contact: EmergencyContact) {
                text1.text = contact.name
                text2.text = contact.phoneNumber
                
                itemView.setOnLongClickListener {
                    deleteContact(contact)
                    true
                }
            }
        }
    }
}
