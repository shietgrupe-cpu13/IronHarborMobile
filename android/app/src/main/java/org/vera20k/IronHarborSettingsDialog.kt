package org.vera20k

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.vera20k.app.R
import java.io.File

/**
 * Single dedicated IronHarbor Settings child dialog opened from VERA20K's
 * `Experimental -> IronHarbor Settings` and in-game `Game Controls -> IronHarbor Settings`.
 *
 * Groups all IronHarbor-specific Android enhancements in one place without
 * duplicating upstream Extensions, Keyboard, Audio, Display, or Mods pages.
 */
object IronHarborSettingsDialog {
    @JvmStatic
    fun show(activity: VeraActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density + 0.5f).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(0xFF101113.toInt())
        }

        fun heading(title: String) {
            root.addView(TextView(activity).apply {
                text = title
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(0xFFF0C0C2.toInt())
                setPadding(0, dp(14), 0, dp(4))
            })
        }

        fun body(textValue: String, color: Int = 0xFFC4C7CB.toInt()) {
            root.addView(TextView(activity).apply {
                text = textValue
                textSize = 12f
                setTextColor(color)
                setPadding(0, dp(2), 0, dp(4))
            })
        }

        fun actionButton(label: String, onClick: () -> Unit): Button = Button(activity).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF321A1D.toInt())
            setOnClickListener { onClick() }
        }

        // 1. Touch Gestures
        heading("1. Touch Gestures")
        body("One-finger quick swipe (<250ms): pan camera. Hold (>=250ms) + drag: selection box. Stationary two-finger tap (<=300ms): right-click. Two-finger pinch: zoom.")

        // 2. Floating HUD Editor
        heading("2. Floating HUD Editor")
        val hudPrefs = activity.getSharedPreferences(TouchHudSettings.PREFS, 0)
        val hudEnabledBox = CheckBox(activity).apply {
            text = "Enable IronHarbor floating HUD"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = hudPrefs.getBoolean(TouchHudSettings.HUD_ENABLED, true)
            setOnCheckedChangeListener { _, checked ->
                hudPrefs.edit().putBoolean(TouchHudSettings.HUD_ENABLED, checked).apply()
                activity.reloadTouchHud()
            }
        }
        root.addView(hudEnabledBox)
        var dialogRef: AlertDialog? = null
        root.addView(actionButton("Edit Floating HUD Layout Live") {
            dialogRef?.dismiss()
            activity.openTouchHudEditor()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(actionButton("Reset HUD Positions to Defaults") {
            hudPrefs.edit()
                .remove(TouchHudSettings.HUD_POSITIONS)
                .remove(TouchHudSettings.HUD_SIZES)
                .remove(TouchHudSettings.HUD_BUTTON_OPACITIES)
                .apply()
            activity.reloadTouchHud()
            Toast.makeText(activity, "Floating HUD reset to defaults.", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // 3. Keyboard and Key Bindings
        heading("3. Keyboard and Key Bindings")
        val actions = TouchHudSettings.remappableActions
        val actionLabels = actions.map { "${it.id} (${it.label})" }
        val keyChoices = listOf(
            "Default" to 0,
            "Ctrl (Left)" to android.view.KeyEvent.KEYCODE_CTRL_LEFT,
            "Alt (Left)" to android.view.KeyEvent.KEYCODE_ALT_LEFT,
            "Shift (Left)" to android.view.KeyEvent.KEYCODE_SHIFT_LEFT,
            "Space" to android.view.KeyEvent.KEYCODE_SPACE,
            "Tab" to android.view.KeyEvent.KEYCODE_TAB,
            "Escape" to android.view.KeyEvent.KEYCODE_ESCAPE,
        ) + ('A'..'Z').map { ch ->
            "Key $ch" to (android.view.KeyEvent.KEYCODE_A + (ch - 'A'))
        } + ('0'..'9').map { ch ->
            "Key $ch" to (android.view.KeyEvent.KEYCODE_0 + (ch - '0'))
        }
        val actionSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, actionLabels)
        }
        val keySpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, keyChoices.map { it.first })
        }
        var syncingBindingUi = false
        fun syncBindingSpinner(actionIndex: Int) {
            val action = actions.getOrNull(actionIndex) ?: return
            val stored = hudPrefs.getInt("key_${action.id}", action.defaultKeyCode)
            val idx = keyChoices.indexOfFirst { it.second == stored }.takeIf { it >= 0 } ?: 0
            syncingBindingUi = true
            keySpinner.setSelection(idx)
            syncingBindingUi = false
        }
        syncBindingSpinner(0)
        actionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                syncBindingSpinner(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        keySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (syncingBindingUi) return
                val action = actions.getOrNull(actionSpinner.selectedItemPosition) ?: return
                val chosenCode = keyChoices.getOrNull(position)?.second ?: 0
                val effective = if (chosenCode == 0) action.defaultKeyCode else chosenCode
                hudPrefs.edit().putInt("key_${action.id}", effective).apply()
                activity.reloadTouchHud()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        body("HUD Button Key Binding (persists in real time):")
        root.addView(actionSpinner)
        root.addView(keySpinner)
        val kbVisibleBox = CheckBox(activity).apply {
            text = "Show manual KB button on floating HUD"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = hudPrefs.getBoolean("hud_kb_visible", true)
            setOnCheckedChangeListener { _, checked ->
                hudPrefs.edit().putBoolean("hud_kb_visible", checked).apply()
                activity.reloadTouchHud()
            }
        }
        root.addView(kbVisibleBox)
        root.addView(actionButton("Open Android Soft Keyboard") {
            dialogRef?.dismiss()
            activity.toggleManualKeyboard()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // 4. Android Graphics
        heading("4. Android Graphics")
        val rendererValues = listOf("auto", "vulkan", "opengl")
        val rendererLabels = listOf("Automatic", "Vulkan", "OpenGL ES")
        val requestedRenderer = IronHarborBridge.getRenderer(activity)
        val guardState = RendererCrashGuard.readState(activity)
        val stageDigest = SessionDiagnostics.latestStageDigest(activity)
        var selectedRenderer = if (guardState.active) "opengl" else requestedRenderer.takeIf { it in rendererValues } ?: "auto"
        body("Renderer (next launch): requested=$requestedRenderer, actual=${stageDigest.initializedRenderer.ifEmpty { "pending" }}")
        if (stageDigest.gpuAdapter.isNotEmpty()) {
            body("GPU: ${stageDigest.gpuAdapter}")
        }
        if (guardState.active || stageDigest.fallbackReason.isNotEmpty()) {
            body(
                "Fallback active: ${guardState.reason.ifEmpty { stageDigest.fallbackReason }}",
                0xFFE8C779.toInt(),
            )
        }
        val rendererSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, rendererLabels)
            setSelection(rendererValues.indexOf(selectedRenderer).coerceAtLeast(0))
        }
        rendererSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = rendererValues[position.coerceIn(rendererValues.indices)]
                if (chosen == selectedRenderer) return
                selectedRenderer = chosen
                RendererCrashGuard.clearOnManualRendererChange(activity)
                IronHarborBridge.setRenderer(activity, chosen)
                Toast.makeText(activity, "Renderer saved ($chosen). Applies on next launch.", Toast.LENGTH_SHORT).show()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        root.addView(rendererSpinner)

        val currentRes = ResolutionSettings.read(activity)
        val presets = ResolutionSettings.Preset.entries
        body("Surface Resolution Scaling (touch coordinates stay aligned):")
        val resSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, presets.map { it.label })
            setSelection(presets.indexOf(currentRes.preset).coerceAtLeast(0))
        }
        val customRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (currentRes.preset == ResolutionSettings.Preset.CUSTOM) View.VISIBLE else View.GONE
        }
        val customW = EditText(activity).apply {
            setText(currentRes.customWidth.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(0xFFF1F2F3.toInt())
            hint = "Width"
        }
        val customH = EditText(activity).apply {
            setText(currentRes.customHeight.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(0xFFF1F2F3.toInt())
            hint = "Height"
        }
        customRow.addView(customW, LinearLayout.LayoutParams(0, -2, 1f))
        customRow.addView(customH, LinearLayout.LayoutParams(0, -2, 1f))
        customRow.addView(actionButton("Apply") {
            val w = customW.text.toString().toIntOrNull() ?: currentRes.customWidth
            val h = customH.text.toString().toIntOrNull() ?: currentRes.customHeight
            ResolutionSettings.write(activity, ResolutionSettings.Config(ResolutionSettings.Preset.CUSTOM, w, h))
            activity.reapplySurfaceResolutionScaling()
            Toast.makeText(activity, "Custom resolution applied.", Toast.LENGTH_SHORT).show()
        })
        resSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = presets[position.coerceIn(presets.indices)]
                customRow.visibility = if (chosen == ResolutionSettings.Preset.CUSTOM) View.VISIBLE else View.GONE
                if (chosen != ResolutionSettings.read(activity).preset) {
                    val prev = ResolutionSettings.read(activity)
                    ResolutionSettings.write(activity, prev.copy(preset = chosen))
                    activity.reapplySurfaceResolutionScaling()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        root.addView(resSpinner)
        root.addView(customRow)

        val displayPrefs = activity.getSharedPreferences(ImmersiveFullscreenSettings.PREFERENCES, 0)
        val immersiveBox = CheckBox(activity).apply {
            text = "Immersive fullscreen gameplay"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = displayPrefs.getBoolean(ImmersiveFullscreenSettings.ENABLED, ImmersiveFullscreenSettings.DEFAULT_ENABLED)
            setOnCheckedChangeListener { _, checked ->
                displayPrefs.edit().putBoolean(ImmersiveFullscreenSettings.ENABLED, checked).apply()
                activity.applyImmersiveMode()
            }
        }
        root.addView(immersiveBox)

        // 5. Content Management
        heading("5. Content Management")
        val sharedRoot = IronHarborBridge.sharedDataRoot(activity)
        val gameRoot = IronHarborBridge.savedGameRoot(activity)
        body("SharedDataRoot: ${sharedRoot.absolutePath}")
        if (!runCatching { SharedDataStorage(activity).hasDirectSharedStorageAccess() }.getOrDefault(false)) {
            root.addView(actionButton("Grant UserDataRoot storage access") {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${activity.packageName}"),
                            ),
                        )
                    } else {
                        activity.requestPermissions(
                            arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
                            0x5241,
                        )
                    }
                }.onFailure {
                    Toast.makeText(activity, "Open app storage settings and grant file access.", Toast.LENGTH_LONG).show()
                }
            })
        }
        val gameRootLabel = TextView(activity).apply {
            text = "GameRoot (direct read, no copy): ${gameRoot.ifBlank { "Not selected yet" }}"
            textSize = 12f
            setTextColor(0xFFC4C7CB.toInt())
        }
        root.addView(gameRootLabel)
        root.addView(actionButton("Change Game Directory (No Copy)") {
            val start = gameRoot.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val granted = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
                else activity.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted && DirectGameStorage.find(start) == null) {
                Toast.makeText(
                    activity,
                    "Allow storage access for ${activity.packageName}, then select your game folder. No files copied.",
                    Toast.LENGTH_LONG,
                ).show()
                activity.requestDirectGameStorageAccess()
                return@actionButton
            }
            LocalFolderPicker.show(
                activity,
                Environment.getExternalStorageDirectory(),
                start,
                "Select existing RA2/YR GameRoot",
                { dir -> DirectGameStorage.valid(dir) },
            ) { selectedDir ->
                IronHarborBridge.saveGameRoot(activity, selectedDir).fold(
                    onSuccess = { path ->
                        gameRootLabel.text = "GameRoot (direct read, no copy): $path"
                        Toast.makeText(activity, "GameRoot saved. Restart app to reload archives.", Toast.LENGTH_LONG).show()
                    },
                    onFailure = { err ->
                        Toast.makeText(activity, err.message ?: "Invalid GameRoot", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val iniValues = listOf("yr", "ra2", "mo", "auto", "custom")
        var selectedIni = IronHarborBridge.getIniProfile(activity)
        body("INI Profile (yr / ra2 / mo / auto / custom):")
        val iniSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, iniValues)
            setSelection(iniValues.indexOf(selectedIni).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val chosen = iniValues[position.coerceIn(iniValues.indices)]
                    if (chosen != selectedIni) {
                        selectedIni = chosen
                        IronHarborBridge.setIniProfile(activity, chosen)
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        root.addView(iniSpinner)

        // 6. Diagnostics
        heading("6. Diagnostics")
        val perfBox = CheckBox(activity).apply {
            text = "Record detailed performance CSV"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = PerformanceCsvSettings.isEnabled(activity)
            setOnCheckedChangeListener { _, checked ->
                PerformanceCsvSettings.setEnabled(activity, sharedRoot, checked)
                Toast.makeText(
                    activity,
                    "Performance CSV ${if (checked) "enabled" else "disabled"}. Applies on next launch.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        root.addView(perfBox)
        root.addView(actionButton("Save Full Diagnostics ZIP") {
            saveDiagnosticsZip(activity, sharedRoot)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(actionButton("Share Full Diagnostics ZIP") {
            shareDiagnosticsZip(activity, sharedRoot)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // Latest exports, newest first: Share Again and Delete without a file manager.
        val exports = diagnosticsExports(sharedRoot)
        if (exports.isNotEmpty()) {
            heading("Diagnostic export history")
            exports.take(10).forEach { export ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(TextView(activity).apply {
                    text = export.name
                    textSize = 12f
                    setTextColor(0xFFC4C7CB.toInt())
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                row.addView(actionButton("Share again") {
                    shareExistingDiagnosticsZip(activity, export)
                })
                row.addView(actionButton("Delete") {
                    if (export.delete()) {
                        root.removeView(row)
                        Toast.makeText(activity, "Deleted ${export.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(activity, "Could not delete ${export.name}", Toast.LENGTH_LONG).show()
                    }
                })
                root.addView(row)
            }
        }

        // 7. About and Build Information
        heading("7. About and Build Information")
        val pkgInfo = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0) }.getOrNull()
        val labelId = activity.resources.getIdentifier("app_build_label", "string", activity.packageName)
        val shaId = activity.resources.getIdentifier("app_source_sha", "string", activity.packageName)
        val buildLabel = if (labelId != 0) activity.getString(labelId) else "B105-CLOAK-RENDER-DIAGNOSTICS"
        val sourceSha = if (shaId != 0) activity.getString(shaId) else "unknown"
        body("IronHarborMobile ${pkgInfo?.versionName ?: "0.4.9"} (code ${pkgInfo?.longVersionCode ?: 314}) · $buildLabel\nCommit: $sourceSha")

        val scroll = ScrollView(activity).apply {
            addView(root)
        }
        dialogRef = AlertDialog.Builder(activity)
            .setTitle("IronHarbor Settings")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .show()
    }

    @JvmStatic
    fun saveDiagnosticsZip(activity: android.app.Activity, sharedRoot: File) {
        Thread {
            val result = runCatching { DiagnosticLogArchive.createZipAndSave(activity, sharedRoot) }
            activity.runOnUiThread {
                result.fold(
                    onSuccess = { archive ->
                        val picker = activity as? VeraActivity
                        if (picker == null || !picker.saveDiagnosticsArchive(archive)) {
                            Toast.makeText(
                                activity,
                                "The diagnostics ZIP remains available in the export cache; Android could not open the save picker.",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    onFailure = { err ->
                        Toast.makeText(activity, "Diagnostics ZIP failed: ${err.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }.start()
    }

    @JvmStatic
    fun shareDiagnosticsZip(activity: android.app.Activity, sharedRoot: File) {
        Thread {
            // Share the same persisted copy the history lists; stage it for the
            // content provider only after the archive is safely written.
            val result = runCatching {
                val saved = DiagnosticLogArchive.createZipAndSave(activity, sharedRoot)
                DiagnosticLogArchive.stageForSharing(activity, saved)
            }
            activity.runOnUiThread {
                result.fold(
                    onSuccess = { zip -> shareArchive(activity, zip) },
                    onFailure = { err ->
                        Toast.makeText(activity, "Diagnostics ZIP failed: ${err.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }.start()
    }

    /** Share an export already in the history; never regenerates it. */
    @JvmStatic
    fun shareExistingDiagnosticsZip(activity: android.app.Activity, archive: File) {
        Thread {
            val result = runCatching { DiagnosticLogArchive.stageForSharing(activity, archive) }
            activity.runOnUiThread {
                result.fold(
                    onSuccess = { zip -> shareArchive(activity, zip) },
                    onFailure = { err ->
                        Toast.makeText(activity, "Could not share ${archive.name}: ${err.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }.start()
    }

    private fun shareArchive(activity: android.app.Activity, zip: File) {
        val uri = DiagnosticArchiveProvider.uriFor(activity, zip)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, zip.name)
            clipData = android.content.ClipData.newUri(activity.contentResolver, zip.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(share, "Share IronHarbor Diagnostics ZIP"))
    }

    private fun diagnosticsExports(sharedRoot: File): List<File> {
        val roots = listOf(
            File(File(sharedRoot, "Diagnostics"), "Exports"),
            File(sharedRoot, "Diagnostics"),
        )
        return roots.flatMap { root ->
            root.listFiles { file -> file.isFile && file.name.endsWith(".zip") }?.toList() ?: emptyList()
        }.distinctBy { it.name }.sortedByDescending { it.lastModified() }
    }
}
