package com.example.armodelplacement

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import android.view.MotionEvent
import com.example.armodelplacement.catalog.ModelMeta
import com.example.armodelplacement.rendering.BackgroundRenderer
import com.example.armodelplacement.rendering.GlbModel
import com.example.armodelplacement.rendering.PlacedModel
import com.example.armodelplacement.rendering.PreviewBox
import com.example.armodelplacement.rendering.ShadowRenderer
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val TAG = "ArRenderer"
private const val PLACE_DISTANCE_MAX = 3.0f
private const val COLLISION_POINT_THRESHOLD = 15
private const val COLLISION_MARGIN = 0.04f // metres of bbox expansion

/**
 * ARCore renderer: camera background, plane detection, tap-to-place,
 * environmental HDR lighting, spatial bounding-box collision warning
 * (red tint), blob shadows, and drag-to-rotate.
 */
class ArRenderer(
    private val context: Context,
    private val helper: ArSessionHelper,
    private val view: ArSurfaceView,
) : GLSurfaceView.Renderer {

    private val backgroundRenderer = BackgroundRenderer()
    private val previewBox = PreviewBox()
    private val shadowRenderer = ShadowRenderer()

    private val placedModels = mutableListOf<PlacedModel>()

    // Pending GLB bytes waiting to be parsed on the GL thread.
    private var pendingGlbBytes: ByteArray? = null
    private var pendingMeta: ModelMeta? = null
    private var placementModel: GlbModel? = null
    var placementMode = false
        private set

    /** Called on the UI thread when placement mode starts/ends. */
    var onPlacementModeChanged: ((Boolean) -> Unit)? = null

    /** The model currently loaded for placement (for "Add to cart"). */
    val selectedModelMeta: ModelMeta? get() = pendingMeta ?: lastPlacedMeta
    private var lastPlacedMeta: ModelMeta? = null

    // scratch
    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val anchorMatrix = FloatArray(16)
    private val hitMatrix = FloatArray(16)
    private val tmpMatrix = FloatArray(16)
    private val invMatrix = FloatArray(16)
    private val lightDirWorld = FloatArray(3)
    private var hasHit = false
    private var placeRequested = false

    // lighting state (updated per frame from LightEstimate)
    private var ambient = 0.6f
    private var dirIntensity = 0.8f

    // touch state
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var movedPx = 0f
    private var rotatingModel: PlacedModel? = null

    // ---- public API (called from UI thread; internally marshals to GL thread) ----

    fun queueTouch(x: Float, y: Float, action: Int) {
        view.queueEvent {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = x; downY = y; lastX = x; movedPx = 0f
                    rotatingModel = placedModels.lastOrNull()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = x - lastX
                    lastX = x
                    movedPx += kotlin.math.abs(dx)
                    rotatingModel?.let { it.yawDeg += dx * 0.5f }
                }
                MotionEvent.ACTION_UP -> {
                    if (movedPx < 30f) {
                        if (placementModel != null || pendingGlbBytes != null) {
                            placeRequested = true
                        }
                    }
                    rotatingModel = null
                }
            }
        }
    }

    /** Load a GLB (bytes already downloaded) and enter placement mode on the GL thread. */
    fun loadModelForPlacement(bytes: ByteArray, meta: ModelMeta) {
        view.queueEvent {
            pendingGlbBytes = bytes
            pendingMeta = meta
            if (placementModel == null) {
                try {
                    placementModel = GlbModel.Parser.parse(bytes)
                    pendingGlbBytes = null
                } catch (e: Exception) {
                    Log.e(TAG, "GLB parse failed", e)
                }
            }
            enterPlacementMode()
        }
    }

    fun exitPlacementMode() {
        view.queueEvent {
            placementMode = false
            onPlacementModeChanged?.invoke(false)
        }
    }

    // ---- GLSurfaceView.Renderer ----

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            helper.createSession()
        } catch (e: Exception) {
            Log.e(TAG, "ARCore session creation failed (ARCore missing/permission?)", e)
            return
        }
        backgroundRenderer.createOnGlThread()
        previewBox.createOnGlThread()
        shadowRenderer.createOnGlThread()
        backgroundRenderer.bindToSession(helper.session)
        pendingGlbBytes?.let { bytes ->
            try {
                placementModel = GlbModel.Parser.parse(bytes)
                pendingGlbBytes = null
            } catch (e: Exception) {
                Log.e(TAG, "GLB parse failed", e)
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!helper.isReady()) return
        val frame = try {
            helper.session.update()
        } catch (e: Exception) {
            Log.e(TAG, "session.update failed", e)
            return
        }

        val displayRotation = view.display?.rotation ?: 0
        helper.session.setDisplayGeometry(displayRotation, view.width, view.height)

        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) {
            // keep last frame's matrices; draw background anyway
        }
        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projMatrix, 0, 0.05f, 100f)

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        // 1. camera background
        backgroundRenderer.draw(frame)

        // 2. lighting estimate (environmental HDR)
        updateLighting(frame)

        // 3. center-screen raycast -> plane hit for preview + placement
        hasHit = false
        val hitResult = frame.hitTest(view.width / 2f, view.height / 2f).firstOrNull {
            val t = it.trackable
            t is Plane && t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                it.distance < PLACE_DISTANCE_MAX
        }
        hitResult?.let {
            it.hitPose.toMatrix(hitMatrix, 0)
            hasHit = true
            if (placeRequested) {
                placeRequested = false
                val anchor = it.createAnchor()
                placementModel?.let { model ->
                    val placed = PlacedModel(anchor, model)
                    placedModels.add(placed)
                    lastPlacedMeta = pendingMeta
                }
            }
        }

        // 4. blob shadows (under models)
        for (placed in placedModels) {
            drawShadow(placed)
        }

        // 5. preview: real model ghost or placeholder cube
        if (placementMode && hasHit) {
            val alpha = 0.55f
            placementModel?.draw(
                viewMatrix, projMatrix, hitMatrix, 0f,
                lightDirWorld, ambient, dirIntensity, alpha, collisionTint = false,
            ) ?: previewBox.draw(
                modelViewProj(hitMatrix), 0.4f, 0.7f, 1.0f, alpha,
            )
        }

        // 6. placed models + collision check
        val pointCloud = if (placedModels.isNotEmpty()) frame.acquirePointCloud() else null
        try {
            for (placed in placedModels) {
                placed.anchor.pose.toMatrix(anchorMatrix, 0)
                // collision: count environment points inside expanded local bbox
                placed.colliding = pointCloud?.let { pc ->
                    countCollisions(pc, placed)
                } ?: false
                placed.model.draw(
                    viewMatrix, projMatrix, anchorMatrix, placed.yawDeg,
                    lightDirWorld, ambient, dirIntensity, 1f, placed.colliding,
                )
            }
        } finally {
            pointCloud?.close()
        }
    }

    private fun enterPlacementMode() {
        placementMode = true
        onPlacementModeChanged?.invoke(true)
    }

    // ---- internals ----

    private fun updateLighting(frame: Frame) {
        val estimate = frame.lightEstimate
        if (estimate.state == com.google.ar.core.LightEstimate.State.VALID) {
            estimate.environmentalHdrMainLightDirection?.let {
                if (it.size >= 3) {
                    lightDirWorld[0] = it[0]; lightDirWorld[1] = it[1]; lightDirWorld[2] = it[2]
                }
            }
            val intensity = estimate.environmentalHdrMainLightIntensity
            dirIntensity = if (intensity != null && intensity.size >= 3) {
                ((intensity[0] + intensity[1] + intensity[2]) / 3f).coerceIn(0f, 3f)
            } else 0.8f
            val sh = estimate.environmentalHdrAmbientSphericalHarmonics
            ambient = if (sh != null && sh.size >= 3) {
                // DC term approximates ambient irradiance
                val l = kotlin.math.sqrt(sh[0] * sh[0] + sh[1] * sh[1] + sh[2] * sh[2])
                (0.35f + l * 0.6f).coerceIn(0.15f, 1.5f)
            } else 0.6f
        } else {
            // fallback directional light
            lightDirWorld[0] = 0.5f; lightDirWorld[1] = 1f; lightDirWorld[2] = 0.3f
            ambient = 0.6f; dirIntensity = 0.8f
        }
    }

    private fun modelViewProj(model: FloatArray): FloatArray {
        val out = FloatArray(16)
        Matrix.multiplyMM(out, 0, projMatrix, 0, viewMatrix, 0)
        val pv = FloatArray(16)
        System.arraycopy(out, 0, pv, 0, 16)
        Matrix.multiplyMM(out, 0, pv, 0, model, 0)
        return out
    }

    private fun drawShadow(placed: PlacedModel) {
        // shadow matrix = proj * view * anchor * translateY(0.004) * scale(footprint)
        val model = FloatArray(16)
        System.arraycopy(anchorMatrixFor(placed), 0, model, 0, 16)
        val lift = FloatArray(16)
        Matrix.setIdentityM(lift, 0)
        Matrix.translateM(lift, 0, 0f, 0.004f, 0f)
        val tmp = FloatArray(16)
        Matrix.multiplyMM(tmp, 0, model, 0, lift, 0)
        val size = (kotlin.math.max(placed.halfExtents[0], placed.halfExtents[2]) * 2.4f)
            .coerceAtLeast(0.3f)
        val scale = FloatArray(16)
        Matrix.setIdentityM(scale, 0)
        Matrix.scaleM(scale, 0, size, 1f, size)
        Matrix.multiplyMM(model, 0, tmp, 0, scale, 0)
        val mvp = FloatArray(16)
        Matrix.multiplyMM(mvp, 0, projMatrix, 0, viewMatrix, 0)
        val pv = FloatArray(16)
        System.arraycopy(mvp, 0, pv, 0, 16)
        Matrix.multiplyMM(mvp, 0, pv, 0, model, 0)
        shadowRenderer.draw(mvp, 0.35f)
    }

    private fun anchorMatrixFor(placed: PlacedModel): FloatArray {
        placed.anchor.pose.toMatrix(tmpMatrix, 0)
        return tmpMatrix
    }

    /** Count environment points inside the model's local-space bounding box. */
    private fun countCollisions(
        pointCloud: com.google.ar.core.PointCloud,
        placed: PlacedModel,
    ): Boolean {
        // world -> model-local matrix = inverse(anchor * rotY(yaw))
        val modelMat = FloatArray(16)
        placed.anchor.pose.toMatrix(modelMat, 0)
        val rot = FloatArray(16)
        Matrix.setIdentityM(rot, 0)
        Matrix.rotateM(rot, 0, placed.yawDeg, 0f, 1f, 0f)
        val tmp = FloatArray(16)
        Matrix.multiplyMM(tmp, 0, modelMat, 0, rot, 0)
        System.arraycopy(tmp, 0, modelMat, 0, 16)
        if (!Matrix.invertM(invMatrix, 0, modelMat, 0)) return false

        val points = pointCloud.points
        points.rewind()
        val count = points.remaining() / 4
        var hits = 0
        val p = FloatArray(4)
        val local = FloatArray(4)
        val minX = placed.model.boundsMin[0] - COLLISION_MARGIN
        val minY = placed.model.boundsMin[1] - COLLISION_MARGIN
        val minZ = placed.model.boundsMin[2] - COLLISION_MARGIN
        val maxX = placed.model.boundsMax[0] + COLLISION_MARGIN
        val maxY = placed.model.boundsMax[1] + COLLISION_MARGIN
        val maxZ = placed.model.boundsMax[2] + COLLISION_MARGIN

        for (i in 0 until count) {
            points.get(p)
            Matrix.multiplyMV(local, 0, invMatrix, 0, p, 0)
            if (local[0] in minX..maxX && local[1] in minY..maxY && local[2] in minZ..maxZ) {
                if (++hits >= COLLISION_POINT_THRESHOLD) return true
            }
        }
        return false
    }
}
