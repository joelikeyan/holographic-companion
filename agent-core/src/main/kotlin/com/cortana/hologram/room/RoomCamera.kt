// Copyright 2012 Google Inc. All Rights Reserved.
// Licensed under the Apache License, Version 2.0.
// Android adaptation of the baseline-distance zoom and distance-weighted
// desktop rotation in BT_CameraZoomGesture.cpp and BT_RotateDesktopGesture.cpp.
package com.cortana.hologram.room

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

data class CameraPose(val angle: Float, val zoom: Float)

class RoomCamera(private val referenceSpan: Float) {
    private data class Baseline(val pose: CameraPose, val distance: Float, val angle: Float)
    private var baseline: Baseline? = null

    fun begin(pose: CameraPose, dx: Float, dy: Float) {
        val distance = hypot(dx, dy)
        baseline = if (distance > 1f) Baseline(pose, distance, atan2(dy, dx)) else null
    }

    fun update(dx: Float, dy: Float): CameraPose? {
        val start = baseline ?: return null
        val distance = hypot(dx, dy)
        if (distance <= 1f) return null
        val halfTurn = PI.toFloat()
        val turn = halfTurn * 2f
        var delta = atan2(dy, dx) - start.angle
        if (delta > halfTurn) delta -= turn
        if (delta < -halfTurn) delta += turn
        val angle = start.pose.angle + delta * sqrt(start.distance / referenceSpan.coerceAtLeast(1f))
        val zoom = (start.pose.zoom + (distance - start.distance) / referenceSpan.coerceAtLeast(1f))
            .coerceIn(.62f, 1.75f)
        return CameraPose(angle, zoom)
    }

    fun end() { baseline = null }
}
