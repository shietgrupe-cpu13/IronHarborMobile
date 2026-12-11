package org.vera20k

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Safe file operations shared by the engine importer and an embedding launcher. */
object ManagedFiles {
    /** Resolve a provider supplied child name without allowing it to escape [directory]. */
    @JvmStatic
    @Throws(IOException::class)
    fun child(directory: File, name: String): File {
        if (name.isEmpty() || name == "." || name == ".." ||
            name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\u0000') >= 0 ||
            File(name).isAbsolute
        ) {
            throw IOException("Invalid file name in the chosen folder")
        }
        val child = File(directory, name).canonicalFile
        if (directory.canonicalFile != child.parentFile) {
            throw IOException("File escapes the import folder")
        }
        return child
    }

    /** Remove a managed tree without following symbolic links. */
    @JvmStatic
    @Throws(IOException::class)
    fun deleteTree(root: Path) {
        Files.walkFileTree(
            root,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(directory: Path, error: IOException?): FileVisitResult {
                    if (error != null) throw error
                    Files.delete(directory)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }
}
