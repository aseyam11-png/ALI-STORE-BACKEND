package com.store.visualsearch.controller;

import com.store.visualsearch.service.VisualSearchService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VisualSearchAuthorizationIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private VisualSearchService visualSearchService;

    @Test
    void anonymousRequestsCannotUseVisualSearch() throws Exception {
        mockMvc.perform(multipart("/api/v1/visual-search")
                        .file(image())
                        .with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(visualSearchService);
    }

    @Test
    @WithMockUser(roles = "USER")
    void authenticatedCustomersAreForbiddenFromVisualSearch() throws Exception {
        mockMvc.perform(multipart("/api/v1/visual-search")
                        .file(image())
                        .with(csrf()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(visualSearchService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void administratorsCanUseVisualSearch() throws Exception {
        when(visualSearchService.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());

        mockMvc.perform(multipart("/api/v1/visual-search")
                        .file(image())
                        .with(csrf()))
                .andExpect(status().isOk());

        verify(visualSearchService).search(org.mockito.ArgumentMatchers.any());
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("image", "reference.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }
}
