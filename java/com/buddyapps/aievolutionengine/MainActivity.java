package com.buddyapps.aievolutionengine;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 41;

    private AionEngine engine;
    private EditText taskInput;
    private EditText serverInput;
    private EditText intervalInput;
    private TextView statusView;
    private TextView autonomousView;
    private TextView aiBackendView;
    private TextView githubStatusView;
    private EditText githubTokenInput;
    private EditText githubRepoInput;
    private EditText githubBranchInput;
    private TextView logView;
    private LiveMonitorView liveMonitorView;
    private Button earthquakeButton;
    private int cycleCounter = 0;
    private final List<Button> actionButtons = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            refreshAutonomousStatus();
            if (aiBackendView != null) {
                aiBackendView.setText(DualBoxProvider.describeCurrent(MainActivity.this));
            }
            if (githubStatusView != null) {
                githubStatusView.setText(KnowledgeHubPusher.describeStatus(MainActivity.this));
            }
            statusView.setText(EngineStore.cachedStatus());
            if (liveMonitorView != null) {
                SharedPreferences p = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
                liveMonitorView.update(EngineStore.get(MainActivity.this), p.getString(EvolutionService.KEY_LAST_EVENT, ""));
            }
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        KnowledgeHubServer.start(this);
        getExternalFilesDir(null);
        engine = EngineStore.get(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(32, 32, 32, 32);
        scroll.addView(content);

        TextView title = new TextView(this);
        title.setText("AION Nexus Evolution Engine");
        title.setTextSize(26);
        content.addView(title);

        TextView note = new TextView(this);
        note.setText("Dual-boxing AI: while online, AION Evolution first uses a free remote AI agent model (OpenAI-compatible; default Pollinations, configurable via SharedPreferences aion_remote_ai) for planning, insights and evaluation. If the remote model is offline, slow or fails, it automatically falls back to the bundled local Qwen engine on 127.0.0.1. Only model-backed rules and crystallized insights are saved and reported as notifications.");
        note.setTextSize(16);
        content.addView(note);

        serverInput = new EditText(this);
        serverInput.setHint("Local engine server");
        serverInput.setText("http://127.0.0.1:8080");
        serverInput.setSingleLine(true);
        content.addView(serverInput);

        taskInput = new EditText(this);
        taskInput.setHint("Enter task or feedback");
        taskInput.setMinLines(2);
        content.addView(taskInput);

        Button addButton = new Button(this);
        addButton.setText("Add task");
        addButton.setOnClickListener(v -> {
            final String task = taskInput.getText().toString().trim();
            if (!task.isEmpty()) {
                taskInput.setText("");
                final AionEngine currentEngine = EngineStore.get(MainActivity.this);
                // Run off the UI thread: while an autonomous cycle is active the engine
                // lock may be held for several minutes.
                new Thread(() -> {
                    currentEngine.addTask(task);
                    EngineStore.saveIfCurrent(MainActivity.this, currentEngine);
                    runOnUiThread(() -> {
                        appendLog("Task added: " + task);
                        updateStatus();
                    });
                }).start();
            }
        });
        actionButtons.add(addButton);
        content.addView(addButton);

        autonomousView = new TextView(this);
        autonomousView.setTextSize(16);
        autonomousView.setPadding(0, 16, 0, 16);
        content.addView(autonomousView);

        aiBackendView = new TextView(this);
        aiBackendView.setTextSize(16);
        aiBackendView.setPadding(24, 16, 24, 16);
        aiBackendView.setBackgroundColor(0xFF101820);
        aiBackendView.setTextColor(0xFFE6EDF3);
        aiBackendView.setText(DualBoxProvider.describeCurrent(this));
        content.addView(aiBackendView);

        liveMonitorView = new LiveMonitorView(this);
        content.addView(liveMonitorView);

        TextView intervalLabel = new TextView(this);
        intervalLabel.setText("Interval between cycles (minutes, applies immediately):");
        intervalLabel.setTextSize(14);
        content.addView(intervalLabel);

        intervalInput = new EditText(this);
        intervalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        intervalInput.setSingleLine(true);
        intervalInput.setText(String.valueOf(EvolutionService.getIntervalMinutes(this)));
        intervalInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyIntervalFromInput();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        content.addView(intervalInput);

        Button startAutonomousButton = new Button(this);
        startAutonomousButton.setText("Start autonomous mode (background)");
        startAutonomousButton.setOnClickListener(v -> startAutonomous());
        actionButtons.add(startAutonomousButton);
        content.addView(startAutonomousButton);

        Button stopAutonomousButton = new Button(this);
        stopAutonomousButton.setText("Stop autonomous mode");
        stopAutonomousButton.setOnClickListener(v -> stopAutonomous());
        actionButtons.add(stopAutonomousButton);
        content.addView(stopAutonomousButton);

        Button batteryButton = new Button(this);
        batteryButton.setText("Disable battery optimization");
        batteryButton.setOnClickListener(v -> requestIgnoreBatteryOptimization());
        content.addView(batteryButton);

        Button runButton = new Button(this);
        runButton.setText("Run evolution cycle now");
        runButton.setOnClickListener(v -> startCycle());
        actionButtons.add(runButton);
        content.addView(runButton);

        Button testButton = new Button(this);
        testButton.setText("Test local model");
        testButton.setOnClickListener(v -> testLocalModel());
        actionButtons.add(testButton);
        content.addView(testButton);

        Button rulesButton = new Button(this);
        rulesButton.setText("Show learned rules");
        rulesButton.setOnClickListener(v -> showRules());
        actionButtons.add(rulesButton);
        content.addView(rulesButton);

        Button diagnosticsButton = new Button(this);
        diagnosticsButton.setText("Show diagnostics");
        diagnosticsButton.setOnClickListener(v -> showDiagnostics());
        content.addView(diagnosticsButton);

        earthquakeButton = new Button(this);
        updateEarthquakeButton();
        earthquakeButton.setOnClickListener(v -> toggleEarthquake());
        content.addView(earthquakeButton);

        TextView githubLabel = new TextView(this);
        githubLabel.setText("GitHub auto-push for desktop fusion (knowledge_hub/android_outbox)");
        githubLabel.setTextSize(16);
        githubLabel.setPadding(0, 24, 0, 4);
        content.addView(githubLabel);

        githubRepoInput = new EditText(this);
        githubRepoInput.setHint("GitHub repo (owner/name)");
        githubRepoInput.setSingleLine(true);
        githubRepoInput.setText(getSharedPreferences(KnowledgeHubPusher.PREFS, MODE_PRIVATE)
                .getString(KnowledgeHubPusher.KEY_REPO, KnowledgeHubPusher.DEFAULT_REPO));
        content.addView(githubRepoInput);

        githubBranchInput = new EditText(this);
        githubBranchInput.setHint("Branch");
        githubBranchInput.setSingleLine(true);
        githubBranchInput.setText(getSharedPreferences(KnowledgeHubPusher.PREFS, MODE_PRIVATE)
                .getString(KnowledgeHubPusher.KEY_BRANCH, KnowledgeHubPusher.DEFAULT_BRANCH));
        content.addView(githubBranchInput);

        githubTokenInput = new EditText(this);
        githubTokenInput.setSingleLine(true);
        githubTokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        refreshGithubTokenHint();
        content.addView(githubTokenInput);

        Button githubSaveButton = new Button(this);
        githubSaveButton.setText("Save GitHub auto-push settings");
        githubSaveButton.setOnClickListener(v -> saveGithubSettings());
        content.addView(githubSaveButton);

        Button githubPushButton = new Button(this);
        githubPushButton.setText("Push new knowledge packets to GitHub now");
        githubPushButton.setOnClickListener(v -> pushKnowledgeNow());
        content.addView(githubPushButton);

        githubStatusView = new TextView(this);
        githubStatusView.setTextSize(14);
        githubStatusView.setPadding(0, 8, 0, 16);
        githubStatusView.setText(KnowledgeHubPusher.describeStatus(this));
        content.addView(githubStatusView);

        Button resetButton = new Button(this);
        resetButton.setText("Reset");
        resetButton.setOnClickListener(v -> {
            cycleCounter++;
            setActionsEnabled(true);
            EngineStore.reset(MainActivity.this);
            engine = EngineStore.get(MainActivity.this);
            updateStatus();
            refreshAutonomousStatus();
            logView.setText("Engine reset.");
        });
        actionButtons.add(resetButton);
        content.addView(resetButton);

        Button restoreButton = new Button(this);
        restoreButton.setText("Restore rules from packets");
        restoreButton.setOnClickListener(v -> {
            engine = EngineStore.get(MainActivity.this);
            int added = EngineStore.restoreFromPackets(MainActivity.this);
            engine = EngineStore.get(MainActivity.this);
            updateStatus();
            refreshAutonomousStatus();
            logView.setText(added > 0
                    ? "Restored " + added + " rules from knowledge packets. Generation continues at "
                            + engine.getGeneration() + "."
                    : "No new rules to restore \u2013 knowledge packets are already reflected in the engine.");
        });
        actionButtons.add(restoreButton);
        content.addView(restoreButton);

        statusView = new TextView(this);
        statusView.setTextSize(18);
        statusView.setPadding(0, 16, 0, 0);
        content.addView(statusView);

        logView = new TextView(this);
        logView.setTextSize(16);
        content.addView(logView);

        setContentView(scroll);
        updateStatus();
        refreshAutonomousStatus();
        logView.setText("Java port with built-in local engine started.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine = EngineStore.get(this);
        if (EvolutionService.isAutonomousEnabled(this) && !EvolutionService.isRunning()) {
            startEvolutionService();
        }
        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
        if (KnowledgeHubPusher.isConfigured(this)) {
            new Thread(() -> {
                try {
                    KnowledgeHubPusher.pushPending(MainActivity.this);
                } catch (Throwable ignored) {
                }
            }, "aion-github-push-resume").start();
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshTask);
        super.onPause();
    }

    private void startAutonomous() {
        int minutes = parseIntervalInput();
        boolean wasEnabled = EvolutionService.isAutonomousEnabled(this);
        intervalInput.setText(String.valueOf(minutes));
        SharedPreferences prefs = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
        prefs.edit()
                .putInt(EvolutionService.KEY_INTERVAL, minutes)
                .putBoolean(EvolutionService.KEY_ENABLED, true)
                .apply();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        }

        startEvolutionService();
        appendLog(wasEnabled
                ? "Interval updated to " + minutes + " min. Autonomous mode keeps running in the background."
                : "Autonomous mode started (interval " + minutes + " min). The evolution cycle now keeps running in the background; new insights appear as notifications.");
        refreshAutonomousStatus();
    }

    /**
     * Called whenever the interval field changes. While autonomous mode is ON a valid
     * value (1-720) is written to the service preferences right away; the running
     * service picks it up within a second and reschedules the next cycle.
     */
    private void applyIntervalFromInput() {
        if (intervalInput == null) {
            return;
        }
        String raw = intervalInput.getText().toString().trim();
        if (raw.isEmpty()) {
            return;
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (Exception e) {
            return;
        }
        if (value < 1 || value > 720) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean(EvolutionService.KEY_ENABLED, false)) {
            return;
        }
        if (prefs.getInt(EvolutionService.KEY_INTERVAL, EvolutionService.DEFAULT_INTERVAL_MINUTES) == value) {
            return;
        }
        prefs.edit().putInt(EvolutionService.KEY_INTERVAL, value).apply();
        // The running service re-reads the interval every second and updates NEXT_RUN itself.
        refreshAutonomousStatus();
    }

    private void stopAutonomous() {
        SharedPreferences prefs = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
        prefs.edit()
                .putBoolean(EvolutionService.KEY_ENABLED, false)
                .putLong(EvolutionService.KEY_NEXT_RUN, 0L)
                .putString(EvolutionService.KEY_LAST_EVENT, "Autonomous mode stopped")
                .apply();
        try {
            startService(new Intent(this, EvolutionService.class)
                    .setAction(EvolutionService.ACTION_STOP));
        } catch (Exception e) {
            appendLog("Could not stop background service: " + e);
        }
        appendLog("Autonomous mode stopped. The local engine is shut down to free memory.");
        refreshAutonomousStatus();
    }

    private void startEvolutionService() {
        try {
            startForegroundService(new Intent(this, EvolutionService.class)
                    .setAction(EvolutionService.ACTION_START));
        } catch (Exception e) {
            appendLog("Background service could not start: " + e);
        }
    }

    private int parseIntervalInput() {
        try {
            int value = Integer.parseInt(intervalInput.getText().toString().trim());
            return Math.max(1, Math.min(720, value));
        } catch (Exception e) {
            return EvolutionService.DEFAULT_INTERVAL_MINUTES;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            appendLog("Note: notifications are not allowed. Without them Buddy cannot receive new insights until you allow notifications for AION Evolution in Android settings.");
        }
    }

    private void requestIgnoreBatteryOptimization() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName())) {
            appendLog("Battery optimization is already disabled for AION Evolution.");
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                appendLog("Could not open battery settings: " + e2);
            }
        }
    }

    private void startCycle() {
        final AionEngine currentEngine = EngineStore.get(this);
        if (currentEngine.isCycleRunning()) {
            appendLog("An evolution cycle is already running. Please wait until it finishes.");
            return;
        }
        final int myCycle = ++cycleCounter;
        final String url = serverUrl();
        setActionsEnabled(false);
        appendLog("Evolution cycle started. Remote AI is tried first; the local model is the fallback, so this can take a few minutes.");
        new Thread(() -> {
            StringBuilder result = new StringBuilder();
            boolean ranCycle = false;
            try {
                // Never call engine methods on the UI thread; the engine itself also
                // keeps its lock free during model calls. Dual-boxing: remote AI first,
                // local Qwen only when the remote is unreachable or fails.
                DualBoxProvider provider = new DualBoxProvider(MainActivity.this);
                currentEngine.setInferenceProvider(provider);
                String cycleResult = currentEngine.runCycle();
                if (cycleResult != null && cycleResult.startsWith(AionEngine.CYCLE_SKIPPED_PREFIX)) {
                    result.append("Another evolution cycle was already running; nothing was changed.");
                } else {
                    ranCycle = true;
                    result.append("AI backend used: ").append(provider.getLastSource());
                    if (!provider.getLastDetail().isEmpty()) {
                        result.append(" (").append(provider.getLastDetail()).append(")");
                    }
                    result.append('\n').append(DualBoxProvider.describeCurrent(MainActivity.this));
                    result.append('\n').append(cycleResult);
                    EngineStore.saveIfCurrent(MainActivity.this, currentEngine);
                    try {
                        KnowledgeExchange.exportNewRules(MainActivity.this,
                                currentEngine.getGeneration(), currentEngine.getLearnedRules());
                    } catch (Throwable ignored) {
                    }
                    try {
                        int pushed = KnowledgeHubPusher.pushPending(MainActivity.this);
                        if (pushed > 0) {
                            result.append('\n').append("GitHub auto-push: ").append(pushed)
                                    .append(" new packet(s) uploaded");
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable t) {
                result.append("Error in evolution cycle: ").append(t);
            } finally {
                if (ranCycle) {
                    // Release any local model memory after the cycle.
                    LocalServer.stop();
                }
            }
            final String finalResult = result.toString();
            runOnUiThread(() -> {
                if (myCycle != cycleCounter || isFinishing() || isDestroyed()) {
                    return;
                }
                appendLog(finalResult);
                updateStatus();
                setActionsEnabled(true);
            });
        }, "aion-manual-cycle").start();
    }

    private void testLocalModel() {
        final String url = serverUrl();
        new Thread(() -> {
            String result;
            String serverError = LocalServer.ensureRunning(MainActivity.this);
            if (serverError != null && url.startsWith(LocalServer.BASE_URL)) {
                result = serverError;
            } else {
                try {
                    result = new LlamaClient(url).complete("Hello. Answer briefly.");
                } catch (Exception e) {
                    result = "Local model not reachable: " + e.getMessage();
                }
            }
            final String finalResult = result;
            runOnUiThread(() -> appendLog(finalResult));
        }).start();
    }

    private String serverUrl() {
        String url = serverInput.getText().toString().trim();
        return url.isEmpty() ? "http://127.0.0.1:8080" : url;
    }

    private void setActionsEnabled(boolean enabled) {
        for (Button button : actionButtons) {
            button.setEnabled(enabled);
        }
    }

    private void toggleEarthquake() {
        boolean enabled = !EarthquakeMonitor.isEnabled(this);
        EarthquakeMonitor.setEnabled(this, enabled);
        updateEarthquakeButton();
        if (enabled) {
            appendLog("Earthquake alarm enabled. Checking for new M5.0+ quakes and queuing an evolution status report (X and Facebook queues).");
            final AionEngine current = EngineStore.get(this);
            new Thread(() -> {
                try {
                    EarthquakeMonitor.runCheck(MainActivity.this);
                    EarthquakeMonitor.queueEvolutionReport(MainActivity.this, current,
                            new ArrayList<String>(), current.getGeneration(), current.getGeneration(), 0);
                } catch (Throwable t) {
                    runOnUiThread(() -> appendLog("Earthquake monitor error: " + t));
                }
            }, "aion-earthquake-manual").start();
        } else {
            appendLog("Earthquake alarm disabled. No new posts will be queued.");
        }
    }

    private void showDiagnostics() {
        new Thread(() -> {
            StringBuilder out = new StringBuilder();
            java.io.File filesDir = getFilesDir();
            out.append("== evolution-events.log (last 25 lines) ==\n");
            out.append(tailLines(new java.io.File(filesDir, "evolution-events.log"), 25));
            java.io.File crash = new java.io.File(filesDir, "crash.log");
            if (crash.isFile()) {
                out.append("\n== crash.log (last 40 lines) ==\n");
                out.append(tailLines(crash, 40));
            } else {
                out.append("\n== crash.log ==\nNo crash recorded.\n");
            }
            out.append("\n== llama-server.log (last 20 lines) ==\n");
            out.append(tailLines(new java.io.File(filesDir, "llama-server.log"), 20));
            final String text = out.toString();
            runOnUiThread(() -> appendLog(text));
        }, "aion-diagnostics").start();
    }

    private static String tailLines(java.io.File file, int maxLines) {
        if (file == null || !file.isFile()) {
            return "(no file)\n";
        }
        java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (lines.size() >= maxLines) {
                    lines.removeFirst();
                }
                lines.addLast(line);
            }
        } catch (Exception e) {
            return "(could not read: " + e + ")\n";
        }
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private void updateEarthquakeButton() {
        earthquakeButton.setText(EarthquakeMonitor.isEnabled(this)
                ? "Earthquake alarm: ON" : "Earthquake alarm: OFF");
    }

    private void showRules() {
        final AionEngine currentEngine = EngineStore.get(this);
        new Thread(() -> {
            List<String> rules = currentEngine.getLearnedRules();
            final StringBuilder text = new StringBuilder("Learned rules (").append(rules.size()).append("):\n");
            for (int i = 0; i < rules.size(); i++) {
                text.append(i + 1).append(". ").append(rules.get(i)).append('\n');
            }
            runOnUiThread(() -> appendLog(text.toString()));
        }).start();
    }

    private void updateStatus() {
        statusView.setText(EngineStore.cachedStatus());
    }

    private void refreshAutonomousStatus() {
        SharedPreferences prefs = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(EvolutionService.KEY_ENABLED, false);
        boolean running = EvolutionService.isRunning();
        int interval = EvolutionService.getIntervalMinutes(this);

        StringBuilder text = new StringBuilder();
        if (!enabled) {
            text.append("Autonomous mode: OFF");
        } else {
            text.append("Autonomous mode: ON – ").append(running ? "running in background" : "service starting…");
            text.append(" (interval ").append(interval).append(" min)");
            long next = prefs.getLong(EvolutionService.KEY_NEXT_RUN, 0L);
            if (running && next > System.currentTimeMillis()) {
                long minutesLeft = (next - System.currentTimeMillis() + 59999L) / 60000L;
                text.append("\nNext cycle in ~").append(minutesLeft).append(" min");
            } else if (running) {
                text.append("\nCycle in progress…");
            }
            long last = prefs.getLong(EvolutionService.KEY_LAST_RUN, 0L);
            if (last > 0) {
                text.append("\nLast cycle: ")
                        .append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(last)));
            }
            String event = prefs.getString(EvolutionService.KEY_LAST_EVENT, "");
            if (!event.isEmpty()) {
                text.append("\nLast event: ").append(event);
            }
            text.append("\nAutonomous cycles: ").append(prefs.getInt(EvolutionService.KEY_CYCLES_DONE, 0));
        }
        autonomousView.setText(text.toString());
    }

    private void saveGithubSettings() {
        String repo = githubRepoInput.getText().toString().trim();
        if (repo.isEmpty()) repo = KnowledgeHubPusher.DEFAULT_REPO;
        String branch = githubBranchInput.getText().toString().trim();
        if (branch.isEmpty()) branch = KnowledgeHubPusher.DEFAULT_BRANCH;
        String newToken = githubTokenInput.getText().toString().trim();
        SharedPreferences prefs = getSharedPreferences(KnowledgeHubPusher.PREFS, MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KnowledgeHubPusher.KEY_REPO, repo)
                .putString(KnowledgeHubPusher.KEY_BRANCH, branch)
                .putBoolean(KnowledgeHubPusher.KEY_ENABLED, true);
        if (!newToken.isEmpty()) {
            editor.putString(KnowledgeHubPusher.KEY_TOKEN, newToken);
        }
        editor.apply();
        githubTokenInput.setText("");
        refreshGithubTokenHint();
        githubStatusView.setText(KnowledgeHubPusher.describeStatus(this));
        boolean hasToken = !prefs.getString(KnowledgeHubPusher.KEY_TOKEN, "").trim().isEmpty();
        String message = hasToken
                ? "GitHub auto-push settings saved for " + repo + " @ " + branch
                        + ". Token saved; new packets are uploaded automatically after each cycle."
                : "No GitHub token saved yet – paste a fine-grained PAT (Contents: read & write) and save again.";
        appendLog(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void refreshGithubTokenHint() {
        SharedPreferences prefs = getSharedPreferences(KnowledgeHubPusher.PREFS, MODE_PRIVATE);
        boolean hasToken = !prefs.getString(KnowledgeHubPusher.KEY_TOKEN, "").trim().isEmpty();
        githubTokenInput.setHint(hasToken
                ? "GitHub token saved (hidden) – leave empty to keep it"
                : "GitHub token required – fine-grained PAT with Contents: read & write");
    }

    private void pushKnowledgeNow() {
        if (!KnowledgeHubPusher.isConfigured(this)) {
            appendLog("GitHub auto-push is not configured yet: paste a GitHub token (fine-grained PAT with Contents: read & write) and tap Save first.");
            Toast.makeText(this, "No GitHub token saved yet – paste your token and tap Save first.", Toast.LENGTH_LONG).show();
            return;
        }
        appendLog("Pushing new knowledge packets to GitHub…");
        Toast.makeText(this, "Checking for new packets to push…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int pushed = KnowledgeHubPusher.pushPending(MainActivity.this);
            final String status = KnowledgeHubPusher.describeStatus(MainActivity.this);
            final String result = pushed > 0
                    ? "GitHub auto-push: " + pushed + " new packet(s) uploaded."
                    : "GitHub auto-push: " + KnowledgeHubPusher.lastStatus(MainActivity.this);
            runOnUiThread(() -> {
                githubStatusView.setText(status);
                appendLog(result);
                Toast.makeText(MainActivity.this, result, Toast.LENGTH_LONG).show();
            });
        }, "aion-github-push-manual").start();
    }

    private void appendLog(String entry) {
        logView.setText(entry + "\n\n" + logView.getText());
    }
}
