package com.boris.demo.paymentservice.services.impl;

import com.boris.demo.paymentservice.model.PaymentRequest;
import com.boris.demo.paymentservice.services.MessageService;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class MessageServiceImpl implements MessageService {

    JsonMapper objectMapper = JsonMapper.builder().build();

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Value( "${PAYMENT_TOPIC_NAME:payment_topic}" )
    private String paymentTopic;

    @Override
    public void sendPaymentRequest(PaymentRequest paymentRequest) {
        kafkaTemplate.send( paymentTopic, objectMapper.writeValueAsString( paymentRequest ) );
    }
}
