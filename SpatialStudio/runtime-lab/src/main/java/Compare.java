package com.zkwz.spatialstudio.runtimelab;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.system.Os;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

public final class Compare extends Instrumentation {
    private final Map<String, Map<String, Integer>> scans = new HashMap<>();
    private String suite;
    private File root;
    private String lib;

    @Override public void onCreate(Bundle args) {
        suite = args.getString("suite", "all");
        start();
    }

    private void link(String path, String target) throws Exception {
        File file = new File(root, path);
        Files.deleteIfExists(file.toPath());
        Os.symlink(target, file.getPath());
    }

    private ProcessBuilder command(String mode, String image) {
        File homeMount = new File(getTargetContext().getCacheDir(), "lab-home");
        homeMount.mkdirs();
        ProcessBuilder builder = new ProcessBuilder(lib + "/libspatial_runtime.so", mode,
                lib + "/" + image, suite.startsWith("gui-local-") ? "1000,1000,1000,1000,0,1000,1000,0,1000" : "0,0,0,0,1,1000,1000,0", "--links=" + root + "/.l2s", "--bind=/native:" + lib, "--bind=/sys:/sys",
                "--bind=/proc:/proc", "--bind=/dev:/dev", "--mount=/dev/shm:" + root + "/dev/shm", "--mount=/account:" + homeMount);
        Map<String, String> vars = builder.environment();
        vars.clear();
        vars.put("HOME", "/home");
        vars.put("PATH", "/usr/bin:/bin");
        vars.put("TMPDIR", "/tmp");
        vars.put("LANG", "C");
        vars.put("XDG_RUNTIME_DIR", "/run");
        vars.put("WAYLAND_DISPLAY", "wayland-0");
        vars.put("XDG_SESSION_TYPE", "wayland");
        return builder.directory(root);
    }

