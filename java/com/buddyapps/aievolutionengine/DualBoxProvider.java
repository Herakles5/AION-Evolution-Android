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

/**
 * Dual-boxing inference: uses a free remote AI (OpenAI-compatible HTTP endpoint)
 * while online for speed/quality, and falls back to the bundled local Qwen engine
 * when the remote AI is unreachable, slow, rate-limited or returns an error.
 *
 * Default remote: Pollinations text API (keyless, OpenAI-compatible).
 * Override via SharedPreferences "aion_remote_ai":
 *   remote_url, remote_model, remote_api_key, remote_enabled (boolean).
 */
public class DualBoxProvider implements AionEngine.InferenceProvider {
    private static final String TAG = "AionEvolution";
    public static final String PREFS = "aion_remote_ai";
    public static final String KEY_URL = "remote_url";
    public static final String KEY_MODEL = "remote_model";
    public static final String KEY_API_KEY = "remote_api_key";
    public static final String KEY_ENABLED = "remote_enabled";

    public static final String DEFAULT_URL = "https://text.pollinations.ai/openai";
    public static final String DEFAULT_MODEL = "openai";
    public static final int CONNECT_TIMEOUT_MS = 4000;
    public static final int READ_TIMEOUT_MS = 20000;

    private final Context context;
    private volatile String lastSource = "none";
    private volatile String lastDetail = "";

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
                String reply = completeRemote(url.trim(), model.trim(), apiKey == null ? "" : apiKey.trim(), prompt);
                if (reply != null && !reply.trim().isEmpty()) {
                    lastSource = "remote";
                    lastDetail = model.trim();
                    Log.i(TAG, "DualBox: remote AI answered via " + model.trim());
                    return reply;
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
            throw new IOException("No AI available (remote: " + remoteError + "; local: " + localError + ")");
        }
        String reply = new LlamaClient(LocalServer.BASE_URL).complete(prompt);
        lastSource = "local";
        lastDetail = LocalServer.MODEL_NAME;
        Log.i(TAG, "DualBox: local fallback model answered");
        return reply;
    }

    private static String completeRemote(String endpoint, String model, String apiKey, String prompt) throws Exception {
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
            return content;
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
