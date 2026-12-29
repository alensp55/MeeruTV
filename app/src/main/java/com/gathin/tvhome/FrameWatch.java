package com.gathin.tvhome;

/** Monotonic deadlines. Repainting the same buffer must not hide a stalled camera. */
final class FrameWatch {
    static final long START_MS = 35_000;
    static final int SWITCH_ATTEMPTS = 2;
    static final long SWITCH_DELAY_MS = 1000;
    static final long STALL_MS = 15_000;
    private long deadline, lastTimestamp;
    private boolean rendering;

    void start(long now) {
        rendering = false;
        lastTimestamp = Long.MIN_VALUE;
        deadline = now + START_MS;
    }

    void rendered(long now) {
        rendering = true;
        deadline = now + STALL_MS;
    }

    boolean frame(long timestamp, long now) {
        if (!rendering || timestamp == lastTimestamp) return false;
        lastTimestamp = timestamp;
        deadline = now + STALL_MS;
        return true;
    }

    long remaining(long now) {
        return Math.max(0L, deadline - now);
    }

    static long retryDelay(int failures) {
        return 3000L << Math.min(failures, 4);
    }

    static boolean shouldRestore(boolean switching, int failedAttempts) {
        return switching && failedAttempts >= SWITCH_ATTEMPTS;
    }
}
