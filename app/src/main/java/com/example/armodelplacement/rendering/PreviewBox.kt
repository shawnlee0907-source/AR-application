package com.example.armodelplacement.rendering

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Placeholder unit cube shown while the selected GLB is still downloading.
 * Rendered semi-transparent so the user can aim before the real model arrives.
 */
class PreviewBox {

    private val vertexShader = """
        #version 300 es
        layout(location = 0) in vec3 aPos;
        uniform mat4 uMVP;
        void main() {
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    private val fragmentShader = """
        #version 300 es
        precision mediump float;
        uniform vec4 uColor;
        out vec4 fragColor;
        void main() {
            fragColor = uColor;
        }
    """.trimIndent()

    // 8 vertices of a unit cube centered at origin, edges only feel unnecessary —
    // we draw 12 triangles (36 indices).
    private val vertices = floatArrayOf(
        // positions
        -0.5f, -0.5f, -0.5f,  0.5f, -0.5f, -0.5f,  0.5f,  0.5f, -0.5f, -0.5f,  0.5f, -0.5f,
        -0.5f, -0.5f,  0.5f,  0.5f, -0.5f,  0.5f,  0.5f,  0.5f,  0.5f, -0.5f,  0.5f,  0.5f,
    )

    private val indices = shortArrayOf(
        // back  (-Z)
        0, 1, 2, 0, 2, 3,
        // front (+Z)
        4, 6, 5, 4, 7, 6,
        // left  (-X)
        0, 4, 7, 0, 7, 3,
        // right (+X)
        1, 5, 6, 1, 6, 2,
        // bottom(-Y)
        0, 3, 7, 0, 7, 4,
        // top   (+Y)
        1, 2, 6, 1, 6, 5,
    )

    private var program = 0
    private var posHandle = 0
    private var mvpHandle = 0
    private var colorHandle = 0

    private val vertexBuffer = ByteBuffer
        .allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(vertices)
        .apply { position(0) }

    private val indexBuffer = ByteBuffer
        .allocateDirect(indices.size * 2)
        .order(ByteOrder.nativeOrder())
        .asShortBuffer()
        .put(indices)
        .apply { position(0) }

    fun createOnGlThread() {
        program = ShaderUtil.createProgram(vertexShader, fragmentShader)
        posHandle = GLES30.glGetAttribLocation(program, "aPos")
        mvpHandle = GLES30.glGetUniformLocation(program, "uMVP")
        colorHandle = GLES30.glGetUniformLocation(program, "uColor")
    }

    fun draw(mvp: FloatArray, r: Float, g: Float, b: Float, alpha: Float) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
        GLES30.glUniform4f(colorHandle, r, g, b, alpha)

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(posHandle)
        GLES30.glVertexAttribPointer(posHandle, 3, GLES30.GL_FLOAT, false, 12, vertexBuffer)
        indexBuffer.position(0)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indices.size, GLES30.GL_UNSIGNED_SHORT, indexBuffer)

        GLES30.glDisableVertexAttribArray(posHandle)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }
}
