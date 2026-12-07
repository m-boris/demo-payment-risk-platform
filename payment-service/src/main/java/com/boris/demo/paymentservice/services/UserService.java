package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.model.CreateUserRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.PaymentMethodRequest;
import com.boris.demo.paymentservice.model.User;

import java.util.UUID;


public interface UserService {
    User createUser(String subject, CreateUserRequest request);

    User getUserById(UUID id);

    PageDTO<User> findUsersByNameQuery(String query, int page, int size);

    User addPaymentMethod(String subject, UUID userId, PaymentMethodRequest paymentMethod);
}
