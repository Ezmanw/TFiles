package dev.tfiles.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.FileObserver
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.FsRouter
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.LocalFs
import dev.tfiles.app.data.NeedsShizukuException
import dev.tfiles.app.data.Places
import dev.tfiles.app.data.PlacesLoader
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.extensionOf
import dev.tfiles.app.install.ApkInfoLoader
import dev.tfiles.app.install.InstallCancelled
import dev.tfiles.app.ops.Conflict
import dev.tfiles.app.ops.FileOps
import dev.tfiles.app.ops.Progress
import dev.tfiles.app.shizuku.ShizukuManager
import dev.tfiles.app.shizuku.ShizukuState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

enum class FolderProblem { NeedsShizuku, Unreadable }

data class Folder(val items: List<FileItem>? = null, val problem: FolderProblem? = null)

data class Clip(val paths: List<String>, val move: Boolean)

/** A paste that is waiting for the person to decide what to do about names already taken. */
data class PasteQuestion(val clip: Clip, val target: String, val taken: List<String>)

data class Search(val query: String, val results: List<FileItem> = emptyList(), val running: Boolean = false)

/** A zip waiting to be extracted, from [path] on this phone or [uri] in another app. */
data class Extract(val name: String, val targetDir: String, val path: String? = null, val uri: Uri? = null)

data class BrowserState(
    val stack: List<String>,
    val folders: Map<String, Folder> = emptyMap(),
    val filter: Kind? = null,
    val selection: Set<String> = emptySet(),
    val clip: Clip? = null,
    val question: PasteQuestion? = null,
    val extract: Extract? = null,
    val search: Search? = null,
    val refreshing: Boolean = false,
    val installing: Set<String> = emptySet(),
) {
    val path: String get() = stack.last()
    val folder: Folder get() = folders[path] ?: Folder()
    val selected: List<FileItem>
        get() = (search?.results ?: folder.items).orEmpty().filter { it.path in selection }
}

class BrowserViewModel(private val app: App) : ViewModel() {
    val settings: StateFlow<Settings> = app.settings.state
    val ops = app.ops

