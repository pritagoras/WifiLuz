package com.pritagoras.volvio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Resumes the Internet recovery monitor after a reboot or an app update, only if the user
 * left it on. It does not arm the alarm.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.Main).launch {
            try {
                restoreRecovery(appContext)
            } finally {
                pendingResult?.finish()
            }
        }
    }
}

suspend fun restoreRecovery(context: Context) {
    if (AlarmPreferencesRepository(context).getRecoverySettings().enabled) {
        WifiWatchService.startInternetMonitoring(context)
    }
}
