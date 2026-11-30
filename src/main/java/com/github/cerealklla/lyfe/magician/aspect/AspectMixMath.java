package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry for the Aspect mixing control (design doc Section 30): the multi-pole blend pad the
 * user chose -- "a single dot dragged inside a polygon whose corners are options; the dot's position
 * sets each option's weight, all weights summing to 100%".
 *
 * <p>Layout, in a unit space centered on (0, 0): 2 corners = a horizontal slider from (-1, 0) to
 * (1, 0); 3+ corners = a regular polygon of radius 1 with corner 0 at the top, going clockwise.
 *
 * <p>Weights from a point use Wachspress coordinates (the standard smooth generalized barycentric
 * coordinates for convex polygons): they're exact barycentric weights for a triangle, every weight is
 * positive inside, they sum to 1, and on an edge only that edge's two corners have weight. Weights
 * are what gets saved; {@link #pointFor} turns them back into a dot for the UI.
 */
public final class AspectMixMath {

    private static final double EPS = 1e-9;

    private AspectMixMath() {
    }

    public static double[][] corners(int count) {
        if (count == 2) {
            // Corner 0 (the spell's first stat) on the RIGHT: the user's spec puts "+N Bounces" on the
            // left and "+N Damage" on the right for Chain Lightning (design doc 30.1).
            return new double[][] {{1, 0}, {-1, 0}};
        }
        double[][] out = new double[count][2];
        for (int i = 0; i < count; i++) {
            double angle = -Math.PI / 2 + 2 * Math.PI * i / count;
            out[i][0] = Math.cos(angle);
            out[i][1] = Math.sin(angle);
        }
        return out;
    }

    /** The dot position for {@code weights} (a weighted average of the corners). */
    public static double[] pointFor(List<Double> weights) {
        double[][] c = corners(weights.size());
        double x = 0, y = 0;
        for (int i = 0; i < weights.size(); i++) {
            x += weights.get(i) * c[i][0];
            y += weights.get(i) * c[i][1];
        }
        return new double[] {x, y};
    }

    /** Weights for the point (x, y), clamped into the slider/polygon first. Always sums to 1. */
    public static List<Double> weightsFor(int count, double x, double y) {
        if (count <= 1) {
            return List.of(1.0);
        }
        if (count == 2) {
            double t = Math.max(0, Math.min(1, (x + 1) / 2));
            return List.of(t, 1 - t);
        }
        double[][] c = corners(count);
        double[] p = clampIntoPolygon(c, x, y);
        // On a corner or an edge, Wachspress degenerates -- use the exact edge interpolation instead.
        for (int i = 0; i < count; i++) {
            double[] a = c[i], b = c[(i + 1) % count];
            if (Math.abs(cross(a, b, p)) < 1e-7) {
                double len2 = sq(b[0] - a[0]) + sq(b[1] - a[1]);
                double t = ((p[0] - a[0]) * (b[0] - a[0]) + (p[1] - a[1]) * (b[1] - a[1])) / len2;
                if (t >= -EPS && t <= 1 + EPS) {
                    t = Math.max(0, Math.min(1, t));
                    double[] w = new double[count];
                    w[i] = 1 - t;
                    w[(i + 1) % count] += t;
                    return toList(w);
                }
            }
        }
        double[] w = new double[count];
        double sum = 0;
        for (int i = 0; i < count; i++) {
            double[] prev = c[(i - 1 + count) % count], cur = c[i], next = c[(i + 1) % count];
            double cornerArea = cross(prev, cur, next);
            double a1 = cross(p, prev, cur);
            double a2 = cross(p, cur, next);
            w[i] = cornerArea / (a1 * a2);
            sum += w[i];
        }
        for (int i = 0; i < count; i++) {
            w[i] /= sum;
        }
        return toList(w);
    }

    /** Pulls a point outside the polygon back onto its nearest edge. */
    static double[] clampIntoPolygon(double[][] c, double x, double y) {
        double[] p = {x, y};
        boolean inside = true;
        for (int i = 0; i < c.length; i++) {
            if (cross(c[i], c[(i + 1) % c.length], p) < 0) {
                inside = false;
                break;
            }
        }
        if (inside) {
            return p;
        }
        double best = Double.MAX_VALUE;
        double[] bestPoint = p;
        for (int i = 0; i < c.length; i++) {
            double[] a = c[i], b = c[(i + 1) % c.length];
            double len2 = sq(b[0] - a[0]) + sq(b[1] - a[1]);
            double t = Math.max(0, Math.min(1, ((x - a[0]) * (b[0] - a[0]) + (y - a[1]) * (b[1] - a[1])) / len2));
            double[] q = {a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])};
            double d = sq(q[0] - x) + sq(q[1] - y);
            if (d < best) {
                best = d;
                bestPoint = q;
            }
        }
        return bestPoint;
    }

    /** Twice the signed area of triangle (a, b, p); positive when p is on the inner side of a->b (clockwise screen order). */
    private static double cross(double[] a, double[] b, double[] p) {
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]);
    }

    private static double sq(double v) {
        return v * v;
    }

    private static List<Double> toList(double[] w) {
        List<Double> out = new ArrayList<>(w.length);
        for (double v : w) {
            out.add(v);
        }
        return out;
    }
}
