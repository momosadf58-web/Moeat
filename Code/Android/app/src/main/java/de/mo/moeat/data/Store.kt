package de.mo.moeat.data

import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.checkState
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persists local data in the supplied app files directory. */
class Store(filesDir: File) {
    private val directory = filesDir.toPath()
    private val database = directory.resolve("moeat.json")
    private val backup = directory.resolve("moeat.bak.json")
    private val keyFile = directory.resolve("gemini.key")
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Where a loaded state came from: the main file, the backup or nothing (fresh start). */
    enum class Source { MAIN, BACKUP, EMPTY }

    /** Loads the latest state, falling back to the previous snapshot if needed. */
    fun load(): MoeatState = loadWithSource().first

    /** Like [load], and also reports which file the state came from. */
    fun loadWithSource(): Pair<MoeatState, Source> = synchronized(lock) {
        val primary = read(database)
        if (primary == null) {
            return@synchronized read(backup)?.let { decode(it) to Source.BACKUP } ?: (MoeatState() to Source.EMPTY)
        }
        try {
            decode(primary) to Source.MAIN
        } catch (error: IllegalArgumentException) {
            // The next save keeps the damaged primary aside instead of overwriting it.
            backedUp = false
            val previous = read(backup) ?: throw error
            decode(previous) to Source.BACKUP
        }
    }

    private var backedUp = false

    /**
     * Atomically saves state. Only the first save of a session that finds a primary file backs it up;
     * later saves skip re-reading and decoding the old file.
     */
    fun save(state: MoeatState) = synchronized(lock) {
        val bytes = json.encodeToString(state).toByteArray(Charsets.UTF_8)
        if (!backedUp) {
            val previous = read(database)
            // A damaged primary must not overwrite a usable backup, and is kept aside instead of being lost.
            if (previous != null) {
                if (isReadableState(previous)) writeAtomically(backup, previous)
                else putAside(database)
                backedUp = true
            }
        }
        writeAtomically(database, bytes)
    }

    /** Moves both data files aside as `*.kaputt-<time>` so the app can start fresh when neither is readable. */
    fun startOver() = synchronized(lock) {
        putAside(database)
        putAside(backup)
    }

    private fun putAside(path: Path) {
        if (Files.exists(path)) {
            Files.move(path, directory.resolve("${path.fileName}.kaputt-${System.currentTimeMillis()}"), REPLACE_EXISTING)
        }
    }

    /** Reads the separately stored Gemini key, if configured. */
    fun loadGeminiKey(): String? = synchronized(lock) { read(keyFile)?.toString(Charsets.UTF_8) }

    /** Stores the Gemini key separately. Passing null or a blank value clears it. */
    fun saveGeminiKey(key: String?) {
        synchronized(lock) {
            if (key.isNullOrBlank()) Files.deleteIfExists(keyFile)
            else writeAtomically(keyFile, key.toByteArray(Charsets.UTF_8))
        }
    }

    private fun decode(bytes: ByteArray): MoeatState = checkState(json.decodeFromString(bytes.toString(Charsets.UTF_8))).state

    private fun isReadableState(bytes: ByteArray): Boolean = try {
        decode(bytes)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun read(path: Path): ByteArray? = try {
        Files.readAllBytes(path)
    } catch (_: NoSuchFileException) {
        null
    }

    private fun writeAtomically(target: Path, bytes: ByteArray) {
        Files.createDirectories(directory)
        val temporary = Files.createTempFile(directory, target.fileName.toString(), ".tmp")
        try {
            temporary.toFile().outputStream().use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private companion object {
        val lock = Any()
    }
}

/**
 * Files in `photos/` that no recipe of [state] refers to. Empty unless the state came from the main file and
 * still refers to at least one photo, so a backup, an empty fresh start or a lost reference list never deletes photos.
 */
fun orphanedPhotos(filesDir: File, state: MoeatState, source: Store.Source): List<File> {
    if (source != Store.Source.MAIN || state.recipePhotos.isEmpty()) return emptyList()
    val used = state.recipePhotos.values.mapTo(hashSetOf()) { File(filesDir, it).canonicalPath }
    return File(filesDir, "photos").listFiles().orEmpty().filter { it.isFile && it.canonicalPath !in used }
}
