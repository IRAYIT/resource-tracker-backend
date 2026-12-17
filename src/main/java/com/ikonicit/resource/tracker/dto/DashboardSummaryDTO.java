package com.ikonicit.resource.tracker.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Everything the dashboard needs in one small payload (a few hundred bytes
 * instead of the full candidate / resource / opening lists).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DashboardSummaryDTO {

    private long openPositions;
    private long closedPositions;          // admin only, 0 for everyone else
    private long applicationsReceived;
    private long teamMembers;              // staff only
    private Map<String, Long> stages;      // APPLIED -> n ... (staff only)
    private List<OpeningStat> topOpenings;
    private List<LatestApplicant> latestApplicants; // staff only
    private List<BestMatch> bestMatches;            // staff only
    private List<EndingSoon> endingSoon = new java.util.ArrayList<>(); // staff only

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OpeningStat {
        private Integer id;
        private String name;
        private String location;
        private long candidateCount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LatestApplicant {
        private Long id;
        private String firstName;
        private String lastName;
        private String email;
        private String applicationStatus;
        private Integer openingId;
        private String openingName;
    }

    /** Highest match-score candidate of an opening (score is 0-100). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BestMatch {
        private Long id;
        private String firstName;
        private String lastName;
        private String applicationStatus;
        private Double matchPercentage;
        private Integer openingId;
        private String openingName;
    }

    /** Active opening whose end date is within the next few days. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EndingSoon {
        private Integer id;
        private String name;
        private String endDate;
        private long daysLeft;
    }
}