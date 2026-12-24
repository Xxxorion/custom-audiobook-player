package com.example.audiobook

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Reusable geometry buffers for zero-allocation 60/120Hz page curl rendering.
 */
internal class CurlMeshBuffers(
    val meshW: Int = 44,
    val meshH: Int = 32
) {
    val vertCount: Int = (meshW + 1) * (meshH + 1)
    val frontVerts: FloatArray = FloatArray(vertCount * 2)
    val backVerts: FloatArray = FloatArray(vertCount * 2)

    val frontClipPath: AndroidPath = AndroidPath()
    val backFlapPath: AndroidPath = AndroidPath()
    val shadowPath: AndroidPath = AndroidPath()

    val bitmapPaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    val bleedPaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    val paperFillPaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }
    val edgeStrokePaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = 1.35f
    }
    val shadePaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }
    val flapShadowPaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }
    val shadowMatrix: AndroidMatrix = AndroidMatrix()

    // Reusable scratch lists for Sutherland-Hodgman polygon clipping
    val polyInput: ArrayList<Pair<Float, Float>> = ArrayList(8)
    val polyOutput: ArrayList<Pair<Float, Float>> = ArrayList(8)
}

/**
 * Solved cylindrical page-curl parameters in leaf-local coordinates [0..leafWidth, 0..height].
 * Exposed as an internal pure data class so the spine-binding invariant and vertical bend
 * responsiveness are directly unit-testable on JVM.
 */
internal data class SolvedCurlGeometry(
    val isFlatFront: Boolean,
    val isFlatBack: Boolean,
    val progress: Float,
    val radius: Float,
    val angleRad: Float,
    val angleDeg: Float,
    val nx: Float,
    val ny: Float,
    val tx: Float,
    val ty: Float,
    val p0x: Float,
    val p0y: Float
) {
    fun signedDist(x: Float, y: Float): Float = (x - p0x) * nx + (y - p0y) * ny
}

/**
 * Pure closed-form solver for Apple Books-style cylindrical page curl physics.
 *
 * Guarantees:
 * 1. **Zero spine ripping (dual-spread)**: For every possible finger position (tipX, tipY),
 *    every point along the center spine x = 0, y in [0, height] satisfies signedDist(0, y) <= 0,
 *    keeping the center fold permanently connected from top to bottom.
 * 2. **Live vertical finger bending**: Moving the finger up and down along the right edge
 *    smoothly rotates the curl axis from bottom-corner lift (ny > 0) through vertical (ny = 0)
 *    to top-corner lift (ny < 0) without freezing or fighting the initial grab Y.
 */
