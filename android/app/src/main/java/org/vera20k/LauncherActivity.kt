package org.vera20k

import org.vera20k.app.R

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.os.Environment
import android.util.Log
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native Android command center. The Rust engine remains in [VeraActivity],
 * started only after the player presses Play. Keeping it in the separate
 * `:game` process means a launcher return never creates a second winit loop.
 */
class LauncherActivity : Activity() {
    private enum class Page(val title: String, val icon: Int) {
        HOME("Command", R.drawable.ic_ih_home),
        FILES("Files", R.drawable.ic_ih_files),
        SETTINGS("Settings", R.drawable.ic_ih_settings),
        TOUCH("Touch", R.drawable.ic_ih_touch),
        MODS("Mods", R.drawable.ic_ih_mods),
        MAPS("Maps", R.drawable.ic_ih_maps),
        MUSIC("Music", R.drawable.ic_ih_music),
        PROFILES("Profiles", R.drawable.ic_ih_list),
        DIAGNOSTICS("Diagnostics", R.drawable.ic_ih_diagnostics),
        ABOUT("About", R.drawable.ic_ih_list),
    }

    private companion object {
        const val REQUEST_PICK_GAME = 0x564c
        const val REQUEST_PICK_MOD = 0x564d
        const val REQUEST_PICK_MAPS = 0x5650
        const val REQUEST_PICK_STORAGE = 0x5651
        const val REQUEST_PICK_ARES = 0x5652
        const val REQUEST_PICK_MUSIC_FILES = 0x5653
        const val REQUEST_PICK_MUSIC_FOLDER = 0x5654
        const val REQUEST_EXPORT_HUD = 0x564e
        const val REQUEST_IMPORT_HUD = 0x564f
        const val REQUEST_PROFILE_ART = 0x5655
        const val REQUIRED_FREE_BYTES = 1700L shl 20
        const val PROGRESS_STEP_BYTES = 16L shl 20
        const val ARES_RELEASE_URL = "https://raw.githubusercontent.com/Ares-Developers/Ares-release/4a4c4a247e61b5d5429113e7cb600423f4039abb/ares.mix"
        const val ARES_RELEASE_SHA256 = "1fdaa7ece6f079f92c4b4d7d7ce55fa7eeea6fa30c80119a31037315d18d6bb1"

        // The native engine library is acquired lazily through
        // [LauncherActivity.ensureNativeEngineLibrary]; the launcher shell never
        // touches SDL3 or the engine before that point, and the game loop itself
        // only starts through the PLAY handoff in [launchGame].
    }

    private var page = Page.HOME
    private var installation = LauncherInstallation(null, listOf("ra2.mix", "ra2md.mix"))
    private var modCatalog = LauncherModCatalog(emptyList(), null, LauncherIniProfile.YR, null)
    private var sharedModNames: List<String> = emptyList()
    private var sharedModScanGeneration = 0
    private var sharedModCatalogLoading = false
        private var aresSetting = "Auto"
    private var downloadingAres = false
    private var modSelectionNote: String? = null
    private var modImporting = false
    private var modImportNote: String? = null
    private var mapImporting = false
    private var mapCopiedCount = 0
    private var mapImportNote: String? = null
    private var modMapScanKey: String? = null
    private var modMapScanGeneration = 0
    private var modMapScanLoading = false
    private var modMapScanResult: List<LauncherModMapCatalog.MapFile> = emptyList()
    private var modMapStagingNote: String? = null
    private var validatingLaunch = false
    @Volatile private var launchCancellationRequested = false
    private var applyingModSelection = false
    private val installationRefreshGeneration = AtomicInteger()
    private val modSelectionGeneration = AtomicInteger()
    private val launcherIo = Executors.newSingleThreadExecutor { task ->
        Thread(task, "ironharbor-launcher-io")
    }
    private val launchGate = GameLaunchGate()
    @Volatile private var nativeEngineLibraryReady = false
    @Volatile private var importing = false
    @Volatile private var importCancellationRequested = false
    @Volatile private var importCommitting = false
    private val importLock = Any()
    private var copiedBytes = 0L
    private var reportedBytes = 0L
    private var exportingDiagnostics = false
    private var musicFiles: List<SharedMusicFile> = emptyList()
    private var musicBusy = false
    private var musicNote: String? = null
    private var musicMode = LauncherMusicMode.ORIGINAL
    private var selectedMusicPack: String? = null
    private var musicPreview: MediaPlayer? = null
    private var previewingMusicPath: String? = null
    private var musicScanGeneration = 0
    private var musicCatalogLoaded = false
    private var musicScanning = false
    private var musicNowPlaying = "No preview playing"
    private var musicPreviewGeneration = 0
    private var musicStatusView: TextView? = null
    private lateinit var pageBody: LinearLayout
    private lateinit var bottomNav: LinearLayout
    private lateinit var topStatusDot: View
    private lateinit var topStatusLabel: TextView
    private lateinit var pageScroll: ScrollView
    private var lastRenderedPage: Page? = null
    private lateinit var playButton: TextView
    private lateinit var importButton: TextView
    private var importNote: String? = null
    private var storageNote: String? = null
    private var gameWasLaunched = false
    private var cachedHeroBitmap: Bitmap? = null
    private var deploymentProfiles = emptyList<DeploymentProfile>()
    private var activeDeploymentId: String? = null
    private var selectedTheme = "crimson"
    private var launcherCatalogLoaded = false

    private external fun nativeConfigForImport(directory: String, filesDirectory: String): String
    private external fun nativeConfigForSelection(modName: String, profile: String, filesDirectory: String): String
    private external fun nativeConfigForMod(modName: String, filesDirectory: String): String
    private external fun nativeValidateCurrentSelection(filesDirectory: String): String
    private external fun nativeMapsDirectory(filesDirectory: String): String
    private external fun nativeGetAresSetting(filesDirectory: String): String
    private external fun nativeSetAresSetting(value: String, filesDirectory: String): String
    private external fun nativeGetRenderer(filesDirectory: String): String
    private external fun nativeSetRenderer(renderer: String, filesDirectory: String): String

