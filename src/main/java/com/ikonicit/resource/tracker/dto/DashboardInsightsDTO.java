package com.ikonicit.resource.tracker.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Extra dashboard cards. A section the signed-in role may not see is null (never an empty
 * list), so the frontend can tell "not allowed" from "nothing yet".
 */
@Data
@NoArgsConstructor
public class DashboardInsightsDTO {

    /** Admin, HR, Manager: JOB applications per day (employee referrals and vendors NOT included), last 30 days. */
    private List<DayCount> applicationsByDay;
    /** Admin, HR, Manager: where JOB applicants came from (employee referrals and vendors NOT included). */
    private List<SourceShare> sources;
    /** Admin, HR, Manager. */
    private Referrals referrals;
    /** Admin, HR. */
    private Vendors vendors;
    /** Admin, HR. */
    private List<OpeningAction> openingsNeedingAction;
    /** Admin only. */
    private List<ActivityItem> recentActivity;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DayCount {
        private String date;   // yyyy-MM-dd
        private long count;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceShare {
        private String source;
        private long count;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Referrals {
        private long referredThisMonth;
        private long inInterview;
        private List<SourceShare> topReferrers; // "source" holds the referrer's employee ID
    }

    /** Vendor candidates, counted on their own (never added to job applications or referrals). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Vendors {
        private long total;
        private Map<String, Long> byStatus;       // APPLIED, SHORTLISTED, INTERVIEW, SELECTED, REJECTED
        private long newThisWeek;
        private long awaitingReview;
        private String latestOpening;             // null when there are no vendor candidates
        private String latestStatus;
        private List<VendorLatest> latest;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VendorLatest {
        private Long id;
        private String name;
        private String openingName;
        private String status;
        private String vendorName;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OpeningAction {
        private Integer id;
        private String name;
        private String reason;          // e.g. "No applicants yet" / "Ends in 3 days, 0 selected"
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActivityItem {
        private String description;
        private String actorName;
        private Instant createdAt;
    }
}
