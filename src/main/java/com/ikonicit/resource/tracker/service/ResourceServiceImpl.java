package com.ikonicit.resource.tracker.service;

import com.google.gson.Gson;
import com.ikonicit.resource.tracker.dto.ProjectDTO;
import com.ikonicit.resource.tracker.dto.ResourceAttachmentDTO;
import com.ikonicit.resource.tracker.dto.ResourceDTO;
import com.ikonicit.resource.tracker.dto.SendEmailDTO;
import com.ikonicit.resource.tracker.entity.*;
import com.ikonicit.resource.tracker.exception.MailSendFailedException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.predicates.Predicates;
import com.ikonicit.resource.tracker.repository.ResourceAttachmentsRepository;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.utils.Constants;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.pdf.PdfWriter;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import jakarta.mail.internet.AddressException;
import com.ikonicit.resource.tracker.exception.BadRequestException;

import jakarta.mail.util.ByteArrayDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.management.RuntimeMBeanException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.ParseException;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Implementation of Resource Add,Update,Delete and Get Operations
 *
 * @author Parasuram
 * @since 30-10-2020
 */
@Slf4j
@Service
public class ResourceServiceImpl implements ResourceService {
    @Autowired
    private ResourceRepository resourceRepository;

    @Autowired
    private com.ikonicit.resource.tracker.security.AuthLookupCache authLookupCache;

    @Autowired
    private ResourceAttachmentsRepository resourceAttachmentsRepository;


    Predicate<Object> isNotNull = Predicates.isNotNull;

    Predicate<Object> isNull = Predicates.isNull;

    private static final String DEFAULT_PASSWORD = "RESour$@!ce9";

    @Autowired
    private ObjectFactory<Resource> resourceObjectFactory;

    @Autowired
    private ObjectFactory<Permission> permissionObjectFactory;

    @Autowired
    private ObjectFactory<ResourceAttachments> attachmentsObjectFactory;

    @Autowired
    private ObjectFactory<ResourceAttachmentDTO> attachmentsDTOObjectFactory;

    @Autowired
    private ObjectFactory<ResourceDTO> resourceDTOObjectFactory;

    @Autowired
    private ObjectFactory<ProjectDTO> projectDTOObjectFactory;

    @Autowired
    private ObjectFactory<Credentials> credentialsObjectFactory;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JavaMailSender javaMailSender;

    @Autowired
    private ActivityLogService activityLog;

    @Value("${spring.openingsEmailEnabled}")
    private Boolean openingsEmailEnabled;

    @Value("${spring.mail.username}")
    private String senderEmail;

    @Value("${spring.mail.host}")
    private String host;

    @Value("${spring.mail.host}")
    private String port;

    @Value("${spring.mail.properties.mail.smtp.auth}")
    private String auth;

    @Value("${spring.mail.properties.mail.smtp.starttls.enable}")
    private String enable;

    @Value("${spring.mail.password}")
    private String senderPassword;


