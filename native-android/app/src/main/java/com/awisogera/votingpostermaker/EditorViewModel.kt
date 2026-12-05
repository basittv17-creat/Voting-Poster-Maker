package com.awisogera.votingpostermaker

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CutoutPreview(val documentId: String, val layerId: String, val original: String, val image: String, val temporary: Boolean = true)

private sealed interface PersistenceAction {
    data class Save(val document: PosterDocument) : PersistenceAction
    data class Delete(val id: String, val completion: CompletableDeferred<Unit>) : PersistenceAction
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ProjectStore(app)
    val renderer = PosterRenderer(app, store)
    val exporter = PosterExport(app, renderer)
    val projects = store.projects
    private val _document = MutableStateFlow<PosterDocument?>(null)
    val document = _document.asStateFlow()
    val notice = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val cutout = MutableStateFlow<CutoutPreview?>(null)
    private val _clipboard = MutableStateFlow<PosterLayer?>(null)
    val clipboard = _clipboard.asStateFlow()

    fun copyLayer(layer: PosterLayer) { _clipboard.value = layer }
    fun pasteLayer() { _clipboard.value?.let { add(it.duplicate()) } }
    private var cutoutJob: Job? = null
    private var cutoutRequest = 0L
    private val history = ArrayDeque<PosterDocument>()
    private val future = ArrayDeque<PosterDocument>()
    private val persistence = Channel<PersistenceAction>(Channel.UNLIMITED)
    private var gestureStart: PosterDocument? = null

