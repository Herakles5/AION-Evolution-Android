package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Dual-boxing inference: uses an online OpenAI-compatible endpoint first and falls
 * back to the local Qwen llama.cpp server on 127.0.0.1 when online fails or is
 * rate-limited.
 *
 * Two online modes:
 *  1. Account mode (recommended): sk_ key (via Pollinations device login or pasted
 *     key) against https://gen.pollinations.ai/v1/chat/completions. Model "auto"
 *     tries free text models first, then cheap Quest-credit models, honouring
 *     Retry-After per model so one throttled model never blocks the others.
 *  2. Keyless anonymous mode (classic text.pollinations.ai): strictly limited per
 *     network/IP (1 reply per 45 s plus global capacity limits). We persist and
 *     respect Retry-After, never stampede the server, and fall back fast when the
 *     cooldown is active.
 *
 * SharedPreferences "aion_remote_ai" keys: remote_url, remote_model, remote_api_key,
 * remote_enabled. Status keys: last_backend, last_model, last_endpoint,
 * last_updated, last_error.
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

    private static final String KEY_ANON_NEXT_ALLOWED = "anon_next_allowed_at";
    public static final String KEY_AUTH_ERROR = "auth_error";

    public static final String CLASSIC_URL = "https://text.pollinations.ai/openai";
    public static final String GEN_URL = PollinationsLogin.GEN_CHAT_URL;
    public static final String DEFAULT_URL = CLASSIC_URL;
    public static final String DEFAULT_MODEL = "openai";
    public static final String AUTO_MODEL = "auto";

    public static final int CONNECT_TIMEOUT_MS = 6000;
    public static final int READ_TIMEOUT_MS = 45000;
    private static final long MIN_ANON_SPACING_MS = 46000L;
    private static final long MAX_COOLDOWN_WAIT_WITHOUT_LOCAL_MS = 60000L;
    private static final int MAX_ATTEMPTS_PER_CALL = 4;

    /** Free text models (category text, zero price, Quest balance accepted). */
    private static final String[] AUTO_FREE_MODELS = {
            "community/ZapGaming/llama3.1-8b-xturbo",
            "community/YoannDev90/vercel-nemotron-3.5-lightning:free",
            "community/scriptsnsenses-sys/gpt-6-luna:free"
    };
    /** Low-cost non-reasoning paid_only=false model (accepts free Quest balance). */
    private static final String[] AUTO_BACKUP_MODELS = {
            "tencent/hy4.1-flash"
    };

    private static final Object ANON_LOCK = new Object();
    private static final Object STATE_LOCK = new Object();
    private static final Map<String, Long> modelCooldownUntil = new HashMap<>();
    private static long anonNextAllowedAtStatic = 0L;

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

    private static final class RemoteError extends Exception {
        final int status;
        final String code;
        final int retryAfterSec;
        RemoteError(int status, String code, String message, int retryAfterSec) {
            super(message);
            this.status = status;
            this.code = code == null ? "" : code;
            this.retryAfterSec = retryAfterSec;
        }
    }

    public DualBoxProvider(Context context) {
        this.context = context.getApplicationContext();
    }

    private static boolean isAirplaneModeOn(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean hasNetworkConnection(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo active = cm.getActiveNetworkInfo();
            return active != null && active.isConnected();
        } catch (Throwable t) {
            // If we cannot determine connectivity, do not block cloud preference.
            return true;
        }
    }

    /**
     * Local Qwen is only used in emergencies: airplane mode or no usable network.
     * Otherwise AION should stay on cloud AI.
     */
    private static boolean allowLocalFallback(Context context) {
        return isAirplaneModeOn(context) || !hasNetworkConnection(context);
    }

    public String getLastSource() {
        return lastSource;
    }

    public String getLastDetail() {
        return lastDetail;
    }

    public static boolean hasAccountKey(Context context) {
        String key = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_API_KEY, "");
        return key != null && !key.trim().isEmpty();
    }

    /** Saves the user-authorized Pollinations key and switches to the Gen API auto chain. */
    public static void applyConnectedKey(Context context, String accessToken) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_API_KEY, accessToken == null ? "" : accessToken.trim())
                .putString(KEY_URL, GEN_URL)
                .putString(KEY_MODEL, AUTO_MODEL)
                .putBoolean(KEY_ENABLED, true)
                .putLong(KEY_ANON_NEXT_ALLOWED, 0L)
                .putString(KEY_AUTH_ERROR, "")
                .apply();
        synchronized (STATE_LOCK) {
            modelCooldownUntil.clear();
            anonNextAllowedAtStatic = 0L;
        }
    }

    /** Clears in-memory model cooldowns and classic backoff so new settings apply at once. */
    public static void clearCooldowns(Context context) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_ANON_NEXT_ALLOWED, 0L).apply();
        synchronized (STATE_LOCK) {
            modelCooldownUntil.clear();
            anonNextAllowedAtStatic = 0L;
        }
    }

    /** Removes the saved online key and returns to keyless classic mode. */
    public static void clearSavedKey(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_API_KEY, "")
                .putString(KEY_URL, CLASSIC_URL)
                .putString(KEY_MODEL, DEFAULT_MODEL)
                .putLong(KEY_ANON_NEXT_ALLOWED, 0L)
                .putString(KEY_AUTH_ERROR, "")
                .apply();
        synchronized (STATE_LOCK) {
            modelCooldownUntil.clear();
            anonNextAllowedAtStatic = 0L;
        }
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
            url = url.trim();
            String model = prefs.getString(KEY_MODEL, DEFAULT_MODEL);
            if (model == null || model.trim().isEmpty()) {
                model = DEFAULT_MODEL;
            }
            model = model.trim();
            String apiKey = prefs.getString(KEY_API_KEY, "");
            if (apiKey == null) {
                apiKey = "";
            } else {
                apiKey = apiKey.trim();
            }

            // text.pollinations.ai ignores sk_ secret keys and still applies the anonymous
            // 1-reply/45s IP limit. Secret keys belong on gen.pollinations.ai with model auto.
            if (apiKey.startsWith("sk_") && isClassicEndpoint(url)) {
                url = GEN_URL;
                if (model.isEmpty() || DEFAULT_MODEL.equalsIgnoreCase(model)) {
                    model = AUTO_MODEL;
                }
                prefs.edit()
                        .putString(KEY_URL, url)
                        .putString(KEY_MODEL, model)
                        .putLong(KEY_ANON_NEXT_ALLOWED, 0L)
                        .apply();
                synchronized (STATE_LOCK) {
                    modelCooldownUntil.clear();
                    anonNextAllowedAtStatic = 0L;
                }
                Log.i(TAG, "DualBox: auto-migrated sk_ key from classic to gen.pollinations.ai (model=" + model + ")");
            }
            boolean classic = isClassicEndpoint(url);
            boolean genEndpoint = isGenEndpoint(url);
            List<String> candidates = buildCandidates(url, model, apiKey, genEndpoint);

            if (!isAllowedEndpointUrl(url)) {
                remoteError = "Rejected insecure/invalid URL (use https://): " + trim(url, 60);
            } else if (genEndpoint && apiKey.startsWith("pk_")) {
                remoteError = "pk_ publishable key rejected by Pollinations (need secret key sk_...)";
                prefs.edit().putString(KEY_AUTH_ERROR,
                        "Pollinations rejects pk_ keys for chat. Paste a secret key (sk_...) from https://enter.pollinations.ai/keys.")
                        .apply();
            } else if (classic && apiKey.isEmpty()) {
                try {
                    RemoteResult reply = tryClassicWithBackoff(prefs, url, model, prompt);
                    String clean = cleanContent(reply.content);
                    if (!clean.isEmpty()) {
                        String usedModel = (reply.model == null || reply.model.trim().isEmpty())
                                ? model : reply.model.trim();
                        lastSource = "remote";
                        lastDetail = usedModel;
                        Log.i(TAG, "DualBox: keyless remote answered via " + usedModel);
                        return clean;
                    }
                    remoteError = "empty reply from classic endpoint";
                } catch (Exception e) {
                    remoteError = e.getMessage() != null ? e.getMessage() : safeMessage(e);
                }
            } else {
                int attempts = 0;
                for (int i = 0; i < candidates.size() && attempts < MAX_ATTEMPTS_PER_CALL; i++) {
                    String candidate = candidates.get(i);
                    int cdLeftSec = getModelCooldownSec(candidate);
                    if (cdLeftSec > 0) {
                        if (nextCandidateWithoutCooldown(candidates, i) < 0) {
                            remoteError = "cooldown on " + candidate + " (" + cdLeftSec + "s)";
                        }
                        continue;
                    }
                    attempts++;
                    try {
                        RemoteResult reply = completeRemote(url, candidate, apiKey, prompt);
                        String clean = cleanContent(reply.content);
                        if (clean.isEmpty()) {
                            remoteError = "empty reply from " + candidate;
                            setModelCooldown(candidate, 15L);
                            continue;
                        }
                        String usedModel = (reply.model == null || reply.model.trim().isEmpty())
                                ? candidate : reply.model.trim();
                        synchronized (STATE_LOCK) {
                            modelCooldownUntil.remove(candidate);
                        }
                        lastSource = "remote";
                        lastDetail = usedModel;
                        recordResult(prefs, "remote", usedModel, hostOf(url), "");
                        prefs.edit().putString(KEY_AUTH_ERROR, "").apply();
                        Log.i(TAG, "DualBox: remote AI answered via " + usedModel);
                        return clean;
                    } catch (RemoteError e) {
                        long retrySec = e.retryAfterSec > 0 ? e.retryAfterSec
                                : defaultRetrySec(e.status, e.code);
                        if (e.status == 401 || e.status == 403) {
                            remoteError = friendlyRemoteError(e, retrySec);
                            setModelCooldown(candidate, 120L);
                            String host = hostOf(url);
                            String authHint = isPollinationsHost(host)
                                    ? "Online key rejected/expired (HTTP " + e.status + "). Tap 'Connect Pollinations' to reconnect."
                                    : "Online API key rejected (HTTP " + e.status + "). Check the key and tap 'Save online settings'.";
                            prefs.edit().putString(KEY_AUTH_ERROR, authHint).apply();
                            break; // Key invalid/revoked for every model on this endpoint.
                        }
                        boolean balance = isBalanceError(e.code);
                        boolean throttled = isThrottlingOrServerError(e.status, e.code);
                        if (balance) {
                            // Balance/budget problem won't vanish in seconds: pause longer.
                            setModelCooldown(candidate, 3600L);
                        } else if (throttled) {
                            setModelCooldown(candidate, Math.max(5, Math.min(retrySec, 600)));
                        }
                        String err = friendlyRemoteError(e, retrySec);
                        Log.w(TAG, "DualBox: model " + candidate + " failed (" + err + ")");
                        if ((balance || throttled) && nextCandidateWithoutCooldown(candidates, i) >= 0) {
                            // Switch to next fresh candidate automatically; keep no final remoteError while one exists.
                            continue;
                        }
                        remoteError = err;
                    } catch (Exception e) {
                        remoteError = safeMessage(e);
                        setModelCooldown(candidate, 45L);
                        Log.w(TAG, "DualBox: model " + candidate + " exception: " + remoteError);
                    }
                }
            }
        }

        boolean localAllowed = allowLocalFallback(context);
        if (!localAllowed) {
            lastSource = "none";
            lastDetail = "remote=" + remoteError + "; local=skipped (cloud preferred; local only in airplane mode/no network)";
            String stored = "remote=" + remoteError + "; local=skipped (cloud preferred; local only in airplane mode/no network)";
            recordResult(prefs, "none", "", "remote", stored);
            throw new IOException("Cloud AI unavailable and local fallback disabled (" + stored + ")");
        }

        String localError = LocalServer.ensureRunning(context);
        if (localError != null) {
            lastSource = "none";
            lastDetail = "remote=" + remoteError + "; local=" + localError;
            String stored = "remote=" + remoteError + "; local=" + localError;
            recordResult(prefs, "none", "", "local", stored);
            throw new IOException("No AI available (" + stored + ")");
        }
        String reply = new LlamaClient(LocalServer.BASE_URL).complete(prompt);
        String cleanLocal = cleanContent(reply);
        if (cleanLocal.isEmpty()) {
            lastSource = "none";
            lastDetail = "local empty reply";
            recordResult(prefs, "none", "", "local", "local model returned empty reply");
            throw new IOException("Local model returned an empty reply");
        }
        lastSource = "local";
        lastDetail = LocalServer.MODEL_NAME;
        recordResult(prefs, "local", LocalServer.MODEL_NAME, "local llama.cpp (emergency fallback)", remoteError);
        Log.i(TAG, "DualBox: local emergency fallback model answered (" + LocalServer.MODEL_NAME + ")");
        return cleanLocal;
    }

    /**
     * Runs one keyless request on the classic endpoint, respecting persisted
     * Retry-After cooldowns and serializing attempts across app threads.
     */
    private RemoteResult tryClassicWithBackoff(SharedPreferences prefs, String url, String model,
                                               String prompt) throws Exception {
        synchronized (ANON_LOCK) {
            long waitMs = getAnonWaitMs(prefs);
            if (waitMs > 0) {
                boolean hasLocal = ModelInstaller.checkInstalled(context) == null;
                if (hasLocal || waitMs > MAX_COOLDOWN_WAIT_WITHOUT_LOCAL_MS) {
                    throw new IOException("Keyless rate-limit cooldown "
                            + ((waitMs + 999L) / 1000L) + "s"
                            + (hasLocal ? " (using local Qwen)" : " (local model missing)"));
                }
                // Local model is not installed yet: waiting out the short server cooldown
                // gives us a real online answer instead of an immediate failure.
                try {
                    Thread.sleep(waitMs + 250L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Keyless rate-limit cooldown interrupted");
                }
            }
            try {
                RemoteResult reply = completeRemote(url, model, "", prompt);
                String clean = cleanContent(reply.content);
                if (clean.isEmpty()) {
                    setAnonCooldown(prefs, 20L);
                    throw new IOException("Empty reply from classic endpoint");
                }
                String usedModel = (reply.model == null || reply.model.trim().isEmpty())
                        ? model : reply.model.trim();
                setAnonCooldownMs(prefs, MIN_ANON_SPACING_MS);
                recordResult(prefs, "remote", usedModel, hostOf(url), "");
                return new RemoteResult(clean, usedModel);
            } catch (RemoteError e) {
                long retrySec = e.retryAfterSec > 0 ? e.retryAfterSec : defaultRetrySec(e.status, e.code);
                if (e.status == 402 || e.status == 429 || e.status == 503 || e.status >= 500) {
                    setAnonCooldownMs(prefs, (Math.max(5L, Math.min(retrySec, 900L)) + 1L) * 1000L);
                }
                throw new IOException(friendlyRemoteError(e, retrySec), e);
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                setAnonCooldown(prefs, 30L);
                throw new IOException(safeMessage(e), e);
            }
        }
    }

    private static List<String> buildCandidates(String url, String model, String apiKey, boolean genEndpoint) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (genEndpoint) {
            if (model != null && !model.isEmpty() && !AUTO_MODEL.equalsIgnoreCase(model)) {
                set.add(model);
            }
            for (String m : AUTO_FREE_MODELS) {
                set.add(m);
            }
            if (apiKey != null && !apiKey.isEmpty()) {
                for (String m : AUTO_BACKUP_MODELS) {
                    set.add(m);
                }
            }
        } else {
            String single = (model == null || model.isEmpty() || AUTO_MODEL.equalsIgnoreCase(model))
                    ? DEFAULT_MODEL : model;
            set.add(single);
        }
        return new ArrayList<>(set);
    }

    private static boolean isGenEndpoint(String url) {
        return "gen.pollinations.ai".equalsIgnoreCase(hostOf(url));
    }

    public static boolean isClassicEndpoint(String url) {
        return "text.pollinations.ai".equalsIgnoreCase(hostOf(url));
    }

    private static boolean isPollinationsHost(String host) {
        return host != null && (host.equalsIgnoreCase("pollinations.ai")
                || host.toLowerCase(java.util.Locale.ROOT).endsWith(".pollinations.ai"));
    }

    /**
     * Only https:// endpoints are allowed (plus http:// on loopback for a local
     * server), so Bearer keys are never sent over cleartext or to spoofed hosts.
     */
    public static boolean isAllowedEndpointUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            URL parsed = new URL(url.trim());
            String protocol = parsed.getProtocol();
            String host = parsed.getHost();
            if (host == null || host.isEmpty()) {
                return false;
            }
            if ("https".equalsIgnoreCase(protocol)) {
                return true;
            }
            return "http".equalsIgnoreCase(protocol)
                    && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host));
        } catch (Exception e) {
            return false;
        }
    }

    private static int nextCandidateWithoutCooldown(List<String> candidates, int fromIndex) {
        if (candidates == null) return -1;
        for (int j = fromIndex + 1; j < candidates.size(); j++) {
            String c = candidates.get(j);
            if (getModelCooldownSec(c) <= 0) {
                return j;
            }
        }
        return -1;
    }

    private static int getModelCooldownSec(String model) {
        synchronized (STATE_LOCK) {
            Long until = modelCooldownUntil.get(model);
            if (until == null) {
                return 0;
            }
            long left = until - System.currentTimeMillis();
            if (left <= 0) {
                modelCooldownUntil.remove(model);
                return 0;
            }
            return (int) ((left + 999L) / 1000L);
        }
    }

    private static void setModelCooldown(String model, long seconds) {
        synchronized (STATE_LOCK) {
            long until = System.currentTimeMillis() + Math.max(1L, seconds) * 1000L;
            Long current = modelCooldownUntil.get(model);
            if (current == null || until > current) {
                modelCooldownUntil.put(model, until);
            }
        }
    }

    private long getAnonWaitMs(SharedPreferences prefs) {
        synchronized (STATE_LOCK) {
            long stored = prefs.getLong(KEY_ANON_NEXT_ALLOWED, 0L);
            long effective = Math.max(stored, anonNextAllowedAtStatic);
            anonNextAllowedAtStatic = effective;
            return Math.max(0L, effective - System.currentTimeMillis());
        }
    }

    private void setAnonCooldown(SharedPreferences prefs, long seconds) {
        setAnonCooldownMs(prefs, Math.max(1L, seconds) * 1000L);
    }

    private void setAnonCooldownMs(SharedPreferences prefs, long millis) {
        synchronized (STATE_LOCK) {
            long until = System.currentTimeMillis() + Math.max(0L, millis);
            // Never shorten an already stricter server-imposed cooldown.
            long current = Math.max(prefs.getLong(KEY_ANON_NEXT_ALLOWED, 0L), anonNextAllowedAtStatic);
            if (until < current && millis < 30000L) {
                // Allow spacing updates right after a success only if no active 402 backoff.
                long currentLeft = current - System.currentTimeMillis();
                if (currentLeft > 15000L) {
                    return;
                }
            }
            anonNextAllowedAtStatic = until;
            prefs.edit().putLong(KEY_ANON_NEXT_ALLOWED, until).apply();
        }
    }

    private static boolean isThrottlingOrServerError(int status, String code) {
        return status == 429 || status == 402 || status == 503 || status == 502 || status == 500
                || status == 504 || "RATE_LIMITED".equals(code) || "SERVICE_UNAVAILABLE".equals(code)
                || "CONCURRENCY_LIMIT".equals(code) || "community_model_rate_limit".equals(code);
    }

    private static boolean isBalanceError(String code) {
        return "INSUFFICIENT_BALANCE".equals(code) || "KEY_BUDGET_EXHAUSTED".equals(code)
                || "QUEST_POLLEN_ONLY".equals(code) || "QUEST_POLLEN_RESTRICTED".equals(code);
    }

    private static long defaultRetrySec(int status, String code) {
        if ("FREE_LIMIT".equals(code)) {
            return 45L;
        }
        if (status == 429) {
            return 30L;
        }
        if (status == 402) {
            return 30L;
        }
        return 15L;
    }

    private static String friendlyRemoteError(RemoteError e, long retrySec) {
        String msg = e.getMessage() == null ? "" : e.getMessage();
        if ("FREE_LIMIT".equals(e.code) || (e.status == 402 && msg.contains("1 reply"))) {
            return "Pollinations free limit (1 reply / 45 s per network), retry in " + retrySec + "s";
        }
        if (isBalanceError(e.code)) {
            return "HTTP 402 " + e.code + ": " + trim(msg, 90);
        }
        if (e.status == 429) {
            return "Rate limited (HTTP 429, retry in " + retrySec + "s): " + trim(msg, 80);
        }
        if (e.status == 503 || e.status == 502 || e.status >= 500) {
            return "Online model overloaded (HTTP " + e.status + ", retry in " + retrySec + "s)";
        }
        if (e.status > 0) {
            return "HTTP " + e.status + (e.code.isEmpty() ? "" : " " + e.code) + ": " + trim(msg, 90);
        }
        return trim(msg, 120);
    }

    private static String safeMessage(Exception e) {
        if (e instanceof SocketTimeoutException) {
            return "network timeout";
        }
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) {
            return e.toString();
        }
        return trim(m, 140);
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

    /** Human-readable status for the UI (and updated every second on screen). */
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
        boolean hasKey = hasAccountKey(context);

        StringBuilder sb = new StringBuilder();
        if ("remote".equals(backend)) {
            sb.append("AI backend: Online AI model")
                    .append("\nModel: ").append(model.isEmpty() ? configuredModel : model)
                    .append("\nEndpoint: ").append(endpoint.isEmpty() ? hostOf(configuredUrl.trim()) : endpoint);
        } else if ("local".equals(backend)) {
            sb.append("AI backend: Local Qwen model (on-device)")
                    .append("\nModel: ").append(model.isEmpty() ? LocalServer.MODEL_NAME : model)
                    .append("\nEndpoint: local llama.cpp on 127.0.0.1");
        } else if ("none".equals(backend)) {
            sb.append("AI backend: unavailable (no model answered)");
        } else {
            sb.append("AI backend: waiting for first cycle");
        }

        if (backend.isEmpty() || "none".equals(backend)) {
            sb.append("\nConfigured online: ");
            if (!remoteEnabled) {
                sb.append("OFF (local Qwen only)");
            } else if (hasKey) {
                sb.append("Pollinations account key (").append(configuredModel).append(")");
            } else if (isClassicEndpoint(configuredUrl)) {
                sb.append("keyless classic (free limit: 1 reply / 45 s per network)");
            } else {
                sb.append(configuredModel).append(" (").append(hostOf(configuredUrl.trim())).append(')');
            }
        }
        if (!hasKey && remoteEnabled && isClassicEndpoint(configuredUrl)) {
            long anonLeft = prefs.getLong(KEY_ANON_NEXT_ALLOWED, 0L) - System.currentTimeMillis();
            if (anonLeft > 1000L) {
                sb.append("\nKeyless cooldown: next try in ~").append((anonLeft + 999L) / 1000L).append("s");
            }
        }
        String authError = prefs.getString(KEY_AUTH_ERROR, "");
        if (hasKey && authError != null && !authError.isEmpty()) {
            sb.append("\n⚠ ").append(authError);
        }
        if (updated > 0 && !"none".equals(backend)) {
            sb.append("\nLast used: ")
                    .append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(new Date(updated)));
        }
        if (!error.isEmpty() && "local".equals(backend)) {
            sb.append("\nEmergency local fallback reason: ").append(trim(error, 130));
        } else if (!error.isEmpty() && "none".equals(backend)) {
            sb.append("\nReason: ").append(trim(error, 170));
            if (error.contains("local=skipped")) {
                sb.append("\nLocal model is disabled while network is available (cloud-first mode).");
            } else if (error.contains("Local model missing")) {
                sb.append("\nFix: connect/retry cloud AI. For emergencies (airplane/no network), import Qwen3.5-2B-Q4_0.gguf below.");
            } else {
                sb.append("\nTip: check internet/cloud key. Local Qwen is only for airplane mode/no network.");
            }
        }
        return sb.toString();
    }

    /** Short one-line status, e.g. for notifications. */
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
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }

    private static String cleanContent(String raw) {
        if (raw == null) {
            return "";
        }
        String content = raw.replaceAll("(?is)<think>.*?</think>", "")
                .replaceAll("(?is)<thinking>.*?</thinking>", "")
                .replaceAll("(?i)</think\\s*>", "")
                .replaceAll("(?i)</thinking\\s*>", "");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)<think(?:ing)?\\b[^>]*>").matcher(content);
        if (m.find()) {
            // Unclosed thinking block (ran out of tokens before answering): drop it.
            content = content.substring(0, m.start());
        }
        content = content.replace("```json", "").replace("```text", "")
                .replace("```markdown", "").replace("```", "").trim();
        return content;
    }

    private static RemoteResult completeRemote(String endpoint, String model, String apiKey, String prompt)
            throws Exception {
        JSONArray messages = new JSONArray();
        JSONObject message = new JSONObject();
        message.put("role", "user");
        message.put("content", prompt);
        messages.put(message);

        JSONObject request = new JSONObject();
        request.put("model", model);
        request.put("messages", messages);
        // Headroom for reasoning models so thinking tokens don't starve message.content.
        request.put("max_tokens", 1024);
        request.put("temperature", 0.7);

        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "AION-Evolution-Android");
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
                throw parseRemoteError(status, body, connection.getHeaderField("Retry-After"));
            }
            JSONObject json = new JSONObject(body);
            // Some gateways return an error object with HTTP 200; never treat that as an answer.
            JSONObject errObj = json.optJSONObject("error");
            if (errObj != null) {
                throw new RemoteError(502, errObj.optString("code", ""),
                        errObj.optString("message", "upstream error"), 20);
            }
            String content = "";
            JSONArray choices = json.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject first = choices.optJSONObject(0);
                if (first != null) {
                    JSONObject reply = first.optJSONObject("message");
                    if (reply != null) {
                        content = reply.optString("content", "");
                    }
                    if (content == null || content.isEmpty()) {
                        content = first.optString("text", "");
                    }
                }
            }
            if (content == null || content.isEmpty()) {
                content = json.optString("content", "");
            }
            String resolvedModel = json.optString("model", "");
            return new RemoteResult(content == null ? "" : content, resolvedModel);
        } finally {
            connection.disconnect();
        }
    }

    private static RemoteError parseRemoteError(int status, String body, String retryAfterHeader) {
        int retrySec = parseRetryAfter(retryAfterHeader);
        String code = "";
        String msg = body == null ? "" : body;
        try {
            if (body != null && body.trim().startsWith("{")) {
                JSONObject json = new JSONObject(body);
                Object err = json.opt("error");
                if (err instanceof JSONObject) {
                    JSONObject eo = (JSONObject) err;
                    code = eo.optString("code", "");
                    msg = eo.optString("message", msg);
                } else if (err instanceof String) {
                    code = (String) err;
                    String em = json.optString("message", "");
                    if (!em.isEmpty()) msg = em;
                }
                if (code.isEmpty() && msg != null && msg.equals(body)) {
                    String topMsg = json.optString("message", "");
                    if (!topMsg.isEmpty()) msg = topMsg;
                }
            }
        } catch (Exception ignored) {
        }
        return new RemoteError(status, code, trim(msg, 200), retrySec);
    }

    private static int parseRetryAfter(String header) {
        if (header == null) {
            return 0;
        }
        String h = header.trim();
        try {
            return Math.max(1, Math.min(3600, Integer.parseInt(h)));
        } catch (NumberFormatException ignored) {
        }
        try {
            long when = java.time.ZonedDateTime.parse(h,
                    java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli();
            long sec = (when - System.currentTimeMillis() + 999L) / 1000L;
            return sec > 0 ? (int) Math.min(sec, 3600) : 0;
        } catch (Exception ignored) {
            return 0;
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
