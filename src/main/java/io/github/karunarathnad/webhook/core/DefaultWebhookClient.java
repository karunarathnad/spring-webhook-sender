package io.github.karunarathnad.webhook.core;

import io.github.karunarathnad.webhook.async.AsyncWebhookDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Default {@link WebhookClient} implementation registered by the library's
 * auto-configuration.
 *
 * <p>Before dispatching, checks the endpoint's {@code subscribedEventTypes} and
 * short-circuits to a {@link WebhookDeliveryResult#skipped skipped} result without
 * making an HTTP call when the event type is not subscribed. Otherwise delegates to
 * {@link AsyncWebhookDispatcher} for signing, retry, and circuit-breaker handling.
 */
public class DefaultWebhookClient implements WebhookClient {

    private static final Logger log = LoggerFactory.getLogger(DefaultWebhookClient.class);

    private final AsyncWebhookDispatcher dispatcher;

    /**
     * Creates a client backed by the given dispatcher.
     *
     * @param dispatcher handles signing, HTTP delivery, retry, and circuit-breaking for
     *                   events that pass the subscription check; must not be {@code null}
     */
    public DefaultWebhookClient(AsyncWebhookDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Short-circuits to a {@link WebhookDeliveryResult#skipped skipped} result without
     * delegating to the dispatcher when the event type is not subscribed at the endpoint.
     */
    @Override
    public CompletableFuture<WebhookDeliveryResult> sendAsync(WebhookEvent event, WebhookEndpoint endpoint) {
        WebhookDeliveryResult skipped = checkSubscription(event, endpoint);
        if (skipped != null) return CompletableFuture.completedFuture(skipped);
        return dispatcher.dispatch(event, endpoint);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Same subscription short-circuit as {@link #sendAsync}, otherwise blocks on the
     * dispatcher's future.
     */
    @Override
    public WebhookDeliveryResult send(WebhookEvent event, WebhookEndpoint endpoint) {
        WebhookDeliveryResult skipped = checkSubscription(event, endpoint);
        if (skipped != null) return skipped;
        return dispatcher.dispatch(event, endpoint).join();
    }

    private WebhookDeliveryResult checkSubscription(WebhookEvent event, WebhookEndpoint endpoint) {
        Set<String> subscribed = endpoint.subscribedEventTypes();
        if (!subscribed.isEmpty() && !subscribed.contains(event.eventType())) {
            String reason = "Event type '" + event.eventType() + "' not subscribed at endpoint '" + endpoint.id() + "'";
            log.debug("Skipping webhook dispatch — {}", reason);
            return WebhookDeliveryResult.skipped(event.eventId(), endpoint.id(), reason);
        }
        return null;
    }
}