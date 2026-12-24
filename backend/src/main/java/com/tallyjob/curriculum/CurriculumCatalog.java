package com.tallyjob.curriculum;

import com.tallyjob.curriculum.internal.Resume;
import com.tallyjob.curriculum.internal.ResumeRepository;
import com.tallyjob.curriculum.internal.ResumeType;
import com.tallyjob.curriculum.internal.ResumeVersion;
import com.tallyjob.curriculum.internal.ResumeVersionRepository;
import com.tallyjob.shared.web.BadRequestException;
import com.tallyjob.shared.web.ConflictException;
import com.tallyjob.shared.web.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public facade for owner-scoped resume resolution, listing, creation, and version registration. */
@Service
public class CurriculumCatalog {
    private static final int MAX_EXTERNAL_REF_BYTES = 128;
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9A-Fa-f]{64}$");

    public record ResolvedResume(UUID resumeId, UUID resumeVersionId) {}

    public record ResumeVersionView(
            UUID id,
            UUID resumeId,
            int versionNumber,
            String contentHash,
            String storageKey,
            String description,
            Instant createdAt
    ) {}

    public record ResumeView(
            UUID id,
            String externalRef,
            String label,
            String resumeType,
            Instant archivedAt,
            Instant createdAt,
            Instant updatedAt,
            List<ResumeVersionView> versions
    ) {}

    private final ResumeRepository resumes;
    private final ResumeVersionRepository versions;

    public CurriculumCatalog(ResumeRepository resumes, ResumeVersionRepository versions) {
        this.resumes = resumes;
        this.versions = versions;
    }

    public ResolvedResume resolveByExternalRef(UUID userId, String externalRef) {
        if (userId == null || externalRef == null || externalRef.isBlank()) {
            return new ResolvedResume(null, null);
        }
        Optional<Resume> resume = resumes.findByUserIdAndExternalRef(userId, externalRef);
        if (resume.isEmpty()) {
            return new ResolvedResume(null, null);
        }
        UUID resumeId = resume.get().getId();
        UUID versionId = versions.findFirstByUserIdAndResumeIdOrderByVersionNumberDesc(userId, resumeId)
                .map(ResumeVersion::getId)
                .orElse(null);
        return new ResolvedResume(resumeId, versionId);
    }

    @Transactional(readOnly = true)
    public List<ResumeView> listResumes(UUID userId) {
        List<Resume> ownerResumes = resumes.findAllByUserIdOrderByCreatedAtAscIdAsc(userId);
        if (ownerResumes.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<ResumeVersionView>> versionsByResume = new LinkedHashMap<>();
        for (ResumeVersion version : versions.findAllByUserIdOrderByVersionNumberDesc(userId)) {
            versionsByResume
                    .computeIfAbsent(version.getResumeId(), ignored -> new ArrayList<>())
                    .add(toVersionView(version));
        }
        return ownerResumes.stream()
                .map(resume -> toResumeView(resume, versionsByResume.getOrDefault(resume.getId(), List.of())))
                .toList();
    }

    @Transactional
    public ResumeView createResume(UUID userId, String externalRef, String label, String resumeType) {
        if (label == null || label.isBlank()) {
            throw new BadRequestException("Resume label must not be blank");
        }
        String normalizedRef = null;
        if (externalRef != null) {
            if (externalRef.isBlank()) {
                throw new BadRequestException("Resume externalRef must not be blank when provided");
            }
            if (externalRef.getBytes(StandardCharsets.UTF_8).length > MAX_EXTERNAL_REF_BYTES) {
                throw new BadRequestException("Resume externalRef exceeds 128 UTF-8 bytes");
            }
            normalizedRef = externalRef;
        }
        ResumeType parsedType = null;
        if (resumeType != null && !resumeType.isBlank()) {
            try {
                parsedType = ResumeType.valueOf(resumeType);
            } catch (IllegalArgumentException invalid) {
                throw new BadRequestException("Invalid resumeType: " + resumeType);
            }
        }
        if (normalizedRef != null && resumes.findByUserIdAndExternalRef(userId, normalizedRef).isPresent()) {
            throw new ConflictException("Resume externalRef already exists for user");
        }
        Resume resume = new Resume(userId, label, normalizedRef);
        resume.setResumeType(parsedType);
        try {
            resume = resumes.save(resume);
        } catch (DataIntegrityViolationException conflict) {
            throw new ConflictException("Resume externalRef already exists for user");
        }
        return toResumeView(resume, List.of());
    }

    @Transactional
    public ResumeVersionView createVersion(
            UUID userId,
            UUID resumeId,
            String description,
            String contentHash,
            String storageKey
    ) {
        resumes.findByUserIdAndId(userId, resumeId)
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));

        String normalizedHash = normalizeBlank(contentHash);
        if (normalizedHash != null && !SHA256_PATTERN.matcher(normalizedHash).matches()) {
            throw new BadRequestException("contentHash must be a valid 64-character hexadecimal SHA-256");
        }
        int nextVersionNumber = versions.findFirstByUserIdAndResumeIdOrderByVersionNumberDesc(userId, resumeId)
                .map(existing -> existing.getVersionNumber() + 1)
                .orElse(1);
        ResumeVersion version = new ResumeVersion(
                userId,
                resumeId,
                nextVersionNumber,
                normalizedHash,
                normalizeBlank(storageKey),
                normalizeBlank(description)
        );
        try {
            version = versions.save(version);
        } catch (DataIntegrityViolationException conflict) {
            throw new ConflictException("Resume version conflict; please retry");
        }
        return toVersionView(version);
    }

    private static ResumeView toResumeView(Resume resume, List<ResumeVersionView> versions) {
        return new ResumeView(
                resume.getId(),
                resume.getExternalRef(),
                resume.getLabel(),
                resume.getResumeType() == null ? null : resume.getResumeType().name(),
                resume.getArchivedAt(),
                resume.getCreatedAt(),
                resume.getUpdatedAt(),
                List.copyOf(versions)
        );
    }

    private static ResumeVersionView toVersionView(ResumeVersion version) {
        return new ResumeVersionView(
                version.getId(),
                version.getResumeId(),
                version.getVersionNumber(),
                version.getContentHash(),
                version.getStorageKey(),
                version.getDescription(),
                version.getCreatedAt()
        );
    }

    private static String normalizeBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
