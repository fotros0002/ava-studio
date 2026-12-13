package com.ava.studio.feature.player

import android.content.ComponentName
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.ava.studio.audio.playback.PlaybackService
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.repository.RecordingRepository
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class PlayerUiState(
    val ready: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val speed: Float = 1f,
    val repeatOne: Boolean = false,
    val muted: Boolean = false,
    val volume: Float = 1f,
    val current: Recording? = null,
    val items: List<Recording> = emptyList(),
    val error: String? = null
) {
    val bookmarks: List<Bookmark> get() = current?.bookmarks ?: emptyList()
    val hasPrev: Boolean get() = items.indexOfFirst { it.id == current?.id } > 0
    val hasNext: Boolean get() {
        val idx = items.indexOfFirst { it.id == current?.id }
        return idx >= 0 && idx < items.size - 1
    }
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RecordingRepository,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    private val targetId: String? = savedStateHandle.get<String>("rid")

    val recordings: StateFlow<List<Recording>> = repository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _ui = MutableStateFlow(PlayerUiState())
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var loadedIds: List<String>? = null

    // Redesign 2026-12-14 (bug #4): opening the detail page from a list row must
    // PLAY IMMEDIATELY — the two-step flow (open page, then tap play) is gone.
    // Only the FIRST load that targets the requested recording auto-plays;
    // later re-syncs (deletes, favorites) never restart playback.
    private var autoPlayPending: Boolean = targetId != null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshUi()
        override fun onPlaybackStateChanged(playbackState: Int) = refreshUi()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshUi()
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = refreshUi()

        // QA fix: a missing/corrupt file used to fail silently.
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _ui.value = _ui.value.copy(
                error = "پخش این فایل ناموفق بود؛ فایل ممکن است حذف یا خراب شده باشد"
            )
            refreshUi()
        }
    }

    init {
        // BUG-003 (device-QA finding, run 49061231094): the old code called
        // future.get() on Dispatchers.Main. The MediaController handshake needs
        // the app main thread (and PlaybackService's callbacks run there too),
        // so blocking on the future froze the main thread until the system
        // gave up: "ANR ... executing service PlaybackService, waited 20001ms".
        // Resolve the future OFF the main thread, then do the controller wiring
        // on Main.
        val future = MediaController.Builder(
            appContext,
            SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        ).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = try { future.get() } catch (_: Exception) { null }
            viewModelScope.launch(Dispatchers.Main) {
                if (c == null) {
                    _ui.value = _ui.value.copy(ready = false)
                    return@launch
                }
                controller = c
                c.addListener(playerListener)
                loadedIds = null
                // PLAY-02 fix: sync the playlist the moment the controller is
                // connected — previously a list emitted before this point was
                // skipped forever and the player stayed empty (silent playback).
                syncPlaylistIfNeeded()
                refreshUi()
            }
        }, { it.run() })
        viewModelScope.launch(Dispatchers.Main) {
            recordings.collect { syncPlaylistIfNeeded() }
        }

        // Position ticker
        viewModelScope.launch(Dispatchers.Main) {
            while (true) {
                refreshUi()
                delay(300)
            }
        }
    }

    /**
     * PLAY-02 fix: the single playlist-sync entry point, safe to call from both
     * the controller-connected path and the recordings collector. Decisions are
     * delegated to the pure [PlaylistSync] planner (unit-tested race scenarios).
     */
    private fun syncPlaylistIfNeeded() {
        val c = controller ?: return
        val list = recordings.value
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = loadedIds,
            listIds = list.map { it.id },
            currentId = c.currentMediaItem?.mediaId,
            targetId = targetId
        )
        when (plan.action) {
            PlaylistSync.Action.NONE -> return
            PlaylistSync.Action.CLEAR -> {
                loadedIds = emptyList()
                c.stop()
                c.clearMediaItems()
                refreshUi()
            }
            PlaylistSync.Action.SET_ITEMS -> {
                val firstLoad = loadedIds == null
                loadedIds = list.map { it.id }
                val resumePosition = c.currentPosition.coerceAtLeast(0)
                val mediaItems = list.map { rec ->
                    MediaItem.Builder()
                        .setUri(android.net.Uri.fromFile(File(rec.filePath)))
                        .setMediaId(rec.id)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(rec.title)
                                .setArtist("AVA Studio")
                                .build()
                        )
                        .build()
                }
                c.setMediaItems(
                    mediaItems,
                    plan.startIndex.coerceIn(0, list.size - 1),
                    if (plan.keepCurrent) resumePosition else 0
                )
                c.prepare()
                if (autoPlayPending && firstLoad && !plan.keepCurrent &&
                    list.getOrNull(plan.startIndex)?.id == targetId
                ) {
                    c.play()
                }
                autoPlayPending = false
                refreshUi()
            }
        }
    }

    private fun refreshUi() {
        val c = controller
        if (c == null) {
            _ui.value = _ui.value.copy(ready = false)
            return
        }
        val list = recordings.value
        val mediaId = c.currentMediaItem?.mediaId
        val current = list.firstOrNull { it.id == mediaId }
        val duration = if (c.duration > 0) c.duration else current?.durationMs ?: 0
        _ui.value = PlayerUiState(
            ready = true,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = duration,
            isPlaying = c.isPlaying,
            speed = c.playbackParameters.speed,
            repeatOne = c.repeatMode == Player.REPEAT_MODE_ONE,
            muted = c.volume == 0f,
            volume = c.volume,
            current = current,
            items = list,
            error = _ui.value.error
        )
    }

    fun dismissError() {
        _ui.value = _ui.value.copy(error = null)
    }

    private fun player(): MediaController? = controller

    fun toggle() {
        player()?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun seekToFraction(fraction: Float) {
        val c = player() ?: return
        val duration = if (c.duration > 0) c.duration else _ui.value.durationMs
        c.seekTo((duration * fraction).toLong().coerceIn(0L, duration))
    }

    fun seekToMs(ms: Long) {
        val c = player() ?: return
        c.seekTo(ms.coerceIn(0L, if (c.duration > 0) c.duration else Long.MAX_VALUE / 2))
    }

    fun seekBy(ms: Long) {
        val c = player() ?: return
        c.seekTo((c.currentPosition + ms).coerceIn(0L, if (c.duration > 0) c.duration else Long.MAX_VALUE / 2))
    }

    fun next() { player()?.seekToNextMediaItem() }
    fun previous() { player()?.seekToPreviousMediaItem() }

    fun setSpeed(speed: Float) {
        player()?.playbackParameters = PlaybackParameters(speed)
    }

    fun toggleRepeat() {
        val c = player() ?: return
        c.repeatMode = if (c.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        refreshUi()
    }

    fun setVolume(volume: Float) {
        player()?.volume = volume
        refreshUi()
    }

    fun toggleMute() {
        val c = player() ?: return
        c.volume = if (c.volume == 0f) 1f else 0f
        refreshUi()
    }

    fun addBookmarkAtCurrent() {
        val rec = _ui.value.current ?: return
        val position = _ui.value.positionMs
        viewModelScope.launch {
            val existing = repository.bookmarksOf(rec.id)
            repository.addBookmark(
                Bookmark(
                    id = UUID.randomUUID().toString(),
                    recordingId = rec.id,
                    title = "نشانک ${existing.size + 1}",
                    timeMs = position
                )
            )
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        viewModelScope.launch { repository.deleteBookmark(bookmark.id) }
    }

    override fun onCleared() {
        controller?.release()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onCleared()
    }
}
