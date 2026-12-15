package com.boris.demo.paymentservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings for sending payments to the risk engine. The poll interval ({@code app.approval.poll-interval})
 * is read by {@link com.boris.demo.paymentservice.services.ApprovalSender} directly.
 *
 * @param batchSize        the most rows read per run
 * @param maxAttempts      sends before giving up, including the first
 * @param fastAttempts     how many of those sends belong to the fast phase
 * @param fastRetryDelay   the wait between sends in the fast phase, and after any failed send
 * @param slowRetryDelay   the wait after the last fast send and after each later one
 * @param sendTimeout      how long to wait for Kafka to accept a message
 * @param releaseMaxTries  tries to give a failed send back before leaving it counted
 * @param stuckAlertAfter  a failed send of a row older than this is logged as an error
 */
@ConfigurationProperties("app.approval")
public record ApprovalProperties(
        @DefaultValue("100") int batchSize,
        @DefaultValue("6") int maxAttempts,
        @DefaultValue("3") int fastAttempts,
        @DefaultValue("3m") Duration fastRetryDelay,
        @DefaultValue("2h") Duration slowRetryDelay,
        @DefaultValue("10s") Duration sendTimeout,
        @DefaultValue("3") int releaseMaxTries,
        @DefaultValue("24h") Duration stuckAlertAfter) {

    /** How long to wait for a decision after the given send (1 is the first). */
    public Duration delayAfterSend(int send) {
        return send < fastAttempts ? fastRetryDelay : slowRetryDelay;
    }
}
