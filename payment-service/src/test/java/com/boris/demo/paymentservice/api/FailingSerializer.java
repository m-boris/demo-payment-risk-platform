package com.boris.demo.paymentservice.api;

import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.StringSerializer;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The test producer's value serializer. Behaves like {@link StringSerializer} until told to fail,
 * which makes {@code KafkaTemplate.send} throw synchronously, as it does when Kafka is unreachable.
 */
public class FailingSerializer extends StringSerializer {

    private static final AtomicInteger failuresLeft = new AtomicInteger();

    static void failNext(int sends) {
        failuresLeft.set(sends);
    }

    @Override
    public byte[] serialize(String topic, String data) {
        if (failuresLeft.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new SerializationException("simulated Kafka failure");
        }
        return super.serialize(topic, data);
    }
}
