package com.boris.demo.paymentservice.controller;

import com.boris.demo.paymentservice.model.CreateUserRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.PaymentMethodRequest;
import com.boris.demo.paymentservice.model.User;
import com.boris.demo.paymentservice.services.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping( path = "/user")
    public User createUser(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateUserRequest request ){
        return userService.createUser( jwt.getSubject(), request );
    }

    @GetMapping( path = "/user/{id}" )
    public User getUserById(@PathVariable UUID id ){
        return userService.getUserById( id );
    }

    @GetMapping( path = "/user" )
    public PageDTO<User> findUsersByNameQuery(@RequestParam String query,
                                              @RequestParam( required = false, defaultValue = "0") int page,
                                              @RequestParam( required = false, defaultValue = "10") int size ) {
        return userService.findUsersByNameQuery( query, page, size );
    }

    @PatchMapping( path = "user/{id}/add-payment-method" )
    public User addPaymentMethod(@AuthenticationPrincipal Jwt jwt, @PathVariable(name = "id") UUID userId,
                                 @Valid @RequestBody PaymentMethodRequest paymentMethod ){
        return userService.addPaymentMethod( jwt.getSubject(), userId, paymentMethod );
    }
}
