package com.tallyjob;

import static com.tallyjob.support.ImportFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.identity.internal.JwtTokenService;
import com.tallyjob.identity.internal.User;
import com.tallyjob.identity.internal.UserRepository;
import com.tallyjob.opportunity.internal.Job;
import com.tallyjob.opportunity.internal.JobRepository;
import com.tallyjob.shared.domain.Platform;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RestApiCoreIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configuration(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("tallyjob.imports.storage-directory", () -> storage.toString());
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired JobRepository jobs;
    @Autowired JwtTokenService jwtTokenService;

    @Test
    void endToEndFlowResumesImportsJobsApplicationsAndSecurity() throws Exception {
        String token = loginAndExtractToken();

        // 1. Create resumes 01 and 02, plus versions 1 and 2 on resume 01
        String resume01Body = mockMvc.perform(post("/api/v1/resumes")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalRef\":\"01\",\"label\":\"Java Backend\",\"resumeType\":\"JAVA_BACKEND\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.externalRef").value("01"))
                .andExpect(jsonPath("$.resumeType").value("JAVA_BACKEND"))
                .andReturn().getResponse().getContentAsString();
        String resume01Id = objectMapper.readTree(resume01Body).path("id").asText();

        mockMvc.perform(post("/api/v1/resumes")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalRef\":\"02\",\"label\":\"AI Engineer\",\"resumeType\":\"ARTIFICIAL_INTELLIGENCE\"}"))
                .andExpect(status().isCreated());

        // Duplicate externalRef -> 409 Conflict
        mockMvc.perform(post("/api/v1/resumes")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalRef\":\"01\",\"label\":\"Duplicate\",\"resumeType\":\"JAVA_BACKEND\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(post("/api/v1/resumes/" + resume01Id + "/versions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"v1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(1));

        String v2Body = mockMvc.perform(post("/api/v1/resumes/" + resume01Id + "/versions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"v2\",\"contentHash\":\"" + "a".repeat(64) + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(2))
                .andReturn().getResponse().getContentAsString();
        String v2Id = objectMapper.readTree(v2Body).path("id").asText();

        mockMvc.perform(get("/api/v1/resumes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].versions.length()").value(2))
                .andExpect(jsonPath("$[0].versions[0].versionNumber").value(2));

        // 2. Upload ChatGPT ANALYZED (process=true) -> 201 Created
        ObjectNode chatPayload = enrichedChatGpt("e2e-chat-1", "Synthetic Alpha", "Senior Java Dev");
        byte[] chatBytes = bytes(chatPayload);
        MockMultipartFile chatFile = new MockMultipartFile(
                "file", "chatgpt.json", MediaType.APPLICATION_JSON_VALUE, chatBytes);

        String chatUploadBody = mockMvc.perform(multipart("/api/v1/imports")
                        .file(chatFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.contractType").value("CHATGPT_INDIVIDUAL"))
                .andExpect(jsonPath("$.repeatedFile").value(false))
                .andExpect(jsonPath("$.importedCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String chatBatchId = objectMapper.readTree(chatUploadBody).path("id").asText();

        // Repeated upload -> 200 OK with repeatedFile=true
        mockMvc.perform(multipart("/api/v1/imports")
                        .file(chatFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(chatBatchId))
                .andExpect(jsonPath("$.repeatedFile").value(true))
                .andExpect(jsonPath("$.processedCount").value(0));

        // 3. Upload Muse batch (1 confirmed, 1 unconfirmed -> REVIEW) -> PARTIAL
        ObjectNode museBatch = muse(
                museItem().put("company", "Synthetic Beta").put("title", "Backend Engineer")
                        .put("externalId", "e2e-muse-1")
                        .put("jobUrl", "https://br.indeed.com/viewjob?jk=e2e-muse-1")
                        .put("salaryExpectation", 9500)
                        .put("applicationActor", "MUSE"),
                museItem().put("company", "Synthetic Gamma").put("title", "Pending Review Job")
                        .put("externalId", "e2e-muse-2")
                        .put("jobUrl", "https://br.indeed.com/viewjob?jk=e2e-muse-2")
                        .put("confirmedByUser", false)
        ).put("batchId", "e2e-muse-batch");

        MockMultipartFile museFile = new MockMultipartFile(
                "file", "muse.json", MediaType.APPLICATION_JSON_VALUE, bytes(museBatch));

        String museUploadBody = mockMvc.perform(multipart("/api/v1/imports")
                        .file(museFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.reviewCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String museBatchId = objectMapper.readTree(museUploadBody).path("id").asText();

        // Check imports list, detail, and review queue
        mockMvc.perform(get("/api/v1/imports").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/v1/imports/" + museBatchId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].status").value("IMPORTED"))
                .andExpect(jsonPath("$.items[1].status").value("REVIEW"));

        mockMvc.perform(get("/api/v1/imports/review").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].company").value("Synthetic Gamma"))
                .andExpect(jsonPath("$.content[0].title").value("Pending Review Job"));

        // 4. Jobs filters, detail, and disposition
        String jobsWithAppBody = mockMvc.perform(get("/api/v1/jobs")
                        .param("hasApplication", "true")
                        .param("sourcePlatform", "INDEED")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].company").value("Synthetic Beta"))
                .andExpect(jsonPath("$.content[0].applicationStatus").value("APPLIED"))
                .andReturn().getResponse().getContentAsString();
        JsonNode appliedJob = objectMapper.readTree(jobsWithAppBody).path("content").get(0);
        String appliedJobId = appliedJob.path("id").asText();
        String applicationId = appliedJob.path("applicationId").asText();

        String jobsWithoutAppBody = mockMvc.perform(get("/api/v1/jobs")
                        .param("search", "alpha")
                        .param("hasApplication", "false")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].company").value("Synthetic Alpha"))
                .andReturn().getResponse().getContentAsString();
        String analyzedJobId = objectMapper.readTree(jobsWithoutAppBody).path("content").get(0).path("id").asText();

        mockMvc.perform(get("/api/v1/jobs/" + analyzedJobId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job.description").value("Synthetic description"))
                .andExpect(jsonPath("$.analyses.length()").value(1))
                .andExpect(jsonPath("$.analyses[0].recommendedResumeVersionId").value(v2Id))
                .andExpect(jsonPath("$.application").isEmpty());

        // Disposition SAVED/SKIPPED on job without application -> 200 OK with USER source
        mockMvc.perform(patch("/api/v1/jobs/" + analyzedJobId + "/disposition")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"disposition\":\"SKIPPED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disposition").value("SKIPPED"))
                .andExpect(jsonPath("$.fieldSources.disposition.source").value("USER"));

        // Disposition SKIPPED on job WITH application -> 409 Conflict
        mockMvc.perform(patch("/api/v1/jobs/" + appliedJobId + "/disposition")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"disposition\":\"SKIPPED\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 5. Applications list, detail, status transition, and no-op
        mockMvc.perform(get("/api/v1/applications")
                        .param("status", "APPLIED")
                        .param("applicationPlatform", "INDEED")
                        .param("usedResumeExternalRef", "01")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].company").value("Synthetic Beta"))
                .andExpect(jsonPath("$.content[0].title").value("Backend Engineer"))
                .andExpect(jsonPath("$.content[0].usedResumeVersionId").value(v2Id));

        mockMvc.perform(patch("/api/v1/applications/" + applicationId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"INTERVIEW\",\"effectiveOn\":\"2026-12-23\",\"notes\":\"Technical interview\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.status").value("INTERVIEW"))
                .andExpect(jsonPath("$.application.history.length()").value(2))
                .andExpect(jsonPath("$.application.history[1].eventType").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.application.history[1].recordedBy").value("USER"))
                .andExpect(jsonPath("$.application.history[1].changes.notes").value("Technical interview"));

        // Repeating same status must be a no-op (history length stays 2)
        mockMvc.perform(patch("/api/v1/applications/" + applicationId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"INTERVIEW\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.history.length()").value(2));

        mockMvc.perform(get("/api/v1/applications/" + applicationId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job.company").value("Synthetic Beta"))
                .andExpect(jsonPath("$.application.history.length()").value(2));
    }

    @Test
    void supportsDeferredProcessingAndRejectsIneligibleOrInvalidRequestsAndCrossTenantAccess() throws Exception {
        String token = loginAndExtractToken();

        // Upload with process=false, then trigger manual /process
        ObjectNode museBatch = muse(museItem()
                .put("company", "Deferred Co").put("title", "Deferred Role")
                .put("externalId", "def-1")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=def-1"))
                .put("batchId", "deferred-batch");
        MockMultipartFile deferredFile = new MockMultipartFile(
                "file", "deferred.json", MediaType.APPLICATION_JSON_VALUE, bytes(museBatch));

        String uploadBody = mockMvc.perform(multipart("/api/v1/imports")
                        .file(deferredFile)
                        .param("process", "false")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.processedCount").value(0))
                .andReturn().getResponse().getContentAsString();
        String deferredBatchId = objectMapper.readTree(uploadBody).path("id").asText();

        mockMvc.perform(post("/api/v1/imports/" + deferredBatchId + "/process")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.importedCount").value(1));

        // Invalid batch -> /process returns 409 Conflict
        MockMultipartFile badFile = new MockMultipartFile(
                "file", "bad.json", MediaType.APPLICATION_JSON_VALUE, "{invalid".getBytes());
        String badBody = mockMvc.perform(multipart("/api/v1/imports")
                        .file(badFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INVALID"))
                .andReturn().getResponse().getContentAsString();
        String badBatchId = objectMapper.readTree(badBody).path("id").asText();

        mockMvc.perform(post("/api/v1/imports/" + badBatchId + "/process")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // Empty file -> 400 Bad Request
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.json", MediaType.APPLICATION_JSON_VALUE, new byte[0]);
        mockMvc.perform(multipart("/api/v1/imports")
                        .file(emptyFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 401 without JWT on core endpoints
        mockMvc.perform(get("/api/v1/imports")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/imports/review")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/resumes")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/jobs")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/applications")).andExpect(status().isUnauthorized());

        // Cross-tenant isolation: other user's job returns 404
        User other = users.save(new User("other-" + UUID.randomUUID(), "Other"));
        Job otherJob = new Job(other.getId());
        otherJob.setSourcePlatform(Platform.INDEED);
        otherJob.setCompany("Other User Co");
        otherJob = jobs.save(otherJob);
        String otherToken = jwtTokenService.issueToken(other.getId()).accessToken();

        mockMvc.perform(get("/api/v1/jobs/" + otherJob.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/v1/jobs/" + otherJob.getId()).header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job.company").value("Other User Co"));

        // Nonexistent IDs -> 404
        UUID missing = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/imports/" + missing).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/imports/" + missing + "/process").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/applications/" + missing).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/resumes/" + missing + "/versions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"missing\"}"))
                .andExpect(status().isNotFound());

        // Invalid contentHash and enum -> 400 Bad Request
        String resumeBody = mockMvc.perform(post("/api/v1/resumes")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalRef\":\"99\",\"label\":\"Temp\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String resumeId = objectMapper.readTree(resumeBody).path("id").asText();
        mockMvc.perform(post("/api/v1/resumes/" + resumeId + "/versions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentHash\":\"not-a-sha256\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/jobs")
                        .param("workModel", "INVALID")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        assertThat(storage).exists();
    }

    private String loginAndExtractToken() throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"synthetic-admin\",\"password\":\"synthetic-test-password\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("accessToken").asText();
    }

    private static ObjectNode enrichedChatGpt(String externalId, String company, String title) {
        ObjectNode root = chatgpt();
        ObjectNode metadata = (ObjectNode) root.path("metadata");
        metadata.put("aiProvider", "OPENAI").put("aiModel", "synthetic-model")
                .put("analyzedAt", "2026-12-23T12:00:00Z");
        ObjectNode job = (ObjectNode) root.path("job");
        job.put("company", company).put("title", title)
                .put("source", "INDEED").put("applicationPlatform", "INDEED")
                .put("externalId", externalId)
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=" + externalId)
                .put("workModel", "REMOTE").put("seniority", "SENIOR")
                .put("description", "Synthetic description");
        ObjectNode analysis = (ObjectNode) root.path("analysis");
        analysis.put("recommendedResumeId", "01").put("recommendApplication", true)
                .put("applicationPriority", "HIGH");
        ((ObjectNode) analysis.at("/resumeScores/0")).put("score", 92);
        return root;
    }
}
