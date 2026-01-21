package com.senseway.karnataka

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderText = intent.getStringExtra("REMINDER_TEXT") ?: "Time for your reminder"
        Log.d("ReminderReceiver", "Alarm fired: $reminderText")
        
        val serviceIntent = Intent(context, ReminderSpeakingService::class.java).apply {
            putExtra("REMINDER_TEXT", reminderText)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }
}
