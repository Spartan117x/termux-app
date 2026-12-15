package com.termux.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.util.Arrays;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;

        File bootDir = new File(TermuxConstants.TERMUX_HOME_DIR_PATH + "/.termux/boot");
        File[] scripts = bootDir.listFiles(File::canExecute);
        if (scripts == null || scripts.length == 0) return;
        Arrays.sort(scripts);

        for (File script : scripts) {
            Intent executeIntent = new Intent(TermuxConstants.TERMUX_APP.TERMUX_SERVICE.ACTION_SERVICE_EXECUTE);
            executeIntent.setClass(context, TermuxService.class);
            executeIntent.setData(Uri.fromFile(script));
            executeIntent.putExtra(TermuxConstants.TERMUX_APP.TERMUX_SERVICE.EXTRA_BACKGROUND, true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(executeIntent);
            } else {
                context.startService(executeIntent);
            }
        }
    }
}
