package com.bgmi;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class DateUtils {

    private static final String[] PATTERNS = {
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "dd-MM-yyyy HH:mm:ss",
            "dd-MM-yyyy HH:mm"
    };

    private DateUtils() {}

    public static String formatExpiryToIST(String raw) {
        if (raw == null) return "--";

        String trimmed = raw.trim();
        if (trimmed.isEmpty() || ":NOTLOADED".equals(trimmed) || "NULL".equals(trimmed)) {
            return "--";
        }

        Date date = null;
        for (String pattern : PATTERNS) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.US);
                // If pattern does not contain timezone (X or Z), assume UTC
                if (!pattern.contains("X") && !pattern.contains("Z")) {
                    sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                }
                date = sdf.parse(trimmed);
                if (date != null) break;
            } catch (Exception ignored) {
                // continue to next pattern
            }
        }

        if (date == null) {
            return trimmed; // fallback – return original
        }

        SimpleDateFormat outputFormat = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US);
        outputFormat.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return outputFormat.format(date);
    }
}