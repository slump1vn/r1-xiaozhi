package com.phicomm.r1.xiaozhi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Opens the app after boot. The activity must be in front to receive the R1's button. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        context.startActivity(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
