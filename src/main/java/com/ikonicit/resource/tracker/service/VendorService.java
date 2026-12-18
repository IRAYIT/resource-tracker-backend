package com.ikonicit.resource.tracker.service;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.ikonicit.resource.tracker.dto.VendorCandidateDTO;
import com.ikonicit.resource.tracker.dto.VendorOpeningOptionDTO;
import com.ikonicit.resource.tracker.dto.VendorReviewSummary;
import com.ikonicit.resource.tracker.entity.Openings;
import com.ikonicit.resource.tracker.entity.VendorCandidate;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.repository.OpeningsRepository;
import com.ikonicit.resource.tracker.repository.VendorCandidateRepository;
import com.ikonicit.resource.tracker.utils.UploadValidator;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.ikonicit.resource.tracker.entity.VendorReview;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.repository.VendorReviewRepository;
import com.ikonicit.resource.tracker.security.AuthUser;
import com.ikonicit.resource.tracker.security.CurrentUser;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class VendorService {

    private static final Pattern NAME = Pattern.compile("^[A-Za-z][A-Za-z\\s'-]*$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern AMOUNT = Pattern.compile("^\\d+(\\.\\d{1,2})?$");

    // Same stages as Job Applied Candidates
    private static final Set<String> STATUSES =
            Set.of("APPLIED", "SHORTLISTED", "REJECTED", "INTERVIEW", "SELECTED");

    private final VendorCandidateRepository vendorRepository;
    private final OpeningsRepository openingsRepository;
    private final EmailService emailService;
    private final ActivityLogService activityLog;
    private final VendorReviewRepository reviewRepository;
    private final ResourceRepository resourceRepository;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(VendorService.class);

    public VendorService(VendorCandidateRepository vendorRepository,
                         OpeningsRepository openingsRepository,
                         EmailService emailService,
                         ActivityLogService activityLog,
                         VendorReviewRepository reviewRepository,
                         ResourceRepository resourceRepository) {
        this.vendorRepository = vendorRepository;
        this.openingsRepository = openingsRepository;
        this.emailService = emailService;
        this.activityLog = activityLog;
        this.reviewRepository = reviewRepository;
        this.resourceRepository = resourceRepository;
    }

    /** Request body sent by the vendor form (JSON string in the "payload" part). */
    private static class VendorApplyRequest {
        Integer openingId;
        String vendorName;
        String vendorOrganization;
        String vendorEmail;
        String firstName;
        String lastName;
        String email;
        String phone;
        String alternatePhone;
        String location;
        String visaStatus;
        String currentSalary;
        String expectedSalary;
        Integer experience;
        Integer noticePeriod;
        String employmentType;
        String skills;
        String languagesKnown;
    }

    // ---------------------------------------------------------------- public

    /** Active openings only, for the dropdown at the top of the vendor form. */
    public List<VendorOpeningOptionDTO> activeOpenings() {
        return openingsRepository.findByStatusOrderByIdDesc("ACTIVE").stream()
                .map(o -> new VendorOpeningOptionDTO(o.getId(), o.getName(), o.getLocation()))
                .toList();
    }

    public void submit(String payload, MultipartFile cv) throws IOException {
        VendorApplyRequest r;
        try {
            r = new Gson().fromJson(payload, VendorApplyRequest.class);
        } catch (JsonSyntaxException e) {
            throw new BadRequestException("Invalid request.");
        }
        if (r == null) {
            throw new BadRequestException("Invalid request.");
        }

        // ---- opening: must exist and still be active ----
        if (r.openingId == null) {
            throw new BadRequestException("Please select a job opening.");
        }
        Openings opening = openingsRepository.findById(r.openingId)
                .orElseThrow(() -> new ResourceNotFoundException("Opening not found"));
        if (!"ACTIVE".equalsIgnoreCase(opening.getStatus())) {
            throw new BadRequestException("This opening is no longer accepting candidates.");
        }

        // ---- vendor details ----
        require(r.vendorName, "Vendor name");
        if (!NAME.matcher(r.vendorName.trim()).matches()) {
            throw new BadRequestException("Vendor name can only contain letters, spaces, hyphens and apostrophes.");
        }
        require(r.vendorOrganization, "Vendor organization name");
        if (r.vendorOrganization.trim().length() > 150) {
            throw new BadRequestException("Vendor organization name is too long.");
        }
        require(r.vendorEmail, "Vendor email");
        if (!EMAIL.matcher(r.vendorEmail.trim()).matches()) {
            throw new BadRequestException("Enter a valid vendor email address.");
        }

        // ---- candidate details ----
        require(r.firstName, "First name");
        require(r.lastName, "Last name");
        if (!NAME.matcher(r.firstName.trim()).matches() || !NAME.matcher(r.lastName.trim()).matches()) {
            throw new BadRequestException("Candidate names can only contain letters, spaces, hyphens and apostrophes.");
        }
        require(r.email, "Candidate email");
        if (!EMAIL.matcher(r.email.trim()).matches()) {
            throw new BadRequestException("Enter a valid candidate email address.");
        }
        require(r.phone, "Mobile number");
        checkPhone(r.phone, "mobile number");
        if (r.alternatePhone != null && !r.alternatePhone.isBlank()) {
            checkPhone(r.alternatePhone, "alternative mobile number");
        }
        require(r.location, "Current location");
        require(r.expectedSalary, "Expected salary");
        if (!AMOUNT.matcher(r.expectedSalary.trim()).matches() || Double.parseDouble(r.expectedSalary.trim()) <= 0) {
            throw new BadRequestException("Enter a valid expected salary.");
        }
        if (r.currentSalary != null && !r.currentSalary.isBlank()
                && !AMOUNT.matcher(r.currentSalary.trim()).matches()) {
            throw new BadRequestException("Enter a valid current salary.");
        }
        if (r.experience == null || r.experience < 0 || r.experience > 50) {
            throw new BadRequestException("Enter a valid number of years of experience (0-50).");
        }
        if (r.noticePeriod == null || r.noticePeriod < 0 || r.noticePeriod > 365) {
            throw new BadRequestException("Enter a valid notice period (0-365 days).");
        }

        // ---- resume (same server-side checks as the normal application form) ----
        UploadValidator.validate(cv);

        // ---- same candidate cannot be submitted twice for the same opening ----
        if (vendorRepository.existsActive(r.email.trim(), opening.getId())) {
            throw new BadRequestException("This candidate has already been submitted for this position.");
        }

        VendorCandidate v = new VendorCandidate();
        v.setOpening(opening);
        v.setVendorName(r.vendorName.trim());
        v.setVendorOrganization(r.vendorOrganization.trim());
        v.setVendorEmail(r.vendorEmail.trim());
        v.setFirstName(r.firstName.trim());
        v.setLastName(r.lastName.trim());
        v.setEmail(r.email.trim());
        v.setPhone(r.phone.trim());
        v.setAlternatePhone(r.alternatePhone == null || r.alternatePhone.isBlank() ? null : r.alternatePhone.trim());
        v.setLocation(r.location.trim());
        v.setVisaStatus(r.visaStatus);
        v.setExperience(r.experience);
        v.setSalaryCurrency("₹");                      // vendor form is INR only
        v.setCurrentSalary(r.currentSalary == null || r.currentSalary.isBlank() ? null : r.currentSalary.trim());
        v.setExpectedSalary(r.expectedSalary.trim());
        v.setNoticePeriod(r.noticePeriod);
        v.setEmploymentType(r.employmentType);
        v.setSkills(r.skills);
        v.setLanguagesKnown(r.languagesKnown);
        v.setCv(cv.getBytes());
        v.setCvName(UploadValidator.safeName(cv));
        v.setCvType(UploadValidator.detectedType(cv));
        v.setCreatedAt(LocalDateTime.now());
        v.setApplicationStatus("APPLIED");
        v.setDeleted(false);

        vendorRepository.save(v);

        String submittedName = (v.getFirstName() + " " + v.getLastName()).trim();
        activityLog.logPublic(ActivityLogService.VENDOR, ActivityLogService.APPLIED, v.getId(),
                submittedName, v.getVendorName(), v.getVendorEmail(), "Vendor",
                "Submitted " + submittedName + " for \"" + opening.getName() + "\" (" + v.getVendorOrganization() + ")",
                null);
    }

    // ----------------------------------------------------------------- staff

    public List<VendorCandidateDTO> list() {
        return vendorRepository.findAllRows().stream().map(VendorService::toDto).toList();
    }

    /** Soft-deleted vendor candidates (Admin only). */
    public List<VendorCandidateDTO> listDeleted() {
        return vendorRepository.findDeletedRows().stream().map(VendorService::toDto).toList();
    }
    /** One vendor candidate (active or deleted) for the View page. */
    public VendorCandidateDTO get(Long id) {
        return vendorRepository.findRowById(id)
                .map(VendorService::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor candidate not found"));
    }

    public void updateStatus(Long id, String status) {
        String next = status == null ? "" : status.trim().toUpperCase();
        if (!STATUSES.contains(next)) {
            throw new BadRequestException("Invalid status.");
        }
        VendorCandidate v = find(id);
        String oldStatus = v.getApplicationStatus();
        v.setApplicationStatus(next);
        vendorRepository.save(v);

        String vName = (v.getFirstName() + " " + v.getLastName()).trim();
        activityLog.log(ActivityLogService.VENDOR, ActivityLogService.STATUS_CHANGED, v.getId(), vName,
                "Moved vendor candidate " + vName + " from " + (oldStatus == null ? "APPLIED" : oldStatus) + " to " + next
                        + (v.getOpening() == null ? "" : " for \"" + v.getOpening().getName() + "\""));

        // Same status email as Job Applied Candidates (a mail failure never blocks the update)
        try {
            emailService.sendStatusUpdateEmail(
                    v.getEmail(),
                    v.getFirstName(),
                    v.getOpening() == null ? "the position" : v.getOpening().getName(),
                    v.getOpening() == null ? null : v.getOpening().getLocation(),
                    next
            );
        } catch (Exception e) {
            log.error("Failed to send status update email for status: {}", next, e);
        }
    }

    public void sendReview(Long id, String review) {
        String text = review == null ? "" : review.trim();
        if (text.isEmpty()) {
            throw new BadRequestException("Write a review first.");
        }
        if (text.length() > 2000) {
            throw new BadRequestException("Review is too long (max 2000 characters).");
        }
        VendorCandidate v = find(id);
        if (v.getVendorEmail() == null || v.getVendorEmail().isBlank()) {
            throw new BadRequestException("This vendor has no email address.");
        }

        String candidateName = (v.getFirstName() + " " + v.getLastName()).trim();
        String jobTitle = v.getOpening() == null ? "the position" : v.getOpening().getName();
        String location = v.getOpening() == null ? null : v.getOpening().getLocation();

        // goes to the VENDOR only; the candidate is never emailed and the status is not changed
        emailService.sendVendorReviewEmail(
                v.getVendorEmail(), v.getVendorName(), candidateName, jobTitle, location, text);

        // keep a copy so it shows on the vendor candidate's view page (saved only after the mail went out)
        String sentByEmail = null;
        String sentByName = null;
        try {
            AuthUser me = CurrentUser.get();
            sentByEmail = me.email();
            sentByName = resourceRepository.findById(me.id())
                    .map(ActivityLogService::fullName).orElse(me.email());
        } catch (Exception ignored) {
            // no signed-in user available: leave "sent by" blank
        }
        VendorReview saved = new VendorReview();
        saved.setVendorCandidateId(v.getId());
        saved.setReview(text);
        saved.setSentTo(v.getVendorEmail());
        saved.setSentByName(sentByName);
        saved.setSentByEmail(sentByEmail);
        saved.setSentAt(LocalDateTime.now());
        reviewRepository.save(saved);

        activityLog.log(ActivityLogService.VENDOR, ActivityLogService.REVIEWED, v.getId(), candidateName,
                "Sent review for " + candidateName + " to vendor " + v.getVendorName()
                        + (v.getOpening() == null ? "" : " (\"" + v.getOpening().getName() + "\")"));
    }

    public List<VendorReview> getReviews(Long id) {
        find(id); // 404 if the vendor candidate does not exist
        return reviewRepository.findByVendorCandidateIdOrderBySentAtDesc(id);
    }

    public List<VendorReviewSummary> getReviewSummary() {
        return reviewRepository.summarize();
    }

    public void delete(Long id) {
        VendorCandidate v = find(id);
        v.setDeleted(true);
        v.setDeletedAt(LocalDateTime.now());
        vendorRepository.save(v);

        String vName = (v.getFirstName() + " " + v.getLastName()).trim();
        activityLog.log(ActivityLogService.VENDOR, ActivityLogService.DELETED, v.getId(), vName,
                "Deleted vendor candidate " + vName);
    }

    public void restore(Long id) {
        VendorCandidate v = find(id);
        v.setDeleted(false);
        v.setDeletedAt(null);
        vendorRepository.save(v);

        String vName = (v.getFirstName() + " " + v.getLastName()).trim();
        activityLog.log(ActivityLogService.VENDOR, ActivityLogService.RESTORED, v.getId(), vName,
                "Restored vendor candidate " + vName);
    }

    private VendorCandidate find(Long id) {
        return vendorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor candidate not found"));
    }

    private static VendorCandidateDTO toDto(VendorCandidateRepository.VendorCandidateRow r) {
        return new VendorCandidateDTO(
                r.getId(), r.getVendorName(), r.getVendorOrganization(), r.getVendorEmail(),
                r.getOpeningId(), r.getOpeningName(),
                r.getFirstName(), r.getLastName(), r.getEmail(), r.getPhone(), r.getAlternatePhone(),
                r.getLocation(), r.getVisaStatus(), r.getExperience(), r.getSalaryCurrency(),
                r.getCurrentSalary(), r.getExpectedSalary(), r.getNoticePeriod(),
                r.getEmploymentType(), r.getSkills(), r.getLanguagesKnown(),
                r.getApplicationStatus() == null ? "APPLIED" : r.getApplicationStatus(),
                r.getCvName(), r.getCreatedAt());
    }

    public ResponseEntity<byte[]> getResume(Long id) {
        VendorCandidate v = vendorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor candidate not found"));
        if (v.getCv() == null) {
            throw new ResourceNotFoundException("Resume not found");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                v.getCvType() == null ? "application/octet-stream" : v.getCvType()));
        headers.add(HttpHeaders.CONTENT_DISPOSITION,
                "inline; filename=\"" + (v.getCvName() == null ? "resume" : v.getCvName()) + "\"");
        return new ResponseEntity<>(v.getCv(), headers, org.springframework.http.HttpStatus.OK);
    }

    // --------------------------------------------------------------- helpers

    private static void require(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(label + " is required.");
        }
    }

    private static void checkPhone(String phone, String label) {
        int digits = phone.replaceAll("\\D", "").length();
        if (digits < 9 || digits > 15) {
            throw new BadRequestException("Enter a valid " + label + ".");
        }
    }
}