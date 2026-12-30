package com.example.armodelplacement.rendering

import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

private const val TAG = "GlbModel"

/**
 * Minimal glTF 2.0 binary (.glb) loader + renderer.
 *
 * Supports: mesh POSITION/NORMAL attributes, indexed & non-indexed triangles,
 * node TRS/matrix transforms, and pbrMetallicRoughness.baseColorFactor as a
 * flat colour. No textures, Draco/meshopt compression, or skins.
 */
class GlbModel private constructor(
    val parts: List<Part>,
    val boundsMin: FloatArray,
    val boundsMax: FloatArray,
) {
    class Part(
        val vertices: FloatBuffer,   // interleaved pos3 + normal3
        val indices: IntBuffer?,     // null -> non-indexed
        val indexCount: Int,
        val vertexCount: Int,
        val color: FloatArray,       // rgba baseColorFactor
    ) {
        fun draw(indexCountArg: Int) {
            GlbModel.programUse()
            vertices.position(0)
            GLES30.glEnableVertexAttribArray(GlbModel.aPos)
            GLES30.glVertexAttribPointer(GlbModel.aPos, 3, GLES30.GL_FLOAT, false, 24, vertices)
            vertices.position(3)
            GLES30.glEnableVertexAttribArray(GlbModel.aNormal)
            GLES30.glVertexAttribPointer(GlbModel.aNormal, 3, GLES30.GL_FLOAT, false, 24, vertices)
            if (indices != null) {
                indices.position(0)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCountArg, GLES30.GL_UNSIGNED_INT, indices)
            } else {
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, indexCountArg)
            }
            GLES30.glDisableVertexAttribArray(GlbModel.aPos)
            GLES30.glDisableVertexAttribArray(GlbModel.aNormal)
        }
    }

    companion object {
        private var program = 0
        var aPos = 0; private set
        var aNormal = 0; private set
        private var uMVP = 0
        private var uModelView = 0
        private var uNormalMatrix = 0
        private var uColor = 0
        private var uLightDir = 0
        private var uAmbient = 0
        private var uDirIntensity = 0
        private var uAlpha = 0
        private var uTint = 0
        private var initialized = false

        private val vertexShader = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            uniform mat4 uMVP;
            uniform mat4 uModelView;
            uniform mat3 uNormalMatrix;
            out vec3 vNormal;
            out vec3 vViewPos;
            void main() {
                vec4 mv = uModelView * vec4(aPos, 1.0);
                vViewPos = mv.xyz;
                vNormal = normalize(uNormalMatrix * aNormal);
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """.trimIndent()

        private val fragmentShader = """
            #version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vViewPos;
            uniform vec4 uColor;
            uniform vec3 uLightDir;
            uniform float uAmbient;
            uniform float uDirIntensity;
            uniform float uAlpha;
            uniform vec3 uTint;
            out vec4 fragColor;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 l = normalize(uLightDir);
                float ndl = max(dot(n, l), 0.0);
                float hemi = 0.5 + 0.5 * n.y;
                vec3 col = uColor.rgb * uTint *
                    (uAmbient * (0.6 + 0.4 * hemi) + uDirIntensity * ndl);
                vec3 v = normalize(-vViewPos);
                vec3 h = normalize(l + v);
                float spec = pow(max(dot(n, h), 0.0), 32.0) * 0.25 * uDirIntensity;
                col += spec * uTint;
                fragColor = vec4(col, uColor.a * uAlpha);
            }
        """.trimIndent()

        fun ensureProgram() {
            if (initialized) return
            program = ShaderUtil.createProgram(vertexShader, fragmentShader)
            aPos = GLES30.glGetAttribLocation(program, "aPos")
            aNormal = GLES30.glGetAttribLocation(program, "aNormal")
            uMVP = GLES30.glGetUniformLocation(program, "uMVP")
            uModelView = GLES30.glGetUniformLocation(program, "uModelView")
            uNormalMatrix = GLES30.glGetUniformLocation(program, "uNormalMatrix")
            uColor = GLES30.glGetUniformLocation(program, "uColor")
            uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
            uAmbient = GLES30.glGetUniformLocation(program, "uAmbient")
            uDirIntensity = GLES30.glGetUniformLocation(program, "uDirIntensity")
            uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
            uTint = GLES30.glGetUniformLocation(program, "uTint")
            initialized = true
        }

        internal fun programUse() {
            ensureProgram()
            GLES30.glUseProgram(program)
        }
    }

    private val mvp = FloatArray(16)
    private val mv = FloatArray(16)
    private val normalMatrix = FloatArray(9)
    private val tmp = FloatArray(16)
    private val lightDirView = FloatArray(3)
    private val tint = floatArrayOf(1f, 1f, 1f)

    /**
     * Draw every part. anchorMatrix already includes placement; yawDeg rotates
     * the model around its local Y before that transform is applied.
     */
    fun draw(
        viewMatrix: FloatArray,
        projectionMatrix: FloatArray,
        anchorMatrix: FloatArray,
        yawDeg: Float,
        lightDirWorld: FloatArray,
        ambient: Float,
        dirIntensity: Float,
        alpha: Float,
        collisionTint: Boolean,
    ) {
        ensureProgram()
        GLES30.glUseProgram(program)

        // model = anchor * rotY(yaw)
        Matrix.setIdentityM(tmp, 0)
        Matrix.rotateM(tmp, 0, yawDeg, 0f, 1f, 0f)
        Matrix.multiplyMM(mv, 0, anchorMatrix, 0, tmp, 0) // mv = model matrix
        Matrix.multiplyMM(mvp, 0, projectionMatrix, 0, viewMatrix, 0)
        // mvp = proj * view * model
        val pvm = FloatArray(16)
        Matrix.multiplyMM(pvm, 0, projectionMatrix, 0, viewMatrix, 0)
        Matrix.multiplyMM(mvp, 0, pvm, 0, mv, 0)
        // modelView = view * model
        Matrix.multiplyMM(mv, 0, viewMatrix, 0, mv, 0)

        // normal matrix = upper 3x3 of modelView
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                normalMatrix[r * 3 + c] = mv[c * 4 + r]
            }
        }

        // light dir world -> view space (direction vector, w=0)
        Matrix.multiplyMV(lightDirView, 0, viewMatrix, 0,
            floatArrayOf(lightDirWorld[0], lightDirWorld[1], lightDirWorld[2], 0f), 0)
        val len = kotlin.math.sqrt(
            lightDirView[0] * lightDirView[0] +
            lightDirView[1] * lightDirView[1] +
            lightDirView[2] * lightDirView[2]
        ).coerceAtLeast(1e-6f)
        lightDirView[0] /= len; lightDirView[1] /= len; lightDirView[2] /= len

        if (collisionTint) {
            tint[0] = 1f; tint[1] = 0.15f; tint[2] = 0.15f
        } else {
            tint[0] = 1f; tint[1] = 1f; tint[2] = 1f
        }

        GLES30.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
        GLES30.glUniformMatrix4fv(uModelView, 1, false, mv, 0)
        GLES30.glUniformMatrix3fv(uNormalMatrix, 1, false, normalMatrix, 0)
        GLES30.glUniform3fv(uLightDir, 1, lightDirView, 0)
        GLES30.glUniform1f(uAmbient, ambient)
        GLES30.glUniform1f(uDirIntensity, dirIntensity)
        GLES30.glUniform1f(uAlpha, alpha)
        GLES30.glUniform3fv(uTint, 1, tint, 0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(alpha >= 0.99f)

        for (part in parts) {
            GLES30.glUniform4f(uColor, part.color[0], part.color[1], part.color[2], part.color[3])
            part.draw(part.indexCount)
        }

        GLES30.glDepthMask(true)
    }

    // ---------- GLB parsing ----------

    class ParseException(message: String) : Exception(message)

    object Parser {
        private const val GLB_MAGIC = 0x46546C67
        private const val CHUNK_JSON = 0x4E4F534A
        private const val CHUNK_BIN = 0x004E4942

        fun parse(bytes: ByteArray): GlbModel {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.remaining() < 12) throw ParseException("file too small")
            if (buf.int != GLB_MAGIC) throw ParseException("not a GLB file")
            buf.int // version
            buf.int // total length

            var jsonStr: String? = null
            var bin: ByteArray? = null
            while (buf.remaining() >= 8) {
                val chunkLen = buf.int
                val chunkType = buf.int
                if (buf.remaining() < chunkLen) break
                val chunk = ByteArray(chunkLen)
                buf.get(chunk)
                when (chunkType) {
                    CHUNK_JSON -> jsonStr = String(chunk, Charsets.UTF_8).trimEnd(' ', '\u0000')
                    CHUNK_BIN -> bin = chunk
                }
            }
            val json = jsonStr?.let { JSONObject(it) }
                ?: throw ParseException("missing JSON chunk")
            val binBytes = bin ?: ByteArray(0)
            val binBuf = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)

            val bufferViews = json.optJSONArray("bufferViews")
            val accessors = json.optJSONArray("accessors")
                ?: throw ParseException("no accessors")
            val meshes = json.optJSONArray("meshes")
                ?: throw ParseException("no meshes")
            val nodes = json.optJSONArray("nodes")
            val materials = json.optJSONArray("materials")
            val scenes = json.optJSONArray("scenes")
            val sceneNodes = scenes?.optJSONObject(0)?.optJSONArray("nodes")

            val boundsMin = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val boundsMax = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            val parts = mutableListOf<Part>()

            fun accessorFloats(accIdx: Int): FloatArray {
                val acc = accessors.getJSONObject(accIdx)
                val bv = bufferViews!!.getJSONObject(acc.getInt("bufferView"))
                val compType = acc.getInt("componentType")
                require(compType == 5126) { "unsupported accessor componentType $compType" }
                val count = acc.getInt("count")
                val type = acc.getString("type")
                val comps = when (type) {
                    "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; "MAT4" -> 16
                    else -> throw ParseException("unsupported accessor type $type")
                }
                val stride = if (bv.has("byteStride")) bv.getInt("byteStride") else comps * 4
                var offset = (bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0))
                val out = FloatArray(count * comps)
                var oi = 0
                for (i in 0 until count) {
                    for (c in 0 until comps) {
                        binBuf.position(offset + c * 4)
                        out[oi++] = binBuf.float
                    }
                    offset += stride
                }
                return out
            }

            fun accessorIndices(accIdx: Int): IntArray {
                val acc = accessors.getJSONObject(accIdx)
                val bv = bufferViews!!.getJSONObject(acc.getInt("bufferView"))
                val compType = acc.getInt("componentType")
                val count = acc.getInt("count")
                val stride = if (bv.has("byteStride")) bv.getInt("byteStride") else when (compType) {
                    5121 -> 1; 5123 -> 2; 5125 -> 4; else -> 4
                }
                var offset = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
                val out = IntArray(count)
                for (i in 0 until count) {
                    when (compType) {
                        5121 -> { binBuf.position(offset); out[i] = binBuf.get().toInt() and 0xFF }
                        5123 -> { binBuf.position(offset); out[i] = binBuf.short.toInt() and 0xFFFF }
                        5125 -> { binBuf.position(offset); out[i] = binBuf.int }
                        else -> throw ParseException("bad index componentType $compType")
                    }
                    offset += stride
                }
                return out
            }

            fun materialColor(materialIdx: Int?): FloatArray {
                if (materialIdx == null || materials == null) return floatArrayOf(0.8f, 0.8f, 0.8f, 1f)
                val mat = materials.optJSONObject(materialIdx) ?: return floatArrayOf(0.8f, 0.8f, 0.8f, 1f)
                val pbr = mat.optJSONObject("pbrMetallicRoughness")
                val arr = pbr?.optJSONArray("baseColorFactor")
                if (arr == null || arr.length() < 4) return floatArrayOf(0.8f, 0.8f, 0.8f, 1f)
                return floatArrayOf(
                    arr.getDouble(0).toFloat(), arr.getDouble(1).toFloat(),
                    arr.getDouble(2).toFloat(), arr.getDouble(3).toFloat(),
                )
            }

            // ---- node world transforms ----
            fun quatToMat4(x: Float, y: Float, z: Float, w: Float): FloatArray {
                val m = FloatArray(16)
                Matrix.setIdentityM(m, 0)
                val xx = x * x; val yy = y * y; val zz = z * z
                val xy = x * y; val xz = x * z; val yz = y * z
                val wx = w * x; val wy = w * y; val wz = w * z
                // column-major rotation part
                m[0] = 1 - 2 * (yy + zz); m[1] = 2 * (xy + wz);     m[2] = 2 * (xz - wy)
                m[4] = 2 * (xy - wz);     m[5] = 1 - 2 * (xx + zz); m[6] = 2 * (yz + wx)
                m[8] = 2 * (xz + wy);     m[9] = 2 * (yz - wx);     m[10] = 1 - 2 * (xx + yy)
                return m
            }

            fun localMatrix(node: JSONObject): FloatArray {
                if (node.has("matrix")) {
                    val arr = node.getJSONArray("matrix")
                    val m = FloatArray(16)
                    for (i in 0 until 16) m[i] = arr.getDouble(i).toFloat()
                    return m
                }
                val t = node.optJSONArray("translation")
                val r = node.optJSONArray("rotation")
                val s = node.optJSONArray("scale")
                val tx = if (t != null && t.length() > 0) t.getDouble(0).toFloat() else 0f
                val ty = if (t != null && t.length() > 1) t.getDouble(1).toFloat() else 0f
                val tz = if (t != null && t.length() > 2) t.getDouble(2).toFloat() else 0f
                val qx = if (r != null && r.length() > 0) r.getDouble(0).toFloat() else 0f
                val qy = if (r != null && r.length() > 1) r.getDouble(1).toFloat() else 0f
                val qz = if (r != null && r.length() > 2) r.getDouble(2).toFloat() else 0f
                val qw = if (r != null && r.length() > 3) r.getDouble(3).toFloat() else 1f
                val sx = if (s != null && s.length() > 0) s.getDouble(0).toFloat() else 1f
                val sy = if (s != null && s.length() > 1) s.getDouble(1).toFloat() else 1f
                val sz = if (s != null && s.length() > 2) s.getDouble(2).toFloat() else 1f

                val m = FloatArray(16)
                Matrix.setIdentityM(m, 0)
                // M = T * R * S
                val rs = quatToMat4(qx, qy, qz, qw)
                for (i in 0 until 4) rs[i * 4 + 3] = 0f // clear translation col
                // apply scale into rotation matrix columns
                rs[0] *= sx; rs[1] *= sx; rs[2] *= sx
                rs[4] *= sy; rs[5] *= sy; rs[6] *= sy
                rs[8] *= sz; rs[9] *= sz; rs[10] *= sz
                rs[12] = tx; rs[13] = ty; rs[14] = tz; rs[15] = 1f
                return rs
            }

            val worldCache = HashMap<Int, FloatArray>()
            fun worldMatrix(idx: Int, parent: FloatArray?): FloatArray {
                worldCache[idx]?.let { return it }
                val node = nodes!!.getJSONObject(idx)
                val local = localMatrix(node)
                val m = FloatArray(16)
                if (parent == null) {
                    System.arraycopy(local, 0, m, 0, 16)
                } else {
                    Matrix.multiplyMM(m, 0, parent, 0, local, 0)
                }
                worldCache[idx] = m
                node.optJSONArray("children")?.let { children ->
                    for (i in 0 until children.length()) {
                        worldMatrix(children.getInt(i), m)
                    }
                }
                return m
            }

            fun emitPrimitive(meshIdx: Int, primIdx: Int, world: FloatArray) {
                val mesh = meshes.getJSONObject(meshIdx)
                val prim = mesh.getJSONArray("primitives").getJSONObject(primIdx)
                val attrs = prim.getJSONObject("attributes")
                val posAcc = attrs.getInt("POSITION")
                val positions = accessorFloats(posAcc)
                val vertCount = positions.size / 3

                val normals = if (attrs.has("NORMAL")) accessorFloats(attrs.getInt("NORMAL")) else null

                val interleaved = FloatArray(vertCount * 6)
                var oi = 0
                for (i in 0 until vertCount) {
                    val x = positions[i * 3]; val y = positions[i * 3 + 1]; val z = positions[i * 3 + 2]
                    // position transform (column-major)
                    val wx = world[0] * x + world[4] * y + world[8] * z + world[12]
                    val wy = world[1] * x + world[5] * y + world[9] * z + world[13]
                    val wz = world[2] * x + world[6] * y + world[10] * z + world[14]
                    // normal transform (upper 3x3, then normalize)
                    var nx = 0f; var ny = 0f; var nz = 0f
                    if (normals != null) {
                        nx = normals[i * 3]; ny = normals[i * 3 + 1]; nz = normals[i * 3 + 2]
                    } else {
                        ny = 1f
                    }
                    var tx = world[0] * nx + world[4] * ny + world[8] * nz
                    var ty = world[1] * nx + world[5] * ny + world[9] * nz
                    var tz = world[2] * nx + world[6] * ny + world[10] * nz
                    val nl = kotlin.math.sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-8f)
                    tx /= nl; ty /= nl; tz /= nl

                    interleaved[oi++] = wx; interleaved[oi++] = wy; interleaved[oi++] = wz
                    interleaved[oi++] = tx; interleaved[oi++] = ty; interleaved[oi++] = tz

                    if (wx < boundsMin[0]) boundsMin[0] = wx
                    if (wy < boundsMin[1]) boundsMin[1] = wy
                    if (wz < boundsMin[2]) boundsMin[2] = wz
                    if (wx > boundsMax[0]) boundsMax[0] = wx
                    if (wy > boundsMax[1]) boundsMax[1] = wy
                    if (wz > boundsMax[2]) boundsMax[2] = wz
                }

                val vbuf = ByteBuffer.allocateDirect(interleaved.size * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer().put(interleaved)
                vbuf.position(0)

                var ibuf: IntBuffer? = null
                var indexCount = vertCount
                if (prim.has("indices")) {
                    val idx = accessorIndices(prim.getInt("indices"))
                    indexCount = idx.size
                    ibuf = ByteBuffer.allocateDirect(idx.size * 4)
                        .order(ByteOrder.nativeOrder()).asIntBuffer().put(idx)
                    ibuf.position(0)
                }

                parts.add(
                    Part(
                        vertices = vbuf,
                        indices = ibuf,
                        indexCount = indexCount,
                        vertexCount = vertCount,
                        color = materialColor(if (prim.has("material")) prim.getInt("material") else null),
                    )
                )
            }

            // Traverse scene graph.
            if (nodes != null) {
                if (sceneNodes != null) {
                    for (i in 0 until sceneNodes.length()) {
                        val idx = sceneNodes.getInt(i)
                        worldMatrix(idx, null)
                    }
                } else {
                    for (i in 0 until nodes.length()) worldMatrix(i, null)
                }
                // Emit all mesh-bearing nodes (worldMatrix already cached).
                for (i in 0 until nodes.length()) {
                    val node = nodes.getJSONObject(i)
                    if (node.has("mesh")) {
                        val world = worldCache[i] ?: continue
                        val mesh = node.getInt("mesh")
                        val prims = meshes.getJSONObject(mesh).getJSONArray("primitives")
                        for (p in 0 until prims.length()) emitPrimitive(mesh, p, world)
                    }
                }
            }

            if (parts.isEmpty()) throw ParseException("no drawable primitives")
            if (boundsMin[0] == Float.MAX_VALUE) {
                boundsMin[0] = -0.5f; boundsMin[1] = -0.5f; boundsMin[2] = -0.5f
                boundsMax[0] = 0.5f; boundsMax[1] = 0.5f; boundsMax[2] = 0.5f
            }
            Log.i(TAG, "Loaded GLB: ${parts.size} parts, ${vertCountTotal(parts)} verts")
            return GlbModel(parts, boundsMin, boundsMax)
        }

        private fun vertCountTotal(parts: List<Part>) = parts.sumOf { it.vertexCount }
    }
}