internal fun solvePageCurlGeometry(
    leafOffsetX: Float,
    leafWidth: Float,
    height: Float,
    tipX: Float,
    tipY: Float,
    anchorY: Float,
    isDualSpread: Boolean
): SolvedCurlGeometry {
    if (leafWidth <= 1f || height <= 1f) {
        return SolvedCurlGeometry(
            isFlatFront = true, isFlatBack = false, progress = 0f, radius = 0f,
            angleRad = 0f, angleDeg = 0f, nx = 1f, ny = 0f, tx = 0f, ty = 1f, p0x = leafWidth, p0y = height * 0.5f
        )
    }

    val fx = tipX - leafOffsetX
    val ax = leafWidth
    val clampedTipY = tipY.coerceIn(height * 0.03f, height * 0.97f)
    val dxRaw = ax - fx

    if (dxRaw <= 0.75f) {
        return SolvedCurlGeometry(
            isFlatFront = true, isFlatBack = false, progress = 0f, radius = 0f,
            angleRad = 0f, angleDeg = 0f, nx = 1f, ny = 0f, tx = 0f, ty = 1f, p0x = leafWidth, p0y = clampedTipY
        )
    }

    val progress = (dxRaw / (2f * leafWidth)).coerceIn(0f, 1.15f)

    if (isDualSpread && progress >= 0.996f) {
        return SolvedCurlGeometry(
            isFlatFront = false, isFlatBack = true, progress = 1f, radius = 0f,
            angleRad = 0f, angleDeg = 0f, nx = 1f, ny = 0f, tx = 0f, ty = 1f, p0x = 0f, p0y = height * 0.5f
        )
    }

    // Smooth cubic ramps for cylinder radius at lift-off and settle-down
    val startLinear = (dxRaw / (leafWidth * 0.24f)).coerceIn(0f, 1f)
    val startRamp = 0.22f + 0.78f * (startLinear * startLinear * (3f - 2f * startLinear))

    val endRamp = if (isDualSpread) {
        val t = ((1f - progress.coerceIn(0f, 1f)) / 0.24f).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        smooth.coerceAtLeast(0.002f)
    } else {
        val tail = ((progress - 0.85f).coerceAtLeast(0f) / 0.30f).coerceIn(0f, 1f)
        (1f - 0.35f * tail).coerceIn(0.65f, 1f)
    }

    val radius = (leafWidth * 0.118f * startRamp * endRamp)
        .coerceAtLeast(if (isDualSpread) 0.5f else 9.5f)
    val piF = PI.toFloat()
    val piR = piF * radius

    // Live vertical contact point tracks finger Y so sliding up/down bends the page naturally
    val ay = clampedTipY

    // Normalized vertical finger position in [-1, +1]:
    //   +1 (bottom-right) -> positive angle (ny > 0, bottom-right corner lifts up-and-left)
    //    0 (middle-right) -> 0 angle (vertical peel)
    //   -1 (top-right)    -> negative angle (ny < 0, top-right corner lifts down-and-left)
    val vPos = ((clampedTipY - height * 0.5f) / (height * 0.5f)).coerceIn(-1f, 1f)
    // Gentle non-linear boost near center so small up/down finger slides feel immediately tactile
    val vSmooth = (vPos * (1.18f - 0.18f * abs(vPos))).coerceIn(-1f, 1f)

    // Subtle secondary diagonal pull if the user drags sharply vertically away from anchorY
    val dragPullNorm = ((anchorY.coerceIn(0f, height) - clampedTipY) / (height * 0.85f)).coerceIn(-0.35f, 0.35f)
    // Blend favors live finger Y strongly (so sliding up/down along the right edge always bends toward finger)
    val bendSignal = (vSmooth * 0.90f + dragPullNorm * 0.15f * (1f - abs(vPos) * 0.6f)).coerceIn(-1f, 1f)

    val maxBaseAngleRad = Math.toRadians(38.0).toFloat()
    val singlePageTaper = if (isDualSpread) {
        1f
    } else {
        if (progress <= 0.82f) 1f else (1f - ((progress - 0.82f) / 0.28f).coerceIn(0f, 1f))
    }
    var desiredAngleRad = bendSignal * maxBaseAngleRad * singlePageTaper

    // Closed-form Zero-Rip Spine Hinge Constraint for dual-spread open book:
    // Ensures neither spine corner (0, 0) nor (0, height) ever crosses onto the curling side (d > 0).
    // As the user drags across the spine onto the left page, the curl pivots smoothly around the taut
    // spine corner and straightens gently to 0 deg at the left edge with zero jump or tear.
    if (isDualSpread && abs(desiredAngleRad) > 1e-4f) {
        val hPivot = if (desiredAngleRad >= 0f) (height - ay) else ay
        val dA0 = solveCylinderTangentDistance(dxRaw.coerceAtLeast(0.5f), radius, piR)
        val rh = hypot(leafWidth.toDouble(), hPivot.toDouble()).toFloat().coerceAtLeast(1f)
        val phi = atan2(hPivot, leafWidth)
        val ratio = (dA0 / rh).coerceIn(-1f, 1f)
        val maxSpineAngle = if (dA0 >= leafWidth) {
            0f
        } else {
            (acos(ratio.toDouble()).toFloat() - phi).coerceAtLeast(0f)
        }
        desiredAngleRad = desiredAngleRad.coerceIn(-maxSpineAngle, maxSpineAngle)
    }

    val angleRad = desiredAngleRad
    val angleDeg = Math.toDegrees(angleRad.toDouble()).toFloat()
    val nx = cos(angleRad)
    val ny = sin(angleRad)
    val tx = -ny
    val ty = nx

    // Exact cylinder-pinning distance from contact point A = (ax, ay) to curl tangent line P0
    val distAF = ((ax - fx) * nx).coerceAtLeast(0.5f)
    val dA = solveCylinderTangentDistance(distAF, radius, piR)

    val rawP0x = ax - dA * nx
    val rawP0y = ay - dA * ny
    val cRaw = rawP0x * nx + rawP0y * ny

    // Hard mathematical invariant for dual-spread:
    // c >= max(0, height * ny) guarantees signedDist(0, y) = y * ny - c <= 0 for ALL y in [0, height].
    val (p0x, p0y) = if (isDualSpread) {
        val cMin = max(0f, height * ny)
        if (cRaw < cMin) {
            val shift = cMin - cRaw
            (rawP0x + shift * nx) to (rawP0y + shift * ny)
        } else {
            rawP0x to rawP0y
        }
    } else {
        rawP0x to rawP0y
    }

    return SolvedCurlGeometry(
        isFlatFront = false,
        isFlatBack = false,
        progress = progress,
        radius = radius,
        angleRad = angleRad,
        angleDeg = angleDeg,
        nx = nx,
        ny = ny,
        tx = tx,
        ty = ty,
        p0x = p0x,
        p0y = p0y
    )
}

