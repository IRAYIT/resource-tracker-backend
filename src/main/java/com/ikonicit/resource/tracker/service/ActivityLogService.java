package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.ActivityLogDTO;
import com.ikonicit.resource.tracker.entity.ActivityLog;
import com.ikonicit.resource.tracker.entity.ActivityReadMarker;
import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.repository.ActivityLogRepository;
import com.ikonicit.resource.tracker.repository.ActivityReadMarkerRepository;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.security.AuthUser;
import com.ikonicit.resource.tracker.security.CurrentUser;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Records and reads user activity for the admin Notification Center.
 *
 * Logging must NEVER break the real action, so every write runs in its own
 * transaction and swallows its own errors. Call it AFTER the action succeeded.
 * Times are stored in UTC.
 */
@Service
@Slf4j
public class ActivityLogService {

    // categories
    public static final String AUTH = "AUTH";
    public static final String USER = "USER";
    public static final String OPENING = "OPENING";
    public static final String CANDIDATE = "CANDIDATE";
    public static final String VENDOR = "VENDOR";

    // actions
    public static final String LOGIN = "LOGIN";
    public static final String LOGIN_FAILED = "LOGIN_FAILED";
    public static final String PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String CREATED = "CREATED";
    public static final String UPDATED = "UPDATED";
    public static final String DELETED = "DELETED";
    public static final String RESTORED = "RESTORED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String REVIEWED = "REVIEWED";
    public static final String APPLIED = "APPLIED";
    public static final String CLEARED = "CLEARED";

    private static final int MAX_PAGE_SIZE = 100;

    private final ActivityLogRepository repository;
    private final ActivityReadMarkerRepository markerRepository;
    private final ResourceRepository resourceRepository;
    private final TransactionTemplate newTx;
    private final int retentionDays;

    public ActivityLogService(ActivityLogRepository repository,
                              ActivityReadMarkerRepository markerRepository,
                              ResourceRepository resourceRepository,
                              PlatformTransactionManager txManager,
                              @Value("${app.activity.retention-days:180}") int retentionDays) {
        this.repository = repository;
        this.markerRepository = markerRepository;
        this.resourceRepository = resourceRepository;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.retentionDays = retentionDays;
    }

    // ------------------------------------------------------------------ writing

    /** Record an action done by the signed-in user. */
    public void log(String category, String action, Object entityId, String entityName, String description) {
        try {
            ActivityLog row = newRow(category, action, entityId, entityName, description);
            AuthUser me = signedInUserOrNull();
            if (me != null) {
                fillActor(row, me.id(), me.email(), me.permissionId());
            } else {
                row.setActorRole("System");
            }
            save(row);
        } catch (Exception e) {
            log.warn("Could not write activity log ({} {}): {}", category, action, e.toString());
        }
    }

    /** Record an action by a specific user (used at login, before there is a signed-in user). */
    public void logAs(Resource actor, String category, String action, String description, String ip) {
        try {
            ActivityLog row = newRow(category, action, actor == null ? null : actor.getId(),
                    actor == null ? null : actor.getResourceName(), description);
            if (actor != null) {
                row.setActorId(actor.getId());
                row.setActorName(fullName(actor));
                row.setActorEmail(actor.getEmail());
                row.setActorRole(roleName(actor.getPermission() == null ? null : actor.getPermission().getId()));
            }
            if (ip != null) row.setIpAddress(cut(ip, 64));
            save(row);
        } catch (Exception e) {
            log.warn("Could not write activity log ({} {}): {}", category, action, e.toString());
        }
    }

    /** Record something done by someone who is not a user: a candidate applying, a failed login. */
    public void logPublic(String category, String action, Object entityId, String entityName,
                          String actorName, String actorEmail, String actorRole,
                          String description, String ip) {
        try {
            ActivityLog row = newRow(category, action, entityId, entityName, description);
            row.setActorName(cut(actorName, 150));
            row.setActorEmail(cut(actorEmail, 150));
            row.setActorRole(actorRole);
            if (ip != null) row.setIpAddress(cut(ip, 64));
            save(row);
        } catch (Exception e) {
            log.warn("Could not write activity log ({} {}): {}", category, action, e.toString());
        }
    }

    private ActivityLog newRow(String category, String action, Object entityId, String entityName, String description) {
        ActivityLog row = new ActivityLog();
        row.setCategory(category);
        row.setAction(action);
        row.setEntityId(entityId == null ? null : cut(String.valueOf(entityId), 50));
        row.setEntityName(cut(entityName, 200));
        row.setDescription(cut(description, 1000));
        row.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        row.setIpAddress(cut(requestIp(), 64));
        return row;
    }

    private void fillActor(ActivityLog row, Integer id, String email, Integer permissionId) {
        row.setActorId(id);
        row.setActorEmail(email);
        row.setActorRole(roleName(permissionId));
        resourceRepository.findById(id).ifPresent(r -> row.setActorName(fullName(r)));
    }

    private void save(ActivityLog row) {
        newTx.executeWithoutResult(status -> repository.save(row));
    }

    // ------------------------------------------------------------------ reading

    public Map<String, Object> search(String category, String action, Integer actorId, String q,
                                      String from, String to, int page, int size) {
        Instant fromTs = parseInstant(from, "from");
        Instant toTs = parseInstant(to, "to");
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);

