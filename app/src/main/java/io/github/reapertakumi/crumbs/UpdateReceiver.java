package io.github.reapertakumi.crumbs;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/** Hears back from Android's package installer after Updater committed an update. */
public class UpdateReceiver extends BroadcastReceiver {
    static final String ACTION = "io.github.reapertakumi.crumbs.UPDATE_STATUS";

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context c, Intent in) {
        int status = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION: {
                // Android wants you to confirm ("Update this app?")
                Intent confirm = Build.VERSION.SDK_INT >= 33
                        ? in.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                        : in.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { c.startActivity(confirm); } catch (Exception ignored) {}
                }
                break;
            }
            case PackageInstaller.STATUS_SUCCESS:
                break; // the new version starts the next time you open the app
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                Toast.makeText(c, "Update cancelled", Toast.LENGTH_SHORT).show();
                break;
            default: {
                String msg = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c, "Update failed" + (msg == null ? "" : ": " + msg), Toast.LENGTH_LONG).show();
            }
        }
    }
}
