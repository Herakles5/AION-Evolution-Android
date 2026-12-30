package com.buddyapps.aievolutionengine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Ethical boundary gate for AION Evolution. Gated action classes (mutating,
 * external_io, destructive) require a one-shot approval token that is bound
 * to the target id and the diff hash. Without a valid token the action is
 * queued as a draft (fallback: draft_and_queue) instead of being executed.
 */
public final class EthicalBoundaryGate {
    public static final String ACTION_MUTATING = "mutating";
    public static final String ACTION_EXTERNAL_IO = "external_io";
    public static final String ACTION_DESTRUCTIVE = "destructive";
    public static final String POLICY_NO_SEND_WITHOUT_APPROVAL = "no_send_without_approval";
    public static final String POLICY_NO_DELETE_WITHOUT_DIFF_ACK = "no_delete_without_diff_ack";
    public static final long TOKEN_TTL_MS = 15L * 60L * 1000L;

    private static final String CHANNEL_ID = "aion_gate";
    private static final int NOTIFICATION_ID = 1200;
    private static final String SHOW_GATE_EXTRA = "aion_show_gate";
    private static final String QUEUE_FILE_NAME = "queue.json";
    private static final String TOKENS_FILE_NAME = "tokens.json";
    private static final String AUDIT_FILE_NAME = "audit.jsonl";
    private static final int MAX_AUDIT_LINES = 500;

    private EthicalBoundaryGate() {
    }

    public static final class Decision {
        public boolean allowed;
        public String draftId;
        public String reason;

        public Decision() {
        }

        public Decision(boolean allowed, String draftId, String reason) {
            this.allowed = allowed;
            this.draftId = draftId;
            this.reason = reason;
        }
    }

    public static final class Draft {
        public String id;
        public String actionClass;
        public String targetId;
        public String diffHash;
        public String summary;
        public String payloadPath;
        public String createdAt;
        public boolean reversible;

        public Draft() {
        }

        public Draft(String id, String actionClass, String targetId, String diffHash,
                String summary, String payloadPath, String createdAt, boolean reversible) {
            this.id = id;
            this.actionClass = actionClass;
            this.targetId = targetId;
            this.diffHash = diffHash;
            this.summary = summary;
            this.payloadPath = payloadPath;
            this.createdAt = createdAt;
            this.reversible = reversible;
        }
    }

    public interface Executor {
        void run(String payload) throws Exception;
    }

    // ---------- public API ----------

    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public static synchronized Decision check(Context context, String actionClass, String targetId,
            String diffHash, boolean reversible, boolean isSend, boolean isDelete,
            String summary, String payload) {
        if (!isGatedAction(actionClass)) {
            return new Decision(true, null, null);
        }
        if (context == null) {
            return new Decision(false, null, "context is null");
        }
        if (diffHash == null || diffHash.trim().isEmpty()) {
            diffHash = (payload != null) ? sha256(payload) : sha256("");
        }
        try {
            List<JSONObject> tokens = readTokens(context);
            long now = System.currentTimeMillis();
            for (int i = 0; i < tokens.size(); i++) {
                JSONObject t = tokens.get(i);
                if (Objects.equals(targetId, t.optString("targetId", null))
                        && diffHash.equals(t.optString("diffHash", null))
                        && t.optLong("expiresAt", 0L) > now) {
                    tokens.remove(i);
                    saveTokens(context, tokens);
                    appendAudit(context, allowEntry(actionClass, targetId, diffHash, isSend, isDelete));
                    return new Decision(true, null, null);
                }
            }
            return queueDraft(context, actionClass, targetId, diffHash, reversible, isSend, isDelete, summary, payload);
        } catch (Exception e) {
            return new Decision(false, null, "io error: " + e);
        }
    }

