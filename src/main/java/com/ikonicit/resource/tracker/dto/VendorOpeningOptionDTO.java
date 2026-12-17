package com.ikonicit.resource.tracker.dto;

/** One entry of the opening dropdown on the public vendor form. Nothing else about an opening is exposed. */
public record VendorOpeningOptionDTO(Integer id, String name, String location) {
}