private fun solveCylinderTangentDistance(distAF: Float, radius: Float, piR: Float): Float {
    val piF = PI.toFloat()
    return if (distAF >= piR || radius < 1.0f) {
        (distAF + piR) * 0.5f
    } else {
        val target = (distAF / radius).coerceIn(0.001f, piF)
        var alpha = cbrt(6.0 * target.toDouble()).toFloat().coerceIn(0.05f, piF)
        repeat(4) {
            val fVal = alpha - sin(alpha) - target
            val fPrime = (1f - cos(alpha)).coerceAtLeast(0.001f)
            alpha = (alpha - fVal / fPrime).coerceIn(0.01f, piF)
        }
        alpha * radius
    }
}

/**
 * Cached half-page leaf slices for realistic 2-page open-book curling on foldables & tablets.
 */
internal data class DualSpreadCurlBitmaps(
    val currLeft: Bitmap,
    val currRight: Bitmap,
    val nextLeftFlipped: Bitmap,
    val nextRight: Bitmap,
    val prevLeft: Bitmap,
    val prevRight: Bitmap,
    val currLeftFlipped: Bitmap
)

@Composable
internal fun rememberDualSpreadCurlBitmaps(
    useDualSpread: Boolean,
    currentBitmap: Bitmap,
    nextBitmap: Bitmap,
    prevBitmap: Bitmap
): DualSpreadCurlBitmaps? {
    return remember(useDualSpread, currentBitmap, nextBitmap, prevBitmap) {
        if (!useDualSpread) {
            null
        } else {
            val totalW = currentBitmap.width.coerceAtLeast(2)
            val halfW = (totalW / 2).coerceAtLeast(1)
            val rightW = (totalW - halfW).coerceAtLeast(1)
            val h = currentBitmap.height.coerceAtLeast(1)

            fun slice(src: Bitmap, startX: Int, sliceW: Int): Bitmap {
                val safeW = sliceW.coerceAtMost(src.width - startX).coerceAtLeast(1)
                val safeH = h.coerceAtMost(src.height).coerceAtLeast(1)
                return Bitmap.createBitmap(src, startX.coerceIn(0, (src.width - 1).coerceAtLeast(0)), 0, safeW, safeH)
            }

            fun sliceHorizontallyFlipped(src: Bitmap, startX: Int, sliceW: Int): Bitmap {
                val raw = slice(src, startX, sliceW)
                val flipped = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
                val c = AndroidCanvas(flipped)
                c.scale(-1f, 1f, raw.width * 0.5f, raw.height * 0.5f)
                c.drawBitmap(raw, 0f, 0f, null)
                return flipped
            }

            DualSpreadCurlBitmaps(
                currLeft = slice(currentBitmap, 0, halfW),
                currRight = slice(currentBitmap, halfW, rightW),
                nextLeftFlipped = sliceHorizontallyFlipped(nextBitmap, 0, halfW),
                nextRight = slice(nextBitmap, halfW, rightW),
                prevLeft = slice(prevBitmap, 0, halfW),
                prevRight = slice(prevBitmap, halfW, rightW),
                currLeftFlipped = sliceHorizontallyFlipped(currentBitmap, 0, halfW)
            )
        }
    }
}

