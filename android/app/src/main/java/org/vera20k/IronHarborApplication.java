package org.vera20k;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import kotlin.Unit;

/** Installs crash/session diagnostics and wires IronHarbor hooks into {@link VeraActivity}. */
public final class IronHarborApplication extends Application {
    private static volatile WeakReference<VeraActivity> activeActivity = new WeakReference<>(null);

    @Override
    public void onCreate() {
        super.onCreate();
        StartupDiagnostics.install(this);
        SessionDiagnostics.install(this);

        final Handler mainHandler = new Handler(Looper.getMainLooper());
        SessionDiagnostics.setOnPendingCrashListener(() -> mainHandler.post(() -> {
            VeraActivity activity = activeActivity.get();
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                CrashRecoveryDialog.showIfPending(activity);
            }
        }));

        if (!"robolectric".equalsIgnoreCase(android.os.Build.FINGERPRINT)) {
            VeraActivity.ironHarborSettingsOpener = activity -> {
                activity.runOnUiThread(() -> IronHarborSettingsDialog.show(activity));
                return Unit.INSTANCE;
            };

            VeraActivity.ironHarborStartupHook = activity -> {
                java.io.File sharedRoot = IronHarborBridge.sharedDataRoot(activity);
                try {
                    PerformanceCsvSettings.INSTANCE.sync(activity, sharedRoot);
                } catch (java.io.IOException ignored) {
                    // Best-effort sync at startup; Settings dialog reports errors explicitly.
                }
                if (RendererCrashGuard.readState(activity).getActive()) {
                    IronHarborBridge.setRenderer(activity, "opengl");
                }
                return Unit.INSTANCE;
            };

            VeraActivity.ironHarborResumeHook = activity -> {
                activeActivity = new WeakReference<>(activity);
                IronHarborBridge.sharedDataRoot(activity);
                SessionDiagnostics.onLauncherResumed(activity);
                CrashRecoveryDialog.showIfPending(activity);
                return Unit.INSTANCE;
            };

            VeraActivity.resolutionConfigProvider = activity -> {
                ResolutionSettings.Config cfg = ResolutionSettings.read(activity);
                return new int[] {
                    cfg.getPreset().getScalePercent(),
                    cfg.getCustomWidth(),
                    cfg.getCustomHeight(),
                };
            };

            VeraActivity.immersiveFullscreenProvider = activity -> activity
                    .getSharedPreferences(ImmersiveFullscreenSettings.PREFERENCES, 0)
                    .getBoolean(
                            ImmersiveFullscreenSettings.ENABLED,
                            ImmersiveFullscreenSettings.DEFAULT_ENABLED);
        }
    }
}
