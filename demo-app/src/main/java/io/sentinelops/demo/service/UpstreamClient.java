package io.sentinelops.demo.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.SocketTimeoutException;

/**
 * Simulated external payment-service client used to reproduce cross-service
 * read-timeout failures (HTTP 502 Bad Gateway).
 */
@Component
public class UpstreamClient {

    private static final Logger log = LoggerFactory.getLogger(UpstreamClient.class);
    private static final long TIMEOUT_MS = 3000L;

    public void charge(long orderId, double amountUsd) throws SocketTimeoutException {
        log.info("Calling payment-service: charge orderId={}, amount=${}", orderId, amountUsd);
        try {
            Thread.sleep(TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log.error("payment-service request timed out after {}ms: orderId={}, amount=${} (SocketTimeoutException)",
                TIMEOUT_MS, orderId, amountUsd);
        throw new SocketTimeoutException(
                "Read timed out after " + TIMEOUT_MS + "ms calling payment-service /v1/charges");
    }
}
