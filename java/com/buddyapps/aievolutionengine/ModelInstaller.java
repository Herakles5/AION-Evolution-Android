package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.StatFs;
import android.provider.OpenableColumns;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Installs the local GGUF model file into the app's private external files dir.
 * Supports importing a .gguf picked via SAF (e.g. copied from another phone's
 * SD card) or downloading the official Qwen3.5-2B-Q4_0 GGUF from Hugging Face.
 */
public class ModelInstaller {
    public interface Progress {
        void onProgress(long doneBytes, long totalBytes);
        boolean isCancelled();
    }

    public static final long MIN_MODEL_BYTES = 1_000_000_000L;

    private static boolean isPlausibleModelSize(long len) {
        return len >= MIN_MODEL_BYTES
                && (len == LocalServer.MODEL_BYTES || len >= 1_180_000_000L);
    }

    /** Returns null when a plausible GGUF model is present, otherwise a short reason. */
    public static String checkInstalled(Context context) {
        File model = LocalServer.modelFile(context);
        if (!model.isFile()) {
            return "not installed";
        }
        long len = model.length();
        if (!isPlausibleModelSize(len)) {
            return "incomplete (" + (len / (1024 * 1024)) + " MB)";
        }
        if (!hasGgufMagic(model)) {
            return "invalid file (no GGUF header)";
        }
        return null;
    }

    public static String importFromUri(Context context, Uri uri, Progress progress) {
        if (uri == null) {
            return "No file selected.";
        }
        File dest = LocalServer.modelFile(context);
        File dir = dest.getParentFile();
        if (dir == null) {
            return "Model directory unavailable.";
        }
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();

        long expectedSize = querySize(context, uri);
        long neededBytes = expectedSize > 0 ? expectedSize : LocalServer.MODEL_BYTES;
        String spaceError = checkFreeSpace(dir, neededBytes);
        if (spaceError != null) {
            return spaceError;
        }

        File part = new File(dir, LocalServer.MODEL_NAME + ".part");
        if (part.exists()) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }

