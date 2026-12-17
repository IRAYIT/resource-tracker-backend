package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO;
import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO.CandidateHit;
import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO.OpeningHit;
import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO.UserHit;
import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO.VendorHit;
import com.ikonicit.resource.tracker.security.AuthUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Live suggestions for the dashboard search box. Role rules mirror the pages:
 *  - candidates: Admin / HR / Manager (soft-deleted ones are excluded by the entity)
 *  - openings:   everyone; active only
 *  - users:      Admin / HR everyone except admins and themselves, Manager their own team,
 *                Employee none
 */
@Service
public class SearchService {

    private static final int MIN_CHARS = 2;
    private static final int MAX_CHARS = 80;
    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 10;
    private static final String[] ROLE_NAMES = {"", "Admin", "HR", "Manager", "Employee"};

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public SearchSuggestionsDTO suggest(String rawQuery, Integer rawLimit, AuthUser me) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.length() < MIN_CHARS) {
            return SearchSuggestionsDTO.empty();
        }
        if (q.length() > MAX_CHARS) {
            q = q.substring(0, MAX_CHARS);
        }
        int limit = rawLimit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(rawLimit, MAX_LIMIT));

        String safe = escapeLike(q.toLowerCase(Locale.ROOT));
        String contains = "%" + safe + "%";
        String startsWith = safe + "%";

        return new SearchSuggestionsDTO(
                me.isStaff() ? candidates(contains, startsWith, limit) : List.of(),
                openings(contains, startsWith, limit, me),
                me.isStaff() ? users(contains, startsWith, limit, me) : List.of(),
                (me.isAdmin() || me.isHr()) ? vendorCandidates(contains, startsWith, limit) : List.of());
    }

    private List<CandidateHit> candidates(String contains, String startsWith, int limit) {
        List<Object[]> rows = em.createQuery(
                        "select c.id, c.firstName, c.lastName, c.email, c.applicationStatus, "
                                + "o.id, o.name, c.matchPercentage "
                                + "from Candidate_Openings c join c.opening o "
                                + "where o.status = 'ACTIVE' "
                                + "and (lower(c.firstName) like :p escape '!' "
                                + "or lower(c.lastName) like :p escape '!' "
                                + "or lower(concat(coalesce(c.firstName, ''), ' ', coalesce(c.lastName, ''))) like :p escape '!' "
                                + "or lower(c.email) like :p escape '!' "
                                + "or lower(c.phone) like :p escape '!' "
                                + "or lower(c.skills) like :p escape '!' "
                                + "or lower(c.location) like :p escape '!' "
                                + "or lower(o.name) like :p escape '!') "
                                + "order by case when lower(c.firstName) like :s escape '!' "
                                + "or lower(c.lastName) like :s escape '!' then 0 else 1 end, c.id desc",
                        Object[].class)
                .setParameter("p", contains)
                .setParameter("s", startsWith)
                .setMaxResults(limit)
                .getResultList();

        return rows.stream()
                .map(r -> new CandidateHit(
                        ((Number) r[0]).longValue(),
                        (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                        r[5] == null ? null : ((Number) r[5]).intValue(),
                        (String) r[6],
                        r[7] == null ? null : ((Number) r[7]).doubleValue()))
                .toList();
    }

    private List<OpeningHit> openings(String contains, String startsWith, int limit, AuthUser me) {
        String visible = "upper(o.status) = 'ACTIVE'";

        List<Object[]> rows = em.createQuery(
                        "select o.id, o.name, o.location, o.status, "
                                + "(select count(c.id) from Candidate_Openings c where c.opening.id = o.id) "
                                + "from Openings o "
                                + "where (lower(o.name) like :p escape '!' "
                                + "or lower(o.technology) like :p escape '!' "
                                + "or lower(o.skill) like :p escape '!' "
                                + "or lower(o.location) like :p escape '!') "
                                + "and " + visible + " "
                                + "order by case when lower(o.name) like :s escape '!' then 0 else 1 end, o.id desc",
                        Object[].class)
                .setParameter("p", contains)
                .setParameter("s", startsWith)
                .setMaxResults(limit)
                .getResultList();

        return rows.stream()
                .map(r -> new OpeningHit(
                        ((Number) r[0]).intValue(),
                        (String) r[1], (String) r[2], (String) r[3],
                        r[4] == null ? null : ((Number) r[4]).longValue()))
                .toList();
    }

    private List<UserHit> users(String contains, String startsWith, int limit, AuthUser me) {
        String scope = me.isManager()
                ? "r.manager.id = :me "
                : "r.permission.id <> 1 ";

        List<Object[]> rows = em.createQuery(
                        "select r.id, r.firstName, r.lastName, r.email, r.skill, r.status, r.permission.id "
                                + "from Resource r "
                                + "where " + scope
                                + "and r.id <> :me "
                                + "and upper(r.status) = 'ACTIVE' "
                                + "and (lower(r.firstName) like :p escape '!' "
                                + "or lower(r.lastName) like :p escape '!' "
                                + "or lower(concat(coalesce(r.firstName, ''), ' ', coalesce(r.lastName, ''))) like :p escape '!' "
                                + "or lower(r.resourceName) like :p escape '!' "
                                + "or lower(r.email) like :p escape '!' "
                                + "or lower(r.skill) like :p escape '!' "
                                + "or lower(r.technology) like :p escape '!') "
                                + "order by case when lower(r.firstName) like :s escape '!' "
                                + "or lower(r.lastName) like :s escape '!' then 0 else 1 end, r.id desc",
                        Object[].class)
                .setParameter("p", contains)
                .setParameter("s", startsWith)
                .setParameter("me", me.id())
                .setMaxResults(limit)
                .getResultList();

        return rows.stream()
                .map(r -> new UserHit(
                        ((Number) r[0]).intValue(),
                        (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5],
                        roleName(r[6] == null ? null : ((Number) r[6]).intValue())))
                .toList();
    }

    private List<VendorHit> vendorCandidates(String contains, String startsWith, int limit) {
        List<Object[]> rows = em.createQuery(
                        "select v.id, v.firstName, v.lastName, v.email, v.applicationStatus, "
                                + "v.vendorOrganization, o.name "
                                + "from VendorCandidate v left join v.opening o "
                                + "where coalesce(v.deleted, false) = false "
                                + "and (lower(v.firstName) like :p escape '!' "
                                + "or lower(v.lastName) like :p escape '!' "
                                + "or lower(concat(coalesce(v.firstName, ''), ' ', coalesce(v.lastName, ''))) like :p escape '!' "
                                + "or lower(v.email) like :p escape '!' "
                                + "or lower(v.phone) like :p escape '!' "
                                + "or lower(v.skills) like :p escape '!' "
                                + "or lower(v.location) like :p escape '!' "
                                + "or lower(v.vendorName) like :p escape '!' "
                                + "or lower(v.vendorOrganization) like :p escape '!' "
                                + "or lower(o.name) like :p escape '!') "
                                + "order by case when lower(v.firstName) like :s escape '!' "
                                + "or lower(v.lastName) like :s escape '!' then 0 else 1 end, v.id desc",
                        Object[].class)
                .setParameter("p", contains)
                .setParameter("s", startsWith)
                .setMaxResults(limit)
                .getResultList();

        return rows.stream()
                .map(r -> new VendorHit(
                        ((Number) r[0]).longValue(),
                        (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                        (String) r[5], (String) r[6]))
                .toList();
    }

    private static String roleName(Integer permissionId) {
        return permissionId != null && permissionId >= 1 && permissionId < ROLE_NAMES.length
                ? ROLE_NAMES[permissionId]
                : "";
    }

    /** Typed % and _ must match literally; '!' is the escape character used in the queries. */
    private static String escapeLike(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}