/**
 * Draws an Apple Books-style interactive 2D/3D finger-tracking cylindrical page curl.
 */
internal fun drawAppleBooksPageCurl(
    nativeCanvas: AndroidCanvas,
    frontLeafBitmap: Bitmap,
    backLeafBitmap: Bitmap?,
    leafOffsetX: Float,
    leafWidth: Float,
    height: Float,
    tipX: Float,
    tipY: Float,
    anchorY: Float,
    bgColorArgb: Int,
    isDarkReader: Boolean,
    isDualSpread: Boolean,
    buffers: CurlMeshBuffers
) {
    if (leafWidth <= 1f || height <= 1f) return

    val geom = solvePageCurlGeometry(
        leafOffsetX = leafOffsetX,
        leafWidth = leafWidth,
        height = height,
        tipX = tipX,
        tipY = tipY,
        anchorY = anchorY,
        isDualSpread = isDualSpread
    )

    if (geom.isFlatFront) {
        nativeCanvas.drawBitmap(frontLeafBitmap, leafOffsetX, 0f, buffers.bitmapPaint)
        return
    }

    if (geom.isFlatBack && backLeafBitmap != null) {
        nativeCanvas.save()
        nativeCanvas.scale(-1f, 1f, leafWidth * 0.5f, height * 0.5f)
        nativeCanvas.drawBitmap(backLeafBitmap, 0f, 0f, buffers.bitmapPaint)
        nativeCanvas.restore()
        return
    }

    val radius = geom.radius
    val progress = geom.progress
    val angleDeg = geom.angleDeg
    val nx = geom.nx
    val ny = geom.ny
    val tx = geom.tx
    val ty = geom.ty
    val p0x = geom.p0x
    val p0y = geom.p0y

    val halfPi = (PI * 0.5).toFloat()
    val piF = PI.toFloat()
    val halfPiR = halfPi * radius
    val piR = piF * radius

    fun signedDist(x: Float, y: Float): Float = (x - p0x) * nx + (y - p0y) * ny

    fun mapFrontX(x: Float, y: Float): Float {
        val d = signedDist(x, y)
        if (d <= 0f) return x
        val t = (x - p0x) * tx + (y - p0y) * ty
        val dScreen = if (radius < 0.8f) 0f else radius * sin((d / radius).coerceAtMost(halfPi))
        return p0x + t * tx + dScreen * nx
    }

    fun mapFrontY(x: Float, y: Float): Float {
        val d = signedDist(x, y)
        if (d <= 0f) return y
        val t = (x - p0x) * tx + (y - p0y) * ty
        val dScreen = if (radius < 0.8f) 0f else radius * sin((d / radius).coerceAtMost(halfPi))
        return p0y + t * ty + dScreen * ny
    }

    fun mapBackX(x: Float, y: Float): Float {
        val d = signedDist(x, y).coerceAtLeast(halfPiR)
        val t = (x - p0x) * tx + (y - p0y) * ty
        val dScreen = if (d < piR && radius >= 0.8f) {
            radius * sin(d / radius)
        } else {
            piR - d
        }
        return p0x + t * tx + dScreen * nx
    }

    fun mapBackY(x: Float, y: Float): Float {
        val d = signedDist(x, y).coerceAtLeast(halfPiR)
        val t = (x - p0x) * tx + (y - p0y) * ty
        val dScreen = if (d < piR && radius >= 0.8f) {
            radius * sin(d / radius)
        } else {
            piR - d
        }
        return p0y + t * ty + dScreen * ny
    }

    // Build front and back mesh vertices (in leaf-local coordinates)
    val meshW = buffers.meshW
    val meshH = buffers.meshH
    val frontVerts = buffers.frontVerts
    val backVerts = buffers.backVerts

    var hasFrontPixels = false
    var hasBackPixels = false
    var vIdx = 0
    for (iy in 0..meshH) {
        val y0 = (iy.toFloat() / meshH.toFloat()) * height
        for (ix in 0..meshW) {
            val x0 = (ix.toFloat() / meshW.toFloat()) * leafWidth
            val d = signedDist(x0, y0)
            val t = (x0 - p0x) * tx + (y0 - p0y) * ty

            if (d < halfPiR) hasFrontPixels = true
            if (d > halfPiR) hasBackPixels = true

            // Front vertex
            if (d <= 0f) {
                frontVerts[vIdx * 2] = x0
                frontVerts[vIdx * 2 + 1] = y0
            } else {
                val fScreen = if (radius < 0.8f) 0f else radius * sin((d / radius).coerceAtMost(halfPi))
                frontVerts[vIdx * 2] = p0x + t * tx + fScreen * nx
                frontVerts[vIdx * 2 + 1] = p0y + t * ty + fScreen * ny
            }

            // Back vertex
            val dBack = d.coerceAtLeast(halfPiR)
            val bScreen = if (dBack < piR && radius >= 0.8f) {
                radius * sin(dBack / radius)
            } else {
                piR - dBack
            }
            backVerts[vIdx * 2] = p0x + t * tx + bScreen * nx
            backVerts[vIdx * 2 + 1] = p0y + t * ty + bScreen * ny

            vIdx++
        }
    }

    // Exact convex polygon clipping for Front silhouette (d <= halfPiR) and Back Flap (d >= halfPiR)
    val frontClipPath = buffers.frontClipPath
    frontClipPath.reset()
    val frontPolyCount = buildCurvedSilhouettePath(
        leafWidth = leafWidth,
        height = height,
        threshold = halfPiR,
        keepGreaterOrEqual = false,
        signedDist = ::signedDist,
        mapX = ::mapFrontX,
        mapY = ::mapFrontY,
        curveRangeMin = 0f,
        curveRangeMax = halfPiR,
        outPath = frontClipPath,
        polyInput = buffers.polyInput,
        polyOutput = buffers.polyOutput
    )

    val backFlapPath = buffers.backFlapPath
    backFlapPath.reset()
    val backPolyCount = buildCurvedSilhouettePath(
        leafWidth = leafWidth,
        height = height,
        threshold = halfPiR,
        keepGreaterOrEqual = true,
        signedDist = ::signedDist,
        mapX = ::mapBackX,
        mapY = ::mapBackY,
        curveRangeMin = halfPiR,
        curveRangeMax = piR,
        outPath = backFlapPath,
        polyInput = buffers.polyInput,
        polyOutput = buffers.polyOutput
    )

    val diagSpan = (leafWidth + height) * 1.5f
    val radiusFade = (radius / 16f).coerceIn(0f, 1f)

    nativeCanvas.save()
    nativeCanvas.translate(leafOffsetX, 0f)

    // -------------------------------------------------------------------------
    // PASS 1: Angled Cast Shadow onto the Next Page underneath the curling lip
    // -------------------------------------------------------------------------
    val underShadowWidth = (radius * 1.75f).coerceIn(0f, leafWidth * 0.30f)
    val underShadowStrength = ((sin(progress.coerceIn(0f, 1f) * PI).toFloat() * 0.65f + 0.35f) * radiusFade)
        .coerceIn(0f, 1f)
    if (underShadowWidth > 2f && underShadowStrength > 0.01f && (hasFrontPixels || hasBackPixels)) {
        nativeCanvas.save()
        nativeCanvas.clipRect(0f, 0f, leafWidth, height)
        nativeCanvas.translate(p0x, p0y)
        nativeCanvas.rotate(angleDeg)

        val peakAlpha = ((if (isDarkReader) 0.56f else 0.36f) * underShadowStrength * 255f)
            .toInt().coerceIn(0, 255)
        val midAlpha = (peakAlpha * 0.46f).toInt()
        val tailAlpha = (peakAlpha * 0.14f).toInt()

        val shadowStart = (radius - 3f).coerceAtLeast(0f)
        val shadowEnd = radius + underShadowWidth
        buffers.shadePaint.shader = LinearGradient(
            shadowStart, 0f,
            shadowEnd, 0f,
            intArrayOf(
                AndroidColor.argb(peakAlpha, 0, 0, 0),
                AndroidColor.argb(midAlpha, 0, 0, 0),
                AndroidColor.argb(tailAlpha, 0, 0, 0),
                0x00000000
            ),
            floatArrayOf(0f, 0.32f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        nativeCanvas.drawRect(shadowStart, -diagSpan, shadowEnd, diagSpan, buffers.shadePaint)
        nativeCanvas.restore()
    }

    // -------------------------------------------------------------------------
    // PASS 2: Front Side of the Curling Page (flat portion + front of cylinder)
    // -------------------------------------------------------------------------
    if (hasFrontPixels && frontPolyCount >= 3) {
        nativeCanvas.save()
        nativeCanvas.clipPath(frontClipPath)
        nativeCanvas.drawBitmapMesh(
            frontLeafBitmap,
            meshW,
            meshH,
            frontVerts,
            0,
            null,
            0,
            buffers.bitmapPaint
        )

        // Subtle cylindrical curvature shading as the front page bends into the curl
        if (radius >= 2f) {
            nativeCanvas.save()
            nativeCanvas.translate(p0x, p0y)
            nativeCanvas.rotate(angleDeg)
            val frontDarkAlpha = ((if (isDarkReader) 0x40 else 0x24) * radiusFade).toInt().coerceIn(0, 255)
            buffers.shadePaint.shader = LinearGradient(
                0f, 0f,
                radius, 0f,
                intArrayOf(
                    0x00000000,
                    AndroidColor.argb((frontDarkAlpha * 0.35f).toInt(), 0, 0, 0),
                    AndroidColor.argb(frontDarkAlpha, 0, 0, 0)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            nativeCanvas.drawRect(0f, -diagSpan, radius + 2f, diagSpan, buffers.shadePaint)
            nativeCanvas.restore()
        }
        nativeCanvas.restore()
    }

    // -------------------------------------------------------------------------
    // PASS 3: Soft Multi-Layer Drop Shadow cast by the Back Flap onto the page
    // -------------------------------------------------------------------------
    if (hasBackPixels && backPolyCount >= 3 && radius >= 1.5f) {
        val baseShadowDist = (radius * 0.42f).coerceIn(0f, 40f)
        if (baseShadowDist > 1f) {
            val shadowSteps = 3
            for (step in shadowSteps downTo 1) {
                val frac = step.toFloat() / shadowSteps.toFloat()
                val offsetDist = baseShadowDist * frac
                val ox = -nx * offsetDist
                val oy = -ny * offsetDist + offsetDist * 0.22f
                val layerAlpha = ((if (isDarkReader) 0.22f else 0.13f) * radiusFade * (1.25f - frac * 0.72f) * 255f)
                    .toInt().coerceIn(0, 255)

                buffers.shadowMatrix.reset()
                buffers.shadowMatrix.setTranslate(ox, oy)
                buffers.shadowPath.set(backFlapPath)
                buffers.shadowPath.transform(buffers.shadowMatrix)

                buffers.flapShadowPaint.color = AndroidColor.argb(layerAlpha, 0, 0, 0)
                nativeCanvas.drawPath(buffers.shadowPath, buffers.flapShadowPaint)
            }
        }
    }

    // -------------------------------------------------------------------------
    // PASS 4: Back Side of the Curled Page (Paper + Mirrored Bleed/Back Page +
    //         Apple Books Specular Highlight & Inner Crease + Crisp Paper Edge)
    // -------------------------------------------------------------------------
    if (hasBackPixels && backPolyCount >= 3) {
        nativeCanvas.save()
        nativeCanvas.clipPath(backFlapPath)

        // 4a. Paper backing color (gently lifted on pure OLED/dark themes so curl reads clearly)
        buffers.paperFillPaint.color = computeBackPaperColor(bgColorArgb, isDarkReader)
        nativeCanvas.drawPath(backFlapPath, buffers.paperFillPaint)

        // 4b. Texture on back of curling leaf
        if (backLeafBitmap != null) {
            // Dual-page spread: draw the real crisp readable back page (next left / current left)
            buffers.bleedPaint.alpha = 255
            nativeCanvas.drawBitmapMesh(
                backLeafBitmap,
                meshW,
                meshH,
                backVerts,
                0,
                null,
                0,
                buffers.bleedPaint
            )
        } else {
            // Single-page Apple Books look: subtle mirrored bleed-through of the front page text
            buffers.bleedPaint.alpha = if (isDarkReader) 38 else 48
            nativeCanvas.drawBitmapMesh(
                frontLeafBitmap,
                meshW,
                meshH,
                backVerts,
                0,
                null,
                0,
                buffers.bleedPaint
            )
        }

        // 4c. Cylindrical specular highlight & inner crease lighting aligned to the oblique curl axis
        if (radius >= 1.5f) {
            nativeCanvas.save()
            nativeCanvas.translate(p0x, p0y)
            nativeCanvas.rotate(angleDeg)

            val gradLeft = -radius * 0.85f
            val gradRight = radius + 1.5f

            val lipDark = AndroidColor.argb(((if (isDarkReader) 0x3A else 0x24) * radiusFade).toInt(), 0, 0, 0)
            val crestSheen = AndroidColor.argb(((if (isDarkReader) 0x24 else 0x56) * radiusFade).toInt(), 255, 255, 255)
            val innerCrease = AndroidColor.argb(((if (isDarkReader) 0x4A else 0x2A) * radiusFade).toInt(), 0, 0, 0)
            val flapAmbient = AndroidColor.argb(((if (isDarkReader) 0x10 else 0x0A) * radiusFade).toInt(), 0, 0, 0)

            buffers.shadePaint.shader = LinearGradient(
                gradLeft, 0f,
                gradRight, 0f,
                intArrayOf(
                    flapAmbient,
                    innerCrease,
                    crestSheen,
                    lipDark
                ),
                floatArrayOf(0f, 0.44f, 0.80f, 1f),
                Shader.TileMode.CLAMP
            )
            nativeCanvas.drawRect(gradLeft, -diagSpan, gradRight, diagSpan, buffers.shadePaint)
            nativeCanvas.restore()
        }

        nativeCanvas.restore()

        // 4d. Subtle hairline edge around the curled sheet so paper-on-paper edges stay crisp
        val edgeAlpha = ((if (isDarkReader) 0x28 else 0x1D) * radiusFade).toInt().coerceIn(0, 255)
        buffers.edgeStrokePaint.color = if (isDarkReader) {
            AndroidColor.argb(edgeAlpha, 255, 255, 255)
        } else {
            AndroidColor.argb(edgeAlpha, 0, 0, 0)
        }
        nativeCanvas.drawPath(backFlapPath, buffers.edgeStrokePaint)
    }

    nativeCanvas.restore()
}

/**
 * Clips the leaf rectangle [0..leafWidth, 0..height] against signedDist(x,y) >=/< threshold
 * using Sutherland-Hodgman clipping, then traces curved cylinder borders smoothly into [outPath].
 */
private inline fun buildCurvedSilhouettePath(
    leafWidth: Float,
    height: Float,
    threshold: Float,
    keepGreaterOrEqual: Boolean,
    signedDist: (Float, Float) -> Float,
    mapX: (Float, Float) -> Float,
    mapY: (Float, Float) -> Float,
    curveRangeMin: Float,
    curveRangeMax: Float,
    outPath: AndroidPath,
    polyInput: ArrayList<Pair<Float, Float>>,
    polyOutput: ArrayList<Pair<Float, Float>>
): Int {
    polyInput.clear()
    polyOutput.clear()
    polyInput.add(0f to 0f)
    polyInput.add(leafWidth to 0f)
    polyInput.add(leafWidth to height)
    polyInput.add(0f to height)

    val n = polyInput.size
    for (i in 0 until n) {
        val a = polyInput[i]
        val b = polyInput[(i + 1) % n]
        val da = signedDist(a.first, a.second) - threshold
        val db = signedDist(b.first, b.second) - threshold
        val aIn = if (keepGreaterOrEqual) da >= 0f else da <= 0f
        val bIn = if (keepGreaterOrEqual) db >= 0f else db <= 0f

        when {
            aIn && bIn -> polyOutput.add(b)
            aIn && !bIn -> {
                val denom = da - db
                val t = if (abs(denom) < 1e-6f) 0.5f else (da / denom).coerceIn(0f, 1f)
                polyOutput.add((a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t))
            }
            !aIn && bIn -> {
                val denom = da - db
                val t = if (abs(denom) < 1e-6f) 0.5f else (da / denom).coerceIn(0f, 1f)
                polyOutput.add((a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t))
                polyOutput.add(b)
            }
        }
    }

    val count = polyOutput.size
    if (count < 3) return count

    var started = false
    for (i in 0 until count) {
        val a = polyOutput[i]
        val b = polyOutput[(i + 1) % count]
        val da = signedDist(a.first, a.second)
        val db = signedDist(b.first, b.second)
        val crossesCurve = !((da <= curveRangeMin && db <= curveRangeMin) || (da >= curveRangeMax && db >= curveRangeMax))
        val steps = if (crossesCurve) 14 else 1

        for (s in 0 until steps) {
            val frac = s.toFloat() / steps.toFloat()
            val sx = a.first + (b.first - a.first) * frac
            val sy = a.second + (b.second - a.second) * frac
            val px = mapX(sx, sy)
            val py = mapY(sx, sy)
            if (!started) {
                outPath.moveTo(px, py)
                started = true
            } else {
                outPath.lineTo(px, py)
            }
        }
    }
    outPath.close()
    return count
}

/**
 * Computes a refined back-of-paper tint that stays tactile on Light/Sepia and visible on OLED black.
 */
private fun computeBackPaperColor(bgColorArgb: Int, isDarkReader: Boolean): Int {
    val r = AndroidColor.red(bgColorArgb)
    val g = AndroidColor.green(bgColorArgb)
    val b = AndroidColor.blue(bgColorArgb)
    return if (isDarkReader) {
        val lift = if (r + g + b < 40) 24 else 14
        AndroidColor.rgb(
            (r + lift).coerceAtMost(255),
            (g + lift).coerceAtMost(255),
            (b + lift + 2).coerceAtMost(255)
        )
    } else {
        AndroidColor.rgb(
            (r * 0.965f).toInt().coerceIn(0, 255),
            (g * 0.958f).toInt().coerceIn(0, 255),
            (b * 0.945f).toInt().coerceIn(0, 255)
        )
    }
}

/**
 * Helper to draw the dual-spread base layer (left half from [leftHalfBmp], right half from [rightHalfBmp])
 * with a subtle book center spine shadow.
 */
internal fun drawDualSpreadBase(
    nativeCanvas: AndroidCanvas,
    leftHalfBmp: Bitmap,
    rightHalfBmp: Bitmap,
    totalWidth: Float,
    height: Float,
    buffers: CurlMeshBuffers
) {
    val halfW = totalWidth * 0.5f
    nativeCanvas.drawBitmap(leftHalfBmp, 0f, 0f, buffers.bitmapPaint)
    nativeCanvas.drawBitmap(rightHalfBmp, halfW, 0f, buffers.bitmapPaint)

    val spineLeft = (halfW - 18f).coerceAtLeast(0f)
    val spineRight = (halfW + 18f).coerceAtMost(totalWidth)
    buffers.shadePaint.shader = LinearGradient(
        spineLeft, 0f,
        spineRight, 0f,
        intArrayOf(0x00000000, 0x32000000, 0x54000000, 0x32000000, 0x00000000),
        floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f),
        Shader.TileMode.CLAMP
    )
    nativeCanvas.drawRect(spineLeft, 0f, spineRight, height, buffers.shadePaint)
}
