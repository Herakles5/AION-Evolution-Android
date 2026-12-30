package com.buddyapps.aievolutionengine;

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
 * RFC 8628 device authorization flow against Pollinations (enter.pollinations.ai).
 * The user approves in their own browser; the app receives a scoped sk_ secret key
 * that can only run generation (no account admin scope requested). Nothing secret
 * is logged or written to disk outside the app's private SharedPreferences.
 */
public class PollinationsLogin {
    public static final String DEVICE_CODE_URL = "https://enter.pollinations.ai/api/device/code";
    public static final String DEVICE_TOKEN_URL = "https://enter.pollinations.ai/api/device/token";
    public static final String GEN_CHAT_URL = "https://gen.pollinations.ai/v1/chat/completions";

    public static final class DeviceCode {
        public final String deviceCode;
        public final String userCode;
        public final String verificationUrl;
        public final String verificationUrlComplete;
        public final int intervalSec;
        public final int expiresInSec;

        DeviceCode(JSONObject json) {
            deviceCode = json.optString("device_code", "");
            userCode = json.optString("user_code", "");
            verificationUrl = json.optString("verification_uri", "https://enter.pollinations.ai/device");
            verificationUrlComplete = json.optString("verification_uri_complete", verificationUrl);
            intervalSec = Math.max(5, json.optInt("interval", 10));
            expiresInSec = Math.max(60, json.optInt("expires_in", 1800));
        }
    }

    public static final class PollResult {
        /** Non-null only when authorization succeeded. */
        public final String accessToken;
        /** One of: ok, pending, slow_down. */
        public final String status;

        PollResult(String accessToken, String status) {
            this.accessToken = accessToken;
            this.status = status;
        }
    }

    public static DeviceCode requestDeviceCode() throws Exception {
        JSONObject body = new JSONObject();
        // expiry is in days (user can adjust it on the consent page). No model or
        // account-scope restriction is forced; default key permissions apply.
        body.put("expiry", 90);
        JSONObject response = postJson(DEVICE_CODE_URL, body);
        String code = response.optString("device_code", "");
        if (code.isEmpty()) {
            throw new IOException("Device login: no device_code in response: "
                    + response.optString("error_description", response.optString("message", "unknown")));
        }
        return new DeviceCode(response);
    }

    public static PollResult pollOnce(String deviceCode) throws Exception {
        JSONObject body = new JSONObject();
        body.put("device_code", deviceCode);
        try {
            JSONObject response = postJson(DEVICE_TOKEN_URL, body);
            String token = response.optString("access_token", "");
            if (!token.isEmpty()) {
                return new PollResult(token, "ok");
            }
            String error = response.optString("error", "");
            if ("authorization_pending".equals(error)) {
                return new PollResult(null, "pending");
            }
            if ("slow_down".equals(error)) {
                return new PollResult(null, "slow_down");
            }
            throw new IOException("Pollinations login failed: "
                    + response.optString("error_description",
                            error.isEmpty() ? "unknown error" : error));
        } catch (HttpStatusException e) {
            String error = e.errorCode;
            if ("authorization_pending".equals(error)) {
                return new PollResult(null, "pending");
            }
            if ("slow_down".equals(error) || e.statusCode == 429 || e.statusCode >= 500) {
                return new PollResult(null, "slow_down");
            }
            if ("access_denied".equals(error)) {
                throw new IOException("Login denied in browser (access_denied). Tap Connect to try again.");
            }
            if ("expired_token".equals(error)) {
                throw new IOException("Login code expired. Tap Connect for a new code.");
            }
            throw e;
        }
    }

    public static final class HttpStatusException extends IOException {
        public final int statusCode;
        public final String errorCode;

        HttpStatusException(int statusCode, String errorCode, String message) {
            super("HTTP " + statusCode + ": " + message);
            this.statusCode = statusCode;
            this.errorCode = errorCode;
        }
    }

    private static JSONObject postJson(String endpoint, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Accept", "application/json");
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setDoOutput(true);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String text = readAll(stream);
            JSONObject json;
            try {
                json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (Exception parseError) {
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP " + status);
                }
                throw new IOException("Unexpected server response (not JSON)");
            }
            if (status < 200 || status >= 300) {
                String code = json.optString("error", "");
                String msg = json.optString("error_description", "");
                if (msg.isEmpty()) {
                    Object m = json.opt("message");
                    msg = m == null ? "" : String.valueOf(m);
                }
                if (msg.isEmpty()) {
                    Object nested = json.opt("error");
                    if (nested instanceof JSONObject) {
                        JSONObject errObj = (JSONObject) nested;
                        code = errObj.optString("code", code);
                        msg = errObj.optString("message", msg);
                    }
                }
                if (msg.isEmpty()) {
                    msg = text.length() > 120 ? text.substring(0, 120) : text;
                }
                throw new HttpStatusException(status, code, msg);
            }
            return json;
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
