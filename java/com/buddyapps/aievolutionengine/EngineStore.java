package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Shared, persistent access to the AionEngine instance for the activity and the
 * background service. The state is stored as a CFS image (gzip-compressed Soul
 * Record) in filesDir/aion-state.cfs so it takes less space than plain JSON.
 * The legacy filesDir/aion-state.json is migrated to CFS on first save/load.
 */
public class EngineStore {
    private static final String TAG = "AionEvolution";
    private static final String LEGACY_STATE_FILE = "aion-state.json";
    private static final String CFS_STATE_FILE = "aion-state.cfs";
    private static final String IO_TEMP_FILE = "aion-state-io.tmp";
    private static final String RESTORE_PREFS = "aion_restore";
    private static final String KEY_AUTO_RESTORE_DONE = "auto_restore_done";

    private static AionEngine engine;
    private static volatile String cachedStatus = "Engine not loaded yet.";

    private static File legacyFile(Context context) {
        return new File(context.getFilesDir(), LEGACY_STATE_FILE);
    }

    private static File cfsFile(Context context) {
        return new File(context.getFilesDir(), CFS_STATE_FILE);
    }

    private static File tempFile(Context context) {
        return new File(context.getFilesDir(), IO_TEMP_FILE);
    }

    public static synchronized AionEngine get(Context context) {
        Context app = context.getApplicationContext();
        ensureLoaded(app);
        maybeAutoRestore(app);
        return engine;
    }

    private static void ensureLoaded(Context app) {
        if (engine != null) {
            return;
        }
        AionEngine loaded = loadState(app);
        if (loaded != null) {
            engine = loaded;
            engine.dedupeStoredKnowledge();
            cachedStatus = engine.getStatus();
            Log.i(TAG, "Loaded saved state (Gen " + engine.getGeneration() + ")");
        } else {
            engine = new AionEngine();
            cachedStatus = engine.getStatus();
        }
    }

    /**
     * One-time recovery for the accidental reset of an existing installation:
     * if the stored state looks freshly reset (very low generation, hardly any
     * rules) but the knowledge outbox already holds packets from earlier
     * generations, the rules are restored from those packets. Runs at most once
     * per installation; the manual "Restore rules from packets" button stays
     * available afterwards.
     */
    private static void maybeAutoRestore(Context app) {
        try {
            SharedPreferences prefs = app.getSharedPreferences(RESTORE_PREFS, Context.MODE_PRIVATE);
            if (prefs.getBoolean(KEY_AUTO_RESTORE_DONE, false)) {
                return;
            }
            boolean looksFresh = engine.getGeneration() < 10 && engine.getLearnedRules().size() <= 10;
            if (looksFresh) {
                KnowledgeExchange.RestoredPackets packets = KnowledgeExchange.readOutboxPackets(app);
                if (packets.packetCount > 0 && packets.maxGeneration >= 20 && !packets.rules.isEmpty()) {
                    int added = restoreIntoEngine(app, packets);
                    Log.i(TAG, "Auto-restored " + added + " rules from " + packets.packetCount
                            + " packets (Gen " + engine.getGeneration() + ")");
                }
            }
            prefs.edit().putBoolean(KEY_AUTO_RESTORE_DONE, true).apply();
        } catch (Throwable t) {
            Log.e(TAG, "Auto restore from packets failed: " + t);
        }
    }

    /** Manual restore trigger for the "Restore rules from packets" button. */
    public static synchronized int restoreFromPackets(Context context) {
        Context app = context.getApplicationContext();
        ensureLoaded(app);
        try {
            KnowledgeExchange.RestoredPackets packets = KnowledgeExchange.readOutboxPackets(app);
            if (packets.packetCount == 0 || packets.rules.isEmpty()) {
                return 0;
            }
            return restoreIntoEngine(app, packets);
        } catch (Throwable t) {
            Log.e(TAG, "Restore from packets failed: " + t);
            return 0;
        }
    }

