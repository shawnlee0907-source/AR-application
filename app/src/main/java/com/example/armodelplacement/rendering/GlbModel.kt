package com.example.armodelplacement.rendering

import android.content.Context
import android.opengl.GLES20
import android.opengl.Matrix
import com.example.armodelplacement.R
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Minimal glTF 2.0 binary (GLB) renderer built on the app's existing shader.
 * It reads mesh geometry, node transforms and base colours. Textures and
 * advanced PBR are not supported.
 */
class GlbModel(context: Context, glb: ByteArray) : PlacedModel {

    private val program = ShaderUtil.createProgram(context, R.raw.model_vertex, R.raw.model_fragment)
    private val positionAttribute = GLES20.glGetAttribLocation(program, "a_Position")
    private val normalAttribute = GLES20.glGetAttribLocation(program, "a_Normal")
    private val mvpUniform = GLES20.glGetUniformLocation(program, "u_ModelViewProjection")
    private val mvUniform = GLES20.glGetUniformLocation(program, "u_ModelView")
    private val colorUniform = GLES20.glGetUniformLocation(program, "u_BaseColor")

    private val parts = mutableListOf<Part>()
    private val generatedBuffers = mutableListOf<Int>()

    private lateinit var bufferViews: JSONArray
    private lateinit var accessors: JSONArray
    private lateinit var binary: ByteBuffer
    private var binarySize = 0

    private data class Accessor(
        val start: Int,
        val count: Int,
        val componentType: Int,
        val components: Int,
        val stride: Int
    )

    private data class Geometry(
        val vertices: FloatArray,
        val indices: IntArray?,
        val color: FloatArray
    )

    private data class Part(
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
        val indexType: Int,
        val color: FloatArray,
        val world: FloatArray
    )

    init {
        val (jsonText, bin) = splitGlb(glb)
        val json = JSONObject(jsonText)
        bufferViews = json.optJSONArray("bufferViews") ?: JSONArray()
        accessors = json.optJSONArray("accessors") ?: JSONArray()
        binary = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        binarySize = bin.size

        val meshes = json.optJSONArray("meshes") ?: throw IllegalArgumentException("GLB has no meshes")
        val meshGeometries = mutableListOf<List<Geometry>>()
        for (m in 0 until meshes.length()) {
            val primitives = meshes.optJSONObject(m)?.optJSONArray("primitives") ?: continue
            val geometries = mutableListOf<Geometry>()
            for (p in 0 until primitives.length()) {
                readGeometry(primitives.optJSONObject(p) ?: continue, json)?.let { geometries.add(it) }
            }
            meshGeometries.add(geometries)
        }
        if (meshGeometries.isEmpty()) throw IllegalArgumentException("GLB has no drawable geometry")

        collectNodes(json, meshGeometries)
        if (parts.isEmpty()) throw IllegalArgumentException("GLB has no placed mesh nodes")
    }

