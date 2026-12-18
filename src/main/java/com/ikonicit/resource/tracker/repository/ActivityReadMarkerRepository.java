package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.ActivityReadMarker;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ActivityReadMarkerRepository extends JpaRepository<ActivityReadMarker, Integer> {
}