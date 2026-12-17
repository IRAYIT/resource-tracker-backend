package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A review that staff emailed to a vendor about one of their candidates. */
@Entity
@Table(name = "vendor_reviews",
        indexes = @Index(name = "idx_vendor_reviews_candidate", columnList = "vendor_candidate_id"))
@Getter
@Setter
public class VendorReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vendor_candidate_id", nullable = false)
    private Long vendorCandidateId;

    @Column(name = "review", nullable = false, length = 2000)
    private String review;

    @Column(name = "sent_to")
    private String sentTo;

    @Column(name = "sent_by_name")
    private String sentByName;

    @Column(name = "sent_by_email")
    private String sentByEmail;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;
}