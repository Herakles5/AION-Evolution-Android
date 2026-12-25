package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Android port of the CosmOS earthquake_monitor.py: fetches the live USGS and
 * EMSC seismic feeds plus the NOAA planetary K-index, detects new M5.0+
 * earthquakes and resonance impacts, and enqueues English alert posts for X
 * and Facebook. Like on the desktop, posts are only written to queue files
 * (x_post_queue.json / fb_post_queue.json) - no direct API posting and no
 * stored account tokens. Evolution status and rule reports can be enqueued the
 * same way via queueEvolutionReport().
 */
public final class EarthquakeMonitor {
    private static final String TAG = "AionEvolution";

    private static final String PREFS = "aion_earthquake";
    private static final String KEY_ENABLED = "enabled";

    private static final String USGS_URL =
            "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/all_day.geojson";
    private static final String EMSC_URL =
            "https://www.seismicportal.eu/fdsnws/event/1/query?format=json&minmag=5.0&limit=50";
    private static final String NOAA_KP_URL =
            "https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json";
    private static final String APP_URL = "https://herakles5.github.io/earthquake-app/";

    private static final double MIN_MAG = 5.0;
    private static final long DAY_MS = 86400000L;
    private static final long RESONANCE_REALERT_SECONDS = 21600L; // 6 h

    private EarthquakeMonitor() {
    }

    private static final class Quake {
        String id;
        double mag;
        String place;
        double lon;
        double lat;
        double depth;
        long time; // epoch milliseconds
        String source;
    }

    private static final class Resonance {
        double kp = 1.0;
        double charge = 1.0;
        String impact = "Normal";
        String timeTag = "";
    }

    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Runs one monitor check. Must be called from a background thread. */
    public static void runCheck(Context context) {
        Context app = context.getApplicationContext();
        if (!isEnabled(app)) {
            return;
        }
        try {
            check(app);
        } catch (Exception e) {
            Log.e(TAG, "Earthquake check failed: " + e);
        }
    }

    private static void check(Context app) throws Exception {
        Resonance sr = fetchResonance();
        Log.i(TAG, "Resonance status: Kp=" + sr.kp + ", charge=" + sr.charge + ", impact=" + sr.impact);

        // 1. Critical resonance alert on transition into an elevated state.
        File resFile = new File(app.getFilesDir(), "earthquake_resonance_state.json");
        JSONObject resState = readJsonObject(resFile);
        String lastImpact = resState.optString("last_impact", "Normal");
        long lastAlert = resState.optLong("last_alert_time", 0L);
        long nowSeconds = System.currentTimeMillis() / 1000L;
        if (isElevated(sr.impact)
                && ("Normal".equals(lastImpact) || nowSeconds - lastAlert > RESONANCE_REALERT_SECONDS)) {
            pushToQueue(new File(app.getFilesDir(), "x_post_queue.json"), resonanceItem("ResonanceAlert",
                    formatResonanceAlertX(sr), nowSeconds));
            pushToQueue(new File(app.getFilesDir(), "fb_post_queue.json"), resonanceItem("ResonanceAlert",
                    formatResonanceAlertFB(sr), nowSeconds));
            resState.put("last_alert_time", nowSeconds);
            Log.i(TAG, "Triggering CRITICAL RESONANCE ALERT: " + sr.impact);
        }
        resState.put("last_impact", sr.impact);
        writeJson(resFile, resState);

        // 2. New M5.0+ earthquakes.
        Set<String> posted = loadPostedIds(app);
        List<Quake> quakes = fetchEarthquakes();
        Log.i(TAG, "Detected M5.0+ earthquakes in the last 24h: " + quakes.size());
        List<Quake> unposted = new ArrayList<>();
        for (Quake q : quakes) {
            if (!posted.contains(q.id)) {
                unposted.add(q);
            }
        }
        // On first start only enqueue the latest quake to avoid spam.
        if (posted.isEmpty() && unposted.size() > 1) {
            for (int i = 1; i < unposted.size(); i++) {
                posted.add(unposted.get(i).id);
            }
            unposted = new ArrayList<>(unposted.subList(0, 1));
        }
        for (Quake q : unposted) {
            Log.i(TAG, "New M5.0+ earthquake: M" + q.mag + " - " + q.place + " (" + q.id + ")");
            long created = System.currentTimeMillis() / 1000L;
            pushToQueue(new File(app.getFilesDir(), "x_post_queue.json"), earthquakeItem(
                    "EarthquakeAlert", q.id, formatEarthquakePostX(q, sr), created));
            pushToQueue(new File(app.getFilesDir(), "fb_post_queue.json"), earthquakeItem(
                    "EarthquakeAlert", q.id, formatEarthquakePostFB(q, sr), created));
            posted.add(q.id);
        }
        savePostedIds(app, posted);
    }

