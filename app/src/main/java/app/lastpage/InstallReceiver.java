package app.lastpage;

import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Receives the result of an update install. Android asks the user to confirm through this. */
public class InstallReceiver extends BroadcastReceiver {
    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm;
            if (Build.VERSION.SDK_INT >= 33) confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            else confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                Context appContext = context.getApplicationContext();
                Intent launch = new Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                new Handler(Looper.getMainLooper()).post(() -> {
                    try {
                        appContext.startActivity(launch);
                    } catch (ActivityNotFoundException | SecurityException e) {
                        Updater.set("error", "installfail", e.getClass().getSimpleName());
                    }
                });
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            Updater.set("none", "updated", "");
        } else {
            Updater.set("error", "unfinished", String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
        }
    }
}
