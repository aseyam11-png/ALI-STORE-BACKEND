package com.store.common.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RetiredAiEndpointsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void askAndDiscoverEndpointsAreNotPublic() throws Exception {
        assertUnauthorized("/api/v1/ai/ask");
        assertUnauthorized("/api/v1/ai/discover");
    }

    private void assertUnauthorized(String path) throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn();

        Cookie tokenCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(tokenCookie, "CSRF bootstrap must issue XSRF-TOKEN");

        MockHttpServletRequestBuilder request = post(path)
                .cookie(tokenCookie)
                .header("X-XSRF-TOKEN", tokenCookie.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"منتج مناسب\"}");

        mockMvc.perform(request).andExpect(status().isUnauthorized());
    }
}
