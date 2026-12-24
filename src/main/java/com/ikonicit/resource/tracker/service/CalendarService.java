package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.CalendarEventDTO;
import com.ikonicit.resource.tracker.entity.CalendarAttachment;
import com.ikonicit.resource.tracker.entity.CalendarEvent;
import com.ikonicit.resource.tracker.repository.CalendarAttachmentRepository;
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

    private final CalendarInviteService invites;

    private final CalendarAttachmentRepository attachments;

    public CalendarService(CalendarEventRepository repository, CalendarInviteService invites,
                           CalendarAttachmentRepository attachments) {
        this.attachments = attachments;
        this.repository = repository;
        this.invites = invites;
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
        CalendarEvent saved = repository.save(e);
        storeFiles(saved.getId(), dto);
        if (!Boolean.FALSE.equals(dto.getSendInvites())) {
            invites.invite(saved, split(saved.getGuests()), stored(saved.getId()));
        }
        return toDto(saved);
    }

    @Transactional
    public CalendarEventDTO update(Long id, CalendarEventDTO dto) {
        validate(dto);
        CalendarEvent e = owned(id);
        String before = details(e);
        List<String> oldGuests = split(e.getGuests());
        apply(e, dto);
        e.setUpdatedAt(Instant.now());
        CalendarEvent saved = repository.save(e);

        storeFiles(saved.getId(), dto);

        List<String> now = split(saved.getGuests());
        if (!Boolean.FALSE.equals(dto.getSendInvites())) {
            var files = files(dto).stream().filter(a -> a.getId() == null).toList(); // newly added
            invites.invite(saved, now.stream().filter(g -> !oldGuests.contains(g)).toList(), stored(saved.getId()));
            invites.cancel(saved, oldGuests.stream().filter(g -> !now.contains(g)).toList());
            if (!before.equals(details(saved)) || !files.isEmpty()) {
                invites.update(saved, now.stream().filter(oldGuests::contains).toList(), files);
            }
        }
        return toDto(saved);
    }

    @Transactional
    public void delete(Long id, boolean sendInvites) {
        CalendarEvent e = owned(id);
        if (sendInvites) invites.cancel(e, split(e.getGuests()));
        attachments.deleteAll(attachments.findByEventIdOrderById(id));
        repository.delete(e);
    }

    @Transactional(readOnly = true)
    public CalendarAttachment attachment(Long eventId, Long attachmentId) {
        owned(eventId);
        return attachments.findById(attachmentId)
                .filter(a -> a.getEventId().equals(eventId))
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found"));
    }

    // ---- helpers ----

    /** Keeps the files listed by id, removes the others and saves the new ones. */
    private void storeFiles(Long eventId, CalendarEventDTO dto) {
        if (dto.getAttachments() == null) return;
        var keep = dto.getAttachments().stream().map(CalendarEventDTO.Attachment::getId).toList();
        var existing = attachments.findByEventIdOrderById(eventId);
        attachments.deleteAll(existing.stream().filter(a -> !keep.contains(a.getId())).toList());

        long total = existing.stream().filter(a -> keep.contains(a.getId())).mapToLong(CalendarAttachment::getSize).sum();
        for (var file : dto.getAttachments()) {
            if (file.getId() != null) continue;
            total += file.getData().length;
            if (total > 5 * 1024 * 1024) throw new BadRequestException("Attachments are too large (max 5 MB)");
            CalendarAttachment a = new CalendarAttachment();
            a.setEventId(eventId);
            a.setName(file.getName());
            a.setSize(file.getData().length);
            a.setData(file.getData());
            attachments.save(a);
        }
    }

    /** All saved files of an event, ready to be mailed. */
    private List<CalendarEventDTO.Attachment> stored(Long eventId) {
        return attachments.findByEventIdOrderById(eventId).stream().map(a -> {
            var file = new CalendarEventDTO.Attachment();
            file.setName(a.getName());
            file.setData(a.getData());
            return file;
        }).toList();
    }

    /** Someone else's event looks exactly like a missing one. */
    private CalendarEvent owned(Long id) {
        return repository.findByIdAndOwnerId(id, CurrentUser.get().id())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    private void validate(CalendarEventDTO d) {
        var files = files(d);
        if (files.size() > 5) throw new BadRequestException("You can attach up to 5 files");
        long size = 0;
        for (var a : files) {
            if (a.getId() != null) continue; // already saved
            if (a.getName() == null || a.getName().isBlank() || a.getName().length() > 200 || a.getData() == null) {
                throw new BadRequestException("Invalid attachment");
            }
            size += a.getData().length;
        }
        if (size > 5 * 1024 * 1024) throw new BadRequestException("Attachments are too large (max 5 MB)");
        if (d.getTitle() == null || d.getTitle().isBlank()) throw new BadRequestException("Title is required");
        if (d.getTitle().trim().length() > 150) throw new BadRequestException("Title is too long (max 150)");
        if (d.getStartAt() == null || d.getEndAt() == null) throw new BadRequestException("Start and end are required");
        if (d.getEndAt().isBefore(d.getStartAt())) throw new BadRequestException("End cannot be before start");
        if (d.getEventType() == null || !TYPES.contains(d.getEventType())) throw new BadRequestException("Invalid event type");
        if (d.getLocation() != null && d.getLocation().length() > 200) throw new BadRequestException("Location is too long (max 200)");
        if (d.getNotes() != null && d.getNotes().length() > 2000) throw new BadRequestException("Notes are too long (max 2000)");
    }

    private static List<CalendarEventDTO.Attachment> files(CalendarEventDTO d) {
        return d.getAttachments() == null ? List.of() : d.getAttachments();
    }

    /** What guests are told about; a change here sends them an update. */
    private static String details(CalendarEvent e) {
        return String.join("|", e.getTitle(), String.valueOf(e.getStartAt()), String.valueOf(e.getEndAt()),
                String.valueOf(e.isAllDay()), String.valueOf(e.getLocation()), String.valueOf(e.getNotes()));
    }

    private static List<String> split(String guests) {
        return guests == null || guests.isBlank() ? List.of() : List.of(guests.split(","));
    }

    /** Only staff may send mail from the company address, to at most 20 valid addresses. */
    private String cleanGuests(List<String> list) {
        List<String> clean = list.stream()
                .filter(g -> g != null && !g.isBlank())
                .map(g -> g.trim().toLowerCase())
                .distinct().toList();
        if (clean.isEmpty()) return null;
        if (!CurrentUser.get().isStaff()) throw new BadRequestException("Only Admin, HR or Manager can invite guests");
        if (clean.size() > 20) throw new BadRequestException("You can invite up to 20 guests");
        for (String g : clean) {
            if (!g.matches("^[a-z0-9._%+'-]+@[a-z0-9.-]+\\.[a-z]{2,}$")) {
                throw new BadRequestException("Invalid guest email: " + g);
            }
        }
        String joined = String.join(",", clean);
        if (joined.length() > 2000) throw new BadRequestException("Guest list is too long");
        return joined;
    }

    private void apply(CalendarEvent e, CalendarEventDTO d) {
        if (d.getGuests() != null) e.setGuests(cleanGuests(d.getGuests()));
        if (d.getTimeZone() != null && d.getTimeZone().length() <= 60) e.setTimeZone(d.getTimeZone());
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
        d.setGuests(split(e.getGuests()));
        d.setTimeZone(e.getTimeZone());
        d.setAttachments(attachments.findInfoByEventIdOrderById(e.getId()).stream().map(a -> {
            var file = new CalendarEventDTO.Attachment();
            file.setId(a.getId());
            file.setName(a.getName());
            file.setSize(a.getSize());
            return file;
        }).toList());
        return d;
    }
}