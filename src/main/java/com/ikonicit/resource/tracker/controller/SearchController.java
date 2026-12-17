package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.SearchSuggestionsDTO;
import com.ikonicit.resource.tracker.security.CurrentUser;
import com.ikonicit.resource.tracker.service.SearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/search/suggest - live suggestions for the dashboard search box.
 * SecurityConfig's default rule (any signed-in role) already covers this path;
 * what each role may find is decided in SearchService.
 * POST (not GET) so the typed name / e-mail never lands in URLs or access logs.
 */
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    public record SearchRequest(String q, Integer limit) {
    }

    @PostMapping("/suggest")
    public ResponseEntity<SearchSuggestionsDTO> suggest(@RequestBody SearchRequest request) {
        return ResponseEntity.ok(searchService.suggest(request.q(), request.limit(), CurrentUser.get()));
    }
}