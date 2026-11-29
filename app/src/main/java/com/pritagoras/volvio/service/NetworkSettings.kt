package com.pritagoras.volvio.service

import android.content.Intent
import android.os.Build
import android.provider.Settings

/** System screen where the user can pick another network or restart Wi-Fi. */
fun networkSettingsIntent(): Intent = Intent(
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Settings.Panel.ACTION_INTERNET_CONNECTIVITY
    } else {
        Settings.ACTION_WIFI_SETTINGS
    }
).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
