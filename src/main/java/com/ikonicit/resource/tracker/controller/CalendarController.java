package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.CalendarEventDTO;
import com.ikonicit.resource.tracker.service.CalendarService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * Personal calendar API. Open to every signed-in role (SecurityConfig's default
 * rule already covers it); each user only ever sees their own events.
 */
@RestController
@RequestMapping("/api/v1/calendar")
public class CalendarController {

    private final CalendarService service;

    public CalendarController(CalendarService service) {
        this.service = service;
    }

    /** from/to are ISO instants; "to" is exclusive. */
    @GetMapping("/events")
    public ResponseEntity<List<CalendarEventDTO>> list(@RequestParam Instant from, @RequestParam Instant to) {
        return ResponseEntity.ok(service.list(from, to));
    }

    @PostMapping("/events")
    public ResponseEntity<CalendarEventDTO> create(@RequestBody CalendarEventDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(dto));
    }

    @PutMapping("/events/{id}")
    public ResponseEntity<CalendarEventDTO> update(@PathVariable Long id, @RequestBody CalendarEventDTO dto) {
        return ResponseEntity.ok(service.update(id, dto));
    }

    @DeleteMapping("/events/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                       @org.springframework.web.bind.annotation.RequestParam(defaultValue = "true") boolean sendInvites) {
        service.delete(id, sendInvites);
        return ResponseEntity.noContent().build();
    }

    @org.springframework.web.bind.annotation.GetMapping("/events/{id}/attachments/{attachmentId}")
    public ResponseEntity<byte[]> download(@PathVariable Long id, @PathVariable Long attachmentId) {
        var file = service.attachment(id, attachmentId);
        return ResponseEntity.ok()
                .header("Content-Disposition", org.springframework.http.ContentDisposition.attachment()
                        .filename(file.getName(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                .body(file.getData());
    }
}
