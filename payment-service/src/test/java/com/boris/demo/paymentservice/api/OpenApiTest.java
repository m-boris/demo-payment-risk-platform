package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OpenApiTest extends ApiTestSupport {

    @Test
    void theApiSpecDeclaresBearerTokenAuthentication() throws Exception {
        // This is what makes Swagger UI show its "Authorize" button.
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.security[*].bearerAuth").exists());
    }

    @Test
    void publicEndpointsDontRequireAToken() throws Exception {
        // An operation-level override with no bearerAuth means "no token needed" (shown without a lock).
        mvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/currency/supported/codes'].get.security").exists())
                .andExpect(jsonPath("$.paths['/currency/supported/codes'].get.security[*].bearerAuth").doesNotExist());
    }
}
