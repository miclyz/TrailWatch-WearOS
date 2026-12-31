package com.muse.trailwatch.companion;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** HTTP client for the TrailWatch watch-side LAN receiver (port 8765). */
public final class WatchClient {
    public static final int PORT = 8765;

    private WatchClient() {}

    private static String base(String ip) {
        String s = ip == null ? "" : ip.trim();
        if (s.contains(":")) s = s.substring(0, s.indexOf(':'));
        return "http://" + s + ":" + PORT;
    }

    private static JSONObject request(String url, String method, byte[] body, String contentType) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(8000);
        c.setReadTimeout(120000);
        c.setDoInput(true);
        if (body != null) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            OutputStream out = c.getOutputStream();
            out.write(body);
            out.close();
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in != null ? new String(TileCache.readAll(in), "UTF-8") : "{}";
        c.disconnect();
        JSONObject j = new JSONObject(text);
        if (code >= 400 || !j.optBoolean("ok", false)) {
            throw new Exception(j.optString("error", "HTTP " + code));
        }
        return j;
    }

    public static JSONObject status(String ip) throws Exception {
        return request(base(ip) + "/status", "GET", null, null);
    }

    public static JSONObject upload(String ip, String type, String name, byte[] data) throws Exception {
        String n = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
        String ct = "gpx".equals(type) ? "application/gpx+xml" : "application/zip";
        return request(base(ip) + "/upload?type=" + type + "&name=" + n, "POST", data, ct);
    }

    public static JSONObject delete(String ip, String type, String name) throws Exception {
        String n = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
        return request(base(ip) + "/file?type=" + type + "&name=" + n, "DELETE", null, null);
    }
}
