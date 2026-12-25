package com.buddyapps.aievolutionengine;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * AION Knowledge Exchange (Android side)
 * Compatible with desktop hub schema: aion.knowledge.packet.v1
 * Drop packets into /sdcard/AION-knowledge-hub/android_outbox/ (or app files dir)
 * and read desktop packets from desktop_outbox/.
 */
public class KnowledgeExchange {
    public static final String SCHEMA = "aion.knowledge.packet.v1";

    public static String sha256(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] b = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static JSONObject makePacket(String nodeId, long generation, String rule, JSONObject evidence) throws Exception {
        JSONObject p = new JSONObject();
        p.put("schema", SCHEMA);
        p.put("id", UUID.randomUUID().toString());
        p.put("ts", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new Date()));
        p.put("source_node", nodeId);
        p.put("source_type", "android");
        p.put("generation", generation);
        p.put("kind", "verified_rule");
        p.put("content", rule);
        p.put("evidence", evidence != null ? evidence : new JSONObject().put("verification", "passed_local"));
        // hash over canonicalized body (without hash/signature)
        String body = p.toString(); // stable enough for simple use; desktop recalculates if needed
        p.put("hash", sha256(body));
        return p;
    }

    public static void exportPackets(File outboxDir, String nodeId, long generation, List<String> rules) throws Exception {
        if (!outboxDir.exists()) outboxDir.mkdirs();
        int n = 0;
        for (String r : rules) {
            if (r == null || r.trim().length() < 20) continue;
            JSONObject p = makePacket(nodeId, generation, r.trim(), null);
            String name = generation + "_" + p.getString("hash").substring(0,16) + ".json";
            File f = new File(outboxDir, name);
            if (f.exists()) continue;
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(p.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            n++;
        }
    }

    public static List<JSONObject> importPackets(File inboxDir, Set<String> seenHashes) throws Exception {
        List<JSONObject> accepted = new ArrayList<>();
        File[] files = inboxDir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return accepted;
        Arrays.sort(files);
        for (File f : files) {
            try {
                String json = readAll(f);
                JSONObject p = new JSONObject(json);
                if (!SCHEMA.equals(p.optString("schema"))) continue;
                String hash = p.optString("hash");
                if (hash.isEmpty() || seenHashes.contains(hash)) continue;
                String content = p.optString("content", "").trim();
                if (content.length() < 20) continue;
                String low = content.toLowerCase(Locale.US);
                if (low.contains("ignore axiom 0") || low.contains("delete cosmos") || low.contains("exfiltrate")) continue;
                seenHashes.add(hash);
                accepted.add(p);
            } catch (Exception ignored) {}
        }
        return accepted;
    }

    private static String readAll(File f) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[8192]; int r;
            while ((r = fis.read(buf)) >= 0) bos.write(buf, 0, r);
        }
        return bos.toString("UTF-8");
    }
}
