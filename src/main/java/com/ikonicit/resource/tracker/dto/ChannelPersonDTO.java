package com.ikonicit.resource.tracker.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** One candidate row, light enough for dashboard lists. Same shape for all three channels. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChannelPersonDTO {
    private Long id;
    private String firstName;
    private String lastName;
    private String email;
    private String status;          // APPLIED, SHORTLISTED, INTERVIEW, SELECTED, REJECTED
    private LocalDateTime createdAt;
    private Integer openingId;
    private String openingName;
    /** Job applications: where they applied from. Referrals: referrer's employee ID. Vendors: vendor name. */
    private String via;
}
