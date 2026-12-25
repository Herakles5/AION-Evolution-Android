package com.buddyapps.aievolutionengine;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Simple graphical live monitor for the evolution engine (no external libs).
 * Shows key metrics and a small history chart (rules per recorded generation).
 */
public class LiveMonitorView extends View {
    private int generation = 0;
    private int rules = 0;
    private int crystals = 0;
    private int historySize = 0;
    private double avgConfidence = 0.0;
    private String lastEvent = "No data yet.";
    private final List<Integer> rulesHistory = new ArrayList<>();
    private final List<Integer> genHistory = new ArrayList<>();

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public LiveMonitorView(Context context) { super(context); init(); }
    public LiveMonitorView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public LiveMonitorView(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); init(); }

    private void init() {
        bg.setColor(0xFF101820);
        bg.setStyle(Paint.Style.FILL);
        grid.setColor(0xFF2A3A4A);
        grid.setStrokeWidth(1f);
        axis.setColor(0xFF6A7A8A);
        axis.setStrokeWidth(2f);
        line.setColor(0xFF4DD0A8);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3f);
        dot.setColor(0xFF9EF0D2);
        dot.setStyle(Paint.Style.FILL);
        text.setColor(0xFFE6EDF3);
        text.setTextSize(dp(13));
        sub.setColor(0xFF9FB0C0);
        sub.setTextSize(dp(11));
        title.setColor(0xFF7EE7C7);
        title.setTextSize(dp(14));
        title.setFakeBoldText(true);
        setMinimumHeight((int) dp(220));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void update(AionEngine engine, String event) {
        if (engine == null) return;
        synchronized (engine) {
            generation = engine.getGeneration();
            List<String> r = engine.getLearnedRules();
            rules = r == null ? 0 : r.size();
            List<Map<String, Object>> h = engine.getHistory();
            historySize = h == null ? 0 : h.size();
            avgConfidence = 0.0;
            // crystals count from status text not exposed; estimate via history not reliable.
            // Use reflection-free approach: count from status is not available, keep 0 unless set.
            crystals = countCrystals(engine);
            avgConfidence = computeAvgConfidence(h);
            rulesHistory.clear();
            genHistory.clear();
            if (h != null) {
                int start = Math.max(0, h.size() - 20);
                for (int i = start; i < h.size(); i++) {
                    Map<String, Object> e = h.get(i);
                    genHistory.add(asInt(e.get("generation"), generation - (h.size() - i)));
                    rulesHistory.add(asInt(e.get("rules_total"), 0));
                }
            }
            if (rulesHistory.isEmpty()) {
                genHistory.add(generation);
                rulesHistory.add(rules);
            }
        }
        if (event != null && !event.trim().isEmpty()) {
            lastEvent = event.trim();
        }
        postInvalidateOnAnimation();
    }

    private static int countCrystals(AionEngine engine) {
        try {
            java.lang.reflect.Field f = AionEngine.class.getDeclaredField("driftMonitor");
            f.setAccessible(true);
            Object dm = f.get(engine);
            if (dm == null) return 0;
            java.lang.reflect.Field heF = dm.getClass().getDeclaredField("hypothesisEngine");
            heF.setAccessible(true);
            Object he = heF.get(dm);
            if (he == null) return 0;
            java.lang.reflect.Field cF = he.getClass().getDeclaredField("crystallized");
            cF.setAccessible(true);
            Object c = cF.get(he);
            if (c instanceof List) return ((List<?>) c).size();
        } catch (Throwable ignored) { }
        return 0;
    }

    private static double computeAvgConfidence(List<Map<String, Object>> history) {
        if (history == null || history.isEmpty()) return 0.0;
        double sum = 0; int n = 0;
        int start = Math.max(0, history.size() - 10);
        for (int i = start; i < history.size(); i++) {
            Object v = history.get(i).get("avg_confidence");
            if (v instanceof Number) { sum += ((Number) v).doubleValue(); n++; }
        }
        return n == 0 ? 0.0 : (sum / n);
    }

    private static int asInt(Object v, int def) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return v == null ? def : Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return def; }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = (int) dp(230);
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float pad = dp(10);
        canvas.drawRoundRect(pad, pad, w - pad, h - pad, dp(10), dp(10), bg);

        float x = pad + dp(10);
        float y = pad + dp(20);
        canvas.drawText("Live evolution monitor", x, y, title);
        y += dp(18);
        canvas.drawText(String.format(Locale.US, "Gen %d   Rules %d   Crystals %d   History %d   Avg conf %.2f",
                generation, rules, crystals, historySize, avgConfidence), x, y, text);
        y += dp(16);
        String ev = lastEvent;
        if (ev.length() > 60) ev = ev.substring(0, 57) + "...";
        canvas.drawText("Last: " + ev, x, y, sub);

        // Chart area
        float chartLeft = pad + dp(36);
        float chartTop = pad + dp(72);
        float chartRight = w - pad - dp(14);
        float chartBottom = h - pad - dp(26);
        if (chartBottom - chartTop < dp(40) || chartRight - chartLeft < dp(40)) return;

        canvas.drawLine(chartLeft, chartTop, chartLeft, chartBottom, axis);
        canvas.drawLine(chartLeft, chartBottom, chartRight, chartBottom, axis);

        int maxVal = 1;
        for (int v : rulesHistory) if (v > maxVal) maxVal = v;
        int minVal = 0;
        int range = Math.max(1, maxVal - minVal);

        // grid + labels
        for (int i = 0; i <= 2; i++) {
            float gy = chartBottom - (i / 2f) * (chartBottom - chartTop);
            canvas.drawLine(chartLeft, gy, chartRight, gy, grid);
            int labelVal = minVal + Math.round((i / 2f) * range);
            canvas.drawText(String.valueOf(labelVal), pad + dp(6), gy + dp(4), sub);
        }
        sub.setTextSize(dp(10));
        canvas.drawText("rules / generation", chartLeft, chartTop - dp(6), sub);
        sub.setTextSize(dp(11));

        if (rulesHistory.isEmpty()) return;
        path.reset();
        int n = rulesHistory.size();
        for (int i = 0; i < n; i++) {
            float px = chartLeft + (n == 1 ? (chartRight - chartLeft) / 2f : (i * (chartRight - chartLeft) / (n - 1)));
            float py = chartBottom - ((rulesHistory.get(i) - minVal) * (chartBottom - chartTop) / range);
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            canvas.drawCircle(px, py, dp(2.5f), dot);
        }
        canvas.drawPath(path, line);

        // x labels (first/last gen)
        String leftLabel = "g" + genHistory.get(0);
        String rightLabel = "g" + genHistory.get(n - 1);
        canvas.drawText(leftLabel, chartLeft, chartBottom + dp(14), sub);
        float rw = sub.measureText(rightLabel);
        canvas.drawText(rightLabel, chartRight - rw, chartBottom + dp(14), sub);
    }
}
