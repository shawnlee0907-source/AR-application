package com.example.armodelplacement.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Soft elliptical blob shadow drawn on the detected plane under each model.
 * Cheaper and more robust than shadow mapping for mobile AR.
 */
class ShadowRenderer {

    private val vertexShader = """
        #version 300 es
        layout(location = 0) in vec3 aPos;
        uniform mat4 uMVP;
        varying vec2 vUv;
        void main() {
            vUv = aPos.xy + 0.5;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    private val fragmentShader = """
        #version 300 es
        precision mediump float;
        uniform sampler2D uShadowTex;
        uniform float uAlpha;
        varying vec2 vUv;
        out vec4 fragColor;
        void main() {
            float a = texture(uShadowTex, vUv).a * uAlpha;
            fragColor = vec4(0.0, 0.0, 0.0, a);
        }
    """.trimIndent()

    private var program = 0
    private var posHandle = 0
    private var mvpHandle = 0
    private var texHandle = 0
    private var alphaHandle = 0
    private var textureId = 0

    // unit quad in XZ plane (y = 0), centered at origin
    private val vertices = floatArrayOf(
        -0.5f, 0f, -0.5f,
         0.5f, 0f, -0.5f,
        -0.5f, 0f,  0.5f,
         0.5f, 0f,  0.5f,
    )
    private val vertexBuffer = ByteBuffer
        .allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(vertices)
        .apply { position(0) }

    fun createOnGlThread() {
        program = ShaderUtil.createProgram(vertexShader, fragmentShader)
        posHandle = GLES30.glGetAttribLocation(program, "aPos")
        mvpHandle = GLES30.glGetUniformLocation(program, "uMVP")
        texHandle = GLES30.glGetUniformLocation(program, "uShadowTex")
        alphaHandle = GLES30.glGetUniformLocation(program, "uAlpha")

        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        // Concentric circles with decreasing alpha -> soft radial falloff.
        canvas.drawColor(0x00000000)
        for (i in 24 downTo 1) {
            val frac = i / 24f
            paint.color = ((1f - frac) * 0.35f * 255).toInt() shl 24
            val radius = size / 2f * (0.25f + 0.75f * frac)
            canvas.drawCircle(size / 2f, size / 2f, radius, paint)
        }

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        bitmap.recycle()
    }

    /** mvp should place the unit quad at the anchor position, scaled to footprint. */
    fun draw(mvp: FloatArray, alpha: Float) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
        GLES30.glUniform1f(alphaHandle, alpha)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(texHandle, 0)

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(posHandle)
        GLES30.glVertexAttribPointer(posHandle, 3, GLES30.GL_FLOAT, false, 12, vertexBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(posHandle)

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }
}
