package com.ikonicit.resource.tracker.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * Extra "Additional Documents" uploaded with an application (2nd to 5th file).
 * The 1st additional document keeps using the existing columns on CandidateAttachments.
 */
@Entity
@Table(name = "candidate_additional_documents")
@Getter
@Setter
public class CandidateAdditionalDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "candidate_id", nullable = false)
    private Long candidateId;

    @Column(name = "file_data", columnDefinition = "bytea")
    private byte[] fileData;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_type")
    private String fileType;
}