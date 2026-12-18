package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.DashboardInsightsDTO;
import com.ikonicit.resource.tracker.dto.DashboardSummaryDTO;
import com.ikonicit.resource.tracker.service.DashboardInsightsService;
import com.ikonicit.resource.tracker.security.CurrentUser;
import com.ikonicit.resource.tracker.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.ikonicit.resource.tracker.dto.OpeningDashboardDTO;
import org.springframework.web.bind.annotation.PathVariable;
import com.ikonicit.resource.tracker.dto.UserOverviewDTO;
import com.ikonicit.resource.tracker.service.UserOverviewService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import java.time.LocalDate;

/**
 * GET /api/v1/dashboard/summary - one call, role-aware.
 * SecurityConfig's default rule (any signed-in role) already covers this path.
 */
@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;
    private final UserOverviewService userOverviewService;
    private final DashboardInsightsService insightsService;

    @GetMapping("/summary")
    public ResponseEntity<DashboardSummaryDTO> summary() {
        return ResponseEntity.ok(dashboardService.summary(CurrentUser.get()));
    }

    /** Extra dashboard cards; sections are filled per role, employees get all-null. */
    @GetMapping("/insights")
    public ResponseEntity<DashboardInsightsDTO> insights() {
        return ResponseEntity.ok(insightsService.insights(CurrentUser.get()));
    }

    @GetMapping("/opening/{openingId}")
    public ResponseEntity<OpeningDashboardDTO> openingSummary(@PathVariable Integer openingId) {
        return ResponseEntity.ok(dashboardService.openingSummary(openingId));
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<UserOverviewDTO> userOverview(
            @PathVariable Integer userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(userOverviewService.overview(userId, from, to, CurrentUser.get()));
    }
}