package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.util.Log;

import java.io.File;

/**
 * Gemeinsamer, persistenter Zugriff auf die AionEngine-Instanz fuer Activity
 * und Hintergrunddienst. Der Zustand wird nach jedem Zyklus in
 * filesDir/aion-state.json gespeichert und beim Start wieder geladen.
 */
public class EngineStore {
    private static final String TAG = "AionEvolution";
    private static final String STATE_FILE = "aion-state.json";

    private static AionEngine engine;
    private static volatile String cachedStatus = "Engine not loaded yet.";

    private static File stateFile(Context context) {
        return new File(context.getFilesDir(), STATE_FILE);
    }

    public static synchronized AionEngine get(Context context) {
        Context app = context.getApplicationContext();
        if (engine == null) {
            AionEngine loaded = AionEngine.loadFromFile(stateFile(app));
            if (loaded != null) {
                engine = loaded;
                cachedStatus = engine.getStatus();
                Log.i(TAG, "Loaded saved state (Gen " + engine.getGeneration() + ")");
            } else {
                engine = new AionEngine();
                cachedStatus = engine.getStatus();
            }
        }
        return engine;
    }

    public static synchronized void saveIfCurrent(Context context, AionEngine candidate) {
        if (candidate == null) {
            return;
        }
        if (engine != null && engine != candidate) {
            return; // Inzwischen zurueckgesetzt: alten Lauf nicht zurueckschreiben.
        }
        Context app = context.getApplicationContext();
        File file = stateFile(app);
        try {
            candidate.saveToFile(file);
        } catch (Exception e) {
            Log.e(TAG, "Could not save state: " + e);
        }
        cachedStatus = candidate.getStatus();
    }

    public static synchronized void reset(Context context) {
        Context app = context.getApplicationContext();
        AionEngine fresh = new AionEngine();
        try {
            fresh.saveToFile(stateFile(app));
        } catch (Exception e) {
            Log.e(TAG, "Could not save reset state: " + e);
        }
        engine = fresh;
        cachedStatus = fresh.getStatus();
    }

    public static String cachedStatus() {
        return cachedStatus;
    }
}
