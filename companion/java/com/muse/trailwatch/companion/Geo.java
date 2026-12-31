package com.muse.trailwatch.companion;

/**
 * Coordinate helpers: Web Mercator projection on a fixed reference zoom (15) so that all
 * geometry can be cached once and drawn at any zoom with a simple affine transform,
 * plus the WGS-84 <-> GCJ-02 (Mars) conversion needed to put GPS positions on Gaode tiles.
 */
public final class Geo {
    /** Reference zoom for "world pixels". */
    public static final int WZ = 15;
    /** World size in pixels at reference zoom. */
    public static final double WORLD = 256.0 * (1 << WZ);
    private static final double EARTH_CIRCUMFERENCE = 40075016.686;

    private Geo() {}

    public static double worldX(double lon) {
        return (lon + 180.0) / 360.0 * WORLD;
    }

    public static double worldY(double lat) {
        double r = Math.toRadians(lat);
        return (1.0 - Math.log(Math.tan(r) + 1.0 / Math.cos(r)) / Math.PI) / 2.0 * WORLD;
    }

    public static double lonOf(double worldX) {
        return worldX / WORLD * 360.0 - 180.0;
    }

    public static double latOf(double worldY) {
        double n = Math.PI - 2.0 * Math.PI * worldY / WORLD;
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    /** Meters per world pixel (at reference zoom) at the given latitude. */
    public static double metersPerWorldPx(double lat) {
        return EARTH_CIRCUMFERENCE * Math.cos(Math.toRadians(lat)) / WORLD;
    }

    /** Haversine distance in meters. */
    public static double distanceM(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1), dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    public static boolean outOfChina(double lat, double lon) {
        return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLon(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    /** WGS-84 -> GCJ-02. Returns {lat, lon}. */
    public static double[] wgs2gcj(double lat, double lon) {
        if (outOfChina(lat, lon)) return new double[]{lat, lon};
        double a = 6378245.0;
        double ee = 0.00669342162296594323;
        double dLat = transformLat(lon - 105.0, lat - 35.0);
        double dLon = transformLon(lon - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - ee * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * Math.PI);
        dLon = (dLon * 180.0) / (a / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lon + dLon};
    }

    /** GCJ-02 -> WGS-84 (approximate, sub-meter accuracy in most of China). */
    public static double[] gcj2wgs(double lat, double lon) {
        double[] g = wgs2gcj(lat, lon);
        return new double[]{lat * 2 - g[0], lon * 2 - g[1]};
    }

    /** WGS-84 lat/lon -> world pixels (GCJ-02 space, as used by Gaode tiles). */
    public static double[] wgsToGcjWorld(double lat, double lon) {
        double[] g = wgs2gcj(lat, lon);
        return new double[]{worldX(g[1]), worldY(g[0])};
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
