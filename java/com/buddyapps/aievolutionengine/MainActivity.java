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

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 41;
    private static final int REQUEST_IMPORT_GGUF = 42;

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
    private TextView localModelView;
    private TextView loginStatusView;
    private EditText remoteUrlInput;
    private EditText remoteModelInput;
    private EditText remoteKeyInput;
    private Button modelImportButton;
    private Button modelDownloadButton;
    private Button aiConnectButton;
    private static final Object MODEL_JOB_LOCK = new Object();
    private static final Object LOGIN_LOCK = new Object();
    private static volatile boolean modelJobRunning = false;
    private static volatile String modelProgressText = "";
    private static volatile int loginGeneration = 0;
    private LiveMonitorView liveMonitorView;
    private Button earthquakeButton;
    private Button ethicalGateButton;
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
            if (localModelView != null) {
                refreshLocalModelView();
            }
            if (githubStatusView != null) {
                githubStatusView.setText(KnowledgeHubPusher.describeStatus(MainActivity.this));
            }
            if (ethicalGateButton != null) {
                updateEthicalGateButton();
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
        note.setText("Dual-boxing AI: AION uses online AI first and falls back automatically to the local Qwen engine on this phone. For reliable online AI without the shared 45-second-per-network free limit, tap 'Connect Pollinations' below (free account, own API key per phone). For offline/local AI, import Qwen3.5-2B-Q4_0.gguf from SD card or download it once.");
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

        TextView aiSetupTitle = new TextView(this);
        aiSetupTitle.setText("AI connection & local model setup");
        aiSetupTitle.setTextSize(18);
        aiSetupTitle.setPadding(0, 24, 0, 8);
        content.addView(aiSetupTitle);

        aiConnectButton = new Button(this);
        aiConnectButton.setText("Connect Pollinations (free account, recommended)");
        aiConnectButton.setOnClickListener(v -> startPollinationsLogin());
        content.addView(aiConnectButton);

        Button disconnectPollinationsButton = new Button(this);
        disconnectPollinationsButton.setText("Disconnect online key (keyless / local Qwen)");
        disconnectPollinationsButton.setOnClickListener(v -> {
            synchronized (LOGIN_LOCK) {
                loginGeneration++;
                DualBoxProvider.clearSavedKey(this);
            }
            refreshRemoteInputs();
            if (loginStatusView != null) {
                loginStatusView.setText("");
            }
            if (aiConnectButton != null) {
                aiConnectButton.setEnabled(true);
            }
            aiBackendView.setText(DualBoxProvider.describeCurrent(this));
            appendLog("Online API key removed. Using keyless classic endpoint and/or local Qwen.");
            Toast.makeText(this, "Online key removed", Toast.LENGTH_SHORT).show();
        });
        content.addView(disconnectPollinationsButton);

        loginStatusView = new TextView(this);
        loginStatusView.setTextSize(14);
        loginStatusView.setPadding(0, 4, 0, 12);
        content.addView(loginStatusView);

        localModelView = new TextView(this);
        localModelView.setTextSize(15);
        localModelView.setPadding(0, 8, 0, 4);
        content.addView(localModelView);

        modelImportButton = new Button(this);
        modelImportButton.setText("Import GGUF model from file / SD card");
        modelImportButton.setOnClickListener(v -> pickModelFile());
        modelImportButton.setEnabled(!modelJobRunning);
        actionButtons.add(modelImportButton);
        content.addView(modelImportButton);

        modelDownloadButton = new Button(this);
        modelDownloadButton.setText("Download local model via Wi-Fi (~1.2 GB)");
        modelDownloadButton.setOnClickListener(v -> downloadLocalModel());
        modelDownloadButton.setEnabled(!modelJobRunning);
        actionButtons.add(modelDownloadButton);
        content.addView(modelDownloadButton);

        TextView remoteLabel = new TextView(this);
        remoteLabel.setText("Online endpoint (advanced):");
        remoteLabel.setTextSize(14);
        remoteLabel.setPadding(0, 16, 0, 0);
        content.addView(remoteLabel);

        remoteUrlInput = new EditText(this);
        remoteUrlInput.setHint("Remote URL (e.g. https://text.pollinations.ai/openai)");
        remoteUrlInput.setSingleLine(true);
        remoteUrlInput.setTextSize(13);
        content.addView(remoteUrlInput);

        remoteModelInput = new EditText(this);
        remoteModelInput.setHint("Model (openai, auto, or model ID)");
        remoteModelInput.setSingleLine(true);
        remoteModelInput.setTextSize(13);
        content.addView(remoteModelInput);

        remoteKeyInput = new EditText(this);
        remoteKeyInput.setHint("API key (sk_... for Pollinations account; empty = keyless)");
        remoteKeyInput.setSingleLine(true);
        remoteKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        remoteKeyInput.setTextSize(13);
        content.addView(remoteKeyInput);

        Button saveRemoteButton = new Button(this);
        saveRemoteButton.setText("Save online settings");
        saveRemoteButton.setOnClickListener(v -> saveRemoteSettings());
        content.addView(saveRemoteButton);

        Button testAiButton = new Button(this);
        testAiButton.setText("Test AI connection now (online + local fallback)");
        testAiButton.setOnClickListener(v -> testAiConnection());
        actionButtons.add(testAiButton);
        content.addView(testAiButton);

        refreshRemoteInputs();
        refreshLocalModelView();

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

        Button githubPullButton = new Button(this);
        githubPullButton.setText("Pull shared rules from GitHub hub");
        githubPullButton.setOnClickListener(v -> pullKnowledgeNow());
        content.addView(githubPullButton);

        githubStatusView = new TextView(this);
        githubStatusView.setTextSize(14);
        githubStatusView.setPadding(0, 8, 0, 16);
        githubStatusView.setText(KnowledgeHubPusher.describeStatus(this));
        content.addView(githubStatusView);

        ethicalGateButton = new Button(this);
        updateEthicalGateButton();
        ethicalGateButton.setOnClickListener(v -> showEthicalGateDialog());
        content.addView(ethicalGateButton);

        Button resetButton = new Button(this);
        resetButton.setText("Reset");
        resetButton.setOnClickListener(v -> {
            cycleCounter++;
            setActionsEnabled(true);
            String msg = EngineStore.safeReset(MainActivity.this);
            engine = EngineStore.get(MainActivity.this);
            updateStatus();
            refreshAutonomousStatus();
            logView.setText(msg);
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
        maybeAutoPullSharedRules();
        if (getIntent() != null && getIntent().getBooleanExtra("aion_show_gate", false)) {
            getIntent().removeExtra("aion_show_gate");
            showEthicalGateDialog();
        }
    }

    private void updateEthicalGateButton() {
        if (ethicalGateButton == null) return;
        int n = 0;
        try {
            n = EthicalBoundaryGate.pendingDrafts(this).size();
        } catch (Throwable ignored) {
        }
        ethicalGateButton.setText("Ethical Gate (" + n + ")");
    }

    private void showEthicalGateDialog() {
        final List<EthicalBoundaryGate.Draft> drafts;
        try {
            drafts = EthicalBoundaryGate.pendingDrafts(this);
        } catch (Throwable t) {
            Toast.makeText(this, "Gate read failed: " + t, Toast.LENGTH_SHORT).show();
            return;
        }
        if (drafts.isEmpty()) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Ethical Gate")
                    .setMessage("No pending drafts.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        CharSequence[] items = new CharSequence[drafts.size()];
        for (int i = 0; i < drafts.size(); i++) {
            EthicalBoundaryGate.Draft d = drafts.get(i);
            String hash = d.diffHash == null ? "" : d.diffHash;
            if (hash.length() > 12) hash = hash.substring(0, 12) + "...";
            items[i] = "[" + d.actionClass + "] " + d.summary
                    + "\nTarget: " + d.targetId
                    + "\nDiff: " + hash;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Ethical Gate - pending drafts")
                .setItems(items, (dialog, which) -> showDraftActionDialog(drafts.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    private void showDraftActionDialog(final EthicalBoundaryGate.Draft draft) {
        String hash = draft.diffHash == null ? "" : draft.diffHash;
        if (hash.length() > 16) hash = hash.substring(0, 16) + "...";
        String msg = "Action: " + draft.actionClass
                + "\nTarget: " + draft.targetId
                + "\nDiff: " + hash
                + "\nReversible: " + draft.reversible
                + "\n\n" + draft.summary;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Draft " + draft.id)
                .setMessage(msg)
                .setPositiveButton("Freigeben", (dialog, which) -> runApprovedDraft(draft))
                .setNegativeButton("Verwerfen", (dialog, which) -> denyDraft(draft))
                .setNeutralButton("Back", (dialog, which) -> showEthicalGateDialog())
                .show();
    }

    private void denyDraft(final EthicalBoundaryGate.Draft draft) {
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = EthicalBoundaryGate.deny(MainActivity.this, draft.id);
            } catch (Throwable ignored) {
            }
            final boolean result = ok;
            runOnUiThread(() -> {
                Toast.makeText(MainActivity.this, result ? "Draft denied: " + draft.id : "Deny failed: " + draft.id, Toast.LENGTH_SHORT).show();
                updateEthicalGateButton();
                showEthicalGateDialog();
            });
        }, "aion-gate-deny").start();
    }

    private void runApprovedDraft(final EthicalBoundaryGate.Draft draft) {
        final String actionClass = draft.actionClass;
        final String targetId = draft.targetId;
        final String draftId = draft.id;
        Toast.makeText(this, "Approving draft...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            String err = null;
            try {
                ok = EthicalBoundaryGate.approveAndRun(MainActivity.this, draftId, new EthicalBoundaryGate.Executor() {
                    @Override
                    public void run(String payload) throws Exception {
                        if (EthicalBoundaryGate.ACTION_MUTATING.equals(actionClass)) {
                            boolean committed = EngineStore.commitApprovedState(MainActivity.this, payload);
                            if (!committed) {
                                throw new java.io.IOException("Approved state commit failed");
                            }
                        } else if (EthicalBoundaryGate.ACTION_DESTRUCTIVE.equals(actionClass)) {
                            String res = EngineStore.commitApprovedReset(MainActivity.this);
                            if (res == null || res.startsWith("Reset blocked")) {
                                throw new java.io.IOException("Approved reset failed: " + res);
                            }
                        } else if (EthicalBoundaryGate.ACTION_EXTERNAL_IO.equals(actionClass)) {
                            KnowledgeHubPusher.restoreApprovedPacket(MainActivity.this, targetId, payload);
                        } else {
                            throw new IllegalArgumentException("Unknown action class: " + actionClass);
                        }
                    }
                });
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.toString() : t.getMessage();
            }
            final boolean result = ok;
            final String ferr = err;
            runOnUiThread(() -> {
                if (result) {
                    Toast.makeText(MainActivity.this, "Approved: " + draftId, Toast.LENGTH_SHORT).show();
                    engine = EngineStore.get(MainActivity.this);
                    updateStatus();
                    refreshAutonomousStatus();
                    if (liveMonitorView != null) {
                        SharedPreferences p = getSharedPreferences(EvolutionService.PREFS, MODE_PRIVATE);
                        liveMonitorView.update(EngineStore.get(MainActivity.this), p.getString(EvolutionService.KEY_LAST_EVENT, ""));
                    }
                } else {
                    Toast.makeText(MainActivity.this, "Approve failed: " + draftId + (ferr == null ? "" : " (" + ferr + ")"), Toast.LENGTH_LONG).show();
                }
                updateEthicalGateButton();
                showEthicalGateDialog();
            });
        }, "aion-gate-approve").start();
    }

    /** A fresh/second device with only a few local packets pulls the shared hub once so its
     * learned rules catch up with the other device instead of restoring just the default rules. */
    private void maybeAutoPullSharedRules() {
        File[] local = KnowledgeExchange.outboxDir(this)
                .listFiles((d, name) -> name.endsWith(".json"));
        int localCount = local == null ? 0 : local.length;
        SharedPreferences prefs = getSharedPreferences("aion_hub_pull", MODE_PRIVATE);
        if (localCount > 10 || prefs.getBoolean("auto_pull_done", false)) {
            return;
        }
        prefs.edit().putBoolean("auto_pull_done", true).apply();
        new Thread(() -> {
            KnowledgeHubPuller.Result res = KnowledgeHubPuller.pull(MainActivity.this);
            runOnUiThread(() -> {
                engine = EngineStore.get(MainActivity.this);
                updateStatus();
                githubStatusView.setText(KnowledgeHubPusher.describeStatus(MainActivity.this));
                appendLog("Shared hub sync: " + res.describe());
            });
        }, "aion-github-auto-pull").start();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("aion_show_gate", false)) {
            intent.removeExtra("aion_show_gate");
            showEthicalGateDialog();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine = EngineStore.get(this);
        if (modelJobRunning) {
            if (modelImportButton != null) modelImportButton.setEnabled(false);
            if (modelDownloadButton != null) modelDownloadButton.setEnabled(false);
        }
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
        if (modelJobRunning) {
            appendLog("Model import/download is still running – please wait until it finishes.");
            return;
        }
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
                        KnowledgeExchange.exportCrystals(MainActivity.this,
                                currentEngine.getGeneration(), currentEngine.getCrystalRecords());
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

    private void refreshLocalModelView() {
        if (localModelView == null) {
            return;
        }
        if (!modelProgressText.isEmpty()) {
            localModelView.setText(modelProgressText);
            return;
        }
        String problem = ModelInstaller.checkInstalled(this);
        if (problem == null) {
            java.io.File f = LocalServer.modelFile(this);
            localModelView.setText("Local model: ready (" + LocalServer.MODEL_NAME
                    + ", " + (f.length() / (1024 * 1024)) + " MB)");
        } else {
            localModelView.setText("Local model: " + problem
                    + "\n→ Import Qwen3.5-2B-Q4_0.gguf from SD card or download below.");
        }
    }

    private void refreshRemoteInputs() {
        SharedPreferences prefs = getSharedPreferences(DualBoxProvider.PREFS, MODE_PRIVATE);
        if (remoteUrlInput != null) {
            String url = prefs.getString(DualBoxProvider.KEY_URL, DualBoxProvider.DEFAULT_URL);
            remoteUrlInput.setText(url == null || url.isEmpty() ? DualBoxProvider.DEFAULT_URL : url);
        }
        if (remoteModelInput != null) {
            String model = prefs.getString(DualBoxProvider.KEY_MODEL, DualBoxProvider.DEFAULT_MODEL);
            remoteModelInput.setText(model == null || model.isEmpty() ? DualBoxProvider.DEFAULT_MODEL : model);
        }
        if (remoteKeyInput != null) {
            String key = prefs.getString(DualBoxProvider.KEY_API_KEY, "");
            remoteKeyInput.setText(key == null ? "" : key);
        }
    }

    private void saveRemoteSettings() {
        String url = remoteUrlInput.getText().toString().trim();
        String model = remoteModelInput.getText().toString().trim();
        String key = remoteKeyInput.getText().toString().trim();
        // Manual settings override any still-running browser login polling.
        synchronized (LOGIN_LOCK) {
            loginGeneration++;
        }
        boolean migratedSk = false;
        if (!key.isEmpty() && key.startsWith("sk_")
                && (url.isEmpty() || DualBoxProvider.isClassicEndpoint(url))) {
            url = DualBoxProvider.GEN_URL;
            if (model.isEmpty() || DualBoxProvider.DEFAULT_MODEL.equalsIgnoreCase(model)) {
                model = DualBoxProvider.AUTO_MODEL;
            }
            migratedSk = true;
        }
        if (url.isEmpty()) {
            url = key.isEmpty() ? DualBoxProvider.DEFAULT_URL : DualBoxProvider.GEN_URL;
        }
        if (!DualBoxProvider.isAllowedEndpointUrl(url)) {
            appendLog("URL rejected: only https:// endpoints (or http://127.0.0.1 for local) are allowed. Nothing saved.");
            Toast.makeText(this, "Please use an https:// URL", Toast.LENGTH_LONG).show();
            return;
        }
        if (model.isEmpty()) {
            model = url.contains("gen.pollinations.ai") && !key.isEmpty()
                    ? DualBoxProvider.AUTO_MODEL : DualBoxProvider.DEFAULT_MODEL;
        }
        String authWarning = "";
        if (key.startsWith("pk_")) {
            authWarning = "pk_ keys cannot run chat requests on Pollinations. Please create a SECRET key (sk_...) at https://enter.pollinations.ai/keys and paste that.";
        }
        getSharedPreferences(DualBoxProvider.PREFS, MODE_PRIVATE).edit()
                .putString(DualBoxProvider.KEY_URL, url)
                .putString(DualBoxProvider.KEY_MODEL, model)
                .putString(DualBoxProvider.KEY_API_KEY, key)
                .putBoolean(DualBoxProvider.KEY_ENABLED, true)
                .putString(DualBoxProvider.KEY_AUTH_ERROR, authWarning)
                .apply();
        DualBoxProvider.clearCooldowns(this);
        refreshRemoteInputs();
        if (loginStatusView != null) {
            loginStatusView.setText(migratedSk
                    ? "Saved ✓ Secret sk_ key automatically connected to Gen API (gen.pollinations.ai, model auto)."
                    : (authWarning.isEmpty() ? "Online settings saved manually." : "⚠ " + authWarning));
        }
        aiBackendView.setText(DualBoxProvider.describeCurrent(this));
        appendLog("Online AI settings saved: model=" + model + ", endpoint=" + url
                + (key.isEmpty() ? " (keyless)" : " (with API key)")
                + (migratedSk ? " [auto-switched sk_ key from classic URL to Gen API]" : ""));
        Toast.makeText(this, migratedSk
                ? "Saved – sk_ key switched to gen.pollinations.ai (auto model)"
                : (authWarning.isEmpty() ? "Online settings saved" : "Saved, but pk_ key cannot run chat – need sk_ key"),
                Toast.LENGTH_LONG).show();
    }

    private void pickModelFile() {
        if (modelJobRunning) {
            Toast.makeText(this, "Model import/download already running", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT_GGUF);
        } catch (Exception e) {
            appendLog("Could not open file picker: " + e.getMessage());
            Toast.makeText(this, "File picker unavailable: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_IMPORT_GGUF) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                final Uri uri = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                startModelJob(true, uri);
            } else {
                appendLog("Model import cancelled.");
            }
        }
    }

    private void downloadLocalModel() {
        startModelJob(false, null);
    }

    private void startModelJob(final boolean isImport, final Uri uri) {
        synchronized (MODEL_JOB_LOCK) {
            if (modelJobRunning) {
                Toast.makeText(this, "Model import/download already running", Toast.LENGTH_SHORT).show();
                return;
            }
            if (EngineStore.get(this).isCycleRunning()) {
                Toast.makeText(this, "An evolution cycle is running. Please wait until it finishes.",
                        Toast.LENGTH_LONG).show();
                appendLog("Model import/download postponed: an evolution cycle is currently running.");
                return;
            }
            modelJobRunning = true;
        }
        modelProgressText = isImport ? "Importing model… 0 MB" : "Starting model download…";
        if (modelImportButton != null) modelImportButton.setEnabled(false);
        if (modelDownloadButton != null) modelDownloadButton.setEnabled(false);
        final long startMs = System.currentTimeMillis();
        new Thread(() -> {
            ModelInstaller.Progress progress = new ModelInstaller.Progress() {
                @Override
                public void onProgress(long doneBytes, long totalBytes) {
                    long doneMb = doneBytes / (1024 * 1024);
                    long totalMb = totalBytes / (1024 * 1024);
                    int pct = totalBytes > 0 ? (int) Math.min(100, (doneBytes * 100L) / totalBytes) : 0;
                    String label = isImport ? "Importing" : "Downloading";
                    modelProgressText = label + " local model… " + doneMb + " / " + totalMb
                            + " MB (" + pct + "%)";
                }

                @Override
                public boolean isCancelled() {
                    return false;
                }
            };
            String error = isImport
                    ? ModelInstaller.importFromUri(getApplicationContext(), uri, progress)
                    : ModelInstaller.download(getApplicationContext(), progress);
            long secs = Math.max(1L, (System.currentTimeMillis() - startMs) / 1000L);
            modelProgressText = "";
            modelJobRunning = false;
            final String msg = error == null
                    ? (isImport ? "Model imported" : "Model downloaded") + " in " + secs
                            + "s. Local Qwen is ready."
                    : (isImport ? "Import failed: " : "Download failed: ") + error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                boolean cycleBusy = EngineStore.get(MainActivity.this).isCycleRunning();
                if (modelImportButton != null) modelImportButton.setEnabled(!cycleBusy);
                if (modelDownloadButton != null) modelDownloadButton.setEnabled(!cycleBusy);
                refreshLocalModelView();
                appendLog(msg);
                Toast.makeText(MainActivity.this, error == null ? "Local model ready!" : "Model setup failed – see log",
                        Toast.LENGTH_LONG).show();
            });
        }, isImport ? "aion-model-import" : "aion-model-download").start();
    }

    private void startPollinationsLogin() {
        final int gen;
        synchronized (LOGIN_LOCK) {
            loginGeneration++;
            gen = loginGeneration;
        }
        if (aiConnectButton != null) {
            aiConnectButton.setEnabled(false);
        }
        if (loginStatusView != null) {
            loginStatusView.setText("Contacting Pollinations for a secure login code…");
        }
        final android.content.Context appCtx = getApplicationContext();
        new Thread(() -> {
            try {
                PollinationsLogin.DeviceCode dc = PollinationsLogin.requestDeviceCode();
                runOnUiThread(() -> {
                    if (gen != loginGeneration) {
                        return;
                    }
                    if (loginStatusView != null) {
                        loginStatusView.setText("Browser opened – please sign in (free, e.g. with GitHub) "
                                + "and confirm code:\n" + dc.userCode + "\nWaiting for confirmation…");
                    }
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                    "Pollinations code", dc.userCode));
                        }
                    } catch (Exception ignored) {
                    }
                    appendLog("Pollinations login: browser opened. Approve code " + dc.userCode
                            + " (code copied to clipboard). Key validity default 90 days (editable on consent page).");
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(dc.verificationUrlComplete)));
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(dc.verificationUrl)));
                        } catch (Exception e2) {
                            appendLog("Could not open browser automatically. Open "
                                    + dc.verificationUrl + " and enter code " + dc.userCode);
                        }
                    }
                });

                long intervalMs = Math.max(10L, (long) dc.intervalSec) * 1000L;
                long deadline = System.currentTimeMillis() + dc.expiresInSec * 1000L;
                long lastStatusUpdate = System.currentTimeMillis();
                while (gen == loginGeneration && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(intervalMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (gen != loginGeneration) {
                        return;
                    }
                    PollinationsLogin.PollResult result;
                    try {
                        result = PollinationsLogin.pollOnce(dc.deviceCode);
                    } catch (Exception pollError) {
                        boolean transientError;
                        if (pollError instanceof PollinationsLogin.HttpStatusException) {
                            int sc = ((PollinationsLogin.HttpStatusException) pollError).statusCode;
                            transientError = (sc == 408 || sc == 429 || sc >= 500);
                        } else {
                            String msg = pollError.getMessage() == null ? "" : pollError.getMessage();
                            // Socket timeouts/DNS blips are transient; explicit API refusals are not.
                            transientError = !msg.startsWith("Pollinations login failed:")
                                    && !msg.contains("access_denied") && !msg.contains("expired_token");
                        }
                        if (!transientError) {
                            throw pollError;
                        }
                        intervalMs = Math.min(intervalMs + 5000L, 30000L);
                        runOnUiThread(() -> {
                            if (gen == loginGeneration && loginStatusView != null) {
                                loginStatusView.setText("Network hiccup during login check – retrying…\nCode: "
                                        + dc.userCode);
                            }
                        });
                        continue;
                    }
                    if ("ok".equals(result.status) && result.accessToken != null
                            && !result.accessToken.trim().isEmpty()) {
                        synchronized (LOGIN_LOCK) {
                            if (gen != loginGeneration) {
                                return;
                            }
                            DualBoxProvider.applyConnectedKey(appCtx, result.accessToken);
                        }
                        runOnUiThread(() -> {
                            if (gen != loginGeneration) {
                                return;
                            }
                            if (loginStatusView != null) {
                                loginStatusView.setText("Connected to Pollinations ✓ Online account key saved.");
                            }
                            refreshRemoteInputs();
                            aiBackendView.setText(DualBoxProvider.describeCurrent(MainActivity.this));
                            appendLog("Pollinations account connected! Online AI now uses your own key (free models first, 20 req/min per account).");
                            if (aiConnectButton != null) {
                                aiConnectButton.setEnabled(true);
                            }
                            Toast.makeText(MainActivity.this, "Pollinations connected!", Toast.LENGTH_LONG).show();
                        });
                        return;
                    }
                    if ("slow_down".equals(result.status)) {
                        intervalMs = Math.min(intervalMs + 5000L, 30000L);
                    } else if (System.currentTimeMillis() - lastStatusUpdate > 30000L) {
                        lastStatusUpdate = System.currentTimeMillis();
                        runOnUiThread(() -> {
                            if (gen == loginGeneration && loginStatusView != null) {
                                loginStatusView.setText("Still waiting for browser confirmation of code "
                                        + dc.userCode + " … (tap Connect again for a fresh code)");
                            }
                        });
                    }
                }
                if (gen == loginGeneration) {
                    runOnUiThread(() -> {
                        if (loginStatusView != null) {
                            loginStatusView.setText("Login timed out (code expired). Tap Connect to start a new login.");
                        }
                        if (aiConnectButton != null) {
                            aiConnectButton.setEnabled(true);
                        }
                    });
                }
            } catch (Exception e) {
                final String err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                runOnUiThread(() -> {
                    if (gen != loginGeneration) {
                        return;
                    }
                    if (loginStatusView != null) {
                        loginStatusView.setText("Pollinations login error: " + err);
                    }
                    appendLog("Pollinations login failed: " + err);
                    if (aiConnectButton != null) {
                        aiConnectButton.setEnabled(true);
                    }
                });
            }
        }, "aion-polli-login").start();
    }

    private void testAiConnection() {
        setActionsEnabled(false);
        appendLog("Testing AI connection (online first, local Qwen fallback)…");
        new Thread(() -> {
            String resultText;
            try {
                DualBoxProvider provider = new DualBoxProvider(getApplicationContext());
                String reply = provider.complete(
                        "In one short sentence, say which model you are and give one idea for a helpful phone assistant.");
                String clean = reply == null ? "" : reply.replaceAll("\\s+", " ").trim();
                if (clean.length() > 350) {
                    clean = clean.substring(0, 350) + "…";
                }
                resultText = "AI test succeeded via " + provider.getLastSource()
                        + " (" + provider.getLastDetail() + "):\n" + clean;
            } catch (Exception e) {
                resultText = "AI test failed: " + (e.getMessage() == null ? e.toString() : e.getMessage());
            }
            final String message = resultText;
            runOnUiThread(() -> {
                appendLog(message);
                aiBackendView.setText(DualBoxProvider.describeCurrent(MainActivity.this));
                setActionsEnabled(true);
                Toast.makeText(MainActivity.this,
                        message.startsWith("AI test succeeded") ? "AI test OK" : "AI test failed",
                        Toast.LENGTH_SHORT).show();
            });
        }, "aion-ai-test").start();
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

    private void pullKnowledgeNow() {
        appendLog("Pulling shared knowledge packets from GitHub hub…");
        Toast.makeText(this, "Syncing shared rules from GitHub…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            KnowledgeHubPuller.Result result = KnowledgeHubPuller.pull(MainActivity.this);
            final String message = result.describe();
            runOnUiThread(() -> {
                engine = EngineStore.get(MainActivity.this);
                updateStatus();
                githubStatusView.setText(KnowledgeHubPusher.describeStatus(MainActivity.this));
                appendLog(message);
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            });
        }, "aion-github-pull-manual").start();
    }

    private void appendLog(String entry) {
        logView.setText(entry + "\n\n" + logView.getText());
    }
}