    /**
     * Creates the resource.
     */
    @Override
    @Caching(evict = {@CacheEvict(value = "resource", allEntries = true),
            @CacheEvict(value = "resourceByName", allEntries = true),
            @CacheEvict(value = "resources", allEntries = true),
            @CacheEvict(value = "managers", allEntries = true),
            @CacheEvict(value = "managerResources", allEntries = true)})
    public ResourceDTO create(List<MultipartFile> attachments, String payload) throws AddressException {
        ResourceDTO resourceDTO = getResourceDTO(payload);

        if (resourceRepository.existsByEmail(resourceDTO.getEmail())) {
            throw new RuntimeException("Email Already Exists");
        }

        // Auto-generate unique resourceName — never block on duplicate names
        String baseName = resourceDTO.getFirstName() + "_" + resourceDTO.getLastName();
        long count = resourceRepository.countByResourceName(baseName);
        if (count == 0) {
            resourceDTO.setResourceName(baseName);
        } else {
            resourceDTO.setResourceName(baseName + "_" + (count + 1));
        }

        Resource resource = resourceRepository.save(createResource(resourceDTO, attachments));

        if (resourceDTO.getPermissionId() != null && resourceDTO.getPermissionId() == 3) {
            assignEmployeesToManager(resource.getId(), resourceDTO.getAssignedResourceIds());
        }

        activityLog.log(ActivityLogService.USER, ActivityLogService.CREATED, resource.getId(),
                ActivityLogService.fullName(resource), "Added user " + ActivityLogService.fullName(resource));
        return buildResourceDTO(resource);
    }
    /**
     * Updates the resource.
     */
    @Override
    @Caching(evict = {@CacheEvict(value = "resource", allEntries = true),
            @CacheEvict(value = "resourceByName", allEntries = true),
            @CacheEvict(value = "resources", allEntries = true),
            @CacheEvict(value = "managers", allEntries = true),
            @CacheEvict(value = "managerResources", allEntries = true)})
    public ResourceDTO update(List<MultipartFile> attachments, String payload) throws ParseException {
        ResourceDTO resourceDTO = getResourceDTO(payload);
        ResourceDTO source = null;
        Optional<Resource> resourceOptional = resourceRepository.findById(resourceDTO.getId());
        if (resourceOptional.isPresent()) {
            source = buildResourceDTO(resourceOptional.get());
        }

        List<MultipartFile> safeAttachments = (attachments != null) ? attachments : List.of();

        Resource resource = resourceRepository.save(createResource(resourceDTO, safeAttachments));
        authLookupCache.evict(resource.getId());

        if (resourceDTO.getPermissionId() != null && resourceDTO.getPermissionId() == 3) {
            // ── On update: first unlink all current employees of this manager,
            //    then re-link only the ones sent in this request.
            //    This handles removals correctly.
            unlinkAllEmployeesFromManager(resource.getId());
            assignEmployeesToManager(resource.getId(), resourceDTO.getAssignedResourceIds());
        }

//        buildUpdateEmail(resourceDTO, source);
        activityLog.log(ActivityLogService.USER, ActivityLogService.UPDATED, resource.getId(),
                ActivityLogService.fullName(resource), "Updated user " + ActivityLogService.fullName(resource));
        return buildResourceDTO(resource);
    }


    /**
     * Get the resource.
     */
    @Override
    @Cacheable(value = "resource", key = "#id")
    public ResourceDTO getResource(Integer id) {
        Optional<Resource> resourceOptional = resourceRepository.findById(id);
        if (!resourceOptional.isPresent()) {
            throw new ResourceNotFoundException("Resource Not Found in the database");
        }
        return buildResourceDTO(resourceOptional.get());
    }

    /**
     * List of resources.
     */
    @Override
    @Cacheable("resources")
    public List<ResourceDTO> getAll() {
        List<Resource> resourceList = resourceRepository.findAll();
        if (!resourceList.isEmpty()) {
            return buildResourcesDTO(resourceList);
        }
        return Collections.emptyList();
    }


    /**
     * Delete the resource.
     */
    @Override
    @Caching(evict = {@CacheEvict(value = "resource", allEntries = true),
            @CacheEvict(value = "resources", allEntries = true),
            @CacheEvict(value = "resourceByName", allEntries = true),
            @CacheEvict(value = "managers", allEntries = true),
            @CacheEvict(value = "managerResources", allEntries = true)})
    public boolean deleteResource(Integer id) {
        Optional<Resource> resourceOptional = resourceRepository.findById(id);
        if (!resourceOptional.isPresent()) {
            throw new ResourceNotFoundException("Resource Not Found in the database");
        }
        Resource resource = resourceOptional.get();
        resource.setStatus(Constants.TERMINATED);
        resourceRepository.save(resource);
        authLookupCache.evict(id);
        log.info("Resource Deleted Successfully");
        activityLog.log(ActivityLogService.USER, ActivityLogService.DELETED, resource.getId(),
                ActivityLogService.fullName(resource), "Deleted user " + ActivityLogService.fullName(resource));
        return true;
    }

    /**
     * Restore a deleted (TERMINATED) user so they can log in again.
     */
    @Override
    @Caching(evict = {@CacheEvict(value = "resource", allEntries = true),
            @CacheEvict(value = "resources", allEntries = true),
            @CacheEvict(value = "resourceByName", allEntries = true),
            @CacheEvict(value = "managers", allEntries = true),
            @CacheEvict(value = "managerResources", allEntries = true)})
    public boolean restoreResource(Integer id) {
        Resource resource = resourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Resource Not Found in the database"));
        if (!Constants.TERMINATED.equalsIgnoreCase(resource.getStatus())) {
            throw new BadRequestException("This user is not deleted.");
        }
        String email = resource.getEmail();
        if (email == null || email.startsWith("deleted_")) {
            throw new BadRequestException(
                    "This user's email was released when it was registered again. Please add the user as a new user.");
        }
        if (resourceRepository.existsActiveByEmail(email, Constants.TERMINATED)) {
            throw new BadRequestException("Another active user already uses this email.");
        }
        resource.setStatus(Constants.ACTIVE);
        resourceRepository.save(resource);
        authLookupCache.evict(id);
        log.info("Resource Restored Successfully");
        activityLog.log(ActivityLogService.USER, ActivityLogService.RESTORED, resource.getId(),
                ActivityLogService.fullName(resource), "Restored user " + ActivityLogService.fullName(resource));
        return true;
    }


