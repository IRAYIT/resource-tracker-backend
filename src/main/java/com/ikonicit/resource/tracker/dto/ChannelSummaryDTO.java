package com.ikonicit.resource.tracker.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Numbers for ONE candidate channel. total = sum(byStage) + otherStatus, always: every candidate of
 * the channel is in exactly one bucket, so the count and the list behind it can never disagree.
 */
@Data
@NoArgsConstructor
public class ChannelSummaryDTO {
    private String channel;                 // job-applications | employee-referrals | vendor-candidates
    private String label;
    private long total;
    private Map<String, Long> byStage;      // APPLIED, SHORTLISTED, INTERVIEW, SELECTED, REJECTED
    private long otherStatus;               // candidates whose status is none of the five (normally 0)
    private long awaitingReview;            // = byStage.APPLIED
    private long newThisWeek;
    private List<ChannelPersonDTO> latest;  // newest 5
    private Instant generatedAt;
}
