package com.tallyjob;

import static com.tallyjob.support.ImportFixtures.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.identity.internal.JwtTokenService;
import com.tallyjob.identity.internal.User;
import com.tallyjob.identity.internal.UserRepository;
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
class ReportingApiIT {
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
    @Autowired JwtTokenService jwtTokenService;

    @Test
    void returnsEmptyReportsPopulatedMetricsFiltersIsolationAndValidationErrors() throws Exception {
        String token = loginAndExtractToken();

        // 1. Empty base -> 200 OK with zeros and empty arrays/maps
        mockMvc.perform(get("/api/v1/reporting/overview").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(0))
                .andExpect(jsonPath("$.totalApplications").value(0))
                .andExpect(jsonPath("$.pendingReviewItems").value(0))
                .andExpect(jsonPath("$.advancedApplications").value(0))
                .andExpect(jsonPath("$.advancementRate").value(0.0))
                .andExpect(jsonPath("$.applicationsByStatus").isEmpty());

        mockMvc.perform(get("/api/v1/reporting/resumes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v1/reporting/platforms").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // 2. Register only resume 01 (leave 02 unregistered to verify preservation)
        mockMvc.perform(post("/api/v1/resumes")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalRef\":\"01\",\"label\":\"Java Backend\",\"resumeType\":\"JAVA_BACKEND\"}"))
                .andExpect(status().isCreated());

        // Import 2 ChatGPT analyses (January and March)
        ObjectNode chatJan = chatWithSkills(
                "rep-chat-1", "LINKEDIN", "2026-01-15T10:00:00Z", "2026-01-15", 90, 60,
                skill("Kubernetes", "REQUIRED", "NOT_DEMONSTRATED"),
                skill("Kafka", "REQUIRED", "PARTIAL"),
                skill("Java", "REQUIRED", "MATCHED")
        );
        upload(token, "chat-jan.json", chatJan);

        ObjectNode chatMar = chatWithSkills(
                "rep-chat-2", "LINKEDIN", "2026-03-20T10:00:00Z", "2026-03-20", 80, 70,
                skill(" kubernetes ", "REQUIRED", "NOT_DEMONSTRATED"),
                skill("GraphQL", "PREFERRED", "NOT_DEMONSTRATED")
        );
        upload(token, "chat-mar.json", chatMar);

        // Import Muse batch: 2 confirmed (01 in Jan, 02 in Mar) + 1 unconfirmed (REVIEW)
        ObjectNode museBatch = muse(
                museItem().put("company", "Alpha Co").put("title", "Java Dev")
                        .put("externalId", "rep-muse-1")
                        .put("jobUrl", "https://br.indeed.com/viewjob?jk=rep-muse-1")
                        .put("usedResumeId", "01")
                        .put("appliedAt", "2026-01-15"),
                museItem().put("company", "Beta Co").put("title", "AI Dev")
                        .put("externalId", "rep-muse-2")
                        .put("jobUrl", "https://br.indeed.com/viewjob?jk=rep-muse-2")
                        .put("usedResumeId", "02")
                        .put("appliedAt", "2026-03-20"),
                museItem().put("company", "Gamma Co").put("title", "Review Role")
                        .put("externalId", "rep-muse-3")
                        .put("jobUrl", "https://br.indeed.com/viewjob?jk=rep-muse-3")
                        .put("confirmedByUser", false)
        ).put("batchId", "rep-muse-batch");
        upload(token, "muse.json", museBatch);

        // Advance resume 01 application to INTERVIEW
        String appsBody = mockMvc.perform(get("/api/v1/applications")
                        .param("usedResumeExternalRef", "01")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String app01Id = objectMapper.readTree(appsBody).path("content").get(0).path("id").asText();

        mockMvc.perform(patch("/api/v1/applications/" + app01Id + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"INTERVIEW\",\"effectiveOn\":\"2026-01-20\"}"))
                .andExpect(status().isOk());

        // Validate overview (full range)
        mockMvc.perform(get("/api/v1/reporting/overview").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(4))
                .andExpect(jsonPath("$.totalApplications").value(2))
                .andExpect(jsonPath("$.pendingReviewItems").value(1))
                .andExpect(jsonPath("$.advancedApplications").value(1))
                .andExpect(jsonPath("$.advancementRate").value(50.0))
                .andExpect(jsonPath("$.applicationsByStatus.APPLIED").value(1))
                .andExpect(jsonPath("$.applicationsByStatus.INTERVIEW").value(1));

        // Validate resumes (01 registered, 02 unregistered preserved)
        mockMvc.perform(get("/api/v1/reporting/resumes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].externalRef").value("01"))
                .andExpect(jsonPath("$[0].label").value("Java Backend"))
                .andExpect(jsonPath("$[0].resumeType").value("JAVA_BACKEND"))
                .andExpect(jsonPath("$[0].recommendedCount").value(2))
                .andExpect(jsonPath("$[0].averageScore").value(85.0))
                .andExpect(jsonPath("$[0].applicationsCount").value(1))
                .andExpect(jsonPath("$[0].advancedApplicationsCount").value(1))
                .andExpect(jsonPath("$[0].advancementRate").value(100.0))
                .andExpect(jsonPath("$[1].externalRef").value("02"))
                .andExpect(jsonPath("$[1].label").isEmpty())
                .andExpect(jsonPath("$[1].resumeType").isEmpty())
                .andExpect(jsonPath("$[1].recommendedCount").value(0))
                .andExpect(jsonPath("$[1].averageScore").value(65.0))
                .andExpect(jsonPath("$[1].applicationsCount").value(1))
                .andExpect(jsonPath("$[1].advancedApplicationsCount").value(0))
                .andExpect(jsonPath("$[1].advancementRate").value(0.0));

        // Validate platforms
        mockMvc.perform(get("/api/v1/reporting/platforms").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].platform").value("INDEED"))
                .andExpect(jsonPath("$[0].jobsCount").value(2))
                .andExpect(jsonPath("$[0].applicationsCount").value(2))
                .andExpect(jsonPath("$[0].advancedApplicationsCount").value(1))
                .andExpect(jsonPath("$[0].advancementRate").value(50.0))
                .andExpect(jsonPath("$[1].platform").value("LINKEDIN"))
                .andExpect(jsonPath("$[1].jobsCount").value(2))
                .andExpect(jsonPath("$[1].applicationsCount").value(0));

        // Validate skill-gaps (MATCHED "Java" must be excluded; Kubernetes normalized to 2)
        mockMvc.perform(get("/api/v1/reporting/skill-gaps").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].skillName").value("Kubernetes"))
                .andExpect(jsonPath("$[0].requirementType").value("REQUIRED"))
                .andExpect(jsonPath("$[0].totalGapCount").value(2))
                .andExpect(jsonPath("$[0].notDemonstratedCount").value(2))
                .andExpect(jsonPath("$[0].partialCount").value(0));

        // 3. Date filters (January only) + requirementType + limit
        mockMvc.perform(get("/api/v1/reporting/overview")
                        .param("from", "2026-01-01")
                        .param("to", "2026-01-31")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(1))
                .andExpect(jsonPath("$.totalApplications").value(1))
                .andExpect(jsonPath("$.advancedApplications").value(1))
                .andExpect(jsonPath("$.advancementRate").value(100.0));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps")
                        .param("requirementType", "PREFERRED")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].skillName").value("GraphQL"));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps")
                        .param("requirementType", "REQUIRED")
                        .param("limit", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].skillName").value("Kubernetes"));

