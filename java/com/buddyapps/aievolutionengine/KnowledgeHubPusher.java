package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Automatic GitHub upload of the Android knowledge packets for the desktop fusion.
 * Uploads every packet in knowledge_hub/android_outbox/ that is not yet on the
 * configured branch of the desktop knowledge-hub repo via the GitHub Contents API.
 * Uses a token the user configures (stored in private SharedPreferences "aion_github"
 * only; never logged). Existing files on GitHub are skipped, so the push is idempotent
 * and safe against concurrent desktop commits (no force push, no rebase needed).
 */
public final class KnowledgeHubPusher {
    private static final String TAG = "AionEvolution";
    public static final String PREFS = "aion_github";
    public static final String KEY_TOKEN = "token";
    public static final String KEY_REPO = "repo";
    public static final String KEY_BRANCH = "branch";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_LAST_STATUS = "last_status";
    public static final String KEY_LAST_PUSH = "last_push";

    public static final String DEFAULT_REPO = "Herakles5/AI-Desktop-evolution-engine";
    public static final String DEFAULT_BRANCH = "aion-live-2026-12-25";
    private static final String API = "https://api.github.com";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 20000;

    private static final String PUSHED_STATE_FILE = "knowledge_pushed.json";

    private KnowledgeHubPusher() {
    }

