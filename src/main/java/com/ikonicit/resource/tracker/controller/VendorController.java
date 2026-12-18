package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.VendorCandidateDTO;
import com.ikonicit.resource.tracker.dto.VendorOpeningOptionDTO;
import com.ikonicit.resource.tracker.dto.VendorReviewSummary;
import com.ikonicit.resource.tracker.entity.VendorReview;
import com.ikonicit.resource.tracker.exception.TooManyRequestsException;
import com.ikonicit.resource.tracker.security.AttemptLimiter;
import com.ikonicit.resource.tracker.service.VendorService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.ikonicit.resource.tracker.dto.VendorReportRequest;
import com.ikonicit.resource.tracker.service.VendorReportService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import java.nio.charset.StandardCharsets;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
public class VendorController {

    private final VendorService vendorService;
    private final VendorReportService reportService;
    private final AttemptLimiter limiter;

    public VendorController(VendorService vendorService, VendorReportService reportService, AttemptLimiter limiter) {
        this.vendorService = vendorService;
        this.reportService = reportService;
        this.limiter = limiter;
    }

    // ---------------- public (no login): the default vendor link ----------------

    /** Active openings for the dropdown at the top of the vendor form. */
    @GetMapping("/api/public/vendor/openings")
    public ResponseEntity<List<VendorOpeningOptionDTO>> activeOpenings() {
        return ResponseEntity.ok(vendorService.activeOpenings());
    }

    @PostMapping(value = "/api/public/vendor/apply", consumes = "multipart/form-data")
    public ResponseEntity<String> submit(
            @RequestParam("payload") String payload,
            @RequestParam("cv") MultipartFile cv,
            HttpServletRequest request) throws IOException {

        if (!limiter.tryAcquire("vendor:ip:" + request.getRemoteAddr(), 30, AttemptLimiter.HOUR)) {
            throw new TooManyRequestsException("Too many submissions from this network. Please try again later.");
        }
        vendorService.submit(payload, cv);
        return ResponseEntity.ok("Candidate submitted successfully");
    }

    // ---------------- staff only (Admin, HR, Manager): Vendors page ----------------

    @GetMapping("/api/v1/vendor/candidates")
    public ResponseEntity<List<VendorCandidateDTO>> list() {
        return ResponseEntity.ok(vendorService.list());
    }

    /** Admin only (see SecurityConfig). */
    @GetMapping("/api/v1/vendor/deleted")
    public ResponseEntity<List<VendorCandidateDTO>> listDeleted() {
        return ResponseEntity.ok(vendorService.listDeleted());
    }
    @GetMapping("/api/v1/vendor/get/{id}")
    public ResponseEntity<VendorCandidateDTO> get(@PathVariable Long id) {
        return ResponseEntity.ok(vendorService.get(id));
    }

    @PutMapping("/api/v1/vendor/status/{id}")
    public ResponseEntity<String> updateStatus(@PathVariable Long id,
                                               @RequestBody Map<String, String> body) {
        vendorService.updateStatus(id, body.get("applicationStatus"));
        return ResponseEntity.ok("Status updated successfully");
    }

    @PostMapping("/api/v1/vendor/review/{id}")
    public ResponseEntity<String> sendReview(@PathVariable Long id,
                                             @RequestBody Map<String, String> body) {
        vendorService.sendReview(id, body.get("review"));
        return ResponseEntity.ok("Review sent to vendor");
    }

    @GetMapping("/api/v1/vendor/reviews/{id}")
    public List<VendorReview> getReviews(@PathVariable Long id) {
        return vendorService.getReviews(id);
    }

    @GetMapping("/api/v1/vendor/reviews/summary")
    public List<VendorReviewSummary> getReviewSummary() {
        return vendorService.getReviewSummary();
    }

    /** Admin only (see SecurityConfig). Soft delete. */
    @DeleteMapping("/api/v1/vendor/delete/{id}")
    public ResponseEntity<String> delete(@PathVariable Long id) {
        vendorService.delete(id);
        return ResponseEntity.ok("Candidate deleted");
    }

    /** Admin only (see SecurityConfig). */
    @PatchMapping("/api/v1/vendor/restore/{id}")
    public ResponseEntity<String> restore(@PathVariable Long id) {
        vendorService.restore(id);
        return ResponseEntity.ok("Candidate restored");
    }

    @GetMapping("/api/v1/vendor/resume/{id}")
    public ResponseEntity<byte[]> resume(@PathVariable Long id) {
        return vendorService.getResume(id);
    }

    @PostMapping("/api/v1/vendor/report")
    public ResponseEntity<byte[]> report(@RequestBody VendorReportRequest body) {
        VendorReportService.Report report = reportService.build(body);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(report.fileName()).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(report.bytes());
    }
}