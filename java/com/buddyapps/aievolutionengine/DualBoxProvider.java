package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;

/**
 * Dual-boxing inference: uses a free remote AI (OpenAI-compatible HTTP endpoint)
 * while online for speed/quality, and falls back to the bundled local Qwen engine
 * when the remote AI is unreachable, slow, rate-limited or returns an error.
 *
 * Default remote: Pollinations text API (keyless, OpenAI-compatible).
 * Override via SharedPreferences "aion_remote_ai":
 *   remote_url, remote_model, remote_api_key, remote_enabled (boolean).
 *
 * The provider also persists which backend/model answered last (keys
 * last_backend, last_model, last_endpoint, last_updated, last_error) so the UI
 * can show whether the online agent model or the local Qwen model is active.
 */
public class DualBoxProvider implements AionEngine.InferenceProvider {
    private static final String TAG = "AionEvolution";
    public static final String PREFS = "aion_remote_ai";
    public static final String KEY_URL = "remote_url";
    public static final String KEY_MODEL = "remote_model";
    public static final String KEY_API_KEY = "remote_api_key";
    public static final String KEY_ENABLED = "remote_enabled";

    public static final String KEY_LAST_BACKEND = "last_backend";
    public static final String KEY_LAST_MODEL = "last_model";
    public static final String KEY_LAST_ENDPOINT = "last_endpoint";
    public static final String KEY_LAST_UPDATED = "last_updated";
    public static final String KEY_LAST_ERROR = "last_error";

    public static final String DEFAULT_URL = "https://text.pollinations.ai/openai";
    public static final String DEFAULT_MODEL = "openai";
    public static final int CONNECT_TIMEOUT_MS = 4000;
    public static final int READ_TIMEOUT_MS = 20000;

    private final Context context;
    private volatile String lastSource = "none";
    private volatile String lastDetail = "";

    private static final class RemoteResult {
        final String content;
        final String model;
        RemoteResult(String content, String model) {
            this.content = content;
            this.model = model;
        }
    }

    public DualBoxProvider(Context context) {
        this.context = context.getApplicationContext();
    }

    public String getLastSource() {
        return lastSource;
    }

    public String getLastDetail() {
        return lastDetail;
    }

