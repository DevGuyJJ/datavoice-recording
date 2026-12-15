package com.datavoice.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Real PostGIS via Testcontainers (needs Docker). RabbitMQ listeners are switched off. */
@SpringBootTest(properties = {
        "POSTGRES_DB=test", "POSTGRES_USER=test", "POSTGRES_PASSWORD=test",
        "RABBITMQ_DEFAULT_USER=test", "RABBITMQ_DEFAULT_PASS=test",
        "BOOTSTRAP_ADMIN_PASSWORD=admin-test-pw", "BOOTSTRAP_ANALYST_PASSWORD=analyst-test-pw",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    protected static final Path STORAGE;

    static {
        POSTGRES.start();
        try {
            STORAGE = Files.createTempDirectory("datavoice-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("datavoice.storage.base-dir", STORAGE::toString);
    }
}
