package com.example.armodelplacement

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import android.view.Display
import android.view.WindowManager
import com.example.armodelplacement.rendering.BackgroundRenderer
import com.example.armodelplacement.rendering.GlbModel
import com.example.armodelplacement.rendering.PlacedModel
import com.example.armodelplacement.rendering.PreviewBox
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Each frame: update ARCore, draw the camera feed, hit-test taps and draw placed models. */
class ArRenderer(private val context: Context) : GLSurfaceView.Renderer {
    var session: Session? = null
    var onStatus: ((String) -> Unit)? = null

    private lateinit var background: BackgroundRenderer
    private lateinit var placedModel: PlacedModel

    private val anchors = mutableListOf<Anchor>()
    private var cameraTextureNamesSet = false
    private var pendingTap: Pair<Float, Float>? = null
    private var clearRequested = false
    private var lastStatus: String? = null
    private var pendingModelBytes: ByteArray? = null
    private var loadingModel = false

    @Suppress("DEPRECATION")
    private val display: Display =
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    private var lastRotation = -1
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var geometryDirty = true

    private val modelMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val modelViewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    /** Downloads the selected model off the GL thread; the GL thread installs it on the next frame. */
    fun setModelUrl(url: String) {
        loadingModel = true
        postStatus(context.getString(R.string.loading_ar_model))
        Thread {
            val bytes = try {
                val request = Request.Builder().url(url).build()
                OkHttpClient().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    response.body?.bytes() ?: throw IOException("Empty response")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Model download failed", e)
                null
            }
            pendingModelBytes = bytes
        }.start()
    }

    fun onTap(x: Float, y: Float) {
        pendingTap = x to y
    }

    fun clearPlacements() {
        clearRequested = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        background = BackgroundRenderer(context)
        placedModel = PreviewBox(context)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        geometryDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        val session = session ?: return

        if (!cameraTextureNamesSet) {
            session.setCameraTextureNames(intArrayOf(background.cameraTextureId))
            cameraTextureNamesSet = true
        }
        if (geometryDirty || display.rotation != lastRotation) {
            session.setDisplayGeometry(display.rotation, viewportWidth, viewportHeight)
            geometryDirty = false
            lastRotation = display.rotation
        }

        val frame = try {
            session.update()
        } catch (e: CameraNotAvailableException) {
            Log.e(TAG, "Camera not available", e)
            return
        }

        if (clearRequested) {
            anchors.forEach { it.detach() }
            anchors.clear()
            clearRequested = false
        }

        consumePendingModel()
        handleTap(frame)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (frame.timestamp != 0L) background.draw(frame)

        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) {
            postStatus(context.getString(R.string.scanning))
            return
        }

        camera.getProjectionMatrix(projectionMatrix, 0, NEAR, FAR)
        camera.getViewMatrix(viewMatrix, 0)

        if (loadingModel) {
            postStatus(context.getString(R.string.loading_ar_model))
        } else {
            val planeFound = session.getAllTrackables(Plane::class.java)
                .any { it.trackingState == TrackingState.TRACKING }
            postStatus(context.getString(if (planeFound) R.string.ready_to_place else R.string.scanning))
        }

        for (anchor in anchors) {
            if (anchor.trackingState != TrackingState.TRACKING) continue
            anchor.pose.toMatrix(modelMatrix, 0)
            Matrix.multiplyMM(modelViewMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, modelViewMatrix, 0)
            placedModel.draw(mvpMatrix, modelViewMatrix, modelMatrix)
        }
    }

    private fun consumePendingModel() {
        val bytes = pendingModelBytes ?: return
        pendingModelBytes = null
        val previous = placedModel
        placedModel = try {
            GlbModel(context, bytes).also {
                postStatus(context.getString(R.string.model_ready))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Model parse failed", e)
            postStatus(context.getString(R.string.model_load_failed))
            PreviewBox(context)
        }
        if (previous is GlbModel) previous.dispose()
        loadingModel = false
    }

    private fun handleTap(frame: Frame) {
        val tap = pendingTap ?: return
        pendingTap = null
        if (frame.camera.trackingState != TrackingState.TRACKING) return

        val hit = frame.hitTest(tap.first, tap.second).firstOrNull { result ->
            val trackable = result.trackable
            trackable is Plane && trackable.isPoseInPolygon(result.hitPose)
        }
        if (hit != null) anchors.add(hit.createAnchor())
    }

    private fun postStatus(message: String) {
        if (message == lastStatus) return
        lastStatus = message
        onStatus?.invoke(message)
    }

    private companion object {
        const val TAG = "ArRenderer"
        const val NEAR = 0.1f
        const val FAR = 100f
    }
}
