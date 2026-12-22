package com.example.armodelplacement

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.MotionEvent

/** GLSurfaceView that forwards taps to the AR renderer. */
class ArSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    val arRenderer = ArRenderer(context)

    init {
        preserveEGLContextOnPause = true
        setEGLContextClientVersion(2)
        setRenderer(arRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) arRenderer.onTap(event.x, event.y)
        return true
    }
}
