package com.a09.tts;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.a09.tts.controller.ApiOnlyEntryController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TtsApplicationTests {
    @Test
    void backendDoesNotServeLegacySpa() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new ApiOnlyEntryController())
                .build();
        mockMvc.perform(get("/")).andExpect(status().isNotFound());
        mockMvc.perform(get("/index.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/login.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/assets/index-C2NGJBtN.js")).andExpect(status().isNotFound());
    }

}
