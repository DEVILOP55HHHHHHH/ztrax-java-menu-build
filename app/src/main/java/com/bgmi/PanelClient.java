package com.bgmi;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Fully Java panel client. The old native Check() did this hidden in C++.
 * Endpoint is the same one used by the native code:
 * https://ligerloader.dynamicflash.xyz/connect
 */
public final class PanelClient {

    public static final String PANEL_URL = "https://ligerloader.dynamicflash.xyz/connect";

    private static final String TAG = "PanelClient";

    public static final class Result {
        public final boolean success;
        public final String message;
        public final String token;
        public final String expiry;
        public final String enc;
        public final String modName;

        Result(boolean success, String message, String token, String expiry, String enc, String modName) {
            this.success = success;
            this.message = message;
            this.token = token;
            this.expiry = expiry;
            this.enc = enc;
            this.modName = modName;
        }

        public boolean ok() {
            return success;
        }
    }

    private PanelClient() {}

    public static Result check(Context context, String userKey) {
        if (userKey == null || userKey.trim().isEmpty()) {
            return fail("Please enter key");
        }
        String key = userKey.trim();
        try {
            String androidId = "";
            if (context != null) {
                androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            }
            if (androidId == null || androidId.isEmpty()) androidId = "android_fallback";

            String raw = key + androidId + Build.MODEL + Build.BRAND;
            String hwid = md5(raw.getBytes(StandardCharsets.UTF_8));

            String body = "game=PUBG&user_key=" + urlEncode(key) + "&serial=" + urlEncode(hwid);
            String response = LogAct.httpPostPanel(PANEL_URL, body);
            if (response == null || response.isEmpty()) return fail("Empty server response");
            if (response.startsWith("NET_ERR:") || response.startsWith("HTTP_ERR:")) {
                return fail(response);
            }

            int start = response.indexOf('{');
            if (start < 0) return fail("Invalid server response (non-JSON)");

            JSONObject result = new JSONObject(response.substring(start));
            boolean success = parseBool(result.opt("status"));

            String token = "";
            String enc = "";
            String exp = "";
            String mod = "";

            Object dataObj = result.opt("data");
            JSONObject data = (dataObj instanceof JSONObject) ? (JSONObject) dataObj : result;

            if (data.has("token")) token = data.optString("token", "");
            if (data.has("Enc")) enc = data.optString("Enc", "");
            if (data.has("modname")) mod = data.optString("modname", "");

            String[] expKeys = {"EXP", "exp", "expiry", "expire_date", "expired"};
            for (String k : expKeys) {
                if (data.has(k)) {
                    exp = data.optString(k, "");
                    break;
                }
            }

            if (!success) {
                String reason = result.optString("reason", "");
                if (reason.isEmpty()) reason = result.optString("message", "Authentication failed");
                return fail(reason);
            }

            String message = "Activated";
            if (!mod.isEmpty()) message = mod + " Activated";
            return new Result(true, message, token, exp, enc, mod);
        } catch (Throwable t) {
            Log.e(TAG, "panel check failed: " + t.getMessage());
            return fail("Panel error: " + t.getMessage());
        }
    }

    private static boolean parseBool(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() == 1;
        if (o instanceof String) {
            String s = ((String) o).trim().toLowerCase();
            return s.equals("true") || s.equals("1") || s.equals("success") || s.equals("ok");
        }
        return false;
    }

    private static Result fail(String message) {
        return new Result(false, message, "", "", "", "");
    }

    private static String md5(byte[] bytes) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String urlEncode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Throwable ignored) {
            return s;
        }
    }
}
