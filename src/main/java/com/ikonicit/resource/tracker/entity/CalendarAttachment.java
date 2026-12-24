package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A file attached to a calendar event. */
@Getter
@Setter
@Entity
@Table(name = "calendar_attachment", indexes = @Index(name = "idx_calendar_attachment_event", columnList = "event_id"))
public class CalendarAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "file_name", nullable = false)
    private String name;

    @Column(name = "file_size", nullable = false)
    private int size;

    @Column(name = "file_data", columnDefinition = "bytea", nullable = false)
    private byte[] data;
}
