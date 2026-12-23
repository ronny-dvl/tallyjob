package com.tallyjob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.identity.internal.User;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class BackendBootstrapIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired TestRestTemplate http;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate transactions;

    @Test
    void applicationStartsWithPostgreSQLAndValidatedJpaMapping() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.isValid(5)).isTrue();
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(entityManager.getMetamodel().entity(User.class)).isNotNull();
    }

    @Test
    void flywayCreatesCoreTablesAndItsTechnicalHistoryAndIsRepeatable() {
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("9");
        assertThat(flyway.info().applied()).hasSize(9);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                """, String.class);
        assertThat(tables).containsExactlyInAnyOrder(
                "users", "jobs", "resumes", "resume_versions", "applications", "import_batches",
                "import_items", "job_analyses", "application_history", "flyway_schema_history");
    }

    @Test
    void usersSchemaPreservesTypesNullabilityDefaultsAndUniqueIdentity() {
        Map<String, String> types = jdbc.query("""
                SELECT column_name, data_type FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'users'
                """, result -> {
                    Map<String, String> columns = new java.util.HashMap<>();
                    while (result.next()) columns.put(result.getString(1), result.getString(2));
                    return columns;
                });
        assertThat(types).containsExactlyInAnyOrderEntriesOf(Map.of(
                "id", "uuid", "auth_subject", "text", "display_name", "text",
                "active", "boolean", "created_at", "timestamp with time zone",
                "updated_at", "timestamp with time zone", "lock_version", "bigint"));
        assertThat(jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'users' AND is_nullable = 'YES'
                """, String.class)).containsExactly("display_name");

        UUID id = UUID.randomUUID();
        String subject = "synthetic-" + id;
        jdbc.update("""
                INSERT INTO users (id, auth_subject, created_at, updated_at)
                VALUES (?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, id, subject);
        assertThat(jdbc.queryForObject("SELECT active FROM users WHERE id = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT lock_version FROM users WHERE id = ?", Long.class, id)).isZero();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO users (id, auth_subject, created_at, updated_at)
                VALUES (?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), subject)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void jpaGeneratesUuidAndAuditsUpdatesWithOptimisticVersioning() {
        User user = new User("synthetic-" + UUID.randomUUID(), null);
        transactions.executeWithoutResult(status -> entityManager.persist(user));
        assertThat(user.getId()).isNotNull();
        assertThat(user.getCreatedAt()).isNotNull();
        assertThat(user.getUpdatedAt()).isEqualTo(user.getCreatedAt());
        assertThat(user.getLockVersion()).isZero();

        transactions.executeWithoutResult(status -> {
            User managed = entityManager.find(User.class, user.getId());
            managed.changeDisplayName("Synthetic display name");
        });
        User updated = transactions.execute(status -> entityManager.find(User.class, user.getId()));
        assertThat(updated.getLockVersion()).isEqualTo(1);
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(updated.getCreatedAt());
        assertThat(updated.getCreatedAt()).isEqualTo(user.getCreatedAt());
    }

    @Test
    void healthIsUpWithoutExposingComponentsOrUserEndpoints() {
        var health = http.getForEntity("/actuator/health", JsonNode.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).isNotNull();
        assertThat(health.getBody().size()).isEqualTo(1);
        assertThat(health.getBody().path("status").asText()).isEqualTo("UP");

        HttpHeaders loginHeaders = new HttpHeaders();
        loginHeaders.setContentType(MediaType.APPLICATION_JSON);
        var login = http.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"username\":\"synthetic-admin\",\"password\":\"synthetic-test-password\"}", loginHeaders),
                JsonNode.class
        );
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = login.getBody().path("accessToken").asText();
        HttpHeaders authHeaders = new HttpHeaders();
        authHeaders.setBearerAuth(token);

        for (String path : List.of("/users", "/api/users", "/jobs", "/applications", "/resumes",
                "/import-batches", "/job-analyses", "/application-history", "/actuator/env", "/actuator/mappings")) {
            assertThat(http.getForEntity(path, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(http.exchange(path, HttpMethod.GET, new HttpEntity<>(authHeaders), String.class).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
    }
}
