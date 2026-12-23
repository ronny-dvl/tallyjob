package com.tallyjob.curriculum;

import com.tallyjob.curriculum.internal.Resume;
import com.tallyjob.curriculum.internal.ResumeRepository;
import com.tallyjob.curriculum.internal.ResumeVersion;
import com.tallyjob.curriculum.internal.ResumeVersionRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Public facade for owner-scoped resume resolution during import processing. */
@Service
public class CurriculumCatalog {
    public record ResolvedResume(UUID resumeId, UUID resumeVersionId) {}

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
}
