package shell.look;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Facts about this computer for the startup screen, like `fastfetch` shows them.
 *
 * Almost everything comes from files Linux provides: /proc (running system: uptime, CPU, memory),
 * /sys (hardware: battery), /etc (configuration: OS name, host name). Reading a file is much faster
 * than starting a program, so only the GPU needs one (`lspci`).
 */
public final class SystemInfo {
    private SystemInfo() { }

    /** One line of the list: icon, label, value. `bar` (0..1) draws a usage bar, -1 = none. */
    public record Entry(String icon, String label, String value, double bar) { }

    /** myShell's version, shown by `fetch`. */
    public static final String VERSION = "0.4";

    public static String title() {
        return System.getProperty("user.name") + "@" + firstLine(Path.of("/etc/hostname"), "localhost");
    }

    public static List<Entry> collect(Map<String, String> env) {
        List<Entry> entries = new ArrayList<>();
        entries.add(new Entry("", "OS", os(), -1));                                   //
        entries.add(new Entry("", "Kernel", firstLine(Path.of("/proc/sys/kernel/osrelease"), "?"), -1)); //
        entries.add(new Entry("", "Uptime", uptime(), -1));                           //
        String packages = packages();
        if (packages != null) entries.add(new Entry("", "Packages", packages, -1)); //
        entries.add(new Entry("", "Shell", "myShell " + VERSION + " · Java " + Runtime.version().feature(), -1)); //
        String theme = env.getOrDefault("MYSHELL_THEME", "crypt").equals("terminal") ? "terminal colours" : Theme.NAME;
        entries.add(new Entry("\uf53f", "Theme", theme, -1));                         // \uf53f = palette
        String wm = env.getOrDefault("XDG_CURRENT_DESKTOP", env.get("DESKTOP_SESSION"));
        if (wm != null) entries.add(new Entry("", "WM", wm, -1));                    //
        entries.add(new Entry("", "Terminal", terminal(env), -1));                    //
        entries.add(new Entry("", "CPU", cpu(), -1));                                 //
        String gpu = gpu();
        if (gpu != null) entries.add(new Entry("", "GPU", gpu, -1));                 //
        entries.add(memory());
        Entry disk = disk();
        if (disk != null) entries.add(disk);
        Entry battery = battery();
        if (battery != null) entries.add(battery);
        return entries;
    }

    // ---------------------------------------------------------------- the single facts

    /** "Omarchy 4.0.6" from /etc/os-release (lines like PRETTY_NAME="Omarchy"). */
    private static String os() {
        String name = "Linux", version = "";
        for (String line : lines(Path.of("/etc/os-release"))) {
            if (line.startsWith("PRETTY_NAME=")) name = unquote(line.substring(12));
            if (line.startsWith("VERSION_ID=")) version = unquote(line.substring(11));
        }
        return name.contains(version) ? name : name + " " + version;
    }

    /** /proc/uptime: "12345.67 …" = seconds since boot. */
    private static String uptime() {
        try {
            long seconds = (long) Double.parseDouble(firstLine(Path.of("/proc/uptime"), "0").split(" ")[0]);
            Duration up = Duration.ofSeconds(seconds);
            if (up.toDays() > 0) return up.toDays() + "d " + up.toHoursPart() + "h " + up.toMinutesPart() + "m";
            if (up.toHours() > 0) return up.toHours() + "h " + up.toMinutesPart() + "m";
            return up.toMinutes() + "m";
        } catch (NumberFormatException e) {
            return "?";
        }
    }