    public static boolean isConfigured(Context context) {
        SharedPreferences prefs = prefs(context);
        String token = prefs.getString(KEY_TOKEN, "");
        return prefs.getBoolean(KEY_ENABLED, true) && token != null && !token.trim().isEmpty();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static final class HttpResult {
        final int status;
        final String body;
        HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    /**
     * Uploads pending packets. Returns the number of newly uploaded packets.
     * Never throws; records the result in SharedPreferences "aion_github".
     */
    public static synchronized int pushPending(Context context) {
        SharedPreferences prefs = prefs(context);
        String token = prefs.getString(KEY_TOKEN, "");
        token = token == null ? "" : token.trim();
        boolean enabled = prefs.getBoolean(KEY_ENABLED, true);
        if (!enabled || token.isEmpty()) {
            return 0;
        }
        String repo = prefs.getString(KEY_REPO, DEFAULT_REPO);
        if (repo == null || repo.trim().isEmpty()) repo = DEFAULT_REPO;
        repo = repo.trim();
        String branch = prefs.getString(KEY_BRANCH, DEFAULT_BRANCH);
        if (branch == null || branch.trim().isEmpty()) branch = DEFAULT_BRANCH;
        branch = branch.trim();

        File dir = KnowledgeExchange.outboxDir(context);
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json") && !"index.json".equals(name));
        if (files == null) {
            files = new File[0];
        }
        Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        File stateFile = new File(context.getFilesDir(), PUSHED_STATE_FILE);
        Set<String> pushed = loadPushed(stateFile);

        int uploaded = 0;
        String error = null;
        try {
            for (File f : files) {
                String name = f.getName();
                if (pushed.contains(name)) {
                    continue;
                }
                String path = KnowledgeExchange.HUB_SUBDIR + "/" + name;
                String apiPath = API + "/repos/" + repo + "/contents/" + path;
                String encodedBranch = URLEncoder.encode(branch, "UTF-8");

                // Existing packet on GitHub -> mark as pushed, never overwrite.
                HttpResult check = request("GET", apiPath + "?ref=" + encodedBranch, token, null);
                if (check.status == 200) {
                    pushed.add(name);
                    savePushed(stateFile, pushed);
                    continue;
                }
                if (check.status != 404) {
                    error = describeHttp("check " + name, check);
                    break;
                }

                byte[] data = readAllBytes(f);
                try {
                    String payload = new String(data, StandardCharsets.UTF_8);
                    EthicalBoundaryGate.Decision decision = EthicalBoundaryGate.check(
                            context,
                            EthicalBoundaryGate.ACTION_EXTERNAL_IO,
                            "hub-push:" + name,
                            EthicalBoundaryGate.sha256(payload),
                            true,
                            true,
                            false,
                            "Push knowledge packet " + name,
                            payload);
                    if (decision == null || !decision.allowed) {
                        Log.i(TAG, "Ethical gate blocked hub push for " + name
                                + " (draft " + (decision == null ? "?" : decision.draftId) + ")");
                        continue;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Ethical gate check failed for hub push " + name + ": " + t);
                    continue;
                }
                JSONObject body = new JSONObject();
                body.put("message", "Android knowledge hub: " + name + " from Android evolution engine");
                body.put("content", Base64.encodeToString(data, Base64.NO_WRAP));
                body.put("branch", branch);
                HttpResult put = request("PUT", apiPath, token, body.toString());
                if (put.status == 201 || put.status == 200) {
                    pushed.add(name);
                    uploaded++;
                    savePushed(stateFile, pushed);
                } else {
                    error = describeHttp("upload " + name, put);
                    break;
                }
            }
        } catch (Exception e) {
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        }

        long now = System.currentTimeMillis();
        SharedPreferences.Editor editor = prefs.edit();
        if (error != null) {
            String msg = "GitHub push failed: " + trim(error, 200);
            editor.putString(KEY_LAST_STATUS, msg);
            Log.w(TAG, msg);
        } else {
            String msg = uploaded > 0
                    ? "Pushed " + uploaded + " new packet(s) to " + repo + "@" + branch
                    : "Up to date – no new packets to push (" + repo + "@" + branch + ")";
            editor.putString(KEY_LAST_STATUS, msg)
                    .putLong(KEY_LAST_PUSH, now);
            Log.i(TAG, msg);
        }
        editor.apply();
        return uploaded;
    }

    /**
     * Executes an already-approved hub push directly (gate token already consumed by approveAndRun).
     * Uploads the payload as the outbox packet identified by targetId ("hub-push:<name>") without
     * a second gate check, then marks it as pushed. Throws on failure.
     */
    public static synchronized void restoreApprovedPacket(Context context, String targetId, String payload) throws Exception {
        String name = targetId == null ? "" : targetId;
        String prefix = "hub-push:";
        if (name.startsWith(prefix)) {
            name = name.substring(prefix.length());
        }
        if (name.trim().isEmpty()) {
            throw new IllegalArgumentException("Missing packet name for approved push");
        }
        SharedPreferences prefs = prefs(context);
        String token = prefs.getString(KEY_TOKEN, "");
        token = token == null ? "" : token.trim();
        if (token.isEmpty()) {
            throw new IOException("GitHub token not configured");
        }
        String repo = prefs.getString(KEY_REPO, DEFAULT_REPO);
        if (repo == null || repo.trim().isEmpty()) repo = DEFAULT_REPO;
        repo = repo.trim();
        String branch = prefs.getString(KEY_BRANCH, DEFAULT_BRANCH);
        if (branch == null || branch.trim().isEmpty()) branch = DEFAULT_BRANCH;
        branch = branch.trim();

        byte[] data = (payload == null ? "" : payload).getBytes(StandardCharsets.UTF_8);
        String path = KnowledgeExchange.HUB_SUBDIR + "/" + name;
        String apiPath = API + "/repos/" + repo + "/contents/" + path;
        String encodedBranch = URLEncoder.encode(branch, "UTF-8");

        File stateFile = new File(context.getFilesDir(), PUSHED_STATE_FILE);
        Set<String> pushed = loadPushed(stateFile);
        if (pushed.contains(name)) {
            return;
        }

        HttpResult check = request("GET", apiPath + "?ref=" + encodedBranch, token, null);
        if (check.status == 200) {
            pushed.add(name);
            savePushed(stateFile, pushed);
            return;
        }
        if (check.status != 404) {
            throw new IOException(describeHttp("check " + name, check));
        }

        JSONObject body = new JSONObject();
        body.put("message", "Android knowledge hub: " + name + " from Android evolution engine");
        body.put("content", Base64.encodeToString(data, Base64.NO_WRAP));
        body.put("branch", branch);
        HttpResult put = request("PUT", apiPath, token, body.toString());
        if (put.status == 201 || put.status == 200) {
            pushed.add(name);
            savePushed(stateFile, pushed);
            long now = System.currentTimeMillis();
            prefs.edit().putString(KEY_LAST_STATUS,
                    "Pushed approved packet " + name + " to " + repo + "@" + branch)
                    .putLong(KEY_LAST_PUSH, now).apply();
            return;
        }
        throw new IOException(describeHttp("upload " + name, put));
    }

    private static String describeHttp(String action, HttpResult res) {
        String body = res.body == null ? "" : res.body;
        String message = "";
        try {
            JSONObject json = new JSONObject(body);
            message = json.optString("message", "");
        } catch (Exception ignored) {
        }
        if (message.isEmpty()) {
            message = body;
        }
        if (res.status == 401) {
            message = "token rejected (401) " + message;
        } else if (res.status == 403) {
            message = "not allowed (403) " + message;
        } else if (res.status == 404) {
            message = "repo/branch/file not found (404) " + message;
        }
        return action + ": HTTP " + res.status + " " + trim(message, 160);
    }

    public static String describeStatus(Context context) {
        SharedPreferences prefs = prefs(context);
        String token = prefs.getString(KEY_TOKEN, "");
        boolean hasToken = token != null && !token.trim().isEmpty();
        boolean enabled = prefs.getBoolean(KEY_ENABLED, true);
        String repo = prefs.getString(KEY_REPO, DEFAULT_REPO);
        String branch = prefs.getString(KEY_BRANCH, DEFAULT_BRANCH);
        String status = prefs.getString(KEY_LAST_STATUS, "");
        long lastPush = prefs.getLong(KEY_LAST_PUSH, 0L);
        StringBuilder sb = new StringBuilder();
        if (!hasToken) {
            sb.append("GitHub auto-push: not configured\n")
                    .append("Add a GitHub token (Contents: read/write) to push new packets automatically to the desktop fusion.");
            return sb.toString();
        }
        int outboxCount = 0;
        File[] outboxFiles = KnowledgeExchange.outboxDir(context)
                .listFiles((d, name) -> name.endsWith(".json") && !"index.json".equals(name));
        if (outboxFiles != null) {
            outboxCount = outboxFiles.length;
        }
        int syncedCount = loadPushed(new File(context.getFilesDir(), PUSHED_STATE_FILE)).size();
        sb.append("GitHub auto-push: ").append(enabled ? "ON" : "OFF").append('\n')
                .append("Repo: ").append(repo).append(" @ ").append(branch).append('\n')
                .append("Token: saved & active (hidden for security)\n")
                .append("Packets: ").append(outboxCount).append(" exported, ")
                .append(syncedCount).append(" uploaded/synced");
        if (lastPush > 0) {
            sb.append('\n').append("Last successful push: ")
                    .append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(new Date(lastPush)));
        }
        if (status != null && !status.isEmpty()) {
            sb.append('\n').append("Status: ").append(status);
        }
        return sb.toString();
    }

    public static String lastStatus(Context context) {
        return prefs(context).getString(KEY_LAST_STATUS, "");
    }

    private static HttpResult request(String method, String urlString, String token, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlString).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            connection.setRequestProperty("User-Agent", "AionEvolution-Android");
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            return new HttpResult(status, readText(stream));
        } finally {
            connection.disconnect();
        }
    }

    private static String readText(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line).append('\n');
            }
        }
        return result.toString().trim();
    }

    private static byte[] readAllBytes(File file) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) >= 0) {
                bos.write(buf, 0, r);
            }
        }
        return bos.toByteArray();
    }

    private static Set<String> loadPushed(File stateFile) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        try {
            if (stateFile != null && stateFile.isFile()) {
                JSONArray arr = new JSONArray(new String(readAllBytes(stateFile), StandardCharsets.UTF_8));
                for (int i = 0; i < arr.length(); i++) {
                    String n = arr.optString(i, "");
                    if (!n.isEmpty()) result.add(n);
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static void savePushed(File stateFile, Set<String> pushed) {
        if (stateFile == null) {
            return;
        }
        try {
            List<String> list = new ArrayList<>(pushed);
            if (list.size() > 5000) {
                list = list.subList(list.size() - 5000, list.size());
            }
            JSONArray arr = new JSONArray();
            for (String n : list) arr.put(n);
            File parent = stateFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(stateFile), StandardCharsets.UTF_8)) {
                writer.write(arr.toString());
            }
        } catch (Exception ignored) {
        }
    }

    private static String trim(String value, int max) {
        if (value == null) return "";
        String s = value.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
