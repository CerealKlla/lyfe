package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A random Aspect mix for NPCs (design doc Section 30.3: a Guard's "position of the slider/mix is
 * randomized and locked to that guard"). Uniform over every possible mix: normalized exponential
 * draws (a flat Dirichlet), so no corner is favored.
 */
public final class RandomMix {

    private RandomMix() {
    }

    public static List<Double> weights(int corners, Random random) {
        if (corners <= 1) {
            return List.of(1.0);
        }
        List<Double> out = new ArrayList<>(corners);
        double sum = 0;
        for (int i = 0; i < corners; i++) {
            double v = -Math.log(1.0 - random.nextDouble());
            out.add(v);
            sum += v;
        }
        for (int i = 0; i < corners; i++) {
            out.set(i, out.get(i) / sum);
        }
        return out;
    }
}