        InputStream raw = null;
        FileOutputStream out = null;
        try {
            raw = context.getContentResolver().openInputStream(uri);
            if (raw == null) {
                return "Could not open selected file.";
            }
            BufferedInputStream in = new BufferedInputStream(raw, 64 * 1024);
            in.mark(16);
            byte[] header = new byte[4];
            int readFirst = readFully(in, header, 0, 4);
            if (readFirst < 4 || header[0] != 'G' || header[1] != 'G'
                    || header[2] != 'U' || header[3] != 'F') {
                return "Selected file is not a valid GGUF model (missing GGUF header).";
            }
            in.reset();

            out = new FileOutputStream(part);
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int n;
            long lastReport = 0;
            while ((n = in.read(buffer)) != -1) {
                if (progress != null && progress.isCancelled()) {
                    closeQuietly(out);
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    return "Import cancelled.";
                }
                out.write(buffer, 0, n);
                total += n;
                if (progress != null && total - lastReport >= 32L * 1024 * 1024) {
                    lastReport = total;
                    progress.onProgress(total, expectedSize > 0 ? expectedSize : total);
                }
            }
            out.getFD().sync();
            closeQuietly(out);
            out = null;
            closeQuietly(in);

            if (expectedSize > 0 && total != expectedSize) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return "Incomplete copy (" + (total / (1024 * 1024)) + " of "
                        + (expectedSize / (1024 * 1024)) + " MB).";
            }
            if (!isPlausibleModelSize(total)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return "File size looks incomplete (" + (total / (1024 * 1024))
                        + " MB) – expected ~1158 MB Qwen3.5-2B GGUF model.";
            }
            return moveIntoPlace(part, dest, progress);
        } catch (Exception e) {
            closeQuietly(out);
            closeQuietly(raw);
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            return "Import failed: " + safeMsg(e);
        } finally {
            closeQuietly(out);
            closeQuietly(raw);
        }
    }

    public static String download(Context context, Progress progress) {
        File dest = LocalServer.modelFile(context);
        File dir = dest.getParentFile();
        if (dir == null) {
            return "Model directory unavailable.";
        }
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();

        String spaceError = checkFreeSpace(dir, LocalServer.MODEL_BYTES);
        if (spaceError != null) {
            return spaceError;
        }

        File part = new File(dir, LocalServer.MODEL_NAME + ".part");
        if (part.exists()) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }

        HttpURLConnection connection = null;
        InputStream raw = null;
        FileOutputStream out = null;
        try {
            String currentUrl = LocalServer.MODEL_URL;
            for (int hop = 0; hop <= 6; hop++) {
                connection = (HttpURLConnection) new URL(currentUrl).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "AION-Evolution-Android");
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    connection = null;
                    if (location == null || location.isEmpty()) {
                        return "Download redirect without target URL (HTTP " + status + ").";
                    }
                    currentUrl = new URL(new URL(currentUrl), location).toString();
                    continue;
                }
                if (status != 200) {
                    return "Download failed: HTTP " + status + " from model server.";
                }
                break;
            }
            if (connection == null) {
                return "Download failed: too many redirects.";
            }

            long totalExpected = connection.getHeaderFieldLong("Content-Length", LocalServer.MODEL_BYTES);
            if (totalExpected <= 0) {
                totalExpected = LocalServer.MODEL_BYTES;
            }
            raw = new BufferedInputStream(connection.getInputStream(), 64 * 1024);
            out = new FileOutputStream(part);
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int n;
            long lastReport = 0;
            while ((n = raw.read(buffer)) != -1) {
                if (progress != null && progress.isCancelled()) {
                    closeQuietly(out);
                    closeQuietly(raw);
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    return "Download cancelled.";
                }
                out.write(buffer, 0, n);
                total += n;
                if (progress != null && total - lastReport >= 32L * 1024 * 1024) {
                    lastReport = total;
                    progress.onProgress(total, totalExpected);
                }
            }
            out.getFD().sync();
            closeQuietly(out);
            out = null;
            closeQuietly(raw);

            if (total != totalExpected && total != LocalServer.MODEL_BYTES) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return "Incomplete download (" + (total / (1024 * 1024)) + " of "
                        + (totalExpected / (1024 * 1024)) + " MB) – please retry on stable Wi-Fi.";
            }
            if (total < MIN_MODEL_BYTES || !hasGgufMagic(part)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return "Downloaded file is not a valid GGUF model – please retry.";
            }
            return moveIntoPlace(part, dest, progress);
        } catch (Exception e) {
            closeQuietly(out);
            closeQuietly(raw);
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            return "Download failed: " + safeMsg(e);
        } finally {
            closeQuietly(out);
            closeQuietly(raw);
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String moveIntoPlace(File part, File dest, Progress progress) {
        try {
            // Atomic rename: running llama-server keeps its open inode; LocalServer
            // notices the size change on next ensureRunning and reloads cleanly.
            Files.move(part.toPath(), dest.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception first) {
            try {
                Files.move(part.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception second) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return "Could not finalize model file: " + safeMsg(second);
            }
        }
        if (progress != null) {
            long len = dest.length();
            progress.onProgress(len, len);
        }
        return null;
    }

    private static String checkFreeSpace(File dir, long neededBytes) {
        try {
            StatFs stat = new StatFs(dir.getAbsolutePath());
            long free = stat.getAvailableBytes();
            long margin = 64L * 1024 * 1024;
            if (free < neededBytes + margin) {
                return "Not enough free storage on internal app storage: need ~"
                        + ((neededBytes + margin) / (1024 * 1024)) + " MB, only "
                        + (free / (1024 * 1024)) + " MB free.";
            }
        } catch (Exception ignored) {
            // StatFs can fail on unusual mounts; let file write report real errors.
        }
        return null;
    }

    private static long querySize(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.SIZE},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return -1L;
    }

    private static boolean hasGgufMagic(File file) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] h = new byte[4];
            int r = readFully(in, h, 0, 4);
            return r == 4 && h[0] == 'G' && h[1] == 'G' && h[2] == 'U' && h[3] == 'F';
        } catch (Exception e) {
            return false;
        } finally {
            closeQuietly(in);
        }
    }

    private static int readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int r = in.read(buf, off + total, len - total);
            if (r < 0) {
                break;
            }
            total += r;
        }
        return total;
    }

    private static String safeMsg(Exception e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? String.valueOf(e) : m;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}