    init {
        viewModelScope.launch {
            var deferred: PersistenceAction? = null
            while (true) {
                val action = deferred ?: persistence.receive()
                deferred = null
                when (action) {
                    is PersistenceAction.Save -> {
                        // A slider can emit many complete documents per second. Persist only
                        // the newest queued snapshot for each project before the next delete.
                        val latest = linkedMapOf(action.document.id to action.document)
                        while (true) {
                            val queued = persistence.tryReceive().getOrNull() ?: break
                            if (queued is PersistenceAction.Save) {
                                latest[queued.document.id] = queued.document
                            } else {
                                deferred = queued
                                break
                            }
                        }
                        latest.values.forEach { document ->
                            try {
                                withContext(Dispatchers.IO) { store.save(document) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                notice.value = "Autosave failed. Your current design remains available."
                            }
                        }
                    }
                    is PersistenceAction.Delete -> {
                        try {
                            withContext(Dispatchers.IO) { store.delete(action.id) }
                            action.completion.complete(Unit)
                        } catch (e: CancellationException) {
                            action.completion.completeExceptionally(e)
                            throw e
                        } catch (e: Exception) {
                            action.completion.completeExceptionally(e)
                        }
                    }
                }
            }
        }
    }

    private fun save(doc: PosterDocument) {
        persistence.trySend(PersistenceAction.Save(doc))
    }

    fun deleteSaved(item: SavedPoster) = viewModelScope.launch {
        val completion = CompletableDeferred<Unit>()
        try {
            persistence.send(PersistenceAction.Delete(item.id, completion))
            completion.await()
            if (_document.value?.id == item.id) {
                cancelCutout()
                _document.value = null
                history.clear()
                future.clear()
                gestureStart = null
            }
            notice.value = "Design deleted."
        } catch (e: CancellationException) {
            completion.cancel(e)
            throw e
        } catch (_: Exception) {
            notice.value = "Could not delete this design."
        }
    }

    fun duplicateSaved(item: SavedPoster) = viewModelScope.launch {
        try {
            val duplicate = withContext(Dispatchers.IO) { store.read(item).duplicateProject() }
            persistence.send(PersistenceAction.Save(duplicate))
            notice.value = "Design duplicated."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            notice.value = "Could not duplicate this design."
        }
    }

    fun open(doc: PosterDocument) {
        cancelCutout()
        history.clear()
        future.clear()
        gestureStart = null
        _document.value = doc
        save(doc)
    }

    fun open(item: SavedPoster): Boolean = runCatching { open(store.read(item)) }.isSuccess.also {
        if (!it) notice.value = "This design could not be opened."
    }

    fun edit(change: (PosterDocument) -> PosterDocument) {
        val old = _document.value ?: return
        val next = change(old)
        if (old == next) return
        remember(old)
        _document.value = next
        save(next)
    }

    private fun remember(old: PosterDocument) {
        history.addLast(old)
        if (history.size > 60) history.removeFirst()
        future.clear()
    }

    fun select(id: String?) {
        val doc = _document.value ?: return
        if (id == doc.selectedId) return
        _document.value = doc.copy(selectedId = id).also(::save)
    }

    fun undo() {
        val current = _document.value ?: return
        val prior = history.removeLastOrNull() ?: return
        future.addLast(current)
        _document.value = prior
        save(prior)
    }

    fun redo() {
        val current = _document.value ?: return
        val next = future.removeLastOrNull() ?: return
        history.addLast(current)
        _document.value = next
        save(next)
    }

    fun layer(id: String, change: (PosterLayer) -> PosterLayer) = edit { it.updateLayer(id, change) }
    fun add(layer: PosterLayer) = edit { it.copy(layers = it.layers + layer, selectedId = layer.id) }

    fun remove(layer: PosterLayer) = edit { doc ->
        val list = if (layer.slot == null) doc.layers.filterNot { it.id == layer.id }
        else doc.updateLayer(layer.id) { it.copy(asset = null, cutout = null) }.layers
        doc.copy(layers = list, selectedId = if (layer.slot == null) null else layer.id)
    }

    fun reorder(id: String, delta: Int) = edit { doc ->
        val layers = doc.layers.toMutableList()
        val from = layers.indexOfFirst { it.id == id }
        if (from < 0) doc else {
            val to = (from + delta).coerceIn(layers.indices)
            layers.add(to, layers.removeAt(from))
            doc.copy(layers = layers)
        }
    }

    fun startGesture() { gestureStart = _document.value }

    fun transform(id: String, dx: Float, dy: Float, zoom: Float, degrees: Float) {
        val doc = _document.value ?: return
        _document.value = doc.updateLayer(id) {
            if (it.locked) it else it.copy(x = (it.x + dx).coerceIn(0f, 1200f),
                y = (it.y + dy).coerceIn(0f, 900f), scale = (it.scale * zoom).coerceIn(.15f, 6f),
                rotation = (it.rotation + degrees) % 360f)
        }
    }

    fun endGesture() {
        val start = gestureStart ?: return
        gestureStart = null
        val doc = _document.value ?: return
        if (start.id != doc.id || start.layers == doc.layers) return
        remember(start)
        save(doc)
    }

    fun import(uri: Uri, target: String, documentId: String) = viewModelScope.launch {
        var importedAsset: String? = null
        var retained = false
        try {
            val asset = store.import(uri)
            importedAsset = asset
            val valid = withContext(Dispatchers.IO) {
                if (target.startsWith("font:")) {
                    runCatching { Typeface.createFromFile(store.asset(asset)) }.isSuccess
                } else {
                    renderer.load(asset, 256)?.let { bitmap ->
                        bitmap.recycle()
                        true
                    } ?: false
                }
            }
            if (!valid) {
                notice.value = "Choose a supported image or font file."
                return@launch
            }

            val current = _document.value
            if (current?.id != documentId) return@launch
            val next = when {
                target == "global" -> current.copy(background = Backdrop(image = asset))
                target == "new" -> {
                    val layer = PosterLayer(kind = LayerKind.PHOTO, name = "Imported image", asset = asset)
                    current.copy(layers = current.layers + layer, selectedId = layer.id)
                }
                target.startsWith("background:") -> {
                    val id = target.substringAfter(':')
                    val photo = current.layers.firstOrNull {
                        it.id == id && it.kind == LayerKind.PHOTO && !it.locked
                    }
                    if (photo == null) {
                        notice.value = "Select an unlocked photo before importing a background."
                        return@launch
                    }
                    current.updateLayer(id) { it.copy(backdrop = Backdrop(image = asset)) }
                }
                target.startsWith("font:") -> {
                    val id = target.substringAfter(':')
                    val textLayer = current.layers.firstOrNull {
                        it.id == id && it.kind in listOf(LayerKind.TEXT, LayerKind.VS) && !it.locked
                    }
                    if (textLayer == null) {
                        notice.value = "Select an unlocked text layer before importing a font."
                        return@launch
                    }
                    current.updateLayer(id) { it.copy(fontAsset = asset) }
                }
                else -> {
                    val photo = current.layers.firstOrNull {
                        it.id == target && it.kind == LayerKind.PHOTO && !it.locked
                    }
                    if (photo == null) {
                        notice.value = "The selected photo slot is no longer available."
                        return@launch
                    }
                    current.updateLayer(target) { it.copy(asset = asset, cutout = null) }
                        .copy(selectedId = target)
                }
            }
            edit { latest -> if (latest.id == documentId) next else latest }
            retained = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            notice.value = "This device does not have enough memory to import that file."
        } catch (e: Exception) {
            notice.value = e.message ?: "Import failed."
        } finally {
            if (!retained) importedAsset?.let { key ->
                withContext(NonCancellable + Dispatchers.IO) { store.asset(key).delete() }
            }
        }
    }

    fun startManualMask(layer: PosterLayer) {
        val doc = _document.value ?: return
        val original = layer.asset ?: return
        if (cutout.value?.layerId == layer.id) return
        cancelCutout()
        cutout.value = CutoutPreview(doc.id, layer.id, original, layer.cutout ?: original, temporary = false)
    }

    fun segment(layer: PosterLayer) {
        val doc = _document.value ?: return
        val key = layer.asset ?: return
        if (busy.value) return
        cancelCutout()
        val request = cutoutRequest
        busy.value = true
        cutoutJob = viewModelScope.launch {
            try {
                val output = BackgroundCutout(store, renderer).create(key)
                cutout.value = CutoutPreview(doc.id, layer.id, key, output)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = e.message ?: "Background removal failed."
            } catch (_: OutOfMemoryError) {
                notice.value = "This device does not have enough memory to remove the background."
            } finally {
                if (request == cutoutRequest) busy.value = false
            }
        }
    }

    internal suspend fun replaceCutoutPreview(preview: CutoutPreview, bitmap: Bitmap) {
        check(cutout.value == preview)
        val target = store.newAsset()
        var retained = false
        try {
            withContext(Dispatchers.IO) {
                target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
            check(cutout.value == preview)
            cutout.value = preview.copy(image = target.name, temporary = true)
            retained = true
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                if (!retained) target.delete() else if (preview.temporary) store.asset(preview.image).delete()
            }
        }
    }

    fun applyCutout() {
        val preview = cutout.value ?: return
        if (preview.temporary && _document.value?.id == preview.documentId &&
            _document.value?.layers?.find { it.id == preview.layerId }?.asset == preview.original) {
            layer(preview.layerId) { it.copy(cutout = preview.image) }
            cutout.value = null
        } else cancelCutout()
    }

    fun cancelCutout() {
        cutoutRequest++
        cutoutJob?.cancel()
        busy.value = false
        cutout.value?.takeIf { it.temporary }?.let { preview ->
            viewModelScope.launch(Dispatchers.IO) { store.asset(preview.image).delete() }
        }
        cutout.value = null
    }
}
