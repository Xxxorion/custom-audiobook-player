package com.example.audiobook

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PageCurlPhysicsTest {

    @Test
    fun dualSpread_centerSpineNeverDetachesForAnyFingerPosition() {
        val totalW = 1080f
        val halfW = totalW * 0.5f
        val h = 1120f
        val anchors = listOf(0.15f * h, 0.50f * h, 0.85f * h)

        for (anchorY in anchors) {
            for (ix in 1..49) {
                val tipX = (ix / 50f) * totalW
                for (iy in 1..24) {
                    val tipY = (iy / 25f) * h
                    val geom = solvePageCurlGeometry(
                        leafOffsetX = halfW,
                        leafWidth = halfW,
                        height = h,
                        tipX = tipX,
                        tipY = tipY,
                        anchorY = anchorY,
                        isDualSpread = true
                    )
                    if (!geom.isFlatFront && !geom.isFlatBack) {
                        val dTop = geom.signedDist(0f, 0f)
                        val dMid = geom.signedDist(0f, h * 0.5f)
                        val dBot = geom.signedDist(0f, h)
                        assertTrue(
                            "Top spine detached (dTop=$dTop) at tip=($tipX, $tipY), anchorY=$anchorY",
                            dTop <= 0.01f
                        )
                        assertTrue(
                            "Mid spine detached (dMid=$dMid) at tip=($tipX, $tipY), anchorY=$anchorY",
                            dMid <= 0.01f
                        )
                        assertTrue(
                            "Bottom spine detached (dBot=$dBot) at tip=($tipX, $tipY), anchorY=$anchorY",
                            dBot <= 0.01f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun slidingFingerUpAndDownOnRightSide_smoothlyBendsPageMonotonically() {
        val totalW = 1080f
        val halfW = totalW * 0.5f
        val h = 1120f
        val tipX = totalW * 0.88f
        val anchorY = h * 0.50f

        var prevAngle = Float.NEGATIVE_INFINITY
        val ySamples = (1..19).map { (it / 20f) * h }

        for (tipY in ySamples) {
            val geom = solvePageCurlGeometry(
                leafOffsetX = halfW,
                leafWidth = halfW,
                height = h,
                tipX = tipX,
                tipY = tipY,
                anchorY = anchorY,
                isDualSpread = true
            )
            assertTrue(
                "Angle should increase smoothly as finger moves down: prev=$prevAngle, cur=${geom.angleRad} at y=$tipY",
                geom.angleRad > prevAngle
            )
            prevAngle = geom.angleRad
        }

        val topGeom = solvePageCurlGeometry(halfW, halfW, h, tipX, h * 0.12f, anchorY, true)
        val midGeom = solvePageCurlGeometry(halfW, halfW, h, tipX, h * 0.50f, anchorY, true)
        val botGeom = solvePageCurlGeometry(halfW, halfW, h, tipX, h * 0.88f, anchorY, true)

        assertTrue("Top finger should curl top-right corner (ny < -0.20, got ${topGeom.ny})", topGeom.ny < -0.20f)
        assertTrue("Middle finger should be near vertical (|ny| < 0.05, got ${midGeom.ny})", abs(midGeom.ny) < 0.05f)
        assertTrue("Bottom finger should curl bottom-right corner (ny > 0.20, got ${botGeom.ny})", botGeom.ny > 0.20f)
    }

    @Test
    fun dualSpread_straightensAndFlattensSmoothlyNearLeftEdge() {
        val totalW = 1080f
        val halfW = totalW * 0.5f
        val h = 1120f

        val midTurn = solvePageCurlGeometry(halfW, halfW, h, totalW * 0.50f, h * 0.82f, h * 0.82f, true)
        val nearEnd = solvePageCurlGeometry(halfW, halfW, h, totalW * 0.04f, h * 0.82f, h * 0.82f, true)
        val flatBack = solvePageCurlGeometry(halfW, halfW, h, 0f, h * 0.50f, h * 0.82f, true)

        assertTrue("Mid-turn should have active cylinder radius", midTurn.radius > 20f)
        assertTrue("Near end should smoothly shrink cylinder radius", nearEnd.radius < midTurn.radius * 0.35f)
        assertTrue("Near end should smoothly straighten angle", abs(nearEnd.angleDeg) < abs(midTurn.angleDeg))
        assertTrue("At left edge should settle flat on back leaf", flatBack.isFlatBack)
    }
}
