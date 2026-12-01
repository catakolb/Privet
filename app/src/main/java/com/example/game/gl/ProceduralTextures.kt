package com.example.game.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLUtils
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates photorealistic high-resolution (1024x1024 for roads & glass towers, 512x512 for facades,
 * 256x256 for organic wispy smoke clouds) procedural PBR textures at GL initialization:
 * - Multi-lane weathered asphalt with multi-scale mineral aggregate, sealed tar cracks, tire ruts,
 *   thermoplastic markings, reflective cat's-eye studs & storm drains
 * - Architectural glass curtain-wall towers with depth-layered offices, ceilings, blinds & reflections
 * - Staggered masonry brick & ribbed industrial facades
 * - Organic multi-lobe turbulent volumetric smoke/vapor cloud sprite (`smokeCloud`)
 */
class ProceduralTextures {
    val roadStraight: Int
    val intersection: Int
    val sidewalk: Int
    val facadeGlass: Int
    val facadeBrick: Int
    val facadeIndustrial: Int
    val grass: Int
    val water: Int
    val softGlow: Int
    val smokeCloud: Int

    init {
        roadStraight = uploadBitmap(createRoadStraightBitmap(), repeat = true)
        intersection = uploadBitmap(createIntersectionBitmap(), repeat = false)
        sidewalk = uploadBitmap(createSidewalkBitmap(), repeat = true)
        facadeGlass = uploadBitmap(createGlassTowerFacadeBitmap(), repeat = true)
        facadeBrick = uploadBitmap(createBrickFacadeBitmap(), repeat = true)
        facadeIndustrial = uploadBitmap(createIndustrialFacadeBitmap(), repeat = true)
        grass = uploadBitmap(createGrassBitmap(), repeat = true)
        water = uploadBitmap(createWaterBitmap(), repeat = true)
        softGlow = uploadBitmap(createSoftGlowBitmap(), repeat = false)
        smokeCloud = uploadBitmap(createWispySmokeCloudBitmap(), repeat = false)
    }

