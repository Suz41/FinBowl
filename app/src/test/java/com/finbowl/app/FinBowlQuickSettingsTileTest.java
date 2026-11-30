package com.finbowl.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unit Test Suite for FinBowlQuickSettingsTileService.
 * Validates:
 *  1. State mapping matrix (RUNNING, STOPPED, STARTING, STOPPING, INITIALIZING, FAILED, CRASHED, CRASH_LOOP, UNINITIALIZED, null)
 *  2. User tap interaction logic (Start, Stop, None/Blocked)
 *  3. Debounce & duplicate-action prevention under rapid clicks
 *  4. Server state transition listener integration & process crash handling
 */
public class FinBowlQuickSettingsTileTest {

    // -- 1. State Mapping Tests ------------------------------------------------

    @Test
    public void testComputePresentationRunning() {
        FinBowlQuickSettingsTileService.TilePresentation p =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.RUNNING);
        assertNotNull(p);
        assertEquals(FinBowlQuickSettingsTileService.STATE_ACTIVE, p.state);
        assertEquals("Jellyfin", p.label);
        assertEquals("Running", p.subtitle);
        assertTrue(p.contentDescription.contains("running"));
    }

    @Test
    public void testComputePresentationStopped() {
        FinBowlQuickSettingsTileService.TilePresentation p =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.STOPPED);
        assertNotNull(p);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, p.state);
        assertEquals("Jellyfin", p.label);
        assertEquals("Stopped", p.subtitle);
        assertTrue(p.contentDescription.contains("stopped"));
    }

    @Test
    public void testComputePresentationStartingAndInitializing() {
        // STARTING -> Transitional (Unavailable)
        FinBowlQuickSettingsTileService.TilePresentation pStarting =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.STARTING);
        assertNotNull(pStarting);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, pStarting.state);
        assertEquals("Starting...", pStarting.subtitle);

        // INITIALIZING -> Transitional (Unavailable)
        FinBowlQuickSettingsTileService.TilePresentation pInit =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.INITIALIZING);
        assertNotNull(pInit);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, pInit.state);
        assertEquals("Starting...", pInit.subtitle);
    }

    @Test
    public void testComputePresentationStopping() {
        FinBowlQuickSettingsTileService.TilePresentation p =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.STOPPING);
        assertNotNull(p);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, p.state);
        assertEquals("Stopping...", p.subtitle);
        assertTrue(p.contentDescription.contains("stopping"));
    }

    @Test
    public void testComputePresentationFailedCrashedAndCrashLoop() {
        // FAILED -> Inactive with Error
        FinBowlQuickSettingsTileService.TilePresentation pFailed =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.FAILED);
        assertNotNull(pFailed);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, pFailed.state);
        assertEquals("Error", pFailed.subtitle);

        // CRASHED -> Inactive with Error
        FinBowlQuickSettingsTileService.TilePresentation pCrashed =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.CRASHED);
        assertNotNull(pCrashed);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, pCrashed.state);
        assertEquals("Error", pCrashed.subtitle);

        // CRASH_LOOP -> Inactive with Error
        FinBowlQuickSettingsTileService.TilePresentation pLoop =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.CRASH_LOOP);
        assertNotNull(pLoop);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, pLoop.state);
        assertEquals("Error", pLoop.subtitle);
    }

    @Test
    public void testComputePresentationUninitializedAndNull() {
        FinBowlQuickSettingsTileService.TilePresentation pUninit =
                FinBowlQuickSettingsTileService.computePresentation(JellyfinController.State.UNINITIALIZED);
        assertNotNull(pUninit);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, pUninit.state);
        assertEquals("Stopped", pUninit.subtitle);

        FinBowlQuickSettingsTileService.TilePresentation pNull =
                FinBowlQuickSettingsTileService.computePresentation(null);
        assertNotNull(pNull);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, pNull.state);
        assertEquals("Stopped", pNull.subtitle);
    }

    // -- 2. User Interaction & Action Resolution Tests -------------------------

    @Test
    public void testResolveActionWhenStoppedStartsServer() {
        FinBowlQuickSettingsTileService.DesiredAction action =
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.STOPPED);
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.START, action);
    }

    @Test
    public void testResolveActionWhenRunningStopsServer() {
        FinBowlQuickSettingsTileService.DesiredAction action =
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.RUNNING);
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.STOP, action);
    }

    @Test
    public void testResolveActionWhenStartingDoesNotTriggerDuplicate() {
        FinBowlQuickSettingsTileService.DesiredAction action =
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.STARTING);
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.NONE, action);
    }

    @Test
    public void testResolveActionWhenStoppingDoesNotTriggerDuplicate() {
        FinBowlQuickSettingsTileService.DesiredAction action =
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.STOPPING);
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.NONE, action);
    }

    @Test
    public void testResolveActionWhenFailedOrCrashedRequestsRestart() {
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.START,
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.FAILED));
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.START,
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.CRASHED));
        assertEquals(FinBowlQuickSettingsTileService.DesiredAction.START,
                FinBowlQuickSettingsTileService.resolveNextAction(JellyfinController.State.CRASH_LOOP));
    }

    // -- 3. Debounce & Concurrency Guard Tests ---------------------------------

    @Test
    public void testClickDebouncePreventsRapidDuplicateTaps() {
        long t0 = 100000L;
        // First click at t0: allowed
        assertTrue(FinBowlQuickSettingsTileService.isClickAllowed(t0, 0L));

        // Rapid second click 150ms later: blocked
        assertFalse(FinBowlQuickSettingsTileService.isClickAllowed(t0 + 150L, t0));

        // Rapid third click 999ms later: blocked (< 1000ms threshold)
        assertFalse(FinBowlQuickSettingsTileService.isClickAllowed(t0 + 999L, t0));

        // Fourth click 1001ms later: allowed (>= 1000ms threshold)
        assertTrue(FinBowlQuickSettingsTileService.isClickAllowed(t0 + 1001L, t0));
    }

    // -- 4. State Synchronization & Crash Recovery -----------------------------

    @Test
    public void testServerListenerTracksLifecycleAndCrashRecovery() {
        AtomicReference<FinBowlQuickSettingsTileService.TilePresentation> currentTile = new AtomicReference<>();
        AtomicBoolean wasNotified = new AtomicBoolean(false);

        JellyfinController.Listener listener = state -> {
            wasNotified.set(true);
            currentTile.set(FinBowlQuickSettingsTileService.computePresentation(state));
        };

        // 1. Initial State: Stopped
        listener.onServerChanged(JellyfinController.State.STOPPED);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, currentTile.get().state);
        assertEquals("Stopped", currentTile.get().subtitle);

        // 2. User tapped start -> State transitions to STARTING
        listener.onServerChanged(JellyfinController.State.STARTING);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, currentTile.get().state);
        assertEquals("Starting...", currentTile.get().subtitle);

        // 3. Server becomes healthy -> State transitions to RUNNING
        listener.onServerChanged(JellyfinController.State.RUNNING);
        assertEquals(FinBowlQuickSettingsTileService.STATE_ACTIVE, currentTile.get().state);
        assertEquals("Running", currentTile.get().subtitle);

        // 4. Server experiences unexpected process termination -> State transitions to CRASHED
        listener.onServerChanged(JellyfinController.State.CRASHED);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, currentTile.get().state);
        assertEquals("Error", currentTile.get().subtitle);

        // 5. User taps tile to restart -> transitions back to STARTING -> RUNNING
        listener.onServerChanged(JellyfinController.State.STARTING);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, currentTile.get().state);
        listener.onServerChanged(JellyfinController.State.RUNNING);
        assertEquals(FinBowlQuickSettingsTileService.STATE_ACTIVE, currentTile.get().state);

        // 6. User gracefully stops -> STOPPING -> STOPPED
        listener.onServerChanged(JellyfinController.State.STOPPING);
        assertEquals(FinBowlQuickSettingsTileService.STATE_UNAVAILABLE, currentTile.get().state);
        listener.onServerChanged(JellyfinController.State.STOPPED);
        assertEquals(FinBowlQuickSettingsTileService.STATE_INACTIVE, currentTile.get().state);
    }
}
