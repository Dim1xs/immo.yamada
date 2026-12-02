package immo.controlcentre;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;
import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.HotReloadResult;
import io.github.libxposed.service.XposedService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PanelSettings {
    public static final String PREFERENCES = "panel_settings";
    static final String ENABLED = "enabled";
    static final String CASCADE = "opening_cascade";
    private static final int DEFAULT_CASCADE = 100;
    private static volatile XposedService service;
    private static volatile String reloadResult = "not requested";
    private static final AtomicBoolean reloadRequested = new AtomicBoolean();
    private static final AtomicBoolean reloadInFlight = new AtomicBoolean();

    private PanelSettings() {}

    public static String lastReloadResult() { return reloadResult; }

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
        publish(context);
        reloadRequested.set(true);
        reloadIfUpdated();
        return true;
    }

    public static int configuredCascade(Context context) {
        return Math.max(0, Math.min(200, local(context).getInt(CASCADE, DEFAULT_CASCADE)));
    }

    public static boolean setCascade(Context context, int value) {
        int bounded = Math.max(0, Math.min(200, value));
        if (!local(context).edit().putInt(CASCADE, bounded).commit()) return false;
        publish(context);
        return true;
    }

    public static void connect(Context context, XposedService connectedService) {
        service = connectedService;
        if (connectedService != null) {
            publish(context);
            reloadIfUpdated();
        }
    }

    private static void reloadIfUpdated() {
        XposedService connected = service;
        if (connected == null || !reloadRequested.get() || !reloadInFlight.compareAndSet(false, true)) return;
        reloadRequested.set(false);
        CompletableFuture.runAsync(() -> {
            boolean submitted = false;
            reloadResult = "no running SystemUI target reported";
            try {
                for (HookedTarget target : connected.getRunningTargets()) {
                    if (!"com.android.systemui".equals(target.getProcessName())) continue;
                    reloadResult = "versionCode=" + target.getLoadedVersionCode() + ", state=" + target.getState();
                    if (target.getState() != HookedTarget.State.STALE
                            && target.getState() != HookedTarget.State.FAILED) continue;
                    reloadResult = "request sent for versionCode=" + target.getLoadedVersionCode();
                    connected.hotReloadModule(target, null, (finished, result) -> {
                        reloadResult = result.status() + (result.message() == null ? "" : ": " + result.message());
                        if (result.status() == HotReloadResult.Status.SUCCEEDED) {
                            Log.i(ControlCentreModule.TAG, "Yamada reloaded in SystemUI");
                        } else {
                            Log.w(ControlCentreModule.TAG, "SystemUI hot reload: " + result.status()
                                    + " " + result.message());
                        }
                        finishReloadRequest();
                    });
                    submitted = true;
                    break;
                }
            } catch (RuntimeException error) {
                reloadResult = error.toString();
                Log.w(ControlCentreModule.TAG, "Unable to request SystemUI hot reload", error);
            } finally {
                if (!submitted) finishReloadRequest();
            }
        });
    }

    private static void finishReloadRequest() {
        reloadInFlight.set(false);
        reloadIfUpdated();
    }

    private static void publish(Context context) {
        XposedService connected = service;
        if (connected == null) return;
        try {
            SharedPreferences preferences = connected.getRemotePreferences(PREFERENCES);
            boolean enabled = configured(context);
            int cascade = configuredCascade(context);
            if (!preferences.contains(ENABLED) || preferences.getBoolean(ENABLED, false) != enabled
                    || preferences.getInt(CASCADE, DEFAULT_CASCADE) != cascade) {
                if (!preferences.edit().putBoolean(ENABLED, enabled).putInt(CASCADE, cascade).commit()) {
                    Log.w(ControlCentreModule.TAG, "Unable to publish grid settings to LSPosed");
                }
            }
        } catch (RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "Unable to publish grid settings to LSPosed", error);
        }
    }
}