    private fun uploadBitmap(bmp: Bitmap, repeat: Boolean): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        val wrap = if (repeat) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        // Enable maximum GPU hardware Anisotropic Filtering (GL_EXT_texture_filter_anisotropic) for razor-sharp 4K road/building textures at grazing angles!
        val maxAniso = FloatArray(1)
        GLES20.glGetFloatv(0x84FF, maxAniso, 0) // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
        if (maxAniso[0] > 1.0f) {
            GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, 0x84FE, maxAniso[0].coerceAtMost(16.0f)) // GL_TEXTURE_MAX_ANISOTROPY_EXT
        }

        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        bmp.recycle()
        return id
    }

    private fun createRoadStraightBitmap(): Bitmap {
        val sz = 2048
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(33, 37, 44))

        val rng = Random(11)
        val grain = Paint()

        // Coarse asphalt tonal patches for organic weathered road variation
        for (i in 0 until 420) {
            val v = 24 + rng.nextInt(24)
            grain.color = Color.argb(40, v, v + 2, v + 5)
            val rx = rng.nextFloat() * sz
            val ry = rng.nextFloat() * sz
            val rw = 44f + rng.nextFloat() * 140f
            val rh = 64f + rng.nextFloat() * 210f
            c.drawRect(rx, ry, rx + rw, ry + rh, grain)
        }

        // Ultra-dense 2K mineral bitumen aggregate speckles & micro-stones
        for (i in 0 until 65000) {
            val v = 20 + rng.nextInt(46)
            grain.color = Color.rgb(v, v + 2, v + 5)
            val x = rng.nextInt(sz).toFloat()
            val y = rng.nextInt(sz).toFloat()
            val s = if (i % 7 == 0) 4.0f else 2.2f
            c.drawRect(x, y, x + s, y + s, grain)
        }

        // Sealed dark bitumen tar cracks meandering along asphalt
        val crackPaint = Paint().apply {
            color = Color.argb(125, 11, 13, 17)
            strokeWidth = 4.2f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
        for (i in 0 until 26) {
            val path = Path()
            var cx = 80f + rng.nextFloat() * (sz - 160f)
            var cy = rng.nextFloat() * sz
            path.moveTo(cx, cy)
            for (seg in 0 until 6) {
                cx += (rng.nextFloat() - 0.5f) * 62f
                cy += 34f + rng.nextFloat() * 82f
                path.lineTo(cx, cy)
            }
            c.drawPath(path, crackPaint)
        }

        // 6-lane subtle darkened rubber tire wear tracks + center oil strip
        val trackPaint = Paint().apply { color = Color.argb(46, 10, 12, 16) }
        val oilPaint = Paint().apply { color = Color.argb(28, 18, 22, 28) }
        for (laneCenter in floatArrayOf(0.11f, 0.25f, 0.40f, 0.60f, 0.75f, 0.89f)) {
            val lx = laneCenter * sz
            c.drawRect(lx - 64f, 0f, lx - 20f, sz.toFloat(), trackPaint)
            c.drawRect(lx + 20f, 0f, lx + 64f, sz.toFloat(), trackPaint)
            c.drawRect(lx - 16f, 0f, lx + 16f, sz.toFloat(), oilPaint)
        }

        // Concrete storm gutter & curb drainage shoulder
        val gutterPaint = Paint().apply { color = Color.rgb(66, 72, 82) }
        val gutterSeam = Paint().apply { color = Color.rgb(42, 46, 54); strokeWidth = 3.5f }
        c.drawRect(0f, 0f, 48f, sz.toFloat(), gutterPaint)
        c.drawRect(sz - 48f, 0f, sz.toFloat(), sz.toFloat(), gutterPaint)
        for (y in 0 until sz step 256) {
            c.drawLine(0f, y.toFloat(), 48f, y.toFloat(), gutterSeam)
            c.drawLine(sz - 48f, y.toFloat(), sz.toFloat(), y.toFloat(), gutterSeam)
        }
        val drainPaint = Paint().apply { color = Color.rgb(18, 22, 28) }
        val grateBar = Paint().apply { color = Color.rgb(72, 78, 86); strokeWidth = 3.5f }
        for (y in 128 until sz step 512) {
            for (gx in floatArrayOf(8f, sz - 40f)) {
                c.drawRect(gx, y.toFloat(), gx + 32f, (y + 84).toFloat(), drainPaint)
                for (gy in (y + 12)..(y + 76) step 14) {
                    c.drawLine(gx, gy.toFloat(), gx + 32f, gy.toFloat(), grateBar)
                }
            }
        }

        // Solid reflective thermoplastic shoulder edge lines
        val edgePaint = Paint().apply { color = Color.rgb(228, 234, 244) }
        c.drawRect(56f, 0f, 76f, sz.toFloat(), edgePaint)
        c.drawRect(sz - 76f, 0f, sz - 56f, sz.toFloat(), edgePaint)

        // Double amber/gold highway centerline + glowing reflective cat's-eye road studs
        val yellow = Paint().apply { color = Color.rgb(248, 198, 28) }
        c.drawRect(sz * 0.5f - 36f, 0f, sz * 0.5f - 12f, sz.toFloat(), yellow)
        c.drawRect(sz * 0.5f + 12f, 0f, sz * 0.5f + 36f, sz.toFloat(), yellow)
        val studPaint = Paint().apply { color = Color.rgb(255, 240, 156) }
        for (y in 64 until sz step 256) {
            c.drawRect(sz * 0.5f - 8f, y.toFloat(), sz * 0.5f + 8f, (y + 24).toFloat(), studPaint)
        }

        // Crisp 6-lane dashed white lane dividers + cyan reflective road studs
        val whiteDash = Paint().apply { color = Color.rgb(234, 240, 248) }
        val cyanStud = Paint().apply { color = Color.rgb(130, 238, 255) }
        for (divFrac in floatArrayOf(0.18f, 0.33f, 0.67f, 0.82f)) {
            val dx = sz * divFrac
            for (y in 48 until sz step 384) {
                c.drawRect(dx - 9f, y.toFloat(), dx + 9f, (y + 176).toFloat(), whiteDash)
                c.drawRect(dx - 7f, (y + 264).toFloat(), dx + 7f, (y + 284).toFloat(), cyanStud)
            }
        }

        // Painted directional highway lane arrows
        val arrowPaint = Paint().apply {
            color = Color.argb(185, 224, 232, 242)
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        drawRoadArrow(c, sz * 0.25f, 1040f, up = true, arrowPaint)
        drawRoadArrow(c, sz * 0.75f, 1040f, up = false, arrowPaint)

        // Subtle weathering speckles across painted lines so markings look authentically driven-on
        for (i in 0 until 5200) {
            grain.color = Color.argb(76, 33, 37, 44)
            val x = rng.nextInt(sz).toFloat()
            val y = rng.nextInt(sz).toFloat()
            c.drawRect(x, y, x + 3.5f, y + 3.5f, grain)
        }

        return bmp
    }

    private fun drawRoadArrow(c: Canvas, cx: Float, cy: Float, up: Boolean, paint: Paint) {
        val dir = if (up) -1f else 1f
        val path = Path().apply {
            moveTo(cx, cy + dir * 124f)
            lineTo(cx - 48f, cy + dir * 38f)
            lineTo(cx - 20f, cy + dir * 38f)
            lineTo(cx - 20f, cy - dir * 96f)
            lineTo(cx + 20f, cy - dir * 96f)
            lineTo(cx + 20f, cy + dir * 38f)
            lineTo(cx + 48f, cy + dir * 38f)
            close()
        }
        c.drawPath(path, paint)
    }

    private fun createIntersectionBitmap(): Bitmap {
        val sz = 1024
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(33, 37, 45))

        val rng = Random(22)
        val grain = Paint()
        for (i in 0 until 26000) {
            val v = 23 + rng.nextInt(36)
            grain.color = Color.rgb(v, v + 2, v + 5)
            val x = rng.nextInt(sz).toFloat()
            val y = rng.nextInt(sz).toFloat()
            c.drawRect(x, y, x + 2.4f, y + 2.4f, grain)
        }

        // Subtle curved turning wear arcs in center of intersection + cast-iron manhole cover
        val centerWear = Paint().apply {
            color = Color.argb(30, 12, 15, 20)
            style = Paint.Style.STROKE
            strokeWidth = 64f
        }
        c.drawCircle(sz * 0.5f, sz * 0.5f, sz * 0.24f, centerWear)
        val manhole = Paint().apply { color = Color.rgb(54, 58, 66); isAntiAlias = true }
        val manholeRim = Paint().apply { color = Color.rgb(24, 27, 32); style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }
        c.drawCircle(sz * 0.42f, sz * 0.58f, 22f, manhole)
        c.drawCircle(sz * 0.42f, sz * 0.58f, 22f, manholeRim)

        // Crisp zebra crosswalks along all 4 sides
        val zebra = Paint().apply { color = Color.rgb(228, 234, 242) }
        val stopBar = Paint().apply { color = Color.rgb(244, 248, 252) }
        for (i in 0 until 10) {
            val p = 92f + i * 88f
            c.drawRect(p, 24f, p + 44f, 112f, zebra)
            c.drawRect(p, sz - 112f, p + 44f, sz - 24f, zebra)
            c.drawRect(24f, p, 112f, p + 44f, zebra)
            c.drawRect(sz - 112f, p, sz - 24f, p + 44f, zebra)
        }
        // Thick white stop bars on all 4 approaches
        c.drawRect(80f, 132f, sz * 0.48f, 148f, stopBar)
        c.drawRect(sz * 0.52f, sz - 148f, sz - 80f, sz - 132f, stopBar)
        c.drawRect(132f, sz * 0.52f, 148f, sz - 80f, stopBar)
        c.drawRect(sz - 148f, 80f, sz - 132f, sz * 0.48f, stopBar)
        return bmp
    }

    private fun createSidewalkBitmap(): Bitmap {
        val sz = 512
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(98, 106, 118))

        val rng = Random(33)
        val grit = Paint()
        for (i in 0 until 9500) {
            val v = 80 + rng.nextInt(38)
            grit.color = Color.rgb(v, v + 3, v + 6)
            val x = rng.nextInt(sz).toFloat()
            val y = rng.nextInt(sz).toFloat()
            c.drawRect(x, y, x + 2.2f, y + 2.2f, grit)
        }
        val tilePaint = Paint()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val shade = 88 + ((row * 17 + col * 31) % 24)
                tilePaint.color = Color.argb(66, shade, shade + 4, shade + 8)
                c.drawRect(col * 64f + 3f, row * 64f + 3f, (col + 1) * 64f - 3f, (row + 1) * 64f - 3f, tilePaint)
            }
        }
        val seam = Paint().apply { color = Color.rgb(58, 64, 74); strokeWidth = 3f }
        for (p in 0 until sz step 64) {
            c.drawLine(p.toFloat(), 0f, p.toFloat(), sz.toFloat(), seam)
            c.drawLine(0f, p.toFloat(), sz.toFloat(), p.toFloat(), seam)
        }
        return bmp
    }

    private fun createGlassTowerFacadeBitmap(): Bitmap {
        val sz = 2048
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(16, 24, 36))

        val rng = Random(44)
        val cols = 12
        val rows = 12
        val cw = sz / cols.toFloat()
        val rh = sz / rows.toFloat()

        val spandrelDark = Paint().apply { color = Color.rgb(28, 38, 54) }
        val spandrelHi = Paint().apply { color = Color.rgb(66, 86, 114) }
        val mullion = Paint().apply { color = Color.rgb(22, 30, 44) }
        val mullionEdge = Paint().apply { color = Color.rgb(88, 108, 136) }

        for (r in 0 until rows) {
            val y = r * rh
            // Mechanical louver band every 6th floor for authentic skyscraper realism
            val isMechFloor = (r == 5)
            c.drawRect(0f, y, sz.toFloat(), y + rh * 0.24f, spandrelDark)
            c.drawRect(0f, y + rh * 0.20f, sz.toFloat(), y + rh * 0.25f, spandrelHi)

            val floorActive = !isMechFloor && rng.nextFloat() < 0.74f
            for (col in 0 until cols) {
                val x = col * cw
                val wx0 = x + 10f
                val wy0 = y + rh * 0.26f
                val wx1 = x + cw - 10f
                val wy1 = y + rh - 8f

                if (isMechFloor) {
                    val louverBg = Paint().apply { color = Color.rgb(24, 32, 44) }
                    val louverSlit = Paint().apply { color = Color.rgb(44, 56, 72) }
                    c.drawRect(wx0, wy0, wx1, wy1, louverBg)
                    var ly = wy0 + 8f
                    while (ly < wy1 - 6f) {
                        c.drawRect(wx0 + 4f, ly, wx1 - 4f, ly + 6f, louverSlit)
                        ly += 16f
                    }
                } else {
                    val roll = rng.nextFloat()
                    val isLit = floorActive && roll < 0.56f
                    if (isLit) {
                        val topCol = when {
                            roll < 0.22f -> Color.rgb(255, 232, 168)
                            roll < 0.40f -> Color.rgb(164, 232, 255)
                            roll < 0.48f -> Color.rgb(255, 198, 122)
                            else -> Color.rgb(232, 246, 255)
                        }
                        val botCol = when {
                            roll < 0.22f -> Color.rgb(208, 152, 86)
                            roll < 0.40f -> Color.rgb(74, 148, 196)
                            roll < 0.48f -> Color.rgb(186, 114, 58)
                            else -> Color.rgb(154, 184, 212)
                        }
                        val wp = Paint().apply {
                            shader = LinearGradient(wx0, wy0, wx0, wy1, topCol, botCol, Shader.TileMode.CLAMP)
                        }
                        c.drawRect(wx0, wy0, wx1, wy1, wp)

                        // Interior ceiling light arrays, vertical structural office partitions, glowing monitor screens, desks & venetian blinds
                        val ceilingGlow = Paint().apply { color = Color.argb(185, 255, 255, 255) }
                        c.drawRect(wx0 + 10f, wy0 + 6f, wx0 + (wx1 - wx0) * 0.44f, wy0 + 14f, ceilingGlow)
                        c.drawRect(wx0 + (wx1 - wx0) * 0.56f, wy0 + 6f, wx1 - 10f, wy0 + 14f, ceilingGlow)

                        // Interior partition wall & bookshelf/cabinet silhouette
                        val partitionPaint = Paint().apply { color = Color.argb(115, 24, 32, 46) }
                        val partX = wx0 + (wx1 - wx0) * (0.35f + (col % 3) * 0.14f)
                        c.drawRect(partX, wy0 + 16f, partX + 7f, wy1, partitionPaint)

                        // Office desks & glowing workstation monitor screens at window level
                        val deskPaint = Paint().apply { color = Color.argb(150, 18, 24, 36) }
                        c.drawRect(wx0 + 12f, wy1 - 28f, wx1 - 14f, wy1, deskPaint)
                        val monGlow = Paint().apply {
                            color = if ((col + r) % 2 == 0) Color.argb(210, 140, 238, 255) else Color.argb(200, 255, 240, 185)
                        }
                        c.drawRect(wx0 + 22f, wy1 - 44f, wx0 + 48f, wy1 - 28f, monGlow)
                        if (rng.nextBoolean()) {
                            c.drawRect(wx1 - 54f, wy1 - 44f, wx1 - 26f, wy1 - 28f, monGlow)
                        }

                        // Semi-lowered horizontal venetian blinds with micro-slat lines
                        val blindPaint = Paint().apply { color = Color.argb(82, 18, 26, 40) }
                        val blindSlat = Paint().apply { color = Color.argb(95, 255, 246, 220); strokeWidth = 1.8f }
                        val blindH = (wy1 - wy0) * (0.14f + rng.nextFloat() * 0.30f)
                        c.drawRect(wx0, wy0, wx1, wy0 + blindH, blindPaint)
                        var sy = wy0 + 5f
                        while (sy < wy0 + blindH - 2f) {
                            c.drawLine(wx0 + 2f, sy, wx1 - 2f, sy, blindSlat)
                            sy += 6f
                        }
                    } else {
                        // Deep reflective curtain-wall architectural glass with sky/cloud gradient & double diagonal reflections
                        val darkGlass = Paint().apply {
                            shader = LinearGradient(
                                wx0, wy0, wx1, wy1,
                                Color.rgb(46, 76, 114), Color.rgb(18, 32, 52),
                                Shader.TileMode.CLAMP
                            )
                        }
                        c.drawRect(wx0, wy0, wx1, wy1, darkGlass)
                        // Subtle unlit interior desk & ceiling silhouette visible behind dark tinted glass
                        val unlitInterior = Paint().apply { color = Color.argb(75, 10, 16, 26) }
                        c.drawRect(wx0 + 16f, wy1 - 24f, wx1 - 16f, wy1, unlitInterior)

                        val refl = Paint().apply { color = Color.argb(78, 175, 230, 255); strokeWidth = 6.5f; isAntiAlias = true }
                        val reflThin = Paint().apply { color = Color.argb(48, 210, 244, 255); strokeWidth = 2.8f; isAntiAlias = true }
                        c.drawLine(wx0 + 8f, wy1 - 8f, wx1 - 12f, wy0 + 8f, refl)
                        c.drawLine(wx0 + 22f, wy1 - 6f, wx1 - 4f, wy0 + 22f, reflThin)
                    }
                }

                // Brushed aluminum structural mullion with 3D shadow groove + crisp specular highlight edge
                c.drawRect(x, y, x + 12f, y + rh, mullion)
                c.drawRect(x + 8f, y, x + 12f, y + rh, mullionEdge)
                // Horizontal transoms subdividing tall glass panes
                val midY = (wy0 + wy1) * 0.56f
                c.drawRect(wx0, midY - 2.5f, wx1, midY + 2.5f, mullion)
                c.drawRect(wx0, midY - 2.5f, wx1, midY - 0.8f, mullionEdge)
            }
        }
        return bmp
    }

    private fun createBrickFacadeBitmap(): Bitmap {
        val sz = 1024
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(90, 68, 58))

        val rng = Random(55)
        val brick = Paint()
        for (y in 0 until sz step 16) {
            val offset = if ((y / 16) % 2 == 0) 0 else 16
            for (x in -16 until sz step 32) {
                val r = 74 + rng.nextInt(42)
                val g = 54 + rng.nextInt(30)
                val b = 44 + rng.nextInt(24)
                brick.color = Color.rgb(r, g, b)
                c.drawRect((x + offset + 2).toFloat(), (y + 2).toFloat(), (x + offset + 30).toFloat(), (y + 14).toFloat(), brick)
            }
        }

        val cols = 6
        val rows = 6
        val cw = sz / cols.toFloat()
        val rh = sz / rows.toFloat()
        val cornice = Paint().apply { color = Color.rgb(126, 112, 100) }
        val shadow = Paint().apply { color = Color.argb(110, 22, 16, 14) }
        val frame = Paint().apply { color = Color.rgb(38, 34, 32) }
        val sill = Paint().apply { color = Color.rgb(148, 134, 122) }

        for (r in 0 until rows) {
            val y = r * rh
            c.drawRect(0f, y, sz.toFloat(), y + 16f, cornice)
            c.drawRect(0f, y + 16f, sz.toFloat(), y + 28f, shadow)
            for (col in 0 until cols) {
                val x = col * cw
                // Limestone arch header keystone & sculpted stone lintel above each recessed window
                c.drawRect(x + 18f, y + 26f, x + cw - 18f, y + 38f, sill)
                c.drawRect(x + cw * 0.5f - 10f, y + 22f, x + cw * 0.5f + 10f, y + 38f, cornice)
                c.drawRect(x + 24f, y + 36f, x + cw - 24f, y + rh - 20f, frame)
                c.drawRect(x + 16f, y + rh - 24f, x + cw - 16f, y + rh - 10f, sill)
                val lit = rng.nextFloat() < 0.52f
                val wp = Paint().apply {
                    if (lit) {
                        val cTop = if (rng.nextFloat() < 0.72f) Color.rgb(255, 226, 152) else Color.rgb(255, 196, 118)
                        val cBot = Color.rgb(196, 128, 64)
                        shader = LinearGradient(x, y + 46f, x, y + rh - 30f, cTop, cBot, Shader.TileMode.CLAMP)
                    } else {
                        color = Color.rgb(26, 38, 54)
                    }
                }
                c.drawRect(x + 34f, y + 46f, x + cw - 34f, y + rh - 30f, wp)
                if (lit) {
                    // Warm residential interior lamp glow & curtain drape silhouettes
                    val curtain = Paint().apply { color = Color.argb(85, 48, 30, 22) }
                    c.drawRect(x + 34f, y + 46f, x + 48f, y + rh - 30f, curtain)
                    c.drawRect(x + cw - 48f, y + 46f, x + cw - 34f, y + rh - 30f, curtain)
                }
                // Window muntin bars + wrought-iron Juliet balcony railing
                c.drawRect(x + cw * 0.5f - 3f, y + 46f, x + cw * 0.5f + 3f, y + rh - 30f, frame)
                c.drawRect(x + 34f, y + rh * 0.52f, x + cw - 34f, y + rh * 0.52f + 6f, frame)
                val railPaint = Paint().apply { color = Color.rgb(24, 26, 30); strokeWidth = 2.6f }
                c.drawLine(x + 22f, y + rh - 42f, x + cw - 22f, y + rh - 42f, railPaint)
                var rx = x + 28f
                while (rx < x + cw - 24f) {
                    c.drawLine(rx, y + rh - 42f, rx, y + rh - 24f, railPaint)
                    rx += 12f
                }
            }
        }
        return bmp
    }

    private fun createIndustrialFacadeBitmap(): Bitmap {
        val sz = 1024
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(54, 62, 74))

        val ribDark = Paint().apply { color = Color.rgb(36, 42, 52) }
        val ribLight = Paint().apply { color = Color.rgb(80, 90, 106) }
        for (x in 0 until sz step 24) {
            c.drawRect(x.toFloat(), 0f, (x + 8).toFloat(), sz.toFloat(), ribDark)
            c.drawRect((x + 9).toFloat(), 0f, (x + 15).toFloat(), sz.toFloat(), ribLight)
        }

        val beam = Paint().apply { color = Color.rgb(72, 78, 88) }
        val rivet = Paint().apply { color = Color.rgb(112, 122, 136) }
        for (by in intArrayOf(0, sz / 2 - 16, sz - 32)) {
            c.drawRect(0f, by.toFloat(), sz.toFloat(), (by + 30).toFloat(), beam)
            for (rx in 16 until sz step 36) {
                c.drawCircle(rx.toFloat(), by + 15f, 3.5f, rivet)
            }
        }

        val winLit = Paint().apply { color = Color.rgb(255, 212, 134) }
        val winOff = Paint().apply { color = Color.rgb(24, 34, 48) }
        val frame = Paint().apply { color = Color.rgb(28, 32, 38) }
        for (col in 0 until 4) {
            val x = col * 256f
            c.drawRect(x + 28f, 84f, x + 228f, 232f, frame)
            c.drawRect(x + 38f, 94f, x + 218f, 222f, if (col % 2 == 0) winLit else winOff)
            // Industrial wire-mesh window mullions
            for (gx in (x.toInt() + 82)..(x.toInt() + 180) step 46) {
                c.drawRect(gx.toFloat(), 94f, gx + 5f, 222f, frame)
            }
            c.drawRect(x + 28f, 580f, x + 228f, 728f, frame)
            c.drawRect(x + 38f, 590f, x + 218f, 718f, if (col % 2 == 1) winLit else winOff)
            for (gx in (x.toInt() + 82)..(x.toInt() + 180) step 46) {
                c.drawRect(gx.toFloat(), 590f, gx + 5f, 718f, frame)
            }
        }
        // High-visibility hazard chevron stripe along loading dock base
        val stripeYellow = Paint().apply { color = Color.rgb(238, 156, 28) }
        val stripeBlack = Paint().apply { color = Color.rgb(24, 28, 34); strokeWidth = 14f }
        c.drawRect(0f, sz - 64f, sz.toFloat(), sz - 34f, stripeYellow)
        for (sx in -64 until sz step 48) {
            c.drawLine(sx.toFloat(), sz - 34f, (sx + 32).toFloat(), sz - 64f, stripeBlack)
        }
        return bmp
    }

    private fun createGrassBitmap(): Bitmap {
        val sz = 256
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(28, 88, 48))
        val rng = Random(66)
        val p = Paint()
        for (i in 0 until 6200) {
            p.color = Color.rgb(20 + rng.nextInt(30), 74 + rng.nextInt(54), 32 + rng.nextInt(26))
            val x = rng.nextInt(sz).toFloat()
            val y = rng.nextInt(sz).toFloat()
            c.drawRect(x, y, x + 3f, y + 3f, p)
        }
        return bmp
    }

    private fun createWaterBitmap(): Bitmap {
        val sz = 256
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            shader = LinearGradient(
                0f, 0f, sz.toFloat(), sz.toFloat(),
                Color.rgb(10, 66, 112), Color.rgb(18, 128, 184), Shader.TileMode.MIRROR
            )
        }
        c.drawRect(0f, 0f, sz.toFloat(), sz.toFloat(), p)
        val ripple = Paint().apply { color = Color.argb(74, 165, 228, 255); strokeWidth = 2.5f }
        for (y in 12 until sz step 28) {
            c.drawLine(16f, y.toFloat(), 110f, (y + 4).toFloat(), ripple)
            c.drawLine(140f, (y + 12).toFloat(), 238f, (y + 9).toFloat(), ripple)
        }
        return bmp
    }

    private fun createSoftGlowBitmap(): Bitmap {
        val sz = 128
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            shader = RadialGradient(
                sz * 0.5f, sz * 0.5f, sz * 0.5f,
                intArrayOf(
                    Color.argb(255, 255, 255, 255),
                    Color.argb(180, 255, 255, 255),
                    Color.argb(65, 255, 255, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.34f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(sz * 0.5f, sz * 0.5f, sz * 0.5f, p)
        return bmp
    }

    /**
     * Multi-lobe turbulent organic billowing cloud sprite for realistic tire smoke,
     * rain tire spray, SpaceX cryo contrails, and Hyperion plasma trails!
     */
    private fun createWispySmokeCloudBitmap(): Bitmap {
        val sz = 256
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = sz * 0.5f
        val cy = sz * 0.5f
        val rng = Random(909)

        // Core soft cloud body
        val corePaint = Paint().apply {
            shader = RadialGradient(
                cx, cy, sz * 0.36f,
                intArrayOf(
                    Color.argb(150, 255, 255, 255),
                    Color.argb(95, 245, 250, 255),
                    Color.argb(0, 235, 245, 255)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(cx, cy, sz * 0.36f, corePaint)

        // 16 overlapping offset turbulent cloud lobes forming realistic billowing smoke edges
        for (i in 0 until 16) {
            val ang = (i * 2.0 * Math.PI / 16.0).toFloat() + rng.nextFloat() * 0.35f
            val dist = sz * (0.10f + rng.nextFloat() * 0.20f)
            val lx = cx + cos(ang) * dist
            val ly = cy + sin(ang) * dist
            val lr = sz * (0.14f + rng.nextFloat() * 0.14f)
            val peakAlpha = 52 + rng.nextInt(58)
            val shade = 232 + rng.nextInt(24)
            val lp = Paint().apply {
                shader = RadialGradient(
                    lx, ly, lr,
                    intArrayOf(
                        Color.argb(peakAlpha, shade, shade, 255),
                        Color.argb(peakAlpha / 2, shade, shade, 255),
                        Color.argb(0, shade, shade, 255)
                    ),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            c.drawCircle(lx, ly, lr, lp)
        }
        return bmp
    }
}
