package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.Openings;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;


@Repository
public interface OpeningsRepository extends JpaRepository<Openings, Integer> {
    // createdBy is LAZY and the DTO reads its name: fetch it in the same query
    @EntityGraph(attributePaths = {"createdBy"})
    List<Openings> findByStatusOrderByIdDesc(String status);

    Openings findByName(String name);

    Optional<Openings> findByPublicUrlKey(String publicUrlKey);

    List<Openings> findByStatusIgnoreCase(String terminated);

    @EntityGraph(attributePaths = {"createdBy"})
    List<Openings> findAllByOrderByIdDesc();

    List<Openings> findByCreatedBy_IdOrderByIdDesc(Integer userId);

    // Repository
    List<Openings>  findByStatus(String status);

    // ---------------- dashboard ----------------

    @Query("SELECT o.status AS status, COUNT(o) AS total FROM Openings o GROUP BY o.status")
    List<StatusCount> countByStatus();

    /** Top ACTIVE openings by applications, in one query. Pass PageRequest.of(0, 5). */
    @Query(value = "SELECT o.id AS id, o.name AS name, o.location AS location, COUNT(c.id) AS \"candidateCount\" " +
            "FROM openings o LEFT JOIN candidate_openings c " +
            "ON c.opening_id = o.id AND c.is_deleted = false " +
            "WHERE o.status = 'ACTIVE' " +
            "GROUP BY o.id, o.name, o.location " +
            "ORDER BY COUNT(c.id) DESC, o.id DESC LIMIT :max", nativeQuery = true)
    List<TopOpening> findTopActive(@org.springframework.data.repository.query.Param("max") int max);

    interface StatusCount {
        String getStatus();
        Long getTotal();
    }

    interface TopOpening {
        Integer getId();
        String getName();
        String getLocation();
        Long getCandidateCount();
    }
}
