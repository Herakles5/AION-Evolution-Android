package com.buddyapps.aievolutionengine;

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

public class LlamaClient implements AionEngine.InferenceProvider {
    private final String baseUrl;

    public LlamaClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    @Override
    public String complete(String prompt) throws Exception {
        JSONArray messages = new JSONArray();
        JSONObject message = new JSONObject();
        message.put("role", "user");
        message.put("content", prompt);
        messages.put(message);

        JSONObject request = new JSONObject();
        request.put("messages", messages);
        request.put("max_tokens", 48);
        request.put("temperature", 0.7);
        JSONObject templateOptions = new JSONObject();
        templateOptions.put("enable_thinking", false);
        request.put("chat_template_kwargs", templateOptions);

        HttpURLConnection connection = (HttpURLConnection) new URL(baseUrl + "/v1/chat/completions").openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(150000);
        connection.setDoOutput(true);

        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request.toString().getBytes(StandardCharsets.UTF_8));
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = readAll(stream);
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + ": " + response);
            }

            JSONObject json = new JSONObject(response);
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
