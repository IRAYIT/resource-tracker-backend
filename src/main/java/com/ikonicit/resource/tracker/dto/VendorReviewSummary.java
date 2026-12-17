package com.ikonicit.resource.tracker.dto;

import java.time.LocalDateTime;

/** How many reviews were sent to the vendor for one vendor candidate, and when the last one went out. */
public record VendorReviewSummary(Long vendorCandidateId, Long reviewCount, LocalDateTime lastSentAt) {
}