package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.entity.InternSheet;
import com.ikonicit.resource.tracker.repository.InternSheetRepository;
import com.ikonicit.resource.tracker.security.AuthUser;
import com.ikonicit.resource.tracker.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

/** Intern spreadsheets. Admin and HR only. */
@RestController
@RequestMapping("/api/v1/interns/sheets")
public class InternSheetController {

    public record SheetRequest(String name, String content, Long version) {}

    private final InternSheetRepository repository;

    public InternSheetController(InternSheetRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<InternSheetRepository.Summary> list() {
        allowed();
        return repository.findAllByOrderByUpdatedAtDesc();
    }

    @GetMapping("/{id}")
    public InternSheet get(@PathVariable Long id) {
        allowed();
        return find(id);
    }

    @PostMapping
    public InternSheet create(@RequestBody SheetRequest request) {
        return save(new InternSheet(), request, allowed());
    }

    @PutMapping("/{id}")
    public InternSheet update(@PathVariable Long id, @RequestBody SheetRequest request) {
        AuthUser user = allowed();
        InternSheet sheet = find(id);
        if (!sheet.getVersion().equals(request.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Someone else saved this sheet. Reload it and try again.");
        }
        return save(sheet, request, user);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        allowed();
        repository.delete(find(id));
    }

    private InternSheet save(InternSheet sheet, SheetRequest r, AuthUser user) {
        if (r.name() == null || r.name().isBlank() || r.name().length() > 200
                || r.content() == null || r.content().length() > 5_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sheet name is missing or the sheet is too large");
        }
        sheet.setName(r.name());
        sheet.setContent(r.content());
        sheet.setUpdatedBy(user.email());
        sheet.setUpdatedAt(Instant.now());
        return repository.saveAndFlush(sheet);
    }

    private InternSheet find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sheet not found"));
    }

    private AuthUser allowed() {
        AuthUser user = CurrentUser.get();
        if (!user.isAdmin() && !user.isHr()) throw new AccessDeniedException("Only Admin and HR can use intern sheets");
        return user;
    }
}
