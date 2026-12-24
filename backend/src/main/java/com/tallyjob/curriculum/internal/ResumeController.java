package com.tallyjob.curriculum.internal;

import com.tallyjob.curriculum.CurriculumCatalog;
import com.tallyjob.identity.CurrentUserProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/resumes")
public class ResumeController {
    public record CreateResumeRequest(String externalRef, @NotBlank String label, String resumeType) {}
    public record CreateResumeVersionRequest(String description, String contentHash, String storageKey) {}

    private final CurrentUserProvider currentUserProvider;
    private final CurriculumCatalog curriculum;

    public ResumeController(CurrentUserProvider currentUserProvider, CurriculumCatalog curriculum) {
        this.currentUserProvider = currentUserProvider;
        this.curriculum = curriculum;
    }

    @GetMapping
    public List<CurriculumCatalog.ResumeView> list() {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return curriculum.listResumes(userId);
    }

    @PostMapping
    public ResponseEntity<CurriculumCatalog.ResumeView> create(@Valid @RequestBody CreateResumeRequest request) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        CurriculumCatalog.ResumeView created = curriculum.createResume(
                userId, request.externalRef(), request.label(), request.resumeType());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/{resumeId}/versions")
    public ResponseEntity<CurriculumCatalog.ResumeVersionView> createVersion(
            @PathVariable UUID resumeId,
            @Valid @RequestBody CreateResumeVersionRequest request
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        CurriculumCatalog.ResumeVersionView created = curriculum.createVersion(
                userId, resumeId, request.description(), request.contentHash(), request.storageKey());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
