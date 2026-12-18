package com.ikonicit.resource.tracker.security;

import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers who a signed-in user is (role, email, status) for a few seconds, so the login check does not
 * query the database on EVERY request. With the database on another server that one extra round trip was
 * added to every single API call in the app.
 *
 * A change to a user's role or status is applied immediately when it is made through the app (see evict),
 * and in any case after at most app.auth.cache-seconds (default 20).
 */
@Component
public class AuthLookupCache {

    public record Entry(Integer id, Integer permissionId, String email, String status, long expiresAtMillis) {
    }

    private static final int MAX_ENTRIES = 5000;

    private final ConcurrentHashMap<Integer, Entry> cache = new ConcurrentHashMap<>();
    private final ResourceRepository resourceRepository;
    private final long ttlMillis;

    public AuthLookupCache(ResourceRepository resourceRepository,
                           @Value("${app.auth.cache-seconds:20}") long ttlSeconds) {
        this.resourceRepository = resourceRepository;
        this.ttlMillis = Math.max(0, ttlSeconds) * 1000L;
    }

    /** The user, or null when there is no such user or the user has no role. */
    public Entry find(Integer id) {
        if (id == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        Entry hit = cache.get(id);
        if (hit != null && hit.expiresAtMillis() > now) {
            return hit;
        }
        Resource user = resourceRepository.findById(id).orElse(null);
        if (user == null || user.getPermission() == null) {
            cache.remove(id);
            return null;
        }
        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        Entry fresh = new Entry(user.getId(), user.getPermission().getId(), user.getEmail(), user.getStatus(), now + ttlMillis);
        cache.put(id, fresh);
        return fresh;
    }

    /** Call after a user's role, status or email changes so the change takes effect at once. */
    public void evict(Integer id) {
        if (id != null) {
            cache.remove(id);
        }
    }
}