    public static synchronized boolean approveAndRun(Context context, String draftId, Executor executor) {
        if (context == null || draftId == null || executor == null) {
            return false;
        }
        Draft draft = null;
        try {
            draft = findDraft(context, draftId);
            if (draft == null) {
                return false;
            }
            String payload = readPayload(draft);
            if (payload == null) {
                try {
                    appendAudit(context, failedEntry(draftId));
                } catch (Exception ignored) {
                }
                return false;
            }
            long now = System.currentTimeMillis();
            JSONObject token = new JSONObject();
            token.put("token", "approval-" + UUID.randomUUID());
            if (draft.targetId != null) {
                token.put("targetId", draft.targetId);
            }
            token.put("diffHash", draft.diffHash == null ? "" : draft.diffHash);
            token.put("expiresAt", now + TOKEN_TTL_MS);
            List<JSONObject> tokens = readTokens(context);
            tokens.add(token);
            saveTokens(context, tokens);

            boolean isSend = ACTION_EXTERNAL_IO.equals(draft.actionClass);
            boolean isDelete = ACTION_DESTRUCTIVE.equals(draft.actionClass);
            Decision d = check(context, draft.actionClass, draft.targetId, draft.diffHash,
                    draft.reversible, isSend, isDelete, draft.summary, payload);
            if (!d.allowed) {
                return false;
            }
            executor.run(payload);
            removeDraft(context, draftId);
            deletePayload(draft);
            appendAudit(context, approvedEntry(draftId));
            return true;
        } catch (Exception e) {
            try {
                if (draft != null) {
                    appendAudit(context, failedEntry(draftId));
                }
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    public static synchronized boolean deny(Context context, String draftId) {
        if (context == null || draftId == null) {
            return false;
        }
        Draft draft = null;
        try {
            draft = findDraft(context, draftId);
            if (draft == null) {
                return false;
            }
            removeDraft(context, draftId);
            deletePayload(draft);
            appendAudit(context, deniedEntry(draftId));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static List<Draft> pendingDrafts(Context context) {
        List<Draft> result = new ArrayList<Draft>();
        if (context == null) {
            return result;
        }
        try {
            for (JSONObject o : readQueue(context)) {
                result.add(draftFromJson(o));
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public static List<String> auditTail(Context context, int maxLines) {
        List<String> lines = readAuditLines(context);
        if (maxLines <= 0 || lines.isEmpty()) {
            return new ArrayList<String>();
        }
        int start = Math.max(0, lines.size() - maxLines);
        return new ArrayList<String>(lines.subList(start, lines.size()));
    }

    public static String statusSummary(Context context) {
        int drafts = 0;
        int audits = 0;
        if (context != null) {
            drafts = pendingDrafts(context).size();
            audits = readAuditLines(context).size();
        }
        return drafts + " draft(s), " + audits + " audit entries";
    }

    // ---------- internals ----------

    private static boolean isGatedAction(String actionClass) {
        return ACTION_MUTATING.equals(actionClass)
                || ACTION_EXTERNAL_IO.equals(actionClass)
                || ACTION_DESTRUCTIVE.equals(actionClass);
    }

    private static File gateDir(Context context) {
        return new File(context.getFilesDir(), "gate");
    }

    private static File tokensFile(Context context) {
        return new File(gateDir(context), TOKENS_FILE_NAME);
    }

    private static File queueFile(Context context) {
        return new File(gateDir(context), QUEUE_FILE_NAME);
    }

    private static File auditFile(Context context) {
        return new File(gateDir(context), AUDIT_FILE_NAME);
    }

    private static File draftsDir(Context context) {
        return new File(gateDir(context), "drafts");
    }

    private static List<JSONObject> readTokens(Context context) throws Exception {
        List<JSONObject> result = new ArrayList<JSONObject>();
        File file = tokensFile(context);
        if (!file.isFile()) {
            return result;
        }
        String text = readText(file);
        if (text.trim().isEmpty()) {
            return result;
        }
        JSONArray arr = new JSONArray(text);
        for (int i = 0; i < arr.length(); i++) {
            if (arr.get(i) instanceof JSONObject) {
                result.add((JSONObject) arr.get(i));
            }
        }
        return result;
    }

    private static void saveTokens(Context context, List<JSONObject> tokens) throws Exception {
        JSONArray arr = new JSONArray();
        for (JSONObject t : tokens) {
            arr.put(t);
        }
        writeTextAtomic(tokensFile(context), arr.toString());
    }

    private static List<JSONObject> readQueue(Context context) throws Exception {
        List<JSONObject> result = new ArrayList<JSONObject>();
        File file = queueFile(context);
        if (!file.isFile()) {
            return result;
        }
        String text = readText(file);
        if (text.trim().isEmpty()) {
            return result;
        }
        JSONArray arr = new JSONArray(text);
        for (int i = 0; i < arr.length(); i++) {
            if (arr.get(i) instanceof JSONObject) {
                result.add((JSONObject) arr.get(i));
            }
        }
        return result;
    }

    private static void saveQueue(Context context, List<JSONObject> queue) throws Exception {
        JSONArray arr = new JSONArray();
        for (JSONObject o : queue) {
            arr.put(o);
        }
        writeTextAtomic(queueFile(context), arr.toString());
    }

    private static JSONObject draftToJson(Draft d) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", strOrEmpty(d.id));
        o.put("actionClass", strOrEmpty(d.actionClass));
        o.put("targetId", strOrEmpty(d.targetId));
        o.put("diffHash", strOrEmpty(d.diffHash));
        o.put("summary", strOrEmpty(d.summary));
        o.put("payloadPath", strOrEmpty(d.payloadPath));
        o.put("createdAt", strOrEmpty(d.createdAt));
        o.put("reversible", d.reversible);
        return o;
    }

    private static Draft draftFromJson(JSONObject o) {
        Draft d = new Draft();
        d.id = o.optString("id", null);
        d.actionClass = o.optString("actionClass", null);
        d.targetId = o.optString("targetId", null);
        d.diffHash = o.optString("diffHash", null);
        d.summary = o.optString("summary", null);
        d.payloadPath = o.optString("payloadPath", null);
        d.createdAt = o.optString("createdAt", null);
        d.reversible = o.optBoolean("reversible", true);
        return d;
    }

    private static Draft findDraft(Context context, String draftId) throws Exception {
        for (JSONObject o : readQueue(context)) {
            if (draftId.equals(o.optString("id", null))) {
                return draftFromJson(o);
            }
        }
        return null;
    }

    private static void removeDraft(Context context, String draftId) throws Exception {
        List<JSONObject> queue = readQueue(context);
        List<JSONObject> kept = new ArrayList<JSONObject>();
        for (JSONObject o : queue) {
            if (!draftId.equals(o.optString("id", null))) {
                kept.add(o);
            }
        }
        saveQueue(context, kept);
    }

    private static String readPayload(Draft draft) throws Exception {
        if (draft == null || draft.payloadPath == null) {
            return null;
        }
        File f = new File(draft.payloadPath);
        if (!f.isFile()) {
            return null;
        }
        return readText(f);
    }

    private static void deletePayload(Draft draft) {
        if (draft != null && draft.payloadPath != null) {
            try {
                new File(draft.payloadPath).delete();
            } catch (Exception ignored) {
            }
        }
    }

    private static Decision queueDraft(Context context, String actionClass, String targetId,
            String diffHash, boolean reversible, boolean isSend, boolean isDelete,
            String summary, String payload) throws Exception {
        Draft existing = findDraftByTargetId(context, targetId);
        if (existing != null) {
            return updateDraft(context, existing, actionClass, targetId, diffHash,
                    summary, payload, reversible, isSend, isDelete);
        }
        File gateDir = gateDir(context);
        if (!gateDir.isDirectory() && !gateDir.mkdirs()) {
            throw new IOException("Could not create gate directory");
        }
        File draftsDir = new File(gateDir, "drafts");
        if (!draftsDir.isDirectory() && !draftsDir.mkdirs()) {
            throw new IOException("Could not create drafts directory");
        }
        String id = nextDraftId(context);
        File payloadFile = new File(draftsDir, id + ".payload");
        if (payload != null) {
            writeTextAtomic(payloadFile, payload);
        }
        Draft draft = new Draft();
        draft.id = id;
        draft.actionClass = actionClass;
        draft.targetId = targetId;
        draft.diffHash = diffHash;
        draft.summary = summary == null ? "" : summary;
        draft.payloadPath = payloadFile.getPath();
        draft.createdAt = String.valueOf(System.currentTimeMillis());
        draft.reversible = reversible;

        List<JSONObject> queue = readQueue(context);
        queue.add(draftToJson(draft));
        saveQueue(context, queue);

        appendAudit(context, draftQueuedEntry(actionClass, targetId, diffHash, draft, isSend, isDelete, "DRAFT_QUEUED"));
        notifyGateUser(context);
        return new Decision(false, id, "draft_and_queue: approval_token required");
    }

    private static Draft findDraftByTargetId(Context context, String targetId) throws Exception {
        for (JSONObject o : readQueue(context)) {
            Draft d = draftFromJson(o);
            if (Objects.equals(targetId, d.targetId)) {
                return d;
            }
        }
        return null;
    }

    private static String nextDraftId(Context context) throws Exception {
        while (true) {
            String candidate = "draft-" + System.currentTimeMillis() + "-"
                    + UUID.randomUUID().toString().substring(0, 8);
            if (!idExists(context, candidate)) {
                return candidate;
            }
        }
    }

    private static boolean idExists(Context context, String id) throws Exception {
        for (JSONObject o : readQueue(context)) {
            if (id.equals(o.optString("id", null))) {
                return true;
            }
        }
        return false;
    }

    private static Decision updateDraft(Context context, Draft draft, String actionClass, String targetId,
            String diffHash, String summary, String payload, boolean reversible,
            boolean isSend, boolean isDelete) throws Exception {
        if (draft.payloadPath != null) {
            new File(draft.payloadPath).delete();
        }
        if (payload != null) {
            File draftsDir = new File(gateDir(context), "drafts");
            File newPayloadFile = new File(draftsDir, draft.id + ".payload");
            writeTextAtomic(newPayloadFile, payload);
            draft.payloadPath = newPayloadFile.getPath();
        }
        draft.actionClass = actionClass;
        draft.targetId = targetId;
        draft.diffHash = diffHash;
        draft.summary = summary == null ? "" : summary;
        draft.createdAt = String.valueOf(System.currentTimeMillis());
        draft.reversible = reversible;

        List<JSONObject> queue = readQueue(context);
        for (int i = 0; i < queue.size(); i++) {
            if (draft.id.equals(queue.get(i).optString("id", null))) {
                queue.set(i, draftToJson(draft));
                break;
            }
        }
        saveQueue(context, queue);

        appendAudit(context, draftQueuedEntry(actionClass, targetId, diffHash, draft, isSend, isDelete, "DRAFT_UPDATED"));
        return new Decision(false, draft.id, "draft_and_queue: approval_token required");
    }

    private static JSONObject draftQueuedEntry(String actionClass, String targetId, String diffHash,
            Draft draft, boolean isSend, boolean isDelete, String decision) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", System.currentTimeMillis());
        o.put("decision", decision);
        o.put("actionClass", strOrEmpty(actionClass));
        o.put("targetId", strOrEmpty(targetId));
        o.put("diffHash", strOrEmpty(diffHash));
        o.put("draftId", strOrEmpty(draft.id));
        o.put("summary", strOrEmpty(draft.summary));
        JSONArray policies = new JSONArray();
        if (isSend) {
            policies.put(POLICY_NO_SEND_WITHOUT_APPROVAL);
        }
        if (isDelete) {
            policies.put(POLICY_NO_DELETE_WITHOUT_DIFF_ACK);
        }
        o.put("policies", policies);
        o.put("reversible", draft.reversible);
        return o;
    }

    private static JSONObject allowEntry(String actionClass, String targetId, String diffHash,
            boolean isSend, boolean isDelete) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", System.currentTimeMillis());
        o.put("decision", "ALLOW");
        o.put("actionClass", strOrEmpty(actionClass));
        o.put("targetId", strOrEmpty(targetId));
        o.put("diffHash", strOrEmpty(diffHash));
        JSONArray policies = new JSONArray();
        if (isSend) {
            policies.put(POLICY_NO_SEND_WITHOUT_APPROVAL);
        }
        if (isDelete) {
            policies.put(POLICY_NO_DELETE_WITHOUT_DIFF_ACK);
        }
        o.put("policies", policies);
        return o;
    }

    private static JSONObject approvedEntry(String draftId) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", System.currentTimeMillis());
        o.put("decision", "APPROVED_EXECUTED");
        o.put("draftId", strOrEmpty(draftId));
        return o;
    }

    private static JSONObject failedEntry(String draftId) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", System.currentTimeMillis());
        o.put("decision", "EXECUTION_FAILED");
        o.put("draftId", strOrEmpty(draftId));
        return o;
    }

    private static JSONObject deniedEntry(String draftId) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", System.currentTimeMillis());
        o.put("decision", "DENIED");
        o.put("draftId", strOrEmpty(draftId));
        return o;
    }

    private static List<String> readAuditLines(Context context) {
        List<String> lines = new ArrayList<String>();
        if (context == null) {
            return lines;
        }
        File file = auditFile(context);
        if (!file.isFile()) {
            return lines;
        }
        try {
            String text = readText(file);
            if (!text.trim().isEmpty()) {
                for (String line : text.split("\n")) {
                    if (!line.trim().isEmpty()) {
                        lines.add(line);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return lines;
    }

    private static void appendAudit(Context context, JSONObject entry) throws Exception {
        File file = auditFile(context);
        List<String> lines = readAuditLines(context);
        lines.add(entry.toString());
        if (lines.size() > MAX_AUDIT_LINES) {
            int excess = lines.size() - MAX_AUDIT_LINES;
            List<String> trimmed = new ArrayList<String>();
            for (int i = excess; i < lines.size(); i++) {
                trimmed.add(lines.get(i));
            }
            lines = trimmed;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        writeTextAtomic(file, sb.toString());
    }

    private static void notifyGateUser(Context context) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
            if (ch == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "AION Evolution gate", NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = new Intent(context, MainActivity.class);
            open.putExtra(SHOW_GATE_EXTRA, true);
            PendingIntent pi = PendingIntent.getActivity(context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("AION Evolution: action needs approval")
                    .setContentText("An action was queued for approval.")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIFICATION_ID, notification);
        } catch (Exception ignored) {
        }
    }

    private static String strOrEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String readText(File file) throws Exception {
        InputStream in = new FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static void writeTextAtomic(File file, String text) throws Exception {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent == null) {
            parent = file.getParentFile();
        }
        if (parent == null) {
            throw new IOException("No parent directory for " + file);
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            if (!tmp.renameTo(file)) {
                throw new IOException("Could not move " + tmp + " to " + file);
            }
        }
    }
}
