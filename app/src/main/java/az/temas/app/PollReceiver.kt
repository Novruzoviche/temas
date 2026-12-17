package az.temas.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class PollReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = Intent(context, PollService::class.java).setAction(PollService.ACTION_POLL)
        try {
            context.startService(s)
        } catch (e: Exception) {
            try {
                ContextCompat.startForegroundService(context, s)
            } catch (_: Exception) {
            }
        }
    }
}