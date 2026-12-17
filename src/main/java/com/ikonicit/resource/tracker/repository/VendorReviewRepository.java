package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.VendorReview;
import org.springframework.data.jpa.repository.JpaRepository;
import com.ikonicit.resource.tracker.dto.VendorReviewSummary;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface VendorReviewRepository extends JpaRepository<VendorReview, Long> {
    List<VendorReview> findByVendorCandidateIdOrderBySentAtDesc(Long vendorCandidateId);

    @Query("SELECT new com.ikonicit.resource.tracker.dto.VendorReviewSummary(" +
            "r.vendorCandidateId, COUNT(r), MAX(r.sentAt)) " +
            "FROM VendorReview r GROUP BY r.vendorCandidateId")
    List<VendorReviewSummary> summarize();
}