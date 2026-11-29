package com.dkp.content.controller;

import com.dkp.content.dto.ContentRequest;
import com.dkp.content.dto.ContentResponse;
import com.dkp.content.service.ContentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/content")
public class ContentController {

    private final ContentService contentService;

    public ContentController(ContentService contentService) {
        this.contentService = contentService;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP"));
    }

    /**
     * Create a new digital academic resource.
     */
    @PostMapping
    public ResponseEntity<ContentResponse> createContent(@Valid @RequestBody ContentRequest request) {
        ContentResponse created = contentService.createContent(request);
        return new ResponseEntity<>(created, HttpStatus.CREATED);
    }

    /**
     * Retrieve all academic resources.
     */
    @GetMapping
    public ResponseEntity<List<ContentResponse>> getAllContents() {
        return ResponseEntity.ok(contentService.getAllContents());
    }

    /**
     * Search academic resources by keyword (title, author, category).
     */
    @GetMapping("/search")
    public ResponseEntity<List<ContentResponse>> searchContent(@RequestParam(value = "keyword", required = false, defaultValue = "") String keyword) {
        return ResponseEntity.ok(contentService.searchContent(keyword));
    }

    /**
     * Retrieve a specific resource by ID.
     */
    @GetMapping("/{id:[0-9]+}")
    public ResponseEntity<ContentResponse> getContentById(
            @PathVariable("id") Long id,
            JwtAuthenticationToken authentication) {
        return ResponseEntity.ok(contentService.getContentById(
                id, authentication.getToken().getTokenValue()));
    }

    /**
     * Update an existing resource by ID.
     */
    @PutMapping("/{id}")
    public ResponseEntity<ContentResponse> updateContent(@PathVariable("id") Long id, @Valid @RequestBody ContentRequest request) {
        return ResponseEntity.ok(contentService.updateContent(id, request));
    }

    /**
     * Delete a resource by ID.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> deleteContent(@PathVariable("id") Long id) {
        contentService.deleteContent(id);
        return ResponseEntity.ok(Map.of(
                "message", "Content deleted successfully",
                "id", id
        ));
    }
}
