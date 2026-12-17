package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.ChannelPageDTO;
import com.ikonicit.resource.tracker.dto.ChannelSummaryDTO;
import com.ikonicit.resource.tracker.dto.ChannelsDTO;
import com.ikonicit.resource.tracker.security.CurrentUser;
import com.ikonicit.resource.tracker.service.CandidateChannelService;
import com.ikonicit.resource.tracker.service.CandidateChannelService.Channel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Separate, read-only APIs for the three candidate channels (never mixed):
 *   GET /api/v1/dashboard/channels                                   all channels this role may see
 *   GET /api/v1/dashboard/channels/{channel}                         one channel: totals per stage + newest 5
 *   GET /api/v1/dashboard/channels/{channel}/candidates?status=&page=&size=   the people behind a number
 * {channel} = job-applications | employee-referrals | vendor-candidates
 * Job applications / referrals: Admin, HR, Manager. Vendor candidates: Admin, HR.
 */
@RestController
@RequestMapping("/api/v1/dashboard/channels")
public class CandidateChannelController {

    private final CandidateChannelService service;

    public CandidateChannelController(CandidateChannelService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<ChannelsDTO> all() {
        return ResponseEntity.ok(service.all(CurrentUser.get()));
    }

    @GetMapping("/{channel}")
    public ResponseEntity<ChannelSummaryDTO> summary(@PathVariable String channel) {
        return ResponseEntity.ok(service.summary(Channel.of(channel), CurrentUser.get()));
    }

    @GetMapping("/{channel}/candidates")
    public ResponseEntity<ChannelPageDTO> candidates(@PathVariable String channel,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.candidates(Channel.of(channel), status, page, size, CurrentUser.get()));
    }
}