    private val _state = MutableStateFlow(BrowserState(stack = listOf(settings.value.startFolder)))
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private val _hasAccess = MutableStateFlow(Environment.isExternalStorageManager())
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    private var observer: FileObserver? = null
    private var searchJob: Job? = null
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        viewModelScope.launch {
            state.map { it.path }.distinctUntilChanged().collect(::watch)
        }
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            changes.debounce(250).collect { load(state.value.path) }
        }
        viewModelScope.launch {
            ShizukuManager.state.collect { if (it == ShizukuState.Ready) load(state.value.path) }
        }
    }

    fun updateSettings(change: (Settings) -> Settings) = app.settings.update(change)

    // region Folders

    /** Called whenever the app comes to the front, since anything may have changed meanwhile. */
    fun onResume() {
        _hasAccess.value = Environment.isExternalStorageManager()
        ShizukuManager.refresh()
        ApkInfoLoader.installsChanged()
        if (hasAccess.value) {
            viewModelScope.launch {
                val start = state.value.stack.singleOrNull()
                if (start != null && start == settings.value.startFolder && !FsRouter.isRestricted(start)) {
                    // The start folder may be gone, or on a card that was taken out.
                    val exists = withContext(Dispatchers.IO) { File(start).isDirectory }
                    if (!exists) _state.update { it.copy(stack = listOf(fallbackFolder())) }
                }
                load(state.value.path)
            }
        }
    }

    private fun fallbackFolder() =
        Settings.defaultStartFolder.takeIf { File(it).isDirectory } ?: Settings.storageRoot

    fun open(path: String) {
        if (path == state.value.path && state.value.search == null) return
        searchJob?.cancel()
        _state.update {
            // Going somewhere already on the stack goes back to it, so back never loops.
            val known = it.stack.indexOf(path)
            val stack = if (known >= 0) it.stack.take(known + 1) else it.stack + path
            it.copy(stack = stack, filter = null, selection = emptySet(), search = null)
        }
        load(path)
    }

    /** Starts over at [path], with nothing to go back to. */
    fun jumpTo(path: String, filter: Kind? = null) {
        searchJob?.cancel()
        _state.update { it.copy(stack = listOf(path), filter = filter, selection = emptySet(), search = null) }
        load(path)
    }

    fun back() {
        if (state.value.stack.size < 2) return
        _state.update { it.copy(stack = it.stack.dropLast(1), filter = null, selection = emptySet()) }
        load(state.value.path)
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            load(state.value.path).join()
            // Long enough for the indicator to be seen doing something.
            delay(300)
            _state.update { it.copy(refreshing = false) }
        }
    }

    private fun load(path: String): Job = viewModelScope.launch {
        val folder = withContext(Dispatchers.IO) {
            try {
                FsRouter.of(path).list(path)?.let { Folder(it) } ?: Folder(problem = FolderProblem.Unreadable)
            } catch (_: NeedsShizukuException) {
                Folder(problem = FolderProblem.NeedsShizuku)
            } catch (_: IOException) {
                Folder(problem = FolderProblem.Unreadable)
            }
        }
        _state.update { state ->
            val present = folder.items.orEmpty().mapTo(HashSet()) { it.path }
            state.copy(
                folders = state.folders.filterKeys { it in state.stack } + (path to folder),
                selection = if (path == state.path && state.search == null) {
                    state.selection.filterTo(LinkedHashSet()) { it in present }
                } else {
                    state.selection
                },
            )
        }
    }

    private fun watch(path: String) {
        observer?.stopWatching()
        val events = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or
            FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE
        observer = object : FileObserver(File(path), events) {
            override fun onEvent(event: Int, name: String?) {
                changes.tryEmit(Unit)
            }
        }.also { it.startWatching() }
    }

    override fun onCleared() {
        observer?.stopWatching()
    }

    suspend fun places(): Places = withContext(Dispatchers.IO) { PlacesLoader.load(app) }

    // endregion
    // region Filter, search and selection

    fun setFilter(kind: Kind?) = _state.update { it.copy(filter = kind, selection = emptySet()) }

    fun openSearch() = _state.update { it.copy(search = Search(""), selection = emptySet()) }

    fun closeSearch() {
        searchJob?.cancel()
        _state.update { it.copy(search = null, selection = emptySet()) }
    }

    fun search(query: String) {
        searchJob?.cancel()
        val words = query.trim().split(' ').filter { it.isNotEmpty() }
        _state.update {
            it.copy(
                search = Search(query, if (words.isEmpty()) emptyList() else it.search?.results.orEmpty(), words.isNotEmpty()),
                selection = emptySet(),
            )
        }
        if (words.isEmpty()) return
        val root = state.value.path
        val hidden = settings.value.showHidden
        searchJob = viewModelScope.launch {
            delay(150)
            val found = mutableListOf<FileItem>()
            fun publish(running: Boolean) =
                _state.update { state -> state.copy(search = state.search?.copy(results = found.toList(), running = running)) }
            withContext(Dispatchers.IO) {
                val queue = ArrayDeque(listOf(root))
                var published = System.nanoTime()
                while (queue.isNotEmpty() && found.size < MAX_RESULTS) {
                    ensureActive()
                    val folder = queue.removeFirst()
                    val items = try {
                        FsRouter.of(folder).list(folder).orEmpty()
                    } catch (_: IOException) {
                        emptyList()
                    }
                    for (item in items) {
                        if (item.isHidden && !hidden) continue
                        if (words.all { item.name.contains(it, ignoreCase = true) }) found += item
                        if (item.isDir && !FsRouter.of(root).isLink(item.path)) queue += item.path
                    }
                    if (System.nanoTime() - published > 200_000_000L) {
                        ensureActive()
                        published = System.nanoTime()
                        publish(running = true)
                    }
                }
            }
            publish(running = false)
        }
    }

    fun toggleSelected(path: String) = _state.update {
        it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path)
    }

    fun select(paths: Collection<String>) = _state.update { it.copy(selection = it.selection + paths) }

    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    // endregion
    // region File operations

    private fun afterChange() {
        load(state.value.path)
        state.value.search?.let { if (it.query.isNotEmpty()) search(it.query) }
    }

    fun hold(paths: List<String>, move: Boolean) =
        _state.update { it.copy(clip = Clip(paths, move), selection = emptySet()) }

    fun dropClip() = _state.update { it.copy(clip = null) }

    fun paste() {
        val clip = state.value.clip ?: return
        val target = state.value.path
        viewModelScope.launch {
            val taken = withContext(Dispatchers.IO) {
                runCatching { app.fileOps.conflicts(clip.paths, target) }.getOrDefault(emptyList())
            }
            if (taken.isEmpty()) {
                paste(clip, target, Conflict.KeepBoth)
            } else {
                _state.update { it.copy(question = PasteQuestion(clip, target, taken)) }
            }
        }
    }

    /** Null means the person backed out, which keeps the files on the clipboard. */
    fun answer(conflict: Conflict?) {
        val question = state.value.question ?: return
        _state.update { it.copy(question = null) }
        if (conflict != null) paste(question.clip, question.target, conflict)
    }

    private fun paste(clip: Clip, target: String, conflict: Conflict) {
        _state.update { it.copy(clip = null) }
        val count = files(clip.paths.size)
        ops.run(
            title = if (clip.move) "Moving $count" else "Copying $count",
            total = { app.fileOps.totalSize(clip.paths) },
            onDone = ::afterChange,
        ) { progress ->
            if (clip.move) {
                app.fileOps.move(clip.paths, target, conflict, progress)
                "Moved $count"
            } else {
                app.fileOps.copy(clip.paths, target, conflict, progress)
                "Copied $count"
            }
        }
    }

    fun delete(paths: List<String>) {
        clearSelection()
        ops.run("Deleting ${files(paths.size)}", onDone = ::afterChange) { progress ->
            app.fileOps.delete(paths, progress)
            "Deleted ${files(paths.size)}"
        }
    }

    fun rename(path: String, name: String) {
        clearSelection()
        ops.run("Renaming", onDone = ::afterChange) {
            app.fileOps.rename(path, name)
            null
        }
    }

    fun createFolder(name: String) {
        val parent = state.value.path
        ops.run("Creating folder", onDone = ::afterChange) {
            app.fileOps.createFolder(parent, name)
            null
        }
    }

    fun zip(paths: List<String>) {
        val target = state.value.path
        clearSelection()
        ops.run("Compressing", total = { app.fileOps.totalSize(paths) }, onDone = ::afterChange) { progress ->
            "Created ${FileOps.nameOf(app.fileOps.zip(paths, target, progress))}"
        }
    }

    /** Asks how to extract a zip that's already on this phone. */
    fun askToExtract(item: FileItem) =
        _state.update { it.copy(extract = Extract(item.name, FileOps.parentOf(item.path), path = item.path)) }

    /** Asks how to extract a zip that another app shared. It always goes to Downloads. */
    fun askToExtract(uri: Uri) {
        val downloads = Settings.defaultStartFolder
        jumpTo(downloads)
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { sharedName(uri) }
            if (Kind.of(name) == Kind.Apk) {
                ops.say("That's an app, not a zip. Save it to Downloads to install it here.")
            } else {
                _state.update { it.copy(extract = Extract(name, downloads, uri = uri)) }
            }
        }
    }

    fun cancelExtract() = _state.update { it.copy(extract = null) }

    /** The name comes from another app, so it's only used when it's a safe one. */
    private fun sharedName(uri: Uri): String {
        val name = try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: RuntimeException) {
            null
        }
        return name?.trim()?.takeIf { FileOps.nameProblem(it) == null } ?: "Archive.zip"
    }

    fun extract(request: Extract) {
        val options = settings.value
        var apps = emptyList<FileItem>()
        ops.run(
            "Extracting ${request.name}",
            onDone = {
                afterChange()
                install(apps)
            },
        ) { progress ->
            // Reading a zip properly needs a real file, which a shared one isn't.
            val direct = request.path?.takeIf { FsRouter.of(it) === LocalFs }
            val copy = if (direct == null) File(app.cacheDir, "incoming/${UUID.randomUUID()}.zip") else null
            try {
                copy?.parentFile?.mkdirs()
                copy?.let { file -> openArchive(request).use { copyWithProgress(it, file, request.name, progress) } }
                val files = app.fileOps.unzip(
                    archive = copy ?: File(direct!!),
                    targetDir = request.targetDir,
                    folderName = if (options.extractToFolder) FileOps.stem(request.name) else null,
                    progress = progress,
                )
                val found = files.filter { Kind.of(it) == Kind.Apk }
                if (options.installAfterExtract) apps = found.mapNotNull { FsRouter.of(it).stat(it) }
                when {
                    options.installAfterExtract && found.isEmpty() -> "Extracted ${files(files.size)}. There are no apps in it."
                    else -> "Extracted ${files(files.size)}"
                }
            } finally {
                copy?.delete()
            }
        }
    }

    private fun openArchive(request: Extract): InputStream = try {
        request.uri?.let { app.contentResolver.openInputStream(it) }
            ?: request.path?.let { FsRouter.of(it).read(it) }
    } catch (e: SecurityException) {
        throw IOException("The other app didn't give access to this file", e)
    } ?: throw IOException("Can't read ${request.name}")

    /** Reports no bytes, only a name, so that this part can be cancelled too. */
    private fun copyWithProgress(input: InputStream, file: File, name: String, progress: Progress) =
        file.outputStream().use { output ->
            val buffer = ByteArray(1 shl 18)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                progress.advance(name, 0)
            }
        }

    private fun files(count: Int) = if (count == 1) "1 item" else "$count items"

    // endregion
    // region Installing

    fun install(items: List<FileItem>) {
        val waiting = items.filter { it.kind == Kind.Apk && it.path !in state.value.installing }
        if (waiting.isEmpty()) return
        _state.update { it.copy(installing = it.installing + waiting.map(FileItem::path), selection = emptySet()) }
        // Not tied to the screen: an install carries on when the app is closed.
        app.scope.launch {
            for (item in waiting) {
                try {
                    val shizuku = if (settings.value.shizukuInstall) ShizukuManager.service() else null
                    app.installer.install(item, shizuku)
                    val label = ApkInfoLoader.cached(item)?.label ?: item.name
                    if (settings.value.deleteAfterInstall) {
                        app.fileOps.delete(listOf(item.path)) { _, _ -> }
                        ops.say("Installed $label and deleted its APK")
                    } else {
                        ops.say("Installed $label")
                    }
                } catch (_: InstallCancelled) {
                    // They know. They pressed cancel.
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ops.say(e.message ?: "Couldn't install ${item.name}")
                } finally {
                    _state.update { it.copy(installing = it.installing - item.path) }
                }
            }
            load(state.value.path)
        }
    }

    // endregion
    // region Other apps

    fun view(context: Context, item: FileItem, chooser: Boolean = false) = withUris(listOf(item)) { uris ->
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uris.single(), mimeType(item.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        start(context, if (chooser) Intent.createChooser(intent, item.name) else intent, "No app can open this file")
    }

    fun share(context: Context, items: List<FileItem>) {
        val files = items.filter { !it.isDir }
        if (files.isEmpty()) {
            ops.say("Folders can't be shared. Compress them first.")
            return
        }
        withUris(files) { uris ->
            val types = files.map { mimeType(it.name) }.distinct()
            val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
                .setType(types.singleOrNull() ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) {
                intent.putExtra(Intent.EXTRA_STREAM, uris.single())
            } else {
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            start(context, Intent.createChooser(intent, null), "Nothing to share with")
            clearSelection()
        }
    }

    fun launchApp(context: Context, packageName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) ops.say("This app has no screen to open") else start(context, intent, "Can't open this app")
    }

    private fun start(context: Context, intent: Intent, failure: String) {
        try {
            context.startActivity(intent)
        } catch (_: RuntimeException) {
            ops.say(failure)
        }
    }

    /** Other apps can't read what only Shizuku can, so those files are copied out first. */
    private fun withUris(items: List<FileItem>, use: (List<Uri>) -> Unit) {
        viewModelScope.launch {
            val uris = try {
                withContext(Dispatchers.IO) {
                    items.map { item ->
                        val fs = FsRouter.of(item.path)
                        val file = if (fs === LocalFs && item.path.startsWith("/storage/")) {
                            File(item.path)
                        } else {
                            File(app.cacheDir, "shared/${UUID.randomUUID()}/${item.name}").also { copy ->
                                copy.parentFile?.mkdirs()
                                fs.read(item.path).use { input -> copy.outputStream().use { input.copyTo(it) } }
                            }
                        }
                        FileProvider.getUriForFile(app, "${app.packageName}.files", file)
                    }
                }
            } catch (e: IOException) {
                ops.say(e.message ?: "Can't read that file")
                return@launch
            }
            use(uris)
        }
    }

    // endregion

    companion object {
        private const val MAX_RESULTS = 500

        fun mimeType(name: String): String {
            val extension = extensionOf(name)
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: when (Kind.of(name)) {
                Kind.Document -> "text/plain"
                Kind.Image -> "image/*"
                Kind.Video -> "video/*"
                Kind.Audio -> "audio/*"
                else -> "application/octet-stream"
            }
        }
    }
}
