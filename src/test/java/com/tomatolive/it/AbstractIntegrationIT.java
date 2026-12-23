package com.tomatolive.it;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

/**
 * Singleton containers: the containers start once per JVM and are not stopped after each test
 * class, so the cached Spring context keeps a valid PostgreSQL port across all IT classes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
public abstract class AbstractIntegrationIT {

  protected static final String TEST_WEBHOOK_SECRET = "whsec_aiopen_r2_test";

  @Autowired private StringRedisTemplate stringRedisTemplate;

  /**
   * Flush Redis before each test so riders left online by earlier tests (GEO index and heartbeat)
   * are not picked as dispatch candidates by later tests.
   */
  @BeforeEach
  void clearRedisState() {
    stringRedisTemplate.execute(
        (RedisCallback<Object>)
            connection -> {
              connection.serverCommands().flushDb();
              return null;
            });
  }

  static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
          .withDatabaseName("tomatolive")
          .withUsername("tomatolive")
          .withPassword("tomatolive");

  static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

  static final RabbitMQContainer RABBITMQ =
      new RabbitMQContainer(DockerImageName.parse("rabbitmq:3.13-alpine"));

  static {
    Startables.deepStart(List.of(POSTGRES, REDIS, RABBITMQ)).join();
  }

  @DynamicPropertySource
  static void registerProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add(
        "spring.data.redis.url",
        () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    registry.add("spring.rabbitmq.addresses", RABBITMQ::getAmqpUrl);
    registry.add("tomato.eval.enable-actors", () -> "true");
    registry.add("tomato.payment.webhook-secret", () -> TEST_WEBHOOK_SECRET);
    registry.add("tomato.jwt.secret", () -> "integration-test-jwt-secret-key-minimum-32-bytes!");
    registry.add("tomato.dispatch.worker-enabled", () -> "false");
  }
}
