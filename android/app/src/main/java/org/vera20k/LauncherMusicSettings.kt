package org.vera20k

/** Launcher projection of the shared music.ini mode consumed by the engine. */
internal enum class LauncherMusicMode(val storedValue: String, val title: String, val description: String) {
    ORIGINAL("Original", "Original / active mod", "Keep the selected game or mod soundtrack."),
    COMBINED("Combined", "Combined", "Mix in-match game/mod tracks with imported tracks."),
    IMPORTED("Imported", "Imported only", "Use imported tracks for random in-match music."),
    PACK("Pack", "Soundtrack pack", "Use one selected pack for random in-match music.");

    companion object {
        fun fromStored(value: String?): LauncherMusicMode = entries.firstOrNull {
            it.storedValue.equals(value?.trim(), ignoreCase = true)
        } ?: ORIGINAL
    }
}

internal data class LauncherMusicSelection(val mode: LauncherMusicMode, val selectedPack: String?)

internal object LauncherMusicSettingsFile {
    fun parse(contents: String): LauncherMusicSelection {
        var inMusicSection = false
        var mode: String? = null
        var pack: String? = null
        var enabled: Boolean? = null
        var exclusive: Boolean? = null
        var legacyEnabled: Boolean? = null
        var legacyExclusive: Boolean? = null
        contents.lineSequence().forEach { raw ->
            val line = raw.removePrefix("\uFEFF").substringBefore(';').trim()
            if (line.startsWith('[') && line.endsWith(']')) {
                inMusicSection = line.substring(1, line.lastIndex).trim().equals("Music", ignoreCase = true)
            } else {
                val split = line.split('=', limit = 2)
                if (split.size == 2) {
                    val key = split[0].trim().lowercase(java.util.Locale.ROOT)
                    when (key) {
                        "enable" -> if (inMusicSection) enabled = isEngineTrue(split[1])
                            else if (legacyEnabled == null) legacyEnabled = isEngineTrue(split[1])
                        "mode" -> if (inMusicSection) mode = split[1].trim()
                        "selectedpack" -> if (inMusicSection) pack = split[1].trim()
                        "exclusivemode" -> if (inMusicSection) exclusive = isEngineTrue(split[1])
                            else if (legacyExclusive == null) legacyExclusive = isEngineTrue(split[1])
                    }
                }
            }
        }
        val musicEnabled = enabled ?: legacyEnabled ?: false
        val musicExclusive = exclusive ?: legacyExclusive ?: false
        val selectedMode = when {
            !musicEnabled -> LauncherMusicMode.ORIGINAL
            mode?.equals("Original", ignoreCase = true) == true -> LauncherMusicMode.ORIGINAL
            mode?.equals("Imported", ignoreCase = true) == true -> LauncherMusicMode.IMPORTED
            mode?.equals("Pack", ignoreCase = true) == true -> LauncherMusicMode.PACK
            mode?.equals("Combined", ignoreCase = true) == true -> LauncherMusicMode.COMBINED
            musicExclusive -> LauncherMusicMode.IMPORTED
            else -> LauncherMusicMode.COMBINED // legacy enable=yes music.ini default
        }
        return LauncherMusicSelection(selectedMode, pack?.takeIf(String::isNotBlank))
    }

    private fun isEngineTrue(value: String): Boolean =
        value.trim().firstOrNull()?.uppercaseChar() in setOf('1', 'T', 'Y')

    fun serialize(mode: LauncherMusicMode, pack: String?): String {
        val selected = pack?.trim()?.takeIf(String::isNotEmpty)
        require(mode != LauncherMusicMode.PACK || selected != null) { "Choose a soundtrack pack" }
        require(selected == null || selected.none { it == '\n' || it == '\r' || it == '[' || it == ']' || it == ';' }) {
            "Invalid soundtrack pack name"
        }
        return buildString {
            appendLine("[Music]")
            appendLine("enable=yes")
            appendLine("Mode=${mode.storedValue}")
            if (selected != null) appendLine("SelectedPack=$selected")
        }
    }

