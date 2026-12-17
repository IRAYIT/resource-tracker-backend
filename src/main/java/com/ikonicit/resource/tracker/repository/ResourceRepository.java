package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.dto.ResourceNamesResponseDTO;
import com.ikonicit.resource.tracker.entity.Resource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface ResourceRepository extends JpaRepository<Resource, Integer> {

    @Modifying
    @Transactional
    @Query("UPDATE Resource r SET r.email = :email WHERE r.id = :id")
    int updateEmail(@Param("id") Integer id, @Param("email") String email);

    List<Resource> findByManagerIdAndStatusNotOrderByIdDesc(Integer managerId, String status);

    List<Resource> findByManagerIdAndStatusOrderByIdDesc(Integer managerId, String status);

    List<Resource> findAllByManagerIdOrderByIdDesc(Integer managerId);

    List<Resource> findAllByPermissionIdEqualsAndStatusEquals(Integer id, String status);

    Resource findByResourceName(String resourceName);

    Resource findByEmail(String email);

    @Query("SELECT r.email FROM Resource r WHERE r.status != :status AND r.permission.id IN (2, 3)")
    List<String> findEmails(@Param("status") String status);

    /**
     * Find employees by a SINGLE skill using word-boundary-safe LIKE patterns.
     *
     * Your skill column format: "Java, Spring Boot, Spring MVC, Hibernate"
     *                            (comma + space separated)
     *
     * Four patterns cover all positions a skill can appear in the string:
     *
     *   1. EXACT  — employee has only this one skill
     *      skill = 'Java'  →  r.skill = 'Java'
     *
     *   2. START  — skill is the first in the list
     *      skill = 'Java'  →  r.skill LIKE 'Java,%'
     *      matches: "Java, Spring Boot, Hibernate"
     *
     *   3. MIDDLE — skill is between other skills
     *      skill = 'Spring Boot'  →  r.skill LIKE '%, Spring Boot,%'
     *      matches: "Java, Spring Boot, Hibernate"
     *
     *   4. END    — skill is the last in the list
     *      skill = 'Hibernate'  →  r.skill LIKE '%, Hibernate'
     *      matches: "Java, Spring Boot, Hibernate"
     *
     * Why not just LIKE '%Java%'?
     *   '%Java%' would also match 'JavaScript', 'JavaFX' — wrong results.
     *   These four patterns respect the ", " delimiter in your data.
     *
     * CASE WHEN r.manager IS NOT NULL prevents implicit inner join
     *   which was silently dropping employees with no manager.
     *
     * Does NOT filter by technology — skill matching only.
     * Technology is a UI label, not a filter.
     */
    @Query(value = "SELECT new com.ikonicit.resource.tracker.dto.ResourceNamesResponseDTO(" +
            "r.id, r.resourceName) " +
            "FROM Resource r " +
            "WHERE r.status != :status " +
            "AND (" +
            "    lower(r.skill) = lower(:skill) " +
            " OR lower(r.skill) LIKE lower(concat(:skill, ',%')) " +
            " OR lower(r.skill) LIKE lower(concat('%, ', :skill, ',%')) " +
            " OR lower(r.skill) LIKE lower(concat('%, ', :skill)) " +
            ") " +
            "ORDER BY r.resourceName")
    List<ResourceNamesResponseDTO> findBySkill(
            @Param("skill") String skill,
            @Param("status") String status
    );

    @Query(value = "SELECT * FROM resource r WHERE r.manager_id IS NULL AND r.permission_id = 4",
            nativeQuery = true)
    List<Resource> findByManagerIdIsNull();

    List<Resource> findAllByPermissionIdInAndStatus(List<Integer> permissionIds, String status);

    boolean existsByEmail(String email);

    boolean existsByEmailIgnoreCaseAndStatusIgnoreCase(String email, String status);

    long countByResourceName(String resourceName);

    @Query("SELECT COUNT(r) > 0 FROM Resource r WHERE r.email = :email " +
            "AND (r.status IS NULL OR r.status <> :status)")
    boolean existsActiveByEmail(@Param("email") String email, @Param("status") String status);

    @Modifying
    @Transactional
    @Query("UPDATE Credentials c SET c.email = CONCAT('deleted_', CAST(c.id AS string), '@deleted.invalid') " +
            "WHERE c.email = :email AND c.id IN (SELECT r.id FROM Resource r WHERE r.status = :status)")
    int archiveDeletedCredentialsEmail(@Param("email") String email, @Param("status") String status);

    @Modifying
    @Transactional
    @Query("UPDATE Resource r SET r.email = CONCAT('deleted_', CAST(r.id AS string), '@deleted.invalid') " +
            "WHERE r.email = :email AND r.status = :status")
    int archiveDeletedResourceEmail(@Param("email") String email, @Param("status") String status);

    // ---------------- dashboard team counts ----------------

    /** A manager's team: everyone reporting to them who is not terminated. */
    @Query("SELECT COUNT(r) FROM Resource r WHERE r.manager.id = :managerId " +
            "AND (r.status IS NULL OR UPPER(r.status) <> 'TERMINATED')")
    long countTeamOfManager(@Param("managerId") Integer managerId);

    /** Admin / HR view: all non-terminated users except admins and the caller. */
    @Query("SELECT COUNT(r) FROM Resource r WHERE r.permission.id <> 1 AND r.id <> :myId " +
            "AND (r.status IS NULL OR UPPER(r.status) <> 'TERMINATED')")
    long countActiveNonAdmin(@Param("myId") Integer myId);
}