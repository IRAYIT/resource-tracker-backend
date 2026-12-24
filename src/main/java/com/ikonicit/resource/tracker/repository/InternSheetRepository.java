package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.InternSheet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface InternSheetRepository extends JpaRepository<InternSheet, Long> {

    interface Summary {
        Long getId();
        String getName();
        String getUpdatedBy();
        Instant getUpdatedAt();
    }

    List<Summary> findAllByOrderByUpdatedAtDesc();
}