    @Override
    public String complete(String prompt) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean remoteEnabled = prefs.getBoolean(KEY_ENABLED, true);
        String remoteError = "disabled";
        if (remoteEnabled) {
            String url = prefs.getString(KEY_URL, DEFAULT_URL);
            if (url == null || url.trim().isEmpty()) {
                url = DEFAULT_URL;
            }
            String model = prefs.getString(KEY_MODEL, DEFAULT_MODEL);
            if (model == null || model.trim().isEmpty()) {
                model = DEFAULT_MODEL;
            }
            String apiKey = prefs.getString(KEY_API_KEY, "");
            try {
                RemoteResult reply = completeRemote(url.trim(), model.trim(),
                        apiKey == null ? "" : apiKey.trim(), prompt);
                if (reply != null && reply.content != null && !reply.content.trim().isEmpty()) {
                    String usedModel = (reply.model == null || reply.model.trim().isEmpty())
                            ? model.trim() : reply.model.trim();
                    lastSource = "remote";
                    lastDetail = usedModel;
                    recordResult(prefs, "remote", usedModel, hostOf(url.trim()), "");
                    Log.i(TAG, "DualBox: remote AI answered via " + usedModel);
                    return reply.content;
                }
                remoteError = "empty reply";
            } catch (Exception e) {
                remoteError = e.getMessage() == null ? e.toString() : e.getMessage();
                Log.w(TAG, "DualBox: remote AI unavailable (" + remoteError + "), falling back to local model");
            }
        }
        String localError = LocalServer.ensureRunning(context);
        if (localError != null) {
            lastSource = "none";
            lastDetail = "remote=" + remoteError + "; local=" + localError;
            recordResult(prefs, "none", "", "local", "remote=" + remoteError + "; local=" + localError);
            throw new IOException("No AI available (remote: " + remoteError + "; local: " + localError + ")");
        }
        String reply = new LlamaClient(LocalServer.BASE_URL).complete(prompt);
        lastSource = "local";
        lastDetail = LocalServer.MODEL_NAME;
        recordResult(prefs, "local", LocalServer.MODEL_NAME, "local llama.cpp", remoteError);
        Log.i(TAG, "DualBox: local fallback model answered (" + LocalServer.MODEL_NAME + ")");
        return reply;
    }

    private static void recordResult(SharedPreferences prefs, String backend, String model,
                                     String endpoint, String error) {
        prefs.edit()
                .putString(KEY_LAST_BACKEND, backend)
                .putString(KEY_LAST_MODEL, model == null ? "" : model)
                .putString(KEY_LAST_ENDPOINT, endpoint == null ? "" : endpoint)
                .putString(KEY_LAST_ERROR, error == null ? "" : error)
                .putLong(KEY_LAST_UPDATED, System.currentTimeMillis())
                .apply();
    }

    /**
     * Human-readable status for the UI: which AI backend/model answered last,
     * and whether it is the online agent model or the local Qwen fallback.
     */
    public static String describeCurrent(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean remoteEnabled = prefs.getBoolean(KEY_ENABLED, true);
        String backend = prefs.getString(KEY_LAST_BACKEND, "");
        String model = prefs.getString(KEY_LAST_MODEL, "");
        String endpoint = prefs.getString(KEY_LAST_ENDPOINT, "");
        String error = prefs.getString(KEY_LAST_ERROR, "");
        long updated = prefs.getLong(KEY_LAST_UPDATED, 0L);
        String configuredUrl = prefs.getString(KEY_URL, DEFAULT_URL);
        String configuredModel = prefs.getString(KEY_MODEL, DEFAULT_MODEL);
        if (configuredUrl == null || configuredUrl.trim().isEmpty()) configuredUrl = DEFAULT_URL;
        if (configuredModel == null || configuredModel.trim().isEmpty()) configuredModel = DEFAULT_MODEL;

        StringBuilder sb = new StringBuilder();
        if ("remote".equals(backend)) {
            sb.append("AI backend: Online AI model\n")
                    .append("Model: ").append(model.isEmpty() ? configuredModel : model).append('\n')
                    .append("Endpoint: ").append(endpoint.isEmpty() ? hostOf(configuredUrl.trim()) : endpoint);
        } else if ("local".equals(backend)) {
            sb.append("AI backend: Local Qwen model (fallback)\n")
                    .append("Model: ").append(model.isEmpty() ? LocalServer.MODEL_NAME : model).append('\n')
                    .append("Endpoint: local llama.cpp on 127.0.0.1");
        } else if ("none".equals(backend)) {
            sb.append("AI backend: unavailable (no model answered)");
        } else {
            sb.append("AI backend: waiting for first cycle\n")
                    .append("Configured online model: ").append(configuredModel)
                    .append(" (").append(hostOf(configuredUrl.trim())).append(")\n")
                    .append("Fallback: local Qwen (").append(LocalServer.MODEL_NAME).append(")");
        }
        if (!remoteEnabled) {
            sb.append("\nOnline AI disabled – using local Qwen only");
        }
        if (updated > 0) {
            sb.append("\nLast used: ")
                    .append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(new Date(updated)));
        }
        if (!error.isEmpty() && "local".equals(backend)) {
            sb.append("\nRemote fallback reason: ").append(trim(error, 120));
        } else if (!error.isEmpty() && "none".equals(backend)) {
            sb.append("\nReason: ").append(trim(error, 160));
        }
        return sb.toString();
    }

    /** Short one-line status, e.g. for notifications or logs. */
    public static String shortStatus(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String backend = prefs.getString(KEY_LAST_BACKEND, "");
        String model = prefs.getString(KEY_LAST_MODEL, "");
        if ("remote".equals(backend)) {
            return "Online AI (" + (model.isEmpty() ? "remote" : model) + ")";
        } else if ("local".equals(backend)) {
            return "Local Qwen (" + (model.isEmpty() ? LocalServer.MODEL_NAME : model) + ")";
        } else if ("none".equals(backend)) {
            return "no AI available";
        }
        return "not used yet";
    }

    private static String hostOf(String url) {
        try {
            String host = new URL(url).getHost();
            return host == null ? url : host;
        } catch (Exception e) {
            return url;
        }
    }

    private static String trim(String value, int max) {
        if (value == null) return "";
        String s = value.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static RemoteResult completeRemote(String endpoint, String model, String apiKey, String prompt) throws Exception {
        JSONArray messages = new JSONArray();
        JSONObject message = new JSONObject();
        message.put("role", "user");
        message.put("content", prompt);
        messages.put(message);

        JSONObject request = new JSONObject();
        request.put("model", model);
        request.put("messages", messages);
        request.put("max_tokens", 64);
        request.put("temperature", 0.7);

        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Accept", "application/json");
        if (apiKey != null && !apiKey.isEmpty()) {
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        }
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setDoOutput(true);

        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request.toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = readAll(stream);
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + ": " + (body.length() > 120 ? body.substring(0, 120) : body));
            }
            JSONObject json = new JSONObject(body);
            String content = "";
            JSONArray choices = json.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject first = choices.optJSONObject(0);
                if (first != null) {
                    JSONObject reply = first.optJSONObject("message");
                    if (reply != null) {
                        content = reply.optString("content", "");
                    }
                    if (content.isEmpty()) {
                        content = first.optString("text", "");
                    }
                }
            }
            if (content.isEmpty()) {
                content = json.optString("content", "");
            }
            content = content.replaceAll("(?s) thinking.*?</think>", "").trim();
            String resolvedModel = json.optString("model", "");
            return new RemoteResult(content, resolvedModel);
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream stream) throws IOException {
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
}
