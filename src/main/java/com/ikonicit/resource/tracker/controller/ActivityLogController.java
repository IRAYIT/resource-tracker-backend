package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.service.ActivityLogService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Notification Center API. Admin only (enforced in SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/activity")
public class ActivityLogController {

    private final ActivityLogService service;

    public ActivityLogController(ActivityLogService service) {
        this.service = service;
    }

    /** Filterable, paged activity feed (newest first). Dates are ISO instants, e.g. 2026-11-05T00:00:00Z. */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Integer actorId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(service.search(category, action, actorId, q, from, to, page, size));
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(@RequestParam(required = false) String since) {
        return ResponseEntity.ok(service.summary(since));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Object>> unreadCount() {
        return ResponseEntity.ok(service.unread());
    }

    /** Delete history. olderThanDays=0 deletes everything. Admin only; the clearing is itself logged. */
    @DeleteMapping
    public ResponseEntity<Map<String, Integer>> clear(@RequestParam int olderThanDays) {
        return ResponseEntity.ok(Map.of("deleted", service.clear(olderThanDays)));
    }

    @PostMapping("/mark-read")
    public ResponseEntity<Void> markRead() {
        service.markAllRead();
        return ResponseEntity.noContent().build();
    }
}