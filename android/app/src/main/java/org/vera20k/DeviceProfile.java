package org.vera20k;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Device, CPU, GPU and memory facts that Java can read without a graphics context. Each
 * section is independent and best effort: a vendor that hides a file or API costs one line,
 * never the report. The actual GPU adapter and backend are known to the engine and are
 * captured from {@link StartupStageDigest} and {@link EngineLogDigest} after a game run.
 */
final class DeviceProfile {
    private static final int MAX_CPUINFO_BYTES = 64 * 1024;

    private DeviceProfile() {}

    static String describe(Context context) {
        StringBuilder out = new StringBuilder(2048);
        section(out, "Device", () -> device(out));
        section(out, "CPU", () -> cpu(out));
        section(out, "Memory", () -> memory(context, out));
        section(out, "GPU (Java-visible features; active adapter is recorded by the engine)",
                () -> gpu(context, out));
        section(out, "Display", () -> display(context, out));
        return out.toString();
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void section(StringBuilder out, String title, Body body) {
        out.append("[").append(title).append("]\n");
        try {
            body.run();
        } catch (Throwable error) {
            out.append("  unavailable: ").append(error.getClass().getSimpleName()).append('\n');
        }
    }

    private static void device(StringBuilder out) {
        out.append("  model: ").append(safe(Build.MANUFACTURER, "unknown")).append(' ')
                .append(safe(Build.MODEL, "unknown"))
                .append(" (").append(safe(Build.DEVICE, "unknown")).append(")\n");
        out.append("  android: ").append(safe(Build.VERSION.RELEASE, "unknown")).append(" / API ")
                .append(Build.VERSION.SDK_INT).append(", security patch ")
                .append(safe(Build.VERSION.SECURITY_PATCH, "unknown")).append('\n');
        out.append("  build: ").append(safe(Build.DISPLAY, "unknown")).append('\n');
        String[] abis = Build.SUPPORTED_ABIS;
        out.append("  abis: ")
                .append(abis == null || abis.length == 0 ? "unknown" : String.join(", ", abis))
                .append('\n');
    }

    private static void cpu(StringBuilder out) {
        out.append("  hardware: ").append(safe(Build.HARDWARE, "unknown"))
                .append(", board ").append(safe(Build.BOARD, "unknown")).append('\n');
        if (Build.VERSION.SDK_INT >= 31) {
            out.append("  soc: ").append(safe(Build.SOC_MANUFACTURER, "unknown"))
                    .append(' ').append(safe(Build.SOC_MODEL, "unknown")).append('\n');
        }
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        out.append("  logical cores: ").append(cores).append('\n');
        String freqs = formatCoreMaxFrequencies(cores, index ->
                readSmall(new File("/sys/devices/system/cpu/cpu" + index + "/cpufreq/cpuinfo_max_freq")));
        out.append("  max frequency per core: ").append(freqs).append('\n');
        Map<String, Integer> fields = cpuInfoFields(readSmall(new File("/proc/cpuinfo")));
        if (fields.isEmpty()) {
            out.append("  cpuinfo: not readable\n");
        } else {
            for (Map.Entry<String, Integer> entry : fields.entrySet()) {
                out.append("  ").append(entry.getKey()).append(" (x").append(entry.getValue()).append(")\n");
            }
        }
    }

    interface IntStringReader {
        String read(int index);
    }

    static String formatCoreMaxFrequencies(int cores, IntStringReader reader) {
        if (cores <= 0 || reader == null) return "not readable";
        StringBuilder freqs = new StringBuilder();
        for (int index = 0; index < cores; index++) {
            String value = reader.read(index);
            if (value == null || value.trim().isEmpty()) continue;
            try {
                long khz = Long.parseLong(value.trim());
                if (khz <= 0) continue;
                if (freqs.length() > 0) freqs.append(", ");
                freqs.append(khz / 1000).append(" MHz");
            } catch (NumberFormatException ignored) {
                // Skip a malformed vendor value.
            }
        }
        return freqs.length() == 0 ? "not readable" : freqs.toString();
    }

    /** Distinct {@code Hardware}, {@code model name} and {@code CPU part} lines with counts. */
    static Map<String, Integer> cpuInfoFields(String cpuinfo) {
        Map<String, Integer> counts = new TreeMap<>();
        if (cpuinfo == null || cpuinfo.isEmpty()) return counts;
        for (String line : cpuinfo.split("\n")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (value.isEmpty()) continue;
            if (key.equals("hardware") || key.equals("model name") || key.equals("cpu part")
                    || key.equals("cpu implementer") || key.equals("processor")) {
                if (key.equals("processor")) continue;
                counts.merge(key + ": " + value, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static void memory(Context context, StringBuilder out) {
        ActivityManager manager = context == null ? null : context.getSystemService(ActivityManager.class);
        if (manager == null) {
            out.append("  ActivityManager unavailable\n");
            return;
        }
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        out.append("  total RAM: ").append(info.totalMem >> 20).append(" MiB, available ")
                .append(info.availMem >> 20).append(" MiB, low-memory ").append(info.lowMemory)
                .append(", low-memory threshold ").append(info.threshold >> 20).append(" MiB\n");
        out.append("  per-app heap class: ").append(manager.getMemoryClass()).append(" MiB (large ")
                .append(manager.getLargeMemoryClass()).append(" MiB)\n");
    }

    private static void gpu(Context context, StringBuilder out) {
        if (context == null) {
            out.append("  context unavailable\n");
            return;
        }
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager != null) {
            ConfigurationInfo configuration = manager.getDeviceConfigurationInfo();
            out.append("  OpenGL ES: ")
                    .append(configuration == null ? "unknown" : safe(configuration.getGlEsVersion(), "unknown"))
                    .append('\n');
        } else {
            out.append("  OpenGL ES: ActivityManager unavailable\n");
        }
        PackageManager pm = context.getPackageManager();
        FeatureInfo[] features = pm == null ? null : pm.getSystemAvailableFeatures();
        int vulkanVersion = 0;
        int vulkanLevel = -1;
        if (features != null) {
            for (FeatureInfo feature : features) {
                if (feature == null) continue;
                if (PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(feature.name)) {
                    vulkanVersion = feature.version;
                } else if (PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL.equals(feature.name)) {
                    vulkanLevel = feature.version;
                }
            }
        }
        out.append("  Vulkan: ").append(vulkanVersion == 0 ? "not declared" : formatVulkan(vulkanVersion))
                .append(", hardware level ").append(vulkanLevel < 0 ? "not declared" : vulkanLevel).append('\n');
    }

    /** Vulkan packs {@code major<<22 | minor<<12 | patch}. */
    static String formatVulkan(int packed) {
        if (packed <= 0) return "not declared";
        return (packed >>> 22) + "." + ((packed >>> 12) & 0x3ff) + "." + (packed & 0xfff);
    }

    private static void display(Context context, StringBuilder out) {
        DisplayManager manager = context == null ? null : context.getSystemService(DisplayManager.class);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) {
            out.append("  default display unavailable\n");
            return;
        }
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        out.append("  ").append(metrics.widthPixels).append('x').append(metrics.heightPixels)
                .append(" px, ").append(metrics.densityDpi).append(" dpi, ")
                .append(String.format(Locale.ROOT, "%.1f", display.getRefreshRate())).append(" Hz\n");
    }

    static String safe(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private static String readSmall(File file) {
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[MAX_CPUINFO_BYTES];
            int total = 0;
            int count;
            while (total < buffer.length && (count = input.read(buffer, total, buffer.length - total)) > 0) {
                total += count;
            }
            return new String(buffer, 0, total, StandardCharsets.UTF_8);
        } catch (Exception error) {
            return "";
        }
    }
}
