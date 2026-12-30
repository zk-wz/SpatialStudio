package com.zkwz.spatialstudio.runtimelab;

import android.graphics.PixelFormat;
import android.graphics.Bitmap;
import java.io.FileOutputStream;
import android.media.Image;
import android.media.ImageReader;
import com.zkwz.spatialstudio.compositor.CompositorNative;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/** Debug sink for the project's Smithay renderer. No clipboard, audio or user windows. */
final class LabDisplay implements CompositorNative.CompositorListener, AutoCloseable {
    private final CompositorNative compositor = CompositorNative.INSTANCE;
    private final AtomicReference<String> window = new AtomicReference<>();
    private volatile int revision;
    private volatile int fatal;
    private volatile ImageReader reader;
    private long handle;
    private volatile long failedHandle;
    private int frames;
    private boolean pixels;
    private boolean greenProbe;
    private boolean game;
    private final File preview;
    private Bitmap frame;

    LabDisplay(File root) throws Exception {
        preview = new File(root, "lab-frame.png");
        java.nio.file.Files.deleteIfExists(preview.toPath());
        File socket = new File(root, "run");
        socket.mkdirs();
        String config = new JSONObject().put("socketDir", socket.getPath())
                .put("xkbConfigRoot", new File(root, "desktop/xkb").getPath())
                .put("readbackEnabled", false).put("windowWidth", 1920)
                .put("windowHeight", 1080).put("maxWindows", 1).toString();
        String response = compositor.nativeStart(config, this);
        if (!new JSONObject(response).getBoolean("ok")) throw new Exception("compositor startup " + response);
    }

    private boolean inspect(boolean checker) {
        try (Image image = reader.acquireLatestImage()) {
            if (image == null) return false;
            ++frames;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            if (!checker && !greenProbe) {
                int stride = plane.getRowStride() / plane.getPixelStride();
                if (frame == null) frame = Bitmap.createBitmap(stride, image.getHeight(), Bitmap.Config.ARGB_8888);
                frame.copyPixelsFromBuffer(buf.duplicate());
            }
            int first = -1, light = 0, dark = 0, distinct = 0, greenPixels = 0, colorful = 0;
            for (int y = 16; y < image.getHeight(); y += 32) {
                for (int x = 16; x < image.getWidth(); x += 32) {
                    int offset = y * plane.getRowStride() + x * plane.getPixelStride();
                    int red = buf.get(offset) & 255, green = buf.get(offset + 1) & 255, blue = buf.get(offset + 2) & 255;
                    int color = red * 65536 + green * 256 + blue;
                    if (first < 0) first = color;
                    if (color != first) distinct++;
                    if (game && Math.max(Math.abs(red - green), Math.abs(blue - green)) > 38) colorful++;
                    if (color == 0x00ff00) greenPixels++;
                    if (color == 0x102030) dark++;
                    if (color == 0xf0e0d0) light++;
                }
            }
            if (game) return colorful > 500;
            if (greenProbe) return greenPixels > 500;
            return checker ? light > 500 && dark > 500 : distinct > 20;
        }
    }

    private void key(String id, int code, boolean down) {
        compositor.nativeKey(id, code, down, (int)android.os.SystemClock.uptimeMillis());
    }

    private void type(String id, int... keys) {
        for (int key : keys) {
            key(id, key, true);
            key(id, key, false);
        }
    }

