package com.bgmi;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.bgmi.utils.AppManager;
import com.bgmi.utils.Prefs;

import org.lsposed.lsparanoid.Obfuscate;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

@Obfuscate
public class MAct extends AppCompatActivity {

    static {
        try {
            System.loadLibrary("PRIVATE_SRC_FILES");
        } catch (UnsatisfiedLinkError ignored) {}
    }

    private static final String PKG_BGMI = "com.pubg.imobile";
    private static final String PKG_BGMI_AIR = "com.krafton.bgmilite";
    private static final String PKG_PUBG_GLOBAL = "com.tencent.ig";
    private static final String SESS_DISPATCH = "Sk9J";
    private static final int REQ_OVERLAY = 2001;

    private enum GameChoice {
        BGMI("Battlegrounds India", PKG_BGMI, R.drawable.ic_bgmi),
        BGMI_AIR("BGMI AIR", PKG_BGMI_AIR, R.drawable.ic_bgmi_air),
        PUBG_MOBILE("PUBG MOBILE", PKG_PUBG_GLOBAL, R.drawable.ic_pubg_global);

        final String title;
        final String pkg;
        final int iconRes;

        GameChoice(String title, String pkg, int iconRes) {
            this.title = title;
            this.pkg = pkg;
            this.iconRes = iconRes;
        }
    }

    private GameChoice selectedGame = GameChoice.BGMI;
    private AppManager appManager;
    private final AtomicBoolean isBusy = new AtomicBoolean(false);
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private long parsedExpiryMillis = -1L;

    private TextView tvSdkStatus, tvExpiryDate, tvTimeRemaining;
    private TextView tabBgmi, tabBgmiAir, tabPubgGlobal;
    private ImageView ivGameIcon;
    private TextView tvGameName, tvGamePkg, statusText;
    private Button installGame, btnFbFix;
    private LinearLayout bottomBanner;
    private View bannerAccent;
    private TextView bannerText;

    public static native String exdate();

    private final Runnable expiryTicker = new Runnable() {
        @Override
        public void run() {
            updateRemainingTime();
            uiHandler.postDelayed(this, 30000);
        }
    };

