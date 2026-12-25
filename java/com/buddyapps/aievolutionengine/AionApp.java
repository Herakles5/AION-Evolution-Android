package com.buddyapps.aievolutionengine;

import android.app.Application;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Application entry point that records uncaught exceptions to filesDir/crash.log
 * (and a one-line summary in evolution-events.log) before Android handles them,
 * so the "Show diagnostics" button can display what went wrong.
 */
public class AionApp extends Application {
    private static final String TAG = "AionEvolution";

    @Override
    public void onCreate() {
        super.onCreate();
        KnowledgeHubServer.start(this);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
                File crash = new File(getFilesDir(), "crash.log");
                if (crash.length() > 256 * 1024) {
                    //noinspection ResultOfMethodCallIgnored
                    crash.delete();
                }
                String detail = stamp + " | FATAL in " + thread.getName() + " | "
                        + Log.getStackTraceString(throwable) + "\n\n";
                try (Writer writer = new OutputStreamWriter(new FileOutputStream(crash, true), StandardCharsets.UTF_8)) {
                    writer.write(detail);
                }
                File events = new File(getFilesDir(), "evolution-events.log");
                try (Writer writer = new OutputStreamWriter(new FileOutputStream(events, true), StandardCharsets.UTF_8)) {
                    writer.write(stamp + " | CRASH: " + throwable + " (" + thread.getName() + ")\n");
                }
            } catch (Throwable ignored) {
                Log.w(TAG, "Could not write crash log: " + ignored);
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }
}