        Specification<ActivityLog> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (notBlank(category)) p.add(cb.equal(root.get("category"), category.trim().toUpperCase(Locale.ROOT)));
            if (notBlank(action)) p.add(cb.equal(root.get("action"), action.trim().toUpperCase(Locale.ROOT)));
            if (actorId != null) p.add(cb.equal(root.get("actorId"), actorId));
            if (fromTs != null) p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), utc(fromTs)));
            if (toTs != null) p.add(cb.lessThan(root.get("createdAt"), utc(toTs)));
            if (!needle.isEmpty()) {
                String like = "%" + needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("actorName")), like, '\\'),
                        cb.like(cb.lower(root.get("actorEmail")), like, '\\'),
                        cb.like(cb.lower(root.get("entityName")), like, '\\'),
                        cb.like(cb.lower(root.get("description")), like, '\\')));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };

        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Page<ActivityLog> result = repository.findAll(spec,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "createdAt", "id")));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", result.getContent().stream().map(this::toDto).toList());
        body.put("page", result.getNumber());
        body.put("size", result.getSize());
        body.put("totalElements", result.getTotalElements());
        body.put("totalPages", result.getTotalPages());
        return body;
    }

    /** Headline numbers for the cards at the top of the page. `since` = start of the admin's day. */
    public Map<String, Object> summary(String since) {
        Instant start = parseInstant(since, "since");
        LocalDateTime from = start == null ? LocalDateTime.now(ZoneOffset.UTC).minusHours(24) : utc(start);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalActions", repository.countByCreatedAtGreaterThanEqual(from));
        body.put("logins", repository.countByActionAndCreatedAtGreaterThanEqual(LOGIN, from));
        body.put("failedLogins", repository.countByActionAndCreatedAtGreaterThanEqual(LOGIN_FAILED, from));
        body.put("activeUsers", repository.countDistinctActors(from));
        return body;
    }

    /** How many new entries since the admin last looked, plus when that was (so the page can highlight them). */
    public Map<String, Object> unread() {
        AuthUser me = CurrentUser.get();
        LocalDateTime since = markerRepository.findById(me.id())
                .map(ActivityReadMarker::getLastSeenAt)
                .orElse(LocalDateTime.now(ZoneOffset.UTC).minusDays(7));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("count", repository.countUnread(since, me.id()));
        body.put("lastSeenAt", since.toInstant(ZoneOffset.UTC));
        return body;
    }

    public void markAllRead() {
        AuthUser me = CurrentUser.get();
        ActivityReadMarker marker = markerRepository.findById(me.id()).orElseGet(ActivityReadMarker::new);
        marker.setUserId(me.id());
        marker.setLastSeenAt(LocalDateTime.now(ZoneOffset.UTC));
        markerRepository.save(marker);
    }

    /**
     * Admin "Clear history". olderThanDays = 0 clears everything.
     * The clearing itself is recorded afterwards, so history can never be wiped silently.
     */
    public int clear(int olderThanDays) {
        if (olderThanDays < 0 || olderThanDays > 3650) {
            throw new BadRequestException("Invalid number of days");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime before = olderThanDays == 0 ? now.plusMinutes(1) : now.minusDays(olderThanDays);
        int removed = repository.deleteOlderThan(before);
        log(AUTH, CLEARED, null, null, "Cleared " + removed + " activity entries ("
                + (olderThanDays == 0 ? "all history" : "older than " + olderThanDays + " days") + ")");
        return removed;
    }

    /** Keeps the table from growing forever. */
    @Scheduled(cron = "0 15 3 * * *")
    public void purgeOld() {
        try {
            int removed = repository.deleteOlderThan(LocalDateTime.now(ZoneOffset.UTC).minusDays(retentionDays));
            if (removed > 0) log.info("Removed {} activity log rows older than {} days", removed, retentionDays);
        } catch (Exception e) {
            log.warn("Activity log cleanup failed: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ helpers

    private ActivityLogDTO toDto(ActivityLog a) {
        ActivityLogDTO d = new ActivityLogDTO();
        d.setId(a.getId());
        d.setCategory(a.getCategory());
        d.setAction(a.getAction());
        d.setActorId(a.getActorId());
        d.setActorName(a.getActorName());
        d.setActorEmail(a.getActorEmail());
        d.setActorRole(a.getActorRole());
        d.setEntityId(a.getEntityId());
        d.setEntityName(a.getEntityName());
        d.setDescription(a.getDescription());
        d.setIpAddress(a.getIpAddress());
        d.setCreatedAt(a.getCreatedAt() == null ? null : a.getCreatedAt().toInstant(ZoneOffset.UTC));
        return d;
    }

    private static Instant parseInstant(String value, String field) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (Exception e) {
            throw new BadRequestException("Invalid '" + field + "' date");
        }
    }

    private static LocalDateTime utc(Instant i) {
        return LocalDateTime.ofInstant(i.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static AuthUser signedInUserOrNull() {
        try {
            return CurrentUser.get();
        } catch (Exception e) {
            return null;
        }
    }

    private static String requestIp() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                return attrs.getRequest().getRemoteAddr();
            }
        } catch (Exception ignored) {
            // no request (scheduler / async) – leave blank
        }
        return null;
    }

    public static String fullName(Resource r) {
        String first = r.getFirstName() == null ? "" : r.getFirstName().trim();
        String last = r.getLastName() == null ? "" : r.getLastName().trim();
        String name = (first + " " + last).trim();
        return name.isEmpty() ? r.getResourceName() : name;
    }

    private static String roleName(Integer permissionId) {
        if (permissionId == null) return "User";
        return switch (permissionId) {
            case 1 -> "Admin";
            case 2 -> "HR";
            case 3 -> "Manager";
            case 4 -> "Employee";
            default -> "User";
        };
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String cut(String s, int max) {
        if (s == null) return null;
        String t = s.replaceAll("[\\r\\n\\t]+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max - 1) + "…";
    }
}