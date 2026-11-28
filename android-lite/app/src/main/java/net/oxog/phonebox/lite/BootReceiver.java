package net.oxog.phonebox.lite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Opens the panel after the tablet starts (on by default; switch it off from the panel's menu). */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (!context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("boot", true)) return;
        if (!new Agent(context).paired()) return;
        Intent open = new Intent(context, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(open);
        } catch (RuntimeException ignored) {
            // newer Android versions do not let a receiver open an activity; this app is meant for old tablets
        }
    }
}
