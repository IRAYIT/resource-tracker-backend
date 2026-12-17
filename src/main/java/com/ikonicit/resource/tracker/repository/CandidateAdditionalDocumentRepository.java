package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.CandidateAdditionalDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CandidateAdditionalDocumentRepository extends JpaRepository<CandidateAdditionalDocument, Long> {

    List<CandidateAdditionalDocument> findByCandidateId(Long candidateId);
}