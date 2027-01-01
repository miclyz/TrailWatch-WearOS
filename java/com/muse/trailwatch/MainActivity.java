package com.muse.trailwatch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** TrailWatch 2.0 main screen: full-screen map with three small floating buttons. */
public class MainActivity extends Activity implements AppState.Listener, MapView.Listener {
    private static final int REQ_PERMS = 7;

    private MapView map;
    private MenuOverlay menu;
    private HelpOverlay help;
    private SummaryOverlay summary;
    private TextView stats;
    private CircleButton btnLocate, btnRecord, btnMenu;
    private TileCache tiles;
    private ContourEngine contours;
    private OfflineMap offline;
    private SharedPreferences prefs;

    private boolean follow = true;
    private boolean resumed = false;
    private Track displayedTrack;
    private Track liveTrack;
    private int liveCount = -1;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updateStats();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        prefs = getSharedPreferences("tw", MODE_PRIVATE);

        tiles = new TileCache(getFilesDir());
        contours = new ContourEngine(getFilesDir());
        offline = OfflineMap.get();
        tiles.setOffline(offline);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        map = new MapView(this, tiles, contours);
        map.setListener(this);
        root.addView(map, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        stats = new TextView(this);
        stats.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        stats.setTextColor(Color.WHITE);
        stats.setGravity(Gravity.CENTER);
        stats.setSingleLine(true);
        stats.setMaxLines(1);
        stats.setPadding(dp(10), dp(3), dp(10), dp(3));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xB3000000);
        pill.setCornerRadius(dp(13));
        stats.setBackground(pill);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        sp.topMargin = dp(15);
        root.addView(stats, sp);

