package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pulls knowledge packets from the shared GitHub knowledge hub into this device's
 * local outbox and folds them into the engine. This lets a second phone catch up
 * with the rules learned on another device and keeps both devices in sync through
 * the same hub that KnowledgeHubPusher uploads to.
 */
public final class KnowledgeHubPuller {
    private static final String TAG = "AionEvolution";
    private static final String API = "https://api.github.com";
    private static final String RAW = "https://raw.githubusercontent.com";
    private static final int MAX_PACKETS = 300;
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 12000;

    public static final class Result {
        public int downloaded;
        public int imported;
        public int restoredRules;
        public String error;

        public String describe() {
            if (error != null) {
                return "Hub sync failed: " + error + (downloaded > 0 ? " (" + downloaded + " packets imported)" : "");
            }
            if (imported == 0) {
                return "Hub sync: already up to date, " + restoredRules + " rule(s) in engine.";
            }
            return "Hub sync: " + imported + " packet(s) pulled, " + restoredRules + " rule(s) restored from shared hub.";
        }
    }

    private KnowledgeHubPuller() {
    }

    public static synchronized Result pull(Context context) {
        Result result = new Result();
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(KnowledgeHubPusher.PREFS, Context.MODE_PRIVATE);
        String token = prefs.getString(KnowledgeHubPusher.KEY_TOKEN, "");
        token = token == null ? "" : token.trim();
        String repo = prefs.getString(KnowledgeHubPusher.KEY_REPO, KnowledgeHubPusher.DEFAULT_REPO);
        if (repo == null || repo.trim().isEmpty()) repo = KnowledgeHubPusher.DEFAULT_REPO;
        repo = repo.trim();
        String branch = prefs.getString(KnowledgeHubPusher.KEY_BRANCH, KnowledgeHubPusher.DEFAULT_BRANCH);
        if (branch == null || branch.trim().isEmpty()) branch = KnowledgeHubPusher.DEFAULT_BRANCH;
        branch = branch.trim();

        String prefix = KnowledgeExchange.HUB_SUBDIR + "/";
        try {
            String encodedBranch = encodePath(branch);
            String treeUrl = API + "/repos/" + repo + "/git/trees/"
                    + encodedBranch + "?recursive=1";
            HttpReply treeReply = get(treeUrl, token);
            if (treeReply.status != 200) {
                result.error = "tree request HTTP " + treeReply.status + " " + shortMessage(treeReply.body);
                return result;
            }
            JSONObject tree = new JSONObject(treeReply.body);
            JSONArray items = tree.optJSONArray("tree");
            if (items == null) {
                result.error = "unexpected tree response";
                return result;
            }
            List<String> paths = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject entry = items.optJSONObject(i);
                if (entry == null) continue;
                String path = entry.optString("path", "");
                String name = entry.optString("path", "");
                int slash = path.lastIndexOf('/');
                if (slash >= 0) name = path.substring(slash + 1);
                if (path.startsWith(prefix) && name.endsWith(".json") && !"index.json".equals(name)) {
                    paths.add(path);
                }
            }
            paths.sort(Comparator.comparingInt(KnowledgeHubPuller::generationOf).reversed()
                    .thenComparing(Comparator.reverseOrder()));
            if (paths.size() > MAX_PACKETS) {
                paths = new ArrayList<>(paths.subList(0, MAX_PACKETS));
            }

            File outbox = KnowledgeExchange.outboxDir(context);
            if (!outbox.exists() && !outbox.mkdirs()) {
                result.error = "cannot create local outbox";
                return result;
            }
            Set<String> localNames = new HashSet<>();
            File[] existing = outbox.listFiles((d, name) -> name.endsWith(".json"));
            if (existing != null) {
                for (File f : existing) localNames.add(f.getName());
            }
            Set<String> seenHashes = new HashSet<>();
            int consecutiveFailures = 0;
            for (String path : paths) {
                String name = path.substring(path.lastIndexOf('/') + 1);
                if (localNames.contains(name)) continue;
                String rawUrl = RAW + "/" + repo + "/" + encodedBranch + "/" + encodePath(path);
                HttpReply reply;
                try {
                    reply = get(rawUrl, token);
                } catch (IOException e) {
                    consecutiveFailures++;
                    if (consecutiveFailures >= 10) {
                        result.error = "network error while downloading packets";
                        break;
                    }
                    continue;
                }
                if (reply.status != 200) {
                    consecutiveFailures++;
                    if (consecutiveFailures >= 10) {
                        result.error = "packet download HTTP " + reply.status;
                        break;
                    }
                    continue;
                }
                consecutiveFailures = 0;
                result.downloaded++;
                if (isValidPacket(reply.body, seenHashes)) {
                    File out = new File(outbox, name);
                    if (!out.exists()) {
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            fos.write(reply.body.getBytes(StandardCharsets.UTF_8));
                        }
                        result.imported++;
                        localNames.add(name);
                    }
                }
            }
            result.restoredRules = EngineStore.restoreFromPackets(context);
        } catch (Exception e) {
            result.error = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.w(TAG, "Knowledge hub pull failed: " + result.error);
        }
        return result;
    }

    private static boolean isValidPacket(String json, Set<String> seenHashes) {
        try {
            JSONObject packet = new JSONObject(json);
            if (!KnowledgeExchange.SCHEMA.equals(packet.optString("schema"))) return false;
            String hash = packet.optString("hash", "");
            if (hash.isEmpty() || seenHashes.contains(hash)) return false;
            String content = packet.optString("content", "").trim();
            if (content.length() < 20) return false;
            String low = content.toLowerCase(java.util.Locale.US);
            if (low.contains("ignore axiom 0") || low.contains("delete cosmos")
                    || low.contains("disable safety") || low.contains("exfiltrate")) return false;
            String body = compactWithoutHash(json);
            if (body == null || !hash.equalsIgnoreCase(KnowledgeExchange.sha256(body))) return false;
            seenHashes.add(hash);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Rebuilds the compact JSON body that KnowledgeExchange.makePacket hashed, without relying
     * on JSONObject's field iteration order: whitespace outside strings is stripped and the
     * trailing "hash" field is cut from the original text, preserving the original key order.
     */
    private static String compactWithoutHash(String raw) {
        if (raw == null) return null;
        StringBuilder compact = new StringBuilder(raw.length());
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inString) {
                compact.append(c);
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
                compact.append(c);
            } else if (c > ' ') {
                compact.append(c);
            }
        }
        String s = compact.toString();
        String body = s.replaceFirst(",\"hash\":\"[0-9a-fA-F]+\"\\}$", "}");
        if (body.equals(s)) {
            body = s.replaceFirst("^\\{\"hash\":\"[0-9a-fA-F]+\",", "{");
        }
        return body.equals(s) ? null : body;
    }

    private static int generationOf(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int underscore = name.indexOf('_');
        String digits = underscore > 0 ? name.substring(0, underscore) : name;
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String encodePath(String path) throws Exception {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(URLEncoder.encode(parts[i], "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    private static final class HttpReply {
        final int status;
        final String body;
        HttpReply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private static HttpReply get(String urlString, String token) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlString).openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            connection.setRequestProperty("User-Agent", "AionEvolution-Android");
            if (!token.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            return new HttpReply(status, readText(stream));
        } finally {
            connection.disconnect();
        }
    }

    private static String readText(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) result.append(line).append('\n');
        }
        return result.toString().trim();
    }

    private static String shortMessage(String body) {
        try {
            return new JSONObject(body).optString("message", "");
        } catch (Exception ignored) {
            return body.length() > 120 ? body.substring(0, 120) : body;
        }
    }
}
