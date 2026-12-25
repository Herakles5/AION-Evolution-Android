package com.buddyapps.aievolutionengine;

import android.content.Context;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Local loopback bridge for the Way 3 knowledge sync. Serves the exported packets
 * from knowledge_hub/android_outbox/ on http://127.0.0.1:8099/ so the Android-side
 * sync script can fetch them without adb or broad storage permissions.
 * Loopback only; never exposed to the network.
 *
 *   GET /health
 *   GET /knowledge_hub/android_outbox/           -> JSON array of packet file names
 *   GET /knowledge_hub/android_outbox/<name>.json -> packet JSON
 */
public final class KnowledgeHubServer {
    public static final int PORT = 8099;
    private static final String PREFIX = "/knowledge_hub/android_outbox";

    private static volatile boolean started = false;
    private static volatile File outbox;

    private KnowledgeHubServer() {
    }

    public static synchronized void start(Context context) {
        if (started || context == null) {
            return;
        }
        try {
            final Context app = context.getApplicationContext();
            outbox = KnowledgeExchange.outboxDir(app);
            started = true;
            Thread thread = new Thread(() -> serve(app), "aion-knowledge-hub");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable ignored) {
        }
    }

    private static void serve(Context app) {
        ServerSocket server = null;
        try {
            server = new ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"));
            while (true) {
                Socket client = server.accept();
                try {
                    handle(client);
                } catch (Throwable ignored) {
                } finally {
                    try {
                        client.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
            // Port busy or socket closed
        } finally {
            if (server != null) {
                try {
                    server.close();
                } catch (Throwable ignored) {
                }
            }
            started = false;
        }
    }

    private static void handle(Socket client) throws Exception {
        client.setSoTimeout(3000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                client.getInputStream(), StandardCharsets.UTF_8));
        String requestLine = reader.readLine();
        if (requestLine == null) {
            return;
        }
        // Drain headers
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            // ignore
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            send(client, 400, "text/plain; charset=utf-8", "bad request".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String path = parts[1];
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }

        if ("/health".equals(path)) {
            send(client, 200, "text/plain; charset=utf-8", "ok".getBytes(StandardCharsets.UTF_8));
            return;
        }

        File dir = outbox;
        if (dir == null) {
            send(client, 503, "text/plain; charset=utf-8", "no outbox".getBytes(StandardCharsets.UTF_8));
            return;
        }

        // Normalize trailing slash
        String normalized = path.endsWith("/") && path.length() > 1
                ? path.substring(0, path.length() - 1) : path;

        if (PREFIX.equals(normalized)) {
            List<String> names = new ArrayList<>();
            File[] files = dir.listFiles();
            if (files != null) {
                Arrays.sort(files);
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(".json")) {
                        names.add(f.getName());
                    }
                }
            }
            JSONArray arr = new JSONArray();
            for (String name : names) {
                arr.put(name);
            }
            send(client, 200, "application/json; charset=utf-8",
                    arr.toString().getBytes(StandardCharsets.UTF_8));
            return;
        }

        if (normalized.startsWith(PREFIX + "/")) {
            String name = normalized.substring(PREFIX.length() + 1);
            if (name.isEmpty() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                    || name.contains("..") || !name.toLowerCase(Locale.US).endsWith(".json")) {
                send(client, 404, "text/plain; charset=utf-8", "not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            File packet = new File(dir, name);
            if (!packet.isFile()) {
                send(client, 404, "text/plain; charset=utf-8", "not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            byte[] data = new byte[(int) packet.length()];
            try (FileInputStream in = new FileInputStream(packet)) {
                int off = 0;
                while (off < data.length) {
                    int r = in.read(data, off, data.length - off);
                    if (r < 0) break;
                    off += r;
                }
            }
            send(client, 200, "application/json; charset=utf-8", data);
            return;
        }

        send(client, 404, "text/plain; charset=utf-8", "not found".getBytes(StandardCharsets.UTF_8));
    }

    private static void send(Socket client, int status, String contentType, byte[] body) {
        try {
            OutputStream out = client.getOutputStream();
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 ").append(status).append(status == 200 ? " OK" : " Error").append("\r\n");
            head.append("Content-Type: ").append(contentType).append("\r\n");
            head.append("Content-Length: ").append(body.length).append("\r\n");
            head.append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.UTF_8));
            out.write(body);
            out.flush();
        } catch (Throwable ignored) {
        }
    }
}
