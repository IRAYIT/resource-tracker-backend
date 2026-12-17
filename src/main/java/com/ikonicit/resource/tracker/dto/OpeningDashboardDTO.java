package com.ikonicit.resource.tracker.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Everything the single-opening dashboard needs in one payload.
 * Staff only (see SecurityConfig).
 */
@Data
@NoArgsConstructor
public class OpeningDashboardDTO {

    // ---- the opening itself ----
    private Integer id;
    private String name;
    private String technology;
    private String skill;
    private String location;
    private String status;
    private BigDecimal experience;
    private String openingDate;
    private Integer numberOfPositions;
    private String startDate;
    private String endDate;
    private String createdByName;
    private Date createdAt;

    // ---- numbers ----
    private long totalApplications;
    private long positionsFilled;            // candidates in SELECTED
    private Map<String, Long> stages;        // APPLIED -> n ...
    private Map<String, Long> sources;       // LinkedIn -> n ...
    private Double averageMatch;             // 0-100, null when nobody has a score
    private Double averageRating;            // 1-5, null when nobody is rated
    private long ratedCount;

    // ---- lists ----
    private List<CandidateRow> topMatches;
    private List<CandidateRow> latestApplicants;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CandidateRow {
        private Long id;
        private String firstName;
        private String lastName;
        private String applicationStatus;
        private Double matchPercentage;
        private Integer rating;
        private LocalDateTime createdAt;
    }
}