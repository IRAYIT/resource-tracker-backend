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
    /** null = leave the stored guests unchanged */
    private java.util.List<String> guests;
    /** e.g. Asia/Kolkata */
    private String timeZone;
    /** false = save without emailing anyone; null counts as true */
    private Boolean sendInvites;
    /** Saved with the event; null = leave the stored files unchanged. */
    private java.util.List<Attachment> attachments;

    @Getter
    @Setter
    public static class Attachment {
        /** set for a file that is already saved */
        private Long id;
        private String name;
        private Integer size;
        /** file content, base64 in JSON */
        private byte[] data;
    }
}