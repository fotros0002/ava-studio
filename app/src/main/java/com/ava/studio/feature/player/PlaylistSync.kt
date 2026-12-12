package com.ava.studio.feature.player

/**
 * Pure decision-maker for the player playlist synchronization.
 *
 * PLAY-02 fix (2026-12-13): the old inline collector skipped the sync silently
 * whenever the recordings list was emitted BEFORE the MediaController finished
 * connecting — which is the common case (Room answers faster than a binder
 * handshake). Result: the player screen had zero media items and tapping play
 * did absolutely nothing (the reported "playback is silent" crisis).
 *
 * The sync is now an explicit step the ViewModel runs BOTH after the controller
 * connects AND on every recordings emission; this object keeps the decision
 * logic pure so the race scenarios are unit-testable on the JVM.
 */
object PlaylistSync {

    enum class Action {
        /** Nothing to do (controller not ready, or list unchanged). */
        NONE,

        /** The archive is empty but the player still holds items: clear it. */
        CLEAR,

        /** (Re)load the media items with the given start index. */
        SET_ITEMS
    }

    data class Plan(
        val action: Action,
        /** Index in the list where playback should start (SET_ITEMS only). */
        val startIndex: Int = 0,
        /** Whether the currently playing item (currentId) stays selected. */
        val keepCurrent: Boolean = false,
        /** True when the plan would interrupt an ongoing playback. */
        val interruptsPlayback: Boolean = false
    )

    /**
     * @param controllerReady   MediaController connected (null player -> never sync).
     * @param loadedIds         Media ids currently loaded in the player, or null if never loaded.
     * @param listIds           Recording ids from the archive (order = playlist order).
     * @param currentId         Player's current media item id (null when nothing is loaded).
     * @param targetId          Recording the user navigated to (player/{rid} argument).
     */
    fun plan(
        controllerReady: Boolean,
        loadedIds: List<String>?,
        listIds: List<String>,
        currentId: String?,
        targetId: String?
    ): Plan {
        if (!controllerReady) return Plan(Action.NONE)

        // Empty archive: clear the player instead of leaving stale items.
        if (listIds.isEmpty()) {
            return if (loadedIds.isNullOrEmpty()) Plan(Action.NONE)
            else Plan(Action.CLEAR)
        }

        // Unchanged archive: never reset the player (would restart playback).
        if (loadedIds == listIds) return Plan(Action.NONE)

        val currentIndex = currentId?.let { listIds.indexOf(it) } ?: -1
        return when {
            // Currently playing item still exists: keep it and its position.
            currentIndex >= 0 -> Plan(
                Action.SET_ITEMS,
                startIndex = currentIndex,
                keepCurrent = true,
                interruptsPlayback = false
            )
            // The player is on something that vanished from the archive.
            currentId != null -> Plan(
                Action.SET_ITEMS,
                startIndex = 0,
                keepCurrent = false,
                interruptsPlayback = true
            )
            // Nothing loaded/playing yet: jump to the requested target, else first.
            else -> Plan(
                Action.SET_ITEMS,
                startIndex = targetId?.let { listIds.indexOf(it) }?.takeIf { it >= 0 } ?: 0,
                keepCurrent = false,
                interruptsPlayback = false
            )
        }
    }
}
