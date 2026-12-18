package com.ikonicit.resource.tracker.dto;

import java.util.List;

/**
 * Response of POST /api/v1/search/suggest: a few top hits per group.
 * Groups the signed-in role may not search are returned empty.
 */
public record SearchSuggestionsDTO(
        List<CandidateHit> candidates,
        List<OpeningHit> openings,
        List<UserHit> users,
        List<VendorHit> vendorCandidates) {

    public record CandidateHit(Long id, String firstName, String lastName, String email,
                               String status, Integer openingId, String openingName,
                               Double matchPercentage) {
    }

    public record OpeningHit(Integer id, String name, String location, String status, Long applied) {
    }

    public record UserHit(Integer id, String firstName, String lastName, String email,
                          String skill, String status, String role) {
    }

    public record VendorHit(Long id, String firstName, String lastName, String email,
                            String status, String vendorOrganization, String openingName) {
    }

    public static SearchSuggestionsDTO empty() {
        return new SearchSuggestionsDTO(List.of(), List.of(), List.of(), List.of());
    }
}