package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.Credentials;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CredentialsRepository extends JpaRepository<Credentials, Integer> {
//    Credentials findByEmailAndPassword(String email, String password);

    @Query("SELECT c FROM Credentials c LEFT JOIN c.resource r WHERE c.email = :email " +
            "ORDER BY CASE WHEN r.status = 'TERMINATED' THEN 1 ELSE 0 END, c.id DESC")
    List<Credentials> findAllByEmailActiveFirst(@Param("email") String email);

    default Credentials findByEmail(String email) {
        List<Credentials> all = findAllByEmailActiveFirst(email);
        return all.isEmpty() ? null : all.get(0);
    }

    boolean existsByEmailIgnoreCase(String email);
}
