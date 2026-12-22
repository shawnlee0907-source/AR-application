package com.example.armodelplacement.rendering

import android.content.Context
import android.opengl.GLES20
import com.example.armodelplacement.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** A 3D object drawn at an ARCore anchor. */
interface PlacedModel {
    fun draw(modelViewProjection: FloatArray, modelView: FloatArray, model: FloatArray)
}

/** Skeleton placeholder: a 20 cm cube (units: metres). */
class PreviewBox(context: Context) : PlacedModel {
    private val program = ShaderUtil.createProgram(context, R.raw.model_vertex, R.raw.model_fragment)
    private val positionAttribute = GLES20.glGetAttribLocation(program, "a_Position")
    private val normalAttribute = GLES20.glGetAttribLocation(program, "a_Normal")
    private val mvpUniform = GLES20.glGetUniformLocation(program, "u_ModelViewProjection")
    private val mvUniform = GLES20.glGetUniformLocation(program, "u_ModelView")
    private val colorUniform = GLES20.glGetUniformLocation(program, "u_BaseColor")
    private val vertexBuffer = createVertexBuffer()

    override fun draw(modelViewProjection: FloatArray, modelView: FloatArray, model: FloatArray) {
        GLES20.glUseProgram(program)

        val stride = VERTEX_STRIDE_BYTES
        GLES20.glVertexAttribPointer(positionAttribute, 3, GLES20.GL_FLOAT, false, stride, vertexBuffer)
        GLES20.glEnableVertexAttribArray(positionAttribute)
        vertexBuffer.position(3)
        GLES20.glVertexAttribPointer(normalAttribute, 3, GLES20.GL_FLOAT, false, stride, vertexBuffer)
        GLES20.glEnableVertexAttribArray(normalAttribute)
        vertexBuffer.position(0)

        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, modelViewProjection, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelView, 0)
        GLES20.glUniform4f(colorUniform, 0.25f, 0.65f, 0.95f, 1f)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, VERTICES.size / FLOATS_PER_VERTEX)

        GLES20.glDisableVertexAttribArray(positionAttribute)
        GLES20.glDisableVertexAttribArray(normalAttribute)
    }

    private companion object {
        const val FLOATS_PER_VERTEX = 6
        const val VERTEX_STRIDE_BYTES = FLOATS_PER_VERTEX * 4
        const val S = 0.1f

        // Each vertex has 6 floats: x, y, z, nx, ny, nz.
        val VERTICES = floatArrayOf(
            -S, -S,  S,  0f,  0f,  1f,   S, -S,  S,  0f,  0f,  1f,   S,  S,  S,  0f,  0f,  1f,
            -S, -S,  S,  0f,  0f,  1f,   S,  S,  S,  0f,  0f,  1f,  -S,  S,  S,  0f,  0f,  1f,
             S, -S, -S,  0f,  0f, -1f,  -S, -S, -S,  0f,  0f, -1f,  -S,  S, -S,  0f,  0f, -1f,
             S, -S, -S,  0f,  0f, -1f,  -S,  S, -S,  0f,  0f, -1f,   S,  S, -S,  0f,  0f, -1f,
             S, -S,  S,  1f,  0f,  0f,   S, -S, -S,  1f,  0f,  0f,   S,  S, -S,  1f,  0f,  0f,
             S, -S,  S,  1f,  0f,  0f,   S,  S, -S,  1f,  0f,  0f,   S,  S,  S,  1f,  0f,  0f,
            -S, -S, -S, -1f,  0f,  0f,  -S, -S,  S, -1f,  0f,  0f,  -S,  S,  S, -1f,  0f,  0f,
            -S, -S, -S, -1f,  0f,  0f,  -S,  S,  S, -1f,  0f,  0f,  -S,  S, -S, -1f,  0f,  0f,
            -S,  S,  S,  0f,  1f,  0f,   S,  S,  S,  0f,  1f,  0f,   S,  S, -S,  0f,  1f,  0f,
            -S,  S,  S,  0f,  1f,  0f,   S,  S, -S,  0f,  1f,  0f,  -S,  S, -S,  0f,  1f,  0f,
            -S, -S, -S,  0f, -1f,  0f,   S, -S, -S,  0f, -1f,  0f,   S, -S,  S,  0f, -1f,  0f,
            -S, -S, -S,  0f, -1f,  0f,   S, -S,  S,  0f, -1f,  0f,  -S, -S,  S,  0f, -1f,  0f
        )

        fun createVertexBuffer(): FloatBuffer =
            ByteBuffer.allocateDirect(VERTICES.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(VERTICES); position(0) }
    }
}
