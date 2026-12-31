package com.muse.trailwatch;

/** Map tile sources. All base layers are Gaode (GCJ-02). */
public final class TileSource {
    public static final int KIND_GAODE = 0;
    public static final int KIND_CONTOUR = 1;
    public static final int KIND_SAT = 2;
    public static final int KIND_OFFLINE = 3;

    public final String key;
    public final String name;
    public final String shortName;
    public final int kind;
    public final int minZ;
    public final int maxZ;

    private TileSource(String key, String name, String shortName, int kind, int minZ, int maxZ) {
        this.key = key;
        this.name = name;
        this.shortName = shortName;
        this.kind = kind;
        this.minZ = minZ;
        this.maxZ = maxZ;
    }

    public static final TileSource GAODE = new TileSource("gaode", "标准地图", "标准", KIND_GAODE, 3, 18);
    public static final TileSource CONTOUR = new TileSource("contour", "等高线地图", "等高线", KIND_CONTOUR, 3, 18);
    public static final TileSource SAT = new TileSource("sat", "卫星影像", "卫星", KIND_SAT, 3, 18);
    public static final TileSource OFFLINE = new TileSource("offline", "离线地图", "离线", KIND_OFFLINE, 3, 18);

    public static TileSource byKey(String k) {
        if ("contour".equals(k)) return CONTOUR;
        if ("sat".equals(k)) return SAT;
        if ("offline".equals(k)) return OFFLINE;
        return GAODE;
    }

    /** Tile URL for the given attempt (subdomain rotation + fallback style). */
    public String url(int x, int y, int z, int attempt) {
        if (kind == KIND_OFFLINE) return null;
        int s = ((x + y + attempt) & 3) + 1;
        if (kind == KIND_SAT) {
            return "https://webst0" + s + ".is.autonavi.com/appmaptile?style=6&x=" + x + "&y=" + y + "&z=" + z;
        }
        if (attempt >= 4) {
            return "https://wprd0" + s + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scl=1&style=7&x="
                    + x + "&y=" + y + "&z=" + z;
        }
        return "https://webrd0" + s + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x="
                + x + "&y=" + y + "&z=" + z;
    }
}