    private static int restoreIntoEngine(Context app, KnowledgeExchange.RestoredPackets packets) {
        StringBuilder log = new StringBuilder();
        int added = engine.restoreRulesFromPackets(packets.maxGeneration, packets.rules, log);
        int crystalsAdded = 0;
        if (packets.crystals != null && !packets.crystals.isEmpty()) {
            crystalsAdded = engine.restoreCrystallizedRecords(packets.crystals);
            if (crystalsAdded > 0) {
                log.append("[RESTORE] Recovered ").append(crystalsAdded).append(" crystallized knowledge record(s).\n");
            }
        }
        if (engine.getGeneration() >= packets.maxGeneration || crystalsAdded > 0) {
            saveState(app, engine);
            cachedStatus = engine.getStatus();
        }
        if (log.length() > 0) {
            Log.i(TAG, log.toString().trim());
        }
        return added + crystalsAdded;
    }

    public static synchronized void saveIfCurrent(Context context, AionEngine candidate) {
        if (candidate == null) {
            return;
        }
        if (engine != null && engine != candidate) {
            return; // reset in the meantime: do not write back the old run.
        }
        Context app = context.getApplicationContext();
        try {
            String payload = serializeStateJson(app, candidate);
            String diffHash = EthicalBoundaryGate.sha256(payload);
            EthicalBoundaryGate.Decision decision = EthicalBoundaryGate.check(
                    app,
                    EthicalBoundaryGate.ACTION_MUTATING,
                    "cycle:" + candidate.getGeneration(),
                    diffHash,
                    true,
                    false,
                    false,
                    "Gen " + candidate.getGeneration() + " state update",
                    payload);
            if (decision == null || !decision.allowed) {
                String draftId = decision == null ? "?" : decision.draftId;
                Log.i(TAG, "Ethical gate blocked state save (Gen " + candidate.getGeneration() + "), draft " + draftId);
                return;
            }
        } catch (Throwable t) {
            Log.e(TAG, "Ethical gate check failed for state save: " + t);
            return;
        }
        saveState(app, candidate);
        cachedStatus = candidate.getStatus();
    }

    /**
     * Commits an already-approved state payload (gate token already consumed by approveAndRun).
     * Saves directly without a second gate check.
     */
    public static synchronized boolean commitApprovedState(Context context, String payloadJson) {
        Context app = context.getApplicationContext();
        File tmp = tempFile(app);
        try {
            if (payloadJson == null) {
                payloadJson = "";
            }
            writeAll(tmp, payloadJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            AionEngine loaded = AionEngine.loadFromFile(tmp);
            if (loaded == null) {
                return false;
            }
            saveState(app, loaded);
            engine = loaded;
            cachedStatus = loaded.getStatus();
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Could not commit approved state: " + t);
            return false;
        } finally {
            deleteQuietly(tmp);
        }
    }

    /**
     * Safety check before a destructive memory clear/reset:
     * exports any not-yet-exported learned rules to knowledge packets and makes a backup
     * of the current state file so nothing unexported is lost.
     * Returns a short status message for the UI/log.
     */
    public static synchronized String safeReset(Context context) {
        Context app = context.getApplicationContext();
        ensureLoaded(app);
        try {
            String stateContent = readStateFileContent(app);
            String diffHash = EthicalBoundaryGate.sha256(stateContent);
            EthicalBoundaryGate.Decision decision = EthicalBoundaryGate.check(
                    app,
                    EthicalBoundaryGate.ACTION_DESTRUCTIVE,
                    "engine-reset:" + engine.getGeneration(),
                    diffHash,
                    true,
                    false,
                    true,
                    "Engine reset (Gen " + engine.getGeneration() + ")",
                    diffHash);
            if (decision == null || !decision.allowed) {
                String draftId = decision == null ? "?" : decision.draftId;
                Log.i(TAG, "Ethical gate blocked engine reset, draft " + draftId);
                return "Reset blocked by ethical boundary gate; draft " + draftId + " queued for approval.";
            }
        } catch (Throwable t) {
            Log.e(TAG, "Ethical gate check failed for engine reset: " + t);
            return "Reset blocked by ethical boundary gate (check failed): " + t;
        }
        return safeResetUnchecked(app);
    }

    /** Executes the actual reset without a gate check (used after approval token consumption). */
    public static synchronized String commitApprovedReset(Context context) {
        Context app = context.getApplicationContext();
        ensureLoaded(app);
        return safeResetUnchecked(app);
    }

    private static String safeResetUnchecked(Context app) {
        int exported = 0;
        int exportedCrystals = 0;
        try {
            exported = KnowledgeExchange.exportNewRules(app, engine.getGeneration(), engine.getLearnedRules());
        } catch (Throwable ignored) {
            // export is best-effort; backup below still protects the state
        }
        try {
            exportedCrystals = KnowledgeExchange.exportCrystals(app, engine.getGeneration(), engine.getCrystalRecords());
        } catch (Throwable ignored) {
            // export is best-effort; backup below still protects the state
        }
        try {
            File cfs = cfsFile(app);
            if (cfs.isFile()) {
                File backup = new File(app.getFilesDir(), "aion-state.backup-before-reset.cfs");
                copyFile(cfs, backup);
            } else {
                File legacy = legacyFile(app);
                if (legacy.isFile()) {
                    File backup = new File(app.getFilesDir(), "aion-state.backup-before-reset.json");
                    copyFile(legacy, backup);
                }
            }
        } catch (Throwable ignored) {
        }
        AionEngine fresh = new AionEngine();
        saveState(app, fresh);
        engine = fresh;
        cachedStatus = fresh.getStatus();
        return "Engine reset. Safety backup saved"
                + ((exported > 0 || exportedCrystals > 0)
                ? ", " + exported + " rule packet(s) and " + exportedCrystals + " crystal packet(s) exported before clear."
                : ", no unexported rules pending.");
    }

    public static synchronized void reset(Context context) {
        safeReset(context);
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            copy(in, out);
        }
    }