    /**
     * Enqueues an English evolution status/rule report for X and Facebook.
     * Safe to call with an empty newRules list for a plain status report.
     */
    public static void queueEvolutionReport(Context context, AionEngine engine,
                                            List<String> newRules, int genBefore, int genAfter,
                                            int crystallizedDelta) {
        Context app = context.getApplicationContext();
        if (!isEnabled(app) || engine == null) {
            return;
        }
        try {
            StringBuilder full = new StringBuilder();
            full.append("AION EVOLUTION STATUS REPORT\n");
            full.append("Generation: ").append(genBefore).append(" -> ").append(genAfter).append('\n');
            full.append("Rules: ").append(engine.getLearnedRules().size()).append('\n');
            if (newRules == null || newRules.isEmpty()) {
                full.append("New rules: none\n");
            } else {
                full.append("New rules:\n");
                for (String rule : newRules) {
                    full.append("- ").append(oneLine(rule)).append('\n');
                }
            }
            if (crystallizedDelta > 0) {
                full.append("Crystallized knowledge: +").append(crystallizedDelta).append('\n');
            }
            full.append("---\n").append(engine.getStatus());

            String xMessage = full.toString();
            if (xMessage.length() > 280) {
                xMessage = xMessage.substring(0, 277) + "...";
            }
            long created = System.currentTimeMillis() / 1000L;
            pushToQueue(new File(app.getFilesDir(), "x_post_queue.json"),
                    evolutionItem(xMessage, created));
            pushToQueue(new File(app.getFilesDir(), "fb_post_queue.json"),
                    evolutionItem(full.toString(), created));
            Log.i(TAG, "Evolution status report enqueued (Gen " + genAfter + ")");
        } catch (Exception e) {
            Log.e(TAG, "Could not enqueue evolution report: " + e);
        }
    }

    // ---------- fetching ----------

