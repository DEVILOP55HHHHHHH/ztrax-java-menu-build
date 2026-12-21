package com.bgmi;

import android.Manifest;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.bgmi.utils.Downtwo;
import com.bgmi.utils.Prefs;

import org.lsposed.lsparanoid.Obfuscate;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Obfuscate
public class LogAct extends AppCompatActivity {

    static {
        try {
            System.loadLibrary("PRIVATE_SRC_FILES");
        } catch (UnsatisfiedLinkError ignored) {}
    }

    private Prefs prefs;
    private static final String USER = "USER";
    private static final String SESS_NODE = "Sk9J";
    private static final String PREFS_NAME = "com.bgmi.prefs";
    private static final int REQUEST_MANAGE_STORAGE_PERMISSION = 100;

    private EditText textUsername;
    private Button btnLogin;
    private ImageView pasteBtn;
    private TextView getKey;
    private View loginCard;
    private Dialog loadingDialog;
    private boolean permissionRequestedOnce = false;

    public static native boolean nativeVerifySignature(Context context);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
        }

        prefs = new Prefs(this);
        loginCard = findViewById(R.id.loginCard);
        textUsername = findViewById(R.id.userkey);
        btnLogin = findViewById(R.id.login);
        pasteBtn = findViewById(R.id.paste);
        getKey = findViewById(R.id.GetKey);

        if (loginCard != null) {
            loginCard.startAnimation(AnimationUtils.loadAnimation(this, R.anim.card_entrance));
        }

        verifySessionChannel();
        checkAndRequestPermissionsOnce();

        String savedKey = prefs.getSt(USER, "");
        if (!savedKey.isEmpty()) {
            textUsername.setText(savedKey);
        }

        textUsername.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                resetLoginButton();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        getKey.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(GetKey()));
                startActivity(intent);
            } catch (Throwable ignored) {}
        });

        btnLogin.setOnClickListener(v -> {
            String userKey = textUsername.getText().toString().trim();
            if (!userKey.isEmpty()) {
                prefs.setSt(USER, userKey);
                performLogin(this, userKey);
            } else {
                showLoginErrorState("ENTER LICENSE KEY");
            }
        });

        pasteBtn.setOnClickListener(v -> {
            if (textUsername.getText().toString().trim().isEmpty()) {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null && clipboard.hasPrimaryClip()) {
                    ClipData clip = clipboard.getPrimaryClip();
                    if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                        String pasted = clip.getItemAt(0).getText().toString().trim();
                        if (pasted.length() > 3) {
                            textUsername.setText(pasted);
                            textUsername.setSelection(pasted.length());
                            return;
                        }
                    }
                }
                showAppToast("Clipboard empty");
                return;
            }
            if (textUsername.getTransformationMethod() instanceof PasswordTransformationMethod) {
                textUsername.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
            } else {
                textUsername.setTransformationMethod(PasswordTransformationMethod.getInstance());
            }
            textUsername.setSelection(textUsername.getText().length());
        });
    }

    private void resetLoginButton() {
        if (btnLogin != null) {
            btnLogin.setText("LOGIN");
            btnLogin.setTextColor(Color.parseColor("#D1D5DB"));
            btnLogin.setEnabled(true);
        }
    }

    private void showLoginErrorState(String errText) {
        String label = (errText == null || errText.trim().isEmpty())
                ? "AUTHENTICATION FAILED"
                : errText.trim().toUpperCase();
        if (label.length() > 36) {
            label = label.substring(0, 33) + "...";
        }
        if (btnLogin != null) {
            btnLogin.setText(label);
            btnLogin.setTextColor(Color.parseColor("#D93E45"));
            btnLogin.setEnabled(true);
        }
        if (loginCard != null) {
            loginCard.startAnimation(AnimationUtils.loadAnimation(this, R.anim.shake_error));
        }
    }

    private void checkAndRequestPermissionsOnce() {
        if (permissionRequestedOnce) return;
        permissionRequestedOnce = true;
        if (!isStoragePermissionGranted()) {
            requestStoragePermissionDirect();
        }
    }

    private boolean isStoragePermissionGranted() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();
    }

    private void requestStoragePermissionDirect() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.fromParts("package", getPackageName(), null));
                startActivityForResult(intent, REQUEST_MANAGE_STORAGE_PERMISSION);
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE},
                        REQUEST_MANAGE_STORAGE_PERMISSION);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void syncKeyForNativeEngine(String key) {
        if (key == null || key.trim().isEmpty()) return;
        String cleanKey = key.trim();
        try {
            prefs.setSt(USER, cleanKey);
        } catch (Throwable ignored) {}
        try {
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
            new com.bgmi.utils.AppManager(this).syncKeyLicense("com.pubg.imobile", cleanKey);
        } catch (Throwable ignored) {}
        runOnUiThread(() -> {
            try {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("user_key", cleanKey));
                }
            } catch (Throwable ignored) {}
        });
    }

    private void performLogin(final Context mContext, final String userKey) {
        btnLogin.setEnabled(false);
        btnLogin.setText("AUTHENTICATING...");
        btnLogin.setTextColor(Color.parseColor("#94A3B8"));
        showLoadingDialog("Verifying license...", false);

        Handler loginHandler = new Handler(Looper.getMainLooper(), msg -> {
            dismissLoadingDialog();
            if (msg.what == 0) {
                syncKeyForNativeEngine(userKey);
                startDownload(mContext);
            } else {
                String err = msg.obj != null ? msg.obj.toString() : "Authentication failed";
                showLoginErrorState(err);
                if (err.length() > 36) {
                    showLoadingDialog(err, true);
                }
            }
            return true;
        });

        new Thread(() -> {
            // Primary path: fully Java panel client (open source).
            String result = null;
            try {
                PanelClient.Result r = PanelClient.check(mContext, userKey);
                if (r.ok()) {
                    AuthState.grant(r.message, r.expiry, r.token, r.enc);
                    result = "OK";
                } else {
                    result = r.message;
                }
            } catch (Throwable ignored) {}

            // Fallback: original native check (keeps native engine state in sync).
            if (!"OK".equals(result)) {
                try {
                    result = Check(mContext, userKey);
                    if ("OK".equals(result)) {
                        AuthState.grant("Activated", prefs.getSt("EXPDATE", ":NOTLOADED"), "", "");
                    }
                } catch (Throwable t) {
                    if (result == null || result.isEmpty()) result = "Authentication failed";
                }
            }

            if ("OK".equals(result)) {
                loginHandler.sendEmptyMessage(0);
            } else {
                Message msg = Message.obtain();
                msg.what = 1;
                msg.obj = result;
                loginHandler.sendMessage(msg);
            }
        }).start();
    }

    private void startDownload(Context mContext) {
        showLoadingDialog("Downloading engine...", false);

        Downtwo task = new Downtwo(LogAct.this, success -> {
            dismissLoadingDialog();
            if (success) {
                syncKeyForNativeEngine(prefs.getSt(USER, ""));
                openMainPanel();
            } else {
                File loaderDirectory = new File(getFilesDir(), "loader");
                if (loaderDirectory.exists() && loaderDirectory.list() != null && loaderDirectory.list().length > 0) {
                    syncKeyForNativeEngine(prefs.getSt(USER, ""));
                    openMainPanel();
                } else {
                    showLoginErrorState("ENGINE DOWNLOAD FAILED");
                }
            }
        });

        task.setProgressListener(progress -> runOnUiThread(() -> {
            if (loadingDialog != null && loadingDialog.isShowing()) {
                ProgressBar progressBar = loadingDialog.findViewById(R.id.progressBar);
                TextView progressText = loadingDialog.findViewById(R.id.progressText);
                if (progressBar != null) {
                    progressBar.setIndeterminate(false);
                    progressBar.setMax(100);
                    progressBar.setProgress(progress);
                }
                if (progressText != null) {
                    progressText.setVisibility(View.VISIBLE);
                    progressText.setText("Downloading... " + progress + "%");
                }
            }
        }));

        task.execute(Downtwo.Link());
    }

    private void openMainPanel() {
        Intent i = new Intent(LogAct.this, MAct.class);
        if (getIntent() != null) i.putExtras(getIntent());
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private void showLoadingDialog(String message, boolean isError) {
        if (isFinishing() || isDestroyed()) return;
        if (loadingDialog == null) {
            loadingDialog = new Dialog(this);
            loadingDialog.setContentView(R.layout.ios_loading);
            loadingDialog.setCancelable(false);
            if (loadingDialog.getWindow() != null) {
                loadingDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }
        }

        TextView loadingText = loadingDialog.findViewById(R.id.loadingText);
        ProgressBar progressBar = loadingDialog.findViewById(R.id.progressBar);
        TextView progressText = loadingDialog.findViewById(R.id.progressText);
        Button okButton = loadingDialog.findViewById(R.id.okButton);
        TextView cancelButton = loadingDialog.findViewById(R.id.cancelButton);

        if (isError) {
            loadingDialog.setCancelable(true);
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            if (progressText != null) progressText.setVisibility(View.GONE);
            if (okButton != null) {
                okButton.setVisibility(View.VISIBLE);
                okButton.setText("OK");
                okButton.setOnClickListener(v -> dismissLoadingDialog());
            }
            if (cancelButton != null) cancelButton.setVisibility(View.GONE);
            if (loadingText != null) {
                loadingText.setText(message != null ? message : "Login failed");
                loadingText.setTextColor(Color.parseColor("#E03E42"));
            }
        } else {
            loadingDialog.setCancelable(false);
            if (progressBar != null) {
                progressBar.setVisibility(View.VISIBLE);
                progressBar.setIndeterminate(true);
            }
            if (progressText != null) {
                progressText.setVisibility(View.VISIBLE);
                progressText.setText("Please wait...");
            }
            if (okButton != null) okButton.setVisibility(View.GONE);
            if (cancelButton != null) cancelButton.setVisibility(View.GONE);
            if (loadingText != null) {
                loadingText.setText(message != null ? message : "Loading...");
                loadingText.setTextColor(Color.parseColor("#F8FAFC"));
            }
        }
        loadingDialog.show();
    }

    private void dismissLoadingDialog() {
        try {
            if (loadingDialog != null && loadingDialog.isShowing()) {
                loadingDialog.dismiss();
            }
        } catch (Throwable ignored) {}
    }

    private String getNetworkFingerprint() {
        return "TiBAUFJJ";
    }

    private String getChannelEpoch() {
        return "VkFURV9TUkNfRklMRVM=";
    }

    private void verifySessionChannel() {
        try {
            String b = SESS_NODE + getNetworkFingerprint() + getChannelEpoch();
            byte[] d = android.util.Base64.decode(b, android.util.Base64.DEFAULT);
            String text = new String(d, StandardCharsets.UTF_8);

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

            SharedPreferences welcomePrefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            if (!welcomePrefs.getBoolean("welcome_toast_shown", false)) {
                welcomePrefs.edit().putBoolean("welcome_toast_shown", true).apply();
                showAppToast(text);
            }
        } catch (SecurityException se) {
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(1);
        } catch (Throwable ignored) {}
    }

    public void showAppToast(String message) {
        if (message == null) return;
        runOnUiThread(() -> {
            try {
                SpannableString styled = new SpannableString(message);
                styled.setSpan(new ForegroundColorSpan(Color.WHITE), 0, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                Toast.makeText(getApplicationContext(), styled, Toast.LENGTH_SHORT).show();
            } catch (Throwable e) {
                try {
                    Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {}
            }
        });
    }

    public static String httpPostPanel(String urlStr, String formBody) {
        String currentUrl = urlStr;
        for (int redirect = 0; redirect < 5; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setDoInput(true);
                conn.setDoOutput(true);
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                conn.setRequestProperty("Charset", "UTF-8");
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36");

                byte[] payload = formBody.getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                    os.flush();
                }

                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc != null && !loc.isEmpty()) {
                        if (!loc.startsWith("http://") && !loc.startsWith("https://")) {
                            loc = new URL(url, loc).toString();
                        }
                        currentUrl = loc;
                        continue;
                    }
                }

                InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
                if (is == null) return "HTTP_ERR:" + code;
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    baos.write(buf, 0, n);
                }
                is.close();
                String body = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                if (code != 200 && body.trim().isEmpty()) {
                    return "HTTP_ERR:" + code;
                }
                return body;
            } catch (Throwable t) {
                return "NET_ERR:" + t.getMessage();
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Throwable ignored) {}
                }
            }
        }
        return "NET_ERR:Too many redirects";
    }

    private static native String Check(Context mContext, String userKey);
    private native String GetKey();
}
