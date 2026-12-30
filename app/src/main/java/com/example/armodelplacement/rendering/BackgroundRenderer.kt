package com.example.armodelplacement.rendering

import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix

/**
 * Draws the ARCore camera feed as a fullscreen background using an
 * GL_TEXTURE_EXTERNAL_OES texture and per-vertex UVs transformed by
 * Frame.transformDisplayUvCoords().
 */
class BackgroundRenderer {

    private val vertexShader = """
        #version 300 es
        layout(location = 0) in vec4 aPosition;
        layout(location = 1) in vec2 aTexCoord;
        out vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """.trimIndent()

    private val fragmentShader = """
        #version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision mediump float;
        in vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        out vec4 fragColor;
        void main() {
            fragColor = texture(uTexture, vTexCoord);
        }
    """.trimIndent()

    private var program = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var textureHandle = 0

    private val vertexBuffer = java.nio.ByteBuffer
        .allocateDirect(4 * 4 * 4)
        .order(java.nio.ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(floatArrayOf(
            -1f, -1f, 0f, 1f,
             1f, -1f, 0f, 1f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 0f, 1f,
        ))
        .apply { position(0) }

    private val texCoord = FloatArray(8)

    var textureId = 0
        private set

    fun createOnGlThread() {
        program = ShaderUtil.createProgram(vertexShader, fragmentShader)
        positionHandle = GLES30.glGetAttribLocation(program, "aPosition")
        texCoordHandle = GLES30.glGetAttribLocation(program, "aTexCoord")
        textureHandle = GLES30.glGetUniformLocation(program, "uTexture")

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    /** Must be called before session.configure()/resume() so ARCore renders into this texture. */
    fun bindToSession(session: com.google.ar.core.Session) {
        session.setCameraTextureName(textureId)
    }

    fun draw(frame: com.google.ar.core.Frame) {
        // NDC corners of the fullscreen quad -> camera-texture UVs.
        // Vertex order matches vertexBuffer: BL, BR, TL, TR.
        val ndc = floatArrayOf(
            -1f, -1f,  1f, -1f,  -1f, 1f,  1f, 1f,
        )
        frame.transformCoordinates2d(
            com.google.ar.core.Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
            ndc,
            com.google.ar.core.Coordinates2d.TEXTURE_NORMALIZED,
            texCoord,
        )

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(program)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES30.glUniform1i(textureHandle, 0)

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(positionHandle)
        GLES30.glVertexAttribPointer(positionHandle, 4, GLES30.GL_FLOAT, false, 16, vertexBuffer)

        val tc = java.nio.ByteBuffer
            .allocateDirect(32)
            .order(java.nio.ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(texCoord)
            .apply { position(0) }
        GLES30.glEnableVertexAttribArray(texCoordHandle)
        GLES30.glVertexAttribPointer(texCoordHandle, 2, GLES30.GL_FLOAT, false, 8, tc)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(positionHandle)
        GLES30.glDisableVertexAttribArray(texCoordHandle)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }
}