    override fun draw(modelViewProjection: FloatArray, modelView: FloatArray, model: FloatArray) {
        GLES20.glUseProgram(program)
        val stride = FLOATS_PER_VERTEX * 4

        for (part in parts) {
            val partMvp = FloatArray(16)
            Matrix.multiplyMM(partMvp, 0, modelViewProjection, 0, part.world, 0)
            val partMv = FloatArray(16)
            Matrix.multiplyMM(partMv, 0, modelView, 0, part.world, 0)

            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, part.vbo)
            GLES20.glVertexAttribPointer(positionAttribute, 3, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(positionAttribute)
            GLES20.glVertexAttribPointer(normalAttribute, 3, GLES20.GL_FLOAT, false, stride, 12)
            GLES20.glEnableVertexAttribArray(normalAttribute)

            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, partMvp, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, partMv, 0)
            GLES20.glUniform4fv(colorUniform, 1, part.color, 0)

            if (part.ibo != 0) {
                GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, part.ibo)
                GLES20.glDrawElements(GLES20.GL_TRIANGLES, part.indexCount, part.indexType, 0)
            } else {
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, part.indexCount)
            }
        }

        GLES20.glDisableVertexAttribArray(positionAttribute)
        GLES20.glDisableVertexAttribArray(normalAttribute)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun dispose() {
        if (generatedBuffers.isNotEmpty()) {
            GLES20.glDeleteBuffers(generatedBuffers.size, generatedBuffers.toIntArray(), 0)
            generatedBuffers.clear()
        }
        parts.clear()
        GLES20.glDeleteProgram(program)
    }

    private fun splitGlb(glb: ByteArray): Pair<String, ByteArray> {
        if (glb.size < 20) throw IllegalArgumentException("File is too small to be a GLB")
        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        if (header.int != 0x46546C67) throw IllegalArgumentException("Not a GLB file")
        val version = header.int
        if (version != 2) throw IllegalArgumentException("Unsupported glTF version $version")
        val declaredLength = header.int
        if (declaredLength > glb.size) throw IllegalArgumentException("Truncated GLB file")

        var jsonText: String? = null
        var binBytes = ByteArray(0)
        var offset = 12
        while (offset + 8 <= declaredLength) {
            header.position(offset)
            val chunkLength = header.int
            val chunkType = header.int
            val start = offset + 8
            val end = start + chunkLength
            if (chunkLength < 0 || end > declaredLength) break
            when (chunkType) {
                0x4E4F534A -> jsonText = String(glb, start, chunkLength, Charsets.UTF_8)
                0x004E4942 -> binBytes = glb.copyOfRange(start, end)
            }
            offset = end
        }
        return (jsonText ?: throw IllegalArgumentException("GLB has no JSON chunk")) to binBytes
    }

    private fun accessor(index: Int): Accessor? {
        if (index < 0 || index >= accessors.length()) return null
        val acc = accessors.optJSONObject(index) ?: return null
        val viewIndex = acc.optInt("bufferView", -1)
        if (viewIndex < 0 || viewIndex >= bufferViews.length()) return null
        val view = bufferViews.optJSONObject(viewIndex) ?: return null

        val components = when (acc.optString("type")) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            else -> return null
        }
        val componentBytes = when (acc.optInt("componentType")) {
            5120, 5121 -> 1
            5122, 5123 -> 2
            5125, 5126 -> 4
            else -> return null
        }
        val elementSize = components * componentBytes
        val stride = view.optInt("byteStride", 0).takeIf { it > 0 } ?: elementSize
        val start = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val count = acc.optInt("count", 0)
        if (count <= 0 || start < 0 || start + (count - 1) * stride + elementSize > binarySize) return null
        return Accessor(start, count, acc.optInt("componentType"), components, stride)
    }

    private fun readGeometry(primitive: JSONObject, json: JSONObject): Geometry? {
        val attributes = primitive.optJSONObject("attributes") ?: return null
        val position = accessor(attributes.optInt("POSITION", -1)) ?: return null
        if (position.componentType != 5126 || position.components != 3) return null
        val normal = accessor(attributes.optInt("NORMAL", -1))

        val vertices = FloatArray(position.count * FLOATS_PER_VERTEX)
        for (i in 0 until position.count) {
            val hasNormal = normal != null && normal.componentType == 5126 && normal.components == 3
            vertices[i * FLOATS_PER_VERTEX] = floatAt(position, i, 0)
            vertices[i * FLOATS_PER_VERTEX + 1] = floatAt(position, i, 1)
            vertices[i * FLOATS_PER_VERTEX + 2] = floatAt(position, i, 2)
            vertices[i * FLOATS_PER_VERTEX + 3] = if (hasNormal) floatAt(normal!!, i, 0) else 0f
            vertices[i * FLOATS_PER_VERTEX + 4] = if (hasNormal) floatAt(normal!!, i, 1) else 1f
            vertices[i * FLOATS_PER_VERTEX + 5] = if (hasNormal) floatAt(normal!!, i, 2) else 0f
        }

        val indexAccessor = primitive.optInt("indices", -1).takeIf { it >= 0 }?.let { accessor(it) }
        val indices = indexAccessor?.let { acc -> IntArray(acc.count) { i -> intAt(acc, i) } }
        return Geometry(vertices, indices, baseColor(json, primitive.optInt("material", -1)))
    }

    private fun floatAt(accessor: Accessor, index: Int, component: Int): Float =
        binary.getFloat(accessor.start + index * accessor.stride + component * 4)

    private fun intAt(accessor: Accessor, index: Int): Int {
        val offset = accessor.start + index * accessor.stride
        return when (accessor.componentType) {
            5120 -> binary.get(offset).toInt()
            5121 -> binary.get(offset).toInt() and 0xFF
            5122 -> binary.getShort(offset).toInt()
            5123 -> binary.getShort(offset).toInt() and 0xFFFF
            5125 -> binary.getInt(offset)
            else -> 0
        }
    }

    private fun baseColor(json: JSONObject, materialIndex: Int): FloatArray {
        val fallback = floatArrayOf(0.78f, 0.82f, 0.88f, 1f)
        if (materialIndex < 0) return fallback
        val material = json.optJSONArray("materials")?.optJSONObject(materialIndex) ?: return fallback
        val factor = material.optJSONObject("pbrMetallicRoughness")
            ?.optJSONArray("baseColorFactor") ?: return fallback
        return floatArrayOf(
            factor.optDouble(0, 0.78).toFloat(),
            factor.optDouble(1, 0.82).toFloat(),
            factor.optDouble(2, 0.88).toFloat(),
            factor.optDouble(3, 1.0).toFloat()
        )
    }

    private fun collectNodes(json: JSONObject, meshGeometries: List<List<Geometry>>) {
        val nodes = json.optJSONArray("nodes")
        if (nodes == null || nodes.length() == 0) {
            meshGeometries.flatten().forEach { upload(it, identityMatrix()) }
            return
        }

        val roots = mutableListOf<Int>()
        val scenes = json.optJSONArray("scenes")
        if (scenes != null && scenes.length() > 0) {
            val sceneNodes = scenes.optJSONObject(0)?.optJSONArray("nodes")
            if (sceneNodes != null) for (i in 0 until sceneNodes.length()) roots.add(sceneNodes.optInt(i))
        } else {
            for (i in 0 until nodes.length()) roots.add(i)
        }
        if (roots.isEmpty()) {
            meshGeometries.flatten().forEach { upload(it, identityMatrix()) }
            return
        }
        for (root in roots) visitNode(nodes, root, identityMatrix(), meshGeometries, mutableSetOf())
    }

    private fun visitNode(
        nodes: JSONArray,
        index: Int,
        parent: FloatArray,
        meshGeometries: List<List<Geometry>>,
        visited: MutableSet<Int>
    ) {
        if (index < 0 || index >= nodes.length() || !visited.add(index)) return
        val node = nodes.optJSONObject(index) ?: return
        val world = FloatArray(16)
        Matrix.multiplyMM(world, 0, parent, 0, localMatrix(node), 0)

        val meshIndex = node.optInt("mesh", -1)
        if (meshIndex in meshGeometries.indices) {
            meshGeometries[meshIndex].forEach { upload(it, world) }
        }
        val children = node.optJSONArray("children") ?: return
        for (i in 0 until children.length()) {
            visitNode(nodes, children.optInt(i), world, meshGeometries, visited)
        }
    }

    private fun localMatrix(node: JSONObject): FloatArray {
        node.optJSONArray("matrix")?.let { array ->
            val matrix = FloatArray(16)
            for (i in 0..15) {
                matrix[i] = array.optDouble(i, if (i % 5 == 0) 1.0 else 0.0).toFloat()
            }
            return matrix
        }

        val translation = FloatArray(16)
        Matrix.setIdentityM(translation, 0)
        node.optJSONArray("translation")?.let {
            translation[12] = it.optDouble(0, 0.0).toFloat()
            translation[13] = it.optDouble(1, 0.0).toFloat()
            translation[14] = it.optDouble(2, 0.0).toFloat()
        }

        val rotation = FloatArray(16)
        Matrix.setIdentityM(rotation, 0)
        node.optJSONArray("rotation")?.let { q ->
            var x = q.optDouble(0, 0.0).toFloat()
            var y = q.optDouble(1, 0.0).toFloat()
            var z = q.optDouble(2, 0.0).toFloat()
            var w = q.optDouble(3, 1.0).toFloat()
            val length = sqrt(x * x + y * y + z * z + w * w)
            if (length > 0f) {
                x /= length; y /= length; z /= length; w /= length
                rotation[0] = 1f - 2f * (y * y + z * z)
                rotation[1] = 2f * (x * y + z * w)
                rotation[2] = 2f * (x * z - y * w)
                rotation[4] = 2f * (x * y - z * w)
                rotation[5] = 1f - 2f * (x * x + z * z)
                rotation[6] = 2f * (y * z + x * w)
                rotation[8] = 2f * (x * z + y * w)
                rotation[9] = 2f * (y * z - x * w)
                rotation[10] = 1f - 2f * (x * x + y * y)
            }
        }

        val scale = FloatArray(16)
        Matrix.setIdentityM(scale, 0)
        node.optJSONArray("scale")?.let {
            scale[0] = it.optDouble(0, 1.0).toFloat()
            scale[5] = it.optDouble(1, 1.0).toFloat()
            scale[10] = it.optDouble(2, 1.0).toFloat()
        }

        val combined = FloatArray(16)
        Matrix.multiplyMM(combined, 0, translation, 0, rotation, 0)
        val result = FloatArray(16)
        Matrix.multiplyMM(result, 0, combined, 0, scale, 0)
        return result
    }

    private fun upload(geometry: Geometry, world: FloatArray) {
        val vbo = IntArray(1)
        GLES20.glGenBuffers(1, vbo, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[0])
        val vertexBuffer = ByteBuffer.allocateDirect(geometry.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        vertexBuffer.put(geometry.vertices)
        vertexBuffer.position(0)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER, geometry.vertices.size * 4, vertexBuffer, GLES20.GL_STATIC_DRAW
        )
        generatedBuffers.add(vbo[0])

        var ibo = 0
        var indexCount = geometry.vertices.size / FLOATS_PER_VERTEX
        var indexType = GLES20.GL_UNSIGNED_SHORT
        val indices = geometry.indices
        if (indices != null) {
            indexCount = indices.size
            val iboHandle = IntArray(1)
            GLES20.glGenBuffers(1, iboHandle, 0)
            ibo = iboHandle[0]
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
            if ((indices.maxOrNull() ?: 0) <= 65535) {
                val shortBuffer = ByteBuffer.allocateDirect(indices.size * 2)
                    .order(ByteOrder.nativeOrder()).asShortBuffer()
                indices.forEach { shortBuffer.put(it.toShort()) }
                shortBuffer.position(0)
                GLES20.glBufferData(
                    GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, shortBuffer, GLES20.GL_STATIC_DRAW
                )
                indexType = GLES20.GL_UNSIGNED_SHORT
            } else {
                val intBuffer = ByteBuffer.allocateDirect(indices.size * 4)
                    .order(ByteOrder.nativeOrder()).asIntBuffer()
                intBuffer.put(indices)
                intBuffer.position(0)
                GLES20.glBufferData(
                    GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, intBuffer, GLES20.GL_STATIC_DRAW
                )
                indexType = GLES20.GL_UNSIGNED_INT
            }
            generatedBuffers.add(ibo)
        }

        parts.add(Part(vbo[0], ibo, indexCount, indexType, geometry.color, world))
    }

    private fun identityMatrix(): FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private companion object {
        const val FLOATS_PER_VERTEX = 6
    }
}
