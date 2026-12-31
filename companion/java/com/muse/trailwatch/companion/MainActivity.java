package com.muse.trailwatch.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** TrailWatch Companion: browse/crop maps, import GPX, and manage the watch over Wi-Fi. */
public class MainActivity extends Activity {
    private static final int REQ_GPX = 42;

    private TileCache tiles;
    private ContourEngine contours;
    private PhoneMapView map;
    private TextView status;
    private EditText ipEdit;
    private Button btnCrop, btnContour;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private List<TileCache.Layer> layers;
    private TileCache.Layer current;
    private Track gpxTrack;
    private File gpxFile;
    private String gpxName;
    private File lastPackage;
    private String watchIp = "192.168.50.166";
    private JSONObject lastStatus;

    private double cropW, cropE, cropS, cropN;
    private int cropMinZ = 10, cropMaxZ = 14;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("twc", MODE_PRIVATE);
        watchIp = prefs.getString("watch_ip", watchIp);
        String google = prefs.getString("google_tpl", TileCache.GOOGLE_TERRAIN);
        String apiKey = prefs.getString("map_api_key", "");
        tiles = new TileCache(getFilesDir());
        contours = new ContourEngine(getFilesDir());

        layers = new ArrayList<TileCache.Layer>();
        // Reliable contour sources (VPN or free API key)
        layers.add(new TileCache.Layer("opentopo", "OpenTopoMap 等高线（VPN，免 key）", TileCache.OPENTOPOMAP, false, 17, false));
        layers.add(new TileCache.Layer("google_t", "谷歌地形 lyrs=p + 等高线（VPN）", TileCache.GOOGLE_TERRAIN, false, 17, true));
        layers.add(new TileCache.Layer("tf_outdoors", "Thunderforest Outdoors（免费 key）", TileCache.THUNDERFOREST_OUTDOORS, false, 19, false));
        layers.add(new TileCache.Layer("mt_outdoor", "MapTiler Outdoor（免费 key）", TileCache.MAPTILER_OUTDOOR, false, 18, false));
        // Always reachable without VPN: local Terrarium contours over satellite / Gaode
        layers.add(new TileCache.Layer("esri_sat", "Esri 卫星 + 本地等高线（免 VPN）", TileCache.ESRI_SAT, false, 18, true));
        layers.add(new TileCache.Layer("gaode", "高德标准 + 本地等高线（免 VPN）", TileCache.GAODE_STD, true, 16, true));
        layers.add(new TileCache.Layer("gaode_sat", "高德卫星 + 本地等高线（免 VPN）", TileCache.GAODE_SAT, true, 16, true));
        layers.add(new TileCache.Layer("google_s", "谷歌卫星 lyrs=s（VPN）", TileCache.GOOGLE_SAT, false, 19, false));
        layers.add(new TileCache.Layer("google_y", "谷歌混合 lyrs=y（VPN）", TileCache.GOOGLE_HYBRID, false, 19, false));
        layers.add(new TileCache.Layer("google", "自定义谷歌 / 代理地址", google, false, 19, false));
        for (TileCache.Layer l : layers) {
            if (l.urlTemplate.contains("{key}")) l.apiKey = apiKey;
        }
        current = layers.get(4); // Esri satellite + local contours works out of the box

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF2F2F2);
        addTopBar(root);
        map = new PhoneMapView(this, tiles, contours);
        map.setLayer(current);
        map.setCropListener(new PhoneMapView.CropListener() {
            @Override public void onCropChanged(double w, double e, double s, double n) {
                cropW = w; cropE = e; cropS = s; cropN = n;
                setStatus(String.format(java.util.Locale.US,
                        "裁剪范围：%.4f~%.4f°E, %.4f~%.4f°N\n预计瓦片 %d 个（z%d~z%d）",
                        w, e, s, n, PackageBuilder.countTiles(w, e, s, n, cropMinZ, cropMaxZ), cropMinZ, cropMaxZ));
            }
        });
        root.addView(map, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addBottomBar(root);
        setContentView(root);

        double[] b = map.cropBoundsGcj();
        cropW = b[0]; cropE = b[1]; cropS = b[2]; cropN = b[3];
        setStatus("默认图层：" + current.title + "\n点「图层」可切换 OpenTopoMap / 谷歌地形 / Thunderforest / MapTiler（开 VPN 或填免费 key）\n选 GPX 或「裁剪地图」后可打包发送到手表。");
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13f);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        return b;
    }

    private void addTopBar(LinearLayout root) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF202420);
        bar.setPadding(dp(6), dp(4), dp(6), dp(4));
        Button layer = button("图层 ▾");
        layer.setTextColor(0xFFFFFFFF);
        layer.setOnClickListener(v -> showLayerDialog());
        Button minus = button("－");
        minus.setOnClickListener(v -> map.zoomBy(-1));
        Button plus = button("＋");
        plus.setOnClickListener(v -> map.zoomBy(1));
        btnContour = button("等高线 ✓");
        btnContour.setOnClickListener(v -> {
            current.contourOverlay = !current.contourOverlay;
            btnContour.setText(current.contourOverlay ? "等高线 ✓" : "等高线 ✕");
            map.setLayer(current);
            setStatus((current.contourOverlay ? "已开启" : "已关闭") + "本地等高线叠加（Terrarium DEM）");
        });
        bar.addView(layer, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f));
        bar.addView(minus, new LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.addView(plus, new LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.addView(btnContour, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        root.addView(bar);
    }

    private void addBottomBar(LinearLayout root) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFFE8EAE8);
        panel.setPadding(dp(8), dp(6), dp(8), dp(6));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button pick = button("选 GPX");
        pick.setOnClickListener(v -> pickGpx());
        btnCrop = button("裁剪地图");
        btnCrop.setOnClickListener(v -> toggleCrop());
        Button pack = button("下载打包");
        pack.setOnClickListener(v -> showPackageDialog());
        Button sendMap = button("传地图到手表");
        sendMap.setOnClickListener(v -> uploadLastPackage());
        row1.addView(pick, lpRow(1f));
        row1.addView(btnCrop, lpRow(1f));
        row1.addView(pack, lpRow(1f));
        row1.addView(sendMap, lpRow(1.3f));
        panel.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        ipEdit = new EditText(this);
        ipEdit.setHint("手表 IP");
        ipEdit.setText(watchIp);
        ipEdit.setSingleLine(true);
        ipEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ipEdit.setTextSize(13f);
        Button conn = button("连接/管理");
        conn.setOnClickListener(v -> connectWatch());
        Button sendGpx = button("传 GPX 到手表");
        sendGpx.setOnClickListener(v -> uploadGpx());
        row2.addView(ipEdit, lpRow(1.4f));
        row2.addView(conn, lpRow(1f));
        row2.addView(sendGpx, lpRow(1.3f));
        panel.addView(row2);

        status = new TextView(this);
        status.setTextSize(12f);
        status.setTextColor(0xFF222222);
        status.setMinLines(3);
        status.setMaxLines(5);
        ScrollView sv = new ScrollView(this);
        sv.addView(status);
        panel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
        root.addView(panel);
    }

    private LinearLayout.LayoutParams lpRow(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void setStatus(String s) {
        status.setText(s);
    }

    private void setStatusAsync(final String s) {
        ui.post(new Runnable() {
            @Override public void run() { status.setText(s); }
        });
    }

    // ------------------------------------------------------------------ layers

    private void showLayerDialog() {
        String[] names = new String[layers.size()];
        for (int i = 0; i < layers.size(); i++) names[i] = layers.get(i).title;
        new AlertDialog.Builder(this)
                .setTitle("选择等高线 / 地图图层")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        TileCache.Layer l = layers.get(i);
                        if ("google".equals(l.key)) { showGoogleDialog(); return; }
                        if (l.urlTemplate.contains("{key}")) { showApiKeyDialog(l); return; }
                        selectLayer(l);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void selectLayer(TileCache.Layer l) {
        current = l;
        map.setLayer(l);
        btnContour.setText(l.contourOverlay ? "等高线 ✓" : "等高线 ✕");
        String extra = l.contourOverlay ? "（含本地等高线）" : "";
        if (l.urlTemplate.contains("{key}") && (l.apiKey == null || l.apiKey.length() == 0)) {
            extra += "\n请先填入免费 API key";
        }
        setStatus("当前图层：" + l.title + extra);
    }

    /** Free API key for Thunderforest Outdoors / MapTiler Outdoor. */
    private void showApiKeyDialog(final TileCache.Layer target) {
        final EditText ed = new EditText(this);
        ed.setHint("粘贴 32 位 API key");
        ed.setText(prefs.getString("map_api_key", ""));
        ed.setSingleLine(true);
        ed.setTextSize(12f);
        new AlertDialog.Builder(this)
                .setTitle("填写 " + (target.key.equals("tf_outdoors") ? "Thunderforest" : "MapTiler") + " API key")
                .setMessage("免费注册领取：\nThunderforest: thunderforest.com（150,000 瓦片/月）\n"
                        + "MapTiler: maptiler.com（100,000 请求/月）\n"
                        + "key 只保存在本机，不会上传")
                .setView(ed)
                .setPositiveButton("保存并加载", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String k = ed.getText().toString().trim();
                        prefs.edit().putString("map_api_key", k).apply();
                        for (TileCache.Layer l : layers) {
                            if (l.urlTemplate.contains("{key}")) l.apiKey = k;
                        }
                        selectLayer(target);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showGoogleDialog() {
        final EditText ed = new EditText(this);
        ed.setText(prefs.getString("google_tpl", TileCache.GOOGLE_TERRAIN));
        ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ed.setTextSize(12f);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(8), dp(14), dp(4));
        box.addView(ed);
        TextView hint = new TextView(this);
        hint.setTextSize(11f);
        hint.setText("支持 {x} {y} {z} {s}；开 VPN 可直接用谷歌，或前面加代理前缀：\n"
                + "http://127.0.0.1:7890/https://mt1.google.com/vt/lyrs=s&x={x}&y={y}&z={z}");
        box.addView(hint);
        final TileCache.Layer custom = layers.get(layers.size() - 1);
        new AlertDialog.Builder(this)
                .setTitle("自定义谷歌 / 代理瓦片地址")
                .setView(box)
                .setPositiveButton("保存并加载", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String tpl = ed.getText().toString().trim();
                        if (!tpl.contains("{x}") || !tpl.contains("{y}") || !tpl.contains("{z}")) {
                            toast("地址需包含 {x} {y} {z}");
                            return;
                        }
                        prefs.edit().putString("google_tpl", tpl).apply();
                        custom.urlTemplate = tpl;
                        selectLayer(custom);
                    }
                })
                .setNeutralButton("谷歌预设", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final String[] presets = {"谷歌地形 lyrs=p（带阴影）", "谷歌卫星 lyrs=s",
                                "谷歌混合 lyrs=y", "谷歌地图 lyrs=m"};
                        final String[] urls = {TileCache.GOOGLE_TERRAIN, TileCache.GOOGLE_SAT,
                                TileCache.GOOGLE_HYBRID, TileCache.GOOGLE_ROAD};
                        new AlertDialog.Builder(MainActivity.this).setTitle("谷歌瓦片预设")
                                .setItems(presets, new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface dd, int ii) {
                                        prefs.edit().putString("google_tpl", urls[ii]).apply();
                                        custom.urlTemplate = urls[ii];
                                        selectLayer(custom);
                                    }
                                }).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ------------------------------------------------------------------ GPX

    private void pickGpx() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, REQ_GPX);
        } catch (Exception e) {
            toast("无法打开文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_GPX || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    byte[] raw = TileCache.readAll(in);
                    String name = uri.getLastPathSegment();
                    if (name == null || !name.toLowerCase().endsWith(".gpx")) name = "track.gpx";
                    File dir = new File(getExternalFilesDir(null), "gpx");
                    dir.mkdirs();
                    gpxFile = new File(dir, name);
                    FileOutputStream fo = new FileOutputStream(gpxFile);
                    fo.write(raw);
                    fo.close();
                    List<TrackPoint> pts = GpxUtils.parse(new java.io.ByteArrayInputStream(raw));
                    Track t = new Track();
                    t.points = pts;
                    t.computeStats();
                    t.project();
                    gpxTrack = t;
                    gpxName = name;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            map.setTrack(gpxTrack);
                            map.fitTrack(gpxTrack);
                            setStatus("已加载 GPX：" + gpxName + "\n"
                                    + GpxUtils.formatDistance(gpxTrack.distanceM) + " · "
                                    + GpxUtils.formatDuration(gpxTrack.durationMs)
                                    + " · " + gpxTrack.points.size() + " 点\n点「传 GPX 到手表」即可导入");
                        }
                    });
                } catch (Exception e) {
                    setStatusAsync("GPX 读取失败：" + e.getMessage());
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------ crop & package

    private void toggleCrop() {
        boolean on = !map.isCropMode();
        map.setCropMode(on);
        btnCrop.setText(on ? "完成裁剪" : "裁剪地图");
        if (on) {
            double[] b = map.cropBoundsGcj();
            cropW = b[0]; cropE = b[1]; cropS = b[2]; cropN = b[3];
            setStatus("裁剪模式：拖动地图、点「＋/－」调整，在地图上点两角设定范围\n"
                    + "然后点「下载打包」选择缩放级别并生成离线地图包");
        }
    }

    private void showPackageDialog() {
        double[] b = map.cropBoundsGcj();
        cropW = b[0]; cropE = b[1]; cropS = b[2]; cropN = b[3];
        final EditText nameEd = new EditText(this);
        nameEd.setText("map_" + new java.text.SimpleDateFormat("MMdd_HHmm", java.util.Locale.US).format(new java.util.Date()));
        final EditText minEd = new EditText(this);
        minEd.setInputType(InputType.TYPE_CLASS_NUMBER);
        minEd.setText(String.valueOf(cropMinZ));
        final EditText maxEd = new EditText(this);
        maxEd.setInputType(InputType.TYPE_CLASS_NUMBER);
        maxEd.setText(String.valueOf(cropMaxZ));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(8), dp(14), dp(4));
        box.addView(nameEd);
        LinearLayout zr = new LinearLayout(this);
        zr.addView(minEd, lpRow(1f));
        zr.addView(maxEd, lpRow(1f));
        box.addView(zr);
        TextView hint = new TextView(this);
        hint.setTextSize(11f);
        hint.setText("名称 / 最小缩放 / 最大缩放（3~17，建议 10~15）\n"
                + "图层：" + current.title + (current.contourOverlay ? "（含等高线）" : "")
                + "\n当前范围预计 " + PackageBuilder.countTiles(cropW, cropE, cropS, cropN, cropMinZ, cropMaxZ) + " 张瓦片（上限 900）");
        box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle("裁剪并打包离线地图")
                .setView(box)
                .setPositiveButton("开始下载打包", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            cropMinZ = Integer.parseInt(minEd.getText().toString().trim());
                            cropMaxZ = Integer.parseInt(maxEd.getText().toString().trim());
                        } catch (Exception e) {
                            toast("缩放级别填数字");
                            return;
                        }
                        if (cropMinZ < 3 || cropMaxZ > 17 || cropMinZ > cropMaxZ) {
                            toast("缩放范围无效");
                            return;
                        }
                        runPackage(nameEd.getText().toString().trim());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void runPackage(final String name) {
        final String pkgName = name.length() == 0 ? "my_map" : name.replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]", "_");
        final File out = new File(new File(getExternalFilesDir(null), "packages"), pkgName + ".twmap");
        PackageBuilder.Job job = new PackageBuilder.Job();
        job.name = pkgName;
        job.layer = current;
        job.contours = contours;
        job.west = cropW; job.east = cropE; job.south = cropS; job.north = cropN;
        job.minZ = cropMinZ; job.maxZ = cropMaxZ;
        job.out = out;
        job.callback = new PackageBuilder.Progress() {
            @Override public void onProgress(final int done, final int total, final int failed) {
                setStatusAsync("正在下载打包 " + pkgName + "：\n" + done + " / " + total
                        + " 张（失败 " + failed + "）");
            }
            @Override public void onDone(final File file, final int tilesOk, final int failed) {
                lastPackage = file;
                setStatusAsync("地图包完成：" + file.getName() + "\n"
                        + tilesOk + " 张瓦片，失败 " + failed + "，大小 "
                        + (file.length() / 1024) + " KB\n点「传地图到手表」发送，或到菜单里切换为离线地图");
                toast("地图包已生成");
            }
            @Override public void onError(final String msg) {
                setStatusAsync(msg);
            }
        };
        setStatus("开始打包 " + pkgName + "，请稍候…");
        new Thread(new Runnable() {
            @Override public void run() { PackageBuilder.build(job); }
        }).start();
    }

    // ------------------------------------------------------------------ watch

    private String getIp() {
        String s = ipEdit.getText().toString().trim();
        if (s.length() == 0) s = watchIp;
        watchIp = s;
        prefs.edit().putString("watch_ip", s).apply();
        return s;
    }

    private void connectWatch() {
        final String ip = getIp();
        setStatus("正在连接手表 " + ip + ":" + WatchClient.PORT + " …");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    lastStatus = WatchClient.status(ip);
                    ui.post(new Runnable() {
                        @Override public void run() { showWatchDialog(ip, lastStatus); }
                    });
                } catch (Exception e) {
                    setStatusAsync("连接手表失败：" + e.getMessage()
                            + "\n确认手表已打开 TrailWatch 且手机与手表在同一 Wi-Fi");
                }
            }
        }).start();
    }

    private void showWatchDialog(final String ip, JSONObject st) {
        final List<String> actions = new ArrayList<String>();
        final List<String[]> targets = new ArrayList<String[]>();
        actions.add("上传当前 GPX 到手表");
        targets.add(new String[]{"up_gpx", ""});
        if (lastPackage != null) {
            actions.add("上传地图包 " + lastPackage.getName());
            targets.add(new String[]{"up_map", lastPackage.getName()});
        }
        JSONArray maps = st.optJSONArray("maps");
        if (maps != null) {
            for (int i = 0; i < maps.length(); i++) {
                JSONObject o = maps.optJSONObject(i);
                actions.add("删除手表地图：" + o.optString("title", o.optString("name")));
                targets.add(new String[]{"del_map", o.optString("name")});
            }
        }
        JSONArray gpx = st.optJSONArray("gpx");
        if (gpx != null) {
            for (int i = 0; i < gpx.length(); i++) {
                JSONObject o = gpx.optJSONObject(i);
                actions.add("删除手表 GPX：" + o.optString("name"));
                targets.add(new String[]{"del_gpx", o.optString("name")});
            }
        }
        String info = "手表 " + ip + " 已连接\n地图包 " + (maps == null ? 0 : maps.length())
                + " 个 · GPX " + (gpx == null ? 0 : gpx.length()) + " 个";
        setStatus(info);
        new AlertDialog.Builder(this)
                .setTitle("管理手表地图与轨迹")
                .setMessage(info)
                .setItems(actions.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        final String[] t = targets.get(i);
                        if ("up_gpx".equals(t[0])) { uploadGpx(); return; }
                        if ("up_map".equals(t[0])) { uploadLastPackage(); return; }
                        final String type = t[0].equals("del_map") ? "map" : "gpx";
                        final String name = t[1];
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    WatchClient.delete(ip, type, name);
                                    setStatusAsync("已从手表删除 " + name);
                                    connectWatch();
                                } catch (Exception e) {
                                    setStatusAsync("删除失败：" + e.getMessage());
                                }
                            }
                        }).start();
                    }
                })
                .setPositiveButton("关闭", null)
                .show();
    }

    private void uploadGpx() {
        final String ip = getIp();
        if (gpxFile == null || !gpxFile.exists()) {
            toast("请先「选 GPX」");
            return;
        }
        final File f = gpxFile;
        final String name = gpxName;
        setStatus("正在发送 " + name + " 到手表 " + ip + " …");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] data = new byte[(int) f.length()];
                    java.io.FileInputStream fi = new java.io.FileInputStream(f);
                    int off = 0;
                    while (off < data.length) {
                        int n = fi.read(data, off, data.length - off);
                        if (n < 0) break;
                        off += n;
                    }
                    fi.close();
                    WatchClient.upload(ip, "gpx", name, data);
                    setStatusAsync("GPX 已导入手表：" + name + "\n手表「菜单 → 轨迹列表」即可加载");
                    toast("已发送到手表");
                } catch (Exception e) {
                    setStatusAsync("发送失败：" + e.getMessage()
                            + "\n确认手表已打开 TrailWatch 且在同一 Wi-Fi");
                }
            }
        }).start();
    }

    private void uploadLastPackage() {
        final String ip = getIp();
        if (lastPackage == null || !lastPackage.exists()) {
            toast("请先「下载打包」生成地图");
            return;
        }
        final File f = lastPackage;
        setStatus("正在发送地图包 " + f.getName() + " 到手表 " + ip + " …");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] data = new byte[(int) f.length()];
                    java.io.FileInputStream fi = new java.io.FileInputStream(f);
                    int off = 0;
                    while (off < data.length) {
                        int n = fi.read(data, off, data.length - off);
                        if (n < 0) break;
                        off += n;
                    }
                    fi.close();
                    JSONObject r = WatchClient.upload(ip, "map", f.getName(), data);
                    setStatusAsync("离线地图已导入手表：" + r.optString("title", f.getName())
                            + "\n共 " + r.optInt("tiles") + " 张瓦片\n手表「菜单 → 切换地图 → 离线地图」即可使用");
                    toast("地图已发送到手表");
                } catch (Exception e) {
                    setStatusAsync("发送失败：" + e.getMessage());
                }
            }
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
