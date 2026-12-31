package com.muse.trailwatch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Tiny LAN HTTP endpoint embedded in TrackService so the phone companion app can
 * list, upload and delete GPX tracks and offline map packages over the same Wi-Fi.
 * GET  /status                     -> JSON status + file lists
 * POST /upload?type=gpx&name=...   -> raw body saved into /sdcard/TrailWatch/import/
 * POST /upload?type=map&name=...   -> .twmap zip unpacked into /sdcard/TrailWatch/maps/
 * DELETE /file?type=gpx|map&name=...
 */
public class WatchHttpServer {
    public static final int PORT = 8765;

    public interface OnChangeListener {
        void onMapChanged();
    }

    private volatile boolean running;
    private ServerSocket server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final OfflineMap offline;
    private volatile OnChangeListener listener;

    public WatchHttpServer(OfflineMap offline) {
        this.offline = offline;
    }

    public void setListener(OnChangeListener l) {
        this.listener = l;
    }

    public void start() {
        if (running) return;
        running = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    server = new ServerSocket(PORT);
                    server.setReuseAddress(true);
                    while (running) {
                        try {
                            final Socket s = server.accept();
                            s.setSoTimeout(30000);
                            pool.execute(new Runnable() {
                                @Override public void run() { handle(s); }
                            });
                        } catch (Exception e) {
                            if (running) {
                                try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                            }
                        }
                    }
                } catch (Exception e) {
                    running = false;
                }
            }
        }, "tw-http").start();
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        pool.shutdownNow();
    }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
            while (nets.hasMoreElements()) {
                NetworkInterface ni = nets.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "192.168.1.1";
    }

    private static String safeName(String raw) {
        if (raw == null) return null;
        try {
            raw = URLDecoder.decode(raw, "UTF-8");
        } catch (Exception ignored) {}
        if (raw.length() > 120 || raw.contains("/") || raw.contains("\\") || raw.contains("..")
                || raw.trim().length() == 0 || raw.startsWith(".")) return null;
        return raw;
    }

    private static Map<String, String> query(String path) {
        Map<String, String> m = new HashMap<String, String>();
        int q = path.indexOf('?');
        if (q < 0) return m;
        for (String part : path.substring(q + 1).split("&")) {
            int e = part.indexOf('=');
            if (e > 0) {
                try {
                    m.put(part.substring(0, e), URLDecoder.decode(part.substring(e + 1), "UTF-8"));
                } catch (Exception ignored) {}
            }
        }
        return m;
    }

    private void handle(Socket s) {
        try {
            InputStream raw = s.getInputStream();
            String header = readHeader(raw);
            if (header == null) return;
            String[] hlines = header.split("\r\n");
            String[] parts = hlines[0].split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase();
            String path = parts[1];
            long length = 0;
            for (int i = 1; i < hlines.length; i++) {
                String h = hlines[i];
                if (h.toLowerCase().startsWith("content-length:")) {
                    try { length = Long.parseLong(h.substring(15).trim()); } catch (Exception ignored) {}
                }
            }
            Map<String, String> q = query(path);
            String clean = path.indexOf('?') >= 0 ? path.substring(0, path.indexOf('?')) : path;
            JSONObject res = new JSONObject();
            int code = 200;
            if ("GET".equals(method) && "/status".equals(clean)) {
                res = status();
            } else if ("POST".equals(method) && "/upload".equals(clean)) {
                code = upload(raw, q, length, res);
            } else if ("DELETE".equals(method) && "/file".equals(clean)) {
                code = delete(q, res);
            } else {
                code = 404;
                res.put("ok", false).put("error", "not found");
            }
            byte[] body = res.toString().getBytes("UTF-8");
            OutputStream out = s.getOutputStream();
            String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + body.length + "\r\n"
                    + "Access-Control-Allow-Origin: *\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes("UTF-8"));
            out.write(body);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private JSONObject status() throws Exception {
        JSONObject j = new JSONObject();
        j.put("ok", true);
        j.put("app", "TrailWatch");
        j.put("version", "2.1.0");
        j.put("ip", localIp());
        j.put("port", PORT);
        j.put("recording", AppState.recording);
        JSONArray maps = new JSONArray();
        for (OfflineMap.Info inf : offline.list()) {
            JSONObject o = new JSONObject();
            o.put("name", inf.folder);
            o.put("title", inf.title);
            o.put("tiles", inf.tiles);
            o.put("minZ", inf.minZ);
            o.put("maxZ", inf.maxZ);
            maps.put(o);
        }
        j.put("maps", maps);
        JSONArray gpx = new JSONArray();
        File imp = Repo.importDir();
        File[] fs = imp.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".gpx")) {
                    JSONObject o = new JSONObject();
                    o.put("name", f.getName());
                    o.put("size", f.length());
                    gpx.put(o);
                }
            }
        }
        j.put("gpx", gpx);
        return j;
    }

    private static String readHeader(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(2048);
        int b;
        while ((b = in.read()) >= 0) {
            bo.write(b);
            if (bo.size() >= 4) {
                byte[] a = bo.toByteArray();
                int n = a.length;
                if (a[n - 4] == '\r' && a[n - 3] == '\n' && a[n - 2] == '\r' && a[n - 1] == '\n') {
                    return new String(a, 0, n - 4, "UTF-8");
                }
            }
            if (bo.size() > 16384) break;
        }
        return null;
    }

    private int upload(InputStream in, Map<String, String> q, long length, JSONObject res) throws Exception {
        String type = q.get("type");
        String name = safeName(q.get("name"));
        if (name == null || length <= 0 || length > 250L * 1024 * 1024) {
            res.put("ok", false).put("error", "invalid name or size");
            return 400;
        }
        if ("gpx".equals(type)) {
            if (!name.toLowerCase().endsWith(".gpx")) name += ".gpx";
            File dest = new File(Repo.importDir(), name);
            streamTo(in, dest, length);
            AppState.postMessage("已导入轨迹 " + name);
            res.put("ok", true).put("type", "gpx").put("name", name).put("size", dest.length());
            return 200;
        }
        if ("map".equals(type)) {
            if (!name.toLowerCase().endsWith(".twmap") && !name.toLowerCase().endsWith(".zip")) name += ".twmap";
            File tmp = new File(offline.dir(), "_upload_" + System.currentTimeMillis() + ".zip");
            streamTo(in, tmp, length);
            String base = name.substring(0, name.lastIndexOf('.'));
            File dest = new File(offline.dir(), base);
            try {
                unzip(tmp, dest);
            } finally {
                tmp.delete();
            }
            offline.reload();
            OfflineMap.Info info = null;
            for (OfflineMap.Info i : offline.list()) {
                if (i.folder.equals(base)) info = i;
            }
            OnChangeListener l = listener;
            if (l != null) l.onMapChanged();
            AppState.postMessage("已导入离线地图 " + (info != null ? info.title : base));
            res.put("ok", true).put("type", "map").put("name", base)
                    .put("title", info != null ? info.title : base)
                    .put("tiles", info != null ? info.tiles : 0);
            return 200;
        }
        res.put("ok", false).put("error", "unknown type");
        return 400;
    }

    private int delete(Map<String, String> q, JSONObject res) throws Exception {
        String type = q.get("type");
        String name = safeName(q.get("name"));
        if (name == null) {
            res.put("ok", false).put("error", "invalid name");
            return 400;
        }
        boolean ok = false;
        if ("gpx".equals(type)) {
            File f = new File(Repo.importDir(), name);
            ok = f.isFile() && f.delete();
        } else if ("map".equals(type)) {
            ok = offline.delete(name);
            OnChangeListener l = listener;
            if (l != null) l.onMapChanged();
        }
        res.put("ok", ok);
        return ok ? 200 : 404;
    }

    private static void streamTo(InputStream in, File dest, long length) throws Exception {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        OutputStream out = new FileOutputStream(dest);
        byte[] buf = new byte[16384];
        long left = length;
        try {
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new Exception("truncated body");
                out.write(buf, 0, n);
                left -= n;
            }
        } finally {
            out.close();
        }
    }

    private static void unzip(File zip, File dest) throws Exception {
        if (dest.exists()) deleteTree(dest);
        dest.mkdirs();
        ZipInputStream zin = new ZipInputStream(new FileInputStream(zip));
        try {
            ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = zin.getNextEntry()) != null) {
                String n = e.getName();
                if (n.contains("..") || n.startsWith("/") || n.contains("\\")) continue;
                File f = new File(dest, n);
                if (e.isDirectory()) {
                    f.mkdirs();
                } else {
                    File p = f.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    OutputStream out = new FileOutputStream(f);
                    int k;
                    while ((k = zin.read(buf)) > 0) out.write(buf, 0, k);
                    out.close();
                }
                zin.closeEntry();
            }
        } finally {
            zin.close();
        }
    }

    private static void deleteTree(File f) {
        File[] list = f.listFiles();
        if (list != null) for (File c : list) deleteTree(c);
        f.delete();
    }
}
