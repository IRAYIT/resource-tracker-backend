package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.dto.CandidateDTO;
import com.ikonicit.resource.tracker.entity.Candidate_Openings;
import jakarta.transaction.Transactional;
import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.ikonicit.resource.tracker.dto.OpeningDashboardDTO;
import java.util.Optional;
import java.time.LocalDateTime;

import java.util.List;

@Repository
public interface CandidateRepository extends JpaRepository<Candidate_Openings, Long> {

    boolean existsByEmailAndOpeningId(String email, Integer openingId);

    @Query("SELECT new com.ikonicit.resource.tracker.dto.CandidateDTO(" +
            "c.id, " +
            "c.firstName, " +
            "c.lastName, " +
            "c.email, " +
            "c.phone, " +
            "c.experience, " +

            "c.currentSalaryCurrency, " +
            "c.currentSalary, " +

            "c.expectedSalaryCurrency, " +
            "c.expectedSalary, " +

            "c.location, " +
            "c.skills, " +
            "c.languagesKnown, " +
            "c.noticePeriod, " +
            "c.visaStatus, " +

            "null, " +   // cv
            "null, " +   // coverLetter
            "null, " +   // additionalDocuments

            "a.cvName, " +
            "a.cvType, " +
            "a.coverLetterName, " +
            "a.coverLetterType, " +
            "a.additionalDocumentName, " +
            "a.additionalDocumentType, " +

            "c.applicationStatus, " +
            "c.source, " +
            "c.employmentType, " +
            "c.retainCvForFuture, " +
            "c.recruiterNote, " +
            "c.rating, " +
            "c.referralEmployeeId, " +
            "o.name " +
            ") " +
            "FROM Candidate_Openings c " +
            "LEFT JOIN c.attachments a " +
            "LEFT JOIN c.opening o " +
            "WHERE c.source IS NULL OR LOWER(c.source) <> 'referral' " +
            "ORDER BY c.firstName ASC")
    List<CandidateDTO> getAllCandidatesWithAttachments();

    List<Candidate_Openings> findBySourceIgnoreCaseOrderByFirstNameAsc(String source);

    @Query(value = "SELECT * FROM candidate_Openings WHERE id = :id AND is_deleted = true", nativeQuery = true)
    Optional<Candidate_Openings> findDeletedCandidateById(@Param("id") Long id);

    @Query("SELECT COUNT(c) FROM Candidate_Openings c WHERE c.opening.id = :openingId")
    Long countByOpeningId(@Param("openingId") Integer openingId);

    List<Candidate_Openings> findByOpening_Id(Integer openingId);

    @Modifying
    @Transactional
    @Query(value = "UPDATE candidate_Openings SET is_deleted = false, deleted_at = null " +
            "WHERE id = :id AND is_deleted = true", nativeQuery = true)
    int restoreById(@Param("id") Long id);

    // --- Repository ---
    @Query(value = "SELECT * FROM candidate_Openings WHERE is_deleted = true", nativeQuery = true)
    List<Candidate_Openings> findAllDeleted();

    // ---------------- dashboard / bulk-count queries ----------------

    /** Row count per pipeline stage in ONE query. */
    @Query("SELECT c.applicationStatus AS status, COUNT(c) AS total " +
            "FROM Candidate_Openings c GROUP BY c.applicationStatus")
    List<StageCount> countByStage();

    /** Applications per opening in ONE query (replaces a COUNT per opening). */
    @Query("SELECT c.opening.id AS openingId, COUNT(c) AS total " +
            "FROM Candidate_Openings c WHERE c.opening IS NOT NULL GROUP BY c.opening.id")
    List<OpeningCount> countGroupedByOpening();

    /** Applications received across ACTIVE openings (what non-staff see). */
    @Query("SELECT COUNT(c) FROM Candidate_Openings c WHERE c.opening.status = 'ACTIVE'")
    long countForActiveOpenings();

    /** Newest applicants; pass PageRequest.of(0, 5). */
    @Query("SELECT new com.ikonicit.resource.tracker.dto.DashboardSummaryDTO$LatestApplicant(" +
            "c.id, c.firstName, c.lastName, c.email, c.applicationStatus, o.id, o.name) " +
            "FROM Candidate_Openings c JOIN c.opening o WHERE o.status = 'ACTIVE' ORDER BY c.id DESC")
    List<DashboardSummaryDTO.LatestApplicant> findLatest(Pageable pageable);

