package com.lucky.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class UnlockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_USER_PRESENT) {
            val serviceIntent = Intent(context, UnlockListenService::class.java)
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