    String run(Process child, String name, long start) throws Exception {
        game = name.equals("game");
        boolean checker = name.equals("checker");
        greenProbe = name.equals("vk") || name.equals("egl");
        boolean sent = false;
        boolean profiles = name.equals("profiles"), terminal = name.equals("terminal");
        boolean pointer = profiles || terminal;
        boolean shell = name.equals("shell");
        boolean editor = name.equals("code") || shell;
        boolean typed = false;
        boolean dismissed = false;
        long action = 0, changed = 0, ready = 0;
        int[] original = new int[48 * 23];
        long firstFrame = 0;
        while (child.isAlive() && fatal == 0 && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(game ? 200 : pointer ? 68 : shell ? 32 : 20)) {
            String id = window.get();
            if (id != null && reader == null) {
                reader = ImageReader.newInstance(1920, 1080, PixelFormat.RGBA_8888, 3);
                handle = compositor.nativeSurfaceReady(id, reader.getSurface(), 1920, 1080, 0, revision, 1920, 1080);
                if (handle == 0) throw new Exception("SurfaceReady not queued");
                compositor.nativeSetWindowVisibility(id, 2);
                compositor.nativeFocus(id, true);
            }
            if (reader != null && inspect(checker) && !pixels) {
                pixels = true;
                firstFrame = System.nanoTime() - start;
                if (checker || greenProbe) break;
            }
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start - firstFrame);
            if (pointer && pixels) {
                // The test account always starts on the English Tabby welcome page.
                if (ready == 0) {
                    int bright = 0;
                    for (int x = 870; x < 1050; x += 4)
                        if ((frame.getPixel(x, 775) & 255) > 180) bright++;
                    if (bright > 30) ready = System.nanoTime();
                }
                if (ready != 0 && action == 0 && System.nanoTime() - ready > 1000000000L) {
                    for (int i = 0; i < original.length; i++)
                        original[i] = frame.getPixel(16 + i % 48 * 40, 72 + i / 48 * 40);
                    int now = (int)android.os.SystemClock.uptimeMillis();
                    compositor.nativePointerMotion(id, profiles ? 269 : 223, 18, now);
                    compositor.nativePointerFrame(id, now);
                    action = System.nanoTime();
                    compositor.nativePointerButton(id, 272, true, now);
                    compositor.nativePointerFrame(id, now);
                    Thread.sleep(40);
                    compositor.nativePointerButton(id, 272, false, now + 40);
                    compositor.nativePointerFrame(id, now + 40);
                }
                if (action > 0 && changed == 0) {
                    int count = 0;
                    for (int i = 0; i < original.length; i++)
                        if (original[i] != frame.getPixel(16 + i % 48 * 40, 72 + i / 48 * 40)) ++count;
                    if (count > 30) changed = System.nanoTime();
                }
                if (terminal && !sent && changed > 0 && System.nanoTime() - changed > 1500000000L) {
                    type(id, 25, 17, 32, 28); // pwd
                    sent = true;
                }
                if ((changed > 0 && System.nanoTime() - changed > (terminal ? 3500000000L : 2000000000L))
                        || (action > 0 && System.nanoTime() - action > 42000000000L)) break;
                Thread.sleep(16);
                continue;
            }
            if (shell && pixels && !dismissed && elapsed > 5700) {
                // The fresh profile may show the optional sign-in dialog after the first frame.
                int blue = 0;
                for (int y = 280; y < 428; y += 4)
                    for (int x = 330; x < 478; x += 4) {
                        int c = frame.getPixel(x, y);
                        if ((c & 255) - ((c >> 16) & 255) > 100) ++blue;
                    }
                if (blue > 180) {
                    int now = (int)android.os.SystemClock.uptimeMillis();
                    compositor.nativePointerMotion(id, 945, 649, now);
                    compositor.nativePointerFrame(id, now);
                    compositor.nativePointerButton(id, 272, true, now);
                    compositor.nativePointerFrame(id, now);
                    Thread.sleep(40);
                    compositor.nativePointerButton(id, 272, false, now + 40);
                    compositor.nativePointerFrame(id, now + 40);
                    dismissed = true;
                    ready = System.nanoTime();
                } else if (elapsed > 8500) {
                    dismissed = true;
                    ready = System.nanoTime();
                }
            }
            if (pixels && !sent && (shell ? dismissed && System.nanoTime() - ready > 3500000000L : elapsed > (editor ? 7500 : 3000))) {
                if (editor) {
                    key(id, 29, true);
                    key(id, shell ? 41 : 49, true);
                    key(id, shell ? 41 : 49, false);
                    key(id, 29, false);
                } else if (name.equals("foot")) {
                    type(id, 25, 17, 32, 28);
                }
                sent = true;
            }
            if (shell && sent && !typed && System.nanoTime() - ready > 8000000000L) {
                type(id, 25, 17, 32, 28);
                typed = true;
            }
            if (shell && typed && System.nanoTime() - ready > 12000000000L) break;
            if (!shell && pixels && elapsed > (game ? 10000 : name.equals("tabby") ? 15500 : editor ? 11000 : 5500)) break;
            Thread.sleep(16);
        }
        String id = window.get();
        if (frame != null) {
            try (FileOutputStream stream = new FileOutputStream(preview)) {
                Bitmap.createScaledBitmap(frame, 960, 540, true).compress(Bitmap.CompressFormat.PNG, 100, stream);
            }
        }
        String timing = "requested=" + (id != null) + " attached=" + (handle > 0 && handle != failedHandle && frames > 0) + " frames=" + frames
                + " clicked=" + (action != 0) + " changeNs=" + (changed == 0 ? -1 : changed - action)
                + " pixels=" + pixels + " firstNs=" + firstFrame;
        if (id != null && (terminal || name.equals("foot")) && sent) {
            type(id, 18, 45, 23, 20, 28); // exit the disposable shell before closing its window
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            while (child.isAlive() && System.nanoTime() < end) {
                inspect(true);
                Thread.sleep(16);
            }
        }
        if (id != null && child.isAlive()) compositor.nativeRequestApplicationClose(id);
        long closing = System.nanoTime();
        while (child.isAlive() && System.nanoTime() - closing < TimeUnit.SECONDS.toNanos(game ? 15 : 3)) {
            if (reader != null) inspect(true);
            Thread.sleep(16);
        }
        if (child.isAlive()) {
            // A surviving child may hold the pipe open while destroy() closes the Java stream.
            Thread cleanup = new Thread(child::destroy);
            cleanup.setDaemon(true);
            cleanup.start();
            if (!child.waitFor(1, TimeUnit.SECONDS)) {
                Thread force = new Thread(child::destroyForcibly);
                force.setDaemon(true);
                force.start();
                if (!child.waitFor(1, TimeUnit.SECONDS)) throw new Exception(timing + " guest close timed out");
            }
        }
        return timing + " fatal=" + fatal + " status=" + child.exitValue();
    }

    public void close() {
        if (handle > 0) compositor.nativeSurfaceGone(window.get(), handle);
        compositor.nativeStop();
        if (reader != null) reader.close();
    }

    public int onWindowRequest(String id, String appId, int pid, String parent, int width, int height,
            int naturalWidth, int naturalHeight, int minW, int minH, int maxW, int maxH, int rev, boolean preparing) {
        revision = rev;
        window.compareAndSet(null, id);
        return CompositorNative.REQUEST_DYNAMIC; // The offscreen lab has no application catalog.
    }
    public void onFatal(int code, String detail) { fatal = code; }
    public boolean onWindowSurfaceAttachFailed(String id, long handle, int rev) {
        if (id.equals(window.get()) && rev == revision) {
            failedHandle = handle;
            fatal = 5003;
        }
        return true;
    }
    public boolean onWindowFrameSubmitted(String id, long handle, int rev, long serial, int x, int y, int w, int h, int l, int t, int rw, int rh) {
        compositor.nativeFramePresented(id, handle, serial, id.equals(window.get()) && rev == revision && reader != null);
        return true;
    }
    public void onWindowResizeRequest(String id, int w, int h, boolean overflow) {}
    public boolean onWindowClose(String id) {
        compositor.nativeCloseWindow(id);
        return true;
    }
    public void onWindowUnmapped(String id, int rev) {}
    public void onWindowMinimizeRequest(String id, int rev) {}
    public void onCloseEscalated(String id, String launch, String stage) {}
    public void onWindowParentChanged(String id, String parent) {}
    public void onWindowPresentationChanged(String id, boolean embedded, int rev) {}
    public void onWindowMetadataChanged(String id, String app, String title) {}
    public void onWindowRejected(String id, String reason) {}
    public void onImeEnable(String id, int purpose, int hint) {}
    public void onImeDisable(String id) {}
    public void onImeCursor(String id, int x, int y, int w, int h, int bw, int bh) {}
    public void onGuestCopy(byte[] data, String mime, long copiedAt, boolean system, boolean history) {}
    public void onDragStarted(String drag, String id, int button) {}
    public void onDragEnded(String drag, boolean accepted) {}
    public void onDragIcon(String drag, int w, int h, byte[] data) {}
}
