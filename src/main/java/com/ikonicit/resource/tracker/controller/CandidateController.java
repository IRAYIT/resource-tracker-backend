package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.CandidateDTO;
import com.ikonicit.resource.tracker.dto.DeletedCandidateDto;
import com.ikonicit.resource.tracker.entity.Candidate_Openings;
import com.ikonicit.resource.tracker.service.CandidateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.ikonicit.resource.tracker.exception.TooManyRequestsException;
import com.ikonicit.resource.tracker.security.AttemptLimiter;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.util.List;

@CrossOrigin(origins = "*", allowedHeaders = "*")
@RestController
    @RequestMapping("/api/public/apply")
    public class CandidateController {

        @Autowired
        private AttemptLimiter limiter;

        @Autowired
        private CandidateService candidateService;

    @PostMapping(value = "/{publicUrlKey}", consumes = "multipart/form-data")
    public ResponseEntity<String> applyForJob(

            @PathVariable String publicUrlKey,

            @RequestParam("payload") String payload,

            @RequestParam("cv") MultipartFile cv,

            @RequestParam(value = "coverLetter", required = false) MultipartFile coverLetter,

            @RequestParam(value = "additionalDocuments", required = false) List<MultipartFile> additionalDocuments,

            HttpServletRequest request

    ) throws IOException {

        if (!limiter.tryAcquire("apply:ip:" + request.getRemoteAddr(), 20, AttemptLimiter.HOUR)) {
            throw new TooManyRequestsException("Too many applications from this network. Please try again later.");
        }

        candidateService.applyForJob(publicUrlKey, payload, cv, coverLetter, additionalDocuments);

        return ResponseEntity.ok("Application submitted successfully");
    }
    @GetMapping("/get/{candidateId}")
    public ResponseEntity<CandidateDTO> getCandidate(@PathVariable Long candidateId) {
        CandidateDTO candidate = candidateService.getCandidate(candidateId);
        return ResponseEntity.ok(candidate);
    }

    @GetMapping("/deleted/{candidateId}")
    public ResponseEntity<CandidateDTO> getDeletedCandidate(
            @PathVariable Long candidateId) {

        CandidateDTO candidate = candidateService.getDeletedCandidate(candidateId);

        return ResponseEntity.ok(candidate);
    }

    @PutMapping(value = "/update/{candidateId}", consumes = "multipart/form-data")
    public ResponseEntity<CandidateDTO> updateCandidate(

            @PathVariable Long candidateId,

            @RequestParam("payload") String payload,

            @RequestParam(value = "resume", required = false) MultipartFile resume,

            @RequestParam(value = "coverLetter", required = false) MultipartFile coverLetter,

            @RequestParam(value = "additionalDocuments", required = false) MultipartFile additionalDocuments
    ) {

        CandidateDTO updatedCandidate = candidateService.updateCandidate(
                candidateId,
                payload,
                resume,
                coverLetter,
                additionalDocuments
        );

        return ResponseEntity.ok(updatedCandidate);
    }

    @GetMapping("/resume/{candidateId}")
    public ResponseEntity<byte[]> getResume(@PathVariable Long candidateId) {
        return candidateService.getCv(candidateId);
    }

    @GetMapping("/cover-letter/{candidateId}")
    public ResponseEntity<byte[]> getCoverLetter(@PathVariable Long candidateId) {
        return candidateService.getCoverLetter(candidateId);
    }

    @GetMapping("/additional-documents/{candidateId}")
    public ResponseEntity<byte[]> getAdditionalDocuments(@PathVariable Long candidateId) {
        return candidateService.getAdditionalDocuments(candidateId);
    }

    @PutMapping("/status/{candidateId}")
    public ResponseEntity<String> updateStatus(
            @PathVariable Long candidateId,
            @RequestBody CandidateDTO candidateDTO) {

        candidateService.updateCandidateStatus(candidateId, candidateDTO.getApplicationStatus());

        return ResponseEntity.ok("Status updated successfully");
    }
    @PutMapping("/review/{candidateId}")
    public ResponseEntity<String> saveReview(
            @PathVariable Long candidateId,
            @RequestBody CandidateDTO candidateDTO) {

        candidateService.saveReview(candidateId, candidateDTO.getRating(), candidateDTO.getRecruiterNote());

        return ResponseEntity.ok("Review saved successfully");
    }

    @GetMapping("/track")
    public ResponseEntity<?> getCandidateStatus(@RequestParam String token) {

        return ResponseEntity.ok(candidateService.getCandidateStatusByToken(token));
    }

    @GetMapping("/getAllCandidate")
    public ResponseEntity<List<CandidateDTO>> getAllCandidates() {
        List<CandidateDTO> candidates = candidateService.getAllCandidates();
        return ResponseEntity.ok(candidates);
    }

    // --- Controller ---
    @DeleteMapping("/delete/{candidateId}")
    public ResponseEntity<Void> deleteCandidate(@PathVariable Long candidateId) {
        boolean deleted = candidateService.deleteCandidate(candidateId);
        return deleted ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PatchMapping("/restore/{candidateId}")
    public ResponseEntity<Void> restoreCandidate(@PathVariable Long candidateId) {
        boolean restored = candidateService.restoreCandidate(candidateId);
        return restored ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }
    @GetMapping("/byOpening/{openingId}")
    public ResponseEntity<List<CandidateDTO>> getCandidatesByOpening(
            @PathVariable Integer openingId) {
        return ResponseEntity.ok(candidateService.getCandidatesByOpening(openingId));
    }

    // --- Controller ---
// Controller
    @GetMapping("/deleted")
    public List<DeletedCandidateDto> getDeletedCandidates() {
        return candidateService.getDeletedCandidates();
    }

    @GetMapping("/referrals")
    public ResponseEntity<List<CandidateDTO>> getReferralCandidates() {
        return ResponseEntity.ok(candidateService.getReferralCandidates());
    }

    @GetMapping("/referrals/byOpening/{openingId}")
    public ResponseEntity<List<CandidateDTO>> getReferralCandidatesByOpening(
            @PathVariable Integer openingId) {
        return ResponseEntity.ok(candidateService.getReferralCandidatesByOpening(openingId));
    }

    @GetMapping("/referrals/deleted")
    public List<DeletedCandidateDto> getDeletedReferralCandidates() {
        return candidateService.getDeletedReferralCandidates();
    }
    }