    /**
     * Get all resources By Manager.
     */
    @Override
    @Cacheable(value = "managerResources", key = "#managerId")
    public List<ResourceDTO> resourcesByManager(Integer managerId) {
        List<Resource> managerResources = resourceRepository.findByManagerIdAndStatusNotOrderByIdDesc(managerId, "TERMINATED");
        if (!managerResources.isEmpty()) {
            log.info("Manager resources found", managerResources);
            return buildResourcesDTO(managerResources);
        }
        return Collections.emptyList();
    }

    @Override
    public List<ResourceDTO> getUnassignedResources() {
        List<Resource> unassignedResources = resourceRepository.findByManagerIdIsNull();
        return unassignedResources.stream()
                .map(resource -> {
                    ResourceDTO resourceDTO = new ResourceDTO();
                    BeanUtils.copyProperties(resource, resourceDTO);
                    resourceDTO.setPermissionId(resource.getPermission().getId());
                    return resourceDTO;
                }).toList();
    }

    private void assignEmployeesToManager(Integer managerId, List<Integer> resourceIds) {
        if (resourceIds != null && !resourceIds.isEmpty()) {
            List<Resource> employees = resourceRepository.findAllById(resourceIds);
            for (Resource employee : employees) {
                employee.setManager(new Resource(managerId));
            }
            resourceRepository.saveAll(employees);
        }
    }

    /**
     * Unlinks all employees currently assigned to a manager.
     * Called before re-assigning on update so removals are handled correctly.
     */
    private void unlinkAllEmployeesFromManager(Integer managerId) {
        List<Resource> currentEmployees = resourceRepository
                .findByManagerIdAndStatusNotOrderByIdDesc(managerId, "TERMINATED");
        for (Resource employee : currentEmployees) {
            employee.setManager(null);
        }
        resourceRepository.saveAll(currentEmployees);
    }


    /**
     * Get ResourceAttachment by attachmentId
     */
    @Override
    @Cacheable("resourceAttachment")
    public ResourceAttachments getAttachment(Integer attachmentId) {
        if (isNull.test(resourceAttachmentsRepository.findById(attachmentId))) {
            throw new ResourceNotFoundException("Attachment Not Found for the given attachmentId");
        }
        log.debug("Attachment Found : {}", attachmentId);
        Optional<ResourceAttachments> optionalResource = resourceAttachmentsRepository.findById(attachmentId);
        return optionalResource.get();
    }

    /**
     * Get allManagers
     */
    @Override
    @Cacheable("managers")
    public List<ResourceDTO> getAllManagers() {
        List<Resource> managers = resourceRepository.findAllByPermissionIdEqualsAndStatusEquals(2, "ACTIVE");
        if (!managers.isEmpty()) {
            log.info("managers Found");
            return buildManagersDTO(managers);
        }
        return Collections.emptyList();
    }

    @Override
    @Cacheable("resourceByName")
    public ResourceDTO findByResourceName(String resourceName) {
        Resource resource = resourceRepository.findByResourceName(resourceName);
        if (isNull.test(resource)) {
            throw new ResourceNotFoundException("Resource Not Found in the database");
        }
        return buildResourceDTO(resource);
    }

    @Override
    public String checkResourceName(String resourceName) {
        long count = resourceRepository.countByResourceName(resourceName);
        if (count > 0) {
            return "ResourceName Already Exists";
        }
        return "ResourceName Available";
    }

