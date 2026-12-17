package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.VendorCandidate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface VendorCandidateRepository extends JpaRepository<VendorCandidate, Long> {

    /** Same candidate cannot be submitted twice for an opening (deleted ones do not count). */
    @Query("SELECT COUNT(v) > 0 FROM VendorCandidate v WHERE LOWER(v.email) = LOWER(:email) " +
            "AND v.opening.id = :openingId AND COALESCE(v.deleted, false) = false")
    boolean existsActive(@Param("email") String email, @Param("openingId") Integer openingId);

    /** Selects everything except the resume bytes, so the lists stay light. */
    String ROW_SELECT = "SELECT v.id AS id, v.vendorName AS vendorName, v.vendorOrganization AS vendorOrganization, " +
            "v.vendorEmail AS vendorEmail, o.id AS openingId, o.name AS openingName, " +
            "v.firstName AS firstName, v.lastName AS lastName, v.email AS email, v.phone AS phone, " +
            "v.alternatePhone AS alternatePhone, v.location AS location, v.visaStatus AS visaStatus, " +
            "v.experience AS experience, v.salaryCurrency AS salaryCurrency, v.currentSalary AS currentSalary, " +
            "v.expectedSalary AS expectedSalary, v.noticePeriod AS noticePeriod, " +
            "v.employmentType AS employmentType, v.skills AS skills, v.languagesKnown AS languagesKnown, " +
            "v.applicationStatus AS applicationStatus, v.cvName AS cvName, v.createdAt AS createdAt " +
            "FROM VendorCandidate v LEFT JOIN v.opening o ";

    @Query(ROW_SELECT + "WHERE COALESCE(v.deleted, false) = false ORDER BY v.id DESC")
    List<VendorCandidateRow> findAllRows();

    @Query(ROW_SELECT + "WHERE v.deleted = true ORDER BY v.deletedAt DESC")
    List<VendorCandidateRow> findDeletedRows();

    /** One row by id (active or deleted), used by the View page. */
    @Query(ROW_SELECT + "WHERE v.id = :id")
    java.util.Optional<VendorCandidateRow> findRowById(@Param("id") Long id);

    interface VendorCandidateRow {
        Long getId();
        String getVendorName();
        String getVendorOrganization();
        String getVendorEmail();
        Integer getOpeningId();
        String getOpeningName();
        String getFirstName();
        String getLastName();
        String getEmail();
        String getPhone();
        String getAlternatePhone();
        String getLocation();
        String getVisaStatus();
        Integer getExperience();
        String getSalaryCurrency();
        String getCurrentSalary();
        String getExpectedSalary();
        Integer getNoticePeriod();
        String getEmploymentType();
        String getSkills();
        String getLanguagesKnown();
        String getApplicationStatus();
        String getCvName();
        LocalDateTime getCreatedAt();
    }
}