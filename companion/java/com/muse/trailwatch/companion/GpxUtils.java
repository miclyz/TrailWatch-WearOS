package com.muse.trailwatch.companion;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Minimal GPX 1.1 reader / writer (WGS-84). */
public final class GpxUtils {
    private GpxUtils() {}

    public static List<TrackPoint> parse(File f) throws Exception {
        return parse(new BufferedInputStream(new FileInputStream(f)));
    }

    public static List<TrackPoint> parse(java.io.InputStream in) throws Exception {
        try {
            List<TrackPoint> out = new ArrayList<TrackPoint>();
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, "UTF-8");
        int ev = p.getEventType();
        TrackPoint cur = null;
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = p.getName();
                if ("trkpt".equals(tag) || "rtept".equals(tag)) {
                    cur = new TrackPoint();
                    cur.lat = parseDouble(p.getAttributeValue(null, "lat"), Double.NaN);
                    cur.lon = parseDouble(p.getAttributeValue(null, "lon"), Double.NaN);
                } else if (cur != null && "ele".equals(tag)) {
                    String t = p.nextText();
                    double v = parseDouble(t, Double.NaN);
                    if (!Double.isNaN(v)) {
                        cur.ele = v;
                        cur.hasEle = true;
                    }
                } else if (cur != null && "time".equals(tag)) {
                    cur.timeMs = parseTime(p.nextText());
                }
            } else if (ev == XmlPullParser.END_TAG) {
                String tag = p.getName();
                if (("trkpt".equals(tag) || "rtept".equals(tag)) && cur != null) {
                    if (!Double.isNaN(cur.lat) && !Double.isNaN(cur.lon)
                            && Math.abs(cur.lat) <= 90 && Math.abs(cur.lon) <= 180) {
                        out.add(cur);
                    }
                    cur = null;
                }
            }
            ev = p.next();
        }
            return out;
        } finally {
            in.close();
        }
    }

    private static double parseDouble(String s, double def) {
        if (s == null) return def;
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** Parses ISO-8601 timestamps as found in GPX files (UTC "Z" or with offset). */
    public static long parseTime(String s) {
        if (s == null) return 0;
        s = s.trim();
        if (s.isEmpty()) return 0;
        try {
            String base = s;
            if (base.endsWith("Z") || base.endsWith("z")) {
                base = base.substring(0, base.length() - 1);
                int dot = base.indexOf('.');
                if (dot > 0) base = base.substring(0, dot);
                return utcFormat().parse(base).getTime();
            }
            if (base.length() > 19) {
                // has timezone offset such as +08:00
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
                int dot = base.indexOf('.');
                if (dot > 0) base = base.substring(0, dot) + base.substring(base.length() - 6);
                return f.parse(base).getTime();
            }
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(base).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static SimpleDateFormat utcFormat() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f;
    }

    public static String isoTime(long ms) {
        return utcFormat().format(new Date(ms)) + "Z";
    }

    /** Writes the points as a GPX 1.1 track (WGS-84). */
    public static void write(File f, List<TrackPoint> pts, String name) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), "UTF-8"));
        try {
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            w.write("<gpx version=\"1.1\" creator=\"TrailWatch 2.0\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
            w.write("  <metadata><time>" + isoTime(pts.isEmpty() ? System.currentTimeMillis() : pts.get(0).timeMs) + "</time></metadata>\n");
            w.write("  <trk>\n    <name>" + escape(name == null ? "" : name) + "</name>\n    <trkseg>\n");
            for (TrackPoint p : pts) {
                w.write(String.format(Locale.US, "      <trkpt lat=\"%.7f\" lon=\"%.7f\">", p.lat, p.lon));
                if (p.hasEle) w.write(String.format(Locale.US, "<ele>%.1f</ele>", p.ele));
                if (p.timeMs > 0) w.write("<time>" + isoTime(p.timeMs) + "</time>");
                w.write("</trkpt>\n");
            }
            w.write("    </trkseg>\n  </trk>\n</gpx>\n");
        } finally {
            w.close();
        }
    }

    public static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** "mm:ss" or "h:mm:ss". */
    public static String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        long total = ms / 1000;
        long h = total / 3600, m = (total % 3600) / 60, s = total % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public static String formatDistance(double meters) {
        if (meters >= 1000) return String.format(Locale.US, "%.2fkm", meters / 1000.0);
        return String.format(Locale.US, "%.0fm", meters);
    }
}
