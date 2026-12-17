package com.ikonicit.resource.tracker.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class ActivityLogDTO {
    private Long id;
    private String category;
    private String action;
    private Integer actorId;
    private String actorName;
    private String actorEmail;
    private String actorRole;
    private String entityId;
    private String entityName;
    private String description;
    private String ipAddress;
    private Instant createdAt;
}