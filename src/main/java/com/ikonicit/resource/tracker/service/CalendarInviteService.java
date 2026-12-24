package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.CalendarEventDTO;
import com.ikonicit.resource.tracker.entity.CalendarEvent;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.security.CurrentUser;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Calendar invite, update and cancellation mails. */
@Service
public class CalendarInviteService {

    private static final Logger log = LoggerFactory.getLogger(CalendarInviteService.class);
    private final JavaMailSender mailSender;

    private final ResourceRepository resources;

    public CalendarInviteService(JavaMailSender mailSender, ResourceRepository resources) {
        this.mailSender = mailSender;
        this.resources = resources;
    }

    public void invite(CalendarEvent e, List<String> to, List<CalendarEventDTO.Attachment> files) {
        send(e, to, "Invitation", files);
    }

    public void update(CalendarEvent e, List<String> to, List<CalendarEventDTO.Attachment> files) {
        send(e, to, "Updated", files);
    }

    public void cancel(CalendarEvent e, List<String> to) {
        send(e, to, "Cancelled", List.of());
    }

    private void send(CalendarEvent e, List<String> to, String kind, List<CalendarEventDTO.Attachment> files) {
        if (to.isEmpty()) return;

        // read everything now; the mail itself goes out on another thread
        String organizer = CurrentUser.get().email();
        String subject = kind + ": " + e.getTitle().replaceAll("[\\r\\n]+", " ");
        String name = organizerName();
        String who = name.isEmpty() ? organizer : name + " (" + organizer + ")";
        String body = "<h2>" + html(e.getTitle()) + "</h2>"
                + "<p><b>Status:</b> " + kind + "</p>"
                + when(e)
                + (e.getLocation() == null ? "" : "<p><b>Where:</b> " + html(e.getLocation()) + "</p>")
                + (e.getNotes() == null ? "" : "<p><b>Details:</b><br>" + html(e.getNotes()).replace("\n", "<br>") + "</p>")
                + "<p><b>Organizer:</b> " + html(who) + "</p>";

        Runnable job = () -> {
            for (String guest : to) {
                try {
                    MimeMessage message = mailSender.createMimeMessage();
                    MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
                    helper.setTo(guest);
                    if (organizer != null && organizer.contains("@")) helper.setReplyTo(organizer);
                    helper.setSubject(subject);
                    helper.setText(body, true);
                    for (CalendarEventDTO.Attachment file : files) {
                        helper.addAttachment(file.getName().replaceAll("[\\r\\n\\\\/]+", "_"),
                                new ByteArrayResource(file.getData()));
                    }
                    mailSender.send(message);
                } catch (Exception ex) {
                    log.error("Calendar mail failed for event {}", e.getId(), ex);
                }
            }
        };

        // send only after the database change is really committed
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    CompletableFuture.runAsync(job);
                }
            });
        } else {
            CompletableFuture.runAsync(job);
        }
    }

    private String organizerName() {
        return resources.findById(CurrentUser.get().id())
                .map(r -> {
                    String full = ((r.getFirstName() == null ? "" : r.getFirstName()) + " "
                            + (r.getLastName() == null ? "" : r.getLastName())).trim();
                    if (!full.isEmpty()) return full;
                    return r.getResourceName() == null ? "" : r.getResourceName();
                })
                .orElse("");
    }

    private static String html(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }

    private static ZoneId zone(CalendarEvent e) {
        try {
            return ZoneId.of(e.getTimeZone());
        } catch (Exception ex) {
            return ZoneId.of("UTC");
        }
    }

    private static String when(CalendarEvent e) {
        ZonedDateTime start = e.getStartAt().atZone(zone(e));
        ZonedDateTime end = e.getEndAt().atZone(zone(e));
        DateTimeFormatter date = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH);
        DateTimeFormatter time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
        boolean sameDay = start.toLocalDate().equals(end.toLocalDate());
        if (e.isAllDay()) {
            return "<p><b>Date:</b> " + date.format(start) + (sameDay ? "" : " to " + date.format(end))
                    + "<br><b>Time:</b> All day</p>";
        }
        if (sameDay) {
            return "<p><b>Date:</b> " + date.format(start)
                    + "<br><b>Time:</b> " + time.format(start) + " to " + time.format(end) + "</p>";
        }
        return "<p><b>Starts:</b> " + date.format(start) + ", " + time.format(start)
                + "<br><b>Ends:</b> " + date.format(end) + ", " + time.format(end) + "</p>";
    }
}
