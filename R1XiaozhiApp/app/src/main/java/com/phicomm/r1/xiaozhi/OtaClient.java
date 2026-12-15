package com.phicomm.r1.xiaozhi;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Asks the server's OTA endpoint where the voice WebSocket is. */
final class OtaClient {
    static final class Endpoint {
        final String url;
        final String token;

        Endpoint(String url, String token) {
            this.url = url;
            this.token = token;
        }
    }

    private OtaClient() {
    }

    static Endpoint fetch(Context c, String otaUrl) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(otaUrl).openConnection();
        try {
            http.setConnectTimeout(5000);
            http.setReadTimeout(5000);
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "application/json");
            http.setRequestProperty("Device-Id", Settings.deviceId());
            http.setRequestProperty("Client-Id", Settings.clientId(c));
            JSONObject body = new JSONObject()
                    .put("application", new JSONObject().put("name", "r1-xiaozhi").put("version", "2.0.0"))
                    .put("board", new JSONObject().put("type", "phicomm-r1"))
                    .put("mac_address", Settings.deviceId());
            try (OutputStream out = http.getOutputStream()) {
                out.write(body.toString().getBytes("UTF-8"));
            }
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            try (InputStream in = http.getInputStream()) {
                byte[] buffer = new byte[2048];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    text.write(buffer, 0, n);
                }
            }
            JSONObject ws = new JSONObject(text.toString("UTF-8")).getJSONObject("websocket");
            return new Endpoint(ws.getString("url"), ws.optString("token"));
        } finally {
            http.disconnect();
        }
    }
}
