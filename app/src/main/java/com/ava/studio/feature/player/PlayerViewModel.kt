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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val error: String? = null,
    val current: Recording? = null,
    val items: List<Recording> = emptyList()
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
    private val transcriptRepository: com.ava.studio.domain.repository.TranscriptRepository,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    private val targetId: String? = savedStateHandle.get<String>("rid")

    val recordings: StateFlow<List<Recording>> = repository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _ui = MutableStateFlow(PlayerUiState())
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    /** آیا ضبطِ در حال پخش متن دارد؟ (CTA مشاهده متن / تبدیل به متن) */
    val hasTranscript: StateFlow<Boolean> = combine(
        _ui,
        transcriptRepository.observeAll()
    ) { state, transcripts ->
        val rid = state.current?.id ?: return@combine false
        transcripts.any { it.recordingId == rid }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), false)

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var loadedIds: List<String>? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshUi()
        override fun onPlaybackStateChanged(playbackState: Int) = refreshUi()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshUi()
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = refreshUi()

        // A deleted/corrupt/unsupported file must surface a clear message,
        // never a silent stop or a crash (P0-A of Issue #7).
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _ui.value = _ui.value.copy(
                error = com.ava.studio.core.common.PlaybackErrorMapper.messageFor(error),
                isPlaying = false
            )
        }
    }

    init {
        viewModelScope.launch(Dispatchers.Main) {
            val future = MediaController.Builder(
                appContext,
                SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
            ).buildAsync()
            controllerFuture = future
            try {
                // MediaController connection can take time while Android binds the
                // playback service. Never block the main thread waiting for it, and
                // never wait forever — a hung bind must not leak the controller.
                val c = withContext(Dispatchers.IO) {
                    future.get(10, java.util.concurrent.TimeUnit.SECONDS)
                }
                controller = c
                c.addListener(playerListener)
                loadedIds = null
                refreshUi()
                // The recordings flow usually emitted BEFORE the controller was
                // connected; re-sync the playlist now, otherwise a stable archive
                // would never load its media items and Play would do nothing.
                syncPlaylist(recordings.value)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.value = _ui.value.copy(
                    ready = false,
                    error = "اتصال به سرویس پخش ممکن نشد. دوباره تلاش کنید."
                )
            }
        }

        // Playlist synchronization on every archive change
        viewModelScope.launch(Dispatchers.Main) {
            recordings.collect { list -> syncPlaylist(list) }
        }

        // Position ticker
        viewModelScope.launch(Dispatchers.Main) {
            while (true) {
                refreshUi()
                delay(300)
            }
        }
    }

    /** Builds the playlist from the archive exactly once per distinct id set. */
    private fun syncPlaylist(list: List<Recording>) {
        val c = controller ?: return
        val ids = list.map { it.id }
        if (ids != loadedIds && list.isNotEmpty()) {
            loadedIds = ids
            val startIndex = list.indexOfFirst { it.id == targetId }
                .takeIf { it >= 0 } ?: 0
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
            c.setMediaItems(mediaItems, startIndex, 0)
            c.prepare()
            refreshUi()
        }
    }

    /** Clears the last playback error and re-prepares the current item. */
    fun retry() {
        val c = player() ?: return
        _ui.value = _ui.value.copy(error = null)
        if (c.mediaItemCount > 0) {
            c.prepare()
            c.play()
        } else {
            loadedIds = null
            syncPlaylist(recordings.value)
        }
    }

    fun dismissError() {
        _ui.value = _ui.value.copy(error = null)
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
            items = list
        )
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
