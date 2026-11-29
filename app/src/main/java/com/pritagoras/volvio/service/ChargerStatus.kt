package com.pritagoras.volvio.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** True if this battery intent reports any power source (wall, USB or wireless). */
fun Intent.isPluggedIn(): Boolean = getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0

fun Context.isCharging(): Boolean =
    registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.isPluggedIn() == true
