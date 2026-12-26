package com.buddyapps.aievolutionengine;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

/**
 * Small exported helper service so companion apps (e.g. Curiosity Assistant) can
 * ask AION's bundled on-device Qwen engine to start on 127.0.0.1:8080 while they
 * are bound to this service. The caller sends MSG_START (1) with a replyTo
 * Messenger; the reply carries arg1 = 1 on success or 0 on failure plus an
 * "error" string. Binding keeps AION's process (and the engine child process)
 * alive while the companion app is in use.
 */
public class EngineGateService extends Service {
    public static final String ACTION = "com.buddyapps.aievolutionengine.ENGINE";
    public static final int MSG_START = 1;
    public static final int MSG_PING = 2;

    /** True while a companion app (e.g. Curiosity Assistant) is bound to this service. */
    private static volatile boolean companionBound = false;

    private Messenger messenger;

    /**
     * Whether a companion app currently holds a binding. While that is the case the
     * bundled llama-server must not be stopped by AION's own cycles, otherwise an
     * in-flight companion request would be killed (timeout) or would have to wait
     * for a slow cold start again.
     */
    public static boolean hasCompanionClient() {
        return companionBound;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Handler.Callback callback = msg -> {
            if (msg.what == MSG_START || msg.what == MSG_PING) {
                final Messenger replyTo = msg.replyTo;
                new Thread(() -> {
                    String error = LocalServer.ensureRunning(getApplicationContext());
                    if (replyTo != null) {
                        Message reply = Message.obtain(null, msg.what, error == null ? 1 : 0, 0);
                        Bundle data = new Bundle();
                        data.putString("error", error == null ? "" : error);
                        reply.setData(data);
                        try {
                            replyTo.send(reply);
                        } catch (RemoteException ignored) {
                        }
                    }
                }, "aion-engine-gate").start();
            }
            return true;
        };
        messenger = new Messenger(new Handler(Looper.getMainLooper(), callback));
    }

    @Override
    public IBinder onBind(Intent intent) {
        companionBound = true;
        return messenger == null ? null : messenger.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        companionBound = false;
        return false;
    }

    @Override
    public void onDestroy() {
        companionBound = false;
        super.onDestroy();
    }
}
