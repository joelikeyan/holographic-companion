package com.cortana.hologram

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.offlineagent.automation.AndroidAdapters
import org.json.JSONArray
import org.json.JSONObject

/** In-app equivalents for desktop shortcuts and the shell's document chooser. */
class WorkspaceActivity : Activity() {
    private data class Shortcut(val label: String, val target: String, val document: Boolean)
    private val preferences by lazy { getSharedPreferences("workspace-shortcuts", MODE_PRIVATE) }
    private val shortcuts = mutableListOf<Shortcut>()
    private lateinit var entries: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left + dp(20), bars.top + dp(12), bars.right + dp(20), bars.bottom + dp(12))
                insets
            }
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.workspace_title)
            textSize = 26f
        })
        status = TextView(this)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        content.addView(status)
        content.addView(button(getString(R.string.workspace_pin_app), ::chooseApp))
        content.addView(button(getString(R.string.workspace_pin_document), ::chooseDocument))
        entries = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply { addView(entries) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(content)
        render()
    }

    private fun chooseApp() {
        val options = AndroidAdapters.installedApps(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.workspace_pin_app)
            .setItems(options.map { it.label }.toTypedArray()) { _, index ->
                val choice = options[index]
                pin(Shortcut(choice.label, choice.packageName, false))
            }.show()
    }

    @Suppress("DEPRECATION")
    private fun chooseDocument() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivityForResult(intent, PICK_DOCUMENT)
        } catch (_: ActivityNotFoundException) {
            status.setText(R.string.workspace_document_picker_unavailable)
        }
    }

    @Deprecated("Receives the system document picker's result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_DOCUMENT || resultCode != RESULT_OK) return
        val uri = data?.data?.takeIf { it.scheme == "content" } ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val label = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }.orEmpty().ifBlank { getString(R.string.workspace_document) }
            pin(Shortcut(label.take(160), uri.toString(), true))
        } catch (_: SecurityException) {
            status.setText(R.string.workspace_document_unavailable)
        }
    }

    private fun pin(shortcut: Shortcut) {
        if (shortcuts.any { it.target == shortcut.target && it.document == shortcut.document }) {
            status.setText(R.string.workspace_already_pinned)
            return
        }
        if (shortcuts.size >= MAX_SHORTCUTS) {
            status.setText(R.string.workspace_limit)
            return
        }
        shortcuts += shortcut
        save()
        render()
        status.setText(R.string.workspace_pinned)
    }

    private fun render() {
        entries.removeAllViews()
        if (shortcuts.isEmpty()) {
            entries.addView(TextView(this).apply { setText(R.string.workspace_empty) })
        }
        shortcuts.forEachIndexed { index, shortcut ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(button(shortcut.label) { open(shortcut) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(button(getString(R.string.workspace_options)) { edit(index) }.apply {
                contentDescription = getString(R.string.workspace_options_for, shortcut.label)
            })
            entries.addView(row)
        }
    }

    private fun edit(index: Int) {
        val items = mutableListOf(getString(R.string.workspace_unpin) to {
            shortcuts.removeAt(index)
            status.setText(R.string.workspace_unpinned)
        })
        if (index > 0) items += getString(R.string.workspace_move_up) to { move(index, index - 1) }
        if (index < shortcuts.lastIndex) items += getString(R.string.workspace_move_down) to { move(index, index + 1) }
        AlertDialog.Builder(this).setTitle(shortcuts[index].label).setItems(items.map { it.first }.toTypedArray()) { _, which ->
            items[which].second()
            save()
            render()
        }.show()
    }

    private fun move(from: Int, to: Int) {
        shortcuts.add(to, shortcuts.removeAt(from))
    }

    private fun open(shortcut: Shortcut) {
        try {
            if (shortcut.document) {
                val uri = Uri.parse(shortcut.target)
                require(uri.scheme == "content")
                val type = contentResolver.getType(uri) ?: "application/octet-stream"
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } else if (!AndroidAdapters.launch(this, shortcut.target)) {
                status.setText(R.string.workspace_app_unavailable)
            }
        } catch (_: ActivityNotFoundException) {
            status.setText(R.string.workspace_no_viewer)
        } catch (_: SecurityException) {
            status.setText(R.string.workspace_document_unavailable)
        }
    }

    private fun load() {
        val stored = preferences.getString("entries", null) ?: return
        runCatching {
            val json = JSONArray(stored)
            val decoded = List(json.length().coerceAtMost(MAX_SHORTCUTS)) { index ->
                val item = json.getJSONObject(index)
                Shortcut(item.getString("label"), item.getString("target"), item.getBoolean("document"))
            }
            shortcuts.addAll(decoded)
        }
    }

    private fun save() {
        val json = JSONArray()
        shortcuts.forEach {
            json.put(JSONObject().put("label", it.label).put("target", it.target).put("document", it.document))
        }
        preferences.edit().putString("entries", json.toString()).apply()
    }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        minHeight = dp(48)
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PICK_DOCUMENT = 216
        private const val MAX_SHORTCUTS = 24
    }
}
