package com.termux.app.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.termux.shared.termux.TermuxConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * View que dibuja una mini gráfica del historial de batería (tope estricto de 24h).
 */
public class BatteryHistoryView extends View {

    private static final String HISTORY_FILENAME = "battery_history_24h.csv";
    private static final long TWENTY_FOUR_HOURS_MS = 24L * 60L * 60L * 1000L;
    private static final long MIN_SAMPLE_INTERVAL_MS = 5L * 60L * 1000L;
    private static final int MAX_ENTRIES = 288;
    private static final Object FILE_LOCK = new Object();

    private volatile List<Integer> batteryHistory;
    private Paint linePaint;
    private Paint pointPaint;
    private Paint gridPaint;

    public BatteryHistoryView(Context context) {
        super(context);
        init();
    }

    public BatteryHistoryView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public BatteryHistoryView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        linePaint = new Paint();
        linePaint.setAntiAlias(true);
        linePaint.setColor(Color.parseColor("#4CAF50"));
        linePaint.setStrokeWidth(4f);
        linePaint.setStyle(Paint.Style.STROKE);

        pointPaint = new Paint();
        pointPaint.setAntiAlias(true);
        pointPaint.setColor(Color.parseColor("#2E7D32"));
        pointPaint.setStyle(Paint.Style.FILL);

        gridPaint = new Paint();
        gridPaint.setAntiAlias(true);
        gridPaint.setColor(Color.parseColor("#E0E0E0"));
        gridPaint.setStrokeWidth(1f);
    }

    /**
     * Registra un nivel de batería localmente con poda automática de entradas >24h y tope de 288 registros.
     */
    public static void recordSample(Context context, int level) {
        if (context == null || level < 0 || level > 100) return;
        final Context appCtx = context.getApplicationContext();
        final long now = System.currentTimeMillis();

        new Thread(() -> {
            synchronized (FILE_LOCK) {
                File file = new File(appCtx.getFilesDir(), HISTORY_FILENAME);
                List<long[]> samples = readLocalSamplesLocked(file, now);

                if (!samples.isEmpty()) {
                    long[] last = samples.get(samples.size() - 1);
                    if (last[1] == level && (now - last[0]) < MIN_SAMPLE_INTERVAL_MS) {
                        return;
                    }
                }

                samples.add(new long[]{now, level});
                while (samples.size() > MAX_ENTRIES) {
                    samples.remove(0);
                }

                StringBuilder sb = new StringBuilder();
                for (long[] s : samples) {
                    sb.append(s[0]).append(",").append(s[1]).append("\n");
                }
                try (FileOutputStream fos = new FileOutputStream(file, false)) {
                    fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                }
            }
        }, "battery-history-write").start();
    }

    private static List<long[]> readLocalSamplesLocked(File file, long now) {
        List<long[]> list = new ArrayList<>();
        if (!file.exists()) return list;
        long cutoff = now - TWENTY_FOUR_HOURS_MS;

        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                int comma = line.indexOf(',');
                if (comma <= 0) continue;
                try {
                    long ts = Long.parseLong(line.substring(0, comma).trim());
                    int lvl = Integer.parseInt(line.substring(comma + 1).trim());
                    if (ts >= cutoff && lvl >= 0 && lvl <= 100) {
                        list.add(new long[]{ts, lvl});
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    /**
     * Carga el historial de batería (local 24h y, si existe, termux-battery-history con timeout corto).
     */
    public void loadBatteryHistory(Context context) {
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            List<Integer> result = new ArrayList<>();

            // 1. Intentar termux-battery-history solo si existe el ejecutable (timeout 2s)
            File cmdFile = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH,
                TermuxConstants.TERMUX_API_SPARTAN117X.CMD_BATTERY_HISTORY);
            if (cmdFile.exists() && cmdFile.canExecute()) {
                Process process = null;
                try {
                    ProcessBuilder pb = new ProcessBuilder(cmdFile.getAbsolutePath());
                    pb.redirectErrorStream(true);
                    Map<String, String> env = pb.environment();
                    env.put("PREFIX", TermuxConstants.TERMUX_PREFIX_DIR_PATH);
                    env.put("HOME", TermuxConstants.TERMUX_HOME_DIR_PATH);
                    env.put("TMPDIR", TermuxConstants.TERMUX_TMP_PREFIX_DIR_PATH);
                    env.put("PATH", TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + ":/system/bin:/system/xbin");

                    process = pb.start();
                    StringBuilder output = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                        String line;
                        while ((line = reader.readLine()) != null && output.length() < 65536) {
                            output.append(line).append("\n");
                        }
                    }
                    if (process.waitFor(2, TimeUnit.SECONDS)) {
                        Pattern pattern = Pattern.compile("\"level\"\\s*:\\s*(\\d+)");
                        Matcher matcher = pattern.matcher(output.toString());
                        while (matcher.find() && result.size() < MAX_ENTRIES) {
                            int val = Integer.parseInt(matcher.group(1));
                            result.add(Math.max(0, Math.min(100, val)));
                        }
                    } else {
                        process.destroyForcibly();
                    }
                } catch (Exception ignored) {
                } finally {
                    if (process != null) {
                        process.destroy();
                    }
                }
            }

            // 2. Fallback / complemento con historial local acotado a 24h
            if (result.isEmpty()) {
                synchronized (FILE_LOCK) {
                    File file = new File(appCtx.getFilesDir(), HISTORY_FILENAME);
                    List<long[]> local = readLocalSamplesLocked(file, System.currentTimeMillis());
                    for (long[] s : local) {
                        result.add((int) s[1]);
                    }
                }
            }

            batteryHistory = result;
            postInvalidate();
        }, "battery-history-read").start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        for (int i = 0; i <= 4; i++) {
            float y = (float) i / 4 * height;
            canvas.drawLine(0, y, width, y, gridPaint);
        }

        List<Integer> history = batteryHistory;
        if (history == null || history.isEmpty()) return;

        if (history.size() > 1) {
            float step = (float) width / (history.size() - 1);
            for (int i = 0; i < history.size() - 1; i++) {
                float x1 = i * step;
                float y1 = height - (history.get(i) / 100.0f * height);
                float x2 = (i + 1) * step;
                float y2 = height - (history.get(i + 1) / 100.0f * height);
                canvas.drawLine(x1, y1, x2, y2, linePaint);
            }

            for (int i = 0; i < history.size(); i++) {
                float x = i * step;
                float y = height - (history.get(i) / 100.0f * height);
                canvas.drawCircle(x, y, 5f, pointPaint);
            }
        } else {
            float x = width / 2.0f;
            float y = height - (history.get(0) / 100.0f * height);
            canvas.drawCircle(x, y, 6f, pointPaint);
        }
    }
}
