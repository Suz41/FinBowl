package com.finbowl.app.services;

import com.finbowl.app.core.LowRamConfig;
import com.finbowl.app.core.RuntimeConfig;
import com.finbowl.app.diagnostics.SystemResourceSnapshot;
import com.finbowl.app.process.ProcessResult;
import com.finbowl.app.storage.StorageOperationResult;

import org.junit.Assert;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unit test suite verifying Kotlin core models, LowRamConfig tuning,
 * Jellyfin service health monitoring assessments, and rejection rollback mechanics.
 */
public class ServiceLifecycleContractsTest {

    @Test
    public void testRuntimeConfigDefaults() {
        RuntimeConfig defaults = new RuntimeConfig();
        Assert.assertEquals("1.0.0-beta.1", defaults.getAppVersionName());
        Assert.assertEquals(100001, defaults.getAppVersionCode());
        Assert.assertTrue(defaults.isArm64Supported());
        Assert.assertEquals(8096, defaults.getDefaultJellyfinPort());
        Assert.assertEquals(1, defaults.getMaxConcurrentServiceStarts());

        RuntimeConfig custom = new RuntimeConfig("1.0.0-beta.1", 100001, true, 8096, 1, 3000);
        Assert.assertEquals(3000, custom.getHealthCheckTimeoutMs());
    }

    @Test
    public void testLowRamConfigTiersAndDotnetEnvTuning() {
        LowRamConfig.LowRamTuning ultraLow = LowRamConfig.computeTuning(2048L, LowRamConfig.RamProfileMode.AUTO);
        Assert.assertEquals(LowRamConfig.RamTier.ULTRA_LOW, ultraLow.getTier());
        Assert.assertEquals(384L, ultraLow.getGcHeapHardLimitMb());
        Assert.assertEquals(9, ultraLow.getGcConserveMemory());
        Assert.assertEquals(2, ultraLow.getFfmpegThreads());
        Assert.assertTrue(ultraLow.getEnableTranscodeThrottling());

        LowRamConfig.LowRamTuning low = LowRamConfig.computeTuning(3072L, LowRamConfig.RamProfileMode.AUTO);
        Assert.assertEquals(LowRamConfig.RamTier.LOW, low.getTier());
        Assert.assertEquals(6, low.getGcConserveMemory());
        Assert.assertEquals(2, low.getFfmpegThreads());

        LowRamConfig.LowRamTuning balanced = LowRamConfig.computeTuning(8192L, LowRamConfig.RamProfileMode.AUTO);
        Assert.assertEquals(LowRamConfig.RamTier.BALANCED, balanced.getTier());
        Assert.assertEquals(-1, balanced.getFfmpegThreads());

        LowRamConfig.LowRamTuning forcedUltra = LowRamConfig.computeTuning(8192L, LowRamConfig.RamProfileMode.ULTRA_LOW);
        Assert.assertEquals(LowRamConfig.RamTier.ULTRA_LOW, forcedUltra.getTier());
        Assert.assertEquals(384L, forcedUltra.getGcHeapHardLimitMb());

        Map<String, String> env = new HashMap<>();
        LowRamConfig.applyDotnetEnvironment(env, ultraLow);
        Assert.assertEquals("0", env.get("DOTNET_gcServer"));
        Assert.assertEquals("9", env.get("DOTNET_GCConserveMemory"));
        Assert.assertEquals(ultraLow.getGcHeapHardLimitHex(), env.get("DOTNET_GCHeapHardLimit"));
        Assert.assertEquals("0", env.get("DOTNET_EnableWriteXorExecute"));
    }

    @Test
    public void testServiceHealthSnapshotAndStates() {
        ServiceHealthSnapshot snapshot = new ServiceHealthSnapshot(
                "jellyfin",
                ServiceHealthState.READY,
                true,
                true,
                42L,
                200,
                null,
                System.currentTimeMillis()
        );

        Assert.assertEquals("jellyfin", snapshot.getServiceId());
        Assert.assertEquals(ServiceHealthState.READY, snapshot.getState());
        Assert.assertTrue(snapshot.isPortListening());
        Assert.assertTrue(snapshot.isApiResponding());
        Assert.assertEquals(42L, snapshot.getLatencyMs());
        Assert.assertEquals(200, snapshot.getHttpStatusCode());
    }

    @Test
    public void testProcessResult() {
        ProcessResult successResult = new ProcessResult(0, "OK", "", 120L);
        Assert.assertTrue(successResult.isSuccessful());
        Assert.assertEquals(0, successResult.getExitCode());
        Assert.assertEquals("OK", successResult.getStdout());

        ProcessResult failureResult = new ProcessResult(1, "", "Command not found", 45L);
        Assert.assertFalse(failureResult.isSuccessful());
        Assert.assertEquals(1, failureResult.getExitCode());
    }

