package com.ikonicit.resource.tracker.dto;

import java.time.LocalDateTime;

/** What the Vendors list sends to the screen (no resume bytes). */
public record VendorCandidateDTO(
        Long id,
        String vendorName,
        String vendorOrganization,
        String vendorEmail,
        Integer openingId,
        String openingName,
        String firstName,
        String lastName,
        String email,
        String phone,
        String alternatePhone,
        String location,
        String visaStatus,
        Integer experience,
        String salaryCurrency,
        String currentSalary,
        String expectedSalary,
        Integer noticePeriod,
        String employmentType,
        String skills,
        String languagesKnown,
        String applicationStatus,
        String cvName,
        LocalDateTime createdAt
) {
}