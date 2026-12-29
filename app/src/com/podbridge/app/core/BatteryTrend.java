package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure battery-trend aggregation shared by the battery detail dialog and desktop tests.
 *
 * <p>Only headphone levels are plotted: when both buds are present the lower level wins,
 * otherwise the available bud/single level is used; the charging case is never mixed in.
 * The 7-day view aggregates by hour and downsamples to at most 48 points; the 6-hour view
 * keeps the recent raw samples sorted by time.</p>
 */
public final class BatteryTrend {
    private BatteryTrend() {
    }

    public static final long SIX_HOURS_MS = 6L * 60L * 60L * 1000L;
    public static final long SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L;
    public static final int MAX_SEVEN_DAY_POINTS = 48;
    private static final long HOUR_MS = 60L * 60L * 1000L;

    /** Minimal input sample (case level is deliberately absent from the trend). */
    public static final class Sample {
        public final long t;
        public final int left;
        public final int right;
        public final int single;

        public Sample(long t, int left, int right, int single) {
            this.t = t;
            this.left = left;
            this.right = right;
            this.single = single;
        }
    }

    /** One plotted point. */
    public static final class Point {
        public final long t;
        public final float value;

        public Point(long t, float value) {
            this.t = t;
            this.value = value;
        }

        @Override
        public String toString() {
            return t + "=" + value;
        }
    }

    /** Headphone level only: lower bud wins, single fallback, case never included. */
    public static int headLevel(int left, int right, int single) {
        if (left >= 0 && right >= 0) return Math.min(left, right);
        if (left >= 0) return left;
        if (right >= 0) return right;
        return single >= 0 ? single : -1;
    }

    /** Recent 6-hour samples (sorted by time, one point per usable sample). */
    public static List<Point> sixHours(List<Sample> samples, long now) {
        List<Point> out = new ArrayList<>();
        if (samples == null) return out;
        long from = now - SIX_HOURS_MS;
        for (Sample s : samples) {
            if (s == null || s.t < from || s.t > now) continue;
            int level = headLevel(s.left, s.right, s.single);
            if (level < 0) continue;
            out.add(new Point(s.t, Math.max(0, Math.min(100, level))));
        }
        Collections.sort(out, new Comparator<Point>() {
            @Override
            public int compare(Point a, Point b) {
                return Long.compare(a.t, b.t);
            }
        });
        return out;
    }

    /**
     * 7-day hourly aggregation: each hour bucket keeps the mean of its usable samples and
     * the last timestamp in that bucket. When more than 48 hourly buckets exist, adjacent
     * pairs are merged (weighted mean) until at most 48 points remain.
     */
    public static List<Point> sevenDays(List<Sample> samples, long now) {
        if (samples == null) return new ArrayList<>();
        long from = now - SEVEN_DAYS_MS;
        Map<Long, Bucket> buckets = new LinkedHashMap<>();
        for (Sample s : samples) {
            if (s == null || s.t < from || s.t > now) continue;
            int level = headLevel(s.left, s.right, s.single);
            if (level < 0) continue;
            long bucketKey = Math.floorDiv(s.t, HOUR_MS);
            Bucket b = buckets.get(bucketKey);
            if (b == null) {
                b = new Bucket();
                buckets.put(bucketKey, b);
            }
            b.sum += Math.max(0, Math.min(100, level));
            b.count++;
            if (s.t > b.lastT) b.lastT = s.t;
        }
        List<Bucket> sorted = new ArrayList<>(buckets.values());
        Collections.sort(sorted, new Comparator<Bucket>() {
            @Override
            public int compare(Bucket a, Bucket b) {
                return Long.compare(a.lastT, b.lastT);
            }
        });
        List<Bucket> cur = sorted;
        while (cur.size() > MAX_SEVEN_DAY_POINTS) {
            List<Bucket> next = new ArrayList<>();
            for (int i = 0; i < cur.size(); i += 2) {
                Bucket a = cur.get(i);
                if (i + 1 >= cur.size()) {
                    next.add(a);
                    break;
                }
                Bucket b = new Bucket();
                b.sum = a.sum + cur.get(i + 1).sum;
                b.count = a.count + cur.get(i + 1).count;
                b.lastT = Math.max(a.lastT, cur.get(i + 1).lastT);
                next.add(b);
            }
            cur = next;
        }
        List<Point> out = new ArrayList<>();
        for (Bucket b : cur) {
            out.add(new Point(b.lastT, b.count > 0 ? (float) (b.sum / b.count) : 0f));
        }
        return out;
    }

    private static final class Bucket {
        double sum;
        int count;
        long lastT;
    }
}
