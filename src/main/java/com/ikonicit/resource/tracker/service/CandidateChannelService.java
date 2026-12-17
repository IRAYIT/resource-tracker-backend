package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.*;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.security.AuthUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

/**
 * One API per candidate channel, so numbers are never mixed:
 *   job-applications   people who applied to an opening (source is not 'referral')
 *   employee-referrals people an employee referred (source = 'referral')
 *   vendor-candidates  candidates submitted by vendors (their own table)
 * For each channel the count and the list are built from the SAME "where" rule below, so
 * clicking a number always shows exactly that many people.
 */
@Service
public class CandidateChannelService {

    private static final List<String> STAGES = List.of("APPLIED", "SHORTLISTED", "INTERVIEW", "SELECTED", "REJECTED");
    private static final int LATEST = 5;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String STATUS = "upper(coalesce(a.applicationStatus, 'APPLIED'))";

    public enum Channel {
        JOB("job-applications", "Job applications", "Candidate_Openings", "a.source",
                "(a.source is null or lower(a.source) <> 'referral')", false),
        REFERRAL("employee-referrals", "Employee referrals", "Candidate_Openings", "a.referralEmployeeId",
                "(a.source is not null and lower(a.source) = 'referral')", false),
        VENDOR("vendor-candidates", "Vendor candidates", "VendorCandidate", "a.vendorName",
                "(a.deleted is null or a.deleted = false)", true);

        final String key, label, entity, via, where;
        final boolean adminHrOnly;

        Channel(String key, String label, String entity, String via, String where, boolean adminHrOnly) {
            this.key = key; this.label = label; this.entity = entity; this.via = via; this.where = where;
            this.adminHrOnly = adminHrOnly;
        }

        public static Channel of(String key) {
            for (Channel c : values()) if (c.key.equalsIgnoreCase(key)) return c;
            throw new ResourceNotFoundException("Unknown candidate channel: " + key);
        }
    }

    @PersistenceContext
    private EntityManager em;

    // ------------------------------------------------------------------ public API

    /** Every channel this role may see (others are null). Non-staff get all null. */
    @Transactional(readOnly = true)
    public ChannelsDTO all(AuthUser user) {
        ChannelsDTO out = new ChannelsDTO();
        if (user == null || !user.isStaff()) return out;
        out.setJobApplications(build(Channel.JOB));
        out.setEmployeeReferrals(build(Channel.REFERRAL));
        if (allowed(Channel.VENDOR, user)) out.setVendorCandidates(build(Channel.VENDOR));
        return out;
    }

    @Transactional(readOnly = true)
    public ChannelSummaryDTO summary(Channel ch, AuthUser user) {
        require(ch, user);
        return build(ch);
    }

    @Transactional(readOnly = true)
    public ChannelPageDTO candidates(Channel ch, String status, int page, int size, AuthUser user) {
        require(ch, user);
        String st = normalizeStatus(status);
        int p = Math.max(0, page);
        int s = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        ChannelPageDTO out = new ChannelPageDTO();
        out.setChannel(ch.key);
        out.setStatus(st);
        out.setPage(p);
        out.setSize(s);
        out.setTotal(count(ch, st));
        out.setItems(rows(ch, st, p * s, s));
        return out;
    }

    // ------------------------------------------------------------------ building blocks

    private ChannelSummaryDTO build(Channel ch) {
        ChannelSummaryDTO out = new ChannelSummaryDTO();
        out.setChannel(ch.key);
        out.setLabel(ch.label);

        Map<String, Long> byStage = new LinkedHashMap<>();
        STAGES.forEach(st -> byStage.put(st, 0L));
        long total = 0, other = 0, fresh = 0;
        // one query: count per stage + how many of them are new this week
        for (Object[] r : em.createQuery(
                        "select " + STATUS + ", count(a), sum(case when a.createdAt >= :s then 1 else 0 end) from "
                                + ch.entity + " a where " + ch.where + " group by " + STATUS, Object[].class)
                .setParameter("s", LocalDateTime.now().minusDays(7))
                .getResultList()) {
            String st = (String) r[0];
            long n = ((Number) r[1]).longValue();
            total += n;
            fresh += r[2] == null ? 0 : ((Number) r[2]).longValue();
            if (byStage.containsKey(st)) byStage.put(st, n);
            else other += n;
        }
        out.setTotal(total);
        out.setByStage(byStage);
        out.setOtherStatus(other);
        out.setAwaitingReview(byStage.get("APPLIED"));
        out.setNewThisWeek(fresh);

        out.setLatest(rows(ch, null, 0, LATEST));
        out.setGeneratedAt(Instant.now());
        return out;
    }

    private long count(Channel ch, String status) {
        String clause = status == null ? "" : " and " + STATUS + " = :st";
        Query q = em.createQuery("select count(a) from " + ch.entity + " a where " + ch.where + clause);
        if (status != null) q.setParameter("st", status);
        return (Long) q.getSingleResult();
    }

    @SuppressWarnings("unchecked")
    private List<ChannelPersonDTO> rows(Channel ch, String status, int offset, int limit) {
        String clause = status == null ? "" : " and " + STATUS + " = :st";
        Query q = em.createQuery(
                "select a.id, a.firstName, a.lastName, a.email, " + STATUS + ", a.createdAt, o.id, o.name, " + ch.via
                        + " from " + ch.entity + " a left join a.opening o where " + ch.where + clause
                        + " order by a.id desc");
        if (status != null) q.setParameter("st", status);
        q.setFirstResult(offset);
        q.setMaxResults(limit);

        List<ChannelPersonDTO> out = new ArrayList<>();
        for (Object[] r : (List<Object[]>) q.getResultList()) {
            out.add(new ChannelPersonDTO((Long) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                    (LocalDateTime) r[5], (Integer) r[6], (String) r[7], (String) r[8]));
        }
        return out;
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return null;
        String st = status.trim().toUpperCase(Locale.ROOT);
        if (!STAGES.contains(st)) throw new BadRequestException("Unknown status: " + status);
        return st;
    }

    private static boolean allowed(Channel ch, AuthUser u) {
        if (u == null) return false;
        return ch.adminHrOnly ? (u.isAdmin() || u.isHr()) : u.isStaff();
    }

    private static void require(Channel ch, AuthUser u) {
        if (!allowed(ch, u)) throw new AccessDeniedException("Access denied");
    }
}