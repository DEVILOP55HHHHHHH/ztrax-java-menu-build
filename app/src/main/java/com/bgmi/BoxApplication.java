package com.bgmi;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import com.bgmi.Component.EspSettings;
import com.bgmi.Component.IpcBridge;
import com.bgmi.utils.Prefs;

import net_62v.external.IMundoProcessCallback;
import net_62v.external.MetaActivationManager;
import net_62v.external.MetaCore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class BoxApplication extends Application implements IMundoProcessCallback {

    private static final String TAG = "BoxApplication";
    public static BoxApplication gApp;
    public static volatile boolean sSdkActivated = false;
    private static volatile boolean sLibLoaded = false;
    private static volatile boolean sNativeLoaded = false;
    private static volatile boolean sLoadEngineLib = false; // default OFF: heavy lib black-screens on launch
    private static volatile IpcBridge sIpcBridge;

    public static BoxApplication get() {
        return gApp;
    }

    /** Debug log that also lands in public Download so it can be read without ADB. */
    public static void debugLog(String tag, String msg) {
        try {
            Log.i(tag, msg);
            File f = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "ztrax_debug.log");
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((ts + " I/" + tag + ": " + msg + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {}
    }

    public static void debugLog(String tag, String msg, Throwable t) {
        StringWriter sw = new StringWriter();
        try (PrintWriter pw = new PrintWriter(sw)) { t.printStackTrace(pw); }
        debugLog(tag, msg + "\n" + sw);
    }

    private static final String[] SUPPORTED_PACKAGES = {
            "com.pubg.imobile",
            "com.krafton.bgmilite",
            "com.tencent.ig"
    };

    static {
        try {
            System.loadLibrary("PRIVATE_SRC_FILES");
            sNativeLoaded = true;
            Log.i(TAG, "Bundled IPC client loaded offline from libPRIVATE_SRC_FILES.so");
        } catch (Throwable t) {
            Log.e(TAG, "loadLibrary PRIVATE_SRC_FILES failed: " + t.getMessage());
        }
    }

    public static native String getSdkKey();

    // Native IPC client (lib side) — connects to the Java belive_esp socket.
    public static native void nativeIpcStart();
    public static native void nativeIpcStop();
    public static native boolean nativeIpcIsConnected();
    public static native String nativeIpcAuthInfo();

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        try {
            new Prefs(base);
            MetaCore.attachMetaBase(base);
            MetaCore.setProcessLifecycleCallback(this);
        } catch (Throwable e) {
            Log.e(TAG, "attachBaseContext error: " + e.getMessage(), e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        gApp = this;
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            debugLog(TAG, "MAIN CRASH in [" + (thread != null ? thread.getName() : "unknown") + "]", throwable);
        });
        debugLog(TAG, "onCreate main process start, pid=" + android.os.Process.myPid());
        quarantineCrashLibs();
        try {
            boolean isMainProcess = true;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                String proc = Application.getProcessName();
                if (proc != null && !proc.equals(getPackageName())) {
                    isMainProcess = false;
                }
            }
            if (isMainProcess) {
                MetaActivationManager.activateSdk(getSdkKey());
                sSdkActivated = true;
                // No engine download / seeding. The belive_esp client is already
                // compiled into libPRIVATE_SRC_FILES.so and is loaded offline at
                // app startup. Seeding the heavy libbgmi.so made the game launch
                // black-screen on this device, so it is disabled by default.
                purgeHeavyEngineLib();
                startIpcBridge();
            }
        } catch (Throwable e) {
            debugLog(TAG, "MetaActivationManager error", e);
        }
    }

    /**
     * The downloaded engine plugin calls system()/posix_spawn() from a JNI thread
     * inside the virtual game. On this device libsigchain resets SIGSEGV to
     * SIG_DFL for the spawned children, producing a repeated crash loop.
     * Quarantine it from every supported virtual app before any launch.
     */
    private void quarantineCrashLibs() {
        try {
            for (String pkg : SUPPORTED_PACKAGES) {
                File libDir = new File("/data/user/0/" + getPackageName()
                        + "/app_interior/" + pkg + "/lib");
                if (!libDir.isDirectory()) continue;
                String[] bad = {"libARSHENGINE.so", "libplugin_helper.so"};
                for (String name : bad) {
                    File f = new File(libDir, name);
                    if (!f.exists() || !f.isFile()) continue;
                    File disabled = new File(libDir, name + ".disabled");
                    if (disabled.exists()) disabled.delete();
                    boolean ok = f.renameTo(disabled);
                    debugLog(TAG, "Quarantined " + name + " for " + pkg + ": " + ok);
                }
            }
        } catch (Throwable t) {
            debugLog(TAG, "quarantineCrashLibs failed", t);
        }
    }

    /** Remove any previously seeded heavy engine plugin so the game launches clean. */
    private static void purgeHeavyEngineLib() {
        try {
            File loaderDir = new File(gApp.getFilesDir(), "loader");
            File[] files = loaderDir.listFiles();
            if (files == null) return;
            for (File f : files) {
                String n = f.getName();
                boolean heavy = n.equals("libbgmi.so") || n.equals("libpubgm.so") || n.equals("libplugin_helper.so");
                if (heavy && f.isFile() && f.delete()) {
                    debugLog(TAG, "Removed heavy engine plugin (black-screen fix): " + n);
                }
            }
        } catch (Throwable t) {
            debugLog(TAG, "purgeHeavyEngineLib: " + t.getMessage(), t);
        }
    }

    /** Java IPC bridge — same socket and frame protocol as the FXC_DEVIL Java source. */
    public static void startIpcBridge() {
        if (sIpcBridge != null) return;
        try {
            IpcBridge bridge = new IpcBridge(data -> {
                // frame received from native lib, kept in Java
            });
            bridge.start();
            bridge.sendSettings(new EspSettings());
            sIpcBridge = bridge;
            debugLog(TAG, "IpcBridge started on socket belive_esp (waiting for lib client)");
            // Start the bundled native client (offline, no download). It connects
            // to the bridge above and keeps the socket LINKED from app start.
            try {
                nativeIpcStart();
                debugLog(TAG, "nativeIpcStart: bundled socket client started offline");
            } catch (Throwable t) {
                debugLog(TAG, "nativeIpcStart failed", t);
            }
        } catch (Throwable t) {
            debugLog(TAG, "IpcBridge start failed", t);
        }
    }

    /**
     * The engine library (native belive_esp client) is bundled in assets because
     * the hard-coded remote download URL is broken. Seed it into filesDir/loader
     * so AppManager.hasEngineLib() passes and the virtual game can load it.
     */
    private static void ensureEngineLibrary() {
        try {
            File loaderDir = new File(gApp.getFilesDir(), "loader");
            if (!loaderDir.exists() && !loaderDir.mkdirs()) return;
            File target = new File(loaderDir, "libbgmi.so");
            // Keep an existing (downloaded) engine, but replace a missing/truncated one.
            if (target.exists() && target.isFile() && target.length() > 1024 * 1024) return;
            try (InputStream in = gApp.getAssets().open("engine/libbgmi.so");
                 FileOutputStream out = new FileOutputStream(target, false)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            }
            target.setReadable(true, false);
            target.setExecutable(true, false);
            Log.i(TAG, "Engine library seeded from assets: " + target.getAbsolutePath());
        } catch (Throwable t) {
            Log.e(TAG, "ensureEngineLibrary failed: " + t.getMessage());
        }
    }

    /** Shared bridge used by the floating menu (single server on belive_esp). */
    public static IpcBridge getIpcBridge() {
        return sIpcBridge;
    }

    /** True when the bundled native lib (with the IPC client) loaded successfully. */
    public static boolean isLibReady() {
        return sNativeLoaded;
    }

    /** Optional: enable the heavy engine lib inside the virtual game (may black-screen). */
    public static void setEngineLibLoading(boolean enabled) {
        sLoadEngineLib = enabled;
    }

    /** Forward a settings snapshot from the Java menu to the connected native lib. */
    public static void sendSettings(EspSettings settings) {
        if (settings == null) return;
        startIpcBridge();
        IpcBridge bridge = sIpcBridge;
        if (bridge != null) {
            bridge.sendSettings(settings);
            Log.d(TAG, "sendSettings -> belive_esp");
        }
    }

    /** True when the native client currently holds the IPC socket. */
    public static boolean isIpcConnected() {
        IpcBridge bridge = sIpcBridge;
        if (bridge != null && bridge.isClientConnected()) return true;
        try {
            return nativeIpcIsConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Called by IpcBridge when native side sends FRAME_AUTH_REQUEST. */
    public static String getJniAuthMessage() {
        return AuthState.getMessage();
    }

    public static String getJniAuthExpiryText() {
        return AuthState.getExpiry();
    }

    public static boolean isJniAuthWindowActive() {
        return AuthState.isActive();
    }

    @Override
    public void onCreate(String packageName, String processName) {
        try {
            Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
                debugLog(TAG, "VIRTUAL CRASH in [" + (thread != null ? thread.getName() : "unknown") + "]", throwable);
            });
            debugLog(TAG, "virtual onCreate callback pkg=" + packageName + " process=" + processName);

            if (packageName == null) return;
            if (processName != null && !processName.equals(packageName)) {
                return;
            }

            // Crash guard: the downloaded engine plugin (libARSHENGINE.so) calls
            // system()/posix_spawn() from a JNI thread inside the virtual game.
            // On this device libsigchain resets SIGSEGV to SIG_DFL for those
            // spawned children, producing an endless crash loop. Quarantine it
            // before the game's Application can load it.
            try {
                File interiorLib = new File("/data/user/0/" + getPackageName()
                        + "/app_interior/" + packageName + "/lib");
                String[] bad = {"libARSHENGINE.so", "libplugin_helper.so"};
                for (String name : bad) {
                    File f = new File(interiorLib, name);
                    if (f.exists() && f.isFile()) {
                        File disabled = new File(interiorLib, name + ".disabled");
                        if (disabled.exists()) disabled.delete();
                        boolean ok = f.renameTo(disabled);
                        debugLog(TAG, "Quarantined crash-causing lib " + name + ": " + ok);
                    }
                }
            } catch (Throwable t) {
                debugLog(TAG, "lib quarantine failed: " + t.getMessage(), t);
            }

            if (!sLoadEngineLib) {
                debugLog(TAG, "Virtual engine lib auto-load disabled (black-screen fix); bundled IPC client in use");
                return;
            }
            boolean isSupported = false;
            for (String pkg : SUPPORTED_PACKAGES) {
                if (pkg.equals(packageName)) {
                    isSupported = true;
                    break;
                }
            }
            if (!isSupported || sLibLoaded) return;

            File loaderDir = new File(getFilesDir(), "loader");
            if (!loaderDir.exists()) return;
            try {
                loaderDir.setReadable(true, false);
                loaderDir.setExecutable(true, false);
            } catch (Throwable ignored) {}

            String preferredLib = "libbgmi.so";
            if ("com.tencent.ig".equals(packageName)) {
                preferredLib = "libpubgm.so";
            }

            File targetLib = findSoFile(loaderDir, preferredLib);
            if (targetLib != null && targetLib.exists() && targetLib.length() > 0) {
                try {
                    targetLib.setReadable(true, false);
                    targetLib.setExecutable(true, false);
                } catch (Throwable ignored) {}
                try {
                    System.load(targetLib.getAbsolutePath());
                    sLibLoaded = true;
                    Log.d(TAG, "Loaded " + targetLib.getName() + " for " + packageName);
                } catch (Throwable t) {
                    Log.e(TAG, "Failed loading " + targetLib.getName() + ": " + t.getMessage());
                }
            }
        } catch (Throwable e) {
            Log.e(TAG, "onCreate callback error: " + e.getMessage(), e);
        }
    }

    private File findSoFile(File dir, String preferredName) {
        File direct = new File(dir, preferredName);
        if (direct.exists() && direct.isFile()) return direct;

        File fallback = null;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".so")) {
                    if (fallback == null) fallback = f;
                } else if (f.isDirectory()) {
                    File nested = findSoFile(f, preferredName);
                    if (nested != null) {
                        if (nested.getName().equals(preferredName)) return nested;
                        if (fallback == null) fallback = nested;
                    }
                }
            }
        }
        return fallback;
    }
}
