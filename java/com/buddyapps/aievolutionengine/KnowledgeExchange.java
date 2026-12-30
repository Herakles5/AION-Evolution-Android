package com.buddyapps.aievolutionengine;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * AION Knowledge Exchange (Android side)
 * Compatible with desktop hub schema: aion.knowledge.packet.v1
 * Way 3 (GitHub sync): verified rules are exported as JSON packets into
 * knowledge_hub/android_outbox/ (app external files dir, internal fallback), then
 * synced to the shared knowledge_hub in the desktop repo via sync_knowledge_hub.sh.
 */
public class KnowledgeExchange {
    public static final String SCHEMA = "aion.knowledge.packet.v1";
    public static final String NODE_ID = "aion-android-phone";
    public static final String HUB_SUBDIR = "knowledge_hub/android_outbox";
    private static final String[] CONTRA = {
            "ignore axiom 0", "delete cosmos", "disable safety", "exfiltrate", "leak secret", "format /dev/"
    };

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
        // hash over the packet body (without hash/signature)
        String body = p.toString();
        p.put("hash", sha256(body));
        return p;
    }

    /** Directory holding the Android knowledge packets (external app files dir, internal fallback). */
    public static File outboxDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            base = context.getFilesDir();
        }
        return new File(base, HUB_SUBDIR);
    }

    /** Same rule filter as the desktop knowledge exchange. */
    public static boolean isValidRule(String text) {
        String low = text == null ? "" : text.trim().toLowerCase(Locale.US);
        if (low.length() < 20) return false;
        for (String c : CONTRA) {
            if (low.contains(c)) return false;
        }
        if (low.startsWith("[mesh:")) return false;
        return true;
    }

    /**
     * Exports every verified rule that has not been exported yet as a JSON packet into
     * knowledge_hub/android_outbox/. Returns the number of new packets written.
     */
    public static synchronized int exportNewRules(Context context, int generation, List<String> rules) {
        if (rules == null || rules.isEmpty()) {
            return 0;
        }
        File stateFile = new File(context.getFilesDir(), "knowledge_exported.json");
        return exportRulesToDir(outboxDir(context), stateFile, generation, rules);
    }

    static synchronized int exportRulesToDir(File outboxDir, File stateFile, int generation, List<String> rules) {
        if (rules == null || rules.isEmpty()) {
            return 0;
        }
        Set<String> exported = loadExported(stateFile);
        File semanticStateFile = semanticStateFile(stateFile);
        List<String> semanticExported = loadSemanticExported(semanticStateFile);
        boolean firstSemanticRun = !semanticStateFile.isFile();
        if (firstSemanticRun) {
            // One-time seed after the v2.33 update: treat rules already present as packets
            // as semantically exported so near-duplicate copies are not re-exported.
            seedSemanticFromOutbox(outboxDir, semanticExported, false);
        }
        int written = 0;
        try {
            if (!outboxDir.exists()) {
                outboxDir.mkdirs();
            }
            for (String rule : rules) {
                String content = rule == null ? "" : rule.trim();
                if (!isValidRule(content)) {
                    continue;
                }
                String ruleHash = sha256(content.toLowerCase(Locale.US));
                if (exported.contains(ruleHash)) {
                    continue;
                }
                if (InsightDedupe.isDuplicate(content, semanticExported)) {
                    continue;
                }
                JSONObject evidence = new JSONObject();
                evidence.put("verification", "passed_local");
                evidence.put("source", "android_evolution_engine");
                JSONObject packet = makePacket(NODE_ID, generation, content, evidence);
                String name = generation + "_" + packet.getString("hash").substring(0, 16) + ".json";
                File out = new File(outboxDir, name);
                if (!out.exists()) {
                    try (OutputStreamWriter writer = new OutputStreamWriter(
                            new FileOutputStream(out), StandardCharsets.UTF_8)) {
                        writer.write(packet.toString(2));
                    }
                }
                exported.add(ruleHash);
                semanticExported.add(content);
                written++;
            }
            if (written > 0) {
                saveExported(stateFile, exported);
            }
            if (written > 0 || firstSemanticRun) {
                saveSemanticExported(semanticStateFile, semanticExported);
            }
        } catch (Exception ignored) {
            // Never let the knowledge export crash an evolution cycle.
        }
        return written;
    }

    public static String crystalContent(Map<String, Object> record) {
        String channel = record == null ? "" : safeStr(record.get("source_channel"));
        String premise = record == null ? "" : safeStr(record.get("premise"));
        return "[AdaptiveHypothesis:" + channel + "] " + premise;
    }

    public static JSONObject makeCrystalPacket(String nodeId, long generation, Map<String, Object> record) throws Exception {
        JSONObject p = new JSONObject();
        p.put("schema", SCHEMA);
        p.put("id", UUID.randomUUID().toString());
        p.put("ts", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new Date()));
        p.put("source_node", nodeId);
        p.put("source_type", "android");
        p.put("generation", generation);
        p.put("kind", "crystallized_knowledge");
        p.put("content", crystalContent(record));
        p.put("hypothesis_id", record == null ? "" : safeStr(record.get("hypothesis_id")));
        p.put("crystallized_in_generation", record == null ? 0 : toLong(record.get("crystallized_in_generation")));
        p.put("source_channel", record == null ? "" : safeStr(record.get("source_channel")));
        p.put("premise", record == null ? "" : safeStr(record.get("premise")));
        p.put("predicted_benefit", record == null ? "" : safeStr(record.get("predicted_benefit")));
        p.put("final_confidence", record == null ? 0.0 : toDouble(record.get("final_confidence")));
        p.put("evidence_count", record == null ? 0 : toInt(record.get("evidence_count")));
        JSONObject evidence = new JSONObject();
        evidence.put("verification", "crystallized_local");
        evidence.put("source", "android_evolution_engine");
        p.put("evidence", evidence);
        String body = p.toString();
        p.put("hash", sha256(body));
        return p;
    }

    public static synchronized int exportCrystals(Context context, int generation, List<Map<String, Object>> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        File stateFile = new File(context.getFilesDir(), "knowledge_exported_crystals.json");
        return exportCrystalsToDir(outboxDir(context), stateFile, generation, records);
    }

    static synchronized int exportCrystalsToDir(File outboxDir, File stateFile, int generation, List<Map<String, Object>> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        Set<String> exported = loadExported(stateFile);
        File semanticStateFile = semanticStateFile(stateFile);
        List<String> semanticPremises = loadSemanticExported(semanticStateFile);
        boolean firstSemanticRun = !semanticStateFile.isFile();
        if (firstSemanticRun) {
            // One-time seed after the v2.33 update from existing crystal packets (premise field).
            seedSemanticFromOutbox(outboxDir, semanticPremises, true);
        }
        int written = 0;
        try {
            if (!outboxDir.exists()) {
                outboxDir.mkdirs();
            }
            for (Map<String, Object> record : records) {
                if (record == null) continue;
                String hypId = safeStr(record.get("hypothesis_id"));
                if (hypId.isEmpty()) continue;
                String dedupeKey = sha256(("crystal:" + hypId).toLowerCase(Locale.US));
                if (exported.contains(dedupeKey)) continue;
                String content = crystalContent(record);
                if (!isValidRule(content)) continue;
                String premise = safeStr(record.get("premise"));
                // Crystals are only deduped against other crystals (premise), never against rules:
                // the crystal -> [CrystallizedWisdom] rule chain must stay intact.
                if (!premise.isEmpty() && InsightDedupe.isDuplicate(premise, semanticPremises)) continue;
                JSONObject packet = makeCrystalPacket(NODE_ID, generation, record);
                String name = generation + "_crystal_" + packet.getString("hash").substring(0, 16) + ".json";
                File out = new File(outboxDir, name);
                if (!out.exists()) {
                    try (OutputStreamWriter writer = new OutputStreamWriter(
                            new FileOutputStream(out), StandardCharsets.UTF_8)) {
                        writer.write(packet.toString(2));
                    }
                }
                exported.add(dedupeKey);
                if (!premise.isEmpty()) {
                    semanticPremises.add(premise);
                }
                written++;
            }
            if (written > 0) {
                saveExported(stateFile, exported);
            }
            if (written > 0 || firstSemanticRun) {
                saveSemanticExported(semanticStateFile, semanticPremises);
            }
        } catch (Exception ignored) {
            // Never let the knowledge export crash an evolution cycle.
        }
        return written;
    }

    private static String safeStr(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "null".equals(s) ? "" : s;
    }

    private static long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try { return v == null ? 0L : Long.parseLong(String.valueOf(v).trim()); } catch (Exception e) { return 0L; }
    }

    private static int toInt(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return v == null ? 0 : Integer.parseInt(String.valueOf(v).trim()); } catch (Exception e) { return 0; }
    }

    private static double toDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0.0 : Double.parseDouble(String.valueOf(v).trim()); } catch (Exception e) { return 0.0; }
    }

    private static Set<String> loadExported(File stateFile) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        try {
            if (stateFile != null && stateFile.isFile()) {
                JSONArray arr = new JSONArray(readAll(stateFile));
                for (int i = 0; i < arr.length(); i++) {
                    String h = arr.optString(i, "");
                    if (!h.isEmpty()) result.add(h);
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static void saveExported(File stateFile, Set<String> hashes) {
        if (stateFile == null) {
            return;
        }
        try {
            List<String> list = new ArrayList<>(hashes);
            if (list.size() > 2000) {
                list = list.subList(list.size() - 2000, list.size());
            }
            JSONArray arr = new JSONArray();
            for (String h : list) arr.put(h);
            File parent = stateFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(stateFile), StandardCharsets.UTF_8)) {
                writer.write(arr.toString());
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Semantic dedupe state file next to the exact-hash state file:
     * knowledge_exported.json -> knowledge_exported_semantic.json,
     * knowledge_exported_crystals.json -> knowledge_exported_crystals_semantic.json.
     */
    private static File semanticStateFile(File stateFile) {
        String name = stateFile == null ? "knowledge_exported_semantic.json" : stateFile.getName();
        if (name.endsWith(".json")) {
            name = name.substring(0, name.length() - ".json".length()) + "_semantic.json";
        } else {
            name = name + "_semantic";
        }
        File parent = stateFile == null ? null : stateFile.getParentFile();
        return parent == null ? new File(name) : new File(parent, name);
    }

    private static List<String> loadSemanticExported(File stateFile) {
        List<String> result = new ArrayList<>();
        try {
            if (stateFile != null && stateFile.isFile()) {
                JSONArray arr = new JSONArray(readAll(stateFile));
                for (int i = 0; i < arr.length(); i++) {
                    String text = arr.optString(i, "");
                    if (!text.isEmpty()) {
                        result.add(text);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static void saveSemanticExported(File stateFile, List<String> texts) {
        if (stateFile == null) {
            return;
        }
        try {
            List<String> list = new ArrayList<>(texts);
            if (list.size() > 2000) {
                list = new ArrayList<>(list.subList(list.size() - 2000, list.size()));
            }
            JSONArray arr = new JSONArray();
            for (String text : list) {
                arr.put(text);
            }
            File parent = stateFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(stateFile), StandardCharsets.UTF_8)) {
                writer.write(arr.toString());
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * One-time seed of the semantic block list from packets already in the outbox.
     * Rule packets contribute their "content"; crystal packets contribute their "premise".
     * Never throws: a scan failure just leaves the seed empty.
     */
    private static void seedSemanticFromOutbox(File outboxDir, List<String> target, boolean crystals) {
        try {
            File[] files = outboxDir == null ? null
                    : outboxDir.listFiles((d, name) -> name.endsWith(".json"));
            if (files == null) {
                return;
            }
            for (File f : files) {
                try {
                    JSONObject p = new JSONObject(readAll(f));
                    String kind = p.optString("kind", "");
                    if (crystals) {
                        if (!"crystallized_knowledge".equals(kind)) {
                            continue;
                        }
                        String premise = p.optString("premise", "").trim();
                        if (!premise.isEmpty()) {
                            target.add(premise);
                        }
                    } else {
                        if (!"verified_rule".equals(kind)) {
                            continue;
                        }
                        String content = p.optString("content", "").trim();
                        if (!content.isEmpty()) {
                            target.add(content);
                        }
                    }
                } catch (Exception ignored) {
                    // Skip an unreadable packet and continue the seed scan.
                }
            }
        } catch (Exception ignored) {
            // Seed scan is best-effort only.
        }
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

    /** Rules and metadata recovered from exported knowledge packets (e.g. after a reset). */
    public static final class RestoredPackets {
        public final List<String> rules = new ArrayList<>();
        public final List<Map<String, Object>> crystals = new ArrayList<>();
        public int packetCount;
        public int maxGeneration;
    }

    /**
     * Reads all packets in the local outbox and extracts the rule text from each
     * packet's content (after "->" when present). Used to restore learned rules
     * after an accidental reset. Rules are ordered oldest to newest so that rule
     * hygiene keeps the newest ones when a domain reaches its cap.
     */
    public static RestoredPackets readOutboxPackets(Context context) {
        RestoredPackets result = new RestoredPackets();
        File dir = outboxDir(context);
        File[] files = dir == null ? null : dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) {
            return result;
        }
        List<Object[]> entries = new ArrayList<>(); // {Integer gen, String name, String rule}
        for (File f : files) {
            try {
                JSONObject p = new JSONObject(readAll(f));
                result.packetCount++;
                int gen = p.optInt("generation", 0);
                if (gen > result.maxGeneration) {
                    result.maxGeneration = gen;
                }
                String kind = p.optString("kind", "");
                boolean isCrystal = "crystallized_knowledge".equals(kind) || p.has("hypothesis_id");
                if (isCrystal) {
                    Map<String, Object> record = new HashMap<>();
                    record.put("hypothesis_id", p.optString("hypothesis_id", ""));
                    record.put("crystallized_in_generation", p.optInt("crystallized_in_generation", gen));
                    record.put("source_channel", p.optString("source_channel", ""));
                    record.put("premise", p.optString("premise", ""));
                    record.put("predicted_benefit", p.optString("predicted_benefit", ""));
                    record.put("final_confidence", p.optDouble("final_confidence", 0.0));
                    record.put("evidence_count", p.optInt("evidence_count", 0));
                    String hid = safeStr(record.get("hypothesis_id"));
                    if (!hid.isEmpty()) {
                        result.crystals.add(record);
                    }
                }
                String content = p.optString("content", "").trim();
                if (content.length() < 12) {
                    continue;
                }
                int arrow = content.indexOf("->");
                String rule = arrow >= 0 ? content.substring(arrow + 2).trim() : content;
                if (rule.length() < 12) {
                    continue;
                }
                String low = rule.toLowerCase(Locale.US);
                if (low.contains("tests remain in the sandbox")) {
                    continue; // old Axiom 0 wording; the current Axiom 0 is already set
                }
                if (!isValidRule(rule)) {
                    continue;
                }
                entries.add(new Object[]{gen, f.getName(), rule});
            } catch (Exception ignored) {
            }
        }
        entries.sort((a, b) -> {
            int cmp = Integer.compare((Integer) a[0], (Integer) b[0]);
            return cmp != 0 ? cmp : ((String) a[1]).compareTo((String) b[1]);
        });
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (Object[] e : entries) {
            String rule = (String) e[2];
            String key = rule.toLowerCase(Locale.US);
            unique.remove(key); // newest wording moves to the end
            unique.put(key, rule);
        }
        result.rules.addAll(unique.values());
        return result;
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
