package org.vera20k;

import static org.junit.Assert.*;

import android.app.Application;
import androidx.test.core.app.ApplicationProvider;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class SessionDiagnosticsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void createsTimestampedIndependentSessionsWithoutOverwritingPriorRuns() throws Exception {
        File privateDir = new File(temporary.getRoot(), "nested/private/session-logs");
        File mirrorDir = new File(temporary.getRoot(), "nested/Documents/IronHarborLogs");
        SharedLogMirror mirror = SharedLogMirror.forDirectory(mirrorDir);

        long t1 = 1_796_617_800_000L; // 2026-12-06T04:30:00Z
        SessionDiagnostics first = new SessionDiagnostics(
                null, privateDir, () -> null, mirror, 1001, "launcher", t1);
        first.openAndInitializeSync();
        first.recordBeginStage("launcher_initialization", "shell");
        first.recordEndStage("launcher_initialization", true, 18, "theme=crimson");
        SessionDiagnostics.awaitWorkerForTest();
        first.markCleanExitSync();

        // Same timestamp and PID must allocate a distinct suffixed file rather than overwriting.
        SessionDiagnostics collision = new SessionDiagnostics(
                null, privateDir, () -> null, mirror, 1001, "launcher", t1);
        collision.openAndInitializeSync();
        collision.appendNoteSync("second launch in same second");
        collision.markCleanExitSync();

        SessionDiagnostics game = new SessionDiagnostics(
                null, privateDir, () -> null, mirror, 2048, "game", t1 + 5_000L);
        game.openAndInitializeSync();
        game.markCleanExitSync();

        List<File> privateSessions = SessionLogStore.listSessions(privateDir);
        List<File> mirroredSessions = SessionLogStore.listSessions(mirrorDir);
        assertEquals(3, privateSessions.size());
        assertEquals(3, mirroredSessions.size());

        File firstFile = first.sessionFileForTest();
        File collisionFile = collision.sessionFileForTest();
        File gameFile = game.sessionFileForTest();
        assertTrue(firstFile.getName().matches("session-\\d{8}-\\d{6}-launcher-p1001\\.log"));
        assertTrue(collisionFile.getName().matches("session-\\d{8}-\\d{6}-launcher-p1001-2\\.log"));
        assertTrue(gameFile.getName().matches("session-\\d{8}-\\d{6}-game-p2048\\.log"));
        assertEquals(1001, SessionLogStore.pidOf(firstFile.getName()));
        assertEquals(1001, SessionLogStore.pidOf(collisionFile.getName()));
        assertEquals(2048, SessionLogStore.pidOf(gameFile.getName()));
        assertTrue(privateSessions.contains(firstFile));
        assertTrue(privateSessions.contains(collisionFile));
        assertTrue(privateSessions.contains(gameFile));

        File firstMirrored = new File(mirrorDir, firstFile.getName());
        File collisionMirrored = new File(mirrorDir, collisionFile.getName());
        File gameMirrored = new File(mirrorDir, gameFile.getName());
        assertTrue(mirroredSessions.contains(firstMirrored));
        assertTrue(mirroredSessions.contains(collisionMirrored));
        assertTrue(mirroredSessions.contains(gameMirrored));

        String firstBody = SessionLogStore.readAll(firstMirrored);
        String secondBody = SessionLogStore.readAll(collisionMirrored);
        assertTrue(firstBody.contains("STAGE_END   | launcher_initialization | ok | 18 ms"));
        assertFalse(firstBody.contains("second launch in same second"));
        assertTrue(secondBody.contains("second launch in same second"));
    }

    @Test
    public void enforcesFileCountByteRetentionAndPerSessionCapWithoutDeletingActiveSession() throws Exception {
        File privateDir = temporary.newFolder("retention-private");
        File mirrorDir = temporary.newFolder("retention-mirror");
        SharedLogMirror mirror = SharedLogMirror.forDirectory(mirrorDir);

        byte[] payload = new byte[4096];
        for (int i = 0; i < payload.length; i++) payload[i] = 'a';

        for (int index = 0; index < 6; index++) {
            File session = SessionLogStore.allocateSessionFile(
                    privateDir, 1_796_617_800_000L + index * 1000L, "launcher", 300 + index);
            Files.write(session.toPath(), payload);
            assertTrue(mirror.sync(session));
        }

        File active = SessionLogStore.listSessions(privateDir).get(5);
        List<String> prunedCount = SessionLogStore.prune(privateDir, active, 4, 1024 * 1024);
        mirror.prune(4, 1024 * 1024, active.getName());
        assertEquals(2, prunedCount.size());
        assertEquals(4, SessionLogStore.listSessions(privateDir).size());
        assertEquals(4, SessionLogStore.listSessions(mirrorDir).size());

        // Tight byte limit prunes older sessions while keeping the active session intact.
        SessionLogStore.prune(privateDir, active, 10, 6000);
        mirror.prune(10, 6000, active.getName());
        List<File> remaining = SessionLogStore.listSessions(privateDir);
        assertEquals(1, remaining.size());
        assertEquals(active.getName(), remaining.get(0).getName());
        assertEquals(1, SessionLogStore.listSessions(mirrorDir).size());

        // Per-session writer cap drops excess ordinary writes cleanly while reserving room for END_MARKER.
        File capped = new File(privateDir, "session-20261207-050000-launcher-p999.log");
        try (SessionLogStore.Writer writer = new SessionLogStore.Writer(capped, 120)) {
            assertTrue(writer.append("0123456789012345678901234567890123456789\n", false));
            assertFalse(writer.append("x".repeat(200) + "\n", false));
            assertTrue(writer.append(SessionLogStore.END_MARKER + "\n", true));
        }
        String cappedText = SessionLogStore.readAll(capped);
        assertTrue(cappedText.contains("byte cap; later records dropped"));
        assertTrue(SessionLogStore.endedCleanly(capped));
    }

    @Test
    public void handlesStorageAndMirrorFailuresWithoutThrowing() throws Exception {
        File blockerFile = temporary.newFile("not-a-directory");
        SharedLogMirror failingMirror = new SharedLogMirror(new SharedLogMirror.Sink() {
            @Override
            public boolean sync(File source) throws Exception {
                throw new SecurityException("Scoped storage denied");
            }

            @Override
            public void prune(int maxFiles, long maxBytes, String keepName) throws Exception {
                throw new IOException("MediaStore unavailable");
            }
        });

        // Blocked private directory must not throw out of SessionDiagnostics.
        SessionDiagnostics blocked = new SessionDiagnostics(
                null, blockerFile, () -> blockerFile, failingMirror, 4040, "launcher", 1_796_617_900_000L);
        blocked.openAndInitializeSync();
        blocked.appendNoteSync("survives unusable directory");
        blocked.markCleanExitSync();

        // Valid private directory with failing shared mirror preserves private log and never throws.
        File validPrivate = new File(temporary.getRoot(), "auto-created/private-sessions");
        SessionDiagnostics privateOnly = new SessionDiagnostics(
                null, validPrivate, () -> null, failingMirror, 4041, "launcher", 1_796_617_901_000L);
        privateOnly.openAndInitializeSync();
        privateOnly.appendNoteSync("private copy survives mirror failure");
        privateOnly.markCleanExitSync();
        assertFalse(failingMirror.sync(privateOnly.sessionFileForTest()));
        assertTrue(SessionLogStore.endedCleanly(privateOnly.sessionFileForTest()));
    }

    @Test
    public void recoversInterruptedGameAndResumedLauncherSessionsWithStageAndCrashEvidence() throws Exception {
        File root = temporary.newFolder("crash-root");
        File privateDir = new File(root, "session-logs");
        File mirrorDir = temporary.newFolder("crash-mirror");
        File dataDir = new File(root, "engine-data");
        assertTrue(new File(dataDir, "logs").mkdirs());
        SharedLogMirror mirror = SharedLogMirror.forDirectory(mirrorDir);

        // 1. Simulate a crashed :game session interrupted mid-stage with panic + engine log.
        SessionDiagnostics crashedGame = new SessionDiagnostics(
                null, privateDir, () -> dataDir, mirror, 5150, "game", 1_796_618_000_000L);
        crashedGame.openAndInitializeSync();

        String stageTrace = String.join("\n",
                "SESSION|pid=5150|started_utc_ms=1796618000100|root=/data",
                "STAGE_BEGIN|mod_initialization|+5ms|MentalOmega",
                "STAGE_END|mod_initialization|ok|14ms|+19ms|mod=MentalOmega ares=On",
                "STAGE_BEGIN|rendering_and_gpu_initialization|+19ms|graphics adapter and device",
                "GPU_ADAPTER|Adreno (TM) 750|Vulkan|IntegratedGpu|Qualcomm|512.762.0",
                "STAGE_END|rendering_and_gpu_initialization|ok|42ms|+61ms|backend=Vulkan",
                "STAGE_BEGIN|rules_and_map_catalog_loading|+61ms|neutral archives, skirmish maps and modes") + "\n";
        Files.write(
                new File(dataDir, "logs/android-startup-stages.txt").toPath(),
                stageTrace.getBytes(StandardCharsets.UTF_8));
        Files.write(
                new File(dataDir, "except.txt").toPath(),
                "panicked at src/rules/ini.rs:42: corrupt mod rules\n".getBytes(StandardCharsets.UTF_8));
        Files.write(
                new File(dataDir, "logs/ra2.log").toPath(),
                ("[2026-12-06T04:33:20Z INFO  vera20k::entry] VERA20k 0.4.6 starting (android/aarch64)\n"
                        + "[2026-12-06T04:33:20Z INFO  vera20k::render::gpu] Adapter: Adreno (TM) 750 (Vulkan)\n"
                        + "[2026-12-06T04:33:21Z INFO  vera20k::app::initialize] Android startup stage mod_initialization: 14 ms (19 ms total; mod=MentalOmega ares=On)\n"
                        + "[2026-12-06T04:33:22Z ERROR vera20k_core::rules] Failed while loading MentalOmega rules\n")
                        .getBytes(StandardCharsets.UTF_8));

        // 2. Simulate a launcher session that exited cleanly, resumed in the same process, then threw in Java.
        SessionDiagnostics resumedLauncher = new SessionDiagnostics(
                null, privateDir, () -> dataDir, mirror, 5100, "launcher", 1_796_617_990_000L);
        resumedLauncher.openAndInitializeSync();
        resumedLauncher.markCleanExitSync();
        assertTrue(SessionLogStore.endedCleanly(resumedLauncher.sessionFileForTest()));
        resumedLauncher.markResumedIfNeededSync();
        assertFalse(SessionLogStore.endedCleanly(resumedLauncher.sessionFileForTest()));
        resumedLauncher.recordBeginStage("game_launch_handoff", "MentalOmega");
        SessionDiagnostics.awaitWorkerForTest();
        resumedLauncher.recordJavaCrashSync(
                Thread.currentThread(), new IllegalStateException("Synthetic launch crash"));

        // 3. Next launcher launch recovers both dead sessions.
        SessionDiagnostics nextLauncher = new SessionDiagnostics(
                null, privateDir, () -> dataDir, mirror, 6000, "launcher", 1_796_618_020_000L);
        nextLauncher.openAndInitializeSync();
        nextLauncher.recoverPriorSessionsForTest(Set.of(6000));

        String recoveredGame = SessionLogStore.readAll(
                new File(mirrorDir, crashedGame.sessionFileForTest().getName()));
        assertTrue(recoveredGame.contains(SessionLogStore.POST_MORTEM_MARKER));
        assertTrue(recoveredGame.contains("Adreno (TM) 750 (Vulkan, IntegratedGpu, driver Qualcomm 512.762.0)"));
        assertTrue(recoveredGame.contains("Last completed engine stage: rendering_and_gpu_initialization"));
        assertTrue(recoveredGame.contains("Interrupted / in-progress stage when trace ended: rules_and_map_catalog_loading"));
        assertTrue(recoveredGame.contains("panicked at src/rules/ini.rs:42: corrupt mod rules"));
        assertTrue(recoveredGame.contains("Failed while loading MentalOmega rules"));

        String recoveredLauncher = SessionLogStore.readAll(
                new File(mirrorDir, resumedLauncher.sessionFileForTest().getName()));
        assertTrue(recoveredLauncher.contains("--- UNCAUGHT JAVA EXCEPTION ---"));
        assertTrue(recoveredLauncher.contains("In-progress stage: game_launch_handoff (MentalOmega)"));
        assertTrue(recoveredLauncher.contains("Synthetic launch crash"));
        assertTrue(recoveredLauncher.contains(SessionLogStore.POST_MORTEM_MARKER));
    }

    @Test
    public void marksGameSessionCleanWhenNativeCleanExitMarkerMatchesPid() throws Exception {
        File root = temporary.newFolder("clean-game-root");
        File privateDir = new File(root, "session-logs");
        File mirrorDir = temporary.newFolder("clean-game-mirror");
        File dataDir = new File(root, "data");
        assertTrue(new File(dataDir, "logs").mkdirs());
        SharedLogMirror mirror = SharedLogMirror.forDirectory(mirrorDir);

        SessionDiagnostics game = new SessionDiagnostics(
                null, privateDir, () -> dataDir, mirror, 7777, "game", 1_796_618_100_000L);
        game.openAndInitializeSync();
        Files.write(
                new File(dataDir, "logs/android-startup-stages.txt").toPath(),
                ("SESSION|pid=7777|started_utc_ms=1796618100050|root=/data\n"
                        + "STAGE_END|audio_initialization|ok|22ms|+140ms|music=true sfx=true\n"
                        + "STAGE_END|engine_initialization|ok|15ms|+155ms|ready\n"
                        + "SESSION_CLEAN_EXIT|status=0|+48200ms\n")
                        .getBytes(StandardCharsets.UTF_8));

        SessionDiagnostics launcher = new SessionDiagnostics(
                null, privateDir, () -> dataDir, mirror, 7800, "launcher", 1_796_618_160_000L);
        launcher.openAndInitializeSync();
        launcher.recoverPriorSessionsForTest(Set.of(7800));

        File mirroredGame = new File(mirrorDir, game.sessionFileForTest().getName());
        assertTrue(SessionLogStore.endedCleanly(mirroredGame));
        assertFalse(SessionLogStore.hasPostMortem(mirroredGame));
        String body = SessionLogStore.readAll(mirroredGame);
        assertTrue(body.contains("audio_initialization: 22ms (total +140ms, ok - music=true sfx=true)"));
    }

    @Test
    public void digestsEngineLogAndHandlesDeviceProfileFallbacksWithoutInventedData() throws Exception {
        String sampleLog = String.join("\n",
                "[2026-12-06T05:00:00Z INFO  vera20k::entry] VERA20k 0.4.6 starting (android/aarch64)",
                "[2026-12-06T05:00:01Z INFO  vera20k::render::gpu] Adapter: Mali-G615 MC6 (Vulkan)",
                "[2026-12-06T05:00:01Z INFO  vera20k::app::initialize] Android startup stage game_asset_discovery: 84 ms (210 ms total; archives mounted)",
                "[2026-12-06T05:00:02Z INFO  vera20k::audio::sfx] Initialized Android audio stream",
                "[2026-12-06T05:00:03Z WARN  vera20k_core::assets] Optional mix missing",
                "continuation detail line") + "\n";
        String digest = EngineLogDigest.summarize(
                new BufferedReader(new StringReader(sampleLog)), sampleLog.length());
        assertTrue(digest.contains("Run length in log: 3 s"));
        assertTrue(digest.contains("Android startup stage game_asset_discovery: 84 ms"));
        assertTrue(digest.contains("Mali-G615 MC6"));
        assertTrue(digest.contains("Initialized Android audio stream"));
        assertTrue(digest.contains("Warnings and errors: 1 total"));
        assertTrue(digest.contains("continuation detail line"));

        assertEquals(
                "No engine log (ra2.log) was found.\n",
                EngineLogDigest.summarize(new File(temporary.getRoot(), "missing-ra2.log")));
        assertEquals(
                "No native engine startup stage trace was recorded yet.\n",
                StartupStageDigest.read(new File(temporary.getRoot(), "missing-stages.txt")).formatSummary());

        assertEquals("1.3.255", DeviceProfile.formatVulkan((1 << 22) | (3 << 12) | 255));
        assertEquals("not declared", DeviceProfile.formatVulkan(0));
        assertEquals("not readable", DeviceProfile.formatCoreMaxFrequencies(4, idx -> idx == 0 ? "bad" : ""));
        assertEquals("3200 MHz, 2400 MHz", DeviceProfile.formatCoreMaxFrequencies(
                3, idx -> idx == 0 ? "3200000\n" : (idx == 1 ? "" : "2400000")));
        Map<String, Integer> cpuFields = DeviceProfile.cpuInfoFields(
                "processor\t: 0\nCPU part\t: 0xd81\nprocessor\t: 1\nCPU part\t: 0xd81\nHardware\t: MT6897\n");
        assertEquals(Integer.valueOf(2), cpuFields.get("cpu part: 0xd81"));
        assertEquals(Integer.valueOf(1), cpuFields.get("hardware: MT6897"));
        assertTrue(DeviceProfile.cpuInfoFields(null).isEmpty());

        String nullCtxProfile = DeviceProfile.describe(null);
        assertTrue(nullCtxProfile.contains("[Device]"));
        assertTrue(nullCtxProfile.contains("[CPU]"));
        assertTrue(nullCtxProfile.contains("ActivityManager unavailable"));

        Application app = ApplicationProvider.getApplicationContext();
        String roboProfile = DeviceProfile.describe(app);
        assertTrue(roboProfile.contains("[GPU"));
        assertTrue(roboProfile.contains("[Display]"));
    }
}