        btnLocate = new CircleButton(this);
        btnLocate.setIcon(CircleButton.ICON_LOCATE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(38), dp(38));
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.leftMargin = dp(25);
        lp.bottomMargin = dp(14);
        root.addView(btnLocate, lp);
        btnLocate.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onLocateClick(); }
        });

        btnRecord = new CircleButton(this);
        btnRecord.setIcon(CircleButton.ICON_RECORD);
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(44), dp(44));
        rp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        rp.bottomMargin = dp(11);
        root.addView(btnRecord, rp);
        btnRecord.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onRecordClick(); }
        });

        btnMenu = new CircleButton(this);
        btnMenu.setIcon(CircleButton.ICON_MENU);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(dp(38), dp(38));
        mp.gravity = Gravity.BOTTOM | Gravity.END;
        mp.rightMargin = dp(25);
        mp.bottomMargin = dp(14);
        root.addView(btnMenu, mp);
        btnMenu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });

        menu = new MenuOverlay(this);
        root.addView(menu, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        help = new HelpOverlay(this);
        root.addView(help, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        summary = new SummaryOverlay(this);
        root.addView(summary, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        // restore map state
        TileSource src = TileSource.byKey(prefs.getString("map_src", "gaode"));
        map.setSource(src);
        if (prefs.contains("center_x")) {
            map.setView(prefs.getFloat("center_x", 0f), prefs.getFloat("center_y", 0f), prefs.getFloat("zoom", 15f));
        }

        requestPermissionsIfNeeded();
        updateButtons();
        updateStats();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        AppState.setListener(this);
        Intent si = new Intent(this, TrackService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(si); else startService(si);
        if (TrackService.instance != null) TrackService.instance.setUiVisible(true);
        displayedTrack = null;
        liveCount = -1;
        if (AppState.shownTrack != null && !AppState.recording) {
            map.setTrack(AppState.shownTrack);
            displayedTrack = AppState.shownTrack;
        } else if (!AppState.recording && prefs != null) {
            String last = prefs.getString("shown_track", null);
            if (last != null) {
                File f = new File(last);
                if (f.exists()) {
                    try {
                        Track t = Repo.load(f);
                        if (t.points.size() > 1) {
                            AppState.shownTrack = t;
                            map.setTrack(t);
                            displayedTrack = t;
                            map.fitTrack(t, dp(34), dp(58), dp(12));
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        updateButtons();
        updateStats();
        updateMapFromState();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        AppState.setListener(null);
        ui.removeCallbacks(ticker);
        if (menu != null) menu.hide();
        if (help != null) help.hide();
        if (TrackService.instance != null) TrackService.instance.setUiVisible(false);
        saveMapState();
    }

    @Override
    protected void onDestroy() {
        if (!AppState.recording) {
            stopService(new Intent(this, TrackService.class));
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (summary != null && summary.isOpen()) {
            summary.hide();
            return;
        }
        if (help != null && help.isOpen()) {
            help.hide();
            return;
        }
        if (menu != null && menu.isOpen()) {
            menu.hide();
            return;
        }
        super.onBackPressed();
    }

    private void saveMapState() {
        if (map == null || prefs == null) return;
        double[] c = map.getCenterWorld();
        prefs.edit()
                .putString("map_src", map.getSource().key)
                .putFloat("center_x", (float) c[0])
                .putFloat("center_y", (float) c[1])
                .putFloat("zoom", (float) map.getZoom())
                .apply();
        if (AppState.shownTrack != null && AppState.shownTrack.file != null) {
            prefs.edit().putString("shown_track", AppState.shownTrack.file.getAbsolutePath()).apply();
        } else {
            prefs.edit().remove("shown_track").apply();
        }
    }

    // ------------------------------------------------------------------ state -> UI

    @Override
    public void onState() {
        if (!resumed) return;
        updateMapFromState();
        updateButtons();
        updateStats();
    }

    @Override
    public void onMessage(String msg) {
        if (!resumed || msg == null) return;
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private void updateMapFromState() {
        if (AppState.hasFix && AppState.lastFix != null) {
            double[] w = Geo.wgsToGcjWorld(AppState.lastFix.getLatitude(), AppState.lastFix.getLongitude());
            boolean hasB = AppState.lastFix.hasBearing();
            map.setLocation(w[0], w[1], AppState.accuracy, hasB ? AppState.lastFix.getBearing() : 0f, hasB);
            if (follow) map.setCenterWorld(w[0], w[1]);
        }
        Track want;
        if (AppState.recording) {
            int n = AppState.currentTrack.size();
            if (n != liveCount) {
                liveCount = n;
                liveTrack = buildTrack(AppState.currentTrack);
            }
            want = liveTrack;
        } else {
            want = AppState.shownTrack;
        }
        if (want != displayedTrack) {
            displayedTrack = want;
            map.setTrack(want);
        }
    }

    private static Track buildTrack(List<TrackPoint> src) {
        Track t = new Track();
        t.points = new ArrayList<TrackPoint>(src);
        t.computeStats();
        t.project();
        return t;
    }

    private void updateButtons() {
        btnRecord.setIcon(AppState.recording ? CircleButton.ICON_STOP : CircleButton.ICON_RECORD);
        btnRecord.setBgColor(AppState.recording ? 0xE6C62828 : 0xCC1B1B1B);
        btnLocate.setBgColor(follow ? 0xE6196FD2 : 0xCC1B1B1B);
        if (map != null) map.setFollowMode(follow);
    }

    private void updateStats() {
        StringBuilder sb = new StringBuilder();
        boolean fix = AppState.hasFix && AppState.lastFix != null;
        if (AppState.recording) {
            if (fix) sb.append("海拔 ").append(fmtAlt()).append(" · ");
            else sb.append("定位中… · ");
            sb.append(GpxUtils.formatDistance(AppState.totalDist)).append(" · ")
                    .append(GpxUtils.formatDuration(System.currentTimeMillis() - AppState.recordStartMs));
        } else {
            if (fix) sb.append("海拔 ").append(fmtAlt());
            else sb.append("定位中…");
            Track t = AppState.shownTrack;
            if (t != null && t.points.size() > 1) {
                sb.append(" · 轨迹 ").append(GpxUtils.formatDistance(t.distanceM));
            } else if (fix && AppState.accuracy > 0) {
                sb.append(" · ±").append(Math.round(AppState.accuracy)).append("m");
            }
        }
        stats.setText(sb.toString());
    }

    private String fmtAlt() {
        double a = AppState.altitudeM;
        if (Double.isNaN(a)) return "--";
        return Math.round(a) + "m";
    }

    // ------------------------------------------------------------------ map callbacks

    @Override
    public void onUserPan() {
        if (follow) {
            follow = false;
            updateButtons();
        }
    }

    // ------------------------------------------------------------------ buttons

    private void onLocateClick() {
        follow = true;
        updateButtons();
        if (AppState.hasFix && AppState.lastFix != null) {
            double[] w = Geo.wgsToGcjWorld(AppState.lastFix.getLatitude(), AppState.lastFix.getLongitude());
            double z = map.getZoom();
            if (z < 16.0) z = 16.0;
            map.setView(w[0], w[1], z);
        } else {
            toast("正在定位…请到户外开阔处等待 GPS");
            if (TrackService.instance != null) TrackService.instance.ensureListening();
        }
    }

    private void onRecordClick() {
        if (!hasLocationPermission()) {
            requestPermissionsIfNeeded();
            toast("需要定位权限才能记录");
            return;
        }
        if (TrackService.instance == null) {
            toast("定位服务未启动");
            return;
        }
        if (!AppState.recording) {
            follow = true;
            TrackService.instance.startRecording();
            updateButtons();
            updateStats();
            updateMapFromState();
        } else {
            TrackService.instance.stopRecording();
            updateButtons();
            updateStats();
            updateMapFromState();
            showSummary();
        }
    }

    /** Show the Garmin-style workout summary after stopping a recording. */
    private void showSummary() {
        Track t = AppState.shownTrack;
        if (t == null || t.points.size() < 2 || summary == null) return;
        menu.hide();
        follow = false;
        map.fitTrack(t, dp(34), dp(58), dp(12));
        updateButtons();
        summary.show(t, null);
    }

    // ------------------------------------------------------------------ menu

    private void showMenu() {
        final String[] items = {"切换地图", "轨迹全貌", "轨迹列表", "导出轨迹", "清除轨迹", "操作说明", "手机管理", "退出"};
        menu.show(items, -1, new MenuOverlay.OnPick() {
            @Override public void onPick(int index) {
                switch (index) {
                    case 0: menu.hide(); showMapChooser(); break;
                    case 1: menu.hide(); showTrackOverview(); break;
                    case 2: menu.hide(); showTrackList(); break;
                    case 3: menu.hide(); exportTrack(); break;
                    case 4: menu.hide(); clearTrack(); break;
                    case 5: menu.hide(); showHelp(); break;
                    case 6: menu.hide(); showPhoneLink(); break;
                    case 7: menu.hide(); exitApp(); break;
                    default: menu.hide(); break;
                }
            }
        }, new MenuOverlay.OnClose() {
            @Override public void onClose() { menu.hide(); }
        });
    }

    /** Explicit exit: stop recording (saving it) and close the app + service. */
    private void exitApp() {
        if (AppState.recording && TrackService.instance != null) {
            TrackService.instance.stopRecording();
        }
        if (TrackService.instance != null) TrackService.instance.setUiVisible(false);
        if (!AppState.recording) stopService(new Intent(this, TrackService.class));
        finish();
    }

    private void showMapChooser() {
        offline.reload();
        tiles.setOffline(offline);
        boolean hasOffline = offline.hasPackages();
        final TileSource[] srcs = hasOffline
                ? new TileSource[]{TileSource.GAODE, TileSource.CONTOUR, TileSource.SAT, TileSource.OFFLINE}
                : new TileSource[]{TileSource.GAODE, TileSource.CONTOUR, TileSource.SAT};
        String offLabel = "离线地图";
        if (hasOffline) {
            List<OfflineMap.Info> infs = offline.list();
            if (!infs.isEmpty()) offLabel = "离线 · " + infs.get(0).title;
        }
        final String[] labels = hasOffline
                ? new String[]{"标准地图（高德）", "等高线地图", "卫星影像", offLabel}
                : new String[]{"标准地图（高德）", "等高线地图", "卫星影像"};
        int checked = 0;
        for (int i = 0; i < srcs.length; i++) if (srcs[i] == map.getSource()) checked = i;
        menu.show(labels, checked, new MenuOverlay.OnPick() {
            @Override public void onPick(int index) {
                menu.hide();
                TileSource s = srcs[index];
                map.setSource(s);
                if (s == TileSource.OFFLINE) {
                    map.setZoom(offline.bestZoom(map.getZoom()));
                    double[] c = offline.centerWorld();
                    if (c != null) map.setCenterWorld(c[0], c[1]);
                    follow = false;
                    updateButtons();
                }
                prefs.edit().putString("map_src", s.key).apply();
                toast("已切换到" + s.name);
            }
        }, new MenuOverlay.OnClose() {
            @Override public void onClose() { menu.hide(); }
        });
    }

    private void showTrackOverview() {
        Track t = displayedTrack != null ? displayedTrack : AppState.shownTrack;
        if (t == null || t.points.size() < 2) {
            toast("当前没有轨迹");
            return;
        }
        follow = false;
        updateButtons();
        map.fitTrack(t, dp(34), dp(58), dp(12));
    }

    private void showTrackList() {
        final List<File> files = new ArrayList<File>();
        List<File> exp = Repo.listGpx(Repo.exportDir(this));
        List<File> imp = Repo.listGpx(Repo.importDir());
        files.addAll(exp);
        files.addAll(imp);
        if (files.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("轨迹列表")
                    .setMessage("还没有轨迹。\n记录一条，或把 .gpx 放到\n/sdcard/TrailWatch/import/")
                    .setPositiveButton("知道了", null).show();
            return;
        }
        String[] names = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            String n = files.get(i).getName();
            if (n.toLowerCase(Locale.US).endsWith(".gpx")) n = n.substring(0, n.length() - 4);
            if (i >= exp.size()) n = "导入 · " + n;
            names[i] = n;
        }
        menu.show(names, -1, new MenuOverlay.OnPick() {
            @Override public void onPick(int index) {
                menu.hide();
                loadTrackFile(files.get(index), true);
            }
        }, new MenuOverlay.OnClose() {
            @Override public void onClose() { menu.hide(); }
        });
    }

    private void loadTrackFile(File f, boolean fit) {
        Track t;
        try {
            t = Repo.load(f);
        } catch (Exception e) {
            toast("读取失败: " + e.getMessage());
            return;
        }
        if (t.points.size() < 2) {
            toast("轨迹为空或格式不支持");
            return;
        }
        AppState.shownTrack = t;
        prefs.edit().putString("shown_track", f.getAbsolutePath()).apply();
        displayedTrack = null;
        follow = false;
        if (fit) map.fitTrack(t, dp(34), dp(58), dp(12));
        updateMapFromState();
        updateButtons();
        updateStats();
        toast("已加载 " + t.name + " · " + GpxUtils.formatDistance(t.distanceM));
    }

    private void exportTrack() {
        final Track t;
        if (AppState.recording) {
            t = buildTrack(AppState.currentTrack);
        } else {
            t = AppState.shownTrack;
        }
        if (t == null || t.points.size() < 2) {
            toast("没有可导出的轨迹");
            return;
        }
        final List<TrackPoint> pts = new ArrayList<TrackPoint>(t.points);
        final String name = "TrailWatch " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date());
        try {
            File f = Repo.save(this, pts, name);
            toast("已导出：" + f.getName());
        } catch (Exception e) {
            toast("导出失败: " + e.getMessage());
        }
    }

    private void clearTrack() {
        if (AppState.recording) {
            toast("正在记录，请先停止");
            return;
        }
        AppState.shownTrack = null;
        displayedTrack = null;
        map.setTrack(null);
        prefs.edit().remove("shown_track").apply();
        updateStats();
        toast("已清除轨迹");
    }

    private void showHelp() {
        help.resetContent();
        help.show();
    }

    /** Shows the Wi-Fi address for the phone companion app. */
    private void showPhoneLink() {
        offline.reload();
        int n = offline.list().size();
        String[] lines = {
                "手机伴侣连接地址：",
                WatchHttpServer.localIp() + ":" + WatchHttpServer.PORT,
                "同 Wi-Fi 下打开手机端",
                "输入上方地址即可连接",
                "可上传 GPX 与裁剪地图",
                "已导入离线地图 " + n + " 个"
        };
        help.setContent("手机管理", lines, "点按任意处关闭");
        help.show();
    }

    // ------------------------------------------------------------------ permissions

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermissionsIfNeeded() {
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT <= 28) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[need.size()]), REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            if (TrackService.instance != null) TrackService.instance.ensureListening();
            updateStats();
        }
    }

    // ------------------------------------------------------------------ misc

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
