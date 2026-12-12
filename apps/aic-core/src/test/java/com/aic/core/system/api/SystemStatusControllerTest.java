package com.aic.core.system.api;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.demo-mode=true",
    "aic.execution-enabled=false"
})
@AutoConfigureMockMvc
class SystemStatusControllerTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @WithMockUser(username = "owner@local.test", roles = "OWNER")
    void statusEndpointReportsDemoModeAndDisabledExecution() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/system/status"))
            .andExpect(MockMvcResultMatchers.status().isOk())
            .andReturn();
        Map<String,Object> body = objectMapper.readValue(result.getResponse().getContentAsString(), new TypeReference<>() {});
        assertThat(body.get("application")).isEqualTo("aic-core");
        assertThat(body.get("demoMode")).isEqualTo(true);
        assertThat(body.get("executionEnabled")).isEqualTo(false);
    }
}
