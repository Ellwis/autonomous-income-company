package com.aic.core.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.security.enabled=false",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.encryption-key=this-is-a-test-encryption-key-with-more-than-32-characters"
})
@AutoConfigureMockMvc
class LocalSecurityDisabledIntegrationTest {
    @Autowired private MockMvc mockMvc;

    @Test
    void protectedApiCanBeAccessedWithoutSessionWhenSecurityIsExplicitlyDisabled() throws Exception {
        mockMvc.perform(get("/api/v1/agent-registry"))
            .andExpect(status().isOk());
    }

    @Test
    void ownerOnlyFeatureApisCanBeAccessedWithoutSessionWhenSecurityIsDisabled() throws Exception {
        mockMvc.perform(get("/api/v1/opportunity-sources")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/execution-plans")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/finance/payments")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/wallet")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/agents/learning/profiles")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/status"))
            .andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.authenticationEnabled").value(false));
    }
}
