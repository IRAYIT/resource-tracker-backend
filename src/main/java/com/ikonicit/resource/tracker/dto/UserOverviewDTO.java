package com.ikonicit.resource.tracker.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * User report (Manage Users -> click a name).
 * The profile and "reports to" list are always current; everything else is
 * limited to the period the caller asked for (or all time when no period is given).
 * Staff only; a manager can only open themselves and their own team.
 */
@Data
@NoArgsConstructor
public class UserOverviewDTO {

    // ---- profile (not period based) ----
    private Integer id;
    private String firstName;
    private String lastName;
    private String email;
    private String phone;
    private String role;
    private String technology;
    private String skill;
    private BigDecimal experience;
    private String employmentType;
    private String status;
    private Date startDate;
    private Date endDate;
    private Integer managerId;
    private String managerName;

    // ---- people reporting to this user (current list) ----
    private List<PersonRow> directReports;
    private long newTeamMembers;             // reports who joined inside the period

    // ---- period based ----
    private List<OpeningRow> openings;       // openings the user created in the period
    private long applicationsReceived;       // applications that arrived in the period on the user's openings
    private Map<String, Long> applicationStages;   // APPLIED -> n ...
    private long selectedCount;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PersonRow {
        private Integer id;
        private String firstName;
        private String lastName;
        private String technology;
        private String status;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OpeningRow {
        private Integer id;
        private String name;
        private String status;
        private String location;
        private Integer numberOfPositions;
        private long candidateCount;         // all applications on that opening
        private Date createdAt;
    }
}