    private List<String> measure(String mode, boolean dynamic) throws Exception {
        ProcessBuilder builder = command(mode, dynamic ? "libldguest.so" : "libworkload.so");
        if (dynamic) builder.command().addAll(Arrays.asList("/lib/ld-linux-aarch64.so.1",
                "--library-path", "/lib", "/native/libenumerate.so"));
        else builder.command().add("/native/libworkload.so");
        if (mode.equals("kernel")) builder.command().add("direct");
        Process child = builder.directory(root).redirectErrorStream(true).start();
        String output = new String(child.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        int status = child.waitFor();
        Map<String, Integer> entries = new HashMap<>();
        StringBuilder summary = new StringBuilder();
        for (String line : output.split("\n")) {
            if (line.startsWith("@")) {
                int sep = line.indexOf(' ');
                entries.put(line.substring(sep + 1), Integer.valueOf(line.substring(1, sep)));
            } else summary.append(line).append('\n');
        }
        scans.put(mode, entries);
        report(mode + " status=" + status + "\n" + summary);
        if (status != 0) throw new Exception("child status " + status);
        List<String> results = new ArrayList<>();
        for (String line : output.split("\n")) {
            if (line.contains(" ns=")) results.add(line.substring(0, line.indexOf(" ns=")));
            if (line.startsWith("chaseat ")) results.add(line);
        }
        return results;
    }

    private void report(String line) {
        Bundle report = new Bundle();
        report.putString("stream", "\n" + line + "\n");
        sendStatus(0, report);
    }

    private void prepareTree() throws Exception {
        File tree = new File(root, "project");
        for (int i = 0; i < 256; i++) {
            File dir = new File(tree, "group" + i/16 + "/pkg" + i);
            dir.mkdirs();
            new File(dir, "package.json").createNewFile();
            for (int j = 0; j < 8; j++) new File(dir, "file" + j).createNewFile();
        }
        new File(tree, ".wine/dosdevices").mkdirs();
        new File(tree, ".wine/drive_c").mkdirs();
        new File(tree, ".wine/drive_c/package.json").createNewFile();
        link("project/.wine/dosdevices/c:", "../drive_c");
        Files.write(new File(tree, ".wine/dosdevices/z:").toPath(), new byte[23]);
    }

    private void linkRecovery(String stage) throws Exception {
        String middle = ".l2s/.l2s.interrupted";
        List<String> paths = List.of("fixture/one", "fixture/two", "fixture/three", "fixture/replacement", middle, middle + ".0003",
                middle + ".0002", middle + ".0001", middle + ".next", middle + ".op");
        try {
            ProcessBuilder writer = command("kernel", "liblinkinterrupt.so");
            writer.command().addAll(List.of("/native/liblinkinterrupt.so", stage));
            int killed = writer.start().waitFor();
            if (killed != 137) throw new Exception("writer " + stage + " status=" + killed);
            ProcessBuilder reader = command("local", "libldguest.so");
            reader.command().addAll(List.of("/lib/ld-linux-aarch64.so.1", "--library-path", "/lib",
                    "/native/liblinkcase.so", stage));
            Process child = reader.redirectErrorStream(true).start();
            String output = new String(child.getInputStream().readAllBytes());
            int status = child.waitFor();
            report("recovery " + stage + " writer=" + killed + " status=" + status + " " + output);
            if (status != 0) throw new Exception("link recovery " + stage);
            for (String path : paths)
                if (Files.exists(new File(root, path).toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    throw new Exception("leftover link fixture " + stage);
        } finally {
            for (String path : paths) Files.deleteIfExists(new File(root, path).toPath());
        }
    }

    private void soak() throws Exception {
        File peers = new File(getTargetContext().getCacheDir(), "soak-peers");
        ProcessBuilder b = command("session", "libldguest.so");
        b.command().add(4, peers.getPath());
        b.command().addAll(List.of("/", "/lib/ld-linux-aarch64.so.1", "--library-path", "/lib", "/native/libsoak.so"));
        Process child = b.redirectErrorStream(true).start();
        try (java.io.BufferedReader lines = new java.io.BufferedReader(new java.io.InputStreamReader(child.getInputStream()))) {
            for (String line; (line = lines.readLine()) != null;) report(line);
        }
        int status = child.waitFor();
        Files.deleteIfExists(peers.toPath());
        Files.deleteIfExists(new File(peers.getPath() + ".shm").toPath());
        if (status != 0) throw new Exception("soak status=" + status);
    }

    private void cases() throws Exception {
        if (suite.equals("apps-soak")) {
            soak();
            return;
        }
        if (suite.equals("apps-linkrecovery")) {
            linkRecovery("moved");
            linkRecovery("staged");
            linkRecovery("exec");
            linkRecovery("added");
            linkRecovery("first-swap");
            linkRecovery("first-pending");
            linkRecovery("first-ready");
            linkRecovery("first-published");
            linkRecovery("drop-intent");
            linkRecovery("drop-ready");
            linkRecovery("drop-unlinked");
            linkRecovery("drop-replace");
            return;
        }
        if (suite.equals("apps-native-link")) {
            File source = File.createTempFile("link-source", ".tmp", new File(root, "fixture"));
            File target = new File(source.getPath() + ".alias");
            try {
                Os.link(source.getPath(), target.getPath());
                report("native link same inode=" + Files.isSameFile(source.toPath(), target.toPath())
                        + " names=" + Os.stat(source.getPath()).st_nlink);
            } catch (android.system.ErrnoException error) {
                report("native link errno=" + error.errno);
            } finally {
                Files.deleteIfExists(target.toPath());
                Files.delete(source.toPath());
            }
            return;
        }
        prepareTree();
        if (suite.equals("apps-burst")) {
            // Five concurrent requests observed in a single Tabby renderer, one session.
            compareTool("burst", 5, "-c", "for i in 1 2 3 4 5; do /native/libudevadm.so info -e & p[$i]=$!; done; "
                    + "for pid in \"${p[@]}\"; do wait \"$pid\"; [ $? = 1 ] || exit 2; echo denied; done");
            return;
        }
        if (suite.equals("apps-linkcase") || suite.equals("apps-linkrace")) {
            boolean race = suite.equals("apps-linkrace");
            for (String step : race ? List.of("race") : Arrays.asList("seed", "inspect", "exercise")) {
                ProcessBuilder b = command("local", "libldguest.so");
                b.command().addAll(Arrays.asList("/lib/ld-linux-aarch64.so.1", "--library-path", "/lib", "/native/liblinkcase.so", step));
                Process child = b.redirectErrorStream(true).start();
                String output = new String(child.getInputStream().readAllBytes());
                int status = child.waitFor();
                report("link local " + step + " status=" + status + " " + output);
                if (status != 0) throw new Exception("failed link " + step);
            }
            return;
        }
        compareTool("processcase", 4);
        compareTool("terminal", 1);
        compareTool("socketcase", 1);
        compareTool("signalcase", 3);
        compareTool("watchcase", 1);
        compareTool("pathcase", 1);
        if (suite.equals("apps-resolvecase")) {
            ProcessBuilder b = command("local", "libldguest.so");
            b.command().addAll(Arrays.asList("/lib/ld-linux-aarch64.so.1", "--library-path", "/lib",
                    "/native/libresolvecase.so", "android-srt"));
            Process child = b.redirectErrorStream(true).start();
            String output = new String(child.getInputStream().readAllBytes());
            int status = child.waitFor();
            report("openat2 local status=" + status + " " + output);
            if (status != 0) throw new Exception("failed openat2 compatibility");
            return;
        }
        compareTool("idcase", 3);
        if (suite.equals("apps-threadid")) compareTool("threadid", 1);
        compareTool("peercase", 1);
        if (suite.equals("apps-msgcase")) compareTool("msgcase", 1);
        if (suite.equals("apps-semcase")) compareTool("semcase", 1);
        compareTool("modecase", 1);
        compareTool("rg", 258, "--files", "--hidden", "--no-ignore", "--follow", "-g", "**/package.json", "project");
        compareTool("find", 258, "-L", "project", "-name", "package.json");
        compareTool("bash", 256, "-c", "printf '%s\n' project/group*/pkg*/package.json");
        compareTool("udevadm", 0, "info", "-e");
        compareTool("shmcase", 1);
    }

    private void compareTool(String name, int expected, String... args) throws Exception {
        if (!suite.equals("apps") && !suite.equals("apps-" + name)) return;
        String file = "lib" + (name.equals("burst") ? "bash" : name) + ".so";
        boolean dynamic = !name.equals("rg");
        ProcessBuilder b = command("local", dynamic ? "libldguest.so" : file);
        // Old runtime directories predate ownership attributes.
        if (name.equals("idcase")) {
            new File(root, "run/sudo/ts").mkdirs();
            new File(root, "run/user/1000").mkdirs();
            new File(root, "run/user/10001").mkdirs();
        }
        boolean session = name.equals("terminal") || name.equals("peercase") || name.equals("msgcase")
                || name.equals("semcase") || name.equals("shmcase");
        if (session) {
            b.command().set(1, "session");
            b.command().add(4, new File(getTargetContext().getCacheDir(), "peers").getPath());
            b.command().add("/");
        }
        if (dynamic) b.command().addAll(Arrays.asList("/lib/ld-linux-aarch64.so.1", "--library-path", "/lib"));
        b.command().add("/native/" + file);
        if (session && name.equals("msgcase")) b.command().add("policy");
        b.command().addAll(Arrays.asList(args));
        long start = System.nanoTime();
        Process p = b.start();
        java.util.concurrent.FutureTask<byte[]> stderr = new java.util.concurrent.FutureTask<>(
                () -> p.getErrorStream().readAllBytes());
        new Thread(stderr).start();
        byte[] bytes = p.getInputStream().readAllBytes();
        int status = p.waitFor();
        long elapsed = System.nanoTime() - start;
        String error = new String(stderr.get());
        List<String> lines = new ArrayList<>();
        if (bytes.length > 0) lines.addAll(Arrays.asList(new String(bytes).split("\n")));
        lines.sort(String::compareTo);
        boolean denied = error.contains("Permission denied");
        boolean pass = lines.size() == expected
                && (name.equals("burst") ? status == 0 && error.split("Permission denied", -1).length == 6
                        && lines.stream().allMatch("denied"::equals) : name.equals("udevadm") ? status == 1 && denied : status == 0 && error.isEmpty());
        report(name + " status=" + status + " lines=" + lines.size()
                + " denied=" + denied + " ns=" + elapsed + " pass=" + pass
                + (name.equals("idcase") ? " " + lines : "")
                + ((name.equals("threadid") || name.equals("processcase") || name.equals("terminal") || name.equals("socketcase") || name.equals("signalcase") || name.equals("watchcase") || name.equals("pathcase") || name.equals("idcase") || name.equals("peercase") || name.equals("modecase") || name.equals("msgcase") || name.equals("semcase") || name.equals("shmcase")) ? error : "")
                + (error.startsWith("external SIGSYS") ? " " + error.split("\n")[0] : ""));
        if (session) {
            Files.deleteIfExists(new File(getTargetContext().getCacheDir(), "peers").toPath());
            Files.deleteIfExists(new File(getTargetContext().getCacheDir(), "peers.shm").toPath());
        }
        if (!pass) throw new Exception("failed " + name);
    }

    private ProcessBuilder application(String image, String search) {
        boolean office = image.equals("lo/program/soffice");
        ProcessBuilder builder = command("local", office ? "libbash.so" : "libldguest.so");
        if (office) {
            builder.command().add("/bin/sh");
        }
        if (!office) builder.command().set(2, "desktop/" + image);
        builder.environment().put("LD_LIBRARY_PATH", search);
        builder.command().add("/desktop/" + image);
        return builder;
    }

    private String diagnostic(String text) {
        StringBuilder result = new StringBuilder();
        java.util.regex.Matcher codes = java.util.regex.Pattern.compile(
                "external SIGSYS nr=[0-9]+ data=[0-9]+|[a-zA-Z0-9_+.-]+\\.so[.0-9]*: (?:cannot open|version)|[a-zA-Z_]+\\.c[c]?[:(][0-9]+").matcher(text);
        while (codes.find() && result.length() < 350) result.append(' ').append(codes.group());
        for (String term : new String[]{"FATAL", "assertion", "crashpad", "zygote", "Permission denied",
                "No such file", "Invalid argument", "Bad file descriptor", "posix_spawn", "GPU process",
                "SIGSYS", "ENOENT", "EACCES", "Exception", "Cannot find module", "sandbox", "Gdk-ERROR",
                "Gtk-WARNING", "EPERM", "ENOSYS", "MODULE_NOT_FOUND", "Cannot open display", "wineboot",
                "unimplemented", "stack smashing", "kernel32.dll", "c0000135", "nodrv_CreateWindow"})
            if (text.contains(term)) result.append(' ').append(term);
        return result.toString();
    }

    private static final String WINE = "wine/wine/bin/wine";

    private void wineCommand(ProcessBuilder b, String prefix) {
        String wine = "/desktop/" + WINE;
        Map<String, String> env = b.environment();
        env.put("HOME", "/home/local");
        env.put("WINEPREFIX", prefix);
        env.put("WINESERVER", wine + "server");
        env.put("WINELOADER", wine);
        env.put("WINEARCH", "wow64");
        env.put("WINEFSYNC", "1");
        env.put("FEX_APP_CONFIG_LOCATION", "Z:\\desktop\\wine\\share\\fex-emu\\");
        env.put("LD_LIBRARY_PATH", env.get("LD_LIBRARY_PATH") + ":/desktop/wine/lib");
        env.put("WINEDEBUG", "-all,err+all");
    }

    private void winePackage() throws Exception {
        link("desktop/bin/python", "python3");
        link("desktop/lib", "../lib");
        new File(root, "etc/spatialdesktop").mkdirs();
        org.json.JSONObject patch = new org.json.JSONObject(new String(Files.readAllBytes(new File(root, "wine-package/patch.json").toPath())));
        String version = patch.getString("version");
        org.json.JSONArray effects = patch.getJSONArray("effects");
        for (int index = 0; index < effects.length(); index++) {
            String component = effects.getString(index);
            for (String step : new String[]{"apply", "verify"}) {
                ProcessBuilder b = application("bin/bash", "/desktop/common");
                b.environment().put("LANG", "C.UTF-8");
                b.environment().put("HOME", "/home/local");
                b.command().addAll(Arrays.asList("/wine-package/" + step + ".sh", "260815", version, component));
                long start = System.nanoTime();
                Process child = b.redirectErrorStream(true).start();
                String messages = new String(child.getInputStream().readAllBytes());
                int result = child.waitFor();
                StringBuilder failure = new StringBuilder();
                for (String line : messages.split("\n")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("[A-Za-z]+Error|Errno [0-9]+|line [0-9]+|runtime file differs|Runtime file differs|runtime link differs|Unmanaged|No module named|Traceback").matcher(line);
                    while (m.find()) failure.append(' ').append(m.group());
                }
                report("wine package " + component + " " + step + " status=" + result + " ns=" + (System.nanoTime() - start)
                        + diagnostic(messages) + failure);
                if (result != 0) throw new Exception("wine package " + component + " " + step);
            }
        }
        Files.write(new File(root, "etc/spatialdesktop/.environment-version").toPath(), ("wine=" + version + "\n").getBytes());
    }

    private void gameArgs(ProcessBuilder b, boolean prepare) throws Exception {
        List<String> args = Files.readAllLines(new File(root, "desktop/game.args").toPath());
        b.command().add(args.get(0));
        if (prepare) b.command().addAll(Arrays.asList("--prepare-only", "--reinitialize"));
        b.command().addAll(args.subList(1, args.size()));
    }

    private void prepareGame() throws Exception {
        ProcessBuilder b = application("bin/python3", "/desktop/common");
        b.environment().put("HOME", "/home/local");
        b.environment().put("LANG", "C.UTF-8");
        gameArgs(b, true);
        wineStep(b, "/home/local/.local/share/spatialstudio/wine/prefixes/default", "managed");
    }

    private void winePrefix() throws Exception {
        String prefix = "/home/local/wine-bootstrap";
        new File(root, prefix.substring(1)).getParentFile().mkdirs();
        ProcessBuilder b = application(WINE, "/desktop/common");
        wineCommand(b, prefix);
        Map<String, String> env = b.environment();
        env.put("WINEDLLOVERRIDES", "mscoree,mshtml=");
        int first = b.command().size();
        env.put("WINEBOOTSTRAPMODE", "1");
        b.command().addAll(Arrays.asList("C:\\windows\\system32\\wineboot.exe", "--update"));
        wineStep(b, prefix, "boot-local");
        env.remove("WINEBOOTSTRAPMODE");
        b.command().subList(first, b.command().size()).clear();
        b.command().addAll(Arrays.asList("reg.exe", "add", "HKCU\\Software\\Wine\\Drivers", "/v", "Graphics", "/d", "wayland", "/f"));
        wineStep(b, prefix, "reg-local");
    }

    private void wineStep(ProcessBuilder b, String prefix, String mode) throws Exception {
        long start = System.nanoTime();
        Process child = b.redirectErrorStream(true).start();
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        Thread drain = drain(child, output);
        if (!child.waitFor(120, java.util.concurrent.TimeUnit.SECONDS)) {
            new Thread(child::destroyForcibly).start();
            throw new Exception("wine prefix timeout");
        }
        long elapsed = System.nanoTime() - start;
        drain.join(3000);
        String text = output.toString();
        File dir = new File(root, prefix.substring(1));
        boolean registry = new File(dir, "system.reg").isFile();
        report("kernel32 x64=" + new File(dir, "drive_c/windows/system32/kernel32.dll").isFile()
                + " x86=" + new File(dir, "drive_c/windows/syswow64/kernel32.dll").isFile());
        report("wine-prefix " + mode + " status=" + child.exitValue() + " ns=" + elapsed
                + " registry=" + registry + diagnostic(text));
        if (!registry || child.exitValue() != 0) throw new Exception("wine prefix failed");
    }

    private void desktop() throws Exception {
        boolean pass = true;
        for (String item : new String[]{"firefox/firefox", "lo/program/soffice", "code/code", "tabby/tabby", WINE}) {
            String name = item.startsWith("lo/") ? "office" : item.split("/")[0];
            if (!suite.equals("desktop") && !suite.equals("desktop-" + name)) continue;
            if (name.equals("code")) prepareTree();
            String search = "/desktop/" + item.substring(0, item.lastIndexOf('/')) + ":/desktop/common";
            ProcessBuilder b = application(item, search);
            if (name.equals("code")) {
                b.environment().put("ELECTRON_RUN_AS_NODE", "1");
                b.command().addAll(Arrays.asList("-e",
                        "const fs=require('fs'); const paths=fs.readdirSync('project',{recursive:true});"
                        + "console.log('items='+paths.filter(p=>p.endsWith('package.json')).length);"
                        + "console.log(process.versions.electron)"));
            } else {
                if (name.equals("wine")) wineCommand(b, "/home/local/wine-bootstrap");
                if (name.equals("tabby"))
                    b.command().addAll(Files.readAllLines(new File(root, "desktop/tabby.args").toPath()));
                b.command().add("--version");
            }
            long start = System.nanoTime();
            Process child = b.redirectErrorStream(true).start();
            String text = new String(child.getInputStream().readAllBytes());
            int status = child.waitFor();
            long elapsed = System.nanoTime() - start;
            java.util.regex.Matcher version = java.util.regex.Pattern.compile("[0-9]+(?:\\.[0-9]+){2,3}").matcher(text);
            String value = version.find() ? version.group() : "";
            if (name.equals("wine")) {
                version = java.util.regex.Pattern.compile("wine-[0-9.]+").matcher(text);
                value = version.find() ? version.group() : "";
            }
            if (name.equals("code")) pass &= text.contains("items=258");
            pass &= status == 0 && !value.isEmpty() && !text.contains("FATAL");
            report(name + " status=" + status + " ns=" + elapsed + " version=" + value + diagnostic(text));
        }
        if (!pass) throw new Exception("application comparison failed");
    }

    private Thread drain(Process child, java.io.ByteArrayOutputStream captured) {
        Thread drain = new Thread(() -> {
                byte[] buf = new byte[4096];
                try (java.io.InputStream stream = child.getInputStream()) {
                    int n;
                    while ((n = stream.read(buf)) != -1)
                        if (captured.size() < 65536) captured.write(buf, 0, n);
                } catch (java.io.IOException e) {
                    if (child.isAlive()) report("diagnostic stream interrupted");
                }
            });
        drain.setDaemon(true);
        drain.start();
        return drain;
    }

    private void gui() throws Exception {
        String[] parts = suite.split("-");
        String name = parts[2];
        String item;
        switch (name) {
            case "vk": case "egl": item = "bin/guest-" + name + "-probe"; break;
            case "game": item = "bin/python3"; break;
            case "wine": item = WINE; break;
            case "foot": item = "bin/foot"; break;
            case "writer": case "calc": case "office": item = "lo/program/soffice"; break;
            case "code": item = "code/code"; break;
            case "tabby": item = "tabby/tabby"; break;
            case "firefox": item = "firefox/firefox"; break;
            default: throw new Exception("unknown test");
        }
        boolean office = item.equals("lo/program/soffice");
        String search = "/desktop/" + item.substring(0, item.lastIndexOf('/')) + ":/desktop/gpu/lib:/desktop/common";
        ProcessBuilder b = application(item, search);
        Map<String, String> env = b.environment();
        env.put("LANG","C.UTF-8");
        String home = "/home/local";
        new File(root, home.substring(1) + "/.cache").mkdirs();
        env.put("HOME", home);
        env.put("USER", "lab");
        env.put("SHELL", "/bin/bash");
        env.put("GDK_BACKEND", "wayland");
        if (office) {
            env.put("SAL_USE_VCLPLUGIN", "gtk3");
            b.command().add("-env:UserInstallation=file://" + home + "/office-clean");
        }
        if (name.equals("game")) gameArgs(b, false);
        if (name.equals("wine")) {
            wineCommand(b, home + "/wine-bootstrap");
            b.command().add("notepad.exe");
        }
        env.put("MOZ_ENABLE_WAYLAND", "1");
        env.put("ELECTRON_OZONE_PLATFORM_HINT", "wayland");
        env.put("XKB_CONFIG_ROOT", "/desktop/xkb");
        env.put("XDG_DATA_DIRS", "/desktop/share:/usr/share");
        env.put("FONTCONFIG_FILE", "/etc/fonts/fonts.conf");
        env.put("VK_DRIVER_FILES", "/desktop/gpu/share/vulkan/icd.d/spatial_freedreno.json");
        env.put("__EGL_VENDOR_LIBRARY_FILENAMES", "/desktop/gpu/share/glvnd/egl_vendor.d/50_spatial.json");
        env.put("MESA_LOADER_DRIVER_OVERRIDE", "zink");
        if (name.equals("tabby") || name.equals("code"))
            b.command().addAll(Files.readAllLines(new File(root, "desktop/" + name + ".args").toPath()));
        if (name.equals("code") && parts.length > 3)
            b.command().add("--user-data-dir=" + home + "/code-terminal-managed");
        if (name.equals("tabby")) b.command().add("--enable-logging=stderr");
        if (office) b.command().addAll(Arrays.asList("--nologo", name.equals("office") ? "--impress" : "--" + name));
        boolean gpu = name.equals("vk") || name.equals("egl");
        if (gpu) b.command().addAll(Arrays.asList("solid", "0", "255", "0"));
        if (name.equals("firefox")) {
            Files.write(new File(root, "fixture/page.html").toPath(),
                    ("<!doctype html><title>Runtime lab</title><body style='background:#104476;color:white;font:48px sans-serif'>"
                    + "<script>document.body.textContent='Offline page ready '+(6*7)</script></body>").getBytes());
            b.command().add("file:///fixture/page.html");
        }
        if (name.equals("foot")) b.command().addAll(Arrays.asList("/bin/bash", "--noprofile", "--norc"));
        try (LabImages images = new LabImages(getTargetContext()); LabDisplay display = new LabDisplay(root)) {
            long start = System.nanoTime();
            Process child = b.redirectErrorStream(true).start();
            java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
            Thread drain = drain(child, captured);
            String observation;
            try {
                observation = display.run(child, parts.length > 3 ? parts[3] : name, start);
            } finally {
                if (child.isAlive()) new Thread(child::destroyForcibly).start();
                drain.join(1000);
            }
            if (name.equals("code")) {
                java.util.regex.Matcher missing = java.util.regex.Pattern.compile("Cannot find module ['\"]([A-Za-z0-9_./@-]+)").matcher(captured.toString());
                if (missing.find()) report("module " + new File(missing.group(1)).getName());
            }
            if (gpu) for (String line : captured.toString().split("\n"))
                if (line.startsWith(name + "-probe")) report(line);
            report(suite + " " + observation + diagnostic(captured.toString()));
            if (name.equals("tabby") && parts.length > 3 && observation.contains("changeNs=-1 ")) throw new Exception("no action response");
            if (!observation.contains("pixels=true")) throw new Exception("no content frame");
            if (!observation.endsWith("fatal=0 status=0")) throw new Exception("abnormal exit");
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            root = getTargetContext().getFilesDir();
            lib = getTargetContext().getApplicationInfo().nativeLibraryDir;
            for (String dir : new String[]{"fixture", "account", ".l2s", "sys", "proc", "dev/shm", "tmp", "lib", "opt"})
                new File(root, dir).mkdirs();
            Files.write(new File(root, "fixture/file").toPath(), new byte[]{'x'});
            new File(root, "usr").mkdirs();
            link("usr/lib", "../lib");
            link("fixture/link", "file");
            link("native", lib);
            link("lib/libc.so.6", "../native/libcguest.so");
            link("lib/ld-linux-aarch64.so.1", "../native/libldguest.so");
            link("lib/libgcc_s.so.1", "../native/libgccguest.so");
            boolean appCases = new File(lib, "libudevadm.so").exists();
            String systemd = appCases ? "libsystemd-shared-262.1-1.so" : "libsystemd-shared-261.2-1.so";
            link("lib/" + systemd, "../native/" + systemd);
            if (appCases) {
                link("lib/libncursesw.so.6", "../native/libncursesguest.so");
                link("lib/libreadline.so.8", "../native/libreadlineguest.so");
                link("lib/libm.so.6", "../native/libmguest.so");
            }
            new File(root, "home/.cache").mkdirs();
            if (suite.startsWith("gui-local-") || suite.startsWith("desktop") || suite.equals("prefix-local") || suite.startsWith("wine-")) {
                for (File image : new File(root, "desktop/common").listFiles()) {
                    String path = "lib/" + image.getName();
                    if (!new File(root, path).exists()) link(path, "../desktop/common/" + image.getName());
                }
                link("bin", "desktop/bin");
                link("desktop/bin/sh", "bash");
                link("usr/share", "../desktop/share");
                link("usr/libexec", "../desktop/libexec");
                link("usr/bin", "../desktop/bin");
                link("desktop/share/fonts", "../fonts");
                link("desktop/bin/udevadm", "../../native/libudevadm.so");
                new File(root, "etc").mkdirs();
                link("etc/fonts", "../desktop/etc/fonts");
                int uid = suite.startsWith("gui-local-") ? 1000 : 0;
                Files.write(new File(root, "etc/hosts").toPath(), "127.0.0.1 localhost\n::1 localhost\n".getBytes());
                Files.write(new File(root, "etc/shells").toPath(), "/bin/sh\n/bin/bash\n".getBytes());
                Files.write(new File(root, "etc/passwd").toPath(), ("lab:x:" + uid + ":" + uid + ":lab:/home:/bin/bash\n"
                        + (uid == 1000 ? "" : "guest:x:1000:1000:guest:/home/local:/bin/bash\n")).getBytes());
            }
            if (suite.equals("wine-package") || suite.equals("wine-prepare")) {
                if (suite.equals("wine-package")) winePackage();
                else prepareGame();
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (suite.equals("prefix-local")) {
                winePrefix();
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (suite.startsWith("gui-local-")) {
                gui();
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (suite.equals("checker")) {
                try (LabDisplay display = new LabDisplay(root)) {
                    ProcessBuilder b = command("local", "libchecker.so");
                    b.command().addAll(Arrays.asList("/native/libchecker.so", "checker"));
                    long start = System.nanoTime();
                    Process child = b.redirectErrorStream(true).start();
                    report(display.run(child, "checker", start));
                }
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (suite.startsWith("apps") || suite.startsWith("desktop")) {
                if (suite.startsWith("desktop")) desktop();
                else cases();
                result.putString("stream", "completed " + suite + "\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            String differences = "";
            if (!suite.equals("dynamic")) {
                List<String> kernel = measure("kernel", false);
                List<String> after = measure("local", false);
                Map<String, Integer> raw = scans.get("kernel");
                boolean nativeMatch = !raw.isEmpty() && raw.equals(scans.get("local"));
                report("kernel match=" + nativeMatch + " paths=" + raw.size());
                if (!after.containsAll(kernel) || !nativeMatch) differences += " kernel";
            }
            if (!suite.equals("static")) {
                measure("local", true);
            }
            if (!differences.isEmpty()) throw new Exception("different workload results" + differences);
            result.putString("stream", "completed " + suite + "\n");
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("stream", e.toString() + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
