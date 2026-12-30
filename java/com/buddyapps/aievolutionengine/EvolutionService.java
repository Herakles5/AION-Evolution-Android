package com.buddyapps.aievolutionengine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Vordergrunddienst fuer den autonomen Evolutionszyklus. Er startet die
 * eingebaute lokale Qwen-Engine, laesst den AionEngine-Zyklus in einem
 * eigenen Thread laufen, speichert den Lernzustand und meldet neue Regeln
 * bzw. kristallisiertes Wissen als Android-Benachrichtigung. Diese
 * Benachrichtigungen kann Buddy ueber eine Benachrichtigungsregel empfangen.
 */
public class EvolutionService extends Service {
    private static final String TAG = "AionEvolution";

    public static final String ACTION_START = "com.buddyapps.aievolutionengine.action.START_AUTONOMOUS";
    public static final String ACTION_STOP = "com.buddyapps.aievolutionengine.action.STOP_AUTONOMOUS";

    public static final String PREFS = "aion_autonomous";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_INTERVAL = "interval_minutes";
    public static final String KEY_LAST_RUN = "last_run";
    public static final String KEY_NEXT_RUN = "next_run";
    public static final String KEY_LAST_EVENT = "last_event";
    public static final String KEY_CYCLES_DONE = "cycles_done";
    public static final int DEFAULT_INTERVAL_MINUTES = 3;
    private static final float MAX_CYCLE_TEMP_C = 40.0f;
    private static final long THERMAL_COOLDOWN_MS = 3 * 60 * 1000L;

    private static final String CHANNEL_STATUS = "evolution_status";
    private static final String CHANNEL_INSIGHTS = "evolution_insights";
    private static final int NOTIF_STATUS = 1001;
    private static final int NOTIF_INSIGHT_BASE = 2000;

    private static final String UPDATE_PREFS = "app_update_prefs";
    private static final String KEY_LAST_UPDATE_CHECK = "last_check";
    private static final long UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;

    private static volatile boolean running = false;

    private NotificationManager notificationManager;
    private PowerManager.WakeLock wakeLock;
    private Thread worker;
    private volatile String lastStatusText = "Autonomous mode active – starting…";

    public static boolean isRunning() {
        return running;
    }

