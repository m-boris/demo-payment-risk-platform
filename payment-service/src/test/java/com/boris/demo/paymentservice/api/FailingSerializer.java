package com.boris.demo.paymentservice.api;

import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The test producer's value serializer. Behaves like {@link StringSerializer} until told otherwise:
 * it can fail, which makes {@code KafkaTemplate.send} throw synchronously as it does when Kafka is
 * unreachable, or stall, which keeps a send in progress for as long as a test needs.
 */
public class FailingSerializer extends StringSerializer {

    private static final AtomicInteger failuresLeft = new AtomicInteger();
    private static final AtomicReference<Duration> nextStall = new AtomicReference<>();
    private static volatile CountDownLatch stallStarted = new CountDownLatch(1);

    static void failNext(int sends) {
        failuresLeft.set(sends);
    }

    /** Makes the next send hang for {@code duration}. */
    static void stallNext(Duration duration) {
        stallStarted = new CountDownLatch(1);
        nextStall.set(duration);
    }

    /** Waits until a stalled send has started. */
    static boolean awaitStallStarted(Duration timeout) throws InterruptedException {
        return stallStarted.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public byte[] serialize(String topic, String data) {
        Duration stall = nextStall.getAndSet(null);
        if (stall != null) {
            stallStarted.countDown();
            try {
                Thread.sleep(stall);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (failuresLeft.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new SerializationException("Send failed", new IllegalStateException("simulated Kafka failure"));
        }
        return super.serialize(topic, data);
    }
}
