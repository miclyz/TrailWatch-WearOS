package com.muse.trailwatch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Foreground service that keeps GPS alive while the app is open / recording, so the map
 * stays live even after the watch screen turns off, and records tracks in the background.
 */
public class TrackService extends Service implements LocationListener {
    private static final String CHANNEL = "tw_location";
    private static final int NOTIF_ID = 42;

    public static volatile TrackService instance;

    private LocationManager lm;
    private PowerManager.WakeLock wakeLock;
    private WatchHttpServer httpServer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean uiVisible = true;
    private boolean listening = false;
    private long lastNotifUpdate = 0;

    private final Runnable stopWhenHidden = new Runnable() {
        @Override public void run() {
            if (!uiVisible && !AppState.recording) stopListening();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TrailWatch:gps");
        wakeLock.setReferenceCounted(false);
        createChannel();
        httpServer = new WatchHttpServer(OfflineMap.get());
        httpServer.setListener(new WatchHttpServer.OnChangeListener() {
            @Override public void onMapChanged() {
                AppState.postMessage("离线地图已更新");
            }
        });
        httpServer.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotification());
        uiVisible = true;
        handler.removeCallbacks(stopWhenHidden);
        ensureListening();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopListening();
        if (httpServer != null) httpServer.stop();
        releaseWake();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean hasPermission() {
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------------ visibility / listening

    public void setUiVisible(boolean v) {
        uiVisible = v;
        handler.removeCallbacks(stopWhenHidden);
        if (v) {
            ensureListening();
        } else if (!AppState.recording) {
            handler.postDelayed(stopWhenHidden, 20000);
        }
    }

    public void ensureListening() {
        if (listening) return;
        if (!hasPermission()) {
            AppState.postMessage("未授予定位权限");
            return;
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper());
            listening = true;
            try {
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, this, Looper.getMainLooper());
                }
            } catch (Exception ignored) {
            }
            seedLastKnown();
        } catch (Exception e) {
            AppState.postMessage("定位启动失败: " + e.getMessage());
        }
    }

    private void stopListening() {
        if (!listening) return;
        try {
            lm.removeUpdates(this);
        } catch (Exception ignored) {
        }
        listening = false;
    }

    private void seedLastKnown() {
        if (AppState.hasFix) return;
        try {
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (l != null && !l.isFromMockProvider() && System.currentTimeMillis() - l.getTime() < 10 * 60 * 1000L) {
                AppState.lastFix = l;
                AppState.hasFix = true;
                AppState.lastFixTime = System.currentTimeMillis();
                AppState.accuracy = l.hasAccuracy() ? l.getAccuracy() : 0f;
                AppState.provider = l.getProvider();
                if (l.hasAltitude()) AppState.altitudeM = l.getAltitude();
                if (LocationManager.GPS_PROVIDER.equals(l.getProvider())) AppState.gpsActive = true;
                AppState.notifyState();
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ location callbacks

    @Override
    public void onLocationChanged(Location loc) {
        if (loc == null) return;
        boolean isGps = LocationManager.GPS_PROVIDER.equals(loc.getProvider());
        long now = System.currentTimeMillis();
        // Prefer GPS: when we have a fresh GPS fix, ignore coarse network fixes.
        if (!isGps && AppState.gpsActive && now - AppState.lastFixTime < 15000L) return;
        AppState.lastFix = loc;
        AppState.hasFix = true;
        AppState.lastFixTime = now;
        AppState.accuracy = loc.hasAccuracy() ? loc.getAccuracy() : 0f;
        AppState.provider = loc.getProvider();
        if (isGps) AppState.gpsActive = true;
        if (loc.hasAltitude()) {
            double a = loc.getAltitude();
            double cur = AppState.altitudeM;
            AppState.altitudeM = Double.isNaN(cur) ? a : cur + 0.25 * (a - cur);
        }
        if (AppState.recording) addRecordPoint(loc);
        AppState.notifyState();
        maybeUpdateNotification();
    }

    private void addRecordPoint(Location loc) {
        float acc = loc.hasAccuracy() ? loc.getAccuracy() : 999f;
        if (acc > 80f) return;
        double lat = loc.getLatitude(), lon = loc.getLongitude();
        long t = loc.getTime() > 0 ? loc.getTime() : System.currentTimeMillis();
        boolean hasEle = loc.hasAltitude();
        double ele = hasEle ? loc.getAltitude() : 0;
        List<TrackPoint> tr = AppState.currentTrack;
        if (tr.isEmpty()) {
            tr.add(new TrackPoint(lat, lon, ele, hasEle, t));
            AppState.recordStartMs = t;
            return;
        }
        TrackPoint prev = tr.get(tr.size() - 1);
        double d = Geo.distanceM(prev.lat, prev.lon, lat, lon);
        if (d < 2.0) return;
        double dt = Math.max(1L, t - prev.timeMs) / 1000.0;
        if (d / dt > 30.0 && d > 50) return; // reject impossible jumps
        AppState.totalDist += d;
        if (prev.hasEle && hasEle && ele > prev.ele) AppState.totalAscent += ele - prev.ele;
        tr.add(new TrackPoint(lat, lon, ele, hasEle, t));
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}

    // ------------------------------------------------------------------ recording

    public void startRecording() {
        if (AppState.recording) return;
        AppState.resetRecording();
        AppState.recording = true;
        acquireWake();
        ensureListening();
        if (AppState.lastFix != null && System.currentTimeMillis() - AppState.lastFixTime < 5000L) {
            addRecordPoint(AppState.lastFix);
        }
        AppState.notifyState();
        updateNotification();
    }

    public void stopRecording() {
        if (!AppState.recording) return;
        AppState.recording = false;
        releaseWake();
        final List<TrackPoint> pts = new ArrayList<TrackPoint>(AppState.currentTrack);
        final Track t = new Track();
        t.points = pts;
        t.computeStats();
        t.project();
        AppState.shownTrack = pts.size() >= 2 ? t : null;
        if (!uiVisible) handler.postDelayed(stopWhenHidden, 30000);
        AppState.notifyState();
        updateNotification();
        if (pts.size() < 2) {
            AppState.postMessage("轨迹点太少，未保存");
            return;
        }
        final String name = "TrailWatch " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        try {
            Repo.save(this, pts, name);
            // The summary overlay presented by MainActivity is the save confirmation;
            // a toast here would cover its numbers on the small round display.
        } catch (Exception e) {
            AppState.postMessage("保存轨迹失败: " + e.getMessage());
        }
    }

    private void acquireWake() {
        try {
            if (!wakeLock.isHeld()) wakeLock.acquire(8 * 3600 * 1000L);
        } catch (Exception ignored) {
        }
    }

    private void releaseWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ notification

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "定位与记录", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT);
        String title = AppState.recording ? "TrailWatch 正在记录" : "TrailWatch 定位中";
        String text;
        if (AppState.recording) {
            long dur = System.currentTimeMillis() - AppState.recordStartMs;
            text = GpxUtils.formatDistance(AppState.totalDist) + " · " + GpxUtils.formatDuration(dur);
        } else {
            text = "点击返回地图";
        }
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
            b.setPriority(Notification.PRIORITY_LOW);
        }
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void updateNotification() {
        lastNotifUpdate = System.currentTimeMillis();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
        }
    }

    private void maybeUpdateNotification() {
        if (AppState.recording && System.currentTimeMillis() - lastNotifUpdate > 5000L) {
            updateNotification();
        }
    }
}