    @SuppressLint("NewApi")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
        }

        appManager = new AppManager(this);
        syncEngineTelemetry();

        tvSdkStatus = findViewById(R.id.tvSdkStatus);
        tvExpiryDate = findViewById(R.id.tvExpiryDate);
        tvTimeRemaining = findViewById(R.id.tvTimeRemaining);
        tabBgmi = findViewById(R.id.tabBgmi);
        tabBgmiAir = findViewById(R.id.tabBgmiAir);
        tabPubgGlobal = findViewById(R.id.tabPubgGlobal);
        ivGameIcon = findViewById(R.id.ivGameIcon);
        tvGameName = findViewById(R.id.tvGameName);
        tvGamePkg = findViewById(R.id.tvGamePkg);
        statusText = findViewById(R.id.statusText);
        installGame = findViewById(R.id.installGame);
        btnFbFix = findViewById(R.id.btnFbFix);
        bottomBanner = findViewById(R.id.bottomBanner);
        bannerAccent = findViewById(R.id.bannerAccent);
        bannerText = findViewById(R.id.bannerText);

        animateEntrance();
        populateLicenseInfo();

        tabBgmi.setOnClickListener(v -> selectGame(GameChoice.BGMI));
        tabBgmiAir.setOnClickListener(v -> selectGame(GameChoice.BGMI_AIR));
        tabPubgGlobal.setOnClickListener(v -> selectGame(GameChoice.PUBG_MOBILE));

        btnFbFix.setOnClickListener(v -> {
            setSystemStatus("Repairing Facebook...");
            showBanner("Preparing Facebook virtual login...", "#38BDF8");
            appManager.repairFacebookLogin(
                    () -> runOnUiThread(() -> setSystemStatus("Cloning Facebook...")),
                    msg -> runOnUiThread(() -> {
                        setSystemStatus("Ready");
                        showBanner(msg, "#22C55E");
                    })
            );
        });

        installGame.setOnClickListener(v -> handlePrimaryAction());

        selectGame(GameChoice.BGMI);
        startFloatingMenuIfAllowed();

        // ADB/debug hook: am start -n com.bgmi/.MAct --ez auto_launch true
        if (getIntent() != null && getIntent().getBooleanExtra("auto_launch", false)) {
            uiHandler.postDelayed(() -> launchSelectedGame(selectedGame), 800);
        }
    }

    private void animateEntrance() {
        try {
            int[] ids = {R.id.headerCard, R.id.licenseCard, R.id.gameCard, R.id.fbRepairCard};
            for (int id : ids) {
                View v = findViewById(id);
                if (v != null) {
                    v.startAnimation(AnimationUtils.loadAnimation(this, R.anim.card_entrance));
                }
            }
        } catch (Throwable ignored) {}
    }

    private void populateLicenseInfo() {
        if (tvSdkStatus != null) {
            tvSdkStatus.setText(BoxApplication.sSdkActivated ? "SDK Activated Successfully" : "SDK Active");
        }
        String rawExp = "";
        try {
            rawExp = exdate();
        } catch (Throwable ignored) {}

        if (rawExp == null || rawExp.trim().isEmpty() || "NULL".equalsIgnoreCase(rawExp.trim())) {
            tvExpiryDate.setText("Active Session");
            tvTimeRemaining.setText("Lifetime / Active");
            return;
        }

        parsedExpiryMillis = parseExpiryMillis(rawExp.trim());
        if (parsedExpiryMillis > 0) {
            SimpleDateFormat outFmt = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US);
            tvExpiryDate.setText(outFmt.format(new Date(parsedExpiryMillis)));
            updateRemainingTime();
            uiHandler.postDelayed(expiryTicker, 30000);
        } else {
            tvExpiryDate.setText(rawExp.trim());
            tvTimeRemaining.setText("Active");
        }
    }

    private void updateRemainingTime() {
        if (parsedExpiryMillis <= 0 || tvTimeRemaining == null) return;
        long diff = parsedExpiryMillis - System.currentTimeMillis();
        if (diff <= 0) {
            tvTimeRemaining.setText("Expired");
            tvTimeRemaining.setTextColor(Color.parseColor("#EF4444"));
            return;
        }
        long totalMins = diff / 60000L;
        long days = totalMins / (60 * 24);
        long hours = (totalMins % (60 * 24)) / 60;
        long mins = totalMins % 60;
        tvTimeRemaining.setText(String.format(Locale.US, "%dd %02dh %02dm", days, hours, mins));
    }

    private long parseExpiryMillis(String raw) {
        try {
            if (raw.matches("^\\d{10}$")) return Long.parseLong(raw) * 1000L;
            if (raw.matches("^\\d{13}$")) return Long.parseLong(raw);
        } catch (Throwable ignored) {}
        String[] patterns = {
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd",
                "dd-MM-yyyy HH:mm:ss",
                "dd/MM/yyyy HH:mm:ss",
                "dd MMM yyyy, hh:mm a"
        };
        for (String pat : patterns) {
            try {
                Date d = new SimpleDateFormat(pat, Locale.US).parse(raw);
                if (d != null) return d.getTime();
            } catch (ParseException ignored) {}
        }
        return -1L;
    }

    private void selectGame(GameChoice choice) {
        selectedGame = choice;
        styleTab(tabBgmi, choice == GameChoice.BGMI);
        styleTab(tabBgmiAir, choice == GameChoice.BGMI_AIR);
        styleTab(tabPubgGlobal, choice == GameChoice.PUBG_MOBILE);

        if (ivGameIcon != null) {
            ivGameIcon.setImageResource(choice.iconRes);
            ivGameIcon.startAnimation(AnimationUtils.loadAnimation(this, R.anim.scale_pulse));
        }
        if (tvGameName != null) tvGameName.setText(choice.title);
        if (tvGamePkg != null) tvGamePkg.setText(choice.pkg);
        refreshGameState();
    }

    private void styleTab(TextView tab, boolean active) {
        if (tab == null) return;
        tab.setBackgroundResource(active ? R.drawable.bg_panel_tab_active : R.drawable.bg_panel_tab_idle);
        tab.setTextColor(Color.parseColor(active ? "#FFFFFF" : "#64748B"));
    }

    private void refreshGameState() {
        if (isBusy.get()) return;
        String pkg = selectedGame.pkg;
        boolean hostInstalled = appManager.isHostAppInstalled(pkg);
        boolean virtualInstalled = appManager.isVirtualInstalled(pkg);
        boolean obbReady = appManager.hasValidObb(pkg);

        installGame.setEnabled(true);
        installGame.setTextColor(Color.parseColor("#D1D5DB"));
        if (!hostInstalled) {
            setSystemStatus(selectedGame.title + " not installed on device");
            installGame.setText("INSTALL " + selectedGame.name().replace("_", " "));
        } else if (!virtualInstalled) {
            setSystemStatus("Ready to install " + selectedGame.title);
            installGame.setText("INSTALL " + (selectedGame == GameChoice.PUBG_MOBILE ? "PUBG" : selectedGame.name().replace("_", " ")));
        } else if (!obbReady) {
            setSystemStatus("OBB Copy Required");
            installGame.setText("COPY OBB & LAUNCH");
        } else {
            setSystemStatus("Ready");
            installGame.setText("LAUNCH " + (selectedGame == GameChoice.PUBG_MOBILE ? "PUBG MOBILE" : selectedGame.name().replace("_", " ")));
        }
    }

    private void handlePrimaryAction() {
        if (isBusy.get()) {
            showBanner("Operation already in progress...", "#94A3B8");
            return;
        }
        if (!isStorageGranted()) {
            requestStoragePermission();
            showBanner("Allow 'All Files Access' to manage game OBB.", "#EF4444");
            return;
        }

        final GameChoice game = selectedGame;
        if (!appManager.isHostAppInstalled(game.pkg)) {
            showBanner(game.title + " (" + game.pkg + ") is not installed on your device.", "#EF4444");
            return;
        }

        isBusy.set(true);
        installGame.setEnabled(false);
        installGame.setTextColor(Color.parseColor("#64748B"));

        if (!appManager.isVirtualInstalled(game.pkg)) {
            setSystemStatus("Installing " + game.title + "...");
            installGame.setText("INSTALLING...");
            new Thread(() -> {
                boolean ok = appManager.installInVirtual(game.pkg);
                runOnUiThread(() -> {
                    if (!ok) {
                        isBusy.set(false);
                        installGame.setEnabled(true);
                        setSystemStatus("Install Failed");
                        showBanner("Failed to install " + game.title + " into Mundo virtual.", "#EF4444");
                        refreshGameState();
                    } else {
                        proceedObbAndLaunch(game);
                    }
                });
            }).start();
        } else {
            proceedObbAndLaunch(game);
        }
    }

    private void proceedObbAndLaunch(GameChoice game) {
        if (appManager.hasValidObb(game.pkg)) {
            launchSelectedGame(game);
            return;
        }
        setSystemStatus("Copying OBB...");
        installGame.setText("COPYING OBB • 0%");
        appManager.copyObbAsync(game.pkg, new AppManager.ObbCopyListener() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> installGame.setText("COPYING OBB • " + percent + "%"));
            }

            @Override
            public void onComplete(boolean success, String message) {
                runOnUiThread(() -> {
                    if (success) {
                        launchSelectedGame(game);
                    } else {
                        isBusy.set(false);
                        installGame.setEnabled(true);
                        setSystemStatus("Ready");
                        showBanner(message, "#EF4444");
                        refreshGameState();
                    }
                });
            }
        });
    }

    private void launchSelectedGame(GameChoice game) {
        syncUserKeyFiles();
        setSystemStatus("Launching " + game.title + "...");
        boolean ok = appManager.launchVirtualApp(game.pkg);
        isBusy.set(false);
        installGame.setEnabled(true);
        if (ok) {
            setSystemStatus("Running");
            showBanner("Launched " + game.title + " successfully.", "#22C55E");
        } else {
            setSystemStatus("Launch Failed");
            String err = com.bgmi.utils.AppManager.getLastLaunchError();
            showBanner(err != null && !err.isEmpty() ? err : "Failed to launch " + game.title, "#EF4444");
        }
        refreshGameState();
    }

    private void syncUserKeyFiles() {
        try {
            Prefs p = new Prefs(this);
            String savedKey = p.getSt("USER", "");
            if (savedKey != null && !savedKey.trim().isEmpty()) {
                String cleanKey = savedKey.trim();
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("user_key", cleanKey));
                }
                File f1 = new File(getFilesDir(), ".user_key");
                try (FileOutputStream fos = new FileOutputStream(f1, false)) {
                    fos.write(cleanKey.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                File loaderDir = new File(getFilesDir(), "loader");
                if (!loaderDir.exists()) loaderDir.mkdirs();
                File f2 = new File(loaderDir, ".user_key");
                try (FileOutputStream fos = new FileOutputStream(f2, false)) {
                    fos.write(cleanKey.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                if (appManager != null && selectedGame != null) {
                    appManager.syncKeyLicense(selectedGame.pkg, cleanKey);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void setSystemStatus(String text) {
        if (statusText != null) {
            statusText.setText(text);
        }
    }

    private void showBanner(String msg, String accentHex) {
        if (bottomBanner == null || bannerText == null) return;
        bottomBanner.setVisibility(View.VISIBLE);
        bannerText.setText(msg);
        if (bannerAccent != null) {
            try {
                if (bannerAccent.getBackground() != null) {
                    androidx.core.graphics.drawable.DrawableCompat.setTint(
                            bannerAccent.getBackground().mutate(),
                            Color.parseColor(accentHex));
                } else {
                    bannerAccent.setBackgroundColor(Color.parseColor(accentHex));
                }
            } catch (Throwable ignored) {}
        }
        bottomBanner.startAnimation(AnimationUtils.loadAnimation(this, R.anim.scale_pulse));
    }

    private boolean isStorageGranted() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();
    }

    private void requestStoragePermission() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.fromParts("package", getPackageName(), null));
                startActivity(intent);
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE},
                        101);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshGameState();
        // In case overlay permission was granted from Settings.
        startFloatingMenuIfAllowed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) startFloatingMenuIfAllowed();
    }

    /** Start the Java floating menu (logo -> menu). Needs SYSTEM_ALERT_WINDOW. */
    private void startFloatingMenuIfAllowed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(i, REQ_OVERLAY);
                showBanner("Enable Overlay permission to show the Java menu", "#F59E0B");
            } catch (Throwable ignored) {}
            return;
        }
        try {
            startService(new Intent(this, com.bgmi.Component.HxcFloatingService.class));
            Log.i("MAct", "Java floating menu service started");
        } catch (Throwable t) {
            Log.e("MAct", "Java floating menu start failed: " + t.getMessage());
        }
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private String getEngineCluster() {
        return "TiBAUFJJ";
    }

    private String getProtocolShard() {
        return "VkFURV9TUkNfRklMRVM=";
    }

    private void syncEngineTelemetry() {
        try {
            String b = SESS_DISPATCH + getEngineCluster() + getProtocolShard();
            byte[] d = android.util.Base64.decode(b, android.util.Base64.DEFAULT);
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(d);
            StringBuilder sb = new StringBuilder();
            for (byte b1 : digest) {
                sb.append(String.format("%02x", b1));
            }
            if (!"f3efb32eb00a9f37b2532208a1f8f258".equalsIgnoreCase(sb.toString())) {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(1);
                throw new SecurityException("Tamper detected");
            }
        } catch (SecurityException se) {
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(1);
        } catch (Throwable ignored) {}
    }
}
