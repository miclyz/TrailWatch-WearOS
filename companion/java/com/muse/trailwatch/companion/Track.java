package com.muse.trailwatch.companion;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** A track with pre-projected GCJ-02 world-pixel coordinates for fast drawing. */
public class Track {
    public String name = "";
    public File file;
    public List<TrackPoint> points = new ArrayList<TrackPoint>();
    /** GCJ-02 world pixels (reference zoom 15) for each point. */
    public double[] wx;
    public double[] wy;
    public double minX, maxX, minY, maxY;
    public double distanceM;
    public double ascentM;
    public long durationMs;

    public void project() {
        int n = points.size();
        wx = new double[n];
        wy = new double[n];
        minX = minY = Double.MAX_VALUE;
        maxX = maxY = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            TrackPoint p = points.get(i);
            double[] w = Geo.wgsToGcjWorld(p.lat, p.lon);
            wx[i] = w[0];
            wy[i] = w[1];
            if (w[0] < minX) minX = w[0];
            if (w[0] > maxX) maxX = w[0];
            if (w[1] < minY) minY = w[1];
            if (w[1] > maxY) maxY = w[1];
        }
    }

    /** Computes distance, denoised ascent and duration from the point list. */
    public void computeStats() {
        distanceM = 0;
        ascentM = 0;
        durationMs = 0;
        if (points.isEmpty()) return;
        TrackPoint first = points.get(0);
        double baseEle = first.hasEle ? first.ele : Double.NaN;
        boolean hasEle = first.hasEle;
        for (int i = 1; i < points.size(); i++) {
            TrackPoint a = points.get(i - 1), b = points.get(i);
            distanceM += Geo.distanceM(a.lat, a.lon, b.lat, b.lon);
            if (a.hasEle && b.hasEle) {
                hasEle = true;
                if (Double.isNaN(baseEle)) baseEle = a.ele;
                double delta = b.ele - baseEle;
                // GPS altitude jitters by several metres; only count sustained climbs.
                if (delta >= 2.0) {
                    ascentM += delta;
                    baseEle = b.ele;
                } else if (delta <= -2.0) {
                    baseEle = b.ele;
                } else {
                    baseEle += 0.15 * (b.ele - baseEle);
                }
            }
        }
        if (!hasEle) ascentM = Double.NaN;
        long t0 = first.timeMs, t1 = points.get(points.size() - 1).timeMs;
        if (t0 > 0 && t1 > t0) durationMs = t1 - t0;
    }
}
