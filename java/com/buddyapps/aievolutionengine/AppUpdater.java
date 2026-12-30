package com.buddyapps.aievolutionengine;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Optional in-app update support: fetches the latest APK manifest from the
 * public release repository and installs it via the framework PackageInstaller.
 */
public final class AppUpdater {
    public static final String LATEST_URL = "https://raw.githubusercontent.com/Herakles5/AION-Evolution-Android/main/dist/latest.json";
    public static final String RAW_BASE = "https://raw.githubusercontent.com/Herakles5/AION-Evolution-Android/main/";
    public static final String APK_MIME = "application/vnd.android.package-archive";

    private static final String USER_AGENT = "AION-Evolution-Android";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final String UPDATE_SCHEMA = "aion.apk.update.v1";

    public static final class UpdateInfo {
        public int versionCode;
        public String versionName;
        public String apkName;
        public String path;
        public String sha256;
        public String url;
    }

    private AppUpdater() {
    }

    public static int installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    public static UpdateInfo check(Context context) throws Exception {
        String json = httpGetText(LATEST_URL);
        JSONObject root = new JSONObject(json);
        if (root.has("schema") && !UPDATE_SCHEMA.equals(root.optString("schema"))) {
            return null;
        }
        int versionCode = root.optInt("versionCode", Integer.MIN_VALUE);
        if (versionCode <= installedVersionCode(context)) {
            return null;
        }
        UpdateInfo info = new UpdateInfo();
        info.versionCode = versionCode;
        info.versionName = root.optString("versionName", null);
        info.apkName = root.optString("apk", null);
        info.path = root.optString("path", null);
        info.sha256 = root.optString("sha256", null);
        if ((info.apkName == null || info.apkName.trim().isEmpty())
                && (info.path == null || info.path.trim().isEmpty())) {
            return null;
        }
        if (info.apkName == null || info.apkName.trim().isEmpty()) {
            info.apkName = new File(info.path).getName();
        }
        if (info.path == null || info.path.trim().isEmpty()) {
            info.path = "dist/" + info.apkName;
        }
        info.url = RAW_BASE + info.path;
        return info;
    }

    public static File download(Context context, UpdateInfo info, ModelInstaller.Progress progress) throws Exception {
        File dir = new File(context.getFilesDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Could not create updates directory.");
        }
        File dest = new File(dir, info.apkName);
        File part = new File(dir, info.apkName + ".part");
        if (part.exists()) {
            part.delete();
        }

        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(info.url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int status = connection.getResponseCode();
            if (status != 200) {
                throw new IOException("Download failed: HTTP " + status);
            }
            InputStream raw = connection.getInputStream();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            FileOutputStream out = new FileOutputStream(part);
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0;
            long totalBytes = connection.getContentLength();
            if (totalBytes < 0) {
                totalBytes = -1;
            }
            try {
                int n;
                while ((n = raw.read(buffer)) != -1) {
                    if (progress != null && progress.isCancelled()) {
                        throw new IOException("Download cancelled.");
                    }
                    out.write(buffer, 0, n);
                    digest.update(buffer, 0, n);
                    total += n;
                    if (progress != null) {
                        progress.onProgress(total, totalBytes > 0 ? totalBytes : total);
                    }
                }
            } finally {
                out.close();
                raw.close();
            }

            String actual = toHexString(digest.digest());
            if (info.sha256 == null || !info.sha256.trim().equalsIgnoreCase(actual)) {
                throw new IOException("APK checksum mismatch");
            }
            dest.delete();
            if (!part.renameTo(dest)) {
                throw new IOException("Could not finalize update file.");
            }
        } catch (Exception e) {
            part.delete();
            throw e;
        }
        return dest;
    }

    public static boolean verify(UpdateInfo info, File apk) {
        if (info == null || apk == null || !apk.exists()) {
            return false;
        }
        if (info.sha256 == null || info.sha256.trim().isEmpty()) {
            return false;
        }
        try {
            return info.sha256.trim().equalsIgnoreCase(sha256Of(apk));
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256Of(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                digest.update(buffer, 0, n);
            }
        }
        return toHexString(digest.digest());
    }

    public static boolean canInstall(Context context) {
        return context.getPackageManager().canRequestPackageInstalls();
    }

    public static Intent unknownSourcesIntent(Context context) {
        return new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName()));
    }

    public static void install(Context context, File apk) throws Exception {
        PackageManager pm = context.getPackageManager();
        PackageInstaller pi = pm.getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        int sessionId = pi.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = pi.openSession(sessionId);
            OutputStream out = session.openWrite("update", 0, apk.length());
            try {
                InputStream in = new FileInputStream(apk);
                try {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n);
                    }
                } finally {
                    in.close();
                }
            } finally {
                session.fsync(out);
                out.close();
            }
            PendingIntent pending = PendingIntent.getBroadcast(context, sessionId,
                    new Intent(context, UpdateInstallReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pending.getIntentSender());
        } catch (Exception e) {
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignored) {
                    // Session may already be closed.
                }
            }
            try {
                pi.abandonSession(sessionId);
            } catch (IllegalStateException ignored) {
                // Session already closed/abandoned.
            }
            throw e;
        }
    }

    private static String httpGetText(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        int status = connection.getResponseCode();
        if (status != 200) {
            throw new IOException("Request failed: HTTP " + status);
        }
        InputStream raw = connection.getInputStream();
        try {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = raw.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
            }
            return new String(buffer.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            raw.close();
        }
    }

    private static String toHexString(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
