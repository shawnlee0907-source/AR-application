package com.example.armodelplacement.rendering

import android.content.Context
import android.opengl.GLES20
import java.io.BufferedReader
import java.io.InputStreamReader

object ShaderUtil {
    fun createProgram(context: Context, vertexResId: Int, fragmentResId: Int): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, readRaw(context, vertexResId))
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, readRaw(context, fragmentResId))
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == GLES20.GL_FALSE) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("Shader link failed: $log")
        }
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == GLES20.GL_FALSE) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader compile failed: $log")
        }
        return shader
    }

    private fun readRaw(context: Context, resId: Int): String =
        context.resources.openRawResource(resId).use { stream ->
            BufferedReader(InputStreamReader(stream)).lineSequence().joinToString("\n")
        }
}
