package io.github.karunarathnad.webhook.core;

import io.github.karunarathnad.webhook.async.AsyncWebhookDispatcher;
import io.github.karunarathnad.webhook.config.WebhookProperties;
import io.github.karunarathnad.webhook.delivery.LoggingWebhookDeliveryListener;
import io.github.karunarathnad.webhook.http.WebhookHttpSender;
import io.github.karunarathnad.webhook.signature.HmacSha256SignatureStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Direct unit tests for {@link DefaultWebhookClient}, covering the subscription
 * short-circuit in both {@link DefaultWebhookClient#send} and
 * {@link DefaultWebhookClient#sendAsync}, and confirming that a subscribed event
 * is actually delegated to the {@link AsyncWebhookDispatcher} rather than skipped.
 */
class DefaultWebhookClientTest {

    static WireMockServer wireMock;

    private ThreadPoolTaskExecutor executor;
    private DefaultWebhookClient client;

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
    void setUp() {
        wireMock.resetAll();
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.initialize();

        WebhookHttpSender httpSender = new WebhookHttpSender(
                RestClient.builder()
                        .requestFactory(new HttpComponentsClientHttpRequestFactory())
                        .build(),
                new HmacSha256SignatureStrategy(),
                new ObjectMapper().registerModule(new JavaTimeModule()),
                record -> { },
                new LoggingWebhookDeliveryListener(),
                new WebhookProperties());
        AsyncWebhookDispatcher dispatcher =
                new AsyncWebhookDispatcher(executor, httpSender, new LoggingWebhookDeliveryListener());
        client = new DefaultWebhookClient(dispatcher);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void sendSkipsWithoutDispatchingWhenEventTypeNotSubscribed() {
        WebhookEndpoint endpoint = WebhookEndpoint.builder()
                .id("billing-service")
                .targetUrl("http://localhost:" + wireMock.port() + "/hooks")
                .subscribedEventType("order.created")
                .build();
        WebhookEvent event = WebhookEvent.builder()
                .eventId("evt-1")
                .eventType("payment.received")
                .payload(Map.of())
                .build();

        WebhookDeliveryResult result = client.send(event, endpoint);

        assertThat(result.skipped()).isTrue();
        assertThat(result.errorMessage()).contains("payment.received", "billing-service");
        wireMock.verify(0, postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void sendAsyncSkipsWithoutDispatchingWhenEventTypeNotSubscribed() throws Exception {
        WebhookEndpoint endpoint = WebhookEndpoint.builder()
                .id("billing-service")
                .targetUrl("http://localhost:" + wireMock.port() + "/hooks")
                .subscribedEventType("order.created")
                .build();
        WebhookEvent event = WebhookEvent.builder()
                .eventId("evt-2")
                .eventType("payment.received")
                .payload(Map.of())
                .build();

        WebhookDeliveryResult result = client.sendAsync(event, endpoint).get(2, TimeUnit.SECONDS);

        assertThat(result.skipped()).isTrue();
        wireMock.verify(0, postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void sendDelegatesToDispatcherAndBlocksForTheResultWhenEventTypeIsSubscribed() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        WebhookEndpoint endpoint = WebhookEndpoint.builder()
                .id("billing-service")
                .targetUrl("http://localhost:" + wireMock.port() + "/hooks")
                .subscribedEventType("order.created")
                .build();
        WebhookEvent event = WebhookEvent.builder()
                .eventId("evt-3")
                .eventType("order.created")
                .payload(Map.of())
                .build();

        WebhookDeliveryResult result = client.send(event, endpoint);

        assertThat(result.skipped()).isFalse();
        assertThat(result.success()).isTrue();
        assertThat(result.httpStatusCode()).isEqualTo(200);
        wireMock.verify(postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void sendAsyncDelegatesToDispatcherWhenEventTypeIsSubscribed() throws Exception {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        WebhookEndpoint endpoint = WebhookEndpoint.builder()
                .id("billing-service")
                .targetUrl("http://localhost:" + wireMock.port() + "/hooks")
                .build();
        WebhookEvent event = WebhookEvent.builder()
                .eventId("evt-4")
                .eventType("order.created")
                .payload(Map.of())
                .build();

        WebhookDeliveryResult result = client.sendAsync(event, endpoint).get(2, TimeUnit.SECONDS);

        assertThat(result.success()).isTrue();
        wireMock.verify(postRequestedFor(urlEqualTo("/hooks")));
    }
}
