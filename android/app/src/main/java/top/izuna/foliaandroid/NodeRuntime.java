package top.izuna.foliaandroid;

import android.content.Context;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Unpacks the bundled Node.js music-source backends (assets/nodeapp.zip) into the app's private
 * files directory on first launch, then boots them on the bundled Node 22 runtime (libnode.so).
 *
 * The runtime state is kept in static fields so the in-app diagnostics screen (/__diag/logs) can
 * report it when something went wrong on a real device.
 */
public final class NodeRuntime {
    private static final String TAG = "FoliaNode";
    public static final String MARKER = "nodeapp-v8.ok";
    private static boolean started = false;

    /** idle | extracting | starting | exited | failed */
    public static volatile String state = "idle";
    public static volatile int exitCode = Integer.MIN_VALUE;
    public static volatile String lastError = "";
    public static volatile File appDir = null;

    private NodeRuntime() {}

    public static File getAppDir() { return appDir; }

    public static synchronized void startAsync(final Context context) {
        if (started) return;
        started = true;
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                File files = app.getFilesDir();
                File dir = new File(files, "nodeapp");
                appDir = dir;
                File marker = new File(dir, MARKER);
                if (!marker.exists()) {
                    state = "extracting";
                    Log.i(TAG, "extracting node app ...");
                    deleteRec(dir);
                    dir.mkdirs();
                    long t0 = System.currentTimeMillis();
                    int n = 0;
                    byte[] buf = new byte[65536];
                    try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(app.getAssets().open("nodeapp.zip"), 65536))) {
                        ZipEntry e;
                        String base = files.getCanonicalPath();
                        while ((e = zis.getNextEntry()) != null) {
                            File out = new File(files, e.getName());
                            if (!out.getCanonicalPath().startsWith(base + File.separator)) continue;
                            if (e.isDirectory()) {
                                out.mkdirs();
                            } else {
                                File parent = out.getParentFile();
                                if (parent != null) parent.mkdirs();
                                try (FileOutputStream fos = new FileOutputStream(out)) {
                                    int r;
                                    while ((r = zis.read(buf)) > 0) fos.write(buf, 0, r);
                                }
                                n++;
                            }
                        }
                    }
                    marker.createNewFile();
                    Log.i(TAG, "extracted " + n + " files in " + (System.currentTimeMillis() - t0) + "ms");
                }
                File tmp = new File(dir, ".tmp");
                tmp.mkdirs();
                File main = new File(dir, "main.js");
                String nodePath = dir.getAbsolutePath() + ":" + new File(dir, "node_modules").getAbsolutePath();
                state = "starting";
                Log.i(TAG, "starting node: " + main);
                int code = NodeBridge.startNode(new String[]{"node", main.getAbsolutePath()}, nodePath, tmp.getAbsolutePath(), true);
                state = "exited";
                exitCode = code;
                Log.w(TAG, "node exited with code " + code);
            } catch (Throwable t) {
                state = "failed";
                lastError = t.toString() + (t.getCause() != null ? " <- " + t.getCause() : "");
                Log.e(TAG, "node runtime failed", t);
            }
        }, "folia-node").start();
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
