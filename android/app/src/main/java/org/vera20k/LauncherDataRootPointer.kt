package org.vera20k

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Persists the launcher's selected shared data root for the separate game process. */
internal object LauncherDataRootPointer {
    private const val FILE_NAME = "launcher-data-root.txt"
    private const val TEMP_NAME = ".launcher-data-root.tmp"

    @JvmStatic
    fun read(filesDirectory: File): File? = runCatching {
        val path = File(filesDirectory, FILE_NAME).readText().trim()
        File(path).takeIf { path.isNotEmpty() && it.isAbsolute }
    }.getOrNull()

    @JvmStatic
    fun publish(filesDirectory: File, target: File) {
        val pointer = File(filesDirectory, FILE_NAME)
        val value = target.canonicalPath
        if (pointer.isFile && pointer.readText() == value) return
        val temporary = File(filesDirectory, TEMP_NAME)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(value.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            Files.move(
                temporary.toPath(),
                pointer.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    @JvmStatic
    fun clear(filesDirectory: File) {
        Files.deleteIfExists(File(filesDirectory, FILE_NAME).toPath())
    }
}
