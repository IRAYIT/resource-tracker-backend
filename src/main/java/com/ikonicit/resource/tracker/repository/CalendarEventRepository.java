package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.CalendarEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CalendarEventRepository extends JpaRepository<CalendarEvent, Long> {

    /** The owner's events that overlap [from, to). */
    @Query("select e from CalendarEvent e where e.ownerId = :ownerId "
            + "and e.startAt < :to and e.endAt >= :from order by e.startAt")
    List<CalendarEvent> findForOwnerBetween(@Param("ownerId") Integer ownerId,
                                            @Param("from") Instant from,
                                            @Param("to") Instant to);

    Optional<CalendarEvent> findByIdAndOwnerId(Long id, Integer ownerId);
}