        // 4. Isolation for another user
        User other = users.save(new User("reporting-other-" + UUID.randomUUID(), "Other"));
        String otherToken = jwtTokenService.issueToken(other.getId()).accessToken();
        mockMvc.perform(get("/api/v1/reporting/overview").header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(0))
                .andExpect(jsonPath("$.totalApplications").value(0))
                .andExpect(jsonPath("$.pendingReviewItems").value(0));
        mockMvc.perform(get("/api/v1/reporting/skill-gaps").header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // 401 without JWT
        mockMvc.perform(get("/api/v1/reporting/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/reporting/resumes")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/reporting/platforms")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/reporting/skill-gaps")).andExpect(status().isUnauthorized());

        // 400 validation errors (ProblemDetail)
        mockMvc.perform(get("/api/v1/reporting/overview")
                        .param("from", "2026-05-01")
                        .param("to", "2026-01-01")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps")
                        .param("limit", "0")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps")
                        .param("limit", "51")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/api/v1/reporting/skill-gaps")
                        .param("requirementType", "INVALID")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private void upload(String token, String filename, ObjectNode payload) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, MediaType.APPLICATION_JSON_VALUE, bytes(payload));
        mockMvc.perform(multipart("/api/v1/imports")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated());
    }

    private String loginAndExtractToken() throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"synthetic-admin\",\"password\":\"synthetic-test-password\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("accessToken").asText();
    }

    private static ObjectNode chatWithSkills(
            String externalId,
            String platform,
            String analyzedAt,
            String postedAt,
            int score01,
            int score02,
            ObjectNode... skills
    ) {
        ObjectNode root = chatgpt();
        ((ObjectNode) root.path("metadata"))
                .put("aiProvider", "OPENAI")
                .put("analyzedAt", analyzedAt);
        ((ObjectNode) root.path("job"))
                .put("company", "Synthetic Co " + externalId)
                .put("title", "Engineer " + externalId)
                .put("source", platform)
                .put("applicationPlatform", platform)
                .put("externalId", externalId)
                .put("jobUrl", "https://example.invalid/jobs/" + externalId)
                .put("postedAt", postedAt);
        ObjectNode analysis = (ObjectNode) root.path("analysis");
        analysis.put("recommendedResumeId", "01").put("recommendApplication", true);
        ((ObjectNode) analysis.at("/resumeScores/0")).put("score", score01);
        ((ObjectNode) analysis.at("/resumeScores/1")).put("score", score02);
        ArrayNode skillsArray = analysis.withArray("skills");
        for (ObjectNode skill : skills) {
            skillsArray.add(skill);
        }
        return root;
    }

    private ObjectNode skill(String name, String requirementType, String status) {
        return objectMapper.createObjectNode()
                .put("name", name)
                .put("requirementType", requirementType)
                .put("status", status)
                .putNull("requirementGroup")
                .putNull("evidence");
    }
}
