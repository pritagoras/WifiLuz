package com.pritagoras.volvio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Restarts Internet recovery after a reboot or an app update, only if the user left it on. */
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
    val enabled = AlarmPreferencesRepository(context).getRecoverySettings().enabled
    if (enabled) InternetRecoveryService.start(context)
}
