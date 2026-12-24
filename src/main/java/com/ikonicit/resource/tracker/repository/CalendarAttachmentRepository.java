package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.CalendarAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CalendarAttachmentRepository extends JpaRepository<CalendarAttachment, Long> {

    /** Name and size only, so listing events does not load file contents. */
    interface Info {
        Long getId();
        String getName();
        int getSize();
    }

    List<Info> findInfoByEventIdOrderById(Long eventId);

    List<CalendarAttachment> findByEventIdOrderById(Long eventId);
}
