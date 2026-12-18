package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** Remembers, per admin, when they last opened the Notification Center (drives the unread badge). */
@Getter
@Setter
@Entity
@Table(name = "activity_read_marker")
public class ActivityReadMarker {

    @Id
    @Column(name = "user_id")
    private Integer userId;

    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;
}