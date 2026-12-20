package com.bgmi;

/**
 * Java-side auth state. Kept fully in Java so the panel logic is open/readable.
 * The IPC bridge reads this when the native lib asks for auth status.
 */
public final class AuthState {

    private static final long WINDOW_MS = 10 * 60 * 1000L; // 10 minutes

    private static volatile boolean active = false;
    private static volatile long grantedAtMs = 0L;
    private static volatile String message = "Contact Reseller";
    private static volatile String expiry = ":NOTLOADED";
    private static volatile String token = "";
    private static volatile String enc = "";

    private AuthState() {}

    public static void grant(String msg, String exp, String tok, String encrypted) {
        message = (msg == null || msg.isEmpty()) ? "Activated" : msg;
        expiry = (exp == null || exp.isEmpty()) ? ":NOTLOADED" : exp;
        token = tok == null ? "" : tok;
        enc = encrypted == null ? "" : encrypted;
        grantedAtMs = System.currentTimeMillis();
        active = true;
    }

    public static void clear() {
        active = false;
        grantedAtMs = 0L;
        message = "Contact Reseller";
        expiry = ":NOTLOADED";
        token = "";
        enc = "";
    }

    public static boolean isActive() {
        if (!active) return false;
        if (System.currentTimeMillis() - grantedAtMs > WINDOW_MS) {
            active = false;
            return false;
        }
        return true;
    }

    public static String getMessage() {
        return isActive() ? message : "Auth expired / login again";
    }

    public static String getExpiry() {
        return expiry;
    }

    public static String getToken() {
        return token;
    }

    public static String getEnc() {
        return enc;
    }
}
