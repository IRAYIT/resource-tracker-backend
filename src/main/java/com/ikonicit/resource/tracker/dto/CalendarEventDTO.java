package com.ikonicit.resource.tracker.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class CalendarEventDTO {
    private Long id;
    private String title;
    private String eventType;
    /** ISO instants, e.g. 2026-11-25T09:30:00Z */
    private Instant startAt;
    private Instant endAt;
    private boolean allDay;
    private String location;
    private String notes;
}