package com.bgmi.Component;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Html;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import com.bgmi.BoxApplication;
import com.bgmi.R;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Java floating menu (ported from the FXC_DEVIL source).
 *
 * The menu is the UI side of the "belive_esp" IPC socket: every toggle / seekbar
 * change is persisted and forwarded to BoxApplication's shared IpcBridge, which
 * writes FRAME_SETTINGS to the native library connected on the socket.
 */
public class HxcFloatingService extends Service {

    private static final String CHANNEL_ID = "ztrax_floating_menu";
    private static final String CONFIG_FILE = "SettingConfig.json";
    private static final String TAG = "FLOATING_SERVICE";
    private static final int NOTIFICATION_ID = 1002;

    private final Handler gameHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService persistExecutor = Executors.newSingleThreadExecutor();

    private WindowManager windowManager;
    private EspSettings settings;

    private View logoFloatingView, menuFloatingView, popupView;
    private View logoView;

    private View menuLayout;
    private LinearLayout button1, button2, button3, button4;
    private ImageView img1, img2, img3, img4;

    private CompoundButton cbLine, cbHealth, cbName, cbBox, cbDistance, cbSkeleton;
    private CompoundButton cbVehicles, cbItems, cbGrenade;
    private CompoundButton cbLegitTrack, cbAimbot, cbTimeLimit, cbIpadView, cb120Fps;
    private CompoundButton cbSmallCrosshair, cbLessRecoil, cbFastFire, cbInstantHit;
    private CompoundButton cbCarFlash, cbIpadViewHidden, cbTimeLimitHidden;

    private TextView tvIgnoreBot, tvIgnoreKnocked, tvSoundEffects;
    private TextView tvAimDistance, tvAimHit, tvIpadViewRange;
    private TextView tvAimDistanceWarning, tvAimHitWarning;
    private TextView tvIpcStatus;

    private SeekBar sbAimDistance, sbAimHit, sbIpadViewRange;

    private WindowManager.LayoutParams logoParams, menuParams, popupParams;
    private boolean isMenuOpen, isAimHitConfirmed;

