package com.ava.studio

import com.ava.studio.feature.player.PlaylistSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the player playlist synchronization (PLAY-02 fix).
 * The planner is pure — every race scenario of the old bug is pinned here.
 */
class PlaylistSyncTest {

    private val list = listOf("a", "b", "c")

    @Test
    fun controllerNotReady_neverSyncs() {
        // THE old bug: list arrived before the controller connected -> skip.
        val plan = PlaylistSync.plan(
            controllerReady = false,
            loadedIds = null,
            listIds = list,
            currentId = null,
            targetId = "b"
        )
        assertEquals(PlaylistSync.Action.NONE, plan.action)
    }

    @Test
    fun controllerConnectsAfterList_wasTheSilentPlaybackBug() {
        // After the fix: when the controller connects with an already-emitted
        // list and no target, the playlist is loaded starting at item 0.
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = null,
            listIds = list,
            currentId = null,
            targetId = null
        )
        assertEquals(PlaylistSync.Action.SET_ITEMS, plan.action)
        assertEquals(0, plan.startIndex)
        assertFalse(plan.interruptsPlayback)
    }

    @Test
    fun controllerConnects_targetRecordingIsSelected() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = null,
            listIds = list,
            currentId = null,
            targetId = "b"
        )
        assertEquals(PlaylistSync.Action.SET_ITEMS, plan.action)
        assertEquals(1, plan.startIndex)
    }

    @Test
    fun unknownTarget_fallsBackToFirstItem() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = null,
            listIds = list,
            currentId = null,
            targetId = "deleted-id"
        )
        assertEquals(PlaylistSync.Action.SET_ITEMS, plan.action)
        assertEquals(0, plan.startIndex)
    }

    @Test
    fun unchangedList_isANoOp_playbackNeverRestarts() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = list,
            listIds = list,
            currentId = "a",
            targetId = null
        )
        assertEquals(PlaylistSync.Action.NONE, plan.action)
    }

    @Test
    fun archiveChangedWhilePlaying_currentItemIsKept() {
        // One file deleted while playing "b" (b still exists in the new list).
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = listOf("a", "b", "c"),
            listIds = listOf("b", "d"),
            currentId = "b",
            targetId = null
        )
        assertEquals(PlaylistSync.Action.SET_ITEMS, plan.action)
        assertEquals(0, plan.startIndex)
        assertTrue(plan.keepCurrent)
        assertFalse(plan.interruptsPlayback)
    }

    @Test
    fun currentFileDeletedFromArchive_playerRecoversFromStart() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = listOf("a", "b", "c"),
            listIds = listOf("d", "e"),
            currentId = "b",
            targetId = null
        )
        assertEquals(PlaylistSync.Action.SET_ITEMS, plan.action)
        assertEquals(0, plan.startIndex)
        assertFalse(plan.keepCurrent)
        assertTrue(plan.interruptsPlayback)
    }

    @Test
    fun emptyArchiveWithItemsLoaded_clearsPlayer() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = list,
            listIds = emptyList(),
            currentId = "a",
            targetId = null
        )
        assertEquals(PlaylistSync.Action.CLEAR, plan.action)
    }

    @Test
    fun emptyArchiveWithNothingLoaded_isANoOp() {
        val plan = PlaylistSync.plan(
            controllerReady = true,
            loadedIds = null,
            listIds = emptyList(),
            currentId = null,
            targetId = null
        )
        assertEquals(PlaylistSync.Action.NONE, plan.action)
    }
}