    /**
     * Best-scoring candidate(s) of every ACTIVE opening (rejected ones ignored).
     * Ties can return more than one row per opening; the service keeps one.
     */
    @Query("SELECT new com.ikonicit.resource.tracker.dto.DashboardSummaryDTO$BestMatch(" +
            "c.id, c.firstName, c.lastName, c.applicationStatus, c.matchPercentage, o.id, o.name) " +
            "FROM Candidate_Openings c JOIN c.opening o " +
            "WHERE o.status = 'ACTIVE' AND c.matchPercentage > 0 " +
            "AND (c.applicationStatus IS NULL OR c.applicationStatus <> 'REJECTED') " +
            "AND c.matchPercentage = (SELECT MAX(c2.matchPercentage) FROM Candidate_Openings c2 " +
            "WHERE c2.opening = c.opening AND (c2.applicationStatus IS NULL OR c2.applicationStatus <> 'REJECTED'))")
    List<DashboardSummaryDTO.BestMatch> findBestMatchPerOpening();

    /** Highest match scores across ACTIVE openings (rejected ignored); used to top the list up to 5 rows. */
    @Query("SELECT new com.ikonicit.resource.tracker.dto.DashboardSummaryDTO$BestMatch(" +
            "c.id, c.firstName, c.lastName, c.applicationStatus, c.matchPercentage, o.id, o.name) " +
            "FROM Candidate_Openings c JOIN c.opening o " +
            "WHERE o.status = 'ACTIVE' AND c.matchPercentage > 0 " +
            "AND (c.applicationStatus IS NULL OR c.applicationStatus <> 'REJECTED') " +
            "ORDER BY c.matchPercentage DESC, c.id DESC")
    List<DashboardSummaryDTO.BestMatch> findTopMatches(Pageable pageable);

    // ---------------- single-opening dashboard ----------------

    @Query("SELECT c.applicationStatus AS status, COUNT(c) AS total " +
            "FROM Candidate_Openings c WHERE c.opening.id = :openingId GROUP BY c.applicationStatus")
    List<StageCount> countByStageForOpening(@Param("openingId") Integer openingId);

    /** Same shape as StageCount: "status" holds the source name here. */
    @Query("SELECT c.source AS status, COUNT(c) AS total " +
            "FROM Candidate_Openings c WHERE c.opening.id = :openingId GROUP BY c.source")
    List<StageCount> countBySourceForOpening(@Param("openingId") Integer openingId);

    @Query("SELECT AVG(c.matchPercentage) FROM Candidate_Openings c " +
            "WHERE c.opening.id = :openingId AND c.matchPercentage > 0")
    Double avgMatchForOpening(@Param("openingId") Integer openingId);

    @Query("SELECT AVG(c.rating) FROM Candidate_Openings c " +
            "WHERE c.opening.id = :openingId AND c.rating IS NOT NULL")
    Double avgRatingForOpening(@Param("openingId") Integer openingId);

    @Query("SELECT COUNT(c) FROM Candidate_Openings c " +
            "WHERE c.opening.id = :openingId AND c.rating IS NOT NULL")
    long countRatedForOpening(@Param("openingId") Integer openingId);

    @Query("SELECT new com.ikonicit.resource.tracker.dto.OpeningDashboardDTO$CandidateRow(" +
            "c.id, c.firstName, c.lastName, c.applicationStatus, c.matchPercentage, c.rating, c.createdAt) " +
            "FROM Candidate_Openings c WHERE c.opening.id = :openingId " +
            "AND c.matchPercentage > 0 AND (c.applicationStatus IS NULL OR c.applicationStatus <> 'REJECTED') " +
            "ORDER BY c.matchPercentage DESC, c.id DESC")
    List<OpeningDashboardDTO.CandidateRow> findTopMatchesForOpening(
            @Param("openingId") Integer openingId, Pageable pageable);

    @Query("SELECT new com.ikonicit.resource.tracker.dto.OpeningDashboardDTO$CandidateRow(" +
            "c.id, c.firstName, c.lastName, c.applicationStatus, c.matchPercentage, c.rating, c.createdAt) " +
            "FROM Candidate_Openings c WHERE c.opening.id = :openingId ORDER BY c.id DESC")
    List<OpeningDashboardDTO.CandidateRow> findLatestForOpening(
            @Param("openingId") Integer openingId, Pageable pageable);

    // ---------------- user report ----------------

    @Query("SELECT c.applicationStatus AS status, COUNT(c) AS total " +
            "FROM Candidate_Openings c " +
            "WHERE c.opening.createdBy.id = :userId AND c.createdAt >= :from AND c.createdAt < :to " +
            "GROUP BY c.applicationStatus")
    List<StageCount> countByStageForOpeningsOfUser(@Param("userId") Integer userId,
                                                   @Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);

    interface StageCount {
        String getStatus();
        Long getTotal();
    }

    interface OpeningCount {
        Integer getOpeningId();
        Long getTotal();
    }
}