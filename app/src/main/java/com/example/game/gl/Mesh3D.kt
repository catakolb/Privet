package com.example.game.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved 3D triangle mesh (pos3, norm3, uv2 = 8 floats / vertex) for OpenGL ES 2.0.
 */
class GlMesh(vertices: FloatArray) {
    val vertexCount: Int = vertices.size / FLOATS_PER_VERTEX
    private val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(vertices)
            position(0)
        }

    fun drawLit(shader: LitShaderProgram) {
        if (vertexCount <= 0) return
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(3)
        GLES20.glEnableVertexAttribArray(shader.aNormal)
        GLES20.glVertexAttribPointer(shader.aNormal, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(6)
        GLES20.glEnableVertexAttribArray(shader.aTexCoord)
        GLES20.glVertexAttribPointer(shader.aTexCoord, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    fun drawSky(shader: AtmosphericSkyShader) {
        if (vertexCount <= 0) return
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(6)
        GLES20.glEnableVertexAttribArray(shader.aTexCoord)
        GLES20.glVertexAttribPointer(shader.aTexCoord, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    fun drawUnlit(shader: SkyAndEffectShader) {
        if (vertexCount <= 0) return
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(6)
        GLES20.glEnableVertexAttribArray(shader.aTexCoord)
        GLES20.glVertexAttribPointer(shader.aTexCoord, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    fun drawShadowDepth(shader: ShadowDepthShader) {
        if (vertexCount <= 0) return
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    companion object {
        const val FLOATS_PER_VERTEX = 8
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

/**
 * Curved 9-point symmetric cross-section station along a vehicle's X-axis
 * (from rocker -> lower flare -> sculpted door waist -> rounded fender shoulder -> crowned hood/deck).
 */
data class BodyStation(
    val x: Float,
    val yBot: Float,
    val yWaist: Float,
    val yShoulder: Float,
    val yDeck: Float,
    val wBot: Float,
    val wWaist: Float,
    val wShoulder: Float,
    val wDeck: Float,
    val deckCrown: Float = 0.04f
)

/**
 * Curved 7-point symmetric glass canopy / roof cross-section station.
 */
data class CanopyStation(
    val x: Float,
    val yBase: Float,
    val yMid: Float,
    val yRoof: Float,
    val wBase: Float,
    val wMid: Float,
    val wRoof: Float,
    val roofCrown: Float = 0.03f
)

/**
 * High-precision procedural 3D geometry builder supporting smooth-shaded multi-station automotive
 * lofts, curved canopies, wheel-arch fender flares, airfoil wings, and tapered cylindrical nozzles.
 */
class MeshBuilder(initialCapacityFloats: Int = 2048) {
    private var data = FloatArray(initialCapacityFloats)
    private var size = 0

    private fun ensure(extra: Int) {
        if (size + extra > data.size) {
            data = data.copyOf(maxOf(data.size * 2, size + extra))
        }
    }

    fun addVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float) {
        ensure(8)
        data[size++] = x
        data[size++] = y
        data[size++] = z
        data[size++] = nx
        data[size++] = ny
        data[size++] = nz
        data[size++] = u
        data[size++] = v
    }

    fun addTriangle(
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float
    ) {
        val ax = x2 - x1; val ay = y2 - y1; val az = z2 - z1
        val bx = x3 - x1; val by = y3 - y1; val bz = z3 - z1
        var nx = ay * bz - az * by
        var ny = az * bx - ax * bz
        var nz = ax * by - ay * bx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 0.00001f) {
            nx /= len; ny /= len; nz /= len
        } else {
            nx = 0f; ny = 1f; nz = 0f
        }
        addVertex(x1, y1, z1, nx, ny, nz, u1, v1)
        addVertex(x2, y2, z2, nx, ny, nz, u2, v2)
        addVertex(x3, y3, z3, nx, ny, nz, u3, v3)
    }

    fun addQuad(
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        x4: Float, y4: Float, z4: Float, u4: Float, v4: Float
    ) {
        addTriangle(x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3)
        addTriangle(x1, y1, z1, u1, v1, x3, y3, z3, u3, v3, x4, y4, z4, u4, v4)
    }

    /**
     * Generates a smooth-normal multi-station curved automotive body fuselage!
     * Stations MUST be ordered from rear (-X) to front (+X).
     * Smooth averaged normals allow glossy clearcoat reflections to sweep seamlessly across curves.
     */
    fun addSmoothBodyLoft(stations: List<BodyStation>, capRear: Boolean = true, capFront: Boolean = true) {
        if (stations.size < 2) return
        val nSt = stations.size
        // 11 profile points around upper + side shell from +Z bottom -> top center -> -Z bottom (closed with underside)
        val nPts = 11
        val px = Array(nSt) { FloatArray(nPts) }
        val py = Array(nSt) { FloatArray(nPts) }
        val pz = Array(nSt) { FloatArray(nPts) }

        for (i in 0 until nSt) {
            val s = stations[i]
            val ptsZ = floatArrayOf(
                s.wBot * 0.88f, s.wBot, s.wWaist, s.wShoulder, s.wDeck,
                0f,
                -s.wDeck, -s.wShoulder, -s.wWaist, -s.wBot, -s.wBot * 0.88f
            )
            val ptsY = floatArrayOf(
                s.yBot, s.yBot + 0.04f, s.yWaist, s.yShoulder, s.yDeck,
                s.yDeck + s.deckCrown,
                s.yDeck, s.yShoulder, s.yWaist, s.yBot + 0.04f, s.yBot
            )
            for (j in 0 until nPts) {
                px[i][j] = s.x
                py[i][j] = ptsY[j]
                pz[i][j] = ptsZ[j]
            }
        }
        emitSmoothLoftGrid(px, py, pz, closeBottom = true, capRear = capRear, capFront = capFront)
    }

    /**
     * Generates a smooth-shaded curved automotive glass canopy / fastback roof.
     */
    fun addSmoothCanopyLoft(stations: List<CanopyStation>, capRear: Boolean = true, capFront: Boolean = true) {
        if (stations.size < 2) return
        val nSt = stations.size
        val nPts = 7
        val px = Array(nSt) { FloatArray(nPts) }
        val py = Array(nSt) { FloatArray(nPts) }
        val pz = Array(nSt) { FloatArray(nPts) }

        for (i in 0 until nSt) {
            val s = stations[i]
            val ptsZ = floatArrayOf(s.wBase, s.wMid, s.wRoof, 0f, -s.wRoof, -s.wMid, -s.wBase)
            val ptsY = floatArrayOf(s.yBase, s.yMid, s.yRoof, s.yRoof + s.roofCrown, s.yRoof, s.yMid, s.yBase)
            for (j in 0 until nPts) {
                px[i][j] = s.x
                py[i][j] = ptsY[j]
                pz[i][j] = ptsZ[j]
            }
        }
        emitSmoothLoftGrid(px, py, pz, closeBottom = false, capRear = capRear, capFront = capFront)
    }

    private fun emitSmoothLoftGrid(
        px: Array<FloatArray>,
        py: Array<FloatArray>,
        pz: Array<FloatArray>,
        closeBottom: Boolean,
        capRear: Boolean,
        capFront: Boolean
    ) {
        val nSt = px.size
        val nPts = px[0].size
        val nx = Array(nSt) { FloatArray(nPts) }
        val ny = Array(nSt) { FloatArray(nPts) }
        val nz = Array(nSt) { FloatArray(nPts) }

        // Accumulate area-weighted face normals onto vertices for silky smooth automotive curvature
        for (i in 0 until nSt - 1) {
            for (j in 0 until nPts - 1) {
                val ax = px[i + 1][j] - px[i][j]
                val ay = py[i + 1][j] - py[i][j]
                val az = pz[i + 1][j] - pz[i][j]
                val bx = px[i][j + 1] - px[i][j]
                val by = py[i][j + 1] - py[i][j]
                val bz = pz[i][j + 1] - pz[i][j]
                // Outward normal for (i,j) -> (i+1,j) -> (i+1,j+1) -> (i,j+1)
                val fnx = ay * bz - az * by
                val fny = az * bx - ax * bz
                val fnz = ax * by - ay * bx
                nx[i][j] += fnx; ny[i][j] += fny; nz[i][j] += fnz
                nx[i + 1][j] += fnx; ny[i + 1][j] += fny; nz[i + 1][j] += fnz
                nx[i + 1][j + 1] += fnx; ny[i + 1][j + 1] += fny; nz[i + 1][j + 1] += fnz
                nx[i][j + 1] += fnx; ny[i][j + 1] += fny; nz[i][j + 1] += fnz
            }
        }
        for (i in 0 until nSt) {
            for (j in 0 until nPts) {
                val len = sqrt(nx[i][j] * nx[i][j] + ny[i][j] * ny[i][j] + nz[i][j] * nz[i][j])
                if (len > 0.00001f) {
                    nx[i][j] /= len; ny[i][j] /= len; nz[i][j] /= len
                } else {
                    nx[i][j] = 0f; ny[i][j] = 1f; nz[i][j] = 0f
                }
            }
        }

        // Emit smooth-shaded quads
        for (i in 0 until nSt - 1) {
            val u0 = i.toFloat() / (nSt - 1)
            val u1 = (i + 1).toFloat() / (nSt - 1)
            for (j in 0 until nPts - 1) {
                val v0 = j.toFloat() / (nPts - 1)
                val v1 = (j + 1).toFloat() / (nPts - 1)
                addVertex(px[i][j], py[i][j], pz[i][j], nx[i][j], ny[i][j], nz[i][j], u0, v0)
                addVertex(px[i + 1][j], py[i + 1][j], pz[i + 1][j], nx[i + 1][j], ny[i + 1][j], nz[i + 1][j], u1, v0)
                addVertex(px[i + 1][j + 1], py[i + 1][j + 1], pz[i + 1][j + 1], nx[i + 1][j + 1], ny[i + 1][j + 1], nz[i + 1][j + 1], u1, v1)

                addVertex(px[i][j], py[i][j], pz[i][j], nx[i][j], ny[i][j], nz[i][j], u0, v0)
                addVertex(px[i + 1][j + 1], py[i + 1][j + 1], pz[i + 1][j + 1], nx[i + 1][j + 1], ny[i + 1][j + 1], nz[i + 1][j + 1], u1, v1)
                addVertex(px[i][j + 1], py[i][j + 1], pz[i][j + 1], nx[i][j + 1], ny[i][j + 1], nz[i][j + 1], u0, v1)
            }
            if (closeBottom) {
                addQuad(
                    px[i][nPts - 1], py[i][nPts - 1], pz[i][nPts - 1], 0f, 0f,
                    px[i + 1][nPts - 1], py[i + 1][nPts - 1], pz[i + 1][nPts - 1], 1f, 0f,
                    px[i + 1][0], py[i + 1][0], pz[i + 1][0], 1f, 1f,
                    px[i][0], py[i][0], pz[i][0], 0f, 1f
                )
            }
        }

        // Clean fan caps for rear (-X) and front (+X) with outward-facing CCW winding
        if (capRear) {
            val midY = (py[0][0] + py[0][nPts / 2]) * 0.5f
            val rx = px[0][0]
            for (j in 0 until nPts - 1) {
                addTriangle(
                    rx, midY, 0f, 0.5f, 0.5f,
                    rx, py[0][j], pz[0][j], 0f, 0f,
                    rx, py[0][j + 1], pz[0][j + 1], 1f, 0f
                )
            }
            if (closeBottom) {
                addTriangle(
                    rx, midY, 0f, 0.5f, 0.5f,
                    rx, py[0][nPts - 1], pz[0][nPts - 1], 1f, 1f,
                    rx, py[0][0], pz[0][0], 0f, 1f
                )
            }
        }
        if (capFront) {
            val last = nSt - 1
            val midY = (py[last][0] + py[last][nPts / 2]) * 0.5f
            val fx = px[last][0]
            for (j in 0 until nPts - 1) {
                addTriangle(
                    fx, midY, 0f, 0.5f, 0.5f,
                    fx, py[last][j + 1], pz[last][j + 1], 1f, 0f,
                    fx, py[last][j], pz[last][j], 0f, 0f
                )
            }
            if (closeBottom) {
                addTriangle(
                    fx, midY, 0f, 0.5f, 0.5f,
                    fx, py[last][0], pz[last][0], 0f, 1f,
                    fx, py[last][nPts - 1], pz[last][nPts - 1], 1f, 1f
                )
            }
        }
    }

    /**
     * Curved 3D sculpted semicircular wheel-arch fender flare wrapping cleanly over a wheel.
     */
    fun addWheelArchFlare(
        cx: Float, cy: Float, sideZ: Float,
        innerR: Float, outerR: Float, depthZ: Float,
        segments: Int = 10
    ) {
        val sign = if (sideZ >= 0f) 1f else -1f
        val zIn = sideZ - sign * depthZ * 0.5f
        val zOut = sideZ + sign * depthZ * 0.5f
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segments) * PI.toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val ix0 = cx + c0 * innerR; val iy0 = cy + s0 * innerR
            val ox0 = cx + c0 * outerR; val oy0 = cy + s0 * outerR
            val ix1 = cx + c1 * innerR; val iy1 = cy + s1 * innerR
            val ox1 = cx + c1 * outerR; val oy1 = cy + s1 * outerR

            // Outer sculpted lip rim
            if (sign > 0f) {
                addQuad(ix0, iy0, zOut, 0f, 0f, ox0, oy0, zOut, 1f, 0f, ox1, oy1, zOut, 1f, 1f, ix1, iy1, zOut, 0f, 1f)
                addQuad(ox0, oy0, zOut, 0f, 0f, ox0, oy0, zIn, 1f, 0f, ox1, oy1, zIn, 1f, 1f, ox1, oy1, zOut, 0f, 1f)
            } else {
                addQuad(ix1, iy1, zOut, 0f, 1f, ox1, oy1, zOut, 1f, 1f, ox0, oy0, zOut, 1f, 0f, ix0, iy0, zOut, 0f, 0f)
                addQuad(ox1, oy1, zOut, 0f, 1f, ox1, oy1, zIn, 1f, 1f, ox0, oy0, zIn, 1f, 0f, ox0, oy0, zOut, 0f, 0f)
            }
        }
    }

    /**
     * Smooth tapered cylinder along the X axis (exhaust pipes, SpaceX de Laval rocket bells, COPV gas tanks!).
     */
    fun addTaperedCylinderX(
        x0: Float, x1: Float, cy: Float, cz: Float,
        r0: Float, r1: Float,
        segments: Int = 14,
        capStart: Boolean = true,
        capEnd: Boolean = true
    ) {
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val y00 = cy + c0 * r0; val z00 = cz + s0 * r0
            val y01 = cy + c1 * r0; val z01 = cz + s1 * r0
            val y10 = cy + c0 * r1; val z10 = cz + s0 * r1
            val y11 = cy + c1 * r1; val z11 = cz + s1 * r1

            // Outward smooth radial normals & CCW outward-facing winding
            addVertex(x0, y00, z00, 0f, c0, s0, 0f, 0f)
            addVertex(x1, y11, z11, 0f, c1, s1, 1f, 1f)
            addVertex(x1, y10, z10, 0f, c0, s0, 1f, 0f)

            addVertex(x0, y00, z00, 0f, c0, s0, 0f, 0f)
            addVertex(x0, y01, z01, 0f, c1, s1, 0f, 1f)
            addVertex(x1, y11, z11, 0f, c1, s1, 1f, 1f)

            if (capStart) {
                addVertex(x0, cy, cz, -1f, 0f, 0f, 0.5f, 0.5f)
                addVertex(x0, y00, z00, -1f, 0f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
                addVertex(x0, y01, z01, -1f, 0f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
            }
            if (capEnd) {
                addVertex(x1, cy, cz, 1f, 0f, 0f, 0.5f, 0.5f)
                addVertex(x1, y11, z11, 1f, 0f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
                addVertex(x1, y10, z10, 1f, 0f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            }
        }
    }

    /**
     * Sculpted aerodynamic rear spoiler wing with curved cambered airfoil cross-section.
     */
    fun addAirfoilWing(cx: Float, cy: Float, spanZ: Float, chordX: Float, thickness: Float, pitchUp: Float = 0.05f) {
        val hz = spanZ * 0.5f
        val xLead = cx + chordX * 0.5f
        val xMid = cx + chordX * 0.12f
        val xTrail = cx - chordX * 0.5f
        val yLead = cy - pitchUp * 0.4f
        val yMidTop = cy + thickness
        val yMidBot = cy - thickness * 0.35f
        val yTrail = cy + pitchUp

        // Top cambered surface
        addQuad(xMid, yMidTop, hz, 0f, 0f, xLead, yLead, hz, 1f, 0f, xLead, yLead, -hz, 1f, 1f, xMid, yMidTop, -hz, 0f, 1f)
        addQuad(xTrail, yTrail, hz, 0f, 0f, xMid, yMidTop, hz, 1f, 0f, xMid, yMidTop, -hz, 1f, 1f, xTrail, yTrail, -hz, 0f, 1f)
        // Bottom surface
        addQuad(xLead, yLead, hz, 0f, 0f, xMid, yMidBot, hz, 1f, 0f, xMid, yMidBot, -hz, 1f, 1f, xLead, yLead, -hz, 0f, 1f)
        addQuad(xMid, yMidBot, hz, 0f, 0f, xTrail, yTrail, hz, 1f, 0f, xTrail, yTrail, -hz, 1f, 1f, xMid, yMidBot, -hz, 0f, 1f)
    }

    fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        val x0 = cx - sx * 0.5f; val x1 = cx + sx * 0.5f
        val y0 = cy - sy * 0.5f; val y1 = cy + sy * 0.5f
        val z0 = cz - sz * 0.5f; val z1 = cz + sz * 0.5f

        addQuad(x0, y1, z1, 0f, 1f, x1, y1, z1, 1f, 1f, x1, y1, z0, 1f, 0f, x0, y1, z0, 0f, 0f)
        addQuad(x0, y0, z0, 0f, 0f, x1, y0, z0, 1f, 0f, x1, y0, z1, 1f, 1f, x0, y0, z1, 0f, 1f)
        addQuad(x1, y0, z1, 0f, 1f, x1, y0, z0, 1f, 1f, x1, y1, z0, 1f, 0f, x1, y1, z1, 0f, 0f)
        addQuad(x0, y0, z0, 0f, 1f, x0, y0, z1, 1f, 1f, x0, y1, z1, 1f, 0f, x0, y1, z0, 0f, 0f)
        addQuad(x0, y0, z1, 0f, 1f, x1, y0, z1, 1f, 1f, x1, y1, z1, 1f, 0f, x0, y1, z1, 0f, 0f)
        addQuad(x1, y0, z0, 0f, 1f, x0, y0, z0, 1f, 1f, x0, y1, z0, 1f, 0f, x1, y1, z0, 0f, 0f)
    }

    fun addBoxSideWalls(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        val x0 = cx - sx * 0.5f; val x1 = cx + sx * 0.5f
        val y0 = cy - sy * 0.5f; val y1 = cy + sy * 0.5f
        val z0 = cz - sz * 0.5f; val z1 = cz + sz * 0.5f

        addQuad(x1, y0, z1, 0f, 1f, x1, y0, z0, 1f, 1f, x1, y1, z0, 1f, 0f, x1, y1, z1, 0f, 0f)
        addQuad(x0, y0, z0, 0f, 1f, x0, y0, z1, 1f, 1f, x0, y1, z1, 1f, 0f, x0, y1, z0, 0f, 0f)
        addQuad(x0, y0, z1, 0f, 1f, x1, y0, z1, 1f, 1f, x1, y1, z1, 1f, 0f, x0, y1, z1, 0f, 0f)
        addQuad(x1, y0, z0, 0f, 1f, x0, y0, z0, 1f, 1f, x0, y1, z0, 1f, 0f, x1, y1, z0, 0f, 0f)
    }

    fun addSculptedLoft(
        xA: Float, yBotA: Float, yTopA: Float, halfWBotA: Float, halfWTopA: Float,
        xB: Float, yBotB: Float, yTopB: Float, halfWBotB: Float, halfWTopB: Float,
        capStart: Boolean = false,
        capEnd: Boolean = false
    ) {
        val ax = xA; val bx = xB
        addQuad(ax, yTopA, halfWTopA, 0f, 1f, bx, yTopB, halfWTopB, 1f, 1f, bx, yTopB, -halfWTopB, 1f, 0f, ax, yTopA, -halfWTopA, 0f, 0f)
        addQuad(ax, yBotA, -halfWBotA, 0f, 0f, bx, yBotB, -halfWBotB, 1f, 0f, bx, yBotB, halfWBotB, 1f, 1f, ax, yBotA, halfWBotA, 0f, 1f)
        addQuad(ax, yBotA, halfWBotA, 0f, 1f, bx, yBotB, halfWBotB, 1f, 1f, bx, yTopB, halfWTopB, 1f, 0f, ax, yTopA, halfWTopA, 0f, 0f)
        addQuad(bx, yBotB, -halfWBotB, 0f, 1f, ax, yBotA, -halfWBotA, 1f, 1f, ax, yTopA, -halfWTopA, 1f, 0f, bx, yTopB, -halfWTopB, 0f, 0f)
        if (capStart) {
            addQuad(ax, yBotA, -halfWBotA, 0f, 1f, ax, yBotA, halfWBotA, 1f, 1f, ax, yTopA, halfWTopA, 1f, 0f, ax, yTopA, -halfWTopA, 0f, 0f)
        }
        if (capEnd) {
            addQuad(bx, yBotB, halfWBotB, 0f, 1f, bx, yBotB, -halfWBotB, 1f, 1f, bx, yTopB, -halfWTopB, 1f, 0f, bx, yTopB, halfWTopB, 0f, 0f)
        }
    }

    fun addCylinderZ(
        cx: Float, cy: Float, cz: Float,
        radius: Float, widthZ: Float,
        segments: Int = 16
    ) {
        val z0 = cz - widthZ * 0.5f
        val z1 = cz + widthZ * 0.5f
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val x0 = cx + c0 * radius; val y0 = cy + s0 * radius
            val x1 = cx + c1 * radius; val y1 = cy + s1 * radius

            addVertex(x0, y0, z0, c0, s0, 0f, 0f, 0f)
            addVertex(x1, y1, z1, c1, s1, 0f, 1f, 1f)
            addVertex(x0, y0, z1, c0, s0, 0f, 1f, 0f)

            addVertex(x0, y0, z0, c0, s0, 0f, 0f, 0f)
            addVertex(x1, y1, z0, c1, s1, 0f, 0f, 1f)
            addVertex(x1, y1, z1, c1, s1, 0f, 1f, 1f)

            addVertex(cx, cy, z1, 0f, 0f, 1f, 0.5f, 0.5f)
            addVertex(x0, y0, z1, 0f, 0f, 1f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            addVertex(x1, y1, z1, 0f, 0f, 1f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)

            addVertex(cx, cy, z0, 0f, 0f, -1f, 0.5f, 0.5f)
            addVertex(x1, y1, z0, 0f, 0f, -1f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
            addVertex(x0, y0, z0, 0f, 0f, -1f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
        }
    }

    fun addCylinderY(
        cx: Float, yBot: Float, yTop: Float, cz: Float,
        rBot: Float, rTop: Float,
        segments: Int = 10
    ) {
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            addQuad(
                cx + c1 * rBot, yBot, cz + s1 * rBot, 1f, 1f,
                cx + c0 * rBot, yBot, cz + s0 * rBot, 0f, 1f,
                cx + c0 * rTop, yTop, cz + s0 * rTop, 0f, 0f,
                cx + c1 * rTop, yTop, cz + s1 * rTop, 1f, 0f
            )
        }
    }

    fun addHorizontalUnitQuad() {
        addQuad(
            -0.5f, 0f, 0.5f, 0f, 1f,
            0.5f, 0f, 0.5f, 1f, 1f,
            0.5f, 0f, -0.5f, 1f, 0f,
            -0.5f, 0f, -0.5f, 0f, 0f
        )
    }

    fun build(): GlMesh = GlMesh(data.copyOf(size))
}