    /** Replace launcher-owned keys while keeping unrelated sections and keys. */
    fun update(contents: String, mode: LauncherMusicMode, pack: String?): String {
        val replacement = serialize(mode, pack).trimEnd()
        val output = StringBuilder()
        var inMusicSection = false
        var inserted = false

        fun appendReplacement() {
            if (inserted) return
            if (output.isNotEmpty() && output.last() != '\n') output.appendLine()
            output.append(replacement).appendLine()
            inserted = true
        }

        contents.lineSequence().forEach { raw ->
            val section = raw.removePrefix("\uFEFF").trim().takeIf { it.startsWith('[') && it.endsWith(']') }
            if (section != null) {
                val isMusic = section.substring(1, section.lastIndex).trim()
                    .equals("Music", ignoreCase = true)
                inMusicSection = isMusic
                if (isMusic) {
                    appendReplacement()
                    return@forEach
                }
                output.appendLine(raw)
                return@forEach
            }
            if (inMusicSection && isLauncherOwnedKey(raw)) return@forEach
            output.appendLine(raw)
        }
        if (!inserted) appendReplacement()
        return output.toString()
    }

    private fun isLauncherOwnedKey(raw: String): Boolean {
        val line = raw.substringBefore(';').trim()
        if (line.isEmpty() || line.startsWith('#')) return false
        val key = line.substringBefore('=', missingDelimiterValue = "").trim()
        return key.equals("enable", ignoreCase = true) ||
            key.equals("mode", ignoreCase = true) ||
            key.equals("selectedpack", ignoreCase = true) ||
            key.equals("exclusivemode", ignoreCase = true)
    }
}

internal object LauncherMusicLibraryRules {
    private val extensions = setOf("wav", "aud", "opus", "mp3", "ogg", "flac")

    fun isSupportedAudioName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in extensions

    fun destinationSegments(relativePath: String): List<String>? {
        val parts = relativePath.split('/')
        if (parts.firstOrNull() != "musics" || parts.any { part ->
                part.isBlank() || part == "." || part == ".." || part.contains('\\') || part.contains('\u0000')
            }) return null
        return parts.drop(1).takeIf { it.isNotEmpty() }
    }

    fun recordDigest(digest: String, knownDigests: MutableSet<String>): Boolean =
        knownDigests.add(digest.lowercase(java.util.Locale.ROOT))

    fun uniqueFilename(name: String, occupied: Set<String>): String {
        if (name.lowercase(java.util.Locale.ROOT) !in occupied) return name
        val extension = name.substringAfterLast('.', "")
        val stem = name.substringBeforeLast('.', name)
        var index = 2
        while ("$stem ($index).$extension".lowercase(java.util.Locale.ROOT) in occupied) index++
        return "$stem ($index).$extension"
    }

    fun uniquePackFilename(name: String, relativeParent: String, pack: String, occupied: Set<String>): String {
        val prefix = listOf("Packs", pack, relativeParent).filter(String::isNotEmpty).joinToString("/")
        fun candidate(leaf: String) = "$prefix/$leaf".lowercase(java.util.Locale.ROOT)
        if (candidate(name) !in occupied) return name
        val extension = name.substringAfterLast('.', "")
        val stem = name.substringBeforeLast('.', name)
        var index = 2
        while (candidate("$stem ($index).$extension") in occupied) index++
        return "$stem ($index).$extension"
    }

    fun packNames(files: List<SharedMusicFile>): List<String> = files.asSequence()
        .map { it.relativePath.replace('\\', '/') }
        .filter { it.startsWith("Packs/", ignoreCase = true) }
        .mapNotNull { it.substringAfter("Packs/", "").substringBefore('/').takeIf(String::isNotBlank) }
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        .sortedBy { it.lowercase(java.util.Locale.ROOT) }
        .toList()

    fun belongsToPack(relativePath: String, pack: String): Boolean =
        relativePath.replace('\\', '/').startsWith("Packs/$pack/", ignoreCase = true)
}
