package org.vera20k

import android.app.AlertDialog
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [LauncherEnvironmentShadow::class], qualifiers = "w393dp-h873dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FleetCommandLauncherTest {
    @Test
    fun nativeCommandDeckProfilesThemesAndCoreSectionsAreReachable() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        listOf("ironharbor_support_prompt", "ironharbor_appearance", "ironharbor_deployments")
            .forEach { app.getSharedPreferences(it, Application.MODE_PRIVATE).edit().clear().commit() }
        val activity = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        awaitLauncherCatalog(activity)
        dismissFirstRunSupportPrompt()
        val screenshots = screenshotDirectory()
        capture(launcherPageBody(activity), screenshots.resolve("fleet-command-home.png"))
        val versionName = activity.packageManager
            .getPackageInfo(activity.packageName, PackageManager.PackageInfoFlags.of(0))
            .versionName
        val buildLabelId = activity.resources.getIdentifier(
            "app_build_label",
            "string",
            activity.packageName,
        )
        assertTrue(
            findDescription(
                activity.window.decorView,
                "Build version $versionName ${activity.getString(buildLabelId)}",
            ) != null,
        )

        findDescription(activity.window.decorView, "Create a deployment profile")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val editor = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(editor)
        var profileDialogShowing = false
        var profileInputText = "<not opened>"
        var profileInputError: CharSequence? = null
        editor?.let { dialog ->
            assertNotNull(findText(dialog.window?.decorView, "New deployment"))
            val profileName = findView(dialog.window?.decorView, EditText::class.java)
            assertNotNull(profileName)
            profileName?.setText("QA Vanilla RA2")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            profileDialogShowing = dialog.isShowing
            profileInputText = profileName?.text?.toString().orEmpty()
            profileInputError = profileName?.error
        }
        val savedProfiles = DeploymentProfiles.load(app)
        assertTrue(
            "profile save should persist through the dialog action; dialogShowing=$profileDialogShowing input=$profileInputText error=$profileInputError raw=${app.getSharedPreferences("ironharbor_deployments", Application.MODE_PRIVATE).getString("profiles", null)}",
            savedProfiles.any { it.name == "QA Vanilla RA2" },
        )
        assertTrue(findText(activity.window.decorView, "QA Vanilla RA2") != null)

        openPage(activity, "Mods")
        assertTrue(findText(activity.window.decorView, "Deployment orders") != null)
        assertTrue(findText(activity.window.decorView, "QA Vanilla RA2") != null)
        capture(launcherPageBody(activity), screenshots.resolve("fleet-command-deployments.png"))

        performProfileAction(activity, "QA Vanilla RA2", "EDIT")
        val editDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(editDialog)
        assertTrue(findText(editDialog?.window?.decorView, "Edit deployment") != null)
        findView(editDialog?.window?.decorView, EditText::class.java)?.setText("QA Vanilla RA2 edited")
        (findDescription(editDialog?.window?.decorView, "Deployment INI profile") as? android.widget.Spinner)
            ?.setSelection(1)
        (findDescription(editDialog?.window?.decorView, "Deployment Ares configuration") as? android.widget.Spinner)
            ?.setSelection(1)
        (findDescription(editDialog?.window?.decorView, "Pin deployment to home quick launch") as? android.widget.CheckBox)
            ?.isChecked = false
        editDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val edited = DeploymentProfiles.load(app).firstOrNull { it.name == "QA Vanilla RA2 edited" }
        assertTrue(
            "profile edits persist independently",
            edited != null && edited.iniProfile == "ra2" && edited.aresMode == "On" && !edited.pinned,
        )

        performProfileAction(activity, "QA Vanilla RA2 edited", "PIN")
        assertTrue(DeploymentProfiles.load(app).first { it.name == "QA Vanilla RA2 edited" }.pinned)
        performProfileAction(activity, "QA Vanilla RA2 edited", "UNPIN")
        assertTrue(!DeploymentProfiles.load(app).first { it.name == "QA Vanilla RA2 edited" }.pinned)

        performProfileAction(activity, "QA Vanilla RA2 edited", "DELETE")
        val deleteDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(deleteDialog)
        deleteDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(DeploymentProfiles.load(app).none { it.name == "QA Vanilla RA2 edited" })

        openPage(activity, "Settings")
        assertTrue(findText(activity.window.decorView, "Crimson Command") != null)
        val azureThemeButton = findText(activity.window.decorView, "APPLY / AZURE STRIKE")
        assertNotNull(azureThemeButton)
        val themeClickHandled = azureThemeButton?.performClick() == true
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val savedTheme = app.getSharedPreferences("ironharbor_appearance", Application.MODE_PRIVATE).getString("theme", null)
        assertTrue("theme click handled=$themeClickHandled, saved=$savedTheme", savedTheme == "azure")
        assertTrue(findText(activity.window.decorView, "TOUCH GESTURES & FLOATING HUD") != null)
        capture(launcherPageBody(activity), screenshots.resolve("fleet-command-settings.png"))

        findText(activity.window.decorView, "TOUCH GESTURES & FLOATING HUD")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(findText(activity.window.decorView, "FLOATING COMMAND HUD") != null)

        listOf("Maps", "Music", "Diagnostics", "Files", "About").forEach { destination ->
            openPage(activity, destination)
            assertTrue("$destination page is reachable", findText(activity.window.decorView, destination) != null)
            if (destination == "Diagnostics") capture(launcherPageBody(activity), screenshots.resolve("fleet-command-diagnostics.png"))
        }

        openHub(activity)
        val hub = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(hub)
        hub?.window?.decorView?.let { view ->
            listOf("Launch game", "Open Mods", "Open Maps", "Open Music", "Open Home", "Open Settings", "Open Diagnostics", "Open Files", "Open About")
                .forEach { description ->
                    val target = findDescription(view, description)
                    assertNotNull("circular hub action $description is reachable", target)
                    val minSizeDp = minOf(target?.minimumWidth ?: 0, target?.minimumHeight ?: 0) / view.resources.displayMetrics.density
                    assertTrue("$description keeps a 48 dp touch target", minSizeDp >= 48f)
                }
            val orbit = findTagged(view, "fleet-command-orbit")
            assertNotNull("command actions are arranged on the circular orbit", orbit)
            assertTrue("command orbit stays circular", orbit != null && orbit.width > 0 && orbit.width == orbit.height)
            orbit?.let {
                val density = it.resources.displayMetrics.density
                capture(it, screenshots.resolve("fleet-command-hub.png"), (it.width / density).toInt(), (it.height / density).toInt())
            }
            findText(view, "CLOSE COMMAND HUB")?.performClick()
        }

        // Verify 4-tab bottom navigation & Profiles / Resolution controls
        findDescription(activity.window.decorView, "Command")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(findText(activity.window.decorView, "GAME LIBRARY") != null)
        capture(activity.window.decorView, screenshots.resolve("launcher-redesign-command.png"))

        findDescription(activity.window.decorView, "Library")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(findText(activity.window.decorView, "FILES") != null)
        capture(activity.window.decorView, screenshots.resolve("launcher-redesign-library.png"))

        findDescription(activity.window.decorView, "Profiles")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(findText(activity.window.decorView, "Profile editor") != null)
        assertTrue(findText(activity.window.decorView, "Image presentation") != null)
        findDescription(activity.window.decorView, "Shape Circle")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(DeploymentProfiles.load(app).any { it.artworkShape == "circle" })
        capture(activity.window.decorView, screenshots.resolve("launcher-redesign-profiles.png"))

        findDescription(activity.window.decorView, "Settings")?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(findText(activity.window.decorView, "Resolution scaling (next launch)") != null)
        capture(activity.window.decorView, screenshots.resolve("launcher-redesign-settings.png"))
    }

    private fun openPage(activity: LauncherActivity, label: String) {
        openHub(activity)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        val action = dialog?.window?.decorView?.let { findDescription(it, "Open $label") }
        assertNotNull("hub entry for $label", action)
        action?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun openHub(activity: LauncherActivity) {
        val button = findDescription(activity.window.decorView, "Open Fleet Command hub")
        assertNotNull(button)
        button?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun performProfileAction(activity: LauncherActivity, profileName: String, action: String) {
        val profileNameView = findText(launcherPageBody(activity), profileName)
        assertNotNull("profile $profileName should be visible before $action", profileNameView)
        var container = profileNameView?.parent as? ViewGroup
        while (container != null && findText(container, action) == null) {
            container = container.parent as? ViewGroup
        }
        val button = findText(container, action)
        assertNotNull("$action control for $profileName", button)
        button?.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun dismissFirstRunSupportPrompt() {
        val dialog = ShadowAlertDialog.getLatestAlertDialog() ?: return
        findText(dialog.window?.decorView, "MAYBE LATER")?.performClick()
    }

    private fun awaitLauncherCatalog(activity: LauncherActivity) {
        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while (findText(activity.window.decorView, "Vanilla YR") == null && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertNotNull("launcher catalog should finish loading before profile interaction", findText(activity.window.decorView, "Vanilla YR"))
    }

    private fun findDescription(root: View?, description: String): View? {
        if (root == null) return null
        if (root.contentDescription?.toString() == description) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            findDescription(root.getChildAt(index), description)?.let { return it }
        }
        return null
    }

    private fun findTagged(root: View?, tag: String): View? {
        if (root == null) return null
        if (root.tag == tag) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            findTagged(root.getChildAt(index), tag)?.let { return it }
        }
        return null
    }

    private fun findText(root: View?, text: String): TextView? {
        if (root == null) return null
        if (root is TextView && root.text.toString().contains(text, ignoreCase = true)) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            findText(root.getChildAt(index), text)?.let { return it }
        }
        return null
    }

    private fun <T : View> findView(root: View?, type: Class<T>): T? {
        if (root == null) return null
        if (type.isInstance(root)) return type.cast(root)
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            findView(root.getChildAt(index), type)?.let { return it }
        }
        return null
    }

    private fun screenshotDirectory(): Path {
        var root = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (root.parent != null && !Files.exists(root.resolve("Cargo.toml"))) root = root.parent
        return root.resolve("android/app/build/launcher-screenshots").also { Files.createDirectories(it) }
    }

    private fun capture(view: View, destination: Path, widthDp: Int = 393, heightDp: Int = 873) {
        val density = view.resources.displayMetrics.density
        val width = (widthDp * density).toInt()
        val height = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val sampledColors = buildSet {
            for (y in height / 40 until height step height / 20) {
                for (x in width / 20 until width step width / 10) add(bitmap.getPixel(x, y))
            }
        }
        File(destination.toUri()).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot should render the launcher view tree; sampled colors=${sampledColors.size}", sampledColors.size > 2)
        bitmap.recycle()
    }

    private fun launcherPageBody(activity: LauncherActivity): View {
        val field = LauncherActivity::class.java.getDeclaredField("pageBody").apply { isAccessible = true }
        return field.get(activity) as View
    }
}

@Implements(Environment::class)
class LauncherEnvironmentShadow {
    companion object {
        @Implementation
        @JvmStatic
        fun isExternalStorageManager(): Boolean = false
    }
}
