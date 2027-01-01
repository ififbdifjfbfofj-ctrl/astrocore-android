package com.astrocore.processing

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Owns processing state, source selection, imports, and one cancellable IO job. */
class ProcessingRepository(context: Context) {
    private val appContext = context.applicationContext
    private val engine = ProcessingEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _uiState = MutableStateFlow(ProcessingUiState())
    val uiState: StateFlow<ProcessingUiState> = _uiState.asStateFlow()

    private var job: Job? = null
    private var cancellation: ProcessingCancellation? = null
    private var generation = 0L
    private var closed = false

    init {
        reloadFiles()
    }

    fun refreshFiles() {
        if (!closed) reloadFiles()
    }

    fun toggleFile(path: String) {
        if (closed || uiState.value.running) return
        _uiState.update { state ->
            val selected = if (path in state.selectedPaths) {
                state.selectedPaths - path
            } else {
                state.selectedPaths + path
            }
            state.copy(selectedPaths = selected, error = null)
        }
    }

    fun selectAll() {
        if (closed || uiState.value.running) return
        _uiState.update { state ->
            state.copy(
                selectedPaths = state.availableFiles.map { it.path }.toSet(),
                error = null
            )
        }
    }

    fun clearSelection() {
        if (closed || uiState.value.running) return
        _uiState.update { it.copy(selectedPaths = emptySet(), error = null) }
    }

    fun startProcessing(settings: ProcessingSettings) {
        if (closed || job?.isActive == true) return
        val state = uiState.value
        val selected = state.availableFiles.filter { it.path in state.selectedPaths }
        if (selected.size < 2) {
            _uiState.update {
                it.copy(status = ProcessingStatus.FAILED, error = "Select at least two DNG frames")
            }
            return
        }
        val token = ProcessingCancellation()
        val currentGeneration = ++generation
        cancellation = token
        job = scope.launch {
            _uiState.update {
                it.copy(
                    status = ProcessingStatus.RUNNING,
                    progress = 0.0f,
                    message = "Preparing ${selected.size} frames",
                    result = null,
                    error = null
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    engine.process(
                        files = selected,
                        settings = settings,
                        outputDirectory = outputDirectory(),
                        cancellation = token,
                        onProgress = { progress, message ->
                            if (generation == currentGeneration) {
                                _uiState.update {
                                    it.copy(progress = progress, message = message)
                                }
                            }
                        }
                    )
                }
                if (generation == currentGeneration) {
                    _uiState.update {
                        it.copy(
                            status = ProcessingStatus.SUCCEEDED,
                            progress = 1.0f,
                            message = "Processed ${result.frameCount} frames",
                            result = result,
                            error = null
                        )
                    }
                }
            } catch (error: CancellationException) {
                if (generation == currentGeneration) {
                    _uiState.update {
                        it.copy(
                            status = ProcessingStatus.CANCELLED,
                            message = "Processing cancelled; source frames were preserved",
                            error = null
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation == currentGeneration) {
                    _uiState.update {
                        it.copy(
                            status = ProcessingStatus.FAILED,
                            message = "Processing failed",
                            error = error.displayMessage()
                        )
                    }
                }
            } finally {
                if (generation == currentGeneration) {
                    job = null
                    cancellation = null
                }
            }
        }
    }

    fun cancel() {
        if (job?.isActive != true) return
        cancellation?.cancel()
        _uiState.update { it.copy(message = "Cancelling processing…") }
    }

    /** Copies picker content into app-private storage; no persistable URI is required. */
    fun importFiles(uris: List<Uri>) {
        if (closed || uris.isEmpty() || job?.isActive == true) return
        scope.launch {
            _uiState.update { it.copy(message = "Importing selected files…", error = null) }
            try {
                val imported = withContext(Dispatchers.IO) { uris.map { copyToInbox(it) } }
                val files = reloadFiles()
                val importedPaths = imported.map { it.absolutePath }.toSet()
                _uiState.update { state ->
                    state.copy(
                        availableFiles = files,
                        selectedPaths = state.selectedPaths + importedPaths,
                        message = "Imported ${imported.size} file(s)",
                        error = null
                    )
                }
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(status = ProcessingStatus.FAILED, error = error.displayMessage())
                }
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        generation++
        cancellation?.cancel()
        scope.cancel()
    }

    private fun reloadFiles(): List<ProcessingFile> {
        val files = (listOf(captureDirectory(), importDirectory())).flatMap { directory ->
            directory.listFiles()?.asList().orEmpty()
                .filter { it.isFile && it.extension.lowercase() in SOURCE_EXTENSIONS }
                .map { file ->
                    ProcessingFile(
                        name = file.name,
                        path = file.absolutePath,
                        sizeBytes = file.length(),
                        lastModifiedMillis = file.lastModified()
                    )
                }
        }.sortedWith(compareBy<ProcessingFile> { it.lastModifiedMillis }.thenBy { it.name })
        val paths = files.map { it.path }.toSet()
        _uiState.update { state ->
            state.copy(
                availableFiles = files,
                selectedPaths = state.selectedPaths.intersect(paths)
            )
        }
        return files
    }

    private fun copyToInbox(uri: Uri): File {
        val resolver = appContext.contentResolver
        val displayName = resolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
            name to size
        }
        val reportedSize = displayName?.second
        if (reportedSize != null && reportedSize > MAX_IMPORT_BYTES) {
            throw IOException("Imported file exceeds the 512 MB limit")
        }
        val safeName = File(displayName?.first ?: "imported-image").name
            .ifBlank { "imported-image" }
        val directory = importDirectory()
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Could not create import directory")
        }
        val target = File(directory, "${UUID.randomUUID()}_$safeName")
        val temporary = File(directory, "${target.name}.partial")
        val input = resolver.openInputStream(uri)
            ?: throw IOException("Could not open selected content: $uri")
        try {
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMPORT_BYTES) {
                            throw IOException("Imported file exceeds the 512 MB limit")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (!temporary.renameTo(target)) {
                throw IOException("Could not finalize imported file")
            }
            return target
        } catch (error: Throwable) {
            temporary.delete()
            target.delete()
            throw error
        } finally {
            // The input stream is closed by use above, including open failures after it.
        }
    }

    private fun captureDirectory(): File {
        val pictures = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        return File(pictures ?: File(appContext.filesDir, "pictures"), "AstroCore")
    }

    private fun importDirectory(): File = File(appContext.filesDir, "processing/inbox")

    private fun outputDirectory(): File {
        val pictures = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        val base = pictures ?: File(appContext.filesDir, "pictures")
        return File(base, "AstroCore/Processed")
    }

    private fun Throwable.displayMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

    private companion object {
        const val MAX_IMPORT_BYTES = 512L * 1024L * 1024L
        val SOURCE_EXTENSIONS = setOf("dng", "tif", "tiff")
    }
}
