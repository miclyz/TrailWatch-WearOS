package com.muse.trailwatch.companion;

/** A single recorded / imported point (always WGS-84). */
public class TrackPoint {
    public double lat;
    public double lon;
    public double ele;
    public boolean hasEle;
    public long timeMs;

    public TrackPoint() {}

    public TrackPoint(double lat, double lon, double ele, boolean hasEle, long timeMs) {
        this.lat = lat;
        this.lon = lon;
        this.ele = ele;
        this.hasEle = hasEle;
        this.timeMs = timeMs;
    }
}
