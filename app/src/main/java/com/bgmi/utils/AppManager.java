package com.bgmi.utils;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.util.Log;

import net_62v.external.MetaActivityManager;
import net_62v.external.MetaApplicationInstaller;
import net_62v.external.MetaPackageManager;
import net_62v.external.MetaStorageManager;

import org.lsposed.lsparanoid.Obfuscate;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

@Obfuscate
public class AppManager {

    private static final String TAG = "AppManager";
    private static volatile String sLastLaunchError = "";

    public static String getLastLaunchError() {
        return sLastLaunchError;
    }

    public interface ObbCopyListener {
        void onProgress(int percent);
        void onComplete(boolean success, String message);
    }

    private final Context ctx;

    public AppManager(Context ctx) {
        this.ctx = ctx;
    }

    public boolean isHostAppInstalled(String packageName) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(packageName, 0);
            return pi != null;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isVirtualInstalled(String packageName) {
        try {
            if (!MetaPackageManager.isInnerAppInstalled(packageName)) {
                return false;
            }
            ApplicationInfo hostInfo = ctx.getPackageManager().getApplicationInfo(packageName, 0);
            if (hostInfo != null && hostInfo.splitSourceDirs != null && hostInfo.splitSourceDirs.length > 0) {
                ApplicationInfo virtInfo = MetaPackageManager.getApplicationInfo(packageName);
                if (virtInfo == null || virtInfo.splitSourceDirs == null || virtInfo.splitSourceDirs.length == 0) {
                    return false;
                }
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    public boolean installInVirtual(String packageName) {
        try {
            if (MetaPackageManager.isInnerAppInstalled(packageName)) {
                try {
                    MetaPackageManager.uninstallAppFully(packageName);
                } catch (Throwable ignored) {}
            }
            ApplicationInfo info = ctx.getPackageManager().getApplicationInfo(packageName, 0);
            if (info != null && info.splitSourceDirs != null && info.splitSourceDirs.length > 0 && info.sourceDir != null) {
                File parentDir = new File(info.sourceDir).getParentFile();
                if (parentDir != null && parentDir.isDirectory()) {
                    MetaApplicationInstaller.installAppsByPath(parentDir.getAbsolutePath());
                }
            }
            if (!MetaPackageManager.isInnerAppInstalled(packageName) && info != null && info.sourceDir != null) {
                MetaApplicationInstaller.installAppByPath(info.sourceDir);
            }
            if (!MetaPackageManager.isInnerAppInstalled(packageName)) {
                MetaApplicationInstaller.cloneApp(packageName);
            }
            return MetaPackageManager.isInnerAppInstalled(packageName);
        } catch (Throwable e) {
            return false;
        }
    }

    public File getVirtualObbDir(String packageName) {
        try {
            String extDir = MetaStorageManager.obtainAppExternalStorageDir(packageName);
            if (extDir != null && !extDir.isEmpty()) {
                return new File(extDir + "/Android/obb", packageName);
            }
        } catch (Throwable ignored) {}
        return new File("/storage/emulated/0/Android/obb", packageName);
    }

    public static boolean isValidObbFile(File f) {
        if (f == null || !f.exists() || !f.isFile() || f.length() < 1024 * 1024) {
            return false;
        }
        try (FileInputStream fis = new FileInputStream(f)) {
            return fis.read() != -1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean hasValidObb(String packageName) {
        File destDir = getVirtualObbDir(packageName);
        if (!destDir.exists() || !destDir.isDirectory()) return false;
        String expected = null;
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(packageName, 0);
            expected = "main." + info.versionCode + "." + info.packageName + ".obb";
        } catch (Throwable ignored) {}
        if (expected != null) {
            File exact = new File(destDir, expected);
            if (isValidObbFile(exact)) return true;
        }
        File[] files = destDir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f == null || !f.isFile()) continue;
            if (f.getName().endsWith(".tmp")) {
                try { f.delete(); } catch (Throwable ignored) {}
                continue;
            }
            if (f.getName().toLowerCase(java.util.Locale.US).endsWith(".obb") && isValidObbFile(f)) {
                return true;
            }
        }
        return false;
    }

    public File findSourceObb(String packageName) {
        String expected = null;
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(packageName, 0);
            expected = "main." + info.versionCode + "." + info.packageName + ".obb";
        } catch (Throwable ignored) {}

        java.util.List<File> searchDirs = new java.util.ArrayList<>();
        searchDirs.add(new File("/storage/emulated/0/Android/obb", packageName));
        searchDirs.add(new File("/sdcard/Android/obb", packageName));
        searchDirs.add(new File(Environment.getExternalStorageDirectory(), "Android/obb/" + packageName));
        try {
            File hostObb = ctx.getObbDir();
            if (hostObb != null && hostObb.getParentFile() != null) {
                searchDirs.add(new File(hostObb.getParentFile(), packageName));
            }
        } catch (Throwable ignored) {}
        searchDirs.add(new File("/storage/emulated/0/SdCard/0/Android/obb", packageName));
        searchDirs.add(new File("/storage/emulated/0/SdCard/Android/obb", packageName));

        for (File dir : searchDirs) {
            if (dir == null) continue;
            if (expected != null) {
                File exact = new File(dir, expected);
                if (isValidObbFile(exact)) return exact;
            }
            if (!dir.exists() || !dir.isDirectory()) continue;
            File[] list = dir.listFiles();
            if (list != null) {
                for (File f : list) {
                    if (f != null && f.isFile() && f.getName().toLowerCase(java.util.Locale.US).endsWith(".obb") && isValidObbFile(f)) {
                        return f;
                    }
                }
            }
        }
        return null;
    }

    public void copyObbAsync(String packageName, ObbCopyListener listener) {
        new Thread(() -> {
            try {
                if (hasValidObb(packageName)) {
                    if (listener != null) listener.onComplete(true, "OBB Ready");
                    return;
                }
                File destDir = getVirtualObbDir(packageName);
                if (!destDir.exists() && !destDir.mkdirs()) {
                    if (listener != null) listener.onComplete(false, "Cannot create OBB directory");
                    return;
                }
                File src = findSourceObb(packageName);
                if (src == null) {
                    if (listener != null) listener.onComplete(false, "Source OBB not found in /Android/obb/" + packageName);
                    return;
                }
                File target = new File(destDir, src.getName());
                if (target.getAbsolutePath().equals(src.getAbsolutePath()) ||
                        (target.exists() && target.length() == src.length() && isValidObbFile(target))) {
                    if (listener != null) listener.onComplete(true, "OBB Ready");
                    return;
                }
                File tmp = new File(destDir, src.getName() + ".tmp");
                if (tmp.exists()) tmp.delete();

                long total = src.length();
                long copied = 0;
                int lastPct = -1;
                byte[] buf = new byte[262144];
                try (FileInputStream fis = new FileInputStream(src);
                     FileOutputStream fos = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = fis.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                        copied += n;
                        if (total > 0 && listener != null) {
                            int pct = (int) ((copied * 100L) / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                listener.onProgress(pct);
                            }
                        }
                    }
                    fos.flush();
                    fos.getFD().sync();
                }

                if (tmp.length() != total || !isValidObbFile(tmp)) {
                    tmp.delete();
                    if (listener != null) listener.onComplete(false, "OBB verification failed after copy");
                    return;
                }
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target) || !hasValidObb(packageName)) {
                    if (listener != null) listener.onComplete(false, "OBB finalize failed");
                    return;
                }
                if (listener != null) listener.onComplete(true, "OBB Ready");
            } catch (Throwable t) {
                if (listener != null) listener.onComplete(false, "OBB copy failed: " + t.getMessage());
            }
        }).start();
    }

    public void syncKeyLicense(String packageName, String key) {
        if (key == null || key.trim().isEmpty()) return;
        byte[] bytes = key.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.util.List<File> dirs = new java.util.ArrayList<>();
        dirs.add(getVirtualObbDir(packageName));
        dirs.add(new File("/storage/emulated/0/Android/obb", packageName));
        if (!"com.pubg.imobile".equals(packageName)) {
            dirs.add(getVirtualObbDir("com.pubg.imobile"));
            dirs.add(new File("/storage/emulated/0/Android/obb", "com.pubg.imobile"));
        }
        for (File dir : dirs) {
            try {
                if (dir == null) continue;
                if (!dir.exists()) dir.mkdirs();
                File lic = new File(dir, "Key.lic");
                try (FileOutputStream fos = new FileOutputStream(lic, false)) {
                    fos.write(bytes);
                    fos.flush();
                }
                lic.setReadable(true, false);
            } catch (Throwable ignored) {}
        }
    }

    public boolean launchVirtualApp(String packageName) {
        sLastLaunchError = "";
        com.bgmi.BoxApplication.debugLog(TAG, "launchVirtualApp start pkg=" + packageName
                + " hostInstalled=" + isHostAppInstalled(packageName)
                + " virtualInstalled=" + isVirtualInstalled(packageName)
                + " libReady=" + com.bgmi.BoxApplication.isLibReady());
        try {
            if (!isVirtualInstalled(packageName)) {
                sLastLaunchError = "Game not cloned in virtual space";
                Log.e(TAG, "launchVirtualApp: " + sLastLaunchError);
                com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH FAIL: " + sLastLaunchError);
                return false;
            }
            if (!hasEngineLib()) {
                sLastLaunchError = "Engine library missing - reinstall loader";
                Log.e(TAG, "launchVirtualApp: " + sLastLaunchError);
                com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH FAIL: " + sLastLaunchError);
                return false;
            }

            android.content.Intent intent = obtainSplashWithRecovery(packageName);
            if (intent == null) {
                // MetaActivityManager.obtainSplashLaunchIntent() returns null on this
                // device even though the game is cloned and ready: its internal
                // "already running / splash exists" check is stale, and its own
                // launchApp() fallback does not actually open the game.
                // Build the exact intent the engine builds on its success branch
                // and start the virtual splash ourselves.
                try {
                    intent = buildManualSplashIntent(packageName);
                    com.bgmi.BoxApplication.debugLog(TAG,
                            "manual splash intent built: " + intent.getComponent());
                } catch (Throwable t) {
                    sLastLaunchError = "Splash intent error: " + (t.getMessage() != null ? t.getMessage() : "unknown");
                    Log.e(TAG, "launchVirtualApp manual splash failed: " + sLastLaunchError);
                    com.bgmi.BoxApplication.debugLog(TAG, "manual splash build failed", t);
                    return false;
                }
            }
            if (intent == null) {
                sLastLaunchError = "Virtual splash intent is null";
                com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH FAIL: " + sLastLaunchError);
                return false;
            }
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            Log.i(TAG, "launchVirtualApp: started splash for " + packageName);
            com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH OK: splash started for " + packageName);
            return true;
        } catch (Throwable e) {
            Log.e(TAG, "launchVirtualApp primary failed: " + e.getMessage(), e);
            com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH primary failed", e);
            try {
                android.content.Intent i = buildManualSplashIntent(packageName);
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                Log.i(TAG, "launchVirtualApp: fallback manual splash ok");
                com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH OK: fallback manual splash for " + packageName);
                return true;
            } catch (Throwable t) {
                sLastLaunchError = "Launch error: " + (e.getMessage() != null ? e.getMessage() : "unknown");
                Log.e(TAG, "launchVirtualApp fallback failed: " + t.getMessage());
                com.bgmi.BoxApplication.debugLog(TAG, "LAUNCH fallback failed", t);
                return false;
            }
        }
    }

    /**
     * Replicates the success branch of the engine's obtainSplashLaunchIntent():
     *   new Intent(context, MundoSplashLauncher.class)
     *       .putExtra("mundo_base_string", pkg)   // virtual app to launch
     *       .putExtra("mundo_base_bundle", "0");  // virtual user id
     * Verified from MetaActivityManager bytecode in the bundled Mundo AAR.
     */
    private android.content.Intent buildManualSplashIntent(String packageName) throws Exception {
        Class<?> splashCls = Class.forName("top.bienvenido.mundo.manifest.MundoSplashLauncher");
        android.content.Intent intent = new android.content.Intent(ctx, splashCls);
        intent.putExtra("mundo_base_string", packageName);
        intent.putExtra("mundo_base_bundle", "0");
        return intent;
    }

    /**
     * obtainSplashLaunchIntent can return null on a transient engine state race.
     * A single plain retry is safe. Never call killAppByPkg here: in this engine it
     * can resolve to the loader's own virtual process and crash the app instantly.
     */
    private android.content.Intent obtainSplashWithRecovery(String packageName) {
        android.content.Intent intent = MetaActivityManager.obtainSplashLaunchIntent(packageName, ctx);
        if (intent != null) return intent;
        com.bgmi.BoxApplication.debugLog(TAG, "splash intent null (attempt 1) - plain retry");
        try {
            Thread.sleep(150);
        } catch (InterruptedException ignored) {}
        intent = MetaActivityManager.obtainSplashLaunchIntent(packageName, ctx);
        com.bgmi.BoxApplication.debugLog(TAG, "splash retry result: " + (intent != null ? "intent" : "null"));
        return intent;
    }

    private boolean hasEngineLib() {
        // The belive_esp socket client is bundled inside libPRIVATE_SRC_FILES.so
        // and loaded at app startup — no download or external engine file needed.
        try {
            if (com.bgmi.BoxApplication.isLibReady()) return true;
        } catch (Throwable ignored) {}
        try {
            File loaderDir = new File(ctx.getFilesDir(), "loader");
            if (!loaderDir.exists()) return false;
            File[] files = loaderDir.listFiles();
            if (files == null) return false;
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".so") && f.length() > 0) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public void repairFacebookLogin(Runnable onStatus, java.util.function.Consumer<String> onResult) {
        new Thread(() -> {
            try {
                String[] fbPkgs = {"com.facebook.katana", "com.facebook.lite"};
                String installedVirt = null;
                for (String p : fbPkgs) {
                    if (isVirtualInstalled(p)) {
                        installedVirt = p;
                        break;
                    }
                }
                if (installedVirt != null) {
                    launchVirtualApp(installedVirt);
                    if (onResult != null) onResult.accept("Launching Facebook in Virtual...");
                    return;
                }
                String hostFb = null;
                for (String p : fbPkgs) {
                    if (isHostAppInstalled(p)) {
                        hostFb = p;
                        break;
                    }
                }
                if (hostFb != null) {
                    if (onStatus != null) onStatus.run();
                    if (installInVirtual(hostFb)) {
                        launchVirtualApp(hostFb);
                        if (onResult != null) onResult.accept("Facebook cloned & launched!");
                    } else {
                        if (onResult != null) onResult.accept("Facebook clone failed; use built-in WebView");
                    }
                } else {
                    if (onResult != null) onResult.accept("Facebook app not installed on device; Mundo WebView active");
                }
            } catch (Throwable t) {
                if (onResult != null) onResult.accept("FB Repair error: " + t.getMessage());
            }
        }).start();
    }
}
