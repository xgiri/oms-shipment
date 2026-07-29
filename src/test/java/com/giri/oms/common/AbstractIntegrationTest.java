package com.giri.oms.common;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Same "start once in a static initializer, not @Container" shape as
 * product-service's/oms-main's AbstractIntegrationTest — see there for the
 * full explanation of why @Container/@Testcontainers breaks test-context
 * caching across more than one test class.
 * <p>
 * No Redis container here, unlike product-service's version — this service
 * has no caching at all (see pom.xml's note on why spring-boot-starter-data-redis
 * was dropped, not carried over), so there's nothing for a Redis container
 * to back in tests.
 * <p>
 * Requires Docker to be running wherever these tests execute.
 */
@Tag("integration")
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES;
    public static final KafkaContainer KAFKA;

    static {
        POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
        POSTGRES.start();

        KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));
        KAFKA.start();
    }

    @DynamicPropertySource
    static void registerDatasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("app.kafka.outbox.poll-interval-ms", () -> 100000L);
    }
}
