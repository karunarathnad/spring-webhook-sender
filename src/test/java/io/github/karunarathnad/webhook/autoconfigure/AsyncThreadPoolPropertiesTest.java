package io.github.karunarathnad.webhook.autoconfigure;

import io.github.karunarathnad.webhook.WebhookTestApplication;
import io.github.karunarathnad.webhook.core.WebhookClient;
import io.github.karunarathnad.webhook.core.WebhookDeliveryResult;
import io.github.karunarathnad.webhook.core.WebhookEndpoint;
import io.github.karunarathnad.webhook.core.WebhookEvent;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that {@link WebhookAutoConfiguration#asyncWebhookDispatcher} actually applies the
 * {@code webhook.async.*} properties to the {@code ThreadPoolTaskExecutor} it builds, rather
 * than just asserting that an {@code AsyncWebhookDispatcher} bean exists (as
 * {@link WebhookAutoConfigurationTest} does). With {@code max-pool-size=1} and
 * {@code queue-capacity=0}, a second concurrent {@code sendAsync} must be rejected while the
 * first is still occupying the pool's only thread — submitting a task to a
 * {@code ThreadPoolExecutor} synchronously claims a worker slot before the call returns, so
 * this is deterministic and doesn't depend on the first task actually finishing its HTTP call.
 */
@SpringBootTest(classes = WebhookTestApplication.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestPropertySource(properties = {
        "webhook.async.core-pool-size=1",
        "webhook.async.max-pool-size=1",
        "webhook.async.queue-capacity=0"
})
class AsyncThreadPoolPropertiesTest {

    static WireMockServer wireMock;

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stopWireMock() {
        wireMock.stop();
    }

    @BeforeEach
    void resetWireMock() {
        wireMock.resetAll();
    }

    @Autowired
    WebhookClient webhookClient;

    @Test
    void secondConcurrentSendIsRejectedWhenConfiguredPoolAndQueueAreBothExhausted() throws Exception {
        wireMock.stubFor(post(urlEqualTo("/hooks/slow"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(5000)));

        WebhookEndpoint endpoint = WebhookEndpoint.builder()
                .id("slow-endpoint")
                .targetUrl("http://localhost:" + wireMock.port() + "/hooks/slow")
                .build();
        WebhookEvent first = WebhookEvent.builder().eventType("test.event").payload(Map.of()).build();
        WebhookEvent second = WebhookEvent.builder().eventType("test.event").payload(Map.of()).build();

        CompletableFuture<WebhookDeliveryResult> firstFuture = webhookClient.sendAsync(first, endpoint);
        WebhookDeliveryResult secondResult = webhookClient.sendAsync(second, endpoint).get(2, TimeUnit.SECONDS);

        assertThat(secondResult.success()).isFalse();
        assertThat(secondResult.totalAttempts()).isZero();
        assertThat(secondResult.errorMessage()).containsIgnoringCase("queue full");

        WebhookDeliveryResult firstResult = firstFuture.get(10, TimeUnit.SECONDS);
        assertThat(firstResult.success()).isTrue();
    }
}
