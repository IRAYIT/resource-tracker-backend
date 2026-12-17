package com.ikonicit.resource.tracker.security;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.entity.ResourceAttachments;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.repository.ResourceAttachmentsRepository;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class AccessGuard {

    private final ResourceAttachmentsRepository attachmentsRepository;
    private final ResourceRepository resourceRepository;

    public AccessGuard(ResourceAttachmentsRepository attachmentsRepository,
                       ResourceRepository resourceRepository) {
        this.attachmentsRepository = attachmentsRepository;
        this.resourceRepository = resourceRepository;
    }

    /** Admin/HR/Manager may read any user record; an Employee only their own. */
    public void requireSelfOrStaff(Integer resourceId) {
        AuthUser me = CurrentUser.get();
        if (!me.isStaff() && !Objects.equals(me.id(), resourceId)) {
            throw new AccessDeniedException("Access denied");
        }
    }

    /** Staff may open any attachment; others only their own. */
    public void requireAttachmentAccess(Integer attachmentId) {
        AuthUser me = CurrentUser.get();
        if (me.isStaff()) {
            return;
        }
        ResourceAttachments attachment = attachmentsRepository.findById(attachmentId)
                .orElseThrow(() -> new AccessDeniedException("Access denied"));
        if (attachment.getResource() == null
                || !Objects.equals(attachment.getResource().getId(), me.id())) {
            throw new AccessDeniedException("Access denied");
        }
    }

    /**
     * Call before a user create/update payload is applied. Prevents:
     *  - changing your OWN email without verifying the new address (code sent to it) first,
     *  - an Employee/Manager editing someone else's record,
     *  - anyone except Admin granting or editing the Admin role,
     *  - an Employee/Manager changing their own role (mass assignment).
     */
    public void checkResourceWrite(String payload) {
        AuthUser me = CurrentUser.get();

        Integer targetId;
        Integer newPermission;
        String newEmail;
        try {
            JsonObject json = JsonParser.parseString(payload).getAsJsonObject();
            targetId = intOrNull(json, "id");
            newPermission = intOrNull(json, "permissionId");
            newEmail = stringOrNull(json, "email");
        } catch (JsonParseException | IllegalStateException | NumberFormatException e) {
            throw new BadRequestException("Invalid request payload");
        }

        // Your own email can only change through the verified flow (/api/v1/user/email-change/*)
        if (targetId != null && targetId.equals(me.id()) && newEmail != null) {
            Resource self = resourceRepository.findById(targetId).orElse(null);
            if (self != null && self.getEmail() != null
                    && !self.getEmail().trim().equalsIgnoreCase(newEmail.trim())) {
                throw new BadRequestException(
                        "To change your email address, verify the new address with a code first.");
            }
        }

        if (me.isAdmin()) {
            return;
        }
        if (newPermission != null && newPermission == 1) {
            throw new AccessDeniedException("Only an administrator can assign the administrator role");
        }
        if (targetId != null) {
            Resource target = resourceRepository.findById(targetId).orElse(null);
            if (target != null && target.getPermission() != null
                    && Objects.equals(target.getPermission().getId(), 1)) {
                throw new AccessDeniedException("Only an administrator can edit an administrator");
            }
        }
        if (me.isHr()) {
            return;
        }
        // Manager / Employee: only their own record, and never their own role
        if (targetId == null || !targetId.equals(me.id())) {
            throw new AccessDeniedException("Access denied");
        }
        if (newPermission != null && !newPermission.equals(me.permissionId())) {
            throw new AccessDeniedException("You cannot change your own role");
        }
    }

    private static Integer intOrNull(JsonObject json, String key) {
        if (!json.has(key) || json.get(key).isJsonNull()) {
            return null;
        }
        String raw = json.get(key).getAsString();
        return (raw == null || raw.isBlank()) ? null : Integer.valueOf(raw.trim());
    }

    private static String stringOrNull(JsonObject json, String key) {
        if (!json.has(key) || json.get(key).isJsonNull()) {
            return null;
        }
        String raw = json.get(key).getAsString();
        return (raw == null || raw.isBlank()) ? null : raw;
    }
}