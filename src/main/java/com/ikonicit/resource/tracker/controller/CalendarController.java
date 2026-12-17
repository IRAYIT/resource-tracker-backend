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
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}