    /** Arch: every installed package is a directory in /var/lib/pacman/local. */
    private static String packages() {
        Path pacman = Path.of("/var/lib/pacman/local");
        if (!Files.isDirectory(pacman)) return null;
        int count = 0;
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(pacman, Files::isDirectory)) {
            for (Path ignored : dirs) count++;
        } catch (IOException e) {
            return null;
        }
        return count + " (pacman)";
    }

    private static String terminal(Map<String, String> env) {
        if (env.containsKey("TERM_PROGRAM")) return env.get("TERM_PROGRAM");
        // the terminal program is a parent process of this shell: walk up until a known one
        for (var parent = ProcessHandle.current().parent(); parent.isPresent(); parent = parent.get().parent()) {
            String command = parent.get().info().command().orElse("");
            String name = command.substring(command.lastIndexOf('/') + 1);
            if (List.of("foot", "alacritty", "kitty", "ghostty", "wezterm", "konsole", "gnome-terminal-server").contains(name)) {
                return name;
            }
        }
        return env.getOrDefault("TERM", "?");
    }

    /** "12th Gen Intel(R) Core(TM) i5-1235U" → "Intel Core i5-1235U (12)" */
    private static String cpu() {
        String model = "?";
        for (String line : lines(Path.of("/proc/cpuinfo"))) {
            if (line.startsWith("model name")) {
                model = line.substring(line.indexOf(':') + 1).trim();
                break;
            }
        }
        model = model.replaceAll("\\((R|TM|tm|r)\\)", "").replaceAll("\\d+(th|st|nd|rd) Gen ", "")
                .replace(" CPU", "").replaceAll("\\s+", " ").replaceAll("@.*", "").trim();
        return model + " (" + Runtime.getRuntime().availableProcessors() + ")";
    }

    /** `lspci`: "00:02.0 VGA compatible controller: Intel Corporation Alder Lake-UP3 GT2 [Iris Xe Graphics]" */
    private static String gpu() {
        try {
            Process process = new ProcessBuilder("lspci").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor(2, TimeUnit.SECONDS);
            for (String line : output.split("\n")) {
                if (line.contains("VGA") || line.contains("3D controller") || line.contains("Display controller")) {
                    String gpu = line.substring(line.indexOf(": ") + 2);
                    int bracket = gpu.indexOf('[');
                    String vendor = gpu.split(" ")[0]; // "Intel", "NVIDIA", "Advanced"
                    if (vendor.equals("Advanced")) vendor = "AMD";
                    // the marketing name in [...] is the readable part
                    return bracket >= 0 ? vendor + " " + gpu.substring(bracket + 1, gpu.indexOf(']', bracket)) : gpu;
                }
            }
        } catch (IOException | RuntimeException e) {
            return null; // lspci not installed
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    /** /proc/meminfo: "MemTotal: 16123456 kB", "MemAvailable: …" — used = total − available. */
    private static Entry memory() {
        long total = 0, available = 0;
        for (String line : lines(Path.of("/proc/meminfo"))) {
            if (line.startsWith("MemTotal:")) total = kilobytes(line);
            if (line.startsWith("MemAvailable:")) available = kilobytes(line);
        }
        long used = total - available;
        return new Entry("\udb80\udf5b", "Memory", gib(used * 1024) + " / " + gib(total * 1024), total > 0 ? (double) used / total : -1); //
    }

    private static Entry disk() {
        try {
            FileStore store = Files.getFileStore(Path.of("/"));
            long total = store.getTotalSpace(), used = total - store.getUsableSpace();
            return new Entry("", "Disk (/)", gib(used) + " / " + gib(total), (double) used / total); //
        } catch (IOException e) {
            return null;
        }
    }

    private static Entry battery() {
        try (DirectoryStream<Path> supplies = Files.newDirectoryStream(Path.of("/sys/class/power_supply"), "BAT*")) {
            for (Path bat : supplies) {
                int percent = Integer.parseInt(firstLine(bat.resolve("capacity"), "-1"));
                String status = firstLine(bat.resolve("status"), "");
                if (percent < 0) continue;
                String icon = status.equals("Charging") ? "" : ""; //  /
                return new Entry(icon, "Battery", percent + "% " + status.toLowerCase(), percent / 100.0);
            }
        } catch (IOException | NumberFormatException e) {
            return null;
        }
        return null;
    }

    // ---------------------------------------------------------------- helpers

    private static long kilobytes(String meminfoLine) {
        return Long.parseLong(meminfoLine.replaceAll("[^0-9]", ""));
    }

    private static String gib(long bytes) {
        return String.format("%.1f GiB", bytes / (1024.0 * 1024 * 1024));
    }

    private static String unquote(String text) {
        return text.replace("\"", "");
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of();
        }
    }

    private static String firstLine(Path file, String fallback) {
        List<String> lines = lines(file);
        return lines.isEmpty() ? fallback : lines.getFirst().trim();
    }
}