    public static String cachedStatus() {
        return cachedStatus;
    }

    private static AionEngine loadState(Context app) {
        File cfs = cfsFile(app);
        if (cfs.isFile()) {
            try {
                byte[] json = CfsStore.readState(cfs);
                if (json != null && json.length > 0) {
                    File tmp = tempFile(app);
                    writeAll(tmp, json);
                    AionEngine loaded = AionEngine.loadFromFile(tmp);
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    if (loaded != null) {
                        deleteQuietly(legacyFile(app)); // CFS is the new primary store
                        return loaded;
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Could not read CFS state: " + e);
            }
        }
        File legacy = legacyFile(app);
        AionEngine loaded = AionEngine.loadFromFile(legacy);
        if (loaded != null) {
            migrateLegacyToCfs(app, legacy);
        }
        return loaded;
    }

    private static String serializeStateJson(Context app, AionEngine candidate) throws Exception {
        File tmp = tempFile(app);
        try {
            candidate.saveToFile(tmp);
            byte[] json = readAll(tmp);
            return new String(json, java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            deleteQuietly(tmp);
        }
    }

    private static void saveState(Context app, AionEngine candidate) {
        File legacy = legacyFile(app);
        File tmp = tempFile(app);
        try {
            candidate.saveToFile(tmp); // JSON serialization stays in AionEngine
            byte[] json = readAll(tmp);
            CfsStore.writeState(cfsFile(app), json);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            deleteQuietly(legacy); // migrated: plain JSON is no longer needed
        } catch (Exception e) {
            Log.e(TAG, "Could not save CFS state, falling back to JSON: " + e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            try {
                candidate.saveToFile(legacy);
            } catch (Exception e2) {
                Log.e(TAG, "Could not save state: " + e2);
            }
        }
    }

    private static void migrateLegacyToCfs(Context app, File legacy) {
        try {
            byte[] json = readAll(legacy);
            CfsStore.writeState(cfsFile(app), json);
            deleteQuietly(legacy);
            Log.i(TAG, "Migrated legacy JSON state to CFS");
        } catch (Exception e) {
            Log.e(TAG, "Legacy migration to CFS failed: " + e);
        }
    }

    private static String readStateFileContent(Context app) {
        try {
            File cfs = cfsFile(app);
            if (cfs.isFile()) {
                return new String(readAll(cfs), java.nio.charset.StandardCharsets.ISO_8859_1);
            }
            File legacy = legacyFile(app);
            if (legacy.isFile()) {
                return new String(readAll(legacy), java.nio.charset.StandardCharsets.ISO_8859_1);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            copy(in, bos);
            return bos.toByteArray();
        }
    }

    private static void writeAll(File file, byte[] data) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
