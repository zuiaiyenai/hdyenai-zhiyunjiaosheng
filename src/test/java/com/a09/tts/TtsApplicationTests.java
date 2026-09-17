package com.a09.tts;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.storage.provider=local",
        "spring.web.resources.add-mappings=false",
        "spring.web.resources.static-locations=classpath:/api-only/"
})
@AutoConfigureMockMvc
@ActiveProfiles("nodb")
class TtsApplicationTests {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void backendDoesNotServeLegacySpa() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isNotFound());
        mockMvc.perform(get("/index.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/login.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/assets/index-C2NGJBtN.js")).andExpect(status().isNotFound());
    }

}
