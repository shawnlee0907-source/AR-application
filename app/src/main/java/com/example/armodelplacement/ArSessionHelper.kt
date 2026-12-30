package com.example.armodelplacement

import android.content.Context
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session

private const val TAG = "ArSessionHelper"

/** Owns the ARCore Session lifecycle and its configuration. */
class ArSessionHelper(private val context: Context) {

    lateinit var session: Session
        private set

    /** Returns true only when ARCore is installed and ready to use. */
    fun isInstalled(): Boolean {
        return try {
            ArCoreApk.getInstance().checkAvailability(context) ==
                ArCoreApk.Availability.SUPPORTED_INSTALLED
        } catch (e: Exception) {
            Log.e(TAG, "ARCore availability check failed", e)
            false
        }
    }

    /** Trigger the ARCore install flow if needed. Returns true if already installed. */
    fun requestInstallIfNeeded(): Boolean {
        return try {
            when (ArCoreApk.getInstance().checkAvailability(context)) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> true
                ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> {
                    Log.w(TAG, "ARCore APK too old")
                    false
                }
                else -> {
                    val activity = context as? android.app.Activity
                    if (activity != null) {
                        ArCoreApk.getInstance().requestInstall(activity, true)
                    }
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "ARCore install request failed", e)
            false
        }
    }

    fun createSession() {
        session = Session(context)
        val config = Config(session).apply {
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
            // Environmental HDR gives us real-time ambient + main-light estimates.
            lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
            focusMode = Config.FocusMode.AUTO
        }
        session.configure(config)
    }

    fun isReady() = ::session.isInitialized

    fun resume() {
        if (::session.isInitialized) session.resume()
    }

    fun pause() {
        if (::session.isInitialized) session.pause()
    }

    fun close() {
        if (::session.isInitialized) session.close()
    }
}
