package com.phicomm.r1.xiaozhi;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.NetworkInterface;
import java.util.Locale;
import java.util.UUID;

/** Persisted settings and the identity sent to the server. */
final class Settings {
    private Settings() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("xiaozhi", Context.MODE_PRIVATE);
    }

    static String otaUrl(Context c) {
        return prefs(c).getString("ota_url", "");
    }

    static void setOtaUrl(Context c, String url) {
        prefs(c).edit().putString("ota_url", url.trim()).apply();
    }

    static synchronized String clientId(Context c) {
        String id = prefs(c).getString("client_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs(c).edit().putString("client_id", id).apply();
        }
        return id;
    }

    static String deviceId() {
        try {
            byte[] mac = NetworkInterface.getByName("wlan0").getHardwareAddress();
            StringBuilder s = new StringBuilder();
            for (byte b : mac) {
                if (s.length() > 0) {
                    s.append(':');
                }
                s.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return s.toString();
        } catch (Exception e) {
            return "02:00:00:00:00:01";
        }
    }
}
