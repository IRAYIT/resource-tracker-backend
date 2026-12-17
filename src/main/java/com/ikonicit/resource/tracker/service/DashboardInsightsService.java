package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.DashboardInsightsDTO;
import com.ikonicit.resource.tracker.dto.DashboardInsightsDTO.*;
import com.ikonicit.resource.tracker.security.AuthUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Read-only aggregates for the extra dashboard cards. Each section is filled only for the roles
 * allowed to see it; for everyone else it stays null, and no query for it is run.
 *   Admin, HR, Manager : applications per day, sources, referrals
 *   Admin, HR          : vendor submissions, openings needing action
 *   Admin              : recent activity
 * Nobody else (employees) gets anything.
 */
@Service
public class DashboardInsightsService {

    private static final int ENDING_SOON_DAYS = 3;
    private static final int MAX_ROWS = 5;

    /** Same rule as the rest of the dashboard: employee referrals have source = 'referral'. */
    private static final String JOB_ONLY = "(c.source is null or lower(c.source) <> 'referral')";
    private static final String REFERRAL_ONLY = "(c.source is not null and lower(c.source) = 'referral')";
    private static final List<String> STAGES = List.of("APPLIED", "SHORTLISTED", "INTERVIEW", "SELECTED", "REJECTED");

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public DashboardInsightsDTO insights(AuthUser user) {
        DashboardInsightsDTO out = new DashboardInsightsDTO();
        if (user == null || !user.isStaff()) return out;

        out.setApplicationsByDay(applicationsByDay());
        out.setSources(sources());
        out.setReferrals(referrals());

        if (user.isAdmin() || user.isHr()) {
            out.setOpeningsNeedingAction(openingsNeedingAction());
        }
        if (user.isAdmin()) {
            out.setRecentActivity(recentActivity());
        }
        return out;
    }

    // ---------------------------------------------------------------- staff cards

    private List<DayCount> applicationsByDay() {
        LocalDate today = LocalDate.now();
        LocalDate first = today.minusDays(29);
        List<LocalDateTime> stamps = em.createQuery(
                        "select c.createdAt from Candidate_Openings c where c.createdAt >= :since "
                                + "and (c.source is null or lower(c.source) <> 'referral')", LocalDateTime.class)
                .setParameter("since", first.atStartOfDay())
                .setMaxResults(50_000)
                .getResultList();
        long[] perDay = new long[30];
        for (LocalDateTime t : stamps) {
            if (t == null) continue;
            long idx = ChronoUnit.DAYS.between(first, t.toLocalDate());
            if (idx >= 0 && idx < 30) perDay[(int) idx]++;
        }
        List<DayCount> out = new ArrayList<>(30);
        for (int i = 0; i < 30; i++) out.add(new DayCount(first.plusDays(i).toString(), perDay[i]));
        return out;
    }

    private List<SourceShare> sources() {
        Map<String, Long> merged = new HashMap<>();
        for (Object[] r : em.createQuery(
                "select c.source, count(c) from Candidate_Openings c where " + JOB_ONLY + " group by c.source",
                Object[].class).getResultList()) {
            String name = r[0] == null || ((String) r[0]).isBlank() ? "Unknown" : ((String) r[0]).trim();
            merged.merge(name, (Long) r[1], Long::sum);
        }
        List<SourceShare> out = new ArrayList<>();
        merged.forEach((k, v) -> out.add(new SourceShare(k, v)));
        out.sort(Comparator.comparingLong(SourceShare::getCount).reversed());
        return out.size() > MAX_ROWS ? new ArrayList<>(out.subList(0, MAX_ROWS)) : out;
    }

