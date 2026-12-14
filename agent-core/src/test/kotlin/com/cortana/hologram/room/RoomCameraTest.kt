package com.cortana.hologram.room

import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomCameraTest {
    @Test fun rotationAndZoomFollowTheTwoFingerBaseline() {
        val camera = RoomCamera(100f)
        camera.begin(CameraPose(.2f, 1f), 100f, 0f)
        assertEquals(.2f + PI.toFloat() / 2, camera.update(0f, 150f)!!.angle, .001f)
        assertEquals(1.5f, camera.update(0f, 150f)!!.zoom, .001f)
        assertEquals(1.75f, camera.update(0f, 900f)!!.zoom, .001f)
        camera.end()
        assertNull(camera.update(0f, 150f))
    }
}
