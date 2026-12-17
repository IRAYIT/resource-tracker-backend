package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A candidate submitted by an outside vendor through the public vendor form.
 * Kept in its own table, completely separate from Candidate_Openings, so
 * vendor candidates never show up in Job Applied Candidates or Employee Referrals.
 */
@Entity
@Table(name = "vendor_candidates")
@Getter
@Setter
public class VendorCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ---- vendor details ----
    @Column(name = "vendor_name")
    private String vendorName;

    @Column(name = "vendor_organization")
    private String vendorOrganization;

    @Column(name = "vendor_email")
    private String vendorEmail;

    // ---- opening picked from the active-openings dropdown ----
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "opening_id")
    private Openings opening;

    // ---- candidate details ----
    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    private String email;

    private String phone;

    @Column(name = "alternate_phone")
    private String alternatePhone;

    private String location;

    @Column(name = "visa_status")
    private String visaStatus;

    private Integer experience;

    @Column(name = "salary_currency")
    private String salaryCurrency;

    @Column(name = "current_salary")
    private String currentSalary;

    @Column(name = "expected_salary")
    private String expectedSalary;

    @Column(name = "notice_period")
    private Integer noticePeriod;

    @Column(name = "employment_type")
    private String employmentType;

    @Column(name = "skills", columnDefinition = "TEXT")
    private String skills;

    @Column(name = "languages_known", columnDefinition = "TEXT")
    private String languagesKnown;

    // ---- resume only (no cover letter / additional documents for vendors) ----
    @Column(name = "cv", columnDefinition = "bytea")
    private byte[] cv;

    @Column(name = "cv_name")
    private String cvName;

    @Column(name = "cv_type")
    private String cvType;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    // ---- same stages as Job Applied Candidates ----
    @Column(name = "application_status", columnDefinition = "varchar(255) default 'APPLIED'")
    private String applicationStatus = "APPLIED";

    // ---- soft delete (Admin can delete / restore), same idea as Candidate_Openings ----
    @Column(name = "is_deleted", columnDefinition = "boolean default false")
    private Boolean deleted = false;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}