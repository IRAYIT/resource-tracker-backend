package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A calendar entry that a user added by hand. Every row belongs to exactly one
 * user (owner_id) and is only ever returned to that user.
 */
@Getter
@Setter
@Entity
@Table(name = "calendar_event", indexes = {
        @Index(name = "idx_calendar_owner_start", columnList = "owner_id, start_at")
})
public class CalendarEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Resource id of the signed-in user who created it (no foreign key, like ActivityLog). */
    @Column(name = "owner_id", nullable = false)
    private Integer ownerId;

    @Column(name = "title", nullable = false, length = 150)
    private String title;

    /** EVENT, MEETING, INTERVIEW, REMINDER, TASK */
    @Column(name = "event_type", nullable = false, length = 20)
    private String eventType;

    /** Stored in UTC, shown in each user's own time zone by the browser. */
    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "all_day", nullable = false)
    private boolean allDay;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "notes", length = 2000)
    private String notes;

    /** Guest email addresses, comma separated. */
    @Column(name = "guests", length = 2000)
    private String guests;

    /** Creator's time zone, used to write the time in invite mails. */
    @Column(name = "time_zone", length = 60)
    private String timeZone;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;
}