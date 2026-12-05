package immo.yamada.lovedays;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class UpdateReceiver extends BroadcastReceiver {
    static final String ACTION_TICK = "immo.yamada.lovedays.TICK";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || ACTION_TICK.equals(action)) {
            LoveWidget.update(context);
        }
    }
}
