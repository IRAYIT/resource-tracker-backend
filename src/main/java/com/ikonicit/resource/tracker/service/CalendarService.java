package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.CalendarEventDTO;
import com.ikonicit.resource.tracker.entity.CalendarEvent;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.repository.CalendarEventRepository;
import com.ikonicit.resource.tracker.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * Personal calendar. Every method works on the signed-in user's own events only:
 * the owner always comes from the JWT (CurrentUser), never from the request.
 * Deliberately NOT written to the admin Activity log, so personal entries stay private.
 */
@Service
public class CalendarService {

    private static final Set<String> TYPES = Set.of("EVENT", "MEETING", "INTERVIEW", "REMINDER", "TASK");
    private static final long MAX_RANGE_DAYS = 120;

    private final CalendarEventRepository repository;

    public CalendarService(CalendarEventRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<CalendarEventDTO> list(Instant from, Instant to) {
        if (from == null || to == null || !to.isAfter(from)) {
            throw new BadRequestException("Choose a valid date range");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw new BadRequestException("Date range is too large");
        }
        return repository.findForOwnerBetween(CurrentUser.get().id(), from, to)
                .stream().map(this::toDto).toList();
    }

    @Transactional
    public CalendarEventDTO create(CalendarEventDTO dto) {
        validate(dto);
        CalendarEvent e = new CalendarEvent();
        e.setOwnerId(CurrentUser.get().id());
        e.setCreatedAt(Instant.now());
        apply(e, dto);
        return toDto(repository.save(e));
    }

    @Transactional
    public CalendarEventDTO update(Long id, CalendarEventDTO dto) {
        validate(dto);
        CalendarEvent e = owned(id);
        apply(e, dto);
        e.setUpdatedAt(Instant.now());
        return toDto(repository.save(e));
    }

    @Transactional
    public void delete(Long id) {
        repository.delete(owned(id));
    }

    // ---- helpers ----

    /** Someone else's event looks exactly like a missing one. */
    private CalendarEvent owned(Long id) {
        return repository.findByIdAndOwnerId(id, CurrentUser.get().id())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    private void validate(CalendarEventDTO d) {
        if (d.getTitle() == null || d.getTitle().isBlank()) throw new BadRequestException("Title is required");
        if (d.getTitle().trim().length() > 150) throw new BadRequestException("Title is too long (max 150)");
        if (d.getStartAt() == null || d.getEndAt() == null) throw new BadRequestException("Start and end are required");
        if (d.getEndAt().isBefore(d.getStartAt())) throw new BadRequestException("End cannot be before start");
        if (d.getEventType() == null || !TYPES.contains(d.getEventType())) throw new BadRequestException("Invalid event type");
        if (d.getLocation() != null && d.getLocation().length() > 200) throw new BadRequestException("Location is too long (max 200)");
        if (d.getNotes() != null && d.getNotes().length() > 2000) throw new BadRequestException("Notes are too long (max 2000)");
    }

    private void apply(CalendarEvent e, CalendarEventDTO d) {
        e.setTitle(d.getTitle().trim());
        e.setEventType(d.getEventType());
        e.setStartAt(d.getStartAt());
        e.setEndAt(d.getEndAt());
        e.setAllDay(d.isAllDay());
        e.setLocation(blankToNull(d.getLocation()));
        e.setNotes(blankToNull(d.getNotes()));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private CalendarEventDTO toDto(CalendarEvent e) {
        CalendarEventDTO d = new CalendarEventDTO();
        d.setId(e.getId());
        d.setTitle(e.getTitle());
        d.setEventType(e.getEventType());
        d.setStartAt(e.getStartAt());
        d.setEndAt(e.getEndAt());
        d.setAllDay(e.isAllDay());
        d.setLocation(e.getLocation());
        d.setNotes(e.getNotes());
        return d;
    }
}