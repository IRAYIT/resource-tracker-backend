package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO;
import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO.BestMatch;
import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO.OpeningStat;
import com.ikonicit.resource.tracker.repository.CandidateRepository;
import com.ikonicit.resource.tracker.repository.OpeningsRepository;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ikonicit.resource.tracker.dto.OpeningDashboardDTO;
import com.ikonicit.resource.tracker.entity.Openings;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO.EndingSoon;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the dashboard with a handful of aggregate queries instead of
 * shipping whole tables to the browser. Role rules mirror what the
 * individual pages already enforce.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final List<String> STAGES =
            List.of("APPLIED", "SHORTLISTED", "INTERVIEW", "SELECTED", "REJECTED");

    private static final int ENDING_SOON_DAYS = 3;

    private final OpeningsRepository openingsRepository;
    private final CandidateRepository candidateRepository;
    private final ResourceRepository resourceRepository;

    @Transactional(readOnly = true)
    public DashboardSummaryDTO summary(AuthUser user) {
        DashboardSummaryDTO out = new DashboardSummaryDTO();

        // ---- openings ----
        long active = 0, other = 0;
        for (OpeningsRepository.StatusCount sc : openingsRepository.countByStatus()) {
            if ("ACTIVE".equals(sc.getStatus())) active += sc.getTotal();
            else other += sc.getTotal();
        }
        out.setOpenPositions(active);
        out.setClosedPositions(user.isStaff() ? other : 0);

        out.setTopOpenings(openingsRepository.findTopActive(5).stream()
                .map(t -> new OpeningStat(t.getId(), t.getName(), t.getLocation(),
                        t.getCandidateCount() == null ? 0 : t.getCandidateCount()))
                .toList());

        if (!user.isStaff()) {
            out.setApplicationsReceived(candidateRepository.countForActiveOpenings());
            out.setStages(Map.of());
            out.setLatestApplicants(List.of());
            out.setBestMatches(List.of());
            return out;
        }

        // ---- pipeline (staff only) ----
        Map<String, Long> stages = new LinkedHashMap<>();
        STAGES.forEach(s -> stages.put(s, 0L));
        long total = 0;
        for (CandidateRepository.StageCount sc : candidateRepository.countByStage()) {
            total += sc.getTotal();
            if (stages.containsKey(sc.getStatus())) stages.put(sc.getStatus(), sc.getTotal());
        }
        out.setStages(stages);
        out.setApplicationsReceived(total);
        out.setLatestApplicants(candidateRepository.findLatest(PageRequest.of(0, 5)));

        // ---- active openings ending within the next 3 days (staff only) ----
        LocalDate today = LocalDate.now();
        List<EndingSoon> endingSoon = new ArrayList<>();
        for (Openings o : openingsRepository.findByStatusOrderByIdDesc("ACTIVE")) {
            if (o.getEndDate() == null || o.getEndDate().isBlank()) continue;
            try {
                LocalDate end = LocalDate.parse(o.getEndDate().trim());
                long daysLeft = ChronoUnit.DAYS.between(today, end);
                if (daysLeft >= 0 && daysLeft <= ENDING_SOON_DAYS) {
                    endingSoon.add(new EndingSoon(o.getId(), o.getName(), o.getEndDate(), daysLeft));
                }
            } catch (DateTimeParseException ignored) {
                // bad or non-ISO date: skip this opening
            }
        }
        endingSoon.sort(Comparator.comparingLong(EndingSoon::getDaysLeft));
        out.setEndingSoon(endingSoon);

        // ---- best match per opening (all tied candidates), top 5 openings by score (staff only) ----
        Map<Integer, List<BestMatch>> byOpening = new LinkedHashMap<>();
        candidateRepository.findBestMatchPerOpening()
                .forEach(b -> byOpening.computeIfAbsent(b.getOpeningId(), k -> new ArrayList<>()).add(b));
        List<BestMatch> best = new ArrayList<>(byOpening.values().stream()
                .sorted(Comparator.comparing((List<BestMatch> g) -> g.get(0).getMatchPercentage()).reversed())
                .limit(5)
                .flatMap(List::stream)
                .toList());
// Always show at least 5 rows: top up with the next-highest matches not already listed.
        if (best.size() < 5) {
            java.util.Set<Long> seen = new java.util.HashSet<>();
            best.forEach(b -> seen.add(b.getId()));
            for (BestMatch b : candidateRepository.findTopMatches(PageRequest.of(0, 20))) {
                if (best.size() >= 5) break;
                if (seen.add(b.getId())) best.add(b);
            }
        }
        out.setBestMatches(best);

        // ---- team (staff only) ----
        out.setTeamMembers(user.isManager()
                ? resourceRepository.countTeamOfManager(user.id())
                : resourceRepository.countActiveNonAdmin(user.id()));
        return out;
    }

    @Transactional(readOnly = true)
    public OpeningDashboardDTO openingSummary(Integer openingId) {
        Openings o = openingsRepository.findById(openingId)
                .orElseThrow(() -> new ResourceNotFoundException("Opening Not Found"));

        OpeningDashboardDTO out = new OpeningDashboardDTO();
        out.setId(o.getId());
        out.setName(o.getName());
        out.setTechnology(o.getTechnology());
        out.setSkill(o.getSkill());
        out.setLocation(o.getLocation());
        out.setStatus(o.getStatus());
        out.setExperience(o.getExperience());
        out.setOpeningDate(o.getOpeningDate());
        out.setNumberOfPositions(o.getNumberOfPositions());
        out.setStartDate(o.getStartDate());
        out.setEndDate(o.getEndDate());
        out.setCreatedAt(o.getCreatedAt());
        if (o.getCreatedBy() != null) {
            out.setCreatedByName(o.getCreatedBy().getFirstName() + " " + o.getCreatedBy().getLastName());
        }

        // pipeline
        Map<String, Long> stages = new LinkedHashMap<>();
        STAGES.forEach(s -> stages.put(s, 0L));
        long total = 0;
        for (CandidateRepository.StageCount sc : candidateRepository.countByStageForOpening(openingId)) {
            total += sc.getTotal();
            if (stages.containsKey(sc.getStatus())) stages.put(sc.getStatus(), sc.getTotal());
        }
        out.setStages(stages);
        out.setTotalApplications(total);
        out.setPositionsFilled(stages.get("SELECTED"));

        // sources, biggest first
        Map<String, Long> sources = new LinkedHashMap<>();
        candidateRepository.countBySourceForOpening(openingId).stream()
                .sorted(Comparator.comparing(CandidateRepository.StageCount::getTotal).reversed())
                .forEach(sc -> sources.merge(
                        sc.getStatus() == null || sc.getStatus().isBlank() ? "Unknown" : sc.getStatus(),
                        sc.getTotal(), Long::sum));
        out.setSources(sources);

        // averages
        Double avgMatch = candidateRepository.avgMatchForOpening(openingId);
        out.setAverageMatch(avgMatch == null ? null : Math.round(avgMatch * 10) / 10.0);
        Double avgRating = candidateRepository.avgRatingForOpening(openingId);
        out.setAverageRating(avgRating == null ? null : Math.round(avgRating * 10) / 10.0);
        out.setRatedCount(candidateRepository.countRatedForOpening(openingId));

        // lists
        out.setTopMatches(candidateRepository.findTopMatchesForOpening(openingId, PageRequest.of(0, 5)));
        out.setLatestApplicants(candidateRepository.findLatestForOpening(openingId, PageRequest.of(0, 5)));
        return out;
    }
}