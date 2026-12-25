package com.buddyapps.aievolutionengine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Startet den autonomen Evolutionsdienst nach einem Neustart des Telefons
 * wieder, wenn er vom Nutzer aktiviert wurde.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        if (!EvolutionService.isAutonomousEnabled(context)) {
            return;
        }
        try {
            Intent start = new Intent(context, EvolutionService.class)
                    .setAction(EvolutionService.ACTION_START);
            context.startForegroundService(start);
            Log.i("AionEvolution", "Autonomous service restarted after " + action);
        } catch (Exception e) {
            Log.w("AionEvolution", "Autonomous service could not start after " + action + ": " + e);
        }
    }
}