    // ---------- lifecycle ----------
    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "onCreate: starting floating menu service");

        this.settings = loadSettings();
        normalizeSettings();
        ensureForegroundService();

        this.windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        setupFloatingView();
        // One shared socket server is owned by the Application; the service only
        // pushes settings through it (avoids "address already in use").
        BoxApplication.startIpcBridge();
        startIpcStatusPoll();

        Log.i(TAG, "onCreate: floating menu ready");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureForegroundService();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.w(TAG, "onDestroy: stopping floating menu service");
        super.onDestroy();
        gameHandler.removeCallbacksAndMessages(null);
        teardownFloatingViews();
        saveSettings();
        persistExecutor.shutdownNow();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Log.w(TAG, "onTaskRemoved: recents swipe");
        gameHandler.removeCallbacksAndMessages(null);
        teardownFloatingViews();
        saveSettings();
        persistExecutor.shutdownNow();
        stopForeground(true);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void ensureForegroundService() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Floating Menu", NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null, null);
            nm.createNotificationChannel(channel);
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ztrax_logo)
                .setContentTitle("ZTRAX")
                .setContentText("Floating menu active - tap the logo to open")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW);
        startForeground(NOTIFICATION_ID, builder.build());
    }

    // ---------- views ----------
    private void setupFloatingView() {
        Log.d(TAG, "setupFloatingView: inflating floating views");
        LayoutInflater inflater = LayoutInflater.from(new ContextThemeWrapper(this, R.style.AppTheme));

        logoFloatingView = inflater.inflate(R.layout.hxc_logo_layout, null);
        menuFloatingView = inflater.inflate(R.layout.activity_floating, null);

        logoParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        logoParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        logoParams.gravity = Gravity.TOP | Gravity.START;
        logoParams.x = 0;
        logoParams.y = 120;
        if (Build.VERSION.SDK_INT >= 26) logoParams.preferredRefreshRate = 120;

        menuParams = new WindowManager.LayoutParams(
                getPxFromDp(560),
                getPxFromDp(420),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH |
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        menuParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        menuParams.gravity = Gravity.CENTER;
        if (Build.VERSION.SDK_INT >= 26) menuParams.preferredRefreshRate = 120;

        initViews();
        syncCheckboxes();
        setListeners();

        windowManager.addView(logoFloatingView, logoParams);
        isMenuOpen = false;
        Log.i(TAG, "setupFloatingView: floating logo attached");
        startVisibilityPoll();
    }

    private void initViews() {
        if (menuFloatingView == null) return;
        menuLayout = menuFloatingView.findViewById(R.id.hxc_menuLayout);

        button1 = menuFloatingView.findViewById(R.id.hxc_button1);
        button2 = menuFloatingView.findViewById(R.id.hxc_button2);
        button3 = menuFloatingView.findViewById(R.id.hxc_button3);
        button4 = menuFloatingView.findViewById(R.id.hxc_button4);
        img1 = menuFloatingView.findViewById(R.id.hxc_img_1);
        img2 = menuFloatingView.findViewById(R.id.hxc_img_2);
        img3 = menuFloatingView.findViewById(R.id.hxc_img_3);
        img4 = menuFloatingView.findViewById(R.id.hxc_img_4);

        if (logoFloatingView != null) logoView = logoFloatingView.findViewById(R.id.hxc_floating_logo);

        cbLine       = menuFloatingView.findViewById(R.id.hxc_isLine);
        cbHealth     = menuFloatingView.findViewById(R.id.hxc_isHealth);
        cbName       = menuFloatingView.findViewById(R.id.hxc_isName);
        cbBox        = menuFloatingView.findViewById(R.id.hxc_isBox);
        cbDistance   = menuFloatingView.findViewById(R.id.hxc_isDistance);
        cbSkeleton   = menuFloatingView.findViewById(R.id.hxc_isSkeleton);
        cbVehicles   = menuFloatingView.findViewById(R.id.hxc_isVehicles);
        cbItems      = menuFloatingView.findViewById(R.id.hxc_isItems);
        cbGrenade    = menuFloatingView.findViewById(R.id.hxc_isGrenade);
        cbLegitTrack = menuFloatingView.findViewById(R.id.hxc_isLegitTrack);
        cbAimbot     = menuFloatingView.findViewById(R.id.hxc_isAimbot);
        cbTimeLimit  = menuFloatingView.findViewById(R.id.hxc_isTimeLimit);
        cbIpadView   = menuFloatingView.findViewById(R.id.hxc_isIpadView);
        cb120Fps     = menuFloatingView.findViewById(R.id.hxc_is120Fps);
        cbSmallCrosshair  = menuFloatingView.findViewById(R.id.hxc_isSmallCrosshair);
        cbLessRecoil      = menuFloatingView.findViewById(R.id.hxc_isLessRecoil);
        cbFastFire        = menuFloatingView.findViewById(R.id.hxc_isFastFire);
        cbInstantHit      = menuFloatingView.findViewById(R.id.hxc_isInstantHit);
        cbCarFlash        = menuFloatingView.findViewById(R.id.hxc_isCarFlash);
        cbIpadViewHidden  = menuFloatingView.findViewById(R.id.hxc_isIpadViewHidden);
        cbTimeLimitHidden = menuFloatingView.findViewById(R.id.hxc_isTimeLimitHidden);

        tvIgnoreBot      = menuFloatingView.findViewById(R.id.hxc_isIgnoreBot);
        tvIgnoreKnocked  = menuFloatingView.findViewById(R.id.hxc_isIgnoreKnocked);
        tvSoundEffects   = menuFloatingView.findViewById(R.id.hxc_isSoundEffects);
        tvAimDistance        = menuFloatingView.findViewById(R.id.hxc_txtAimDistance);
        tvAimHit             = menuFloatingView.findViewById(R.id.hxc_txtAimHit);
        tvIpadViewRange      = menuFloatingView.findViewById(R.id.hxc_textIpadViewRange);
        tvAimDistanceWarning = menuFloatingView.findViewById(R.id.hxc_aimDistanceWarning);
        tvAimHitWarning      = menuFloatingView.findViewById(R.id.hxc_aimHitWarning);
        tvIpcStatus          = menuFloatingView.findViewById(R.id.hxc_ipcStatus);

        sbAimDistance   = menuFloatingView.findViewById(R.id.hxc_aimDistance);
        sbAimHit        = menuFloatingView.findViewById(R.id.hxc_aimHitSeekBar);
        sbIpadViewRange = menuFloatingView.findViewById(R.id.hxc_isIpadViewRange);
    }

    private void setListeners() {
        if (logoFloatingView != null) {
            logoFloatingView.setOnTouchListener(new View.OnTouchListener() {
                private long downTime;
                private float initialTouchX, initialTouchY;
                private int initialX, initialY;
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (logoParams == null) return false;
                    int action = event.getAction();
                    if (action == MotionEvent.ACTION_DOWN) {
                        initialX = logoParams.x;
                        initialY = logoParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        downTime = System.currentTimeMillis();
                        return true;
                    } else if (action == MotionEvent.ACTION_MOVE) {
                        logoParams.x = initialX + (int) (event.getRawX() - initialTouchX);
                        logoParams.y = initialY + (int) (event.getRawY() - initialTouchY);
                        if (windowManager != null && logoFloatingView != null) {
                            windowManager.updateViewLayout(logoFloatingView, logoParams);
                        }
                        return true;
                    } else if (action == MotionEvent.ACTION_UP) {
                        long dt = System.currentTimeMillis() - downTime;
                        float dx = Math.abs(event.getRawX() - initialTouchX);
                        float dy = Math.abs(event.getRawY() - initialTouchY);
                        if (dt < 250 && dx < 12 && dy < 12) toggleMenu();
                        return true;
                    }
                    return false;
                }
            });
        }

        View minimize = menuFloatingView != null ? menuFloatingView.findViewById(R.id.hxc_closehxcpng) : null;
        if (minimize != null) minimize.setOnClickListener(v -> toggleMenu());
        if (menuFloatingView != null) {
            View closeMenu = menuFloatingView.findViewById(R.id.hxc_closeButton);
            if (closeMenu != null) closeMenu.setOnClickListener(v -> toggleMenu());
        }

        if (button1 != null) button1.setOnClickListener(v -> switchTab(1));
        if (button2 != null) button2.setOnClickListener(v -> switchTab(2));
        if (button3 != null) button3.setOnClickListener(v -> switchTab(3));
        if (button4 != null) button4.setOnClickListener(v -> switchTab(4));

        if (cbLine != null) cbLine.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setLine(c); persistAndSync(); } });
        if (cbHealth != null) cbHealth.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setHealth(c); persistAndSync(); } });
        if (cbName != null) cbName.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setName(c); settings.setDistance(c); persistAndSync(); } });
        if (cbBox != null) cbBox.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setBox(c); persistAndSync(); } });
        if (cbDistance != null) cbDistance.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setDistance(c); persistAndSync(); } });
        if (cbSkeleton != null) cbSkeleton.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setSkeleton(c); persistAndSync(); } });
        if (cbVehicles != null) cbVehicles.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setVehicles(c); persistAndSync(); } });
        if (cbItems != null) cbItems.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setItems(c); persistAndSync(); } });
        if (cbGrenade != null) cbGrenade.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setGrenade(c); persistAndSync(); } });

        if (cbLegitTrack != null) cbLegitTrack.setOnCheckedChangeListener((b, c) -> {
            if (settings != null && settings.isLegitTrack() != c) {
                settings.setLegitTrack(c);
                if (c && settings.isAimbot()) { settings.setAimbot(false); if (cbAimbot != null) cbAimbot.setChecked(false); }
                persistAndSync();
            }
        });
        if (cbAimbot != null) cbAimbot.setOnCheckedChangeListener((b, c) -> {
            if (settings != null && settings.isAimbot() != c) {
                settings.setAimbot(c);
                if (c && settings.isLegitTrack()) { settings.setLegitTrack(false); if (cbLegitTrack != null) cbLegitTrack.setChecked(false); }
                persistAndSync();
            }
        });

        if (cbTimeLimit != null) cbTimeLimit.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setTimeLimit(c); persistAndSync(); } });
        if (cbIpadView != null) cbIpadView.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setIpadView(c); persistAndSync(); } });
        if (cb120Fps != null) cb120Fps.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.set120Fps(c); persistAndSync(); } });
        if (cbCarFlash != null) cbCarFlash.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setCarFlash(c); persistAndSync(); } });
        if (cbTimeLimitHidden != null) cbTimeLimitHidden.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setTimeLimitHidden(c); persistAndSync(); } });
        if (cbIpadViewHidden != null) cbIpadViewHidden.setOnCheckedChangeListener((b, c) -> { if (settings != null) { settings.setIpadViewHidden(c); persistAndSync(); } });

        // Disabled features stay off (same policy as FXC source).
        if (cbSmallCrosshair != null) cbSmallCrosshair.setOnCheckedChangeListener((b, c) -> { if (c) b.setChecked(false); if (settings != null) { settings.setSmallCrosshair(false); persistAndSync(); } });
        if (cbLessRecoil != null) cbLessRecoil.setOnCheckedChangeListener((b, c) -> { if (c) b.setChecked(false); if (settings != null) { settings.setLessRecoil(false); persistAndSync(); } });
        if (cbFastFire != null) cbFastFire.setOnCheckedChangeListener((b, c) -> { if (c) b.setChecked(false); if (settings != null) { settings.setFastFire(false); persistAndSync(); } });
        if (cbInstantHit != null) cbInstantHit.setOnCheckedChangeListener((b, c) -> { if (c) b.setChecked(false); if (settings != null) { settings.setInstantHit(false); persistAndSync(); } });

        if (tvIgnoreBot != null) tvIgnoreBot.setOnClickListener(v -> {
            if (settings != null) {
                boolean nv = !settings.isIgnoreBot();
                settings.setIgnoreBot(nv);
                tvIgnoreBot.setBackgroundResource(nv ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
                persistAndSync();
            }
        });
        if (tvIgnoreKnocked != null) tvIgnoreKnocked.setOnClickListener(v -> {
            if (settings != null) {
                boolean nv = !settings.isIgnoreKnocked();
                settings.setIgnoreKnocked(nv);
                tvIgnoreKnocked.setBackgroundResource(nv ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
                persistAndSync();
            }
        });
        if (tvSoundEffects != null) tvSoundEffects.setOnClickListener(v -> {
            if (settings != null) {
                boolean nv = !settings.isSoundEffectsEnabled();
                settings.setSoundEffectsEnabled(nv);
                tvSoundEffects.setBackgroundResource(nv ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
                persistAndSync();
            }
        });

        if (sbAimDistance != null) sbAimDistance.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (tvAimDistance != null) tvAimDistance.setText(p + "m");
                if (tvAimDistanceWarning != null) tvAimDistanceWarning.setVisibility(p > 120 ? View.VISIBLE : View.GONE);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int p = sb.getProgress();
                if (p > 120 && settings != null && !settings.isAimDistanceConfirmed()) {
                    showConfirmationPopup("aimDistance", p);
                    return;
                }
                if (settings != null) { settings.setAimDistance(p); persistAndSync(); }
            }
        });

        if (sbAimHit != null) sbAimHit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (tvAimHit != null) tvAimHit.setText(p + "%");
                if (tvAimHitWarning != null) tvAimHitWarning.setVisibility(p > 60 ? View.VISIBLE : View.GONE);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int p = sb.getProgress();
                if (!isAimHitConfirmed) { showConfirmationPopup("aimHit", p); return; }
                if (settings != null) settings.setAimHit(p);
                persistAndSync();
                isAimHitConfirmed = false;
            }
        });

        if (sbIpadViewRange != null) sbIpadViewRange.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (tvIpadViewRange != null) tvIpadViewRange.setText(String.valueOf(p));
                if (settings != null) settings.setIpadViewRange(p);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { persistAndSync(); }
        });
    }

    // ---------- settings ----------
    private void normalizeSettings() {
        if (settings == null) return;
        settings.setDistance(settings.isName());
        settings.setSmallCrosshair(false);
        settings.setLessRecoil(false);
        settings.setFastFire(false);
        settings.setInstantHit(false);
        settings.setIpadViewRange(120);
        if (settings.isLegitTrack() && settings.isAimbot()) settings.setAimbot(false);
    }

    private File getConfigFile() {
        File dir = getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, CONFIG_FILE);
    }

    private EspSettings loadSettings() {
        File configFile = getConfigFile();
        EspSettings s = new EspSettings();
        if (configFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(configFile))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                s = parseSettingsFromJson(sb.toString());
            } catch (Exception e) {
                Log.e(TAG, "Failed to load settings", e);
            }
        }
        return s;
    }

    private EspSettings parseSettingsFromJson(String json) {
        EspSettings s = new EspSettings();
        try {
            s.setLine(json.contains("\"line\":true"));
            s.setHealth(json.contains("\"health\":true"));
            s.setName(json.contains("\"name\":true"));
            s.setBox(json.contains("\"box\":true"));
            s.setDistance(json.contains("\"distance\":true"));
            s.setSkeleton(json.contains("\"skeleton\":true"));
            s.setVehicles(json.contains("\"vehicles\":true"));
            s.setItems(json.contains("\"items\":true"));
            s.setGrenade(json.contains("\"grenade\":true"));
            s.setLegitTrack(json.contains("\"legitTrack\":true"));
            s.setAimbot(json.contains("\"aimbot\":true"));
            s.setTimeLimit(json.contains("\"timeLimit\":true"));
            s.setIpadView(json.contains("\"ipadView\":true"));
            s.setIgnoreBot(json.contains("\"ignoreBot\":true"));
            s.setIgnoreKnocked(json.contains("\"ignoreKnocked\":true"));
            s.set120Fps(json.contains("\"120Fps\":true"));
            int aimDist = extractInt(json, "aimDistance");
            if (aimDist > 0) s.setAimDistance(aimDist);
            int aimHit = extractInt(json, "aimHit");
            if (aimHit > 0) s.setAimHit(aimHit);
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse settings", e);
        }
        return s;
    }

    private int extractInt(String json, String key) {
        String search = "\"" + key + "\":";
        int idx = json.indexOf(search);
        if (idx < 0) return -1;
        int start = idx + search.length();
        int end = json.indexOf(',', start);
        if (end < 0) end = json.indexOf('}', start);
        if (end < 0) return -1;
        try { return Integer.parseInt(json.substring(start, end).trim()); }
        catch (NumberFormatException e) { return -1; }
    }

    private void saveSettings() {
        if (settings != null) saveSettingsSnapshot(settings.copy());
    }

    private void saveSettingsSnapshot(EspSettings s) {
        String json = "{" +
                "\"line\":" + s.isLine() +
                ",\"health\":" + s.isHealth() +
                ",\"name\":" + s.isName() +
                ",\"box\":" + s.isBox() +
                ",\"distance\":" + s.isDistance() +
                ",\"skeleton\":" + s.isSkeleton() +
                ",\"vehicles\":" + s.isVehicles() +
                ",\"items\":" + s.isItems() +
                ",\"grenade\":" + s.isGrenade() +
                ",\"legitTrack\":" + s.isLegitTrack() +
                ",\"aimbot\":" + s.isAimbot() +
                ",\"timeLimit\":" + s.isTimeLimit() +
                ",\"ipadView\":" + s.isIpadView() +
                ",\"ignoreBot\":" + s.isIgnoreBot() +
                ",\"ignoreKnocked\":" + s.isIgnoreKnocked() +
                ",\"120Fps\":" + s.is120Fps() +
                ",\"aimDistance\":" + s.getAimDistance() +
                ",\"aimHit\":" + s.getAimHit() +
                "}";
        try (FileWriter writer = new FileWriter(getConfigFile())) {
            writer.write(json);
            writer.flush();
        } catch (IOException e) {
            Log.e(TAG, "Failed to save settings", e);
        }
    }

    /** Persist and send the new settings to the native lib through the shared socket. */
    private void persistAndSync() {
        if (settings == null) return;
        final EspSettings snap = settings.copy();
        persistExecutor.execute(() -> {
            saveSettingsSnapshot(snap);
            BoxApplication.sendSettings(snap);
            Log.d(TAG, "settings -> IPC: " + snap.getAimDistance() + "m / " + snap.getAimHit() + "%");
        });
    }

    // ---------- IPC status (visible proof that the socket is alive) ----------
    private void startIpcStatusPoll() {
        gameHandler.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    if (tvIpcStatus != null) {
                        boolean bridge = BoxApplication.getIpcBridge() != null;
                        boolean connected = BoxApplication.isIpcConnected();
                        tvIpcStatus.setText(connected ? "IPC LINKED" : (bridge ? "IPC WAIT" : "IPC OFF"));
                        tvIpcStatus.setTextColor(Color.parseColor(connected ? "#22C55E" : "#F8FAFC"));
                    }
                } catch (Throwable ignored) {}
                gameHandler.postDelayed(this, 1500);
            }
        }, 800);
    }

    // ---------- menu ----------
    private void toggleMenu() {
        if (menuFloatingView == null || windowManager == null || menuParams == null) return;
        if (menuFloatingView.getParent() != null) {
            windowManager.removeView(menuFloatingView);
            if (logoFloatingView != null) logoFloatingView.setVisibility(View.VISIBLE);
            isMenuOpen = false;
            Log.i(TAG, "toggleMenu: closed");
        } else {
            menuParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            try {
                windowManager.addView(menuFloatingView, menuParams);
                if (logoFloatingView != null) logoFloatingView.setVisibility(View.GONE);
                isMenuOpen = true;
                Log.i(TAG, "toggleMenu: opened");
            } catch (Throwable t) {
                Log.e(TAG, "toggleMenu: addView failed: " + t.getMessage());
                Toast.makeText(this, "Overlay attach failed", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void switchTab(int tab) {
        if (layoutFor(1) != null) layoutFor(1).setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        if (layoutFor(2) != null) layoutFor(2).setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        if (layoutFor(3) != null) layoutFor(3).setVisibility(tab == 3 ? View.VISIBLE : View.GONE);
        if (layoutFor(4) != null) layoutFor(4).setVisibility(tab == 4 ? View.VISIBLE : View.GONE);
        LinearLayout[] btns = {button1, button2, button3, button4};
        ImageView[] imgs = {img1, img2, img3, img4};
        for (int i = 0; i < btns.length; i++) {
            if (btns[i] != null) btns[i].setBackgroundResource(i + 1 == tab ? R.drawable.hxc_tab_active : R.drawable.hxc_tab_inactive);
        }
    }

    private View layoutFor(int tab) {
        return menuFloatingView == null ? null :
                menuFloatingView.findViewById(tab == 1 ? R.id.hxc_layout1 :
                        tab == 2 ? R.id.hxc_layout2 :
                                tab == 3 ? R.id.hxc_layout3 : R.id.hxc_layout4);
    }

    private void syncCheckboxes() {
        if (settings == null) return;
        if (cbLine != null) cbLine.setChecked(settings.isLine());
        if (cbHealth != null) cbHealth.setChecked(settings.isHealth());
        if (cbName != null) cbName.setChecked(settings.isName());
        if (cbBox != null) cbBox.setChecked(settings.isBox());
        if (cbDistance != null) cbDistance.setChecked(settings.isDistance());
        if (cbSkeleton != null) cbSkeleton.setChecked(settings.isSkeleton());
        if (cbVehicles != null) cbVehicles.setChecked(settings.isVehicles());
        if (cbItems != null) cbItems.setChecked(settings.isItems());
        if (cbGrenade != null) cbGrenade.setChecked(settings.isGrenade());
        if (cbLegitTrack != null) cbLegitTrack.setChecked(settings.isLegitTrack());
        if (cbAimbot != null) cbAimbot.setChecked(settings.isAimbot());
        if (cbTimeLimit != null) cbTimeLimit.setChecked(settings.isTimeLimit());
        if (cbIpadView != null) cbIpadView.setChecked(settings.isIpadView());
        if (cb120Fps != null) cb120Fps.setChecked(settings.is120Fps());
        if (sbAimDistance != null) sbAimDistance.setProgress(settings.getAimDistance());
        if (sbAimHit != null) sbAimHit.setProgress(settings.getAimHit());
        if (sbIpadViewRange != null) sbIpadViewRange.setProgress(settings.getIpadViewRange());
        if (tvAimDistance != null) tvAimDistance.setText(settings.getAimDistance() + "m");
        if (tvAimHit != null) tvAimHit.setText(settings.getAimHit() + "%");
        if (tvAimDistanceWarning != null) tvAimDistanceWarning.setVisibility(settings.getAimDistance() > 120 ? View.VISIBLE : View.GONE);
        if (tvIgnoreBot != null) {
            tvIgnoreBot.setBackgroundResource(settings.isIgnoreBot() ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
        }
        if (tvIgnoreKnocked != null) {
            tvIgnoreKnocked.setBackgroundResource(settings.isIgnoreKnocked() ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
        }
        if (tvSoundEffects != null) {
            tvSoundEffects.setBackgroundResource(settings.isSoundEffectsEnabled() ? R.drawable.hxc_toggle_on : R.drawable.hxc_toggle_off);
        }
    }

    private void showConfirmationPopup(String settingName, int value) {
        if (windowManager == null) return;
        if (popupView != null) { try { windowManager.removeView(popupView); } catch (Exception ignored) {} }
        popupView = LayoutInflater.from(new ContextThemeWrapper(this, R.style.AppTheme))
                .inflate(R.layout.hxc_popup_confirm, null);
        popupParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        popupParams.gravity = Gravity.CENTER;

        TextView msg = popupView.findViewById(R.id.hxc_popup_message);
        String text = "aimDistance".equals(settingName)
                ? "Exceeding limit may Flag your id for 7 Day Ban."
                : "Apply <b>" + settingName + "</b> = " + value + '?';
        if (msg != null) msg.setText(Html.fromHtml(text));

        Button confirmBtn = popupView.findViewById(R.id.hxc_popup_confirm);
        Button cancelBtn = popupView.findViewById(R.id.hxc_popup_cancel);
        confirmBtn.setEnabled(false);
        new CountDownTimer(10000, 1000) {
            @Override public void onFinish() { confirmBtn.setEnabled(true); confirmBtn.setText("Confirm"); }
            @Override public void onTick(long millis) { confirmBtn.setText("Confirm (" + (millis / 1000) + ')'); }
        }.start();

        confirmBtn.setOnClickListener(v -> {
            if ("aimDistance".equals(settingName)) {
                if (settings != null) { settings.setAimDistanceConfirmed(true); settings.setAimDistance(value); }
            } else if ("aimHit".equals(settingName)) {
                isAimHitConfirmed = true;
                if (settings != null) settings.setAimHit(value);
            }
            persistAndSync();
            gameHandler.postDelayed(() -> {
                try { if (popupView != null) windowManager.removeView(popupView); } catch (Exception ignored) {}
                popupView = null;
            }, 150);
        });
        cancelBtn.setOnClickListener(v -> {
            syncCheckboxes();
            gameHandler.postDelayed(() -> {
                try { if (popupView != null) windowManager.removeView(popupView); } catch (Exception ignored) {}
                popupView = null;
            }, 150);
        });
        windowManager.addView(popupView, popupParams);
    }

    private void startVisibilityPoll() {
        gameHandler.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    if (isMenuOpen) {
                        if (menuFloatingView != null && menuFloatingView.getParent() == null) {
                            menuParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                            windowManager.addView(menuFloatingView, menuParams);
                        }
                        if (logoFloatingView != null) logoFloatingView.setVisibility(View.GONE);
                    } else {
                        if (logoFloatingView != null && logoFloatingView.getParent() == null) {
                            windowManager.addView(logoFloatingView, logoParams);
                        }
                        if (logoFloatingView != null) logoFloatingView.setVisibility(View.VISIBLE);
                    }
                } catch (Throwable ignored) {}
                gameHandler.postDelayed(this, 5000);
            }
        }, 5000);
    }

    private void teardownFloatingViews() {
        try {
            if (logoFloatingView != null && logoFloatingView.getParent() != null) windowManager.removeView(logoFloatingView);
            if (menuFloatingView != null && menuFloatingView.getParent() != null) windowManager.removeView(menuFloatingView);
            if (popupView != null && popupView.getParent() != null) windowManager.removeView(popupView);
        } catch (Throwable ignored) {}
    }

    private int getPxFromDp(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }
}
