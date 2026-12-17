package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.UserOverviewDTO;
import com.ikonicit.resource.tracker.dto.UserOverviewDTO.OpeningRow;
import com.ikonicit.resource.tracker.dto.UserOverviewDTO.PersonRow;
import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.repository.CandidateRepository;
import com.ikonicit.resource.tracker.repository.OpeningsRepository;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Builds the user report: profile, who reports to the user, and the openings
 * and applications of the user inside the chosen period (week, month, year, custom range
 * or all time).
 */
@Service
@RequiredArgsConstructor
public class UserOverviewService {

    private static final List<String> STAGES =
            List.of("APPLIED", "SHORTLISTED", "INTERVIEW", "SELECTED", "REJECTED");

    private final ResourceRepository resourceRepository;
    private final OpeningsRepository openingsRepository;
    private final CandidateRepository candidateRepository;

    /**
     * @param from first day of the period (inclusive), or null for all time
     * @param to   last day of the period (inclusive), or null for all time
     */
    @Transactional(readOnly = true)
    public UserOverviewDTO overview(Integer userId, LocalDate from, LocalDate to, AuthUser me) {

        if ((from == null) != (to == null)) {
            throw new BadRequestException("Send both from and to, or neither for all time");
        }
        if (from != null && to.isBefore(from)) {
            throw new BadRequestException("To date cannot be before from date");
        }

        Resource u = resourceRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User Not Found"));

        // Admin / HR: anyone. Manager: themselves and their own team only.
        if (me.isManager()) {
            boolean self = Objects.equals(me.id(), userId);
            boolean inTeam = u.getManager() != null && Objects.equals(u.getManager().getId(), me.id());
            if (!self && !inTeam) {
                throw new AccessDeniedException("Access denied");
            }
        }

        UserOverviewDTO out = new UserOverviewDTO();
        out.setId(u.getId());
        out.setFirstName(u.getFirstName());
        out.setLastName(u.getLastName());
        out.setEmail(u.getEmail());
        out.setPhone(u.getPhone());
        out.setTechnology(u.getTechnology());
        out.setSkill(u.getSkill());
        out.setExperience(u.getExperience());
        out.setEmploymentType(u.getEmploymentType());
        out.setStatus(u.getStatus());
        out.setStartDate(u.getStartDate());
        out.setEndDate(u.getEndDate());
        if (u.getPermission() != null) {
            out.setRole(u.getPermission().getPermissionName());
        }
        if (u.getManager() != null) {
            out.setManagerId(u.getManager().getId());
            out.setManagerName(u.getManager().getFirstName() + " " + u.getManager().getLastName());
        }

        // ---- people reporting to this user (always the current list) ----
        List<Resource> reports = resourceRepository.findAllByManagerIdOrderByIdDesc(userId);
        out.setDirectReports(reports.stream()
                .map(r -> new PersonRow(r.getId(), r.getFirstName(), r.getLastName(),
                        r.getTechnology(), r.getStatus()))
                .toList());
        out.setNewTeamMembers(reports.stream()
                .filter(r -> from != null && within(r.getStartDate(), from, to))
                .count());

        // ---- openings created in the period, with applicant counts ----
        Map<Integer, Long> counts = new HashMap<>();
        candidateRepository.countGroupedByOpening()
                .forEach(c -> counts.put(c.getOpeningId(), c.getTotal()));
        out.setOpenings(openingsRepository.findByCreatedBy_IdOrderByIdDesc(userId).stream()
                .filter(o -> !"TERMINATED".equalsIgnoreCase(o.getStatus()))
                .filter(o -> within(o.getCreatedAt(), from, to))
                .map(o -> new OpeningRow(o.getId(), o.getName(), o.getStatus(), o.getLocation(),
                        o.getNumberOfPositions(), counts.getOrDefault(o.getId(), 0L), o.getCreatedAt()))
                .toList());

        // ---- applications that arrived in the period on the user's openings ----
        LocalDateTime fromTs = from == null ? LocalDateTime.of(1970, 1, 1, 0, 0) : from.atStartOfDay();
        LocalDateTime toTs = to == null ? LocalDateTime.of(3000, 1, 1, 0, 0) : to.plusDays(1).atStartOfDay();
        Map<String, Long> stages = new LinkedHashMap<>();
        STAGES.forEach(s -> stages.put(s, 0L));
        long received = 0;
        for (CandidateRepository.StageCount sc
                : candidateRepository.countByStageForOpeningsOfUser(userId, fromTs, toTs)) {
            received += sc.getTotal();
            if (stages.containsKey(sc.getStatus())) stages.put(sc.getStatus(), sc.getTotal());
        }
        out.setApplicationsReceived(received);
        out.setApplicationStages(stages);
        out.setSelectedCount(stages.get("SELECTED"));

        return out;
    }

    // ---------------- period helpers (from/to null = all time) ----------------

    private static LocalDate toLocal(Date d) {
        // new Date(...) first: Hibernate can hand back java.sql.Date, whose toInstant() throws
        return d == null ? null : new Date(d.getTime()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** The date falls inside the period. */
    private static boolean within(Date d, LocalDate from, LocalDate to) {
        if (from == null || to == null) return true;
        LocalDate x = toLocal(d);
        return x != null && !x.isBefore(from) && !x.isAfter(to);
    }
}