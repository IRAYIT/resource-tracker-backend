package com.ikonicit.resource.tracker.service;

import com.google.gson.Gson;
import com.ikonicit.resource.tracker.dto.CandidateDTO;
import com.ikonicit.resource.tracker.dto.DeletedCandidateDto;
import com.ikonicit.resource.tracker.entity.CandidateAttachments;
import com.ikonicit.resource.tracker.entity.Candidate_Openings;
import com.ikonicit.resource.tracker.entity.ApplicationTracking;
import com.ikonicit.resource.tracker.entity.Openings;
import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.repository.*;
import com.ikonicit.resource.tracker.utils.SkillDictionary;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.utils.UploadValidator;
import com.ikonicit.resource.tracker.entity.CandidateAdditionalDocument;

import java.io.IOException;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class CandidateServiceImpl implements CandidateService {

    private final CandidateRepository candidateRepository;

    private final OpeningsRepository openingsRepository;

    private final ResumeParserService parserService;

    private final CandidateAttachmentsRepository candidateAttachmentsRepository;

    private final ResourceRepository resourceRepository;

    private final EmailService emailService;

    private final ApplicationTrackingRepository applicationTrackingRepository;

    private final ActivityLogService activityLog;

    private final CandidateAdditionalDocumentRepository candidateAdditionalDocumentRepository;

    private static final int MAX_ADDITIONAL_DOCUMENTS = 5;

    public void applyForJob(String publicUrlKey,
                            String payload,
                            MultipartFile cv,
                            MultipartFile coverLetter,
                            List<MultipartFile> additionalDocuments) {

        Gson gson = new Gson();
        CandidateDTO request = gson.fromJson(payload, CandidateDTO.class);

        // Server-side file checks (type by content, size, safe name)
        UploadValidator.validate(cv);
        if (coverLetter != null && !coverLetter.isEmpty()) {
            UploadValidator.validate(coverLetter);
        }
        // Additional documents: up to 5 files, each checked like the other uploads
        List<MultipartFile> extraDocs = new ArrayList<>();
        if (additionalDocuments != null) {
            for (MultipartFile f : additionalDocuments) {
                if (f != null && !f.isEmpty()) {
                    extraDocs.add(f);
                }
            }
        }
        if (extraDocs.size() > MAX_ADDITIONAL_DOCUMENTS) {
            throw new BadRequestException("You can upload a maximum of " + MAX_ADDITIONAL_DOCUMENTS + " additional documents.");
        }
        for (MultipartFile f : extraDocs) {
            UploadValidator.validate(f);
        }

        Openings opening = openingsRepository
                .findByPublicUrlKey(publicUrlKey)
                .orElseThrow(() -> new ResourceNotFoundException("Opening not found"));

        boolean alreadyApplied = candidateRepository
                .existsByEmailAndOpeningId(request.getEmail(), opening.getId());

        if (alreadyApplied) {
            throw new BadRequestException("You have already applied for this position.");
        }

        try {

            Candidate_Openings candidate = new Candidate_Openings();

            // ===============================
            // Candidate Basic Details
            // ===============================

            candidate.setFirstName(request.getFirstName());
            candidate.setLastName(request.getLastName());
            candidate.setEmail(request.getEmail());
            candidate.setPhone(request.getPhone());
            candidate.setExperience(request.getExperience());
            candidate.setCurrentSalary(request.getCurrentSalary());
            candidate.setCurrentSalaryCurrency(request.getCurrentSalaryCurrency());
            candidate.setExpectedSalary(request.getExpectedSalary());
            candidate.setExpectedSalaryCurrency(request.getExpectedSalaryCurrency());
            candidate.setLocation(request.getLocation());
            candidate.setNoticePeriod(request.getNoticePeriod());
            candidate.setSkills(request.getSkills());
            candidate.setLanguagesKnown(request.getLanguagesKnown());
            candidate.setVisaStatus(request.getVisaStatus());

            candidate.setOpening(opening);
            candidate.setCreatedAt(LocalDateTime.now());
            candidate.setApplicationStatus("APPLIED");
            candidate.setSource(request.getSource());
            candidate.setEmploymentType(request.getEmploymentType());
            candidate.setRetainCvForFuture(request.getRetainCvForFuture());

            // Referral: the Employee ID is required and stored with the candidate
            if (isReferral(request.getSource())) {
                String empId = request.getReferralEmployeeId() == null
                        ? "" : request.getReferralEmployeeId().trim();
                if (empId.isEmpty()) {
                    throw new BadRequestException("Employee ID is required for referrals.");
                }
                if (!empId.matches("^[A-Za-z0-9][A-Za-z0-9._/-]{0,29}$")) {
                    throw new BadRequestException("Enter a valid Employee ID.");
                }
                candidate.setReferralEmployeeId(empId);
            }

            // ===============================
            // Resume Parsing
            // ===============================

            String resumeText = normalize(
                    Optional.ofNullable(parserService.extractText(cv)).orElse("")
            );

            Set<String> resumeSkillSet = extractSkills(resumeText);

            // ===============================
            // JD Skills
            // ===============================

            String jdSkillString = opening.getSkill() == null ? "" : opening.getSkill();

            List<String> jdSkills = Arrays.stream(jdSkillString.split(","))
                    .map(s -> normalize(s.trim()))
                    .toList();

            // ===============================
            // Skill Matching
            // ===============================

            Set<String> matchedSkills = new HashSet<>();
            int matchCount = 0;

            for (String jdSkill : jdSkills) {

                for (String resumeSkill : resumeSkillSet) {

                    if (resumeSkill.contains(jdSkill) || jdSkill.contains(resumeSkill)) {

                        matchedSkills.add(jdSkill);
                        matchCount++;
                        break;
                    }
                }
            }

            // ===============================
            // Experience Score
            // ===============================

            double expScore = 100;

            if (opening.getExperience() != null && request.getExperience() != null) {

                double requiredExp = opening.getExperience().doubleValue();
                double candidateExp = request.getExperience();

                if (requiredExp > 0) {
                    expScore = Math.min(candidateExp / requiredExp, 1) * 100;
                }
            }

            // ===============================
            // Job Description
            // ===============================

            String jobDescription = normalize(
                    opening.getName() + " " +
                            opening.getTechnology() + " " +
                            opening.getSkill()
            );

            // ===============================
            // TF-IDF Similarity
            // ===============================

            double tfidfScore = cosineSimilarity(
                    wordFrequency(jobDescription),
                    wordFrequency(resumeText)
            ) * 100;

            // ===============================
            // Final Score Calculation
            // ===============================

            double bonusScore = 0;

            if (resumeSkillSet.size() > jdSkills.size()) {
                bonusScore = 5;
            }

            double skillScore = jdSkills.isEmpty() ? 0 :
                    ((double) matchCount / jdSkills.size()) * 100;

            double finalScore =
                    (skillScore * 0.6) +
                            (expScore * 0.2) +
                            (tfidfScore * 0.2) +
                            bonusScore;

            if (matchCount == 0) {
                finalScore = 0;
            }

            if (Double.isNaN(finalScore) || Double.isInfinite(finalScore)) {
                finalScore = 0;
            }

            finalScore = Math.max(0, Math.min(finalScore, 100));

            finalScore = Math.round(finalScore * 100.0) / 100.0;

            candidate.setMatchPercentage(finalScore);

            candidate.setMatchedSkills(
                    "Matched:" + String.join(",", matchedSkills) +
                            " | ResumeSkills:" + String.join(",", resumeSkillSet)
            );

            // ===============================
            // Save Candidate
            // ===============================

            candidateRepository.save(candidate);

            // ===============================
            // Generate Tracking Token
            // ===============================

            String token = UUID.randomUUID().toString();
            LocalDateTime expiry = LocalDateTime.now().plusDays(60);

            ApplicationTracking tracking = new ApplicationTracking();
            tracking.setApplicationId(candidate.getId());
            tracking.setToken(token);
            tracking.setExpiryTime(expiry);

            applicationTrackingRepository.save(tracking);

            // ===============================
            // Build Tracking Link
            // ===============================

            String trackingLink = "https://candidatetracker.i-raysolutions.com/track?token=" + token;            // ===============================
            // Save Attachments
            // ===============================

            CandidateAttachments attachments = new CandidateAttachments();

            attachments.setCandidateOpenings(candidate);

            /* Resume */
            attachments.setCv(cv.getBytes());
            attachments.setCvName(UploadValidator.safeName(cv));
            attachments.setCvType(UploadValidator.detectedType(cv));

            /* Cover Letter */
            if (coverLetter != null && !coverLetter.isEmpty()) {
                attachments.setCoverLetter(coverLetter.getBytes());
                attachments.setCoverLetterName(UploadValidator.safeName(coverLetter));
                attachments.setCoverLetterType(UploadValidator.detectedType(coverLetter));
            }

            /* Additional Documents - 1st file uses the existing columns */
            if (!extraDocs.isEmpty()) {
                MultipartFile first = extraDocs.get(0);
                attachments.setAdditionalDocuments(first.getBytes());
                attachments.setAdditionalDocumentName(UploadValidator.safeName(first));
                attachments.setAdditionalDocumentType(UploadValidator.detectedType(first));
            }

            candidateAttachmentsRepository.save(attachments);

            /* Additional Documents */
            for (int i = 1; i < extraDocs.size(); i++) {
                MultipartFile f = extraDocs.get(i);
                CandidateAdditionalDocument extra = new CandidateAdditionalDocument();
                extra.setCandidateId(candidate.getId());
                extra.setFileData(f.getBytes());
                extra.setFileName(UploadValidator.safeName(f));
                extra.setFileType(UploadValidator.detectedType(f));
                candidateAdditionalDocumentRepository.save(extra);
            }

            String applicantName = (candidate.getFirstName() + " " + candidate.getLastName()).trim();
            activityLog.logPublic(ActivityLogService.CANDIDATE, ActivityLogService.APPLIED, candidate.getId(),
                    applicantName, applicantName, candidate.getEmail(), "Candidate",
                    "Applied for \"" + opening.getName() + "\"", null);

            // Send confirmation email
            emailService.sendApplicationConfirmation(
                    candidate.getEmail(),
                    candidate.getFirstName(),
                    opening.getName(),
                    trackingLink,
                    opening.getLocation()
            );

            Resource hr = opening.getCreatedBy();

            if (hr == null || hr.getEmail() == null) {
                throw new RuntimeException("HR email not found for this opening");
            }

            String hrEmail = hr.getEmail();

            emailService.sendHrNotificationWithAttachment(
                    hrEmail,
                    candidate.getFirstName() + " " + candidate.getLastName(),
                    candidate.getEmail(),
                    candidate.getPhone(),
                    opening.getName(),
                    candidate.getMatchPercentage(),
                    cv
            );

        } catch (IOException e) {
            throw new RuntimeException("Resume upload failed");
        }
    }

    @Override
    public CandidateDTO getCandidate(Long candidateId) {

        Candidate_Openings candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new RuntimeException("Candidate not found"));

        CandidateDTO dto = new CandidateDTO();

        dto.setId(candidate.getId());

        // ===============================
        // Candidate Details
        // ===============================

        dto.setFirstName(candidate.getFirstName());
        dto.setLastName(candidate.getLastName());
        dto.setEmail(candidate.getEmail());
        dto.setPhone(candidate.getPhone());
        dto.setExperience(candidate.getExperience());
        dto.setCurrentSalary(candidate.getCurrentSalary());
        dto.setCurrentSalaryCurrency(candidate.getCurrentSalaryCurrency());
        dto.setExpectedSalary(candidate.getExpectedSalary());
        dto.setExpectedSalaryCurrency(candidate.getExpectedSalaryCurrency());
        dto.setSkills(candidate.getSkills());
        dto.setLanguagesKnown(candidate.getLanguagesKnown());
        dto.setNoticePeriod(candidate.getNoticePeriod());
        dto.setVisaStatus(candidate.getVisaStatus());
        dto.setApplicationStatus(candidate.getApplicationStatus());
        dto.setSource(candidate.getSource());
        dto.setReferralEmployeeId(candidate.getReferralEmployeeId());
        dto.setLocation(candidate.getLocation());
        dto.setEmploymentType(candidate.getEmploymentType());
        dto.setRetainCvForFuture(candidate.getRetainCvForFuture());
        dto.setRecruiterNote(candidate.getRecruiterNote());
        dto.setRating(candidate.getRating());
        // ===============================
        // Attachments
        // ===============================

        Optional<CandidateAttachments> candidateAttachments =
                candidateAttachmentsRepository.findByCandidateOpenings_Id(candidate.getId());

        candidateAttachments.ifPresent(attachment -> {
            dto.setCvName(attachment.getCvName());
            dto.setCoverLetterName(attachment.getCoverLetterName());
            dto.setAdditionalDocumentName(attachment.getAdditionalDocumentName());
        });

        return dto;
    }

    @Override
    public CandidateDTO updateCandidate(Long candidateId,
                                        String payload,
                                        MultipartFile resume,
                                        MultipartFile coverLetter,
                                        MultipartFile additionalDocuments) {

        Gson gson = new Gson();
        CandidateDTO candidateDTO = gson.fromJson(payload, CandidateDTO.class);

        Candidate_Openings candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new RuntimeException("Candidate not found"));

        // ===============================
        // Update Candidate Details
        // ===============================

        candidate.setFirstName(candidateDTO.getFirstName());
        candidate.setLastName(candidateDTO.getLastName());
        candidate.setEmail(candidateDTO.getEmail());
        candidate.setPhone(candidateDTO.getPhone());
        candidate.setExperience(candidateDTO.getExperience());
        candidate.setCurrentSalary(candidateDTO.getCurrentSalary());
        candidate.setCurrentSalaryCurrency(candidateDTO.getCurrentSalaryCurrency());
        candidate.setExpectedSalary(candidateDTO.getExpectedSalary());
        candidate.setExpectedSalaryCurrency(candidateDTO.getExpectedSalaryCurrency());
        candidate.setLocation(candidateDTO.getLocation());
        candidate.setSkills(candidateDTO.getSkills());
        candidate.setLanguagesKnown(candidateDTO.getLanguagesKnown());
        candidate.setNoticePeriod(candidateDTO.getNoticePeriod());
        candidate.setVisaStatus(candidateDTO.getVisaStatus());
        candidate.setSource(candidateDTO.getSource());        candidate.setEmploymentType(candidateDTO.getEmploymentType());

        candidateRepository.save(candidate);
        activityLog.log(ActivityLogService.CANDIDATE, ActivityLogService.UPDATED, candidate.getId(),
                (candidate.getFirstName() + " " + candidate.getLastName()).trim(),
                "Edited details of candidate " + (candidate.getFirstName() + " " + candidate.getLastName()).trim());

        // ===============================
        // Get Attachments
        // ===============================

        CandidateAttachments attachments =
                candidateAttachmentsRepository
                        .findByCandidateOpenings(candidate)
                        .orElse(new CandidateAttachments());

        attachments.setCandidateOpenings(candidate);

        try {

            if (resume != null && !resume.isEmpty()) {
                UploadValidator.validate(resume);
                attachments.setCv(resume.getBytes());
                attachments.setCvName(UploadValidator.safeName(resume));
                attachments.setCvType(UploadValidator.detectedType(resume));
            }

            if (coverLetter != null && !coverLetter.isEmpty()) {
                UploadValidator.validate(coverLetter);
                attachments.setCoverLetter(coverLetter.getBytes());
                attachments.setCoverLetterType(UploadValidator.detectedType(coverLetter));
                attachments.setCoverLetterName(UploadValidator.safeName(coverLetter));
            }

            if (additionalDocuments != null && !additionalDocuments.isEmpty()) {
                UploadValidator.validate(additionalDocuments);
                attachments.setAdditionalDocuments(additionalDocuments.getBytes());
                attachments.setAdditionalDocumentName(UploadValidator.safeName(additionalDocuments));
                attachments.setAdditionalDocumentType(UploadValidator.detectedType(additionalDocuments));
            }

        } catch (IOException e) {
            throw new RuntimeException("File upload failed");
        }

        candidateAttachmentsRepository.save(attachments);

        // ===============================
        // Prepare Response
        // ===============================

        CandidateDTO response = new CandidateDTO();

        response.setFirstName(candidate.getFirstName());
        response.setLastName(candidate.getLastName());
        response.setEmail(candidate.getEmail());
        response.setPhone(candidate.getPhone());
        response.setExperience(candidate.getExperience());
        response.setCurrentSalary(candidate.getCurrentSalary());
        response.setCurrentSalaryCurrency(candidate.getCurrentSalaryCurrency());
        response.setExpectedSalary(candidate.getExpectedSalary());
        response.setExpectedSalaryCurrency(candidate.getExpectedSalaryCurrency());
        response.setLocation(candidate.getLocation());
        response.setSkills(candidate.getSkills());
        response.setLanguagesKnown(candidate.getLanguagesKnown());
        response.setNoticePeriod(candidate.getNoticePeriod());
        response.setVisaStatus(candidate.getVisaStatus());
        response.setApplicationStatus(candidate.getApplicationStatus());
        response.setSource(candidate.getSource());
        response.setEmploymentType(candidate.getEmploymentType());

        return response;
    }

    @Override
    public void updateCandidateStatus(Long candidateId, String applicationStatus) {

        Candidate_Openings candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new RuntimeException("Candidate not found"));

        List<String> validStatuses = List.of("APPLIED", "SHORTLISTED", "REJECTED", "INTERVIEW","SELECTED");

        if (!validStatuses.contains(applicationStatus)) {
            throw new BadRequestException("Invalid status");
        }

        String oldStatus = candidate.getApplicationStatus();
        candidate.setApplicationStatus(applicationStatus);

        candidateRepository.save(candidate);

        String candidateName = (candidate.getFirstName() + " " + candidate.getLastName()).trim();
        activityLog.log(ActivityLogService.CANDIDATE, ActivityLogService.STATUS_CHANGED, candidate.getId(), candidateName,
                "Moved " + candidateName + " from " + oldStatus + " to " + applicationStatus
                        + (candidate.getOpening() == null ? "" : " for \"" + candidate.getOpening().getName() + "\""));

        try {
            emailService.sendStatusUpdateEmail(
                    candidate.getEmail(),
                    candidate.getFirstName(),
                    candidate.getOpening().getName(),
                    candidate.getOpening().getLocation(),
                    applicationStatus
            );
        } catch (Exception e) {
            log.error("Failed to send status update email for status: {}", applicationStatus, e);
        }
    }
    @Override
    public void saveReview(Long candidateId, Integer rating, String note) {

        Candidate_Openings candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new RuntimeException("Candidate not found"));

        if (rating != null && (rating < 0 || rating > 5)) {
            throw new BadRequestException("Rating must be between 1 and 5");
        }
        String cleanNote = note == null ? null : note.trim();
        if (cleanNote != null && cleanNote.length() > 2000) {
            throw new BadRequestException("Note cannot be longer than 2000 characters");
        }

        candidate.setRating(rating == null || rating == 0 ? null : rating);
        candidate.setRecruiterNote(cleanNote == null || cleanNote.isEmpty() ? null : cleanNote);
        candidateRepository.save(candidate);
        String reviewedName = (candidate.getFirstName() + " " + candidate.getLastName()).trim();
        activityLog.log(ActivityLogService.CANDIDATE, ActivityLogService.REVIEWED, candidate.getId(), reviewedName,
                "Updated review of " + reviewedName + (candidate.getRating() == null ? "" : " (rating " + candidate.getRating() + "/5)"));
    }

    @Override
    public ResponseEntity<byte[]> getCv(Long candidateId) {
        CandidateAttachments attachments = candidateAttachmentsRepository
                .findByCandidateOpenings_Id(candidateId)
                .orElseThrow(() -> new RuntimeException("Resume not found"));

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=" + attachments.getCvName())
                .contentType(MediaType.parseMediaType(attachments.getCvType()))
                .body(attachments.getCv());
    }

    @Override
    public ResponseEntity<byte[]> getCoverLetter(Long candidateId) {

        CandidateAttachments attachments = candidateAttachmentsRepository
                .findByCandidateOpenings_Id(candidateId)
                .orElseThrow(() -> new RuntimeException("Cover letter not found"));

        byte[] fileData = attachments.getCoverLetter();

        if (fileData == null) {
            throw new RuntimeException("Cover letter not uploaded");
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + attachments.getCoverLetterName() + "\"")
                .contentType(MediaType.parseMediaType(attachments.getCoverLetterType()))
                .body(fileData);
    }

    @Override
    public ResponseEntity<byte[]> getAdditionalDocuments(Long candidateId) {

        CandidateAttachments attachments = candidateAttachmentsRepository
                .findByCandidateOpenings_Id(candidateId)
                .orElseThrow(() -> new RuntimeException("Documents not found"));

        byte[] fileData = attachments.getAdditionalDocuments();

        if (fileData == null) {
            throw new RuntimeException("Additional document not uploaded");
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=" + attachments.getAdditionalDocumentName())
                .contentType(MediaType.parseMediaType(attachments.getAdditionalDocumentType()))
                .body(fileData);
    }

    @Override
    public Map<String, Object> getCandidateStatusByToken(String token) {

        ApplicationTracking tracking = applicationTrackingRepository
                .findByToken(token)
                .orElseThrow(() -> new RuntimeException("Invalid link"));

        if (tracking.getExpiryTime().isBefore(LocalDateTime.now())) {
            throw new RuntimeException("Link expired");
        }

        Candidate_Openings candidate = candidateRepository
                .findById(tracking.getApplicationId())
                .orElseThrow(() -> new RuntimeException("Application not found"));

        return Map.of(
                "name", candidate.getFirstName(),
                "jobTitle", candidate.getOpening().getName(),
                "status", candidate.getApplicationStatus(),
                "matchPercentage", candidate.getMatchPercentage(),
                "country", candidate.getOpening().getLocation()
        );
    }

    @Override
    public List<CandidateDTO> getAllCandidates() {
        return candidateRepository.getAllCandidatesWithAttachments();
    }

    // --- Service ---
    public boolean deleteCandidate(Long candidateId) {
        Optional<Candidate_Openings> candidateOpenings = candidateRepository.findById(candidateId);
        if (candidateOpenings.isEmpty()) {
            return false;
        }
        Candidate_Openings gone = candidateOpenings.get();
        String goneName = (gone.getFirstName() + " " + gone.getLastName()).trim();
        candidateRepository.deleteById(candidateId); // triggers @SQLDelete -> soft delete
        activityLog.log(ActivityLogService.CANDIDATE, ActivityLogService.DELETED, candidateId, goneName,
                "Deleted candidate " + goneName);
        return true;
    }

    @Transactional
    public boolean restoreCandidate(Long candidateId) {
        int updated = candidateRepository.restoreById(candidateId);
        if (updated > 0) {
            String back = candidateRepository.findById(candidateId)
                    .map(c -> (c.getFirstName() + " " + c.getLastName()).trim()).orElse(null);
            activityLog.log(ActivityLogService.CANDIDATE, ActivityLogService.RESTORED, candidateId, back,
                    "Restored candidate " + (back == null ? "#" + candidateId : back));
        }
        return updated > 0;
    }

    // Service
    @Transactional(readOnly = true)
    @Override
    public List<DeletedCandidateDto> getDeletedCandidates() {
        return candidateRepository.findAllDeleted()
                .stream()
                .filter(c -> !isReferral(c.getSource()))
                .map(DeletedCandidateDto::from)
                .toList();
    }

    @Override
    public List<CandidateDTO> getCandidatesByOpening(Integer openingId) {
        // Includes referral candidates of this opening so the list matches
        // the "Applications Received" count shown in Current Openings.
        List<Candidate_Openings> candidates = candidateRepository.findByOpening_Id(openingId);
        return candidates.stream()
                .map(this::mapToDTO)
                .toList();
    }

    @Override
    public List<CandidateDTO> getReferralCandidates() {
        return candidateRepository.findBySourceIgnoreCaseOrderByFirstNameAsc("Referral")
                .stream()
                .map(this::mapToDTO)
                .toList();
    }

    // Referral candidates of ONE opening (used by the opening dashboard's
    // "Where applicants came from → Referral" link)
    @Transactional(readOnly = true)
    @Override
    public List<CandidateDTO> getReferralCandidatesByOpening(Integer openingId) {
        return candidateRepository.findByOpening_Id(openingId)
                .stream()
                .filter(c -> isReferral(c.getSource()))
                .map(this::mapToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<DeletedCandidateDto> getDeletedReferralCandidates() {
        return candidateRepository.findAllDeleted()
                .stream()
                .filter(c -> isReferral(c.getSource()))
                .map(DeletedCandidateDto::from)
                .toList();
    }

    private static boolean isReferral(String source) {
        return source != null && source.trim().equalsIgnoreCase("Referral");
    }

    private CandidateDTO mapToDTO(Candidate_Openings c) {
        CandidateDTO dto = new CandidateDTO();
        dto.setId(c.getId());
        dto.setFirstName(c.getFirstName());
        dto.setLastName(c.getLastName());
        dto.setEmail(c.getEmail());
        dto.setPhone(c.getPhone());
        dto.setExperience(c.getExperience());
        dto.setCurrentSalary(c.getCurrentSalary());
        dto.setCurrentSalaryCurrency(c.getCurrentSalaryCurrency());
        dto.setExpectedSalary(c.getExpectedSalary());
        dto.setExpectedSalaryCurrency(c.getExpectedSalaryCurrency());
        dto.setLocation(c.getLocation());
        dto.setSkills(c.getSkills());
        dto.setLanguagesKnown(c.getLanguagesKnown());
        dto.setApplicationStatus(c.getApplicationStatus());
        dto.setSource(c.getSource());
        dto.setEmploymentType(c.getEmploymentType());
        dto.setNoticePeriod(c.getNoticePeriod());
        dto.setVisaStatus(c.getVisaStatus());
        dto.setRetainCvForFuture(c.getRetainCvForFuture());
        dto.setReferralEmployeeId(c.getReferralEmployeeId());
        dto.setJobTitle(c.getOpening() != null ? c.getOpening().getName() : null);
        return dto;
    }

    private Map<String, Integer> wordFrequency(String text) {

        Map<String, Integer> map = new HashMap<>();

        String[] words = text.toLowerCase().split("\\W+");

        for (String word : words) {
            map.put(word, map.getOrDefault(word, 0) + 1);
        }

        return map;
    }

    private double cosineSimilarity(Map<String, Integer> v1, Map<String, Integer> v2) {

        Set<String> words = new HashSet<>();

        words.addAll(v1.keySet());
        words.addAll(v2.keySet());

        double dotProduct = 0;
        double normA = 0;
        double normB = 0;

        for (String word : words) {

            int a = v1.getOrDefault(word, 0);
            int b = v2.getOrDefault(word, 0);

            dotProduct += a * b;
            normA += a * a;
            normB += b * b;
        }

        if (normA == 0 || normB == 0) {
            return 0;
        }

        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private String normalize(String text) {

        return text
                .toLowerCase()
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private Set<String> extractSkills(String resumeText) {

        Set<String> detectedSkills = new HashSet<>();

        for (String skill : SkillDictionary.SKILLS) {

            String pattern = "\\b" + skill + "\\b";

            if (resumeText.matches(".*" + pattern + ".*")) {
                detectedSkills.add(skill);
            }
        }

        return detectedSkills;
    }

    @Override
    @Transactional(readOnly = true)
    public CandidateDTO getDeletedCandidate(Long candidateId) {

        Candidate_Openings candidate = candidateRepository
                .findDeletedCandidateById(candidateId)
                .orElseThrow(() -> new RuntimeException("Deleted candidate not found"));

        CandidateDTO dto = new CandidateDTO();

        dto.setId(candidate.getId());
        dto.setFirstName(candidate.getFirstName());
        dto.setLastName(candidate.getLastName());
        dto.setEmail(candidate.getEmail());
        dto.setPhone(candidate.getPhone());
        dto.setExperience(candidate.getExperience());

        dto.setCurrentSalary(candidate.getCurrentSalary());
        dto.setCurrentSalaryCurrency(candidate.getCurrentSalaryCurrency());

        dto.setExpectedSalary(candidate.getExpectedSalary());
        dto.setExpectedSalaryCurrency(candidate.getExpectedSalaryCurrency());

        dto.setSkills(candidate.getSkills());
        dto.setLanguagesKnown(candidate.getLanguagesKnown());
        dto.setNoticePeriod(candidate.getNoticePeriod());
        dto.setVisaStatus(candidate.getVisaStatus());
        dto.setApplicationStatus(candidate.getApplicationStatus());
        dto.setSource(candidate.getSource());
        dto.setLocation(candidate.getLocation());
        dto.setEmploymentType(candidate.getEmploymentType());
        dto.setRetainCvForFuture(candidate.getRetainCvForFuture());

        Optional<CandidateAttachments> candidateAttachments =
                candidateAttachmentsRepository
                        .findByCandidateOpenings_Id(candidate.getId());

        candidateAttachments.ifPresent(attachment -> {
            dto.setCvName(attachment.getCvName());
            dto.setCoverLetterName(attachment.getCoverLetterName());
            dto.setAdditionalDocumentName(attachment.getAdditionalDocumentName());
        });

        return dto;
    }
}