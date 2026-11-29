package com.dkp.content.service;

import com.dkp.content.dto.ContentRequest;
import com.dkp.content.dto.ContentResponse;
import com.dkp.content.dto.PermissionCheckResponse;
import com.dkp.content.entity.Content;
import com.dkp.content.exception.AccessServiceUnavailableException;
import com.dkp.content.exception.ContentNotFoundException;
import com.dkp.content.repository.ContentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class ContentService {

    private final ContentRepository contentRepository;
    private final RestClient restClient;

    @Value("${access-service.url:http://localhost:8083}")
    private String accessServiceUrl;

    public ContentService(ContentRepository contentRepository, RestClient restClient) {
        this.contentRepository = contentRepository;
        this.restClient = restClient;
    }

    /**
     * Add new digital academic resource.
     */
    public ContentResponse createContent(ContentRequest request) {
        Content content = new Content();
        content.setTitle(request.getTitle().trim());
        content.setAuthor(request.getAuthor().trim());
        content.setContentType(request.getContentType().trim());
        content.setCategory(request.getCategory().trim());
        content.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        content.setResourceUrl(request.getResourceUrl().trim());

        Content saved = contentRepository.save(content);
        return mapToResponse(saved, true);
    }

    /**
     * Retrieve all available digital resources.
     */
    public List<ContentResponse> getAllContents() {
        return contentRepository.findAll().stream()
                .map(content -> mapToResponse(content, false))
                .collect(Collectors.toList());
    }

    /**
     * Retrieve a specific resource by ID.
     */
    public ContentResponse getContentById(Long id, String jwt) {
        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ContentNotFoundException("Content not found with id: " + id));
        return mapToResponse(content, hasActivePermission(id, jwt));
    }

    /**
     * Update an existing resource.
     */
    public ContentResponse updateContent(Long id, ContentRequest request) {
        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ContentNotFoundException("Content not found with id: " + id));

        content.setTitle(request.getTitle().trim());
        content.setAuthor(request.getAuthor().trim());
        content.setContentType(request.getContentType().trim());
        content.setCategory(request.getCategory().trim());
        content.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        content.setResourceUrl(request.getResourceUrl().trim());

        Content updated = contentRepository.save(content);
        return mapToResponse(updated, true);
    }

    /**
     * Delete resource by ID.
     */
    public void deleteContent(Long id) {
        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ContentNotFoundException("Content not found with id: " + id));
        contentRepository.delete(content);
    }

    /**
     * Search resources by keyword (matches title, author, or category).
     */
    public List<ContentResponse> searchContent(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return getAllContents();
        }
        return contentRepository.searchByKeyword(keyword.trim()).stream()
                .map(content -> mapToResponse(content, false))
                .collect(Collectors.toList());
    }

    private boolean hasActivePermission(Long contentId, String jwt) {
        try {
            PermissionCheckResponse response = restClient.get()
                    .uri(accessServiceUrl + "/api/access/permission-check/{contentId}", contentId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                    .retrieve()
                    .body(PermissionCheckResponse.class);
            if (response == null || response.allowed() == null) {
                throw new AccessServiceUnavailableException();
            }
            return response.allowed();
        } catch (RestClientException exception) {
            throw new AccessServiceUnavailableException();
        }
    }

    private ContentResponse mapToResponse(Content content, boolean includeResourceUrl) {
        return new ContentResponse(
                content.getId(),
                content.getTitle(),
                content.getAuthor(),
                content.getContentType(),
                content.getCategory(),
                content.getDescription(),
                includeResourceUrl ? content.getResourceUrl() : null
        );
    }
}
