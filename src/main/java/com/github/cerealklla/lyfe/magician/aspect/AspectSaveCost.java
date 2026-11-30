package com.github.cerealklla.lyfe.magician.aspect;

/**
 * What Saving a new mix costs (design doc Section 30.2, user spec): "Aspect 1 = free forever, Aspect 2
 * = 1 hour cooldown (clock time, not in-game), Aspect 3 = 1 hour + 500 gold ... etc" -- then "b for
 * now" (the gold doubles each level, time stays 1 hour) and "gold nuggets". Pure, unit-tested.
 */
public final class AspectSaveCost {

    public static final long COOLDOWN_MILLIS = 60L * 60L * 1000L;

    private AspectSaveCost() {
    }

    public static boolean hasCooldown(int aspectLevel) {
        return aspectLevel >= 2;
    }

    /** Gold nuggets per Save: 0 below +3, then 500 x 2^(N-3). */
    public static int goldNuggets(int aspectLevel) {
        if (aspectLevel < 3) {
            return 0;
        }
        return 500 * (1 << Math.min(20, aspectLevel - 3));
    }

    /** Milliseconds until the next Save is allowed (0 = now). A spell never Saved has no wait. */
    public static long remainingCooldownMillis(int aspectLevel, long lastSaveMillis, long nowMillis) {
        if (!hasCooldown(aspectLevel) || lastSaveMillis <= 0) {
            return 0;
        }
        return Math.max(0, lastSaveMillis + COOLDOWN_MILLIS - nowMillis);
    }
}
