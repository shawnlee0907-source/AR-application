package com.example.armodelplacement

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException

/** Handles ARCore availability, permissions and the Session lifecycle. */
class ArSessionHelper(
    private val activity: AppCompatActivity,
    private val onSessionReady: (Session) -> Unit,
    private val onError: (String) -> Unit
) {
    var session: Session? = null
        private set

    private var installRequested = false

    private val cameraPermissionLauncher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) onResume() else onError(activity.getString(R.string.camera_permission_denied))
        }

    private val notificationPermissionLauncher: ActivityResultLauncher<String>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { onResume() }
        } else {
            null
        }

    fun onResume() {
        val current = session
        if (current != null) {
            try {
                current.resume()
            } catch (e: CameraNotAvailableException) {
                onError(e.message ?: activity.getString(R.string.camera_permission_denied))
            }
            return
        }

        if (!hasPermission(Manifest.permission.CAMERA)) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            notificationPermissionLauncher?.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        when (ArCoreApk.getInstance().checkAvailability(activity)) {
            ArCoreApk.Availability.SUPPORTED_INSTALLED -> createSession()
            ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD,
            ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> {
                if (installRequested) return
                installRequested = true
                try {
                    if (ArCoreApk.getInstance().requestInstall(activity, true) ==
                        ArCoreApk.InstallStatus.INSTALLED
                    ) {
                        createSession()
                    } else {
                        onError(activity.getString(R.string.install_arcore))
                    }
                } catch (e: UnavailableException) {
                    onError(activity.getString(R.string.install_arcore))
                }
            }
            else -> onError(activity.getString(R.string.unsupported_device))
        }
    }

    fun onPause() {
        try {
            session?.pause()
        } catch (_: Exception) {
            // The session may already be paused when the activity is being torn down.
        }
    }

    fun onDestroy() {
        session?.close()
        session = null
    }

    private fun createSession() {
        if (session != null) return
        try {
            val newSession = Session(activity)
            val config = Config(newSession)
            config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
            config.focusMode = Config.FocusMode.AUTO
            newSession.configure(config)
            session = newSession
            onSessionReady(newSession)
        } catch (e: UnavailableException) {
            onError(activity.getString(R.string.session_failed, e.message ?: "unknown"))
        } catch (e: SecurityException) {
            onError(activity.getString(R.string.camera_permission_denied))
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
}
