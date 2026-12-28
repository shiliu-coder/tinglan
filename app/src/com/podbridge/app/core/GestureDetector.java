package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Head-gesture recogniser: a nod (vertical oscillation) answers a call and a
 * shake (horizontal oscillation) declines it.
 *
 * The detector is a small direction-change state machine: for each axis it
 * tracks the running extreme while movement continues one way; when the
 * direction flips, the previous extreme is recorded if it is large enough.
 * Three recorded extremes with alternating signs within a couple of seconds
 * count as a gesture, provided the other axis is not moving just as strongly.
 */
public final class GestureDetector {
    public static final int NONE = 0;
    public static final int NOD = 1;   // accept
    public static final int SHAKE = 2; // decline

    private static final int MAX_VALID = 6000;
    private static final int MIN_DELTA = 60;
    private static final int MIN_PEAK = 400;
    private static final long WINDOW_MS = 2500;

    private static final class Extreme {
        final int sign;
        final int amplitude;
        final long at;

        Extreme(int sign, int amplitude, long at) {
            this.sign = sign;
            this.amplitude = amplitude;
            this.at = at;
        }
    }

    private static final class Axis {
        int last;
        boolean hasLast;
        int direction; // 0 unknown, +1 rising, -1 falling
        int peak;
        final List<Extreme> extremes = new ArrayList<>();
    }

    private Axis vertical = new Axis();
    private Axis horizontal = new Axis();

    public void reset() {
        vertical = new Axis();
        horizontal = new Axis();
    }

    /** Feeds one acceleration pair; returns NONE, NOD or SHAKE. */
    public int feed(int horizontalValue, int verticalValue) {
        boolean nod = feedAxis(vertical, verticalValue);
        boolean shake = feedAxis(horizontal, horizontalValue);
        if (nod && amplitude(vertical) >= amplitude(horizontal) * 0.8) return NOD;
        if (shake && amplitude(horizontal) >= amplitude(vertical) * 0.8) return SHAKE;
        return NONE;
    }

    private static boolean feedAxis(Axis axis, int value) {
        if (Math.abs(value) > MAX_VALID) return false;
        if (!axis.hasLast) {
            axis.last = value;
            axis.peak = value;
            axis.hasLast = true;
            return false;
        }
        int delta = value - axis.last;
        axis.last = value;
        if (Math.abs(delta) < MIN_DELTA) return false;
        int dir = delta > 0 ? 1 : -1;
        if (axis.direction == 0) {
            axis.direction = dir;
            axis.peak = value;
            return false;
        }
        if (dir == axis.direction) {
            if ((dir > 0 && value > axis.peak) || (dir < 0 && value < axis.peak)) axis.peak = value;
            return false;
        }
        // Direction flipped: the previous peak was an extreme.
        int peaked = axis.peak;
        axis.direction = dir;
        axis.peak = value;
        if (Math.abs(peaked) < MIN_PEAK) return false;
        int sign = peaked > 0 ? 1 : -1;
        long now = System.currentTimeMillis();
        if (axis.extremes.isEmpty() || axis.extremes.get(axis.extremes.size() - 1).sign != sign) {
            axis.extremes.add(new Extreme(sign, Math.abs(peaked), now));
        }
        prune(axis, now);
        if (axis.extremes.size() > 8) axis.extremes.remove(0);
        if (axis.extremes.size() < 3) return false;
        int n = axis.extremes.size();
        Extreme a = axis.extremes.get(n - 3);
        Extreme b = axis.extremes.get(n - 2);
        Extreme c = axis.extremes.get(n - 1);
        return a.sign != b.sign && b.sign != c.sign;
    }

    private static void prune(Axis axis, long now) {
        Iterator<Extreme> it = axis.extremes.iterator();
        while (it.hasNext()) {
            if (now - it.next().at > WINDOW_MS) it.remove();
            else break;
        }
    }

    private static double amplitude(Axis axis) {
        if (axis.extremes.isEmpty()) return 0;
        int n = axis.extremes.size();
        int from = Math.max(0, n - 3);
        double sum = 0;
        int count = 0;
        for (int i = from; i < n; i++) {
            sum += axis.extremes.get(i).amplitude;
            count++;
        }
        return count == 0 ? 0 : sum / count;
    }
}
