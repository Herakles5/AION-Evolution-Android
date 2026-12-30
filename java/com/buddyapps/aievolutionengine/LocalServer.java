package com.buddyapps.aievolutionengine;

import android.content.Context;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Startet die mitgelieferte llama.cpp-Engine als eigenen Prozess aus dem
 * nativen Bibliotheksverzeichnis der App. Die Engine lauscht nur auf
 * 127.0.0.1 und braucht weder Internet noch WLAN.
 */
public class LocalServer {
    public static final int PORT = 8080;
    public static final String BASE_URL = "http://127.0.0.1:" + PORT;
    public static final String MODEL_NAME = "Qwen3.5-2B-Q4_0.gguf";
    public static final String MODEL_URL =
            "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_0.gguf";
    public static final long MODEL_BYTES = 1214873856L;

    private static Process process;
    private static long runningModelLength = -1L;

    public static File modelFile(Context context) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        return new File(dir, MODEL_NAME);
    }

    public static boolean isHealthy(int timeoutMs) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BASE_URL + "/health").openConnection();
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            return connection.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Beendet die von der App gestartete Engine, um Arbeitsspeicher freizugeben.
     * Solange eine Begleit-App (z. B. Curiosity Assistant) an den EngineGateService
     * gebunden ist, bleibt die Engine jedoch am Laufen, damit deren laufende oder
     * naechste Anfrage nicht mitten im Betrieb abgebrochen wird.
     */
    public static synchronized void stop() {
        if (EngineGateService.hasCompanionClient()) {
            return;
        }
        if (process != null) {
            Process running = process;
            process = null;
            runningModelLength = -1L;
            try {
                running.destroy();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Sorgt dafür, dass die lokale Engine läuft. Gibt null zurück, wenn sie
     * erreichbar ist, sonst eine Fehlermeldung.
     */
    public static synchronized String ensureRunning(Context context) {
        File model = modelFile(context);
        if (isHealthy(700)) {
            // If the model file on disk was replaced since this server process
            // started, restart our process so the new model is actually loaded.
            if (process != null && process.isAlive() && runningModelLength > 0
                    && model.isFile() && model.length() != runningModelLength) {
                Process stale = process;
                process = null;
                runningModelLength = -1L;
                try {
                    stale.destroy();
                    stale.waitFor(4, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            } else {
                return null;
            }
        }
        if (!model.isFile()) {
            return "Local model missing (tap Import or Download in AION)";
        }
        if (model.length() < ModelInstaller.MIN_MODEL_BYTES) {
            return "Local model incomplete (re-import or re-download in AION)";
        }

        File nativeDir = new File(context.getApplicationInfo().nativeLibraryDir);
        File server = new File(nativeDir, "libllama-server.so");
        if (!server.isFile()) {
            return "Local engine missing in " + nativeDir.getAbsolutePath();
        }

        try {
            if (process != null && !process.isAlive()) {
                process = null;
                runningModelLength = -1L;
            }
            if (process == null) {
                ProcessBuilder builder = new ProcessBuilder(
                        server.getAbsolutePath(),
                        "-m", model.getAbsolutePath(),
                        "--host", "127.0.0.1",
                        "--port", String.valueOf(PORT),
                        "-c", "1024",
                        "-t", "4",
                        "--no-repack",
                        "--fit", "off");
                builder.directory(nativeDir);
                builder.environment().put("LD_LIBRARY_PATH", nativeDir.getAbsolutePath());
                builder.redirectErrorStream(true);
                File log = new File(context.getFilesDir(), "llama-server.log");
                if (log.length() > 512 * 1024) {
                    //noinspection ResultOfMethodCallIgnored
                    log.delete();
                }
                builder.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
                process = builder.start();
                runningModelLength = model.length();
            }

            long deadline = System.currentTimeMillis() + 120000L;
            while (System.currentTimeMillis() < deadline) {
                if (isHealthy(600)) {
                    return null;
                }
                if (process != null && !process.isAlive()) {
                    break;
                }
                Thread.sleep(500L);
            }
            if (isHealthy(600)) {
                return null;
            }
            return "Local engine not responding (log: " + new File(context.getFilesDir(), "llama-server.log").getAbsolutePath() + ")";
        } catch (Exception e) {
            return "Failed to start local engine: " + e;
        }
    }
}
