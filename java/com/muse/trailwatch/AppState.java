package com.muse.trailwatch;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Process-wide state shared between the foreground location service and the activity.
 * All mutations happen on the main thread (location callbacks are delivered there).
 */
public final class AppState {
    public interface Listener {
        void onState();
        void onMessage(String msg);
    }

    public static volatile Location lastFix;
    public static volatile boolean hasFix;
    public static volatile long lastFixTime;
    public static volatile float accuracy;
    public static volatile double altitudeM = Double.NaN;
    public static volatile boolean gpsActive;      // a GPS (not network) fix has been seen
    public static volatile String provider = "";

    public static volatile boolean recording;
    public static final List<TrackPoint> currentTrack = new ArrayList<TrackPoint>();
    public static volatile double totalDist;
    public static volatile double totalAscent;
    public static volatile long recordStartMs;

    public static volatile Track shownTrack;       // loaded GPX or last recorded track

    private static Listener listener;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AppState() {}

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void notifyState() {
        MAIN.post(new Runnable() {
            @Override public void run() {
                Listener l = listener;
                if (l != null) l.onState();
            }
        });
    }

    public static void postMessage(final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                Listener l = listener;
                if (l != null) l.onMessage(msg);
            }
        });
    }

    public static void resetRecording() {
        currentTrack.clear();
        totalDist = 0;
        totalAscent = 0;
        recordStartMs = System.currentTimeMillis();
    }

    public static void clearFix() {
        lastFix = null;
        hasFix = false;
        lastFixTime = 0;
        accuracy = 0;
        altitudeM = Double.NaN;
        gpsActive = false;
    }
}
