package com.boris.demo.paymentservice.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoint that fails with an unexpected exception carrying internal details. */
@RestController
class FailingTestController {

    static final String INTERNAL_DETAIL = "connection to db-primary.internal:5432 refused";

    @GetMapping("/test/unexpected-failure")
    String fail() {
        throw new IllegalStateException(INTERNAL_DETAIL);
    }
}