    @Override
    public String sendEmail(SendEmailDTO sendEmailDTO) {
        String msg = "";
        if (openingsEmailEnabled) {
            if (sendEmailDTO.getIsTrue()) {
                List<String> emails = resourceRepository.findEmails(Constants.TERMINATED);
                if (!emails.isEmpty() && isNotNull.test(emails)) {
                    String subject = sendEmailDTO.getSubject();
                    String emailBody = sendEmailDTO.getEmailBody();
                    emails.forEach(email -> {
                        sendMail(email, subject, emailBody);
                    });
                }
                msg = "Mail Sent to all Resources";
            } else {
                sendMail(sendEmailDTO.getEmail(), sendEmailDTO.getSubject(),
                        sendEmailDTO.getEmailBody());
                msg = "Mail Sent";
            }
            return msg;
        }
        return msg;
    }

    private void sendMail(String email, String subject, String emailBody) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(email);
            message.setBcc("parasuramyerramsetty@gmail.com");
            message.setSubject(subject);
            message.setText(emailBody);
            javaMailSender.send(message);
        } catch (MailSendFailedException exception) {
            log.error("Exception occurred during sending an email to the applicant\t{}", email);
            throw new MailSendFailedException("Exception occurred during sending an email to the applicant might be Email Wrong or Mail Server Down");
        }
    }

    @Override
    public String checkEmail(String email) {
        return resourceRepository.existsByEmail(email) ? "Email Already Exists" : "Email Available";
    }

    private ResourceDTO getResourceDTO(String payload) {
        Gson gson = new Gson();
        ResourceDTO resourceDTO = gson.fromJson(payload, ResourceDTO.class);
        return resourceDTO;
    }

    private Resource createResource(ResourceDTO resourceDTO, List<MultipartFile> attachments) {
        Resource resource = resourceObjectFactory.getObject();
        BeanUtils.copyProperties(resourceDTO, resource);
        resource.setLinkedin(resourceDTO.getLinkedin());
        resource.setClient(resourceDTO.getClient());

        // ── Attachment fix: only update attachments if real files are sent ──
        List<MultipartFile> realAttachments = (attachments != null)
                ? attachments.stream()
                .filter(f -> f != null && f.getSize() > 0)
                .collect(Collectors.toList())
                : List.of();

        if (!realAttachments.isEmpty()) {
            resource.setAttachments(buildAttachments(resource, realAttachments));
        } else if (resourceDTO.getId() != null) {  // ← only on UPDATE
            resourceRepository.findById(resourceDTO.getId())
                    .ifPresent(existing -> resource.setAttachments(existing.getAttachments()));
        }
// ───────────────────────────────────────────────────────────────────

// ── Credentials fix ──
        Optional<Resource> existingResource = resourceDTO.getId() != null  // ← only on UPDATE
                ? resourceRepository.findById(resourceDTO.getId())
                : Optional.empty();
        if (existingResource.isPresent() && resourceDTO.getSkill() == null) {
            resource.setSkill(existingResource.get().getSkill());
        }

        Credentials credentials;
        if (existingResource.isPresent() && existingResource.get().getCredentials() != null) {
            credentials = existingResource.get().getCredentials();
            String oldLoginEmail = credentials.getEmail();
            credentials.setEmail(resourceDTO.getEmail());
            // Admin/HR changed this user's email: the user must verify it at their next login
            if (oldLoginEmail != null && resourceDTO.getEmail() != null
                    && !oldLoginEmail.trim().equalsIgnoreCase(resourceDTO.getEmail().trim())) {
                credentials.setEmailVerified(false);
            }
            credentials.setUpdatedAt(resourceDTO.getUpdatedAt());
            credentials.setUpdatedBy(resourceDTO.getUpdatedBy());
        } else {
            credentials = buildCredentials(resourceDTO.getEmail(), resourceDTO.getCreatedAt(), resourceDTO.getCreatedBy(),
                    resourceDTO.getUpdatedAt(), resourceDTO.getUpdatedBy());
            credentials.setId(resource.getId());
        }
        resource.setCredentials(credentials);
        credentials.setResource(resource);
        Permission permission = permissionObjectFactory.getObject();
        permission.setId(resourceDTO.getPermissionId());
        resource.setPermission(permission);
        resource.setCreatedBy("ADMIN");
        resource.setUpdatedBy("ADMIN");

        Integer managerId = resourceDTO.getManagerId();
        if (Predicates.isIdNotEmpty.test(managerId)) {
            Resource manager = resourceObjectFactory.getObject();
            manager.setId(managerId);
            resource.setManager(manager);
        } else {
            resource.setManager(null);
        }
        if (Boolean.TRUE.equals(resourceDTO.getClient())) {
            resource.setResourceType("Client");
        } else {
            resource.setResourceType(null);
        }
        return resource;
    }
    private List<ResourceDTO> buildResourcesDTO(List<Resource> resources) {
        List<ResourceDTO> managerResourcesDTO = new ArrayList<>();
        resources.forEach(resource -> {
            ResourceDTO resourceDTO = resourceDTOObjectFactory.getObject();
            resourceDTO.setPermissionId(resource.getPermission().getId());
            if (isNotNull.test(resource.getManager())) {
                resourceDTO.setManagerId(resource.getManager().getId());
            }
            BeanUtils.copyProperties(resource, resourceDTO);
            resourceDTO.setClient(resource.getClient());
            resourceDTO.setResourceType(resource.getResourceType());
            managerResourcesDTO.add(resourceDTO);
        });
        return managerResourcesDTO;
    }

    private List<ResourceDTO> buildManagersDTO(List<Resource> managers) {
        List<ResourceDTO> managersDTO = new ArrayList<>();
        managers.forEach(manager -> {
            ResourceDTO resourceDTO = resourceDTOObjectFactory.getObject();
            BeanUtils.copyProperties(manager, resourceDTO);
            ResourceDTO managerDto = resourceDTOObjectFactory.getObject();
            if (isNotNull.test(manager.getManager())) {
                BeanUtils.copyProperties(manager.getManager(), managerDto);
                resourceDTO.setManager(managerDto);
            }
            resourceDTO.setPermissionId(manager.getPermission().getId());
            managersDTO.add(resourceDTO);
        });
        return managersDTO;
    }

    private List<ResourceAttachmentDTO> buildAttachments(List<ResourceAttachments> attachments) {
        List<ResourceAttachmentDTO> attachmentDTOS = new ArrayList<>();
        attachments.forEach(resourceAttachments -> {
            ResourceAttachmentDTO resourceAttachmentDTO = attachmentsDTOObjectFactory.getObject();
            resourceAttachmentDTO.setAttachmentId(resourceAttachments.getAttachmentId());
            resourceAttachmentDTO.setFileName(resourceAttachments.getFileName());
            attachmentDTOS.add(resourceAttachmentDTO);
        });
        return attachmentDTOS;
    }

    private Resource updateResource(ResourceDTO resourceDTO, List<MultipartFile> attachments) throws ParseException {
        Resource updateResource = null;
        if (resourceRepository.findById(resourceDTO.getId()).isPresent()) {
            updateResource = resourceRepository.findById(resourceDTO.getId()).get();
        }
        BeanUtils.copyProperties(resourceDTO, updateResource);
        updateResource.setLinkedin(resourceDTO.getLinkedin());
        updateResource.setAttachments(buildAttachments(updateResource, attachments));
        Permission permission = permissionObjectFactory.getObject();
        permission.setId(resourceDTO.getPermissionId());
        updateResource.setPermission(permission);
        if (Predicates.isIdNotEmpty.test(resourceDTO.getManagerId())) {
            Resource manager = resourceObjectFactory.getObject();
            manager.setId(resourceDTO.getManagerId());
            updateResource.setManager(manager);
        } else {
            updateResource.setManager(null);
        }
        return updateResource;
    }

    private Credentials buildCredentials(String email, Date createdAt, String createdBy, Date updatedAt,
                                         String updatedBy) {
        Credentials credentials = credentialsObjectFactory.getObject();
        credentials.setEmail(email);
        credentials.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        credentials.setEmailVerified(false);
        credentials.setCreatedAt(createdAt);
        credentials.setCreatedBy(createdBy);
        credentials.setUpdatedAt(updatedAt);
        credentials.setUpdatedBy(updatedBy);
        return credentials;
    }

    private ResourceDTO sendEmailToResource(Resource resource) throws AddressException {
        String to = resource.getEmail();
        String from = senderEmail;
        Properties properties = System.getProperties();
        properties.put("mail.smtp.host", host);
        properties.put("mail.smtp.port", port);
        properties.put("mail.smtp.ssl.enable", enable);
        properties.put("mail.smtp.auth", auth);
        Session session = Session.getInstance(properties, new jakarta.mail.Authenticator() {
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(senderEmail, senderPassword);
            }
        });
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from));
            message.addRecipient(Message.RecipientType.TO, new InternetAddress(to));
            message.setSubject("Thanks For Applying At Sunshine");
            ByteArrayOutputStream outputStream = null;
            MimeBodyPart textBodyPart = new MimeBodyPart();
            outputStream = new ByteArrayOutputStream();
            writePdf(outputStream, resource);
            byte[] bytes = outputStream.toByteArray();
            DataSource dataSource = new ByteArrayDataSource(bytes, "application/pdf");
            MimeBodyPart pdfBodyPart = new MimeBodyPart();
            pdfBodyPart.setDataHandler(new DataHandler(dataSource));
            pdfBodyPart.setFileName("ResourceDetails.pdf");
            MimeMultipart mimeMultipart = new MimeMultipart();
            mimeMultipart.addBodyPart(textBodyPart);
            mimeMultipart.addBodyPart(pdfBodyPart);
            message.setContent(mimeMultipart);
            log.info("Sent message successfully....");
        } catch (MessagingException mex) {
            mex.printStackTrace();
        } finally {
            return buildResourceDTO(resource);
        }
    }

    private void writePdf(ByteArrayOutputStream outputStream, Resource resource) throws DocumentException {
        Document document = new Document();
        PdfWriter.getInstance(document, outputStream);
        document.open();
        document.addTitle("Test PDF");
        document.addSubject("Testing email PDF");
        document.addKeywords("iText, email");
        Paragraph paragraph = new Paragraph();
        paragraph.add(new Chunk(resource.getFirstName() + " Thanks for Applying Technology:" + resource.getTechnology() + "Skill:" + resource.getSkill() + "Experience:" + resource.getExperience() + " Years Position in Sunshine Creative Labs \n"
                + "Please Use these credentials to login Resource Tracker \n"
                + "URL : http://www.resourcetracker.sscreativelabs.com/login" + "\n" + "UserName :" + resource.getEmail() + "\n"
                + "Password : " + DEFAULT_PASSWORD));
        document.add(paragraph);
        document.close();
    }

    private void buildUpdateEmail(ResourceDTO resourceDTO, ResourceDTO source) {
        StringBuilder email = new StringBuilder();
        if (!source.getSkill().equalsIgnoreCase(resourceDTO.getSkill())) {
            email.append("Skill:" + resourceDTO.getSkill() + "\n");
        }
        if (!source.getTechnology().equalsIgnoreCase(resourceDTO.getTechnology())) {
            email.append("Technology:" + resourceDTO.getTechnology() + "\n");
        }
        if (!source.getEmail().equalsIgnoreCase(resourceDTO.getEmail())) {
            email.append("Email:" + resourceDTO.getEmail() + "\n");
        }
        if (!source.getEmploymentType().equalsIgnoreCase(resourceDTO.getEmploymentType())) {
            email.append("EmploymentType:" + resourceDTO.getEmploymentType() + "\n");
        }
        if (!String.valueOf(source.getExperience()).equals(String.valueOf(resourceDTO.getExperience()))) {
            email.append("Experience: ").append(resourceDTO.getExperience()).append("\n");
        }
        if (!source.getPhone().equalsIgnoreCase(resourceDTO.getPhone())) {
            email.append("Phone:" + resourceDTO.getPhone() + "\n");
        }
        if (!source.getResourceName().equalsIgnoreCase(resourceDTO.getResourceName())) {
            email.append("Resource Name:" + resourceDTO.getResourceName() + "\n");
        }
        String to = resourceDTO.getEmail();
        String from = senderEmail;
        Properties properties = System.getProperties();
        properties.put("mail.smtp.host", host);
        properties.put("mail.smtp.port", port);
        properties.put("mail.smtp.ssl.enable", enable);
        properties.put("mail.smtp.auth", auth);
        Session session = Session.getInstance(properties, new jakarta.mail.Authenticator() {
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(senderEmail, senderPassword);
            }
        });
        String emailBody = email.toString();
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from));
            message.addRecipient(Message.RecipientType.TO, new InternetAddress(to));
            message.setSubject("Profile Update");
            ByteArrayOutputStream outputStream = null;
            MimeBodyPart textBodyPart = new MimeBodyPart();
            textBodyPart.setText("Your Profile Got Updated");
            outputStream = new ByteArrayOutputStream();
            writePdfForUpdate(outputStream, emailBody);
            byte[] bytes = outputStream.toByteArray();
            DataSource dataSource = new ByteArrayDataSource(bytes, "application/pdf");
            MimeBodyPart pdfBodyPart = new MimeBodyPart();
            pdfBodyPart.setDataHandler(new DataHandler(dataSource));
            pdfBodyPart.setFileName("UpdatedFields.pdf");
            MimeMultipart mimeMultipart = new MimeMultipart();
            mimeMultipart.addBodyPart(textBodyPart);
            mimeMultipart.addBodyPart(pdfBodyPart);
            message.setContent(mimeMultipart);
            Transport.send(message);
            log.info("Sent message successfully....");
        } catch (MessagingException | DocumentException mex) {
            mex.printStackTrace();
        }
    }

    private void writePdfForUpdate(ByteArrayOutputStream outputStream, String emailBody) throws DocumentException {
        Document document = new Document();
        PdfWriter.getInstance(document, outputStream);
        document.open();
        document.addTitle("Test PDF");
        document.addSubject("Testing email PDF");
        document.addKeywords("iText, email");
        Paragraph paragraph = new Paragraph();
        paragraph.add(new Chunk(emailBody));
        document.add(paragraph);
        document.close();
    }


    /**
     * Builds a ResourceDTO from a Resource entity.
     *
     * KEY FIX: For managers (permissionId == 3), queries the repository to find
     * all employees under this manager and populates assignedResourceIds.
     * Previously this field was never set, so the frontend always saw null.
     */
    private ResourceDTO buildResourceDTO(Resource resource) {
        if (isNotNull.test(resource)) {
            ResourceDTO resourceDTO = resourceDTOObjectFactory.getObject();
            BeanUtils.copyProperties(resource, resourceDTO);
            if (isNotNull.test(resource.getManager())) {
                resourceDTO.setManagerId(resource.getManager().getId());
            }
            resourceDTO.setPermissionId(resource.getPermission().getId());
            resourceDTO.setLinkedin(resource.getLinkedin());
            resourceDTO.setClient(resource.getClient());
            resourceDTO.setResourceType(resource.getResourceType());

            // ── Populate assignedResourceIds for managers ──────────────────
            // We query by managerId and exclude TERMINATED employees so the
            // frontend always gets an accurate, up-to-date list of who reports
            // to this manager. This fixes the null response that caused assigned
            // employees to never appear on the view/edit pages.
            if (resource.getPermission() != null && resource.getPermission().getId() == 3) {
                List<Resource> assignedEmployees = resourceRepository
                        .findByManagerIdAndStatusNotOrderByIdDesc(resource.getId(), "TERMINATED");
                List<Integer> assignedIds = assignedEmployees.stream()
                        .map(Resource::getId)
                        .collect(Collectors.toList());
                resourceDTO.setAssignedResourceIds(assignedIds);
            }
            // ──────────────────────────────────────────────────────────────

            return resourceDTO;
        }
        return null;
    }


    private List<ProjectDTO> buildProjectsDTO(List<Project> projects) {
        List<ProjectDTO> projectDTOS = new ArrayList<>();
        if (projects != null) {
            projects.forEach(project -> {
                ProjectDTO projectDTO = projectDTOObjectFactory.getObject();
                BeanUtils.copyProperties(project, projectDTO);
                projectDTOS.add(projectDTO);
            });
        }
        return projectDTOS;
    }

    private List<ResourceAttachments> buildAttachments(Resource resource, List<MultipartFile> attachments) {
        List<ResourceAttachments> resourceAttachments = new ArrayList<>();
        if (!CollectionUtils.isEmpty(attachments)) {
            attachments.stream().forEach(resourceAttachment -> {
                ResourceAttachments attachment = attachmentsObjectFactory.getObject();
                attachment.setFileName(resourceAttachment.getOriginalFilename());
                try {
                    attachment.setAttachment(resourceAttachment.getBytes());
                } catch (IOException ioException) {
                    ioException.printStackTrace();
                }
                attachment.setResource(resource);
                attachment.setContentType(resourceAttachment.getContentType());
                attachment.setCreatedAt(new Date());
                if (Predicates.isIdNotEmpty.test(resource.getId()))
                    attachment.setCreatedBy(resource.getUpdatedBy());
                else
                    attachment.setCreatedBy(resource.getCreatedBy());
                resourceAttachments.add(attachment);
            });
        }
        return resourceAttachments;
    }
}