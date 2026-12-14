package com.cortana.hologram

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.offlineagent.ui.MainActivity as AgentActivity

/** Main entry point and user-initiated system permission flow for the hologram. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (intent.action != ENABLE_OVERLAY) {
            if (Settings.canDrawOverlays(this)) startOverlayService()
            startActivity(Intent(this, AgentActivity::class.java))
            finish()
            return
        }

        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.RECORD_AUDIO)
        }
        if (needed.isEmpty()) requestOverlay() else requestPermissions(needed.toTypedArray(), RUNTIME_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RUNTIME_PERMISSIONS) requestOverlay()
    }

    @Suppress("DEPRECATION")
    private fun requestOverlay() {
        if (Settings.canDrawOverlays(this)) {
            startOverlayService()
            finish()
        } else {
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                OVERLAY_PERMISSION)
        }
    }

    @Deprecated("Used for the system overlay settings result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OVERLAY_PERMISSION) {
            if (Settings.canDrawOverlays(this)) startOverlayService()
            finish()
        }
    }

    private fun startOverlayService() =
        ContextCompat.startForegroundService(this, Intent(this, HolographicOverlayService::class.java))

    companion object {
        private const val ENABLE_OVERLAY = "com.cortana.hologram.ENABLE_OVERLAY"
        private const val RUNTIME_PERMISSIONS = 1001
        private const val OVERLAY_PERMISSION = 1002
    }
}
