package com.ikonicit.resource.tracker.security;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

@Component
public class AttemptLimiter {

    public static final long MINUTE = 60_000L;
    public static final long HOUR = 60 * MINUTE;

    private static final class Window {
        int count;
        long start;
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    /** Counts one hit. Returns false once the key went over {@code max} within the window. */
    public boolean tryAcquire(String key, int max, long windowMillis) {
        long now = System.currentTimeMillis();
        Window w = windows.compute(key, (k, old) -> {
            if (old == null || now - old.start > windowMillis) {
                old = new Window();
                old.start = now;
            }
            old.count++;
            return old;
        });
        return w.count <= max;
    }

    /** True if the key already used up its allowance (does not count a hit). */
    public boolean isBlocked(String key, int max, long windowMillis) {
        Window w = windows.get(key);
        return w != null && System.currentTimeMillis() - w.start <= windowMillis && w.count >= max;
    }

    public void recordFailure(String key, long windowMillis) {
        tryAcquire(key, Integer.MAX_VALUE, windowMillis);
    }

    public void reset(String key) {
        windows.remove(key);
    }

    @Scheduled(fixedDelay = 10 * MINUTE)
    public void purge() {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().start > 2 * HOUR);
    }
}