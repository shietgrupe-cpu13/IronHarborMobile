package org.vera20k

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.vera20k.app.R
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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

        // 2. Floating HUD Layout
        heading("2. Floating HUD Layout")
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

        // 3. Key Bindings
        heading("3. Key Bindings")
        body("Tap any button inside the live HUD Layout Editor to bind it to a VERA20K game key or control group. Upstream Keyboard shortcuts remain under Options -> Keyboard.")

        // 4. Keyboard & IME
        heading("4. Keyboard & IME")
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

        // 5. Android Graphics
        heading("5. Android Graphics")
        val rendererValues = listOf("auto", "vulkan", "opengl")
        val rendererLabels = listOf("Automatic", "Vulkan", "OpenGL ES")
        val requestedRenderer = IronHarborBridge.getRenderer(activity)
        val guardState = RendererCrashGuard.readState(activity)
        val visibleRenderer = if (guardState.active) "opengl" else requestedRenderer.takeIf { it in rendererValues } ?: "auto"
        body("Renderer (next game launch): requested=$requestedRenderer")
        if (guardState.active) body("Safe renderer fallback: ${guardState.reason}", 0xFFE8C779.toInt())
        val rendererSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, rendererLabels)
            setSelection(rendererValues.indexOf(visibleRenderer).coerceAtLeast(0))
        }
        rendererSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = rendererValues[position.coerceIn(rendererValues.indices)]
                if (chosen == visibleRenderer) return
                RendererCrashGuard.clearOnManualRendererChange(activity)
                IronHarborBridge.setRenderer(activity, chosen)
                Toast.makeText(activity, "Renderer saved ($chosen). Applies on next launch.", Toast.LENGTH_SHORT).show()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        root.addView(rendererSpinner)

        body("Adaptive surface resolution is unavailable in this Android engine build.")

        val displayPrefs = activity.getSharedPreferences(ImmersiveFullscreenSettings.PREFERENCES, 0)
        val immersiveBox = CheckBox(activity).apply {
            text = "Immersive fullscreen gameplay"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = displayPrefs.getBoolean(ImmersiveFullscreenSettings.ENABLED, ImmersiveFullscreenSettings.DEFAULT_ENABLED)
            setOnCheckedChangeListener { _, checked ->
                displayPrefs.edit().putBoolean(ImmersiveFullscreenSettings.ENABLED, checked).apply()
            }
        }
        root.addView(immersiveBox)

        // 6. Game Directory and Shared Storage
        heading("6. Game Directory & Shared Storage")
        val sharedRoot = IronHarborBridge.sharedDataRoot(activity)
        val gameRoot = IronHarborBridge.savedGameRoot(activity)
        body("SharedDataRoot: ${sharedRoot.absolutePath}")
        val gameRootLabel = TextView(activity).apply {
            text = "GameRoot (direct read, no copy): ${gameRoot.ifBlank { "Not selected yet" }}"
            textSize = 12f
            setTextColor(0xFFC4C7CB.toInt())
        }
        root.addView(gameRootLabel)
        root.addView(actionButton("Change Game Directory (No Copy)") {
            // The current launcher owns the SAF permission and installation validation flow.
            activity.startActivity(Intent(activity, LauncherActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // 7. Content Compatibility
        heading("7. Content Compatibility")
        val iniValues = listOf("yr", "ra2", "mo", "auto", "custom")
        val currentIni = IronHarborBridge.getIniProfile(activity)
        body("INI Profile (yr / ra2 / mo / auto / custom):")
        val iniSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, iniValues)
            setSelection(iniValues.indexOf(currentIni).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val chosen = iniValues[position.coerceIn(iniValues.indices)]
                    if (chosen != currentIni) {
                        IronHarborBridge.setIniProfile(activity, chosen)
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        root.addView(iniSpinner)

        // 8. Diagnostics
        heading("8. Diagnostics")
        val perfBox = CheckBox(activity).apply {
            text = "Record detailed performance CSV"
            setTextColor(0xFFF1F2F3.toInt())
            isChecked = PerformanceCsvSettings.isEnabled(activity)
            setOnCheckedChangeListener { _, checked ->
                PerformanceCsvSettings.setEnabled(activity, sharedRoot, checked)
                PerformanceCsvSettings.sync(activity, sharedRoot)
            }
        }
        root.addView(perfBox)
        root.addView(actionButton("Save Full Diagnostics ZIP") {
            saveDiagnosticsZip(activity, sharedRoot)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(actionButton("Share Full Diagnostics ZIP") {
            shareDiagnosticsZip(activity, sharedRoot)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // 9. About
        heading("9. About")
        val pkgInfo = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0) }.getOrNull()
        val labelId = activity.resources.getIdentifier("app_build_label", "string", activity.packageName)
        val shaId = activity.resources.getIdentifier("app_source_sha", "string", activity.packageName)
        val buildLabel = if (labelId != 0) activity.getString(labelId) else "B96-UPSTREAM-NATIVE"
        val sourceSha = if (shaId != 0) activity.getString(shaId) else "unknown"
        body("IronHarborMobile ${pkgInfo?.versionName ?: "0.4.8"} (code ${pkgInfo?.longVersionCode ?: 303}) · $buildLabel\nCommit: $sourceSha")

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
            val result = runCatching {
                val bundle = DiagnosticLogArchive.create(
                    activity.filesDir,
                    activity.cacheDir,
                    "Iron Harbor Mobile ${activity.packageManager.getPackageInfo(activity.packageName, 0).versionName} diagnostics",
                )
                val output = File(File(sharedRoot, "Logs/diagnostic-exports"), bundle.file.name)
                output.parentFile?.mkdirs()
                Files.copy(bundle.file.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
                output
            }
            activity.runOnUiThread {
                result.fold(
                    onSuccess = { saved ->
                        Toast.makeText(activity, "Saved diagnostics ZIP: ${saved.absolutePath}", Toast.LENGTH_LONG).show()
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
            val result = runCatching {
                DiagnosticLogArchive.create(
                    activity.filesDir,
                    activity.cacheDir,
                    "Iron Harbor Mobile ${activity.packageManager.getPackageInfo(activity.packageName, 0).versionName} diagnostics",
                ).file
            }
            activity.runOnUiThread {
                result.fold(
                    onSuccess = { zip ->
                        val uri = Uri.Builder()
                            .scheme("content")
                            .authority("${activity.packageName}.diagnostics")
                            .appendPath("diagnostics")
                            .appendPath(zip.name)
                            .build()
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        activity.startActivity(Intent.createChooser(share, "Share IronHarbor Diagnostics ZIP"))
                    },
                    onFailure = { err ->
                        Toast.makeText(activity, "Diagnostics ZIP failed: ${err.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }.start()
    }
}
