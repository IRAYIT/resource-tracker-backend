package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** One imported spreadsheet tab. Columns and rows are kept as JSON so any layout fits. */
@Getter
@Setter
@Entity
@Table(name = "intern_sheet")
public class InternSheet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "content", columnDefinition = "text", nullable = false)
    private String content;

    @Column(name = "updated_by", length = 200)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Stops one user silently overwriting another user's save. */
    @Version
    private Long version;
}