    override fun onCreate(savedInstanceState: Bundle?) {
        val launcherInitStarted = SystemClock.elapsedRealtime()
        SessionDiagnostics.beginStage("launcher_initialization", "Fleet Command shell")
        super.onCreate(savedInstanceState)
        deploymentProfiles = DeploymentProfiles.load(this)
        activeDeploymentId = DeploymentProfiles.activeId(this)
        selectedTheme = getSharedPreferences("ironharbor_appearance", MODE_PRIVATE)
            .getString("theme", "crimson")?.takeIf { it in setOf("crimson", "azure", "amber", "midnight", "arctic") } ?: "crimson"
        applyLauncherSystemColors()
        page = savedInstanceState?.getString("launcher_page")?.let { value ->
            Page.entries.firstOrNull { it.name == value }
        } ?: Page.HOME
        updateEngineDataRoot()
        runCatching { PerformanceCsvSettings.sync(this, engineDataDirectory()) }
            .onFailure { android.util.Log.w("IronHarborLauncher", "Could not sync performance CSV preference", it) }
        buildShell()
        refreshInstallation()
        synchronizePersistedModMaps()
        showSupportPromptForBuild()
        SessionDiagnostics.endStage(
            "launcher_initialization",
            true,
            SystemClock.elapsedRealtime() - launcherInitStarted,
            "theme=$selectedTheme profiles=${deploymentProfiles.size}",
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("launcher_page", page.name)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (isFinishing) {
            SessionDiagnostics.onLauncherFinishing()
        }
        installationRefreshGeneration.incrementAndGet()
        modSelectionGeneration.incrementAndGet()
        stopMusicPreview()
        launcherIo.shutdownNow()
        super.onDestroy()
    }

    override fun onPause() {
        stopMusicPreview()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        SessionDiagnostics.onLauncherResumed(this)
        launchGate.returnedToLauncher()
        updateEngineDataRoot()
        if (gameWasLaunched) {
            gameWasLaunched = false
            StartupDiagnostics.captureAfterGame(this)
            SessionDiagnostics.onReturnedFromGame(this)
        }
        if (::pageBody.isInitialized) {
            refreshInstallation()
            refreshSharedModCatalogAsync()
            if (page == Page.MUSIC) {
                musicCatalogLoaded = false
                renderPage()
            }
        }
    }

    @Deprecated("The SAF tree picker returns through this activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PICK_STORAGE) {
            val tree = if (resultCode == RESULT_OK) data?.data else null
            if (tree == null) {
                storageNote = "Storage folder selection cancelled. Existing files were not changed."
            } else {
                val flags = (data?.flags ?: 0) and
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                try {
                    contentResolver.takePersistableUriPermission(tree, flags)
                    SharedDataStorage.setTree(this, tree)
                    SharedDataStorage(this).ensureLayout()
                    updateEngineDataRoot()
                    storageNote = "Documents/RA2Harbor is ready. Checking existing app data without replacing files..."
                    migrateExistingDataToDocuments()
                } catch (error: Exception) {
                    storageNote = "Cannot use that Documents folder: ${error.message ?: error.javaClass.simpleName}"
                }
            }
            renderPage()
            return
        }
        if (requestCode == REQUEST_PICK_MAPS) {
            val uris = if (resultCode == RESULT_OK && data != null) {
                buildList {
                    data.clipData?.let { clip ->
                        for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let(::add)
                    }
                    if (isEmpty()) data.data?.let(::add)
                }.distinct()
            } else emptyList()
            if (uris.isEmpty()) {
                mapImportNote = "Map import cancelled. Your installed maps were not changed."
                page = Page.MAPS
                renderPage()
            } else importMaps(uris)
            return
        }
        if (requestCode == REQUEST_PICK_MUSIC_FILES) {
            val uris = if (resultCode == RESULT_OK && data != null) {
                buildList {
                    data.clipData?.let { clip ->
                        for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let(::add)
                    }
                    if (isEmpty()) data.data?.let(::add)
                }.distinct()
            } else emptyList()
            if (uris.isEmpty()) {
                musicNote = "Music import cancelled; your library was not changed."
                page = Page.MUSIC
                renderPage()
            } else {
                val readFlags = (data?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION
                uris.forEach { uri -> runCatching { contentResolver.takePersistableUriPermission(uri, readFlags) } }
                importMusicFiles(uris)
            }
            return
        }
        if (requestCode == REQUEST_PICK_MUSIC_FOLDER) {
            val tree = if (resultCode == RESULT_OK) data?.data else null
            if (tree == null) {
                musicNote = "Pack import cancelled; your library was not changed."
                page = Page.MUSIC
                renderPage()
            } else {
                runCatching { contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                importMusicFolder(tree)
            }
            return
        }
        if (requestCode == REQUEST_PICK_ARES) {
            val source = if (resultCode == RESULT_OK) data?.data else null
            if (source == null) {
                modImportNote = "Ares archive selection cancelled; existing files were left unchanged."
            } else {
                runCatching {
                    val flags = (data?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION
                    contentResolver.takePersistableUriPermission(source, flags)
                    val name = SharedDataStorage(this).copyDocumentFile("Mods/AresSupport", source)
                    modImportNote = "Imported $name into the shared Ares support folder. It is used only with a selected mod."
                }.onFailure { error ->
                    modImportNote = "Ares archive was not installed: ${error.message ?: error.javaClass.simpleName}"
                }
            }
            page = Page.MODS
            renderPage()
            return
        }
        if (requestCode == REQUEST_PICK_MOD) {
            val tree = if (resultCode == RESULT_OK) data?.data else null
            if (tree == null) {
                modImportNote = "Mod import cancelled. Installed mods were not changed."
                renderPage()
                return
            }
            try {
                contentResolver.takePersistableUriPermission(
                    tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // The picker grant remains valid for this foreground import.
            }
            importMod(tree)
            return
        }
        if (requestCode == REQUEST_EXPORT_HUD || requestCode == REQUEST_IMPORT_HUD) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            if (uri == null) {
                Toast.makeText(this, "HUD layout transfer cancelled.", Toast.LENGTH_SHORT).show()
                return
            }
            if (requestCode == REQUEST_EXPORT_HUD) exportHudLayout(uri) else importHudLayout(uri)
            return
        }
        if (requestCode == REQUEST_PROFILE_ART) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            val profileId = getSharedPreferences("ironharbor_deployments", MODE_PRIVATE).getString("pending_art_profile", null)
            if (uri != null && profileId != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                deploymentProfiles = deploymentProfiles.map {
                    if (it.id == profileId) it.copy(artworkUri = uri.toString(), artworkSource = "USER UPLOAD") else it
                }
                saveDeploymentProfiles()
                Toast.makeText(this, "Profile artwork saved.", Toast.LENGTH_SHORT).show()
            }
            renderPage()
            return
        }
        if (requestCode != REQUEST_PICK_GAME) return
        val tree = if (resultCode == RESULT_OK) data?.data else null
        if (tree == null) {
            importNote = "Import cancelled. Your current game folder was not changed."
            renderPage()
            return
        }
        try {
            contentResolver.takePersistableUriPermission(
                tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            importNote = "Android did not grant persistent access. Select a local shared-storage folder again."
            renderPage()
            return
        }
        importGame(tree)
    }

    private fun buildShell() {
        val baseLeft = dp(12)
        val baseTop = dp(8)
        val baseRight = dp(12)
        val baseBottom = dp(0)
        val root = FrameLayout(this).apply {
            setBackgroundColor(color(R.color.launcher_background))
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val safeInsets = android.graphics.Rect()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                safeInsets.set(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) insets.displayCutout else null
                safeInsets.set(
                    maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                    maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                    maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                    maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0),
                )
            }
            view.setPadding(
                baseLeft + safeInsets.left,
                baseTop + safeInsets.top,
                baseRight + safeInsets.right,
                baseBottom + safeInsets.bottom,
            )
            insets
        }
        val shell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xFF131518.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF131518.toInt())
                setStroke(dp(1), color(R.color.launcher_border))
                setCornerRadius(dp(10).toFloat())
            }
        }
        val emblem = ImageView(this).apply {
            setImageResource(R.drawable.ic_ironharbor_emblem)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Iron Harbor Mobile app icon"
            background = rounded(0xFF111111.toInt(), 0xFF813036.toInt(), 8)
            clipToOutline = true
        }
        header.addView(emblem, LinearLayout.LayoutParams(dp(36), dp(36)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, dp(8), 0)
        }
        brand.addView(text("IRONHARBOR", 13, R.color.launcher_text, bold = true, tracking = 0.14f))
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topStatusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF8FC4A0.toInt())
            }
        }
        statusRow.addView(topStatusDot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(6) })
        topStatusLabel = TextView(this).apply {
            text = "COMMAND SYSTEM"
            textSize = 9f
            letterSpacing = 0.13f
            setTextColor(0xFF8FC4A0.toInt())
        }
        statusRow.addView(topStatusLabel)
        brand.addView(statusRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        header.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val buildBadge = text(appVersion(), 10, R.color.launcher_muted, bold = true, tracking = 0.04f).apply {
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = rounded(color(R.color.launcher_surface_alt), color(R.color.launcher_border), 8)
            contentDescription = "Build version ${appVersion()}"
        }
        header.addView(buildBadge, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        val hubBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_ih_list)
            setColorFilter(color(R.color.launcher_text))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Open Fleet Command hub"
            isFocusable = true
            isClickable = true
            background = rounded(color(R.color.launcher_surface_alt), 0xFF813036.toInt(), 8)
            setOnClickListener { showCommandHub() }
        }
        header.addView(hubBtn, LinearLayout.LayoutParams(dp(38), dp(38)))
        shell.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        pageScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(16))
            contentDescription = "Launcher content"
        }
        val centered = FrameLayout(this)
        pageBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(18))
        }
        val maxWidth = minOf(dp(560), resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(280))
        centered.addView(pageBody, FrameLayout.LayoutParams(maxWidth, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        pageScroll.addView(centered)
        shell.addView(pageScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(66)
            setBackgroundColor(0xFF15171A.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF15171A.toInt())
                setStroke(dp(1), 0xFF3A3032.toInt())
            }
        }
        shell.addView(bottomNav, LinearLayout.LayoutParams(-1, dp(68)))
        setContentView(root)
        // Accessing Window.insetsController before setContentView can dereference
        // a missing DecorView on Android 16. The launcher must first install its
        // root so the window controller exists before we request visible bars.
        showLauncherSystemBars()
        root.requestApplyInsets()
        renderPage()
    }

    private fun showLauncherSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Target SDK 36 is edge-to-edge on Android 15+, so the root view
            // applies insets while both system bars remain visible.
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    private fun renderPage() {
        if (!::pageBody.isInitialized) return
        val pageChanged = lastRenderedPage != page
        pageBody.animate().cancel()
        val appearance = getSharedPreferences("ironharbor_appearance", MODE_PRIVATE)
        val reduceMotion = appearance.getBoolean("reduced_motion", false) || appearance.getBoolean("low_power_ui", false)
        pageBody.alpha = if (pageChanged && !reduceMotion) 0.72f else 1f
        updateTopStatus()
        renderBottomNav()
        pageBody.removeAllViews()
        when (page) {
            Page.HOME -> renderHome()
            Page.FILES -> renderFiles()
            Page.SETTINGS -> renderSettings()
            Page.TOUCH -> renderTouch()
            Page.MODS -> renderMods()
            Page.MAPS -> renderMaps()
            Page.MUSIC -> renderMusic()
            Page.PROFILES -> renderProfiles()
            Page.DIAGNOSTICS -> renderDiagnostics()
            Page.ABOUT -> renderAbout()
        }
        lastRenderedPage = page
        if (pageChanged) pageScroll.post { pageScroll.scrollTo(0, 0) }
        if (pageChanged && !reduceMotion) pageBody.animate().alpha(1f).setDuration(140).start()
    }

    private fun updateTopStatus() {
        if (!::topStatusDot.isInitialized || !::topStatusLabel.isInitialized) return
        val ready = installation.ready
        val statusColor = if (ready) 0xFF8FC4A0.toInt() else color(R.color.launcher_warning)
        (topStatusDot.background as? GradientDrawable)?.setColor(statusColor)
        topStatusLabel.setTextColor(statusColor)
        topStatusLabel.text = if (ready) "COMMAND SYSTEM" else "SETUP NEEDED"
    }

    private fun renderBottomNav() {
        if (!::bottomNav.isInitialized) return
        bottomNav.removeAllViews()
        val navItems = listOf(
            Triple("Command", R.drawable.ic_ih_home, Page.HOME),
            Triple("Library", R.drawable.ic_ih_mods, Page.MODS),
            Triple("Profiles", R.drawable.ic_ih_list, Page.PROFILES),
            Triple("Settings", R.drawable.ic_ih_settings, Page.SETTINGS),
        )
        navItems.forEach { (title, iconRes, targetPage) ->
            val selected = when (targetPage) {
                Page.HOME -> page == Page.HOME
                Page.MODS -> page in setOf(Page.MODS, Page.FILES, Page.MAPS, Page.MUSIC)
                Page.PROFILES -> page == Page.PROFILES
                else -> page in setOf(Page.SETTINGS, Page.TOUCH, Page.DIAGNOSTICS, Page.ABOUT)
            }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                isSelected = selected
                contentDescription = title
                setOnClickListener {
                    page = targetPage
                    renderPage()
                }
            }
            val indicator = View(this).apply {
                setBackgroundColor(if (selected) color(R.color.launcher_accent) else 0x00000000)
            }
            item.addView(indicator, LinearLayout.LayoutParams(dp(40), dp(2)).apply { bottomMargin = dp(6) })
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(if (selected) 0xFFF0C0C2.toInt() else 0xFF9299A2.toInt())
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            item.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { bottomMargin = dp(4) })
            item.addView(TextView(this).apply {
                text = title.uppercase(Locale.US)
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                gravity = Gravity.CENTER
                setTextColor(if (selected) 0xFFF0C0C2.toInt() else 0xFF9299A2.toInt())
            })
            bottomNav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun renderLibrarySubNav() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val items = listOf(
            "Files" to Page.FILES,
            "Mods" to Page.MODS,
            "Maps" to Page.MAPS,
            "Music" to Page.MUSIC,
        )
        items.forEachIndexed { idx, (label, target) ->
            val active = page == target
            val btn = TextView(this).apply {
                text = label.uppercase(Locale.US)
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setTextColor(if (active) 0xFFFFFFFF.toInt() else color(R.color.launcher_muted))
                background = rounded(
                    if (active) 0xFF321A1D.toInt() else color(R.color.launcher_surface),
                    if (active) 0xFF914047.toInt() else color(R.color.launcher_border),
                    7,
                )
                isFocusable = true
                isClickable = true
                contentDescription = label
                setOnClickListener { page = target; renderPage() }
            }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            if (idx > 0) lp.leftMargin = dp(6)
            bar.addView(btn, lp)
        }
        pageBody.addView(bar, margin(bottom = 12))
    }

    private fun renderHome() {
        ensureDeploymentProfiles()
        val selected = deploymentProfiles.firstOrNull { it.id == activeDeploymentId }
        val isModActive = selected?.modName != null || modCatalog.selectedMod != null
        val isRa2Base = !isModActive && (selected?.iniProfile == "ra2" || modCatalog.profile == LauncherIniProfile.RA2)

        pageBody.addView(
            kicker("COMMAND INTERFACE / ${if (isModActive) "MOD" else "01"}"),
            margin(top = 4, bottom = 10),
        )

        val heroHeight = when {
            resources.configuration.screenHeightDp < 520 -> 210
            resources.configuration.screenWidthDp >= 700 -> 340
            else -> 296
        }
        val hero = FrameLayout(this).apply {
            background = rounded(0xFF202226.toInt(), 0xFF383B40.toInt(), 10)
            clipToOutline = true
            contentDescription = "Cinematic Iron Harbor fleet command banner"
        }
        val heroImage = ImageView(this).apply {
            setImageBitmap(cinematicHeroBitmap())
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        selected?.artworkUri?.let { uri -> loadDeploymentArtwork(heroImage, selected.id, uri) }
        hero.addView(heroImage, FrameLayout.LayoutParams(-1, -1))
        hero.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x0A090A0C, 0x1A090A0C, 0xF0090A0C.toInt()),
            )
        }, FrameLayout.LayoutParams(-1, -1))

        val heroTitleText = when {
            selected != null -> selected.name.uppercase(Locale.US)
            isRa2Base -> "RED ALERT 2"
            else -> "YURI'S REVENGE"
        }
        val heroTagText = when {
            selected?.modName != null -> "CUSTOM MOD · ${File(selected.modName).name.uppercase(Locale.US)}"
            isRa2Base -> "RED ALERT 2 · BASE GAME"
            else -> "YURI'S REVENGE · EXPANSION"
        }
        val heroDescText = when {
            !selected?.description.isNullOrBlank() -> selected!!.description
            isRa2Base -> "Command the Allied or Soviet campaign in the original real-time strategy classic."
            else -> "The Soviet and Allied conflict enters a new theater. Select a commander profile and deploy."
        }
        val stageDigest = SessionDiagnostics.latestStageDigest(this)
        val guardState = RendererCrashGuard.readState(this)
        ensureNativeEngineLibrary()
        val requestedRenderer = runCatching { nativeGetRenderer(engineDataDirectory().absolutePath) }.getOrDefault("auto")
        val actualRenderer = when {
            guardState.active -> "OpenGL ES (safe-mode)"
            stageDigest.initializedRenderer.isNotEmpty() -> stageDigest.initializedRenderer
            else -> rendererTitle(requestedRenderer)
        }
        val artSourceLabel = selected?.artworkSource?.takeIf { it.isNotBlank() } ?: "IRONHARBOR"
        val readinessLabel = if (installation.ready) "FILES READY" else "FILES NEEDED"

        val heroCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(18), dp(16), dp(18), dp(18))
        }
        val tagBadge = TextView(this).apply {
            text = heroTagText
            textSize = 9f
            letterSpacing = 0.14f
            setTextColor(0xFFF1C5C6.toInt())
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = rounded(0x885B1E23.toInt(), 0xFFA33A40.toInt(), 4)
        }
        heroCopy.addView(tagBadge, LinearLayout.LayoutParams(-2, -2))
        heroCopy.addView(
            text(heroTitleText, 26, R.color.launcher_text, bold = true, tracking = 0.025f),
            margin(top = 10, bottom = 6),
        )
        heroCopy.addView(text(heroDescText, 12, R.color.launcher_muted))
        heroCopy.addView(
            text("ARTWORK · $artSourceLabel  ·  $actualRenderer  ·  $readinessLabel", 9, R.color.launcher_muted, tracking = 0.08f),
            margin(top = 8),
        )
        hero.addView(heroCopy, FrameLayout.LayoutParams(-1, -1))
        pageBody.addView(hero, LinearLayout.LayoutParams(-1, dp(heroHeight)).apply { bottomMargin = dp(12) })

        playButton = TextView(this).apply {
            text = when {
                validatingLaunch -> "CHECKING GAME FILES…"
                installation.ready -> "▶   DEPLOY SELECTED PROFILE"
                else -> "LOCATE GAME FILES"
            }
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            minHeight = dp(51)
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (installation.ready) intArrayOf(0xFFD34146.toInt(), 0xFFA52B32.toInt())
                else intArrayOf(0xFF321A1D.toInt(), 0xFF241416.toInt()),
            ).apply {
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), if (installation.ready) 0xFF681D22.toInt() else 0xFF914047.toInt())
            }
            isFocusable = true
            isClickable = true
            isEnabled = (installation.ready || !validatingLaunch) && !importing && !launchGate.isPending
            setOnClickListener {
                if (validatingLaunch) return@setOnClickListener
                if (installation.ready) launchGame() else { page = Page.FILES; renderPage() }
            }
        }
        pageBody.addView(playButton, margin(bottom = 8))
        if (validatingLaunch) {
            pageBody.addView(ProgressBar(this).apply { isIndeterminate = true }, margin(top = 4, bottom = 4))
            pageBody.addView(actionButton("CANCEL STARTUP CHECK", false) { launchCancellationRequested = true; renderPage() }, margin(bottom = 8))
        }

        if (guardState.active) {
            val guardNotice = card()
            guardNotice.addView(kicker("RENDERER SAFE-MODE ACTIVE"))
            guardNotice.addView(text(
                "Previous launch crashed natively during ${guardState.stage.ifBlank { "renderer initialization" }}. OpenGL ES safe-mode is active for the next launch (${guardState.reason}).",
                12,
                R.color.launcher_warning,
            ), margin(top = 4, bottom = 6))
            guardNotice.addView(actionButton("OPEN RENDERER SETTINGS", false) { page = Page.SETTINGS; renderPage() })
            pageBody.addView(guardNotice, margin(bottom = 12))
        }

        pageBody.addView(sectionHeader("GAME LIBRARY", "SELECT A THEATER"), margin(top = 10, bottom = 8))
        val yrSelected = !isModActive && !isRa2Base
        pageBody.addView(
            theaterCard(
                badge = "YR",
                title = "Yuri's Revenge",
                subtitle = if (yrSelected) "Expansion · Current selection" else "Expansion · Switch theater",
                selected = yrSelected,
                artworkUri = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "yr" }?.artworkUri,
                shape = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "yr" }?.artworkShape ?: "square",
            ) {
                val yrProfile = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "yr" }
                if (yrProfile != null) {
                    applyDeploymentProfile(yrProfile)
                } else {
                    activeDeploymentId = null
                    applyModSelection(null, LauncherIniProfile.YR)
                }
            },
            margin(bottom = 8),
        )
        pageBody.addView(
            theaterCard(
                badge = "RA2",
                title = "Red Alert 2",
                subtitle = if (isRa2Base) "Base game · Current selection" else "Allied / Soviet campaign",
                selected = isRa2Base,
                artworkUri = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "ra2" }?.artworkUri,
                shape = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "ra2" }?.artworkShape ?: "square",
            ) {
                val ra2Profile = deploymentProfiles.firstOrNull { it.modName == null && it.iniProfile == "ra2" }
                if (ra2Profile != null) {
                    applyDeploymentProfile(ra2Profile)
                } else {
                    activeDeploymentId = null
                    applyModSelection(null, LauncherIniProfile.RA2)
                }
            },
            margin(bottom = 8),
        )

        val customProfiles = deploymentProfiles.filter { it.modName != null || (it.iniProfile !in setOf("yr", "ra2") && it.id != selected?.id) || deploymentProfiles.size > 2 }
        pageBody.addView(
            sectionHeader("MOD PROFILES", "${deploymentProfiles.size} SAVED"),
            margin(top = 12, bottom = 8),
        )
        if (deploymentProfiles.isEmpty()) {
            pageBody.addView(text(
                "No custom profiles added yet. Add a profile below to give it its own artwork and metadata.",
                12,
                R.color.launcher_muted,
            ), margin(bottom = 8))
        } else {
            deploymentProfiles.forEach { profile ->
                val isSelected = profile.id == activeDeploymentId
                pageBody.addView(
                    theaterCard(
                        badge = profile.name.take(3).uppercase(Locale.US),
                        title = profile.name,
                        subtitle = "${profile.modName?.let(::File)?.name ?: "Vanilla"} · ${profileIniTitle(profile.iniProfile)} · Ares ${profile.aresMode}",
                        selected = isSelected,
                        artworkUri = profile.artworkUri,
                        shape = profile.artworkShape,
                        profileId = profile.id,
                    ) {
                        applyDeploymentProfile(profile)
                    },
                    margin(bottom = 8),
                )
            }
        }
        val profileActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profileActions.addView(
            actionButton("+ NEW PROFILE", false) { showDeploymentEditor(null) }.apply {
                contentDescription = "Create a deployment profile"
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) },
        )
        profileActions.addView(
            actionButton("EDIT ARTWORK & METADATA", false) { page = Page.PROFILES; renderPage() },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        pageBody.addView(profileActions, margin(bottom = 10))

        pageBody.addView(sectionHeader("COMMAND TOOLS", "FIELD SYSTEMS"), margin(top = 12, bottom = 8))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            quickToolTile("▤", "Mod manager", "Manage installed content") { page = Page.MODS; renderPage() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) },
        )
        row1.addView(
            quickToolTile("⚙", "Game settings", "Resolution & renderer") { page = Page.SETTINGS; renderPage() },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        pageBody.addView(row1, margin(bottom = 8))
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(
            quickToolTile("⌖", "Touch controls", "HUD and input layout") { page = Page.TOUCH; renderPage() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) },
        )
        row2.addView(
            quickToolTile("⌁", "Diagnostics", "Logs and runtime status") { page = Page.DIAGNOSTICS; renderPage() },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        pageBody.addView(row2, margin(bottom = 14))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(10), dp(2), dp(6))
        }
        footer.addView(text("IRONHARBOR MOBILE", 9, R.color.launcher_muted, tracking = 0.12f), LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(text("DYNAMIC UI · ${appVersion()}", 9, R.color.launcher_muted, tracking = 0.12f))
        pageBody.addView(footer)
    }

    private fun sectionHeader(title: String, right: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(text(title, 10, R.color.launcher_text, bold = true, tracking = 0.16f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(right, 9, R.color.launcher_muted, tracking = 0.1f))
    }

    private fun theaterCard(
        badge: String,
        title: String,
        subtitle: String,
        selected: Boolean,
        artworkUri: String? = null,
        shape: String = "square",
        profileId: String = badge,
        onClick: () -> Unit,
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(72)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(
                if (selected) 0xFF21191B.toInt() else color(R.color.launcher_surface),
                if (selected) 0xFFA43B42.toInt() else color(R.color.launcher_border),
                9,
            )
            isFocusable = true
            isClickable = true
            setOnClickListener { onClick() }
        }
        if (selected) {
            card.addView(View(this).apply {
                setBackgroundColor(color(R.color.launcher_accent))
            }, LinearLayout.LayoutParams(dp(3), dp(36)).apply { rightMargin = dp(10) })
        }
        val radiusDp = if (shape == "circle") 22 else 8
        val iconFrame = FrameLayout(this).apply {
            background = rounded(0xFF282B30.toInt(), 0xFF454950.toInt(), radiusDp)
            clipToOutline = true
        }
        if (!artworkUri.isNullOrBlank()) {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(R.drawable.ic_ironharbor_emblem)
            }
            loadDeploymentArtwork(img, profileId, artworkUri)
            iconFrame.addView(img, FrameLayout.LayoutParams(-1, -1))
        } else {
            iconFrame.addView(TextView(this).apply {
                text = badge
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(0xFFD9DADD.toInt())
            }, FrameLayout.LayoutParams(-1, -1))
        }
        card.addView(iconFrame, LinearLayout.LayoutParams(dp(43), dp(43)).apply { rightMargin = dp(12) })

        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(text(title, 12, R.color.launcher_text, bold = true))
        info.addView(text(subtitle, 10, R.color.launcher_muted), margin(top = 2))
        card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(text("›", 18, R.color.launcher_muted))
        return card
    }

    private fun quickToolTile(symbol: String, title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(82)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(color(R.color.launcher_surface), color(R.color.launcher_border), 9)
            isFocusable = true
            isClickable = true
            setOnClickListener { onClick() }
        }
        tile.addView(View(this).apply {
            setBackgroundColor(0xFF8D2C32.toInt())
        }, LinearLayout.LayoutParams(dp(2), dp(46)).apply { rightMargin = dp(10) })
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(TextView(this).apply {
            text = symbol
            textSize = 15f
            setTextColor(0xFFD34A4E.toInt())
        })
        content.addView(text(title.uppercase(Locale.US), 10, R.color.launcher_text, bold = true, tracking = 0.06f), margin(top = 3))
        content.addView(text(subtitle, 9, R.color.launcher_muted), margin(top = 2))
        tile.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        return tile
    }

    private fun renderProfiles() {
        ensureDeploymentProfiles()
        val selected = deploymentProfiles.firstOrNull { it.id == activeDeploymentId } ?: deploymentProfiles.firstOrNull()
        pageBody.addView(kicker("ARTWORK & METADATA / SELECTED PROFILE"), margin(top = 4))
        pageBody.addView(text("Profile editor", 28, R.color.launcher_text, bold = true), margin(bottom = 6))
        pageBody.addView(text(
            "Customize profile name, description, mod/INI bindings, artwork image, and tile presentation.",
            12,
            R.color.launcher_muted,
        ), margin(bottom = 12))

        if (deploymentProfiles.isNotEmpty()) {
            val selectorRow = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            deploymentProfiles.forEachIndexed { idx, p ->
                val active = p.id == selected?.id
                val chip = actionButton(p.name, active) {
                    activeDeploymentId = p.id
                    saveDeploymentProfiles()
                    renderPage()
                }
                val lp = LinearLayout.LayoutParams(-2, -2)
                if (idx > 0) lp.leftMargin = dp(6)
                chips.addView(chip, lp)
            }
            selectorRow.addView(chips)
            pageBody.addView(selectorRow, margin(bottom = 12))
        }

        val panel = card()
        panel.addView(kicker("PROFILE DETAILS"))
        val nameInput = EditText(this).apply {
            setText(selected?.name ?: "Yuri's Revenge")
            hint = "Enter game or mod title"
            setTextColor(color(R.color.launcher_text))
            setHintTextColor(color(R.color.launcher_muted))
            background = rounded(0xFF101215.toInt(), 0xFF3B4047.toInt(), 7)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        panel.addView(text("Profile or mod name", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 6, bottom = 4))
        panel.addView(nameInput)

        val descInput = EditText(this).apply {
            setText(selected?.description ?: "")
            hint = "Optional custom description"
            setTextColor(color(R.color.launcher_text))
            setHintTextColor(color(R.color.launcher_muted))
            background = rounded(0xFF101215.toInt(), 0xFF3B4047.toInt(), 7)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        panel.addView(text("Description override", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 10, bottom = 4))
        panel.addView(descInput)

        val mods = listOf("Vanilla (no mod)") + modCatalog.installedMods
        val modSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, mods)
            val idx = selected?.modName?.let { m -> mods.indexOfFirst { it.equals(m, true) } } ?: 0
            setSelection(idx.coerceAtLeast(0))
        }
        panel.addView(text("Mod package", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 10, bottom = 4))
        panel.addView(modSpinner)

        val iniProfiles = LauncherIniProfile.entries
        val iniSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, iniProfiles.map { it.title })
            setSelection(iniProfiles.indexOfFirst { it.configValue == (selected?.iniProfile ?: "yr") }.coerceAtLeast(0))
        }
        panel.addView(text("INI ruleset", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 10, bottom = 4))
        panel.addView(iniSpinner)

        val aresModes = listOf("Auto", "On", "Off")
        val aresSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, aresModes)
            setSelection(aresModes.indexOf(selected?.aresMode ?: "Auto").coerceAtLeast(0))
        }
        panel.addView(text("Ares extension", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 10, bottom = 4))
        panel.addView(aresSpinner)

        val pinnedBox = CheckBox(this).apply {
            text = "Pin to Command deck"
            isChecked = selected?.pinned ?: true
            setTextColor(color(R.color.launcher_text))
        }
        panel.addView(pinnedBox, margin(top = 6))

        panel.addView(text("Artwork source", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 10, bottom = 4))
        val artButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        artButtons.addView(
            actionButton("UPLOAD IMAGE", false) {
                if (selected != null) {
                    getSharedPreferences("ironharbor_deployments", MODE_PRIVATE)
                        .edit().putString("pending_art_profile", selected.id).apply()
                    startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
                        REQUEST_PROFILE_ART,
                    )
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) },
        )
        artButtons.addView(
            actionButton("RESET ARTWORK", false) {
                if (selected != null) {
                    deploymentProfiles = deploymentProfiles.map {
                        if (it.id == selected.id) it.copy(artworkUri = null, artworkSource = "") else it
                    }
                    saveDeploymentProfiles()
                    renderPage()
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        panel.addView(artButtons)

        val urlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val urlInput = EditText(this).apply {
            hint = "https://... image URL"
            setTextColor(color(R.color.launcher_text))
            setHintTextColor(color(R.color.launcher_muted))
            background = rounded(0xFF101215.toInt(), 0xFF3B4047.toInt(), 7)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        urlRow.addView(urlInput, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        urlRow.addView(actionButton("APPLY", false) {
            val rawUrl = urlInput.text.toString().trim()
            if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) {
                Toast.makeText(this, "Enter a valid http(s) image URL.", Toast.LENGTH_SHORT).show()
                return@actionButton
            }
            if (selected != null) {
                applyProfileArtworkUrl(selected.id, rawUrl)
            }
        }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(urlRow, margin(top = 8))

        var chosenShape = selected?.artworkShape ?: "auto"
        panel.addView(text("Image presentation", 10, R.color.launcher_muted, tracking = 0.08f), margin(top = 12, bottom = 6))
        val shapeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("auto" to "Auto", "square" to "Square", "circle" to "Circle").forEachIndexed { idx, (shapeKey, shapeLabel) ->
            val isActive = chosenShape == shapeKey
            val shapeBtn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(62)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                background = rounded(
                    if (isActive) 0xFF3B2024.toInt() else 0xFF111316.toInt(),
                    if (isActive) 0xFFC0444B.toInt() else 0xFF383D44.toInt(),
                    7,
                )
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    chosenShape = shapeKey
                    if (selected != null) {
                        deploymentProfiles = deploymentProfiles.map {
                            if (it.id == selected.id) it.copy(artworkShape = shapeKey) else it
                        }
                        saveDeploymentProfiles()
                        renderPage()
                    }
                }
            }
            val swatchRadius = if (shapeKey == "circle") 14 else 3
            shapeBtn.addView(View(this).apply {
                background = rounded(0xFF8E3036.toInt(), 0xFFC15A60.toInt(), swatchRadius)
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { bottomMargin = dp(5) })
            shapeBtn.addView(text(shapeLabel, 10, if (isActive) R.color.launcher_text else R.color.launcher_muted, bold = isActive))
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            if (idx > 0) lp.leftMargin = dp(6)
            shapeRow.addView(shapeBtn, lp)
        }
        panel.addView(shapeRow)

        val previewWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val previewFrame = FrameLayout(this).apply {
            val r = if (chosenShape == "circle") 33 else 5
            background = rounded(0xFF272B30.toInt(), 0xFF4A5058.toInt(), r)
            clipToOutline = true
        }
        val previewImg = ImageView(this).apply {
            setImageBitmap(cinematicHeroBitmap())
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        selected?.artworkUri?.let { uri -> loadDeploymentArtwork(previewImg, selected.id, uri) }
        previewFrame.addView(previewImg, FrameLayout.LayoutParams(-1, -1))
        previewWrap.addView(previewFrame, LinearLayout.LayoutParams(dp(65), dp(65)).apply { rightMargin = dp(12) })
        previewWrap.addView(text(
            "${selected?.artworkSource?.ifBlank { "Default IronHarbor artwork" } ?: "Default IronHarbor artwork"}\nSaved per profile on this device.",
            11,
            R.color.launcher_muted,
        ), LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(previewWrap, margin(top = 10, bottom = 12))

        val saveRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        saveRow.addView(actionButton("SAVE PROFILE", true) {
            val cleanName = nameInput.text.toString().trim().ifEmpty { "Deployment" }.take(48)
            val chosenMod = modSpinner.selectedItemPosition.takeIf { it > 0 }?.let { mods[it] }
            val chosenIni = iniProfiles[iniSpinner.selectedItemPosition.coerceIn(iniProfiles.indices)].configValue
            val chosenAres = aresModes[aresSpinner.selectedItemPosition.coerceIn(aresModes.indices)]
            val cleanDesc = descInput.text.toString().trim().take(240)
            if (selected != null) {
                deploymentProfiles = deploymentProfiles.map {
                    if (it.id == selected.id) {
                        it.copy(
                            name = cleanName,
                            modName = chosenMod,
                            iniProfile = chosenIni,
                            aresMode = chosenAres,
                            pinned = pinnedBox.isChecked,
                            description = cleanDesc,
                            artworkShape = chosenShape,
                        )
                    } else it
                }
                activeDeploymentId = selected.id
            } else {
                val created = DeploymentProfile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = cleanName,
                    modName = chosenMod,
                    iniProfile = chosenIni,
                    aresMode = chosenAres,
                    pinned = pinnedBox.isChecked,
                    description = cleanDesc,
                    artworkShape = chosenShape,
                )
                deploymentProfiles = deploymentProfiles + created
                activeDeploymentId = created.id
            }
            saveDeploymentProfiles()
            Toast.makeText(this, "Profile artwork and metadata saved.", Toast.LENGTH_SHORT).show()
            renderPage()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })

        saveRow.addView(actionButton("ADD AS MOD PROFILE", false) {
            val cleanName = nameInput.text.toString().trim().ifEmpty { "Custom Mod" }.take(48)
            val chosenMod = modSpinner.selectedItemPosition.takeIf { it > 0 }?.let { mods[it] }
            val chosenIni = iniProfiles[iniSpinner.selectedItemPosition.coerceIn(iniProfiles.indices)].configValue
            val chosenAres = aresModes[aresSpinner.selectedItemPosition.coerceIn(aresModes.indices)]
            val cleanDesc = descInput.text.toString().trim().take(240)
            val created = DeploymentProfile(
                id = java.util.UUID.randomUUID().toString(),
                name = cleanName,
                modName = chosenMod,
                iniProfile = chosenIni,
                aresMode = chosenAres,
                pinned = true,
                artworkUri = selected?.artworkUri,
                description = cleanDesc,
                artworkShape = chosenShape,
                artworkSource = selected?.artworkSource.orEmpty(),
            )
            deploymentProfiles = deploymentProfiles + created
            activeDeploymentId = created.id
            saveDeploymentProfiles()
            Toast.makeText(this, "Added $cleanName to profiles.", Toast.LENGTH_SHORT).show()
            renderPage()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(saveRow)

        if (selected != null && deploymentProfiles.size > 1) {
            panel.addView(actionButton("DELETE SELECTED PROFILE", false) {
                deploymentProfiles = deploymentProfiles.filterNot { it.id == selected.id }
                if (activeDeploymentId == selected.id) {
                    activeDeploymentId = deploymentProfiles.firstOrNull()?.id
                }
                saveDeploymentProfiles()
                renderPage()
            }, margin(top = 8))
        }
        pageBody.addView(panel)
    }

    private fun applyProfileArtworkUrl(profileId: String, rawUrl: String) {
        Toast.makeText(this, "Fetching image…", Toast.LENGTH_SHORT).show()
        launcherIo.execute {
            runCatching {
                val conn = java.net.URL(rawUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.instanceFollowRedirects = true
                val bytes = conn.inputStream.use { it.readBytes() }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IllegalArgumentException("URL did not return a valid image")
                val dir = File(filesDir, "profile-artwork").apply { mkdirs() }
                val out = File(dir, "$profileId.jpg")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                out
            }.onSuccess { file ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    deploymentProfiles = deploymentProfiles.map {
                        if (it.id == profileId) {
                            it.copy(artworkUri = Uri.fromFile(file).toString(), artworkSource = "USER IMAGE URL")
                        } else it
                    }
                    saveDeploymentProfiles()
                    Toast.makeText(this, "Image URL applied to profile.", Toast.LENGTH_SHORT).show()
                    renderPage()
                }
            }.onFailure { err ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Toast.makeText(this, "Could not load image URL: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun ensureDeploymentProfiles() {
        if (!launcherCatalogLoaded) return
        if (deploymentProfiles.isNotEmpty()) {
            if (activeDeploymentId !in deploymentProfiles.map { it.id }) {
                activeDeploymentId = deploymentProfiles.firstOrNull {
                    it.modName == modCatalog.selectedMod && it.iniProfile == modCatalog.profile.configValue
                }?.id
                DeploymentProfiles.setActive(this, activeDeploymentId)
            }
            return
        }
        val current = DeploymentProfile(
            id = java.util.UUID.randomUUID().toString(),
            name = if (modCatalog.profile == LauncherIniProfile.RA2) "Vanilla YR · RA2" else "Vanilla YR",
            modName = modCatalog.selectedMod,
            iniProfile = modCatalog.profile.configValue,
            aresMode = if (modCatalog.selectedMod == null) "Off" else aresSetting,
            pinned = true,
        )
        val mentalOmega = modCatalog.installedMods.firstOrNull {
            it.contains("mentalomega", ignoreCase = true) || it.contains("mental omega", ignoreCase = true)
        }?.let { mod -> DeploymentProfile(
            java.util.UUID.randomUUID().toString(), "Mental Omega", mod, "auto", "Auto", true,
        ) }
        deploymentProfiles = listOfNotNull(current, mentalOmega)
        activeDeploymentId = current.id
        saveDeploymentProfiles()
    }

    private fun cinematicHeroBitmap(): Bitmap? {
        cachedHeroBitmap?.let { return it }
        val options = BitmapFactory.Options().apply {
            // A 720×480 decode already covers a compact 360 dp window at 2× density.
            // Wider windows retain the source resolution for crisp expanded layouts.
            inSampleSize = if (resources.configuration.screenWidthDp < 700) 2 else 1
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeResource(resources, R.drawable.launcher_hero_default, options) }
            .recoverCatching { BitmapFactory.decodeResource(resources, R.drawable.fleet_command_hero, options) }
            .getOrNull()
            .also { cachedHeroBitmap = it }
    }

    private fun saveDeploymentProfiles() {
        DeploymentProfiles.save(this, deploymentProfiles)
        DeploymentProfiles.setActive(this, activeDeploymentId)
    }

    private fun profileIniTitle(value: String) = runCatching {
        LauncherIniProfile.fromConfig(value).title
    }.getOrDefault("Auto-detect INI roots")

    private fun applyDeploymentProfile(profile: DeploymentProfile) {
        if (profile.modName != null && modCatalog.installedMods.none { it.equals(profile.modName, true) }) {
            Toast.makeText(this, "${profile.name}: mod folder is not installed or accessible.", Toast.LENGTH_LONG).show()
            page = Page.MODS
            renderPage()
            return
        }
        val ini = runCatching { LauncherIniProfile.fromConfig(profile.iniProfile) }.getOrElse {
            Toast.makeText(this, "This profile has an unsupported INI configuration.", Toast.LENGTH_LONG).show()
            return
        }
        applyModSelection(profile.modName, ini, deployment = profile)
    }

    private fun showDeploymentEditor(existing: DeploymentProfile?) {
        val id = existing?.id ?: java.util.UUID.randomUUID().toString()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(6))
        }
        val title = text(if (existing == null) "New deployment" else "Edit deployment", 21, R.color.launcher_text, bold = true)
        content.addView(title, margin(bottom = 8))
        val name = EditText(this).apply {
            setSingleLine(true)
            hint = "Deployment name"
            setText(existing?.name.orEmpty())
            minHeight = dp(52)
            setTextColor(color(R.color.launcher_text))
            setHintTextColor(color(R.color.launcher_muted))
            background = rounded(color(R.color.launcher_surface_alt), color(R.color.launcher_border), 12)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            contentDescription = "Deployment profile name"
        }
        content.addView(name, margin(bottom = 6))
        val modOptions = listOf("Vanilla Yuri's Revenge") + modCatalog.installedMods
        val modSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, modOptions)
            setSelection(modOptions.indexOfFirst { option ->
                if (option == "Vanilla Yuri's Revenge") existing?.modName == null
                else option.equals(existing?.modName, true)
            }.coerceAtLeast(0), false)
            contentDescription = "Deployment data mod"
        }
        content.addView(text("Data mod", 13, R.color.launcher_accent, bold = true), margin(top = 4))
        content.addView(modSpinner, margin(bottom = 4))
        val iniOptions = listOf(LauncherIniProfile.YR, LauncherIniProfile.RA2, LauncherIniProfile.AUTO, LauncherIniProfile.MO)
        val iniSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, iniOptions.map { it.title })
            setSelection(iniOptions.indexOfFirst { it.configValue == existing?.iniProfile }.coerceAtLeast(0), false)
            contentDescription = "Deployment INI profile"
        }
        content.addView(text("INI root profile", 13, R.color.launcher_accent, bold = true), margin(top = 4))
        content.addView(iniSpinner, margin(bottom = 4))
        content.addView(text("Vanilla YR can use the Red Alert 2 INI family here. This does not create a separate RA2 mod shortcut.", 12, R.color.launcher_muted), margin(bottom = 4))
        val aresOptions = listOf("Auto", "On", "Off")
        val aresSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, aresOptions)
            setSelection(aresOptions.indexOf(existing?.aresMode ?: if (modSpinner.selectedItemPosition == 0) "Off" else "Auto").coerceAtLeast(0), false)
            contentDescription = "Deployment Ares configuration"
        }
        content.addView(text("Ares configuration", 13, R.color.launcher_accent, bold = true), margin(top = 4))
        content.addView(aresSpinner, margin(bottom = 4))
        content.addView(text("Ares mode is saved per deployment. Vanilla YR always stays isolated from the shared Ares archive.", 12, R.color.launcher_muted), margin(bottom = 4))
        val pinned = CheckBox(this).apply {
            text = "Pin to home quick launch"
            isChecked = existing?.pinned ?: true
            minHeight = dp(48)
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Pin deployment to home quick launch"
        }
        content.addView(pinned)
        val scroll = ScrollView(this).apply { isFillViewport = false; addView(content) }
        val dialog = AlertDialog.Builder(this).setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save profile", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val profileName = name.text.toString().trim().take(48)
                if (profileName.isBlank()) {
                    name.error = "Enter a deployment name"
                    return@setOnClickListener
                }
                val selectedMod = modOptions.getOrNull(modSpinner.selectedItemPosition)
                    ?.takeUnless { it == "Vanilla Yuri's Revenge" }
                val iniProfile = iniOptions.getOrNull(iniSpinner.selectedItemPosition) ?: LauncherIniProfile.YR
                if (selectedMod == null && iniProfile == LauncherIniProfile.MO) {
                    Toast.makeText(this, "Mental Omega INI roots require an installed mod.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val profile = DeploymentProfile(
                    id, profileName, selectedMod, iniProfile.configValue,
                    aresOptions.getOrNull(aresSpinner.selectedItemPosition) ?: "Auto",
                    pinned.isChecked, existing?.artworkUri,
                )
                deploymentProfiles = (deploymentProfiles.filterNot { it.id == id } + profile)
                saveDeploymentProfiles()
                renderPage()
                dialog.dismiss()
            }
            dialog.window?.setLayout(
                minOf(resources.displayMetrics.widthPixels - dp(32), dp(520)),
                minOf(resources.displayMetrics.heightPixels - dp(112), dp(620)),
            )
        }
        dialog.show()
    }

    private fun requestDeploymentArtwork(profile: DeploymentProfile) {
        getSharedPreferences("ironharbor_deployments", MODE_PRIVATE).edit().putString("pending_art_profile", profile.id).apply()
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_PROFILE_ART)
    }

    private fun loadDeploymentArtwork(view: ImageView, profileId: String, rawUri: String) {
        view.tag = profileId
        launcherIo.execute {
            val bitmap = runCatching {
                val uri = Uri.parse(rawUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val sample = maxOf(1, Integer.highestOneBit(maxOf(bounds.outWidth, bounds.outHeight) / 160))
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
            if (bitmap != null) runOnUiThread {
                if (!isFinishing && view.tag == profileId) view.setImageBitmap(bitmap)
                else bitmap.recycle()
            }
        }
    }

    private fun showCommandHub() {
        val dialog = AlertDialog.Builder(this).create()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(14))
            background = rounded(color(R.color.launcher_surface), color(R.color.launcher_border), 24)
        }
        panel.addView(text("COMMAND HUB", 11, R.color.launcher_accent, bold = true, tracking = 0.14f), margin(bottom = 4))
        panel.addView(text("Choose a station", 20, R.color.launcher_text, bold = true), margin(bottom = 6))
        val diameter = minOf(resources.displayMetrics.widthPixels - dp(64), dp(344)).coerceAtLeast(dp(200))
        val orbit = FrameLayout(this).apply {
            tag = "fleet-command-orbit"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(R.color.launcher_surface_alt))
                setStroke(dp(1), color(R.color.launcher_border))
            }
        }
        val orbitCenter = diameter / 2f
        val radius = diameter * 0.34f
        val nodeSize = minOf(dp(58), diameter / 4)
        val entries = listOf(
            Triple("Play", null, R.drawable.ic_ih_play),
            Triple("Mods", Page.MODS, R.drawable.ic_ih_mods),
            Triple("Maps", Page.MAPS, R.drawable.ic_ih_maps),
            Triple("Music", Page.MUSIC, R.drawable.ic_ih_music),
            Triple("Settings", Page.SETTINGS, R.drawable.ic_ih_settings),
            Triple("Diagnostics", Page.DIAGNOSTICS, R.drawable.ic_ih_diagnostics),
            Triple("Files", Page.FILES, R.drawable.ic_ih_files),
            Triple("About", Page.ABOUT, R.drawable.ic_ih_list),
        )
        entries.forEachIndexed { index, (label, target, iconResource) ->
            val angle = -Math.PI / 2.0 + index * (Math.PI * 2.0 / entries.size)
            val centerX = orbitCenter + (Math.cos(angle) * radius).toFloat()
            val centerY = orbitCenter + (Math.sin(angle) * radius).toFloat()
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setPadding(dp(2), dp(3), dp(2), dp(3))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color(R.color.launcher_surface))
                    setStroke(dp(1), color(R.color.launcher_border))
                }
                contentDescription = if (label == "Play") "Launch game" else "Open $label"
                isFocusable = true
                isClickable = true
                addView(ImageView(this@LauncherActivity).apply {
                    setImageResource(iconResource)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setColorFilter(color(if (label == "Play") R.color.launcher_accent else R.color.launcher_text))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(text(label.uppercase(Locale.ROOT), 8, if (label == "Play") R.color.launcher_accent else R.color.launcher_text, bold = true),
                    LinearLayout.LayoutParams(-1, -2))
                setOnClickListener {
                    dialog.dismiss()
                    if (label == "Play") {
                        if (installation.ready) launchGame() else { page = Page.FILES; renderPage() }
                    } else {
                        page = target ?: Page.HOME
                        renderPage()
                    }
                }
            }
            orbit.addView(button, FrameLayout.LayoutParams(nodeSize, nodeSize, Gravity.TOP or Gravity.START).apply {
                marginStart = (centerX - nodeSize / 2f).toInt()
                topMargin = (centerY - nodeSize / 2f).toInt()
            })
        }
        val home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            contentDescription = "Open Home"
            isFocusable = true
            isClickable = true
            addView(ImageView(this@LauncherActivity).apply {
                setImageResource(R.mipmap.iron_harbor_beacon_logo)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(text("HOME", 8, R.color.launcher_text, bold = true))
            setOnClickListener {
                dialog.dismiss()
                page = Page.HOME
                renderPage()
            }
        }
        orbit.addView(home, FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER))
        panel.addView(orbit, LinearLayout.LayoutParams(diameter, diameter).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(2)
        })
        panel.addView(actionButton("CLOSE COMMAND HUB", false) { dialog.dismiss() }, margin(top = 9))
        val hubScroll = ScrollView(this).apply {
            isFillViewport = false
            addView(panel, ViewGroup.LayoutParams(-1, -2))
        }
        dialog.setView(hubScroll)
        dialog.setOnShowListener {
            val width = minOf(resources.displayMetrics.widthPixels - dp(32), dp(400))
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dialog.window?.setLayout(width, minOf(resources.displayMetrics.heightPixels - dp(96), dp(500)))
        }
        dialog.show()
    }

    private fun renderAbout() {
        pageBody.addView(kicker("INFORMATION / 09"))
        pageBody.addView(text("ABOUT IRON HARBOR", 28, R.color.launcher_text, bold = true))
        pageBody.addView(text("Fleet Command V5 brings your game, deployment profiles and tools into one native Android command deck.", 15, R.color.launcher_muted), margin(top = 6, bottom = 14))
        val about = card()
        about.addView(kicker("BUILD INFORMATION"))
        infoRow(about, "Version", appVersion())
        infoRow(about, "Engine", "VERA20K / YuriPlanet")
        infoRow(about, "Platform", "IronHarborMobile")
        infoRow(about, "License", "GPLv3")
        about.addView(text("Unofficial community fork. Not affiliated with or endorsed by Electronic Arts. Your legally obtained game files remain on this device and are never bundled with this application.", 13, R.color.launcher_muted), margin(top = 9))
        pageBody.addView(about)
    }

    private fun renderFiles() {
        renderLibrarySubNav()
        pageBody.addView(kicker("GAME LIBRARY"))
        pageBody.addView(text("Game files", 30, R.color.launcher_text, bold = true))
        pageBody.addView(text(
            "Select your game folder in place. Save, map, mod, log and config data stays in Documents/RA2Harbor.",
            14,
            R.color.launcher_muted,
        ), margin(bottom = 15))

        val storageCard = card()
        storageCard.addView(kicker("USER-MANAGED STORAGE"))
        val sharedStorage = SharedDataStorage(this)
        val storageLocation = sharedStorage.displayLocation()
        storageCard.addView(text(storageLocation, 16, R.color.launcher_text, bold = true))
        storageCard.addView(text(
            if (sharedStorage.treeUri() == null) "Game files stay in their selected source folder. Saves, maps, mods, logs and configuration use $storageLocation automatically."
            else "Game files stay in their selected source folder. Saves, maps, mods, logs and configuration use $storageLocation.",
            13,
            R.color.launcher_muted,
        ), margin(top = 6))
        storageCard.addView(actionButton("CHOOSE DOCUMENTS FOLDER", primary = false) { chooseStorageLocation() }, margin(top = 8))
        val allFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
        storageCard.addView(text(
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) "In-place engine access requires Android 11 or newer in this build. SAF-only providers cannot be passed to the Rust filesystem."
            else if (allFilesAccess) "All files access: granted. Android still protects other apps' private folders."
            else "All files access: not granted. Grant it so the engine can read game/mod folders directly and keep saves, maps, logs and configuration in Documents/RA2Harbor without private copies.",
            12,
            if (allFilesAccess) R.color.launcher_accent else R.color.launcher_muted,
        ), margin(top = 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !allFilesAccess) {
            storageCard.addView(actionButton("GRANT ALL FILES ACCESS", primary = false) {
                AlertDialog.Builder(this)
                    .setTitle("Allow access to shared storage?")
                    .setMessage("Android will open its special app-access screen. This lets VERA20K read your selected game/mod folders directly and write user data under Documents/RA2Harbor. It does not grant access to other apps? private folders. You can revoke access in Settings.")
                    .setNegativeButton("NOT NOW", null)
                    .setPositiveButton("OPEN SETTINGS") { _, _ -> openAllFilesAccessSettings() }
                    .show()
            }, margin(top = 7))
        }
        storageNote?.let { storageCard.addView(text(it, 12, R.color.launcher_muted), margin(top = 8)) }
        pageBody.addView(storageCard, margin(bottom = 12))

        val status = card()
        val ready = installation.ready
        status.addView(kicker(if (ready) "VALIDATION PASSED" else "VALIDATION NEEDED", if (ready) R.color.launcher_accent else R.color.launcher_warning))
        status.addView(text(
            if (ready) "Required engine archives are present" else "Required files not confirmed",
            18,
            R.color.launcher_text,
            bold = true,
        ))
        val shared = SharedDataStorage(this)
        val gameSource = shared.gameSourceName()
        val sharedGame = shared.activeGameFolder()
        val location = gameSource?.let { "Selected source: $it (read in place)" }
            ?: sharedGame?.let { "Documents/RA2Harbor (legacy shared data)" }
            ?: installation.configuredDirectory?.absolutePath
            ?: "No configured game folder"
        status.addView(text(location, 12, R.color.launcher_muted), margin(top = 6))
        if (!ready) {
            status.addView(text(
                if (installation.configuredDirectory == null) "Missing configuration. Import an installation to set it up."
                else "Missing: ${installation.missingArchives.joinToString()}",
                12,
                R.color.launcher_warning,
            ), margin(top = 7))
        }
        pageBody.addView(status, margin(bottom = 12))

        if (importing) {
            val progressCard = card()
            progressCard.addView(kicker("PREPARING GAME FILES"))
            progressCard.addView(text(importNote ?: "Copying game files...", 15, R.color.launcher_text))
            progressCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
            }, margin(top = 10, bottom = 8))
            progressCard.addView(actionButton("CANCEL PREPARATION", primary = false) { cancelGamePreparation() })
            pageBody.addView(progressCard, margin(bottom = 12))
        } else {
            importButton = actionButton(if (ready) "LOCATE / CHANGE GAME FOLDER" else "LOCATE GAME FILES", primary = true) {
                chooseGameFolder()
            }
            pageBody.addView(importButton, margin(bottom = 12))
            if (importNote != null) {
                pageBody.addView(text(importNote!!, 13, R.color.launcher_warning), margin(bottom = 10))
            }
        }

        val guide = card()
        guide.addView(kicker("WHAT THE CHECKER USES"))
        infoRow(guide, "Required", if (modCatalog.profile == LauncherIniProfile.RA2) "ra2.mix" else "ra2.mix and ra2md.mix")
        infoRow(guide, "Storage", "Original game folder is read in place; no game copy is made")
        infoRow(guide, "Game data", "Not bundled with this app")
        pageBody.addView(guide)
    }

    private fun renderSettings() {
        pageBody.addView(kicker("ENGINE-BACKED OPTIONS"))
        pageBody.addView(text("Game settings", 30, R.color.launcher_text, bold = true))
        pageBody.addView(text(
            "Only controls implemented by the current VERA20K engine are shown here. These Android display options do not alter simulation state.",
            14,
            R.color.launcher_muted,
        ), margin(bottom = 14))

        renderLauncherAppearance()

        val display = card()
        display.addView(kicker("DISPLAY & RENDERER"))
        val rendererValues = listOf("auto", "vulkan", "opengl")
        val rendererLabels = listOf("Automatic", "Vulkan", "OpenGL ES")
        val dataDirectory = engineDataDirectory()
        val guardState = RendererCrashGuard.readState(this)
        val stageDigest = SessionDiagnostics.latestStageDigest(this)
        ensureNativeEngineLibrary()
        val requestedRenderer = runCatching {
            nativeGetRenderer(dataDirectory.absolutePath)
        }.getOrDefault("auto")
        val visibleRenderer = if (guardState.active) {
            "opengl"
        } else {
            requestedRenderer.takeIf { it in rendererValues } ?: "auto"
        }
        display.addView(text("Game renderer (next launch)", 16, R.color.launcher_text, bold = true), margin(top = 7))
        val renderer = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@LauncherActivity,
                android.R.layout.simple_spinner_dropdown_item,
                rendererLabels,
            )
            setSelection(rendererValues.indexOf(visibleRenderer).coerceAtLeast(0))
        }
        renderer.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = rendererValues[position.coerceIn(rendererValues.indices)]
                if (selected == visibleRenderer) return
                try {
                    ensureNativeEngineLibrary()
                    RendererCrashGuard.clearOnManualRendererChange(this@LauncherActivity)
                    nativeSetRenderer(selected, dataDirectory.absolutePath)
                    Toast.makeText(
                        this@LauncherActivity,
                        "Renderer saved. It applies on the next game launch; startup diagnostics report any fallback.",
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (error: Exception) {
                    Toast.makeText(
                        this@LauncherActivity,
                        "Renderer was not changed: ${error.message ?: error.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        display.addView(renderer, margin(top = 3))
        if (guardState.active) {
            display.addView(text(
                "Crash guard active: OpenGL ES safe-mode selected (${guardState.reason}). Choose Automatic or Vulkan above to re-enable Vulkan.",
                12,
                R.color.launcher_warning,
            ), margin(top = 4))
        }
        display.addView(text(
            "Automatic uses the engine's Android default. Vulkan and OpenGL ES are explicit wgpu backends; the selected value is persisted in VERA.INI and applies on the next launch.",
            12,
            R.color.launcher_muted,
        ), margin(top = 4, bottom = 8))

        val currentResolution = ResolutionSettings.read(this)
        val presets = ResolutionSettings.Preset.entries
        display.addView(text("Resolution scaling (next launch)", 16, R.color.launcher_text, bold = true), margin(top = 8))
        val resSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@LauncherActivity,
                android.R.layout.simple_spinner_dropdown_item,
                presets.map { it.label },
            )
            setSelection(presets.indexOf(currentResolution.preset).coerceAtLeast(0))
        }
        val customBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (currentResolution.preset == ResolutionSettings.Preset.CUSTOM) View.VISIBLE else View.GONE
        }
        val customW = EditText(this).apply {
            setText(currentResolution.customWidth.toString())
            hint = "Width (px)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(color(R.color.launcher_text))
            background = rounded(0xFF101215.toInt(), 0xFF3B4047.toInt(), 7)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val customH = EditText(this).apply {
            setText(currentResolution.customHeight.toString())
            hint = "Height (px)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(color(R.color.launcher_text))
            background = rounded(0xFF101215.toInt(), 0xFF3B4047.toInt(), 7)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        customBox.addView(customW, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        customBox.addView(customH, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        customBox.addView(actionButton("APPLY", false) {
            val w = customW.text.toString().toIntOrNull() ?: currentResolution.customWidth
            val h = customH.text.toString().toIntOrNull() ?: currentResolution.customHeight
            ResolutionSettings.write(
                this@LauncherActivity,
                ResolutionSettings.Config(ResolutionSettings.Preset.CUSTOM, w, h),
            )
            Toast.makeText(this@LauncherActivity, "Custom resolution saved.", Toast.LENGTH_SHORT).show()
            renderPage()
        }, LinearLayout.LayoutParams(-2, -2))
        resSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = presets[position.coerceIn(presets.indices)]
                customBox.visibility = if (chosen == ResolutionSettings.Preset.CUSTOM) View.VISIBLE else View.GONE
                if (chosen != ResolutionSettings.read(this@LauncherActivity).preset) {
                    val existing = ResolutionSettings.read(this@LauncherActivity)
                    ResolutionSettings.write(this@LauncherActivity, existing.copy(preset = chosen))
                    Toast.makeText(this@LauncherActivity, "Resolution preset: ${chosen.label}", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        display.addView(resSpinner, margin(top = 3))
        display.addView(customBox, margin(top = 6))

        val displayPreferences = getSharedPreferences(
            ImmersiveFullscreenSettings.PREFERENCES,
            MODE_PRIVATE,
        )
        val immersiveFullscreen = CheckBox(this).apply {
            text = "Immersive fullscreen gameplay"
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Hide Android status and navigation bars during gameplay"
            isChecked = displayPreferences.getBoolean(
                ImmersiveFullscreenSettings.ENABLED,
                ImmersiveFullscreenSettings.DEFAULT_ENABLED,
            )
        }
        display.addView(immersiveFullscreen, margin(top = 7))
        display.addView(text(
            "When enabled, gameplay hides the system bars. Swipe from an edge to reveal them temporarily. The launcher and Android file picker keep their normal system bars.",
            12,
            R.color.launcher_muted,
        ), margin(top = 2, bottom = 7))
        immersiveFullscreen.setOnCheckedChangeListener { _, checked ->
            displayPreferences.edit()
                .putBoolean(ImmersiveFullscreenSettings.ENABLED, checked)
                .apply()
            Toast.makeText(
                this,
                if (checked) "Immersive fullscreen applies the next time gameplay starts"
                else "System bars will remain visible during gameplay after the next launch",
                Toast.LENGTH_SHORT,
            ).show()
        }
        infoRow(display, "Requested renderer", rendererTitle(requestedRenderer))
        infoRow(
            display,
            "Last actual renderer",
            stageDigest.initializedRenderer.ifEmpty { "Not yet recorded" },
        )
        infoRow(
            display,
            "GPU adapter",
            stageDigest.gpuAdapter.ifEmpty { "Recorded after next game launch" },
        )
        if (stageDigest.fallbackReason.isNotEmpty() || guardState.active) {
            infoRow(
                display,
                "Fallback reason",
                guardState.reason.ifEmpty { stageDigest.fallbackReason },
            )
        }
        infoRow(display, "Surface resolution", currentResolution.preset.label)
        pageBody.addView(display, margin(bottom = 12))

        val tools = card()
        tools.addView(kicker("SYSTEM & DIAGNOSTICS"))
        tools.addView(actionButton("DIAGNOSTICS & LOG EXPORT", false) { page = Page.DIAGNOSTICS; renderPage() }, margin(top = 6))
        tools.addView(actionButton("BUILD & VERSION INFO", false) { page = Page.ABOUT; renderPage() }, margin(top = 6))
        pageBody.addView(tools, margin(bottom = 12))

        val audio = card()
        audio.addView(kicker("AUDIO"))
        infoRow(audio, "Output", "Engine default; device volume controls")
        infoRow(audio, "Mixer settings", "No launcher control in this build")
        pageBody.addView(audio)
    }

    private fun renderLauncherAppearance() {
        val prefs = getSharedPreferences("ironharbor_appearance", MODE_PRIVATE)
        val appearance = card()
        appearance.addView(kicker("FLEET COMMAND APPEARANCE"))
        appearance.addView(text("Launcher theme", 18, R.color.launcher_text, bold = true))
        appearance.addView(text("Choose one of five persistent command palettes.", 12, R.color.launcher_muted), margin(top = 3, bottom = 5))
        val themes = listOf(
            "crimson" to "Crimson Command", "azure" to "Azure Strike", "amber" to "Amber Industrial",
            "midnight" to "Midnight Fleet", "arctic" to "Arctic Signal",
        )
        themes.forEach { (key, label) ->
            val chosen = selectedTheme == key
            val button = actionButton(if (chosen) "$label  /  ACTIVE" else "APPLY  /  $label", chosen) {
                selectedTheme = key
                prefs.edit().putString("theme", key).apply()
                applyLauncherSystemColors()
                renderPage()
            }
            button.contentDescription = "$label${if (chosen) ", selected" else ", apply theme"}"
            appearance.addView(button, margin(top = 5))
        }
        val reduced = CheckBox(this).apply {
            text = "Reduced motion"
            isChecked = prefs.getBoolean("reduced_motion", false)
            minHeight = dp(48)
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Disable decorative launcher transitions"
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("reduced_motion", checked).apply()
                renderPage()
            }
        }
        appearance.addView(reduced, margin(top = 6))
        appearance.addView(text("Decorative transitions only; gameplay and synchronization timing are unaffected.", 12, R.color.launcher_muted))
        val lowPower = CheckBox(this).apply {
            text = "Low-power interface effects"
            isChecked = prefs.getBoolean("low_power_ui", false)
            minHeight = dp(48)
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Reduce launcher visual effects for lower-power devices"
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("low_power_ui", checked).apply()
                renderPage()
            }
        }
        appearance.addView(lowPower)
        appearance.addView(text("Keeps the cinematic art static and reduces transitions while preserving launcher controls.", 12, R.color.launcher_muted))
        appearance.addView(actionButton("TOUCH GESTURES & FLOATING HUD", false) {
            page = Page.TOUCH
            renderPage()
        }, margin(top = 8))
        pageBody.addView(appearance, margin(bottom = 12))
    }

    private fun applyLauncherSystemColors() {
        window.statusBarColor = color(R.color.launcher_background)
        window.navigationBarColor = color(R.color.launcher_background)
        window.decorView.setBackgroundColor(color(R.color.launcher_background))
    }
    private fun renderTouch() {
        val controlPrefs = getSharedPreferences(TouchHudSettings.PREFS, MODE_PRIVATE)
        val hudCard = card()
        hudCard.addView(kicker("FLOATING COMMAND HUD"))
        hudCard.addView(text("RA2YRPORT-inspired floating controls", 19, R.color.launcher_text, bold = true))
        hudCard.addView(text("Customize from the in-game EDIT button or arrange controls in this preview. EDIT and HIDE/SHOW can also be moved. Tap an empty C1-C10 to assign the current selection, tap a filled group to select it, and hold to add selected units or clear the group when nothing is selected.", 14, R.color.launcher_muted), margin(top = 6, bottom = 8))
        val enabled = CheckBox(this).apply {
            text = "Show floating HUD in touch and mixed modes"
            setTextColor(color(R.color.launcher_text))
            isChecked = controlPrefs.getBoolean(TouchHudSettings.HUD_ENABLED, true)
        }
        hudCard.addView(enabled)
        hudCard.addView(actionButton("CUSTOMIZE AND ARRANGE BUTTONS", primary = true) {
            showTouchHudEditor()
        }, margin(top = 8))
        hudCard.addView(actionButton("REMAP ACTION KEYS", primary = false) {
            chooseTouchHudKey()
        }, margin(top = 7))
        enabled.setOnCheckedChangeListener { _, checked ->
            controlPrefs.edit().putBoolean(TouchHudSettings.HUD_ENABLED, checked).apply()
        }
        pageBody.addView(hudCard, margin(bottom = 12))

        pageBody.addView(kicker("INPUT PROFILE"))
        pageBody.addView(text("Touch controls", 30, R.color.launcher_text, bold = true))
        pageBody.addView(text("VERA20K keeps its native touch-to-input mapper. These gestures feed the existing mouse and camera controls without changing simulation rules.", 14, R.color.launcher_muted), margin(bottom = 14))
        val gestures = card()
        gestures.addView(kicker("SUPPORTED GESTURES"))
        infoRow(gestures, "Tap", "Select or activate")
        infoRow(gestures, "Quick drag", "Camera pan during a match")
        infoRow(gestures, "Hold, then drag", "Box selection")
        infoRow(gestures, "Two-finger drag", "Camera pan")
        infoRow(gestures, "Pinch", "Presentation zoom")
        infoRow(gestures, "Two-finger tap", "Context / cancel action")
        pageBody.addView(gestures, margin(bottom = 12))

        val inputModeCard = card()
        inputModeCard.addView(kicker("INPUT DEVICE MODE"))
        inputModeCard.addView(text("Choose how game input is accepted", 19, R.color.launcher_text, bold = true))
        inputModeCard.addView(text("Touch-only keeps screen gestures and the floating HUD. Mixed accepts both touch and external devices. External-only disables touch gestures and the HUD. This takes effect when the game is next launched.", 13, R.color.launcher_muted), margin(top = 6, bottom = 7))
        val modes = listOf("Touch only", "Touch + mouse / keyboard", "Mouse + keyboard only")
        val modeValues = listOf(TouchHudSettings.MODE_TOUCH, TouchHudSettings.MODE_MIXED, TouchHudSettings.MODE_EXTERNAL)
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, modes)
            setSelection(modeValues.indexOf(TouchHudSettings.parseControlMode(
                controlPrefs.getString(TouchHudSettings.CONTROL_MODE, null),
            )).coerceAtLeast(0))
        }
        mode.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                controlPrefs.edit().putString(TouchHudSettings.CONTROL_MODE, modeValues[position]).apply()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        inputModeCard.addView(mode)
        pageBody.addView(inputModeCard, margin(bottom = 12))

        val layout = card()
        layout.addView(kicker("MOVE AVAILABLE GAME UI"))
        layout.addView(text("Edit Layout", 19, R.color.launcher_text, bold = true))
        layout.addView(text(
            "In a match, open Options > Interface > Edit Layout. Drag supported panels and layout-added buttons, then choose Save. Reset restores the current game's default layout.",
            14,
            R.color.launcher_muted,
        ), margin(top = 7))
        layout.addView(text("The floating command HUD has its own in-game EDIT button; drag every HUD control, including EDIT and HIDE/SHOW, there or use the preview above.", 13, R.color.launcher_muted), margin(top = 9))
        pageBody.addView(layout)
    }

    private fun showTouchHudEditor() {
        val prefs = getSharedPreferences(TouchHudSettings.PREFS, MODE_PRIVATE)
        val visible = TouchHudSettings.parseVisible(
            prefs.getString(TouchHudSettings.HUD_VISIBLE, null),
            prefs.contains(TouchHudSettings.HUD_VISIBLE),
        ).toMutableSet()
        val choices = TouchHudSettings.buttons
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(4))
        }
        root.addView(text("Choose visible controls, assign them to Always / Set 1 / Set 2, then switch sets from the in-game HUD. Drag, resize, and transfer your setup when needed.", 13, R.color.launcher_muted), margin(bottom = 8))
        val checkboxes = mutableListOf<Pair<String, CheckBox>>()
        val controlSets = TouchHudSettings.parseControlSets(prefs.getString(TouchHudSettings.HUD_CONTROL_SETS, null)).toMutableMap()
        val sizes = TouchHudSettings.parseSizes(prefs.getString(TouchHudSettings.HUD_SIZES, null)).toMutableMap()
        val buttonOpacities = TouchHudSettings.parseButtonOpacities(
            prefs.getString(TouchHudSettings.HUD_BUTTON_OPACITIES, null),
        ).toMutableMap()
        val buttonLabels = TouchHudSettings.parseButtonLabels(
            prefs.getString(TouchHudSettings.HUD_BUTTON_LABELS, null),
        ).toMutableMap()
        val positions = TouchHudSettings.parsePositions(prefs.getString(TouchHudSettings.HUD_POSITIONS, null)).toMutableMap()
        var positionedLayout = prefs.getInt(TouchHudSettings.HUD_LAYOUT, TouchHudSettings.LAYOUT_FREE)
        var positionedDock = prefs.getInt(TouchHudSettings.HUD_DOCK, 0)
        val sizeOptions = listOf(70, 85, 100, 115, 130, 150)
        choices.forEach { action ->
            val check = CheckBox(this).apply {
                val bound = prefs.contains("key_${action.id}") || action.defaultKeyCode != KeyEvent.KEYCODE_UNKNOWN
                text = if (bound) action.label else "${action.label}   /   assign an existing game key first"
                setTextColor(color(R.color.launcher_text))
                isChecked = action.id in visible
            }
            check.setOnCheckedChangeListener { _, checked ->
                if (checked) visible.add(action.id) else visible.remove(action.id)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (action.groupNumber == null && action.id !in TouchHudSettings.setSelectorButtons.map { it.id }) {
                val setSpinner = Spinner(this).apply {
                    adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Always", "Set 1", "Set 2"))
                    setSelection((controlSets[action.id] ?: 0).coerceIn(0, 2))
                }
                setSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        controlSets[action.id] = position
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
                row.addView(setSpinner, LinearLayout.LayoutParams(dp(112), ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val sizeSpinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, sizeOptions.map { "$it%" })
                val currentSize = sizes[action.id] ?: 100
                setSelection(sizeOptions.indexOf(currentSize).takeIf { it >= 0 } ?: 2)
            }
            sizeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    sizes[action.id] = sizeOptions[position]
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
            row.addView(sizeSpinner, LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(row)
            checkboxes += action.id to check
        }
        fun seekRow(title: String, initial: Int, min: Int, max: Int, onLabel: (Int) -> String): Pair<SeekBar, TextView> {
            val label = text(onLabel(initial), 13, R.color.launcher_text)
            root.addView(label, margin(top = 7))
            val seek = SeekBar(this).apply {
                this.max = max - min
                progress = initial.coerceIn(min, max) - min
                contentDescription = title
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    label.text = onLabel(min + progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
            root.addView(seek)
            return seek to label
        }
        val scale = seekRow("Global HUD size", TouchHudSettings.clampScale(prefs.getInt(TouchHudSettings.HUD_SCALE, 100)), 70, 150) { "Global button size  /  $it%" }.first
        val opacity = seekRow("HUD opacity", TouchHudSettings.clampOpacity(prefs.getInt(TouchHudSettings.HUD_OPACITY, 88)), 30, 100) { "Button opacity  /  $it%" }.first
        root.addView(text("Layout preset", 13, R.color.launcher_text), margin(top = 8))
        val layoutNames = listOf("Free / saved layout", "Two-thumb layout", "Yuri controls layout")
        val layout = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, layoutNames)
            setSelection(prefs.getInt(TouchHudSettings.HUD_LAYOUT, TouchHudSettings.LAYOUT_FREE).coerceIn(0, layoutNames.lastIndex))
        }
        root.addView(layout)
        root.addView(text("Button dock", 13, R.color.launcher_text), margin(top = 5))
        val dock = Spinner(this).apply {
            adapter = ArrayAdapter(this@LauncherActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Bottom left", "Left edge", "Bottom right"))
            setSelection(prefs.getInt(TouchHudSettings.HUD_DOCK, 0).coerceIn(0, 2))
        }
        root.addView(dock)
        root.addView(text("A preset resets button positions to its starting arrangement. Place them on the launcher preview before saving.", 12, R.color.launcher_muted), margin(top = 3, bottom = 5))
        root.addView(actionButton("DRAG AND SIZE BUTTONS IN PREVIEW", primary = true) {
            val previewVisible = visible.toMutableSet()
            val previewPositions = positions.toMutableMap()
            val previewSizes = sizes.toMutableMap()
            val previewOpacities = buttonOpacities.toMutableMap()
            val previewLabels = buttonLabels.toMutableMap()
            val layoutChanged = positionedLayout != layout.selectedItemPosition || positionedDock != dock.selectedItemPosition
            if (layoutChanged) previewPositions.clear()
            TouchHudLayoutEditor(this).show(
                previewVisible,
                previewPositions,
                previewSizes,
                controlSets.toMap(),
                layout.selectedItemPosition,
                dock.selectedItemPosition,
                scale.progress + 70,
                opacity.progress + 30,
                previewOpacities,
                previewLabels,
            ) {
                visible.clear()
                visible.addAll(previewVisible)
                positions.clear()
                positions.putAll(previewPositions)
                sizes.clear()
                sizes.putAll(previewSizes)
                buttonOpacities.clear()
                buttonOpacities.putAll(previewOpacities)
                buttonLabels.clear()
                buttonLabels.putAll(previewLabels)
                positionedLayout = layout.selectedItemPosition
                positionedDock = dock.selectedItemPosition
                checkboxes.forEach { (id, check) -> check.isChecked = id in visible }
            }
        }, margin(top = 7, bottom = 6))
        val backupButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val export = Button(this).apply {
            text = "Export HUD"
            isAllCaps = false
            minHeight = dp(48)
            compoundDrawablePadding = dp(8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                getDrawable(R.drawable.ic_ih_download)?.mutate()?.apply { setTint(color(R.color.launcher_accent)) },
                null, null, null,
            )
        }
        val import = Button(this).apply {
            text = "Import HUD"
            isAllCaps = false
            minHeight = dp(48)
            compoundDrawablePadding = dp(8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                getDrawable(R.drawable.ic_ih_files)?.mutate()?.apply { setTint(color(R.color.launcher_accent)) },
                null, null, null,
            )
        }
        backupButtons.addView(export, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        backupButtons.addView(import, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(backupButtons)
        export.setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "IronHarbor-HUD-Layout.ihhud")
            }, REQUEST_EXPORT_HUD)
        }
        import.setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, REQUEST_IMPORT_HUD)
        }
        val scroll = ScrollView(this).apply { addView(root) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Customize floating HUD")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save HUD", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = checkboxes.filter { it.second.isChecked }.mapTo(linkedSetOf()) { it.first }
                val previousLayout = prefs.getInt(TouchHudSettings.HUD_LAYOUT, TouchHudSettings.LAYOUT_FREE)
                val previousDock = prefs.getInt(TouchHudSettings.HUD_DOCK, 0)
                if ((previousLayout != layout.selectedItemPosition || previousDock != dock.selectedItemPosition) &&
                    (positionedLayout != layout.selectedItemPosition || positionedDock != dock.selectedItemPosition)
                ) {
                    positions.clear()
                }
                val edit = prefs.edit()
                    .putString(TouchHudSettings.HUD_VISIBLE, TouchHudSettings.encodeVisible(selected))
                    .putString(TouchHudSettings.HUD_CONTROL_SETS, TouchHudSettings.encodeControlSets(controlSets))
                    .putString(TouchHudSettings.HUD_SIZES, TouchHudSettings.encodeSizes(sizes))
                    .putString(TouchHudSettings.HUD_BUTTON_OPACITIES, TouchHudSettings.encodeButtonOpacities(buttonOpacities))
                    .putString(TouchHudSettings.HUD_BUTTON_LABELS, TouchHudSettings.encodeButtonLabels(buttonLabels))
                    .putString(TouchHudSettings.HUD_POSITIONS, TouchHudSettings.encodePositions(positions))
                    .putInt(TouchHudSettings.HUD_SCALE, TouchHudSettings.clampScale(scale.progress + 70))
                    .putInt(TouchHudSettings.HUD_OPACITY, TouchHudSettings.clampOpacity(opacity.progress + 30))
                    .putInt(TouchHudSettings.HUD_LAYOUT, layout.selectedItemPosition)
                    .putInt(TouchHudSettings.HUD_DOCK, dock.selectedItemPosition)
                    .putBoolean(TouchHudSettings.HUD_ENABLED, true)
                edit.apply()
                dialog.dismiss()
                Toast.makeText(this, "HUD settings saved. They apply the next time you start a match.", Toast.LENGTH_LONG).show()
            }
        }
        dialog.show()
    }

    private fun chooseTouchHudKey() {
        val actions = TouchHudSettings.remappableActions
        AlertDialog.Builder(this)
            .setTitle("Choose command to remap")
            .setItems(actions.map { it.label }.toTypedArray()) { _, which -> captureTouchHudKey(actions[which].id) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exportHudLayout(uri: Uri) {
        val prefs = getSharedPreferences(TouchHudSettings.PREFS, MODE_PRIVATE)
        val payload = TouchHudSettings.encodeLayoutBackup(
            TouchHudSettings.parseVisible(prefs.getString(TouchHudSettings.HUD_VISIBLE, null), prefs.contains(TouchHudSettings.HUD_VISIBLE)),
            TouchHudSettings.parsePositions(prefs.getString(TouchHudSettings.HUD_POSITIONS, null)),
            TouchHudSettings.parseSizes(prefs.getString(TouchHudSettings.HUD_SIZES, null)),
            prefs.getInt(TouchHudSettings.HUD_SCALE, 100),
            prefs.getInt(TouchHudSettings.HUD_OPACITY, 88),
            prefs.getInt(TouchHudSettings.HUD_LAYOUT, TouchHudSettings.LAYOUT_FREE),
            TouchHudSettings.remappableActions.mapNotNull { action ->
                if (prefs.contains("key_${action.id}")) action.id to prefs.getInt("key_${action.id}", 0) else null
            }.toMap(),
            TouchHudSettings.parseControlSets(prefs.getString(TouchHudSettings.HUD_CONTROL_SETS, null)),
            prefs.getInt(TouchHudSettings.HUD_DOCK, 0),
            prefs.getInt(TouchHudSettings.HUD_ACTIVE_SET, 1),
            prefs.getBoolean(TouchHudSettings.HUD_HIDDEN, false),
            TouchHudSettings.parseButtonOpacities(prefs.getString(TouchHudSettings.HUD_BUTTON_OPACITIES, null)),
            TouchHudSettings.parseButtonLabels(prefs.getString(TouchHudSettings.HUD_BUTTON_LABELS, null)),
        )
        runCatching { (contentResolver.openOutputStream(uri, "wt") ?: error("Selected document could not be opened")).bufferedWriter().use { it.write(payload) } }
            .onSuccess { Toast.makeText(this, "HUD layout exported.", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Could not export HUD layout: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun importHudLayout(uri: Uri) {
        val payload = runCatching {
            val input = contentResolver.openInputStream(uri) ?: error("Selected document could not be opened")
            input.bufferedReader().use { reader ->
                val content = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (content.length + count > 65536) error("HUD layout file is larger than 64 KB")
                    content.append(buffer, 0, count)
                }
                content.toString()
            }
        }.getOrElse {
            Toast.makeText(this, "Could not read HUD layout: ${it.message}", Toast.LENGTH_LONG).show()
            return
        }
        val imported = TouchHudSettings.decodeLayoutBackup(payload)
        if (imported == null) {
            Toast.makeText(this, "That file is not a supported Iron Harbor HUD layout.", Toast.LENGTH_LONG).show()
            return
        }
        val edit = getSharedPreferences(TouchHudSettings.PREFS, MODE_PRIVATE).edit()
            .putString(TouchHudSettings.HUD_VISIBLE, TouchHudSettings.encodeVisible(imported.visible))
            .putString(TouchHudSettings.HUD_CONTROL_SETS, TouchHudSettings.encodeControlSets(imported.controlSets))
            .putString(TouchHudSettings.HUD_POSITIONS, TouchHudSettings.encodePositions(imported.positions))
            .putString(TouchHudSettings.HUD_SIZES, TouchHudSettings.encodeSizes(imported.sizes))
            .putString(TouchHudSettings.HUD_BUTTON_OPACITIES, TouchHudSettings.encodeButtonOpacities(imported.buttonOpacities))
            .putString(TouchHudSettings.HUD_BUTTON_LABELS, TouchHudSettings.encodeButtonLabels(imported.buttonLabels))
            .putInt(TouchHudSettings.HUD_SCALE, imported.scale)
            .putInt(TouchHudSettings.HUD_OPACITY, imported.opacity)
            .putInt(TouchHudSettings.HUD_LAYOUT, imported.layout)
            .putInt(TouchHudSettings.HUD_DOCK, imported.dock)
            .putInt(TouchHudSettings.HUD_ACTIVE_SET, imported.activeSet)
            .putBoolean(TouchHudSettings.HUD_HIDDEN, imported.hidden)
            .putBoolean(TouchHudSettings.HUD_ENABLED, true)
        TouchHudSettings.remappableActions.forEach { edit.remove("key_${it.id}") }
        imported.keyBindings.forEach { (id, keyCode) -> edit.putInt("key_$id", keyCode) }
        edit.apply()
        Toast.makeText(this, "HUD layout imported. It applies when the next match starts.", Toast.LENGTH_LONG).show()
    }

    private fun captureTouchHudKey(id: String) {
        val prefs = getSharedPreferences(TouchHudSettings.PREFS, MODE_PRIVATE)
        val action = TouchHudSettings.buttons.first { it.id == id }
        val code = prefs.getInt("key_$id", action.defaultKeyCode)
        val prompt = TextView(this).apply {
            val currentKey = if (code == KeyEvent.KEYCODE_UNKNOWN) "Not bound" else KeyEvent.keyCodeToString(code)
            text = "Current key: $currentKey\n\nTap this panel, then press the physical keyboard key already assigned to ${action.label} in the game. The HUD sends that key through VERA20K's existing engine input path."
            textSize = 16f
            setTextColor(color(R.color.launcher_text))
            setPadding(dp(24), dp(24), dp(24), dp(24))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_UNKNOWN) return@setOnKeyListener false
                if ((event.source and android.view.InputDevice.SOURCE_KEYBOARD) != android.view.InputDevice.SOURCE_KEYBOARD) return@setOnKeyListener true
                prefs.edit().putInt("key_$id", keyCode).apply()
                Toast.makeText(this@LauncherActivity, "${action.label} bound to ${KeyEvent.keyCodeToString(keyCode)}", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Bind ${action.label}")
            .setView(prompt)
            .setPositiveButton("Done", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener { prompt.requestFocus() }
        dialog.show()
    }

    private fun renderMods() {
        renderLibrarySubNav()
        pageBody.addView(kicker("CONTENT PROFILES"))
        pageBody.addView(text("Mods", 30, R.color.launcher_text, bold = true))
        renderDeploymentProfiles()
        val current = card()
        current.addView(kicker("ENGINE CONFIGURATION"))
        if (applyingModSelection) {
            current.addView(ProgressBar(this).apply { isIndeterminate = true }, margin(top = 6))
            current.addView(text("Applying the latest selection in the background…", 13, R.color.launcher_muted), margin(top = 4))
        }
        current.addView(text(
            "Next launch: ${modCatalog.selectedMod ?: "Vanilla Yuri's Revenge"}",
            16,
            R.color.launcher_text,
            bold = true,
        ))
        current.addView(text(
            "INI profile: ${modCatalog.profile.title}",
            14,
            R.color.launcher_muted,
        ), margin(top = 5))
        current.addView(text(
            "Selections are saved through the engine config writer and read when the game process starts. They do not replace resources in an active match.",
            13,
            R.color.launcher_muted,
        ), margin(top = 8))
        if (!installation.ready) {
            current.addView(text(
                "Locate and validate a game installation before changing the active mod or INI profile.",
                13,
                R.color.launcher_warning,
            ), margin(top = 8))
        }
        if (modCatalog.profile == LauncherIniProfile.AUTO) {
            current.addView(text(
                "Auto uses the mod.ini resource declarations when present, then the engine's automatic INI-root rules.",
                13,
                R.color.launcher_muted,
            ), margin(top = 8))
        }
        if (modCatalog.profile == LauncherIniProfile.MO) {
            current.addView(text(
                "Mental Omega selects the MO roots and archive family from its mod identity. Explicit [Files] and [Archives] entries in mod.ini override corresponding defaults. Engine archive indexing happens once during game startup.",
                13,
                R.color.launcher_muted,
            ), margin(top = 8))
        }
        if (modCatalog.configError != null) {
            current.addView(text(
                "Cannot read config.toml: ${modCatalog.configError}",
                13,
                R.color.launcher_warning,
            ), margin(top = 8))
        }
        if (!modCatalog.containsSelectedMod()) {
            current.addView(text(
                "The configured mod folder is missing. Select Vanilla or an installed folder to repair the choice.",
                13,
                R.color.launcher_warning,
            ), margin(top = 8))
        }
        pageBody.addView(current, margin(bottom = 12))

        val profiles = card()
        profiles.addView(kicker("SUPPORTED INI ROOT PROFILES"))
        val availableProfiles = buildList {
            add(LauncherIniProfile.RA2)
            add(LauncherIniProfile.YR)
            if (modCatalog.selectedMod != null) add(LauncherIniProfile.MO)
            add(LauncherIniProfile.AUTO)
        }
        availableProfiles.forEach { profile ->
            profiles.addView(actionButton(
                if (modCatalog.profile == profile) "  ${profile.title.uppercase()}   /   SELECTED" else profile.title.uppercase(),
                primary = modCatalog.profile == profile,
            ) { applyModSelection(modCatalog.selectedMod, profile) }, margin(top = 7))
        }
        if (modCatalog.profile == LauncherIniProfile.CUSTOM) {
            profiles.addView(text(
                "Custom is already selected in engine config. Editing its INI roots in the launcher is not supported yet.",
                13,
                R.color.launcher_warning,
            ), margin(top = 8))
        }
        pageBody.addView(profiles, margin(bottom = 12))

        val installed = card()
        installed.addView(kicker("INSTALLED DATA MODS"))
        installed.addView(actionButton(
            if (modImporting) "IMPORTING MOD..." else "IMPORT MOD FOLDER",
            primary = false,
        ) { if (!modImporting) chooseModFolder() }, margin(top = 7))
        if (modImporting) installed.addView(text(
            "Validating the selected folder in place. The source files are not copied or moved.",
            13, R.color.launcher_muted,
        ), margin(top = 7))
        installed.addView(text(
            "Select a mod folder from local shared storage. Mods under Documents/RA2Harbor/Mods are discovered automatically; other selected folders can be used in place. The launcher does not duplicate mod files. DLL or executable patches are not run by VERA20K.",
            13,
            R.color.launcher_muted,
        ), margin(top = 8))
        installed.addView(actionButton(
            if (modCatalog.selectedMod == null) "  VANILLA YURI'S REVENGE   /   SELECTED" else "USE VANILLA YURI'S REVENGE",
            primary = modCatalog.selectedMod == null,
        ) { applyModSelection(null, null) }, margin(top = 10))
        if (sharedModCatalogLoading) installed.addView(text("Checking Documents/RA2Harbor/Mods for new or nested mod folders...", 13, R.color.launcher_muted), margin(top = 8))
        if (modCatalog.installedMods.isEmpty() && !sharedModCatalogLoading) {
            installed.addView(text("No mod folders found under Documents/RA2Harbor/Mods.", 13, R.color.launcher_muted), margin(top = 8))
        }
        modCatalog.installedMods.forEach { folder ->
            val folderLabel = File(folder).name.takeIf { it.isNotBlank() } ?: folder
            installed.addView(text(folderLabel, 15, R.color.launcher_text, bold = true), margin(top = 13))
            installed.addView(actionButton(
                if (folder.equals(modCatalog.selectedMod, ignoreCase = true)) "  SELECTED FOR NEXT LAUNCH" else "USE THIS MOD",
                primary = folder.equals(modCatalog.selectedMod, ignoreCase = true),
            ) { applyModSelection(folder, null) }, margin(top = 5))
        }
        pageBody.addView(installed)

        val ares = card()
        ares.addView(kicker("SHARED ARES SUPPORT"))
        ares.addView(text("One archive folder for selected mods", 18, R.color.launcher_text, bold = true))
        val archive = File(engineDataDirectory(), "Mods/AresSupport/ares.mix")
        ares.addView(text(
            if (archive.isFile) "ares.mix is ready  /  ${archive.length() / 1024} KB" else "No ares.mix installed",
            14,
            if (archive.isFile) R.color.launcher_accent else R.color.launcher_muted,
        ), margin(top = 5))
        ares.addView(text(
            "Add an optional shared Ares archive under Documents/RA2Harbor/Mods/AresSupport. It is used only for a selected mod; that mod's own ares.mix takes priority. Vanilla Yuri's Revenge ignores it.",
            13,
            R.color.launcher_muted,
        ), margin(top = 8))
        ares.addView(actionButton("IMPORT ARES.MIX", primary = false) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, REQUEST_PICK_ARES)
        }, margin(top = 8))
        ares.addView(actionButton(
            if (downloadingAres) "DOWNLOADING OFFICIAL ARES..." else "DOWNLOAD / UPDATE OFFICIAL ARES ARCHIVE",
            primary = false,
        ) { if (!downloadingAres) downloadOfficialAresArchive() }, margin(top = 6))
        if (modCatalog.selectedMod == null) {
            ares.addView(text("Select a mod to enable Ares controls. Vanilla stays isolated.", 13, R.color.launcher_muted), margin(top = 8))
        } else {
            ares.addView(text("Ares mode: $aresSetting  /  saved for the next game launch", 14, R.color.launcher_text, bold = true), margin(top = 9))
            listOf("Auto", "On", "Off").forEach { setting ->
                ares.addView(actionButton(
                    if (aresSetting.equals(setting, ignoreCase = true)) "  ARES $setting   /   SELECTED" else "ARES $setting",
                    primary = aresSetting.equals(setting, ignoreCase = true),
                ) { applyAresSetting(setting) }, margin(top = 6))
            }
            ares.addView(text("Auto loads the shared archive when it exists. Off disables Ares for this mod. Changes apply on the next launch, before resources and INIs load.", 12, R.color.launcher_muted), margin(top = 7))
        }
        pageBody.addView(ares, margin(top = 12))
        modSelectionNote?.let { note ->
            pageBody.addView(text(note, 13, R.color.launcher_muted), margin(top = 10))
        }
        modImportNote?.let { note ->
            pageBody.addView(text(note, 13, R.color.launcher_muted), margin(top = 8))
        }
    }

    private fun renderDeploymentProfiles() {
        val panel = card()
        panel.addView(kicker("01 / SAVED CONFIGURATIONS"))
        panel.addView(text("Deployment orders", 19, R.color.launcher_text, bold = true))
        panel.addView(text("Each profile remembers its mod, INI roots and Ares mode independently. Pin orders to the home deck for one-tap selection.", 12, R.color.launcher_muted), margin(top = 4, bottom = 7))
        panel.addView(actionButton("+ NEW DEPLOYMENT PROFILE", false) { showDeploymentEditor(null) }, margin(bottom = 5))
        deploymentProfiles.forEachIndexed { index, profile ->
            val entry = card().apply { setPadding(dp(12), dp(10), dp(12), dp(10)) }
            val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val nameBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            nameBlock.addView(text(profile.name, 16, R.color.launcher_text, bold = true))
            nameBlock.addView(text(
                "${profile.modName?.let { File(it).name } ?: "Vanilla YR"}  ·  ${profileIniTitle(profile.iniProfile)}  ·  Ares ${profile.aresMode}${if (profile.pinned) "  ·  Pinned" else ""}",
                11, R.color.launcher_muted,
            ), margin(top = 2))
            heading.addView(nameBlock, LinearLayout.LayoutParams(0, -2, 1f))
            val artwork = ImageView(this).apply {
                setImageResource(if (profile.modName?.contains("mental", true) == true) R.drawable.profile_mental_omega else R.drawable.profile_vanilla_yr)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "${profile.name} icon"
                clipToOutline = true
                background = rounded(color(R.color.launcher_surface_alt), color(R.color.launcher_border), 32)
                profile.artworkUri?.let { loadDeploymentArtwork(this, profile.id, it) }
            }
            heading.addView(artwork, LinearLayout.LayoutParams(dp(48), dp(48)))
            entry.addView(heading)
            val primaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            primaryRow.addView(actionButton(if (profile.id == activeDeploymentId) "SELECTED" else "USE ORDER", profile.id == activeDeploymentId) {
                applyDeploymentProfile(profile)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5); topMargin = dp(7) })
            primaryRow.addView(actionButton("EDIT", false) { showDeploymentEditor(profile) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5); topMargin = dp(7) })
            entry.addView(primaryRow)
            val secondaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            secondaryRow.addView(actionButton(if (profile.pinned) "UNPIN" else "PIN", false) {
                deploymentProfiles = deploymentProfiles.map { if (it.id == profile.id) it.copy(pinned = !it.pinned) else it }
                saveDeploymentProfiles(); renderPage()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5); topMargin = dp(5) })
            secondaryRow.addView(actionButton("MOD ART", false) { requestDeploymentArtwork(profile) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5); rightMargin = dp(5); topMargin = dp(5) })
            secondaryRow.addView(actionButton("DELETE", false) {
                AlertDialog.Builder(this)
                    .setTitle("Delete ${profile.name}?")
                    .setMessage("This removes only the saved deployment profile. Installed game and mod files will stay in place.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        deploymentProfiles = deploymentProfiles.filterNot { it.id == profile.id }
                        if (activeDeploymentId == profile.id) {
                            activeDeploymentId = deploymentProfiles.firstOrNull {
                                it.modName == modCatalog.selectedMod && it.iniProfile == modCatalog.profile.configValue
                            }?.id
                        }
                        saveDeploymentProfiles()
                        renderPage()
                    }.show()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5); topMargin = dp(5) })
            entry.addView(secondaryRow)
            panel.addView(entry, margin(top = if (index == 0) 8 else 7))
        }
        pageBody.addView(panel, margin(bottom = 12))
    }

    private fun renderMaps() {
        renderLibrarySubNav()
        pageBody.addView(kicker("CUSTOM SCENARIOS"))
        pageBody.addView(text("Maps", 30, R.color.launcher_text, bold = true))
        pageBody.addView(text(
            "Add your own map files. The engine scans this folder in Choose Map after the game and active mod folders.",
            14,
            R.color.launcher_muted,
        ), margin(bottom = 14))

        ensureNativeEngineLibrary()
        val location = runCatching { File(nativeMapsDirectory(engineDataDirectory().absolutePath)).canonicalFile }
        val mapDirectory = location.getOrNull()
        val card = card()
        card.addView(kicker("ENGINE MAP LIBRARY"))
        card.addView(text(mapDirectory?.absolutePath ?: "Engine map folder unavailable", 12, R.color.launcher_muted))
        card.addView(text("Editable folder: Documents/RA2Harbor/Maps", 12, R.color.launcher_accent), margin(top = 6))
        modMapStagingNote?.let { note ->
            card.addView(text(note, 13, R.color.launcher_muted), margin(top = 6))
        }
        if (mapDirectory == null) {
            card.addView(text(
                "The current config.toml could not be resolved. Fix the engine configuration before importing maps.",
                13,
                R.color.launcher_warning,
            ), margin(top = 8))
        } else {
            val maps = mapDirectory.listFiles()?.filter { file ->
                file.isFile && file.extension.lowercase(Locale.ROOT) in setOf("mmx", "yro", "map", "mpr", "yrm")
            }?.sortedBy { it.name.lowercase(Locale.ROOT) }.orEmpty()
            card.addView(text("${maps.size} map file${if (maps.size == 1) "" else "s"} available", 15, R.color.launcher_text, bold = true), margin(top = 8))
            if (maps.isEmpty()) {
                card.addView(text("No custom maps imported yet.", 13, R.color.launcher_muted), margin(top = 5))
            } else {
                maps.forEach { file ->
                    card.addView(text(file.name, 14, R.color.launcher_text), margin(top = 7))
                }
            }
        }
        pageBody.addView(card, margin(bottom = 12))

        renderActiveModMaps()

        if (mapImporting) {
            val progress = card()
            progress.addView(kicker("IMPORT IN PROGRESS"))
            progress.addView(text("Imported $mapCopiedCount map file${if (mapCopiedCount == 1) "" else "s"}...", 14, R.color.launcher_text))
            progress.addView(ProgressBar(this).apply { isIndeterminate = true }, margin(top = 9, bottom = 8))
            progress.addView(actionButton("CANCEL MAP IMPORT", primary = false) {
                MapImportJob.cancelActive()
                mapImportNote = "Cancelling after the current file; completed imports will remain available."
                renderPage()
            })
            pageBody.addView(progress, margin(bottom = 12))
        } else if (mapDirectory != null) {
            pageBody.addView(actionButton("ADD CUSTOM MAPS", primary = true) {
                chooseMaps()
            }, margin(bottom = 10))
        }
        pageBody.addView(text(
            "Supported engine formats: .mmx, .yro, .map, .mpr, and .yrm. Existing files are never replaced; name conflicts receive a numbered filename. Game map assets are not included.",
            12,
            R.color.launcher_muted,
        ))
        mapImportNote?.let { note ->
            pageBody.addView(text(note, 13, R.color.launcher_muted), margin(top = 10))
        }
    }

    /** Show the selected mod's source map tree and explain its temporary engine copies. */
    private fun renderMusic() {
        if (!musicCatalogLoaded && !musicScanning) refreshMusicCatalog()
        renderLibrarySubNav()
        pageBody.addView(kicker("GLOBAL SOUNDTRACK LIBRARY"))
        pageBody.addView(text("Music", 30, R.color.launcher_text, bold = true))
        pageBody.addView(text(
            "Your library is shared by Yuri's Revenge and supported mods. Soundtrack modes affect random in-match music; named menu, loading, campaign, and credits themes continue to come from the active game's or mod's theme INIs and archives.",
            14,
            R.color.launcher_muted,
        ), margin(bottom = 14))

        val library = card()
        library.addView(kicker("PERSONAL MUSIC"))
        library.addView(text("Documents/RA2Harbor/musics", 14, R.color.launcher_accent, bold = true))
        library.addView(text("${musicFiles.size} audio file${if (musicFiles.size == 1) "" else "s"}  /  $musicNowPlaying", 13, R.color.launcher_muted), margin(top = 7))
        if (musicScanning || musicBusy) {
            library.addView(ProgressBar(this).apply { isIndeterminate = true }, margin(top = 8))
        }
        val packs = LauncherMusicLibraryRules.packNames(musicFiles)
        library.addView(text("Soundtrack mode  /  ${musicMode.title}", 13, R.color.launcher_text, bold = true), margin(top = 11))
        val modeSpinner = Spinner(this)
        modeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, LauncherMusicMode.entries.map { it.title })
        modeSpinner.setSelection(LauncherMusicMode.entries.indexOf(musicMode).coerceAtLeast(0), false)
        modeSpinner.isEnabled = !musicBusy && !musicScanning
        modeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = LauncherMusicMode.entries.getOrNull(position) ?: LauncherMusicMode.ORIGINAL
                if (selected != musicMode) applyMusicMode(selected, selectedMusicPack)
            }
        }
        library.addView(modeSpinner, margin(top = 3))
        library.addView(text(musicMode.description, 12, R.color.launcher_muted), margin(top = 3, bottom = 4))
        if (musicMode == LauncherMusicMode.PACK) {
            if (packs.isEmpty()) {
                library.addView(text("Import a soundtrack folder before selecting Pack mode.", 12, R.color.launcher_warning), margin(top = 5))
            } else {
                val packSpinner = Spinner(this)
                packSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, packs)
                val selected = packs.indexOfFirst { it.equals(selectedMusicPack, true) }.coerceAtLeast(0)
                packSpinner.setSelection(selected, false)
                packSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val pack = packs.getOrNull(position) ?: return
                        if (!pack.equals(selectedMusicPack, true)) applyMusicMode(LauncherMusicMode.PACK, pack)
                    }
                }
                library.addView(text("Selected pack", 12, R.color.launcher_muted), margin(top = 6))
                library.addView(packSpinner)
            }
        }
        library.addView(actionButton("IMPORT SONGS", primary = true) { chooseMusicFiles() }, margin(top = 10))
        library.addView(actionButton("IMPORT SOUNDTRACK FOLDER", primary = false) { chooseMusicFolder() }, margin(top = 7))
        library.addView(actionButton("STOP PREVIEW", primary = false) { stopMusicPreview() }, margin(top = 7))
        musicStatusView = musicNote?.let { text(it, 12, R.color.launcher_muted) }
        musicStatusView?.let { library.addView(it, margin(top = 8)) }
        pageBody.addView(library, margin(bottom = 12))

        val tracks = card()
        tracks.addView(kicker("IMPORTED TRACKS"))
        if (musicScanning) tracks.addView(text("Reading the shared library…", 13, R.color.launcher_muted))
        else if (musicFiles.isEmpty()) tracks.addView(text("No imported tracks yet. The original game and mod soundtracks remain available.", 13, R.color.launcher_muted))
        else musicFiles.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(9), 0, dp(8))
            }
            row.addView(text(file.displayName, 14, R.color.launcher_text, bold = true))
            row.addView(text("${file.relativePath}  /  ${formatMusicSize(file.size)}", 11, R.color.launcher_muted), margin(top = 2))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(actionButton("PREVIEW", false) { previewMusic(file) }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(actionButton("REMOVE", false) {
                AlertDialog.Builder(this@LauncherActivity)
                    .setTitle("Remove this track?")
                    .setMessage("${file.relativePath} will be removed from Documents/RA2Harbor/musics. This does not delete the original source file.")
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("REMOVE") { _, _ -> removeMusic(file) }
                    .show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(actions, margin(top = 6))
            tracks.addView(row)
            if (file != musicFiles.last()) tracks.addView(View(this).apply { setBackgroundColor(color(R.color.launcher_border)) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        tracks.addView(actionButton("REFRESH MUSIC LIBRARY", false) { musicCatalogLoaded = false; renderPage() }, margin(top = 10))
        pageBody.addView(tracks)
    }

    private fun refreshMusicCatalog() {
        if (musicScanning) return
        val generation = ++musicScanGeneration
        musicScanning = true
        launcherIo.execute {
            val storage = SharedDataStorage(this)
            val result = runCatching { storage.listMusicFiles() }
            val settings = runCatching { storage.readMusicSettings() }.getOrDefault("Original" to null)
            runOnUiThread {
                if (generation != musicScanGeneration || isFinishing || isDestroyed) return@runOnUiThread
                musicScanning = false
                musicCatalogLoaded = true
                result.onSuccess { musicFiles = it }
                    .onFailure { musicNote = "Cannot read the shared music folder: ${it.message ?: it.javaClass.simpleName}" }
                musicMode = LauncherMusicMode.fromStored(settings.first)
                selectedMusicPack = settings.second
                if (page == Page.MUSIC) renderPage()
            }
        }
    }

    private fun chooseMusicFiles() {
        if (!ensureSharedStorage()) return
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/octet-stream"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }, REQUEST_PICK_MUSIC_FILES)
    }

    private fun chooseMusicFolder() {
        if (!ensureSharedStorage()) return
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_PICK_MUSIC_FOLDER)
    }

    private fun importMusicFiles(uris: List<Uri>) {
        page = Page.MUSIC
        musicBusy = true
        musicNote = "Importing selected audio files without overwriting the library…"
        renderPage()
        launcherIo.execute {
            val result = runCatching {
                SharedDataStorage(this).importMusicDocuments(uris) { completed ->
                    if (completed == 1 || completed % 4 == 0 || completed == uris.size) runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        musicNote = "Importing songs: $completed/${uris.size} files checked…"
                        musicStatusView?.text = musicNote
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                musicBusy = false
                musicCatalogLoaded = false
                result.onSuccess { summary ->
                    musicNote = "Imported ${summary.imported}; skipped ${summary.duplicates} duplicate${if (summary.duplicates == 1) "" else "s"}; ignored ${summary.unsupported} unsupported file${if (summary.unsupported == 1) "" else "s"}."
                }.onFailure { error -> musicNote = "Music import stopped safely: ${error.message ?: error.javaClass.simpleName}" }
                renderPage()
            }
        }
    }

    private fun importMusicFolder(tree: Uri) {
        page = Page.MUSIC
        musicBusy = true
        musicNote = "Scanning the selected folder for audio tracks…"
        renderPage()
        launcherIo.execute {
            val result = runCatching {
                SharedDataStorage(this).importMusicFolder(tree) { scanned ->
                    if (scanned == 1 || scanned % 8 == 0) runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        musicNote = "Scanning soundtrack folder: $scanned files checked…"
                        musicStatusView?.text = musicNote
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                musicBusy = false
                musicCatalogLoaded = false
                result.onSuccess { summary ->
                    musicNote = "Imported ${summary.imported} track${if (summary.imported == 1) "" else "s"}; skipped ${summary.duplicates} duplicate${if (summary.duplicates == 1) "" else "s"}; ignored ${summary.unsupported} unsupported file${if (summary.unsupported == 1) "" else "s"}."
                }.onFailure { error -> musicNote = "Soundtrack folder import failed safely: ${error.message ?: error.javaClass.simpleName}" }
                renderPage()
            }
        }
    }

    private fun applyMusicMode(mode: LauncherMusicMode, pack: String?) {
        if (mode == LauncherMusicMode.PACK && pack.isNullOrBlank()) {
            musicNote = "Import or select a soundtrack pack first."
            renderPage()
            return
        }
        val previousMode = musicMode
        val previousPack = selectedMusicPack
        musicMode = mode
        selectedMusicPack = pack
        musicBusy = true
        musicNote = "Saving soundtrack selection for the next game launch…"
        renderPage()
        launcherIo.execute {
            val result = runCatching { SharedDataStorage(this).writeMusicSettings(mode.storedValue, pack) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                musicBusy = false
                musicNote = result.fold(
                    { "${mode.title} saved. It takes effect when the game next starts." },
                    { "Soundtrack selection was not saved: ${it.message ?: it.javaClass.simpleName}" },
                )
                if (result.isFailure) {
                    musicMode = previousMode
                    selectedMusicPack = previousPack
                    musicCatalogLoaded = false
                }
                renderPage()
            }
        }
    }

    private fun previewMusic(file: SharedMusicFile) {
        stopMusicPreview()
        val generation = musicPreviewGeneration
        val player = MediaPlayer()
        musicPreview = player
        previewingMusicPath = file.relativePath
        musicNowPlaying = "Loading preview: ${file.displayName}"
        player.setOnPreparedListener {
            if (generation != musicPreviewGeneration || musicPreview !== it || isFinishing || isDestroyed) return@setOnPreparedListener
            it.start()
            musicNowPlaying = "Playing preview: ${file.displayName}"
            launcherIo.execute {
                val metadata = readMusicMetadata(file)
                runOnUiThread {
                    if (generation != musicPreviewGeneration || isFinishing || isDestroyed) return@runOnUiThread
                    musicNowPlaying = "Preview: $metadata"
                    if (page == Page.MUSIC) renderPage()
                }
            }
            if (page == Page.MUSIC) renderPage()
        }
        player.setOnCompletionListener {
            if (generation != musicPreviewGeneration || musicPreview !== it) return@setOnCompletionListener
            stopMusicPreview()
            musicNowPlaying = "Preview finished"
            if (page == Page.MUSIC) renderPage()
        }
        player.setOnErrorListener { _, _, _ ->
            if (generation != musicPreviewGeneration || musicPreview !== player) return@setOnErrorListener true
            stopMusicPreview()
            musicNowPlaying = "Preview could not decode this file on Android"
            if (page == Page.MUSIC) renderPage()
            true
        }
        runCatching {
            if (file.filePath != null) player.setDataSource(file.filePath)
            else player.setDataSource(this, file.uri ?: throw IOException("Track URI is unavailable"))
            player.prepareAsync()
        }.onFailure {
            stopMusicPreview()
            musicNowPlaying = "Preview failed: ${it.message ?: it.javaClass.simpleName}"
            if (page == Page.MUSIC) renderPage()
        }
        if (page == Page.MUSIC) renderPage()
    }

    private fun readMusicMetadata(file: SharedMusicFile): String {
        val retriever = MediaMetadataRetriever()
        return try {
            if (file.filePath != null) retriever.setDataSource(file.filePath)
            else retriever.setDataSource(this, file.uri ?: return file.displayName)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().ifBlank { file.displayName }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val time = duration?.let { "${it / 60_000}:${((it / 1_000) % 60).toString().padStart(2, '0')}" }
            listOfNotNull(title, artist.takeIf { it.isNotBlank() }, time).joinToString("  /  ")
        } catch (_: Exception) {
            file.displayName
        } finally { runCatching { retriever.release() } }
    }

    private fun removeMusic(file: SharedMusicFile) {
        val modeAtRemoval = musicMode
        val packAtRemoval = selectedMusicPack
        musicBusy = true
        musicNote = "Removing the selected shared copy…"
        renderPage()
        launcherIo.execute {
            val result = runCatching {
                val storage = SharedDataStorage(this)
                if (modeAtRemoval == LauncherMusicMode.PACK && !packAtRemoval.isNullOrBlank()) {
                    val packRemains = storage.listMusicFiles().any {
                        LauncherMusicLibraryRules.belongsToPack(it.relativePath, packAtRemoval) &&
                            !it.relativePath.equals(file.relativePath, ignoreCase = true)
                    }
                    if (packRemains) {
                        storage.deleteMusic(file.relativePath)
                        true
                    } else {
                        // Stop referencing an empty pack before removing its last
                        // file. If removal fails, restore the previous selection.
                        storage.writeMusicSettings(LauncherMusicMode.ORIGINAL.storedValue, null)
                        try {
                            storage.deleteMusic(file.relativePath)
                        } catch (removeError: Exception) {
                            val rollback = runCatching {
                                storage.writeMusicSettings(modeAtRemoval.storedValue, packAtRemoval)
                            }.exceptionOrNull()
                            if (rollback != null) {
                                removeError.addSuppressed(rollback)
                                throw IOException(
                                    "Track removal failed and the previous soundtrack selection could not be restored: ${rollback.message}",
                                    removeError,
                                )
                            }
                            throw removeError
                        }
                        false
                    }
                } else {
                    storage.deleteMusic(file.relativePath)
                    null
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (previewingMusicPath == file.relativePath) stopMusicPreview()
                musicBusy = false
                musicCatalogLoaded = false
                if (result.getOrNull() == false) {
                    musicMode = LauncherMusicMode.ORIGINAL
                    selectedMusicPack = null
                }
                musicNote = result.fold(
                    { packRemains ->
                        if (packRemains == false) "Removed ${file.displayName}. Its empty selected pack was cleared; original source files were not changed."
                        else "Removed ${file.displayName}. Original source files were not changed."
                    },
                    { "Cannot remove track: ${it.message ?: it.javaClass.simpleName}" },
                )
                renderPage()
            }
        }
    }

    private fun stopMusicPreview() {
        musicPreviewGeneration++
        musicPreview?.let { player -> runCatching { player.stop() }; runCatching { player.release() } }
        musicPreview = null
        previewingMusicPath = null
        if (musicNowPlaying.startsWith("Loading preview:") || musicNowPlaying.contains("Preview")) {
            musicNowPlaying = "Preview stopped"
        }
    }

    private fun formatMusicSize(size: Long): String = when {
        size < 0 -> "size unavailable"
        size < 1_048_576 -> "${size / 1024} KB"
        else -> "%.1f MB".format(size / 1_048_576.0)
    }

    private fun renderActiveModMaps() {
        val selected = modCatalog.selectedMod
        val card = card()
        card.addView(kicker("ACTIVE MOD MAPS"))
        if (selected == null) {
            card.addView(text("Vanilla Yuri's Revenge is selected. Select a mod to view its map files.", 13, R.color.launcher_muted))
            pageBody.addView(card, margin(bottom = 12))
            return
        }

        card.addView(text(selected, 14, R.color.launcher_accent, bold = true))
        val root = selectedModDirectory(selected)
        if (root == null) {
            card.addView(text("The selected mod folder is not currently accessible. Its files were not copied.", 13, R.color.launcher_warning), margin(top = 6))
            pageBody.addView(card, margin(bottom = 12))
            return
        }
        val key = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
        if (modMapScanKey != key || modMapScanLoading) {
            card.addView(text(if (modMapScanLoading) "Scanning the mod folder in place..." else "Map list is being refreshed...", 13, R.color.launcher_muted), margin(top = 6))
            scheduleModMapScan(root, key)
        } else if (modMapScanResult.isEmpty()) {
            card.addView(text("No supported loose map files were found in this mod folder.", 13, R.color.launcher_muted), margin(top = 6))
        } else {
            val groups = modMapScanResult.groupingBy { it.group }.eachCount().toSortedMap(String.CASE_INSENSITIVE_ORDER)
            val engineMaps = modMapScanResult.count { File(it.relativePath).extension.lowercase(Locale.ROOT) in setOf("map", "yrm", "mpr") }
            card.addView(text(
                "$engineMaps engine map${if (engineMaps == 1) "" else "s"} are mirrored temporarily into Documents/RA2Harbor/Maps. The original mod files stay in place; unselecting the mod removes only unchanged Iron Harbor copies.",
                13,
                R.color.launcher_muted,
            ), margin(top = 6))
            groups.forEach { (group, count) ->
                card.addView(text("$group  ·  $count", 12, R.color.launcher_text), margin(top = 5))
            }
            card.addView(actionButton("VIEW MOD MAPS", primary = false) {
                showModMapList(selected, modMapScanResult)
            }, margin(top = 10))
        }
        card.addView(actionButton("REFRESH MOD MAP LIST", primary = false) {
            modMapScanKey = null
            modMapScanResult = emptyList()
            renderPage()
        }, margin(top = 8))
        pageBody.addView(card, margin(bottom = 12))
    }

    private fun selectedModDirectory(selected: String): File? {
        val data = engineDataDirectory()
        val candidates = buildList {
            add(File(selected))
            add(File(data, selected))
            add(File(File(data, "Mods"), selected))
            SharedDataStorage(this@LauncherActivity).externalModPath()?.let { add(File(it)) }
        }
        return candidates.firstNotNullOfOrNull { candidate ->
            runCatching { candidate.canonicalFile.takeIf { it.isDirectory } }.getOrNull()
        }
    }

    private fun scheduleModMapScan(root: File, key: String) {
        if (modMapScanLoading && modMapScanKey == key) return
        val generation = ++modMapScanGeneration
        modMapScanKey = key
        modMapScanLoading = true
        Thread({
            val maps = LauncherModMapCatalog.scan(root)
            runOnUiThread {
                if (generation != modMapScanGeneration || isFinishing || isDestroyed) return@runOnUiThread
                modMapScanLoading = false
                modMapScanResult = maps
                if (page == Page.MAPS) renderPage()
            }
        }, "ironharbor-mod-map-scan").start()
    }

    private fun showModMapList(modName: String, maps: List<LauncherModMapCatalog.MapFile>) {
        val list = ListView(this).apply {
            adapter = ArrayAdapter(
                this@LauncherActivity,
                android.R.layout.simple_list_item_1,
                maps.map { "${it.group}  /  ${it.title}\n${it.relativePath}" },
            )
            divider = null
            setOnItemClickListener { _, _, position, _ ->
                Toast.makeText(this@LauncherActivity, "Map stays at ${maps[position].relativePath} in $modName.", Toast.LENGTH_LONG).show()
            }
        }
        AlertDialog.Builder(this)
            .setTitle("$modName maps (${maps.size})")
            .setView(list)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun chooseMaps() {
        if (!ensureSharedStorage()) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(intent, REQUEST_PICK_MAPS)
    }

    private fun importMaps(uris: List<Uri>) {
        val job = MapImportJob.begin()
        if (job == null) {
            mapImportNote = "Another custom map import is already running."
            renderPage()
            return
        }
        page = Page.MAPS
        mapImporting = true
        mapCopiedCount = 0
        mapImportNote = "Preparing selected map files..."
        renderPage()
        Thread({
            ensureNativeEngineLibrary()
            var result: String
            var completedCount = 0
            try {
                val sources = uris.map { uri ->
                    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }?.takeIf { it.isNotBlank() } ?: throw IOException("The selected provider did not supply a filename")
                    MapImportJob.Source(name) { destination ->
                        job.checkCancelled()
                        contentResolver.openInputStream(uri)?.use { input ->
                            destination.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    job.checkCancelled()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                            }
                        } ?: throw IOException("Cannot read $name")
                    }
                }
                val dataDirectory = requireSharedDataDirectory()
                val mapsDirectory = File(nativeMapsDirectory(dataDirectory.absolutePath))
                val imported = job.run(mapsDirectory, sources) { count ->
                    completedCount = count
                    runOnUiThread {
                        mapCopiedCount = count
                        if (page == Page.MAPS) renderPage()
                    }
                }
                result = "Imported ${imported.size} map file${if (imported.size == 1) "" else "s"} into Documents/RA2Harbor/Maps. The engine reads maps from this folder directly."
            } catch (_: MapImportJob.Cancelled) {
                result = "Map import cancelled. $completedCount completed file${if (completedCount == 1) " remains" else "s remain"}; existing files were not replaced."
            } catch (error: Throwable) {
                Log.e("IronHarborImport", "Custom map import failed", error)
                result = "Map import stopped: ${error.message ?: error.javaClass.simpleName}. $completedCount completed file${if (completedCount == 1) " remains" else "s remain"}."
            } finally {
                job.close()
            }
            runOnUiThread {
                mapImporting = false
                mapImportNote = result
                renderPage()
            }
        }, "vera20k-map-import").start()
    }

    private fun renderDiagnostics() {
        pageBody.addView(kicker("DEVICE & ENGINE"))
        pageBody.addView(text("Diagnostics", 30, R.color.launcher_text, bold = true))
        val activityManager = getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memory)
        val device = card()
        device.addView(kicker("COMPATIBILITY SNAPSHOT"))
        infoRow(device, "Device", "${Build.MANUFACTURER} ${Build.MODEL}")
        infoRow(device, "Android", "${Build.VERSION.RELEASE}  /  API ${Build.VERSION.SDK_INT}")
        infoRow(device, "ABI", Build.SUPPORTED_ABIS.joinToString())
        ensureNativeEngineLibrary()
        infoRow(device, "Requested renderer", rendererTitle(runCatching {
            nativeGetRenderer(engineDataDirectory().absolutePath)
        }.getOrDefault("auto")))
        val recordedGpu = SessionDiagnostics.latestEngineGpuAdapter(this)
        infoRow(device, "Actual adapter", recordedGpu.ifEmpty { "See the engine startup log for adapter and fallback" })
        infoRow(device, "Memory", "${memory.availMem / (1024 * 1024)} MB available  /  native heap ${Debug.getNativeHeapAllocatedSize() / (1024 * 1024)} MB")
        infoRow(device, "Session logs", "${SessionDiagnostics.sharedLocationDescription()} (retained per session, up to ${SessionLogStore.MAX_SESSIONS} files / ${SessionLogStore.MAX_TOTAL_BYTES / (1024 * 1024)} MiB)")
        infoRow(device, "Performance profile", "In-game Options > Performance Stats shows frame/tick rate, CPU phases, core load and GPU timing")
        val preflight = File(engineDataDirectory(), "Logs/launcher-preflight-latest.txt")
        infoRow(device, "File/launch timing", if (preflight.isFile) preflight.readLines().take(5).joinToString("  /  ") else "Recorded after the next Play preflight")
        infoRow(device, "FPS comparison", "Use the in-game CPU/GPU overlay and matching workloads; the diagnostics ZIP does not yet record live frame samples")
        infoRow(device, "Log export", "Full retained engine logs and crash report in a ZIP")
        val automaticDiagnostics = CheckBox(this).apply {
            text = "Automatic startup diagnostics"
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Capture and overwrite the startup diagnostic report when the launcher opens or returns from gameplay"
            isChecked = StartupDiagnostics.autoCaptureEnabled(this@LauncherActivity)
            setOnCheckedChangeListener { _, enabled ->
                StartupDiagnostics.setAutoCaptureEnabled(this@LauncherActivity, enabled)
                Toast.makeText(
                    this@LauncherActivity,
                    if (enabled) "Automatic startup diagnostics enabled" else "Automatic startup diagnostics disabled",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        device.addView(automaticDiagnostics, margin(top = 8, bottom = 2))
        device.addView(text(
            "${StartupDiagnostics.locationDescription(this)}. When enabled, the same file is overwritten on launcher start and after gameplay. Disabling this stops those automatic snapshots; engine logs, manual ZIP export, and crash reports remain available.",
            12,
            R.color.launcher_muted,
        ), margin(bottom = 8))
        val performanceCsv = CheckBox(this).apply {
            text = "Record performance CSV"
            setTextColor(color(R.color.launcher_text))
            contentDescription = "Opt in to per-frame performance CSV recording for the next game session"
            isChecked = PerformanceCsvSettings.isEnabled(this@LauncherActivity)
            setOnCheckedChangeListener { _, enabled ->
                runCatching {
                    PerformanceCsvSettings.setEnabled(this@LauncherActivity, engineDataDirectory(), enabled)
                }.onSuccess {
                    Toast.makeText(
                        this@LauncherActivity,
                        if (enabled) "Performance CSV recording enabled for the next game session"
                        else "Performance CSV recording disabled",
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure { error ->
                    android.util.Log.w("IronHarborLauncher", "Could not save performance CSV preference", error)
                    Toast.makeText(this@LauncherActivity, "Could not save CSV setting: ${error.message}", Toast.LENGTH_LONG).show()
                    renderPage()
                }
            }
        }
        device.addView(performanceCsv, margin(top = 4, bottom = 2))
        device.addView(text(
            "Off by default. In builds with the performance recorder, this opts into per-frame CSV logging for the next game session. Exports include only that session's CSV; older captures are never attached.",
            12,
            R.color.launcher_muted,
        ), margin(bottom = 8))
        pageBody.addView(device, margin(bottom = 12))
        pageBody.addView(actionButton("SHARE AUTOMATIC STARTUP LOG", primary = false) {
            StartupDiagnostics.shareLatest(this)
        }.apply { isEnabled = Build.VERSION.SDK_INT >= 29 })
        pageBody.addView(actionButton(
            if (exportingDiagnostics) "PREPARING DIAGNOSTICS ZIP..." else "EXPORT FULL DIAGNOSTICS ZIP",
            primary = false,
        ) {
            shareDiagnostics(memory)
        }.apply { isEnabled = !exportingDiagnostics })
    }

    private fun shareDiagnostics(memory: ActivityManager.MemoryInfo) {
        if (exportingDiagnostics) return
        ensureNativeEngineLibrary()
        val report = buildString {
            appendLine("Iron Harbor Mobile diagnostics (based on YuriPlanet VERA20K)")
            appendLine("Version: ${appVersion()}")
            appendLine("Android version code: ${packageManager.getPackageInfo(packageName, 0).longVersionCode}")
            appendLine("Git source commit: ${getString(R.string.app_source_sha)}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Requested renderer: ${rendererTitle(runCatching { nativeGetRenderer(engineDataDirectory().absolutePath) }.getOrDefault("auto"))}")
            val recordedGpu = SessionDiagnostics.latestEngineGpuAdapter(this@LauncherActivity)
            appendLine("Actual renderer: ${recordedGpu.ifEmpty { "inspect the engine startup log for adapter and fallback" }}")
            appendLine("Session logs mirror: ${SessionDiagnostics.sharedLocationDescription()}")
            appendLine("Available memory: ${memory.availMem / (1024 * 1024)} MB")
            appendLine("Native heap: ${Debug.getNativeHeapAllocatedSize() / (1024 * 1024)} MB")
            appendLine("Performance CSV process working_set_mb is RSS on Android (resident pages), not PSS or GPU allocation; peak_working_set_mb is peak RSS.")
            appendLine("Performance CSV recording preference: ${if (PerformanceCsvSettings.isEnabled(this@LauncherActivity)) "enabled for the next session" else "disabled"}.")
            appendLine("Installation configured: ${installation.configuredDirectory?.absolutePath ?: "no"}")
            appendLine("Engine logs: ${File(engineDataDirectory(), "Logs").absolutePath}")
            val preflight = File(engineDataDirectory(), "Logs/launcher-preflight-latest.txt")
            if (preflight.isFile) {
                appendLine("Last game-file/mod preflight timings:")
                appendLine(preflight.readText().take(16_384))
            } else {
                appendLine("No launcher preflight timing has been recorded yet.")
            }
            appendLine("The attached ZIP includes the current-session performance CSV only when recording is enabled, current engine logs, retained crash/ANR details when available, a bounded startup diagnostic report, and recent app-UID logcat.")
            appendLine("The logcat capture cannot include system-wide logs or guarantee that entries remain available.")
            appendLine("No game assets are included in this report.")
        }
        exportingDiagnostics = true
        renderPage()
        Toast.makeText(this, "Preparing the full diagnostics ZIP...", Toast.LENGTH_SHORT).show()
        Thread({
            try {
                val logcat = AndroidLogcatCapture.capture(android.os.Process.myUid(), cacheDir)
                val startupDiagnostics = StartupDiagnostics.readLatest(this)
                val bundle = DiagnosticLogArchive.create(
                    engineDataDirectory(),
                    cacheDir,
                    report,
                    logcat,
                    startupDiagnostics,
                    SessionDiagnostics.sessionDirectory(filesDir),
                )
                val uri = Uri.Builder()
                    .scheme("content")
                    .authority("$packageName.diagnostics")
                    .appendPath("diagnostics")
                    .appendPath(bundle.file.name)
                    .build()
                runOnUiThread {
                    exportingDiagnostics = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (page == Page.DIAGNOSTICS) renderPage()
                    if (bundle.logFileCount == 0 && !bundle.crashReportIncluded) {
                        Toast.makeText(this, "No saved engine logs yet; the ZIP contains the device summary.", Toast.LENGTH_LONG).show()
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_SUBJECT, "Iron Harbor Mobile full diagnostics")
                        putExtra(Intent.EXTRA_TEXT, report)
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newUri(contentResolver, bundle.file.name, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(send, "Share full diagnostics")
                    chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(chooser)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    exportingDiagnostics = false
                    if (!isFinishing && !isDestroyed) {
                        if (page == Page.DIAGNOSTICS) renderPage()
                        Toast.makeText(this, "Could not export diagnostics: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, "diagnostic-log-export").start()
    }

    private fun refreshInstallation() {
        val data = engineDataDirectory()
        val generation = installationRefreshGeneration.incrementAndGet()
        val extraMods = sharedModNames.toList()
        launcherIo.execute {
            if (generation != installationRefreshGeneration.get()) return@execute
            val scanStarted = SystemClock.elapsedRealtime()
            SessionDiagnostics.beginStage("launcher_asset_and_mod_discovery", data.name)
            val result = runCatching {
                ensureNativeEngineLibrary()
                Triple(
                    LauncherInstallation.read(data),
                    readModCatalog(data, extraMods),
                    runCatching { nativeGetAresSetting(data.absolutePath) }.getOrDefault("Auto"),
                )
            }
            val scanElapsed = SystemClock.elapsedRealtime() - scanStarted
            result.fold(
                onSuccess = { (nextInstallation, nextMods, _) ->
                    SessionDiagnostics.endStage(
                        "launcher_asset_and_mod_discovery",
                        true,
                        scanElapsed,
                        "configured=${nextInstallation.configuredDirectory != null} selectedMod=${nextMods.selectedMod ?: "Vanilla"}",
                    )
                },
                onFailure = { error ->
                    SessionDiagnostics.endStage(
                        "launcher_asset_and_mod_discovery",
                        false,
                        scanElapsed,
                        error.message ?: error.javaClass.simpleName,
                    )
                },
            )
            runOnUiThread {
                if (generation != installationRefreshGeneration.get() || isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { (nextInstallation, nextMods, nextAresSetting) ->
                    installation = nextInstallation
                    modCatalog = nextMods
                    aresSetting = nextAresSetting
                }.onFailure { error ->
                    Log.e("IronHarborLauncher", "Could not refresh installation and mod selection", error)
                    modCatalog = modCatalog.copy(configError = error.message ?: "Could not read launcher settings")
                }
                launcherCatalogLoaded = true
                renderPage()
            }
        }
    }

    private fun engineDataDirectory(): File = SharedDataStorage(this).directRootPath()
        ?: rememberedEngineDataRoot()
        ?: filesDir

    private fun rememberedEngineDataRoot(): File? = LauncherDataRootPointer.read(filesDir)

    private fun readModCatalog(directory: File, additionalMods: List<String> = sharedModNames): LauncherModCatalog {
        val externalMod = SharedDataStorage(this).externalModPath()
        return LauncherModCatalog.read(directory)
            .withAdditionalMods(additionalMods + listOfNotNull(externalMod))
    }

    private fun requireSharedDataDirectory(): File = SharedDataStorage(this).directRootPath()
        ?: throw IOException(
            rememberedEngineDataRoot()?.let { "Access to the selected shared data folder was revoked: ${it.absolutePath}. Restore access or choose that folder again; existing data was not moved." }
                ?: "Grant Android All files access to use Documents/RA2Harbor."
        )

    /** Point NativeActivity at the same public data directory the launcher edits. */
    private fun updateEngineDataRoot() {
        val rootStarted = SystemClock.elapsedRealtime()
        SessionDiagnostics.beginStage("filesystem_and_data_root_discovery", "launcher data root")
        val pointer = File(filesDir, "launcher-data-root.txt")
        val target = SharedDataStorage(this).directRootPath()
        if (target == null) {
            if (pointer.isFile) {
                val selected = rememberedEngineDataRoot()?.absolutePath ?: "the selected shared folder"
                storageNote = "Android access to $selected is unavailable. Existing files and the saved folder selection were preserved; restore All files access or choose the folder again."
                SessionDiagnostics.endStage(
                    "filesystem_and_data_root_discovery",
                    false,
                    SystemClock.elapsedRealtime() - rootStarted,
                    "shared root unavailable ($selected)",
                )
            } else {
                SessionDiagnostics.endStage(
                    "filesystem_and_data_root_discovery",
                    true,
                    SystemClock.elapsedRealtime() - rootStarted,
                    "app-private storage (${filesDir.name})",
                )
            }
            return
        }
        runCatching {
            migratePrivateUserData(target)
            LauncherDataRootPointer.publish(filesDir, target)
        }.onSuccess {
            SessionDiagnostics.endStage(
                "filesystem_and_data_root_discovery",
                true,
                SystemClock.elapsedRealtime() - rootStarted,
                "shared root (${target.name})",
            )
        }.onFailure { error ->
            storageNote = "Shared data folder is not ready: ${error.message ?: error.javaClass.simpleName}"
            SessionDiagnostics.endStage(
                "filesystem_and_data_root_discovery",
                false,
                SystemClock.elapsedRealtime() - rootStarted,
                error.message ?: error.javaClass.simpleName,
            )
        }
    }

    /** Merge old app-owned user data once by copying only missing names; retain every source. */
    private fun migratePrivateUserData(target: File) {
        val roots = listOf("Mods", "Maps", "Saves", "saves", "Logs", "logs", "AresSupport")
        for (name in roots) {
            val destination = when (name) {
                "saves" -> "Saves"
                "logs" -> "Logs"
                "Maps" -> "Maps"
                "AresSupport" -> "Mods/AresSupport"
                else -> name
            }
            copyMissingTree(File(filesDir, name), File(target, destination))
        }
        for (name in listOf("config.toml", "VERA.INI")) {
            val source = File(filesDir, name)
            val destinationName = if (name == "config.toml") "config.toml" else "VERA.INI"
            val destination = File(target, "Config/$destinationName")
            val legacyDestination = File(target, destinationName)
            // A root-level config is a supported read-only migration source.
            // Never copy private settings into Config/ and thereby shadow it.
            if (source.isFile && !destination.exists() && !legacyDestination.exists()) {
                destination.parentFile?.mkdirs()
                runCatching { source.copyTo(destination, overwrite = false) }
            }
        }
    }

    private fun copyMissingTree(source: File, destination: File) {
        if (!source.isDirectory || java.nio.file.Files.isSymbolicLink(source.toPath()) || source.canonicalFile == destination.canonicalFile) return
        if (!destination.exists() && !destination.mkdirs()) return
        source.listFiles()?.forEach { entry ->
            if (java.nio.file.Files.isSymbolicLink(entry.toPath())) return@forEach
            val target = File(destination, entry.name)
            if (target.exists() && entry.isDirectory && target.isDirectory) copyMissingTree(entry, target)
            else if (target.exists()) return@forEach
            else if (entry.isDirectory) copyMissingTree(entry, target)
            else if (entry.isFile) runCatching { entry.copyTo(target, overwrite = false) }
        }
    }

    /** Scan only SAF metadata in the background; do not copy every installed mod just to list it. */
    private fun refreshSharedModCatalogAsync() {
        if (sharedModCatalogLoading) return
        val generation = ++sharedModScanGeneration
        sharedModCatalogLoading = true
        Thread({
            val result = runCatching { SharedDataStorage(this).listModFolders() }
            runOnUiThread {
                if (generation != sharedModScanGeneration || isFinishing || isDestroyed) return@runOnUiThread
                sharedModCatalogLoading = false
                sharedModNames = result.getOrElse { emptyList() }
                modCatalog = readModCatalog(engineDataDirectory())
                renderPage()
            }
        }, "ironharbor-mod-catalog-scan").start()
    }
    private fun applyAresSetting(setting: String) {
        if (modCatalog.selectedMod == null) return
        try {
            ensureNativeEngineLibrary()
            aresSetting = nativeSetAresSetting(setting, requireSharedDataDirectory().absolutePath)
            deploymentProfiles = deploymentProfiles.map { profile ->
                if (profile.id == activeDeploymentId) profile.copy(aresMode = aresSetting) else profile
            }
            saveDeploymentProfiles()
            modSelectionNote = "Saved Ares $aresSetting. The engine reads it next launch; the running game was not changed."
            renderPage()
        } catch (error: Exception) {
            modSelectionNote = "Ares setting was not changed: ${error.message ?: error.javaClass.simpleName}"
            renderPage()
        }
    }

    private fun downloadOfficialAresArchive() {
        if (downloadingAres) return
        downloadingAres = true
        modImportNote = "Downloading the pinned Ares release and checking its SHA-256..."
        renderPage()
        Thread({
            val temporaryDirectory = File(cacheDir, "ares-download-${System.nanoTime()}")
            val result = runCatching {
                if (!temporaryDirectory.mkdirs()) throw IOException("Cannot create a temporary download folder")
                val temporaryFile = File(temporaryDirectory, "ares.mix")
                val connection = java.net.URL(ARES_RELEASE_URL).openConnection().apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                }
                connection.getInputStream().use { input ->
                    temporaryFile.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(temporaryFile.readBytes())
                    .joinToString("") { "%02x".format(it) }
                if (digest != ARES_RELEASE_SHA256) throw IOException("The downloaded Ares archive failed its integrity check")
                val storage = SharedDataStorage(this)
                val root = storage.directRootPath()
                    ?: throw IOException("Grant All files access to update the shared Ares archive")
                val directory = File(root, "Mods/AresSupport").canonicalFile
                if (!directory.toPath().startsWith(root.canonicalFile.toPath())) throw IOException("Unsafe Ares folder")
                val destination = File(directory, "ares.mix")
                if (destination.isFile && java.security.MessageDigest.getInstance("SHA-256")
                        .digest(destination.readBytes()).joinToString("") { "%02x".format(it) } == ARES_RELEASE_SHA256) {
                    "Official Ares archive is already up to date."
                } else {
                    val staged = File.createTempFile(".ares-update-", ".tmp", directory)
                    try {
                        temporaryFile.inputStream().use { input ->
                            java.io.FileOutputStream(staged).use { output ->
                                input.copyTo(output)
                                output.fd.sync()
                            }
                        }
                        if (destination.exists()) {
                            if (!destination.isFile) throw IOException("Ares archive path is not a file")
                            val backup = File.createTempFile("ares-backup-", ".bak", directory)
                            destination.copyTo(backup, overwrite = true)
                        }
                        java.nio.file.Files.move(staged.toPath(), destination.toPath(),
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        "Official Ares archive verified and installed. Previous archive retained if present. Confirm compatibility with the selected mod."
                    } finally {
                        staged.delete()
                    }
                }
            }
            temporaryDirectory.deleteRecursively()
            runOnUiThread {
                downloadingAres = false
                modImportNote = result.getOrElse { "Ares download failed: ${it.message ?: it.javaClass.simpleName}" }
                if (!isFinishing && !isDestroyed) renderPage()
            }
        }, "ironharbor-ares-download").start()
    }

    private fun showSupportPromptForBuild() {
        val buildCode = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode
            } else {
                @Suppress("DEPRECATION")
                val info = packageManager.getPackageInfo(packageName, 0)
                if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            }
        }.getOrNull() ?: return
        val prefs = getSharedPreferences("ironharbor_support_prompt", MODE_PRIVATE)
        if (prefs.getLong("shown_build_code", -1L) == buildCode) return

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(18))
            background = rounded(color(R.color.launcher_surface), color(R.color.launcher_border), 20)
        }
        content.addView(kicker("FIELD COMMAND UPDATE"))
        content.addView(text("Support Iron Harbor", 23, R.color.launcher_text, bold = true))
        content.addView(text(
            "If you enjoy the project, visit and support the community pages.",
            14,
            R.color.launcher_muted,
        ), margin(top = 8, bottom = 13))
        val dialog = AlertDialog.Builder(this).setView(content).setCancelable(true).create()
        fun visit(url: String) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure {
                    Toast.makeText(this, "No app can open that page right now.", Toast.LENGTH_SHORT).show()
                }
            dialog.dismiss()
        }
        content.addView(actionButton("VISIT FACEBOOK PAGE", primary = true) {
            visit("https://www.facebook.com/gamerbry.loyalist")
        }, margin(bottom = 7))
        content.addView(actionButton("VISIT TIKTOK PAGE", primary = false) {
            visit("https://www.tiktok.com/@gamerbry5")
        }, margin(bottom = 7))
        content.addView(actionButton("MAYBE LATER", primary = false) { dialog.dismiss() })
        dialog.setOnShowListener { prefs.edit().putLong("shown_build_code", buildCode).apply() }
        dialog.show()
    }

    private fun applyModSelection(
        modName: String?,
        profile: LauncherIniProfile?,
        deployment: DeploymentProfile? = null,
    ) {
        if (isFinishing || isDestroyed) return
        if (!installation.ready) {
            modSelectionNote = "Locate and verify a game installation before changing the mod or INI profile."
            renderPage()
            return
        }
        if (modCatalog.configError != null) {
            modSelectionNote = "Fix the unreadable config before changing a mod or profile."
            renderPage()
            return
        }
        if (modName != null && modCatalog.installedMods.none { it == modName }) {
            modSelectionNote = "That mod folder is no longer available or accessible. No copy was made."
            refreshInstallation()
            return
        }
        val dataDirectory = try {
            requireSharedDataDirectory()
        } catch (error: Exception) {
            modSelectionNote = "Selection was not applied: ${error.message ?: error.javaClass.simpleName}"
            renderPage()
            return
        }
        val request = modSelectionGeneration.incrementAndGet()
        val operation = if (profile == null) "mod_switch" else "profile_switch"
        val requestedLabel = "${modName ?: "Vanilla"} / ${profile?.title ?: "manifest profile"}"
        applyingModSelection = true
        modSelectionNote = "Applying $requestedLabel in the background..."
        renderPage()
        launcherIo.execute {
            val started = SystemClock.elapsedRealtime()
            val timings = mutableListOf<String>()
            var stagedModMapCount: Int? = null
            var mapStageWarning: String? = null
            var persistedCatalog: LauncherModCatalog? = null
            val selection = runCatching {
                ensureNativeEngineLibrary()
                if (request != modSelectionGeneration.get()) throw java.util.concurrent.CancellationException("Superseded selection")
                val nativeStarted = SystemClock.elapsedRealtime()
                val contents = if (profile == null) {
                    nativeConfigForMod(modName.orEmpty(), dataDirectory.absolutePath)
                } else {
                    nativeConfigForSelection(modName.orEmpty(), profile.configValue, dataDirectory.absolutePath)
                }
                timings += "native_config_and_validation_ms=${SystemClock.elapsedRealtime() - nativeStarted}"
                if (request != modSelectionGeneration.get()) throw java.util.concurrent.CancellationException("Superseded selection")
                val publishStarted = SystemClock.elapsedRealtime()
                LauncherConfigPublisher.publish(dataDirectory, contents)
                persistedCatalog = readModCatalog(dataDirectory)
                if (deployment != null && deployment.modName != null) {
                    aresSetting = nativeSetAresSetting(deployment.aresMode, dataDirectory.absolutePath)
                }
                timings += "config_publish_ms=${SystemClock.elapsedRealtime() - publishStarted}"
                val preferenceStarted = SystemClock.elapsedRealtime()
                val externalPath = modName?.takeIf {
                    File(it).isAbsolute && AndroidSharedStoragePath.relativeFolderName(File(dataDirectory, "Mods"), File(it)) == null
                }
                SharedDataStorage(this).setExternalModPath(externalPath)
                timings += "launcher_preferences_ms=${SystemClock.elapsedRealtime() - preferenceStarted}"
                val mapsStarted = SystemClock.elapsedRealtime()
                val mapsSync = runCatching {
                    val mapsDirectory = File(nativeMapsDirectory(dataDirectory.absolutePath))
                    val modDirectory = modName?.let {
                        selectedModDirectory(it)
                            ?: throw IOException("The selected mod folder is no longer accessible; its map files were left unchanged.")
                    }
                    if (LauncherModMapStaging.isSynchronized(mapsDirectory, modDirectory)) {
                        null
                    } else {
                        LauncherModMapStaging.sync(mapsDirectory, modDirectory)
                    }
                }
                timings += "temporary_mod_maps_ms=${SystemClock.elapsedRealtime() - mapsStarted}"
                mapsSync.onSuccess { result ->
                    result?.let {
                        stagedModMapCount = it.activeMaps
                        if (it.cleanupPending > 0) mapStageWarning = "cleanup is pending for ${it.cleanupPending} previous map copy/copies"
                    }
                }.onFailure { error -> mapStageWarning = error.message ?: error.javaClass.simpleName }
                contents
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            timings += "total_ms=$elapsed"
            val report = buildString {
                appendLine("Iron Harbor launcher selection")
                appendLine("Timestamp UTC: ${java.time.Instant.now()}")
                appendLine("Operation: $operation")
                appendLine("Requested: $requestedLabel")
                appendLine("Result: ${selection.fold({ "applied" }, { error -> if (error is java.util.concurrent.CancellationException) "superseded" else "failed: ${error.message ?: error.javaClass.simpleName}" })}")
                timings.forEach(::appendLine)
            }
            writeLauncherTimingReport(dataDirectory, "launcher-selection-latest.txt", report)
            runOnUiThread {
                if (request != modSelectionGeneration.get() || isFinishing || isDestroyed) return@runOnUiThread
                applyingModSelection = false
                selection.fold(
                    onSuccess = {
                        if (deployment != null) {
                            aresSetting = if (deployment.modName == null) "Off" else deployment.aresMode
                            activeDeploymentId = deployment.id
                            DeploymentProfiles.setActive(this@LauncherActivity, deployment.id)
                        } else if (activeDeploymentId != null && persistedCatalog?.configError == null) {
                            val activeId = activeDeploymentId
                            deploymentProfiles = deploymentProfiles.map { saved ->
                                if (saved.id != activeId) saved else saved.copy(
                                    modName = persistedCatalog?.selectedMod,
                                    iniProfile = persistedCatalog?.profile?.configValue ?: saved.iniProfile,
                                    aresMode = if (persistedCatalog?.selectedMod == null) "Off" else aresSetting,
                                )
                            }
                            saveDeploymentProfiles()
                        }
                        modSelectionNote = buildString {
                            append("Saved. Profile and mod selection completed in ${elapsed} ms. Archive indexing is deferred to game startup and runs once there.")
                            stagedModMapCount?.let { append(" $it temporary mod maps are in the unified Maps folder.") }
                            mapStageWarning?.let { append(" Mod map staging could not finish: $it") }
                        }
                        if (stagedModMapCount != null) {
                            val summary = if (stagedModMapCount == 0) {
                                "No temporary mod maps are staged. Unselecting the mod clears only managed copies."
                            } else {
                                "$stagedModMapCount temporary mod map copies are staged in the engine Maps folder. Unselecting the mod removes only unchanged managed copies."
                            }
                            modMapStagingNote = summary + (mapStageWarning?.let { " Cleanup is pending: $it" } ?: "")
                        } else if (mapStageWarning != null) {
                            modMapStagingNote = "Temporary mod-map sync failed: $mapStageWarning"
                        }
                        refreshInstallation()
                        renderPage()
                    },
                    onFailure = { error ->
                        if (error !is java.util.concurrent.CancellationException) {
                            modSelectionNote = "Selection was not applied: ${error.message ?: error.javaClass.simpleName}"
                            renderPage()
                        }
                    },
                )
            }
        }
    }

    /** Reconcile temporary maps once at launcher startup for the persisted selection. */
    private fun synchronizePersistedModMaps() {
        val dataDirectory = engineDataDirectory()
        launcherIo.execute {
            val catalog = runCatching { readModCatalog(dataDirectory) }.getOrNull() ?: return@execute
            if (catalog.configError != null || !catalog.containsSelectedMod()) return@execute
            val result = runCatching {
                ensureNativeEngineLibrary()
                val mapsDirectory = File(nativeMapsDirectory(dataDirectory.absolutePath))
                val modDirectory = catalog.selectedMod?.let { selectedModDirectory(it) }
                if (catalog.selectedMod != null && modDirectory == null) {
                    throw IOException("The saved mod folder is inaccessible; temporary maps were left untouched.")
                }
                if (LauncherModMapStaging.isSynchronized(mapsDirectory, modDirectory)) {
                    null
                } else {
                    LauncherModMapStaging.sync(mapsDirectory, modDirectory)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                modMapStagingNote = result.fold(
                    onSuccess = {
                        if (it == null) "Temporary mod maps are already synchronized. Unselecting the mod removes only unchanged managed copies."
                        else "${it.activeMaps} temporary mod map copies are staged. Unselecting the mod removes only unchanged managed copies." +
                            if (it.cleanupPending > 0) " Cleanup pending for ${it.cleanupPending} old map file(s)." else ""
                    },
                    onFailure = { "Temporary mod-map sync failed: ${it.message ?: it.javaClass.simpleName}" },
                )
                if (page == Page.MAPS) renderPage()
            }
        }
    }

    private fun writeLauncherTimingReport(dataDirectory: File, fileName: String, contents: String) {
        runCatching {
            val logs = File(dataDirectory, "Logs")
            if (!logs.isDirectory && !logs.mkdirs()) throw IOException("Cannot create launcher log directory")
            val target = File(logs, fileName)
            val temporary = File(logs, ".$fileName.tmp")
            FileOutputStream(temporary).use { output ->
                output.write(contents.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            java.nio.file.Files.move(
                temporary.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            Log.i("IronHarborTiming", contents)
        }.onFailure { error ->
            Log.w("IronHarborTiming", "Could not save launcher operation timings", error)
        }
    }

    private fun chooseStorageLocation() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_PICK_STORAGE)
    }

    private fun ensureSharedStorage(): Boolean {
        val storage = SharedDataStorage(this)
        if (storage.directRootPath() != null) {
            updateEngineDataRoot()
            return true
        }
        storageNote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            "Grant All files access first. Iron Harbor will then create Documents/RA2Harbor automatically; no extra folder import is needed."
        } else {
            "The selected Documents folder is no longer accessible. Choose Documents again; existing files will be retained."
        }
        page = Page.FILES
        renderPage()
        return false
    }

    private fun chooseGameFolder() {
        if (!ensureSharedStorage()) return
        val root = Environment.getExternalStorageDirectory()
        val current = installation.configuredDirectory?.takeIf { it.isDirectory } ?: root
        LocalFolderPicker.show(
            this, root, current, "SELECT YURI'S REVENGE GAME FOLDER",
            canUse = {
                LauncherInstallation.missingRequiredArchives(
                    it,
                    modCatalog.profile.configValue,
                    allowBaseRa2Detection = true,
                ).isEmpty()
            },
            onSelected = ::importGameDirectory,
        )
    }

    private fun chooseModFolder() {
        if (!ensureSharedStorage()) return
        val root = Environment.getExternalStorageDirectory()
        val current = SharedDataStorage(this).externalModPath()?.let(::File)?.takeIf { it.isDirectory }
            ?: File(root, "Documents")
        LocalFolderPicker.show(
            this, root, current, "SELECT MOD FOLDER",
            canUse = { it.isDirectory },
            onSelected = ::importModDirectory,
        )
    }

    private fun importMod(tree: Uri) {
        val storage = SharedDataStorage(this)
        val modDirectory = storage.directPathForTree(tree)
        if (modDirectory == null) {
            modImportNote = "Choose a local mod folder on shared storage. Cloud providers cannot provide a direct path to the Rust engine."
            renderPage()
            return
        }
        importModDirectory(modDirectory)
    }

    private fun importModDirectory(modDirectory: File) {
        val storage = SharedDataStorage(this)
        val dataDirectory = storage.directRootPath()
        val modsDirectory = dataDirectory?.let { File(it, "Mods").canonicalFile }
        val relativeName = if (modsDirectory != null) {
            AndroidSharedStoragePath.relativeFolderName(modsDirectory, modDirectory.canonicalFile)
        } else null
        val selectedName = relativeName ?: runCatching { modDirectory.canonicalPath }.getOrNull()
        if (!modDirectory.isDirectory || dataDirectory == null || selectedName.isNullOrBlank()) {
            modImportNote = "Could not access the selected mod folder or Documents/RA2Harbor. Grant All files access; source mod files are never copied."
            renderPage()
            return
        }
        if (!installation.ready) {
            modImportNote = "Locate and verify the game folder before selecting a mod. No files were changed."
            renderPage()
            return
        }
        modImporting = true
        modImportNote = "Validating ${modDirectory.name} in place..."
        renderPage()
        Thread({
            val result = runCatching {
                val config = nativeConfigForMod(selectedName, dataDirectory.absolutePath)
                LauncherConfigPublisher.publish(dataDirectory, config)
                storage.setExternalModPath(if (relativeName == null) selectedName else null)
                selectedName
            }
            result.onFailure { Log.e("IronHarborImport", "Mod selection failed for ${modDirectory.name}", it) }
            runOnUiThread {
                modImporting = false
                result.onSuccess { name ->
                    modSelectionNote = "Saved. The engine accepted this mod configuration; archive-backed selection is checked again before Play."
                    modImportNote = "$name was validated and selected in place. Its source files were not copied."
                    refreshInstallation()
                }.onFailure { error ->
                    modImportNote = "Could not use the selected mod in place: ${error.message ?: error.javaClass.simpleName}"
                    renderPage()
                }
            }
        }, "vera20k-direct-mod-selection").start()
    }
    private fun openAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val appSettings = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startActivity(appSettings)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (error: Exception) {
                storageNote = "Android could not open All files access settings: ${error.message ?: error.javaClass.simpleName}"
                renderPage()
            }
        }
    }

    private fun importGame(tree: Uri) {
        val storage = SharedDataStorage(this)
        val gameDirectory = storage.directPathForTree(tree)
        if (gameDirectory == null) {
            runCatching { contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            importing = false
            importNote = "Choose a local game folder on shared storage. Cloud providers cannot provide a direct path to the Rust engine."
            renderPage()
            return
        }
        importGameDirectory(gameDirectory)
    }

    private fun importGameDirectory(selectedDirectory: File) {
        val storage = SharedDataStorage(this)
        val gameDirectory = runCatching { selectedDirectory.canonicalFile }.getOrNull()
        val dataDirectory = storage.directRootPath()
        if (gameDirectory == null || !gameDirectory.isDirectory || dataDirectory == null) {
            importNote = "Could not access that local folder or Documents/RA2Harbor. Check All files access and try again."
            Log.e("IronHarborImport", "Game folder selection unavailable; sharedDataReady=${dataDirectory != null}")
            renderPage()
            return
        }
        importing = true
        importCancellationRequested = false
        importCommitting = false
        importNote = "Verifying the selected game folder in place..."
        page = Page.FILES
        renderPage()
        Thread({
            ensureNativeEngineLibrary()
            val result = try {
                if (importCancellationRequested) throw java.util.concurrent.CancellationException()
                val missing = LauncherInstallation.missingRequiredArchives(
                    gameDirectory,
                    modCatalog.profile.configValue,
                    allowBaseRa2Detection = true,
                )
                if (missing.isNotEmpty()) throw IOException("Selected folder is missing ${missing.joinToString()}")
                val contents = nativeConfigForImport(gameDirectory.absolutePath, dataDirectory.absolutePath)
                synchronized(importLock) {
                    if (importCancellationRequested) throw java.util.concurrent.CancellationException()
                    importCommitting = true
                }
                try {
                    LauncherConfigPublisher.publish(dataDirectory, contents)
                    storage.setGameSourcePath(gameDirectory)
                    updateEngineDataRoot()
                } finally {
                    synchronized(importLock) { importCommitting = false }
                }
                "Using ${gameDirectory.absolutePath} directly. No game files were copied or moved."
            } catch (_: java.util.concurrent.CancellationException) {
                "Preparation cancelled. The selected folder and configuration were left unchanged."
            } catch (error: Throwable) {
                Log.e("IronHarborImport", "Game folder validation/configuration failed for ${gameDirectory.name}", error)
                "Could not use the selected folder in place: ${error.message ?: error.javaClass.simpleName}"
            }
            runOnUiThread {
                importing = false
                importCancellationRequested = false
                importCommitting = false
                importNote = result
                refreshInstallation()
            }
        }, "vera20k-direct-game-selection").start()
    }

    private fun cancelGamePreparation() {
        synchronized(importLock) {
            if (importCommitting) {
                importNote = "Finishing the verified folder selection..."
            } else {
                importCancellationRequested = true
                importNote = "Cancelling folder verification..."
            }
        }
        renderPage()
    }

    /**
     * Lazily acquires the native engine JNI library on first real need.
     * The launcher shell itself never touches SDL3 or the engine before this
     * runs; the game loop only starts through the PLAY handoff in [launchGame].
     * Robolectric runs launcher UI tests on the host JVM, which cannot load the
     * Android ARM64 library, so it is skipped there.
     */
    private fun ensureNativeEngineLibrary() {
        if (nativeEngineLibraryReady) return
        if (Build.FINGERPRINT != "robolectric") {
            System.loadLibrary("vera20k_android")
        }
        nativeEngineLibraryReady = true
    }

    private fun launchGame() {
        if (validatingLaunch || !launchGate.begin()) return
        launchCancellationRequested = false
        validatingLaunch = true
        ensureNativeEngineLibrary()
        if (RendererCrashGuard.readState(this).active) {
            runCatching { nativeSetRenderer("opengl", engineDataDirectory().absolutePath) }
        }
        renderPage()
        val selectedModLabel = modCatalog.selectedMod ?: "Vanilla"
        SessionDiagnostics.beginStage("game_launch_handoff", selectedModLabel)
        Thread({
            val started = SystemClock.elapsedRealtime()
            val stages = mutableListOf<String>()
            var engineSelection = "not available"
            val measure: (String, () -> Unit) -> Unit = { name, action ->
                val stageStarted = SystemClock.elapsedRealtime()
                try {
                    action()
                    stages += "$name: ${SystemClock.elapsedRealtime() - stageStarted} ms (ok)"
                } catch (error: Throwable) {
                    stages += "$name: ${SystemClock.elapsedRealtime() - stageStarted} ms (failed: ${error.javaClass.simpleName})"
                    throw error
                }
            }
            val validation = runCatching {
                syncUserManagedData(measure)
                if (launchCancellationRequested) throw java.util.concurrent.CancellationException("Cancelled by player")
                measure("engine_selection_validation") {
                    engineSelection = nativeValidateCurrentSelection(
                        engineDataDirectory().absolutePath,
                    )
                }
                if (launchCancellationRequested) throw java.util.concurrent.CancellationException("Cancelled by player")
            }
            val cancelled = validation.exceptionOrNull() is java.util.concurrent.CancellationException
            val status = if (cancelled) "cancelled" else validation.exceptionOrNull()
                ?.let { "failed: ${it.message ?: it.javaClass.simpleName}" } ?: "passed"
            val trace = buildString {
                appendLine("IronHarbor launcher preflight")
                appendLine("Timestamp UTC: ${java.time.Instant.now()}")
                appendLine("Result: $status")
                appendLine("Total: ${SystemClock.elapsedRealtime() - started} ms")
                appendLine("Selected mod: ${modCatalog.selectedMod ?: "Vanilla"}")
                val selectionLabel = if (validation.isSuccess) {
                    "Effective engine selection"
                } else {
                    "Engine selection details unavailable"
                }
                appendLine("$selectionLabel: $engineSelection")
                appendLine("Game source: ${SharedDataStorage(this@LauncherActivity).gameSourceName() ?: "configured filesystem path"}")
                stages.forEach(::appendLine)
            }
            runCatching {
                val target = File(engineDataDirectory(), "Logs/launcher-preflight-latest.txt")
                val temporary = File(engineDataDirectory(), "Logs/.launcher-preflight.tmp")
                java.io.FileOutputStream(temporary).use { output ->
                    output.write(trace.toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                java.nio.file.Files.move(
                    temporary.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
                Log.i("IronHarborTiming", trace)
            }
            runOnUiThread {
                val handoffElapsed = SystemClock.elapsedRealtime() - started
                validatingLaunch = false
                if (isFinishing || isDestroyed) {
                    launchGate.completedWithoutLaunch()
                    SessionDiagnostics.endStage("game_launch_handoff", false, handoffElapsed, "launcher destroyed before handoff")
                    return@runOnUiThread
                }
                validation.fold(
                    onSuccess = {
                        if (cancelled || launchCancellationRequested) {
                            launchGate.completedWithoutLaunch()
                            modSelectionNote = "Startup check cancelled. The game was not started."
                            SessionDiagnostics.endStage("game_launch_handoff", false, handoffElapsed, "cancelled by player")
                            renderPage()
                            return@fold
                        }
                        try {
                            gameWasLaunched = true
                            val immersiveFullscreen = getSharedPreferences(
                                ImmersiveFullscreenSettings.PREFERENCES,
                                MODE_PRIVATE,
                            ).getBoolean(
                                ImmersiveFullscreenSettings.ENABLED,
                                ImmersiveFullscreenSettings.DEFAULT_ENABLED,
                            )
                            startActivity(Intent(this, VeraActivity::class.java).apply {
                                putExtra(ImmersiveFullscreenSettings.INTENT_EXTRA, immersiveFullscreen)
                                ResolutionSettings.applyLaunchExtras(this@LauncherActivity, this)
                            })
                            SessionDiagnostics.endStage(
                                "game_launch_handoff",
                                true,
                                SystemClock.elapsedRealtime() - started,
                                "started VeraActivity ($selectedModLabel)",
                            )
                        } catch (error: Exception) {
                            gameWasLaunched = false
                            launchGate.completedWithoutLaunch()
                            SessionDiagnostics.endStage(
                                "game_launch_handoff",
                                false,
                                SystemClock.elapsedRealtime() - started,
                                "startActivity failed: ${error.message ?: error.javaClass.simpleName}",
                            )
                            Toast.makeText(this, "Could not start the game: ${error.message}", Toast.LENGTH_LONG).show()
                            renderPage()
                        }
                    },
                    onFailure = { error ->
                        launchGate.completedWithoutLaunch()
                        SessionDiagnostics.endStage(
                            "game_launch_handoff",
                            false,
                            handoffElapsed,
                            error.message ?: error.javaClass.simpleName,
                        )
                        modSelectionNote = if (error is java.util.concurrent.CancellationException) {
                            "Startup check cancelled. The game was not started."
                        } else {
                            "Cannot launch this game/mod selection: ${error.message ?: error.javaClass.simpleName}. Choose a profile whose required roots are available."
                        }
                        refreshInstallation()
                        page = Page.MODS
                        renderPage()
                    },
                )
            }
        }, "vera20k-launch-preflight").start()
    }

    /** Check the direct filesystem roots consumed by Rust; never mirror user assets. */
    private fun syncUserManagedData(measure: (String, () -> Unit) -> Unit) {
        val storage = SharedDataStorage(this)
        measure("shared_storage_access_check") {
            val root = storage.directRootPath()
                ?: throw IOException("Grant Android All files access to use Documents/RA2Harbor. The engine reads game and mod files in place; it does not make private copies.")
            if (root.canonicalFile != engineDataDirectory().canonicalFile) {
                throw IOException("The shared data folder is not active. Return to the launcher and select Documents again.")
            }
        }
        measure("documents_layout_check") { storage.ensureLayout() }
        val gameSourcePath = storage.gameSourcePath()
        if (gameSourcePath != null) {
            measure("game_source_check") {
                if (!gameSourcePath.isDirectory || installation.configuredDirectory?.canonicalFile != gameSourcePath.canonicalFile) {
                    throw IOException("The configured game path no longer matches the selected source folder.")
                }
            }
        } else storage.gameSourceTree()?.let { gameSource ->
            measure("game_source_check") {
                val direct = storage.directPathForTree(gameSource)
                    ?: throw IOException("The selected game source is no longer accessible. Grant access or select it again.")
                if (installation.configuredDirectory?.canonicalFile != direct.canonicalFile) {
                    throw IOException("The configured game path no longer matches the selected source folder.")
                }
            }
        }
    }
    private fun migrateExistingDataToDocuments() {
        Thread({
            val storage = SharedDataStorage(this)
            val notes = if (storage.directRootPath() == null) {
                listOf("Grant All files access to use Documents/RA2Harbor directly; existing data remains in place")
            } else emptyList()
            val retainedLegacy = storage.retainedLegacyRoots()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateEngineDataRoot()
                val retained = retainedLegacy.takeIf { it.isNotEmpty() }
                    ?.joinToString(prefix = " Old folders left untouched: ")
                    .orEmpty()
                storageNote = if (notes.isEmpty()) "${storage.displayLocation()} is ready. Engine data now uses this folder directly; existing source data was retained.$retained"
                else "${storage.displayLocation()} is selected. ${notes.joinToString("; ")}. Existing data was not deleted.$retained"
                refreshInstallation()
            }
        }, "ironharbor-documents-migration").start()
    }

    private fun appVersion(): String {
        val versionName = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0).versionName
            }
        }.getOrNull() ?: "Android"
        return "$versionName ${getString(R.string.app_build_label)}"
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(color(R.color.launcher_surface), color(R.color.launcher_border), 18)
    }

    private fun infoRow(parent: LinearLayout, label: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(8), 0, dp(3))
        }
        row.addView(text(label, 12, R.color.launcher_accent, bold = true), LinearLayout.LayoutParams(dp(126), -2))
        row.addView(text(value, 13, R.color.launcher_text), LinearLayout.LayoutParams(0, -2, 1f))
        parent.addView(row)
    }

    private fun kicker(value: String, tint: Int = R.color.launcher_accent): TextView = text(value, 10, tint, bold = true, tracking = 0.12f).apply {
        setPadding(0, 0, 0, dp(7))
    }

    private fun text(
        value: String,
        size: Int,
        tint: Int,
        bold: Boolean = false,
        tracking: Float = 0f,
    ): TextView = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color(tint))
        if (bold) typeface = Typeface.DEFAULT_BOLD
        letterSpacing = tracking
        includeFontPadding = true
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun iconForAction(label: String): Int {
        val key = label.lowercase(Locale.ROOT)
        return when {
            "start game" in key || key == "play" || "launch game" in key -> R.drawable.ic_ih_play
            "cancel" in key || "close" in key -> R.drawable.ic_ih_close
            "keyboard" in key || "key bind" in key -> R.drawable.ic_ih_keyboard
            "visit" in key -> R.drawable.ic_ih_external
            "diagnostic" in key || "log" in key || "report" in key -> R.drawable.ic_ih_diagnostics
            "map" in key -> R.drawable.ic_ih_maps
            "hud" in key || "touch" in key || "control" in key -> R.drawable.ic_ih_touch
            "download" in key -> R.drawable.ic_ih_download
            "game file" in key || "folder" in key || "storage" in key || "verify" in key -> R.drawable.ic_ih_files
            "selected" in key || "save" in key || "done" in key -> R.drawable.ic_ih_selected
            "mod" in key || "ares" in key || "profile" in key || "vanilla" in key -> R.drawable.ic_ih_mods
            "import" in key -> R.drawable.ic_ih_download
            "use this" in key -> R.drawable.ic_ih_selected
            "setting" in key || "zoom" in key || "camera" in key || "graphics" in key || "audio" in key || "fps" in key || "custom" in key -> R.drawable.ic_ih_settings
            "key" in key || "remap" in key -> R.drawable.ic_ih_keyboard
            else -> R.drawable.ic_ih_list
        }
    }

    private fun presentActionLabel(label: String): String = label.trim().lowercase(Locale.ROOT)
        .split(Regex("\\s+"))
        .joinToString(" ") { word ->
            when (word) {
                "yr" -> "YR"
                "ini" -> "INI"
                "fps" -> "FPS"
                "hud" -> "HUD"
                "apk" -> "APK"
                "mo" -> "MO"
                "vulkan" -> "Vulkan"
                else -> if (word.matches(Regex("c\\d+"))) word.uppercase(Locale.ROOT)
                    else word.replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }

    private fun rendererTitle(value: String): String = when (value.lowercase(Locale.ROOT)) {
        "vulkan" -> "Vulkan"
        "opengl", "opengles", "gles" -> "OpenGL ES"
        "dx12", "directx12" -> "Unsupported stored DirectX 12 value"
        else -> "Automatic"
    }

    private fun actionButton(label: String, primary: Boolean, action: () -> Unit): TextView = TextView(this).apply {
        text = presentActionLabel(label)
        textSize = if (primary) 16f else 13f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.012f
        gravity = Gravity.CENTER
        minHeight = dp(if (primary) 62 else 54)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setTextColor(color(if (primary) R.color.launcher_background else R.color.launcher_text))
        compoundDrawablePadding = dp(10)
        val tint = color(if (primary) R.color.launcher_background else R.color.launcher_accent)
        val icon = getDrawable(iconForAction(label))?.mutate()?.apply { setTint(tint) }
        setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
        background = rounded(
            color(if (primary) R.color.launcher_accent else R.color.launcher_surface_alt),
            color(if (primary) R.color.launcher_accent_dark else R.color.launcher_border),
            14,
        )
        isFocusable = true
        isClickable = true
        setOnClickListener { action() }
        contentDescription = presentActionLabel(label)
    }

    private fun rounded(fill: Int, stroke: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        setCornerRadius(dp(radius).toFloat())
        setStroke(dp(1), stroke)
    }

    private fun margin(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply {
        setMargins(0, dp(top), 0, dp(bottom))
    }

    private fun color(id: Int): Int {
        val role = when (id) {
            R.color.launcher_background -> 0
            R.color.launcher_surface -> 1
            R.color.launcher_surface_alt -> 2
            R.color.launcher_border -> 3
            R.color.launcher_accent -> 4
            R.color.launcher_accent_dark -> 5
            R.color.launcher_text -> 6
            R.color.launcher_muted -> 7
            else -> -1
        }
        if (role < 0) return getColor(id)
        val palette = when (selectedTheme) {
            "azure" -> intArrayOf(0xFF07121B.toInt(), 0xFF0E1E2C.toInt(), 0xFF152E42.toInt(), 0xFF2E526B.toInt(), 0xFF51B7EF.toInt(), 0xFF267AA8.toInt(), 0xFFF1F7FC.toInt(), 0xFFABC0CF.toInt())
            "amber" -> intArrayOf(0xFF17100A.toInt(), 0xFF24180D.toInt(), 0xFF382512.toInt(), 0xFF624323.toInt(), 0xFFE5A84E.toInt(), 0xFFAA6D28.toInt(), 0xFFFFF4E3.toInt(), 0xFFCDBA9A.toInt())
            "midnight" -> intArrayOf(0xFF0C0A16.toInt(), 0xFF171226.toInt(), 0xFF251D3B.toInt(), 0xFF4A3B69.toInt(), 0xFFB49AFF.toInt(), 0xFF7857BE.toInt(), 0xFFF4F0FF.toInt(), 0xFFC1B8D6.toInt())
            "arctic" -> intArrayOf(0xFF071617.toInt(), 0xFF0D2426.toInt(), 0xFF153638.toInt(), 0xFF2F686A.toInt(), 0xFF64DED6.toInt(), 0xFF328C8A.toInt(), 0xFFEEFFFD.toInt(), 0xFFA8D1CE.toInt())
            else -> intArrayOf(0xFF101113.toInt(), 0xFF17191C.toInt(), 0xFF1E2125.toInt(), 0xFF30343A.toInt(), 0xFFC93435.toInt(), 0xFF762126.toInt(), 0xFFF1F2F3.toInt(), 0xFF969DA6.toInt())
        }
        return palette[role]
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