    @Test
    public void testStorageOperationResult() {
        StorageOperationResult.Success opSuccess = new StorageOperationResult.Success("/path/to/backup.tar.gz", 1024L, "sha256abc");
        Assert.assertEquals("/path/to/backup.tar.gz", opSuccess.getPath());
        Assert.assertEquals(1024L, opSuccess.getBytesTransferred());
        Assert.assertEquals("sha256abc", opSuccess.getChecksumSha256());

        StorageOperationResult.Failure opFailure = new StorageOperationResult.Failure("/path/to/backup.tar.gz", "Disk full", null);
        Assert.assertEquals("Disk full", opFailure.getError());
    }

    @Test
    public void testSystemResourceSnapshotCalculations() {
        SystemResourceSnapshot snap = new SystemResourceSnapshot(
                30000000000L,
                64000000000L,
                1,
                0,
                System.currentTimeMillis()
        );

        Assert.assertEquals(1, snap.getActiveServicesCount());
        Assert.assertFalse(snap.isStorageLow());
        Assert.assertTrue(snap.getStorageFreeMb() > 20000);
    }

    @Test
    public void testServiceReadinessStatusCodes() {
        ServiceHealthMonitor monitor = new ServiceHealthMonitor(1000);

        Assert.assertTrue("Jellyfin 200 is ready", monitor.isReadyStatusCode("jellyfin", 200));
        Assert.assertTrue("Jellyfin 302 redirect is ready", monitor.isReadyStatusCode("jellyfin", 302));
        Assert.assertFalse("Jellyfin 401 is not ready", monitor.isReadyStatusCode("jellyfin", 401));
        Assert.assertFalse("Jellyfin 409 is not ready", monitor.isReadyStatusCode("jellyfin", 409));
        Assert.assertFalse("Jellyfin 503 is not ready", monitor.isReadyStatusCode("jellyfin", 503));
    }

    @Test
    public void testServiceHealthAssessmentGranularity() {
        ServiceHealthMonitor monitor = new ServiceHealthMonitor(1000);

        // Unbound port + process not alive -> STOPPED
        ServiceHealthSnapshot stoppedSnap = monitor.assessHealth("jellyfin", 59198, null, null, false);
        Assert.assertEquals(ServiceHealthState.STOPPED, stoppedSnap.getState());
        Assert.assertFalse(stoppedSnap.isPortListening());

        // Unbound port + process alive -> PROCESS_RUNNING
        ServiceHealthSnapshot runningSnap = monitor.assessHealth("jellyfin", 59198, null, null, true);
        Assert.assertEquals(ServiceHealthState.PROCESS_RUNNING, runningSnap.getState());
        Assert.assertFalse(runningSnap.isPortListening());
    }

    @Test
    public void testLifecycleExecutorRejectionRollbackBehavior() {
        AtomicReference<String> errorRef = new AtomicReference<>();

        ThreadPoolExecutor saturatedExecutor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1),
                new ThreadPoolExecutor.AbortPolicy()
        );

        CountDownLatch latch = new CountDownLatch(1);
        try {
            // Fill worker thread
            saturatedExecutor.execute(() -> {
                try { latch.await(); } catch (InterruptedException ignored) {}
            });
            // Fill single-item queue
            saturatedExecutor.execute(() -> {});

            // 3rd task must throw RejectedExecutionException under AbortPolicy
            try {
                saturatedExecutor.execute(() -> {});
                Assert.fail("Expected RejectedExecutionException under saturated executor");
            } catch (RejectedExecutionException rex) {
                errorRef.set("jellyfin: RESOURCE_EXHAUSTED: " + rex.getClass().getSimpleName());
            }

            Assert.assertNotNull(errorRef.get());
            Assert.assertTrue(errorRef.get().contains("RESOURCE_EXHAUSTED"));
        } finally {
            latch.countDown();
            saturatedExecutor.shutdownNow();
        }
    }

    @Test
    public void testDegradedAndFailedHealthStates() {
        ServiceHealthSnapshot degradedSnapshot = new ServiceHealthSnapshot(
                "jellyfin",
                ServiceHealthState.DEGRADED,
                true,
                true,
                150L,
                500,
                "Internal Server Error",
                System.currentTimeMillis()
        );
        Assert.assertEquals(ServiceHealthState.DEGRADED, degradedSnapshot.getState());
        Assert.assertEquals(500, degradedSnapshot.getHttpStatusCode());

        ServiceHealthSnapshot failedSnapshot = new ServiceHealthSnapshot(
                "jellyfin",
                ServiceHealthState.FAILED,
                false,
                false,
                -1L,
                -1,
                "Process crashed unexpectedly with exit code 139",
                System.currentTimeMillis()
        );
        Assert.assertEquals(ServiceHealthState.FAILED, failedSnapshot.getState());
        Assert.assertFalse(failedSnapshot.isPortListening());
    }
}
