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
 * never the report. The actual GPU adapter and backend are only known to the engine and are
 * taken from its log by {@link EngineLogDigest} after a game run.
 */
final class DeviceProfile {
    private static final int MAX_CPUINFO_BYTES = 64 * 1024;

    private DeviceProfile() {}

    static String describe(Context context) {
        StringBuilder out = new StringBuilder(2048);
        section(out, "Device", () -> device(out));
        section(out, "CPU", () -> cpu(out));
        section(out, "Memory", () -> memory(context, out));
        section(out, "GPU (Java-visible only; adapter and backend are in the engine log digest)",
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
        out.append("  model: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        out.append("  android: ").append(Build.VERSION.RELEASE).append(" / API ")
                .append(Build.VERSION.SDK_INT).append(", security patch ")
                .append(Build.VERSION.SECURITY_PATCH).append('\n');
        out.append("  build: ").append(Build.DISPLAY).append('\n');
        out.append("  abis: ").append(String.join(", ", Build.SUPPORTED_ABIS)).append('\n');
    }

    private static void cpu(StringBuilder out) {
        out.append("  hardware: ").append(Build.HARDWARE).append(", board ").append(Build.BOARD).append('\n');
        if (Build.VERSION.SDK_INT >= 31) {
            out.append("  soc: ").append(Build.SOC_MANUFACTURER).append(' ').append(Build.SOC_MODEL).append('\n');
        }
        int cores = Runtime.getRuntime().availableProcessors();
        out.append("  logical cores: ").append(cores).append('\n');
        StringBuilder freqs = new StringBuilder();
        for (int index = 0; index < cores; index++) {
            String value = readSmall(new File("/sys/devices/system/cpu/cpu" + index + "/cpufreq/cpuinfo_max_freq"));
            if (value.isEmpty()) continue;
            try {
                if (freqs.length() > 0) freqs.append(", ");
                freqs.append(Long.parseLong(value.trim()) / 1000).append(" MHz");
            } catch (NumberFormatException ignored) {
                // Skip a malformed vendor value.
            }
        }
        out.append("  max frequency per core: ").append(freqs.length() == 0 ? "not readable" : freqs).append('\n');
        for (Map.Entry<String, Integer> entry : cpuInfoFields(readSmall(new File("/proc/cpuinfo"))).entrySet()) {
            out.append("  ").append(entry.getKey()).append(" (x").append(entry.getValue()).append(")\n");
        }
    }

    /** Distinct {@code Hardware}, {@code model name} and {@code CPU part} lines with counts. */
    static Map<String, Integer> cpuInfoFields(String cpuinfo) {
        Map<String, Integer> counts = new TreeMap<>();
        for (String line : cpuinfo.split("\n")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            if (key.equals("hardware") || key.equals("model name") || key.equals("cpu part")
                    || key.equals("cpu implementer")) {
                counts.merge(key + ": " + line.substring(colon + 1).trim(), 1, Integer::sum);
            }
        }
        return counts;
    }

    private static void memory(Context context, StringBuilder out) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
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
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager != null) {
            ConfigurationInfo configuration = manager.getDeviceConfigurationInfo();
            out.append("  OpenGL ES: ").append(configuration.getGlEsVersion()).append('\n');
        }
        int vulkanVersion = 0;
        int vulkanLevel = -1;
        for (FeatureInfo feature : context.getPackageManager().getSystemAvailableFeatures()) {
            if (PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(feature.name)) {
                vulkanVersion = feature.version;
            } else if (PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL.equals(feature.name)) {
                vulkanLevel = feature.version;
            }
        }
        out.append("  Vulkan: ").append(vulkanVersion == 0 ? "not declared" : formatVulkan(vulkanVersion))
                .append(", hardware level ").append(vulkanLevel < 0 ? "not declared" : vulkanLevel).append('\n');
    }

    /** Vulkan packs {@code major<<22 | minor<<12 | patch}. */
    static String formatVulkan(int packed) {
        return (packed >>> 22) + "." + ((packed >>> 12) & 0x3ff) + "." + (packed & 0xfff);
    }

    private static void display(Context context, StringBuilder out) {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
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
