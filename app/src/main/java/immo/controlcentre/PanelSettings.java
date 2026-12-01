package immo.controlcentre;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;
import io.github.libxposed.service.XposedService;

public final class PanelSettings {
    public static final String PREFERENCES = "panel_settings";
    static final String ENABLED = "enabled";
    private static volatile XposedService service;

    private PanelSettings() {}

    private static SharedPreferences local(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public static boolean configured(Context context) {
        SharedPreferences preferences = local(context);
        if (preferences.contains(ENABLED)) return preferences.getBoolean(ENABLED, false);
        return !standaloneInstalled(context);
    }

    public static boolean standaloneInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo("immo.controlcentre", PackageManager.PackageInfoFlags.of(0));
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
    }

    public static boolean setConfigured(Context context, boolean enabled) {
        if (!local(context).edit().putBoolean(ENABLED, enabled).commit()) return false;
        publish(enabled);
        return true;
    }

    public static void connect(Context context, XposedService connectedService) {
        service = connectedService;
        if (connectedService != null) publish(configured(context));
    }

    private static void publish(boolean enabled) {
        XposedService connected = service;
        if (connected == null) return;
        try {
            SharedPreferences preferences = connected.getRemotePreferences(PREFERENCES);
            if (!preferences.contains(ENABLED) || preferences.getBoolean(ENABLED, false) != enabled) {
                if (!preferences.edit().putBoolean(ENABLED, enabled).commit()) {
                    Log.w(ControlCentreModule.TAG, "Unable to publish grid settings to LSPosed");
                }
            }
        } catch (RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "Unable to publish grid settings to LSPosed", error);
        }
    }
}