    private static Resonance fetchResonance() {
        Resonance sr = new Resonance();
        try {
            String text = fetchJson(NOAA_KP_URL);
            JSONArray rows = new JSONArray(text);
            if (rows.length() > 0) {
                Object last = rows.opt(rows.length() - 1);
                if (last instanceof JSONArray) {
                    JSONArray entry = (JSONArray) last;
                    sr.timeTag = entry.optString(0, "");
                    sr.kp = entry.optDouble(1, 1.0);
                } else if (last instanceof JSONObject) {
                    JSONObject entry = (JSONObject) last;
                    sr.timeTag = entry.optString("time_tag", "");
                    sr.kp = entry.optDouble("Kp", 1.0);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Notice fetching NOAA K-index: " + e);
        }
        double kp = sr.kp;
        if (kp <= 3.0) {
            sr.charge = 0.79 + (kp / 3.0) * 0.21;
        } else if (kp <= 5.0) {
            sr.charge = 1.0 + ((kp - 3.0) / 2.0) * 0.37;
        } else {
            sr.charge = 1.37 + ((kp - 5.0) / 4.0) * 0.63;
        }
        if (sr.charge > 1.5) {
            sr.impact = "High Tension";
        } else if (sr.charge > 1.1) {
            sr.impact = "Elevated";
        } else {
            sr.impact = "Normal";
        }
        return sr;
    }

    private static List<Quake> fetchEarthquakes() {
        List<Quake> raw = new ArrayList<>();

        // 1. USGS GeoJSON feed (all_day)
        try {
            JSONObject root = new JSONObject(fetchJson(USGS_URL));
            JSONArray features = root.optJSONArray("features");
            if (features != null) {
                for (int i = 0; i < features.length(); i++) {
                    JSONObject f = features.optJSONObject(i);
                    if (f == null) {
                        continue;
                    }
                    JSONObject p = f.optJSONObject("properties");
                    if (p == null || !p.has("mag") || p.isNull("mag")) {
                        continue;
                    }
                    double mag = p.getDouble("mag");
                    if (mag < MIN_MAG) {
                        continue;
                    }
                    Quake q = new Quake();
                    q.id = f.optString("id", "usgs-" + i);
                    q.mag = mag;
                    q.place = p.optString("place", "Unknown region");
                    q.source = "USGS";
                    q.time = p.optLong("time", System.currentTimeMillis());
                    fillCoordinates(f, q, p.optDouble("depth", 0.0));
                    raw.add(q);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "USGS fetch failed: " + e);
        }

        // 2. EMSC FDSNWS
        try {
            JSONObject root = new JSONObject(fetchJson(EMSC_URL));
            JSONArray features = root.optJSONArray("features");
            if (features != null) {
                for (int i = 0; i < features.length(); i++) {
                    JSONObject f = features.optJSONObject(i);
                    if (f == null) {
                        continue;
                    }
                    JSONObject p = f.optJSONObject("properties");
                    if (p == null || !p.has("mag") || p.isNull("mag")) {
                        continue;
                    }
                    double mag = p.getDouble("mag");
                    if (mag < MIN_MAG) {
                        continue;
                    }
                    Quake q = new Quake();
                    q.id = p.optString("unid", f.optString("id", "emsc-" + i));
                    q.mag = mag;
                    q.place = p.optString("flynn_region", "EMSC region");
                    q.source = "EMSC";
                    q.time = parseIsoTime(p.optString("time", ""));
                    fillCoordinates(f, q, p.optDouble("depth", 0.0));
                    raw.add(q);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "EMSC fetch failed: " + e);
        }

        Collections.sort(raw, new Comparator<Quake>() {
            @Override
            public int compare(Quake a, Quake b) {
                return Long.compare(b.time, a.time); // newest first
            }
        });

        // Deduplicate by time and distance (< 5 min and < 2 degrees).
        List<Quake> deduped = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Quake q : raw) {
            boolean duplicate = false;
            for (Quake d : deduped) {
                long timeDiff = Math.abs(q.time - d.time);
                double coordDiff = Math.sqrt((q.lat - d.lat) * (q.lat - d.lat)
                        + (q.lon - d.lon) * (q.lon - d.lon));
                if (timeDiff < 300000L && coordDiff < 2.0) {
                    duplicate = true;
                    if (q.mag > d.mag) {
                        d.mag = q.mag;
                    }
                    break;
                }
            }
            if (!duplicate && now - q.time < DAY_MS) {
                deduped.add(q);
            }
        }
        return deduped;
    }

    private static void fillCoordinates(JSONObject feature, Quake q, double depthFallback) {
        JSONObject geometry = feature.optJSONObject("geometry");
        JSONArray coords = geometry != null ? geometry.optJSONArray("coordinates") : null;
        if (coords != null && coords.length() >= 2) {
            q.lon = coords.optDouble(0, 0.0);
            q.lat = coords.optDouble(1, 0.0);
            q.depth = coords.length() > 2 ? coords.optDouble(2, depthFallback) : depthFallback;
        } else {
            q.depth = depthFallback;
        }
    }

    private static long parseIsoTime(String iso) {
        if (iso == null || iso.isEmpty()) {
            return System.currentTimeMillis();
        }
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"};
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                return format.parse(iso).getTime();
            } catch (Exception ignored) {
            }
        }
        return System.currentTimeMillis();
    }

    private static String fetchJson(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestProperty("User-Agent", "AION-Earthquake-Monitor/1.0");
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(12000);
        conn.setRequestMethod("GET");
        try {
            InputStream in = conn.getResponseCode() >= 400
                    ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) {
                throw new Exception("HTTP " + conn.getResponseCode());
            }
            StringBuilder text = new StringBuilder();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                text.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
            }
            in.close();
            return text.toString();
        } finally {
            conn.disconnect();
        }
    }

    // ---------- post formatting (English) ----------

    private static String formatEarthquakePostX(Quake q, Resonance sr) {
        boolean elevated = isElevated(sr.impact);
        String header = (q.mag >= 6.5 || elevated) ? "CRITICAL SEISMIC ALERT" : "SEISMIC ALERT";
        String place = q.place.length() > 40 ? q.place.substring(0, 37) + "..." : q.place;
        String time = utcTime(q.time, "HH:mm");
        String warn = elevated
                ? "\nCRITICAL WARNING: Resonance " + sr.impact.toUpperCase(Locale.US)
                + " (" + fmt(sr.charge, 2) + "x)!"
                : "";
        String msg = header + " [M" + fmt(q.mag, 1) + "]\n"
                + "Location: " + place + "\n"
                + "Depth: " + fmt(q.depth, 1) + "km | " + time + " UTC\n"
                + "Resonance Impact: " + sr.impact + " (Kp: " + fmt(sr.kp, 1) + ")" + warn + "\n"
                + "Live: " + APP_URL + "\n"
                + "#Earthquake #CosmOS";
        if (msg.length() > 280) {
            msg = header + " [M" + fmt(q.mag, 1) + "]\n"
                    + "Location: " + place + "\n"
                    + "Depth: " + fmt(q.depth, 1) + "km | " + time + " UTC\n"
                    + "Impact: " + sr.impact + warn + "\n"
                    + APP_URL + "\n#Earthquake";
        }
        return msg.length() > 280 ? msg.substring(0, 280) : msg;
    }

    private static String formatEarthquakePostFB(Quake q, Resonance sr) {
        boolean elevated = isElevated(sr.impact);
        StringBuilder warn = new StringBuilder();
        if (elevated) {
            warn.append("CRITICAL RESONANCE WARNING (GAIA MATRIX)\n")
                    .append("Current resonance impact is: ").append(sr.impact.toUpperCase(Locale.US)).append("!\n")
                    .append("Gaia Charge Multiplier: ").append(fmt(sr.charge, 2)).append("x (Kp-index: ")
                    .append(fmt(sr.kp, 2)).append(").\n")
                    .append("Elevated electromagnetic field stress and geomagnetic disturbances in the\n")
                    .append("Schumann resonance cavity statistically accelerate tectonic discharge!\n\n");
        }
        return "SEISMIC EMERGENCY REPORT [M" + fmt(q.mag, 1) + "] - CosmOS Earthquake Monitor\n"
                + "----------------------------------------------------------\n\n"
                + "Region: " + q.place + "\n"
                + "Magnitude: M" + fmt(q.mag, 1) + " (" + q.source + ")\n"
                + "Hypocenter depth: " + fmt(q.depth, 1) + " km\n"
                + "Time: " + utcTime(q.time, "dd.MM.yyyy HH:mm") + " UTC\n"
                + "Coordinates: " + fmt(q.lat, 2) + " lat, " + fmt(q.lon, 2) + " lon\n\n"
                + "GEOPHYSICAL STATUS:\n"
                + "- Schumann resonance / Gaia Charge: " + fmt(sr.charge, 2) + "x\n"
                + "- Geomagnetic Kp-index: " + fmt(sr.kp, 2) + "\n"
                + "- Resonance impact: " + sr.impact + "\n\n"
                + warn
                + "Live tracking, 3D Gaia Matrix and rhythm patterns:\n"
                + APP_URL + "\n\n"
                + "#Earthquake #SeismicAlert #EarthquakeApp #GaiaMatrix #SchumannResonance #CosmOS #AionNEXUS";
    }

    private static String formatResonanceAlertX(Resonance sr) {
        String msg = "CRITICAL RESONANCE WARNING\n"
                + "Schumann / Space Weather impact: " + sr.impact.toUpperCase(Locale.US) + "\n"
                + "Gaia Charge Multiplier: " + fmt(sr.charge, 2) + "x | Kp: " + fmt(sr.kp, 2) + "\n"
                + "Elevated geomagnetic field stress detected. Increased risk of tectonic\n"
                + "discharge (M5.0+)!\n"
                + "Live monitor: " + APP_URL + "\n"
                + "#SchumannResonance #GaiaMatrix #CosmOS";
        return msg.length() > 280 ? msg.substring(0, 280) : msg;
    }

    private static String formatResonanceAlertFB(Resonance sr) {
        return "CRITICAL RESONANCE WARNING (NOAA SWPC & GAIA MATRIX)\n"
                + "----------------------------------------------------------\n\n"
                + "The geomagnetic resonance impact of the Earth has just reached an elevated level:\n\n"
                + "Status: " + sr.impact.toUpperCase(Locale.US) + "\n"
                + "Gaia Charge Multiplier: " + fmt(sr.charge, 2) + "x\n"
                + "Kp-index (Planetary K): " + fmt(sr.kp, 2) + "\n\n"
                + "SCIENTIFIC BACKGROUND:\n"
                + "When the Earth's electromagnetic field and the Schumann resonance cavity are\n"
                + "disturbed, intense energetic stress builds up. In the Gaia Matrix rhythm model,\n"
                + "the multiplier of " + fmt(sr.charge, 2) + "x accelerates the probability of\n"
                + "significant quakes (M5.0 - M9.0+) worldwide.\n\n"
                + "Follow live real-time data and tectonic activity curves at:\n"
                + APP_URL + "\n\n"
                + "#SchumannResonance #GaiaMatrix #SpaceWeather #GeomagneticStorm #EarthquakeApp #CosmOS #AionNEXUS";
    }

    // ---------- queues and state files ----------

    private static JSONObject earthquakeItem(String type, String quakeId, String message, long created) throws Exception {
        JSONObject item = new JSONObject();
        item.put("type", type);
        item.put("quake_id", quakeId);
        item.put("message", message);
        item.put("created_at", created);
        return item;
    }

    private static JSONObject resonanceItem(String type, String message, long created) throws Exception {
        JSONObject item = new JSONObject();
        item.put("type", type);
        item.put("message", message);
        item.put("created_at", created);
        return item;
    }

    private static JSONObject evolutionItem(String message, long created) throws Exception {
        JSONObject item = new JSONObject();
        item.put("type", "EvolutionReport");
        item.put("message", message);
        item.put("created_at", created);
        return item;
    }

    /** Urgent alerts get absolute priority: insert at the head of the queue. */
    private static synchronized void pushToQueue(File queueFile, JSONObject item) {
        try {
            JSONArray queue = new JSONArray();
            if (queueFile.isFile()) {
                String text = readText(queueFile);
                if (!text.trim().isEmpty()) {
                    queue = new JSONArray(text);
                }
            }
            queue.put(0, item);
            writeText(queueFile, queue.toString(2));
        } catch (Exception e) {
            Log.e(TAG, "Error writing queue " + queueFile.getName() + ": " + e);
        }
    }

    private static Set<String> loadPostedIds(Context app) {
        Set<String> ids = new HashSet<>();
        File file = new File(app.getFilesDir(), "earthquake_posted_ids.json");
        try {
            if (file.isFile()) {
                JSONArray array = new JSONArray(readText(file));
                for (int i = 0; i < array.length(); i++) {
                    ids.add(array.optString(i));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read posted ids: " + e);
        }
        return ids;
    }

    private static void savePostedIds(Context app, Set<String> ids) {
        try {
            JSONArray array = new JSONArray();
            for (String id : ids) {
                array.put(id);
            }
            writeText(new File(app.getFilesDir(), "earthquake_posted_ids.json"), array.toString());
        } catch (Exception e) {
            Log.w(TAG, "Could not save posted ids: " + e);
        }
    }

    private static JSONObject readJsonObject(File file) {
        try {
            if (file.isFile()) {
                String text = readText(file);
                if (!text.trim().isEmpty()) {
                    return new JSONObject(text);
                }
            }
        } catch (Exception ignored) {
        }
        return new JSONObject();
    }

    private static void writeJson(File file, JSONObject object) {
        try {
            writeText(file, object.toString());
        } catch (Exception e) {
            Log.w(TAG, "Could not write " + file.getName() + ": " + e);
        }
    }

    private static String readText(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            StringBuilder text = new StringBuilder();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                text.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
            }
            return text.toString();
        }
    }

    private static void writeText(File file, String text) throws Exception {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---------- helpers ----------

    private static boolean isElevated(String impact) {
        return "Elevated".equals(impact) || "High Tension".equals(impact);
    }

    private static String fmt(double value, int decimals) {
        return String.format(Locale.US, "%." + decimals + "f", value);
    }

    private static String utcTime(long epochMillis, String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new java.util.Date(epochMillis));
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
