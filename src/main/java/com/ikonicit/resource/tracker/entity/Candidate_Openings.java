package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import java.time.LocalDateTime;

@Entity
@Table(name = "candidate_Openings")
@Data
@SQLDelete(sql = "UPDATE candidate_Openings SET is_deleted = true, deleted_at = now() WHERE id = ?")
@SQLRestriction("is_deleted = false")
public class Candidate_Openings {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String firstName;

    private String lastName;

    private String email;

    private String phone;

    private String location;

    private Integer experience;

    @Column(name = "current_salary_currency")
    private String currentSalaryCurrency;

    @Column(name = "current_salary")
    private String currentSalary;

    @Column(name = "expected_salary_currency")
    private String expectedSalaryCurrency;

    private String expectedSalary;

    private LocalDateTime createdAt;

    @Column(name = "skills", columnDefinition = "TEXT")
    private String skills;

    @Column(name = "languages_known")
    private String languagesKnown;

    @Column(name = "notice_period")
    private Integer noticePeriod;

    @Column(name = "visa_status")
    private String visaStatus;

    @Column(name = "application_status")
    private String applicationStatus;

    @ManyToOne
    @JoinColumn(name = "opening_id")
    private Openings opening;

    @Column(name = "match_percentage")
    private Double matchPercentage;

    @Column(name = "matched_skills", columnDefinition = "TEXT")
    private String matchedSkills;

    private String employmentType;

    private String source;

    /** Employee ID of the referrer. Only filled when source is "Referral". */
    @Column(name = "referral_employee_id", length = 30)
    private String referralEmployeeId;

    /**
     * Candidate's consent to keep their CV in the database for future openings.
     * <ul>
     *   <li>{@code true}  – CV is retained indefinitely for talent pipeline use.</li>
     *   <li>{@code false} – CV bytes are wiped from {@link CandidateAttachments}
     *       once the linked job opening is closed.</li>
     *   <li>{@code null}  – Not yet answered (treated the same as {@code false}
     *       by the cleanup scheduler).</li>
     * </ul>
     */
    @Column(name = "retain_cv_for_future", nullable = true)
    private Boolean retainCvForFuture;

    @Column(name = "recruiter_note", columnDefinition = "TEXT")
    private String recruiterNote;

    @Column(name = "rating")
    private Integer rating;   // 1-5, null = not rated

    /**
     * Soft-delete flag. When true, this record is excluded from all normal
     * Hibernate queries via the class-level @SQLRestriction above.
     */
    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    /**
     * Timestamp of when this record was soft-deleted. Null while active.
     */
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @OneToOne(mappedBy = "candidateOpenings", fetch = FetchType.LAZY)
    private CandidateAttachments attachments;
}