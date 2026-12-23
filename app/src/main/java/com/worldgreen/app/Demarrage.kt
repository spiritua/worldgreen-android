package com.worldgreen.app

import android.os.Process
import android.os.SystemClock
import android.util.Log

/** Durées du démarrage, comptées depuis la création du processus. À lire avec « adb logcat -s WgDemarrage ». */
object Demarrage {
    private val done = HashSet<String>()

    @Synchronized
    fun etape(name: String) {
        if (done.add(name)) Log.i("WgDemarrage", "$name ${SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()} ms")
    }
}