    public static boolean isAutonomousEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    public static int getIntervalMinutes(Context context) {
        int value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_INTERVAL, DEFAULT_INTERVAL_MINUTES);
        return Math.max(1, Math.min(720, value));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        KnowledgeHubServer.start(this);
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createChannels();

        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AionEvolution:cycle");
            wakeLock.setReferenceCounted(false);
        }
    }

    private void createChannels() {
        if (notificationManager == null) {
            return;
        }
        NotificationChannel status = new NotificationChannel(
                CHANNEL_STATUS, "Autonomous operation", NotificationManager.IMPORTANCE_LOW);
        status.setDescription("Shows that AION Evolution is working in the background.");
        notificationManager.createNotificationChannel(status);

        NotificationChannel insights = new NotificationChannel(
                CHANNEL_INSIGHTS, "New insights", NotificationManager.IMPORTANCE_DEFAULT);
        insights.setDescription("Reports new rules and crystallized knowledge from the evolution cycle.");
        notificationManager.createNotificationChannel(insights);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            prefs.edit()
                    .putBoolean(KEY_ENABLED, false)
                    .putLong(KEY_NEXT_RUN, 0L)
                    .putString(KEY_LAST_EVENT, "Autonomous mode stopped")
                    .apply();
            running = false;
            if (worker != null) {
                worker.interrupt();
            }
            LocalServer.stop();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action)) {
            prefs.edit().putBoolean(KEY_ENABLED, true).apply();
        }

        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        // When the service is already running, keep the current status text instead of
        // overwriting it with "starting…" (e.g. when the user just changes the interval).
        String initialStatus = running ? lastStatusText : "Autonomous mode active – starting…";
        startForeground(NOTIF_STATUS, buildStatusNotification(initialStatus));
        if (!running) {
            running = true;
            worker = new Thread(this::runLoop, "aion-autonomous");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
        releaseWakeLock();
        LocalServer.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void runLoop() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Log.i(TAG, "Autonomous evolution cycle started");
        while (running) {
            long started = System.currentTimeMillis();
            prefs.edit()
                    .putLong(KEY_LAST_RUN, started)
                    .putLong(KEY_NEXT_RUN, 0L)
                    .putString(KEY_LAST_EVENT, "Cycle running…")
                    .apply();
            updateStatusNotification("Cycle running (generation " + currentGeneration() + ")…");
            Log.i(TAG, "Cycle starting");
            long thermalPauseUntil = 0L;

            try {
                if (wakeLock != null) {
                    wakeLock.acquire(30 * 60 * 1000L);
                }
                if (!running) {
                    break;
                }
                LocalServer.stop();
                float tempC = batteryTemperatureC();
                if (tempC >= MAX_CYCLE_TEMP_C) {
                    thermalPauseUntil = System.currentTimeMillis() + THERMAL_COOLDOWN_MS;
                    String reason = "Thermal guard: battery " + String.format(Locale.US, "%.1f", tempC)
                            + "°C, pausing cycles for 3 min to cool down";
                    prefs.edit().putString(KEY_LAST_EVENT, reason).apply();
                    updateStatusNotification(reason);
                    appendEventLog(reason);
                    Log.i(TAG, reason);
                } else {
                    // Dual-boxing: DualBoxProvider uses the free remote AI when online
                    // and starts the local Qwen engine only as fallback.
                    if (running) {
                        boolean ranCycle = runSingleCycle(prefs);
                        if (ranCycle) {
                            // Free the local model memory between cycles so Android does not kill
                            // the app under memory pressure while idle.
                            LocalServer.stop();
                        }
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "Error in autonomous cycle", t);
                prefs.edit().putString(KEY_LAST_EVENT, "Error: " + t).apply();
                updateStatusNotification("Cycle error: " + t);
                appendEventLog("Error: " + t + " | " + stackSummary(t));
                LocalServer.stop();
            } finally {
                releaseWakeLock();
            }

            // Periodic in-app update check (throttled to 24h). Runs on this worker thread
            // ("aion-autonomous", not the main thread), so network/download is allowed.
            checkForAppUpdate();

            if (!running) {
                break;
            }
            long cycleFinishedAt = System.currentTimeMillis();
            if (thermalPauseUntil > 0) {
                prefs.edit().putLong(KEY_NEXT_RUN, thermalPauseUntil).apply();
                String coolText = "Cooling down – checking again in 3 min";
                updateStatusNotification(coolText);
                Log.i(TAG, coolText);
                while (running && System.currentTimeMillis() < thermalPauseUntil) {
                    long remaining = thermalPauseUntil - System.currentTimeMillis();
                    try {
                        Thread.sleep(Math.min(remaining, 1000L));
                    } catch (InterruptedException e) {
                        if (!running) {
                            break;
                        }
                    }
                }
            } else {
                // The wait is recomputed every second from the current interval setting, so a
                // changed interval (e.g. 3 -> 1 min in the UI) takes effect immediately instead
                // of only after the next cycle.
                int lastLoggedInterval = getIntervalMinutes(this);
                prefs.edit().putLong(KEY_NEXT_RUN, cycleFinishedAt + lastLoggedInterval * 60000L).apply();
                String idleText = "Idle – next cycle in " + lastLoggedInterval + " min (Gen " + currentGeneration() + ")";
                updateStatusNotification(idleText);
                Log.i(TAG, idleText);
                while (running) {
                    int currentInterval = getIntervalMinutes(this);
                    long target = cycleFinishedAt + currentInterval * 60000L;
                    if (currentInterval != lastLoggedInterval) {
                        lastLoggedInterval = currentInterval;
                        prefs.edit().putLong(KEY_NEXT_RUN, target).apply();
                        String updatedText = "Idle – next cycle in " + currentInterval + " min (Gen " + currentGeneration() + ")";
                        updateStatusNotification(updatedText);
                        Log.i(TAG, "Interval changed: " + updatedText);
                    }
                    if (System.currentTimeMillis() >= target) {
                        break;
                    }
                    long remaining = target - System.currentTimeMillis();
                    try {
                        Thread.sleep(Math.min(remaining, 1000L));
                    } catch (InterruptedException e) {
                        if (!running) {
                            break;
                        }
                    }
                }
            }
        }
        Log.i(TAG, "Autonomous evolution cycle stopped");
    }

    /** Battery temperature in °C, or -1 when the device does not report it. */
    private float batteryTemperatureC() {
        try {
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) {
                return -1f;
            }
            int tenths = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            return tenths < 0 ? -1f : tenths / 10f;
        } catch (Exception e) {
            return -1f;
        }
    }

    private boolean runSingleCycle(SharedPreferences prefs) {
        AionEngine engine = EngineStore.get(this);
        if (engine.isCycleRunning()) {
            appendEventLog(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + " | Cycle skipped: another evolution cycle is already running");
            return false;
        }
        DualBoxProvider provider = new DualBoxProvider(this);
        engine.setInferenceProvider(provider);
        engine.setEpisodicMemory(new EpisodicMemory(new File(getFilesDir(), "aion-episodes.json")));

        List<String> rulesBefore = engine.getLearnedRules();
        int generationBefore = engine.getGeneration();
        int crystallizedBefore = engine.getCrystallizedCount();

        long cycleStart = System.currentTimeMillis();
        String cycleLog = engine.runCycle();
        appendEventLog("AI backend used: " + provider.getLastSource()
                + (provider.getLastDetail().isEmpty() ? "" : " (" + provider.getLastDetail() + ")"));
        long cycleSeconds = (System.currentTimeMillis() - cycleStart) / 1000L;
        if (cycleLog != null && cycleLog.startsWith(AionEngine.CYCLE_SKIPPED_PREFIX)) {
            appendEventLog(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + " | Cycle skipped: another evolution cycle is already running");
            return false;
        }
        EngineStore.saveIfCurrent(this, engine);

        List<String> rulesAfter = engine.getLearnedRules();
        List<String> detectedNewRules = new ArrayList<>();
        for (String rule : rulesAfter) {
            // Semantic repeat filter: a reworded copy of an existing rule is not "new".
            if (!InsightDedupe.isDuplicate(rule, rulesBefore)) {
                detectedNewRules.add(rule);
            }
        }
        // Greedy dedupe within this cycle so a notification never lists two near-identical rules.
        List<String> newRules = InsightDedupe.unique(detectedNewRules);
        int generationAfter = engine.getGeneration();
        int crystallizedAfter = engine.getCrystallizedCount();
        int crystallizedDelta = crystallizedAfter - crystallizedBefore;
        boolean modelBacked = cycleLog != null && cycleLog.contains("Insight [model]");

        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        int exported = 0;
        int exportedCrystals = 0;
        boolean exportTried = false;
        try {
            exported = KnowledgeExchange.exportNewRules(this, generationAfter, rulesAfter);
            exportTried = true;
        } catch (Throwable t) {
            appendEventLog(stamp + " | Knowledge export error (rules): " + t);
        }
        try {
            exportedCrystals = KnowledgeExchange.exportCrystals(this, generationAfter, engine.getCrystalRecords());
            exportTried = true;
        } catch (Throwable t) {
            appendEventLog(stamp + " | Knowledge export error (crystals): " + t);
        }
        if (exportTried && (exported > 0 || exportedCrystals > 0)) {
            appendEventLog(stamp + " | Knowledge export: " + exported
                    + " rule packet(s), " + exportedCrystals + " crystal packet(s) -> " + KnowledgeExchange.HUB_SUBDIR);
        }
        try {
            if (KnowledgeHubPusher.isConfigured(this)) {
                int pushed = KnowledgeHubPusher.pushPending(this);
                if (pushed > 0) {
                    appendEventLog(stamp + " | GitHub auto-push: " + pushed
                            + " new packet(s) uploaded for desktop fusion");
                }
            }
        } catch (Throwable t) {
            appendEventLog(stamp + " | GitHub auto-push error: " + t);
        }
        StringBuilder event = new StringBuilder();
        event.append(stamp).append(" | Gen ").append(generationBefore).append(" -> ").append(generationAfter)
                .append(" | ").append(cycleSeconds).append("s");
        if (!newRules.isEmpty()) {
            event.append(" | +").append(newRules.size()).append(" rule(s)");
            for (String rule : newRules) {
                event.append(" | ").append(oneLine(rule));
            }
        }
        if (crystallizedDelta > 0) {
            event.append(" | +").append(crystallizedDelta).append(" crystallized");
        }
        if (newRules.isEmpty() && crystallizedDelta <= 0) {
            event.append(modelBacked ? " | no new rule" : " | no model insight (fallback not stored)");
        }
        appendEventLog(event.toString());

        boolean hasNews = !newRules.isEmpty() || crystallizedDelta > 0;
        if (hasNews) {
            String title = "AION Evolution: new insight (Gen " + generationAfter + ")";
            StringBuilder body = new StringBuilder();
            if (!newRules.isEmpty()) {
                body.append("New rules (").append(newRules.size()).append("):\n");
                int from = Math.max(0, newRules.size() - 4);
                for (int i = from; i < newRules.size(); i++) {
                    body.append("• ").append(trim(newRules.get(i), 260)).append('\n');
                }
            }
            if (crystallizedDelta > 0) {
                body.append("Crystallized knowledge: +").append(crystallizedDelta).append('\n');
            }
            body.append("Generation ").append(generationBefore).append(" → ").append(generationAfter)
                    .append(" | Rules: ").append(rulesAfter.size());

            String shortText = newRules.isEmpty()
                    ? "Crystallized knowledge: +" + crystallizedDelta
                    : trim(oneLine(newRules.get(newRules.size() - 1)), 180);
            notifyInsight(generationAfter, title, shortText, body.toString().trim());

            String summary = "Gen " + generationAfter + ": "
                    + (newRules.isEmpty() ? "+" + crystallizedDelta + " crystallized"
                    : trim(oneLine(newRules.get(newRules.size() - 1)), 140));
            prefs.edit()
                    .putString(KEY_LAST_EVENT, summary)
                    .putInt(KEY_CYCLES_DONE, prefs.getInt(KEY_CYCLES_DONE, 0) + 1)
                    .apply();
            Log.i(TAG, "New insight reported: " + summary);
        } else {
            String noNews = modelBacked
                    ? "Gen " + generationAfter + ": cycle complete, no new rule"
                    : "Gen " + generationAfter + ": no usable model insight (fallback not stored)";
            prefs.edit()
                    .putString(KEY_LAST_EVENT, noNews)
                    .putInt(KEY_CYCLES_DONE, prefs.getInt(KEY_CYCLES_DONE, 0) + 1)
                    .apply();
            Log.i(TAG, "Cycle finished without a new rule (Gen " + generationAfter + ")");
        }
        // Der vollstaendige Zyklus-Logauszug bleibt zusaetzlich in der Ereignisdatei erhalten.
        if (cycleLog != null && cycleLog.isEmpty()) {
            Log.d(TAG, "Empty cycle log");
        }

        // Erdbeben-Alarm: nach jedem Zyklus die lebenden Feeds pruefen und bei
        // neuen Erkenntnissen einen Evolutionsbericht in die X/FB-Queues legen.
        if (EarthquakeMonitor.isEnabled(this)) {
            final AionEngine monitorEngine = engine;
            final List<String> monitorNewRules = newRules;
            final int monitorGenBefore = generationBefore;
            final int monitorGenAfter = generationAfter;
            final int monitorCrystallized = crystallizedDelta;
            final boolean monitorHasNews = hasNews;
            new Thread(() -> {
                try {
                    EarthquakeMonitor.runCheck(this);
                    if (monitorHasNews) {
                        EarthquakeMonitor.queueEvolutionReport(this, monitorEngine, monitorNewRules,
                                monitorGenBefore, monitorGenAfter, monitorCrystallized);
                    }
                } catch (Throwable t) {
                    // Never let a background helper crash the whole app process.
                    Log.e(TAG, "Earthquake monitor error", t);
                    appendEventLog("Earthquake monitor error: " + t);
                }
            }, "aion-earthquake").start();
        }
        return true;
    }

    private static String stackSummary(Throwable t) {
        StringBuilder out = new StringBuilder();
        StackTraceElement[] trace = t.getStackTrace();
        int limit = Math.min(trace.length, 6);
        for (int i = 0; i < limit; i++) {
            out.append(" at ").append(trace[i]);
        }
        return out.toString();
    }

    private int currentGeneration() {
        return EngineStore.get(this).getGeneration();
    }

    private void notifyInsight(int generation, String title, String text, String bigText) {
        if (notificationManager == null) {
            return;
        }
        Notification notification = new Notification.Builder(this, CHANNEL_INSIGHTS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(bigText))
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build();
        int id = NOTIF_INSIGHT_BASE + (Math.abs(generation) % 1000);
        notificationManager.notify(id, notification);
    }

    private void checkForAppUpdate() {
        try {
            SharedPreferences updatePrefs = getSharedPreferences(UPDATE_PREFS, MODE_PRIVATE);
            long now = System.currentTimeMillis();
            long lastCheck = updatePrefs.getLong(KEY_LAST_UPDATE_CHECK, 0L);
            if (now - lastCheck < UPDATE_CHECK_INTERVAL_MS) {
                return;
            }
            // Record attempt timestamp (even on failure) to avoid hammering when offline.
            updatePrefs.edit().putLong(KEY_LAST_UPDATE_CHECK, now).apply();

            AppUpdater.UpdateInfo info = AppUpdater.check(this);
            if (info == null) {
                Log.i(TAG, "App update check: no update available.");
                return;
            }

            String versionLabel = (info.versionName == null || info.versionName.trim().isEmpty())
                    ? String.valueOf(info.versionCode) : info.versionName.trim();
            String msg = "Update " + versionLabel + " available \u2013 downloading\u2026";
            Log.i(TAG, "App update available: " + versionLabel + " (" + info.apkName + ")");
            appendEventLog("App update: " + msg);
            updateStatusNotification(msg);

            File dir = new File(getFilesDir(), "updates");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File target = new File(dir, info.apkName);
            File[] existing = dir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f == null) continue;
                    if (target.getName().equals(f.getName())) continue;
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }

            boolean needsDownload = !target.exists() || !AppUpdater.verify(info, target);
            if (target.exists() && needsDownload) {
                Log.w(TAG, "App update: existing file failed SHA-256 verification, re-downloading.");
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            if (!needsDownload) {
                Log.i(TAG, "App update: reusing verified download " + target.getName());
            }

            // Hold wake lock during download+install (after cycle lock was released in runLoop)
            // to avoid Doze interrupting the ~14 MB download. Hard timeout + finally release.
            if (wakeLock != null) {
                wakeLock.acquire(10 * 60 * 1000L);
            }
            try {
                File apk = target;
                if (needsDownload) {
                    apk = AppUpdater.download(this, info, null);
                }

                // Call install() even when canInstall() is false: STATUS_PENDING_USER_ACTION
                // will route the user to the system "Install unknown apps" page via the receiver.
                if (!AppUpdater.canInstall(this)) {
                    Log.i(TAG, "App update: install permission not granted yet; requesting via installer flow.");
                }
                AppUpdater.install(this, apk);
                appendEventLog("App update: installer launched for " + versionLabel);
                Log.i(TAG, "App update: installer launched for " + versionLabel);
            } finally {
                releaseWakeLock();
            }
        } catch (Throwable t) {
            Log.w(TAG, "App update check failed: " + t);
            try {
                appendEventLog("App update check failed: " + t);
            } catch (Throwable ignored) {
            }
        }
    }

    private void updateStatusNotification(String text) {
        lastStatusText = text;
        if (notificationManager == null) {
            return;
        }
        notificationManager.notify(NOTIF_STATUS, buildStatusNotification(text));
    }

    private Notification buildStatusNotification(String text) {
        return new Notification.Builder(this, CHANNEL_STATUS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("AION Evolution – autonomous")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private PendingIntent openAppIntent() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void appendEventLog(String line) {
        try {
            File file = new File(getFilesDir(), "evolution-events.log");
            if (file.length() > 1024 * 1024) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                writer.write(line.replace('\n', ' ').replace('\r', ' '));
                writer.write('\n');
            }
        } catch (Exception e) {
            Log.w(TAG, "Event log not writable: " + e);
        }
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static String trim(String text, int max) {
        String clean = text == null ? "" : text.trim();
        return clean.length() <= max ? clean : clean.substring(0, max) + "…";
    }
}