    private Referrals referrals() {
        LocalDateTime monthStart = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        // one query for both counts
        Object[] counts = em.createQuery(
                        "select sum(case when c.createdAt >= :m then 1 else 0 end), "
                                + "sum(case when c.applicationStatus = 'INTERVIEW' then 1 else 0 end) "
                                + "from Candidate_Openings c where " + REFERRAL_ONLY, Object[].class)
                .setParameter("m", monthStart).getSingleResult();
        long thisMonth = counts[0] == null ? 0 : ((Number) counts[0]).longValue();
        long interview = counts[1] == null ? 0 : ((Number) counts[1]).longValue();
        List<SourceShare> top = new ArrayList<>();
        for (Object[] r : em.createQuery(
                        "select trim(c.referralEmployeeId), count(c) from Candidate_Openings c where " + REFERRAL_ONLY
                                + " and c.referralEmployeeId is not null and trim(c.referralEmployeeId) <> '' "
                                + "group by trim(c.referralEmployeeId) order by count(c) desc", Object[].class)
                .setMaxResults(3).getResultList()) {
            top.add(new SourceShare((String) r[0], (Long) r[1]));
        }
        return new Referrals(thisMonth, interview, top);
    }

    // ---------------------------------------------------------------- admin + HR cards

    private List<OpeningAction> openingsNeedingAction() {
        List<OpeningAction> out = new ArrayList<>();

        // active openings nobody has applied to
        for (Object[] r : em.createQuery(
                        "select o.id, o.name from Openings o where o.status = 'ACTIVE' and not exists "
                                + "(select 1 from Candidate_Openings c where c.opening = o) order by o.id desc", Object[].class)
                .setMaxResults(MAX_ROWS).getResultList()) {
            out.add(new OpeningAction((Integer) r[0], (String) r[1], "No applicants yet"));
        }

        // active openings that end within 3 days, with how many are already selected
        Map<Integer, Long> selected = new HashMap<>();
        for (Object[] r : em.createQuery(
                "select c.opening.id, count(c) from Candidate_Openings c "
                        + "where c.applicationStatus = 'SELECTED' and c.opening is not null group by c.opening.id",
                Object[].class).getResultList()) {
            selected.put((Integer) r[0], (Long) r[1]);
        }
        LocalDate today = LocalDate.now();
        List<Object[]> active = em.createQuery(
                "select o.id, o.name, o.endDate from Openings o where o.status = 'ACTIVE'", Object[].class).getResultList();
        List<OpeningAction> ending = new ArrayList<>();
        List<Long> daysLeftList = new ArrayList<>();
        for (Object[] r : active) {
            String end = (String) r[2];
            if (end == null || end.isBlank()) continue;
            try {
                long left = ChronoUnit.DAYS.between(today, LocalDate.parse(end.trim()));
                if (left < 0 || left > ENDING_SOON_DAYS) continue;
                Integer id = (Integer) r[0];
                String when = left == 0 ? "today" : left == 1 ? "in 1 day" : "in " + left + " days";
                ending.add(new OpeningAction(id, (String) r[1],
                        "Ends " + when + ", " + selected.getOrDefault(id, 0L) + " selected"));
                daysLeftList.add(left);
            } catch (DateTimeParseException ignored) {
                // bad or non-ISO date: skip this opening
            }
        }
        // soonest first
        Integer[] order = new Integer[ending.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingLong(daysLeftList::get));
        for (Integer i : order) out.add(ending.get(i));

        return out.size() > MAX_ROWS ? new ArrayList<>(out.subList(0, MAX_ROWS)) : out;
    }

    // ---------------------------------------------------------------- admin card

    private List<ActivityItem> recentActivity() {
        List<ActivityItem> out = new ArrayList<>();
        for (Object[] r : em.createQuery(
                        "select a.description, a.actorName, a.createdAt from ActivityLog a order by a.createdAt desc",
                        Object[].class)
                .setMaxResults(MAX_ROWS).getResultList()) {
            LocalDateTime at = (LocalDateTime) r[2];
            out.add(new ActivityItem((String) r[0], (String) r[1], at == null ? null : at.toInstant(ZoneOffset.UTC)));
        }
        return out;
    }
}