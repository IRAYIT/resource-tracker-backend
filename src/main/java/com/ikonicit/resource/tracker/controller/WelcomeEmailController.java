package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.service.WelcomeEmailService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/resource")
public class WelcomeEmailController {

    private final WelcomeEmailService welcomeEmailService;

    public WelcomeEmailController(WelcomeEmailService welcomeEmailService) {
        this.welcomeEmailService = welcomeEmailService;
    }

    @PostMapping("/{id}/welcome-email")
    public ResponseEntity<Map<String, Boolean>> resend(@PathVariable("id") Integer id) {
        return ResponseEntity.ok(Map.of("sent", welcomeEmailService.resend(id)));
    }
}