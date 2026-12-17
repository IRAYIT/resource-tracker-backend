package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One row per thing a user did (sign in, edited an opening, changed a
 * candidate's stage ...). Admins read these in the Notification Center.
 *
 * The actor is stored as plain values (no foreign key) so the history stays
 * readable even if the user is later deleted or renamed.
 */
@Getter
@Setter
@Entity
@Table(name = "activity_log", indexes = {
        @Index(name = "idx_activity_created_at", columnList = "created_at"),
        @Index(name = "idx_activity_category", columnList = "category"),
        @Index(name = "idx_activity_actor", columnList = "actor_id")
})
public class ActivityLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** AUTH, USER, OPENING, CANDIDATE */
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    /** LOGIN, LOGIN_FAILED, PASSWORD_CHANGED, CREATED, UPDATED, DELETED, RESTORED, STATUS_CHANGED, REVIEWED, APPLIED */
    @Column(name = "action", nullable = false, length = 30)
    private String action;

    /** null for public visitors (e.g. a candidate applying) and failed logins */
    @Column(name = "actor_id")
    private Integer actorId;

    @Column(name = "actor_name", length = 150)
    private String actorName;

    @Column(name = "actor_email", length = 150)
    private String actorEmail;

    /** Admin, HR, Manager, Employee, Candidate, System */
    @Column(name = "actor_role", length = 30)
    private String actorRole;

    @Column(name = "entity_id", length = 50)
    private String entityId;

    @Column(name = "entity_name", length = 200)
    private String entityName;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}