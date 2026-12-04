package com.store.visualsearch.controller;

import com.store.auth.service.JwtService;
import com.store.user.entity.Role;
import com.store.user.entity.User;
import com.store.user.repository.RoleRepository;
import com.store.user.repository.UserRepository;
import com.store.visualsearch.service.VisualSearchService;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class VisualSearchAuthorizationIntegrationTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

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
    void authenticatedCustomersAreForbiddenFromVisualSearch() throws Exception {
        String token = tokenForRole("ROLE_USER", "visual-customer");
        mockMvc.perform(multipart("/api/v1/visual-search")
                        .file(image())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        verifyNoInteractions(visualSearchService);
    }

    @Test
    void administratorsCanUseVisualSearch() throws Exception {
        String token = tokenForRole("ROLE_ADMIN", "visual-admin");
        when(visualSearchService.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());

        mockMvc.perform(multipart("/api/v1/visual-search")
                        .file(image())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        verify(visualSearchService).search(org.mockito.ArgumentMatchers.any());
    }

    private String tokenForRole(String roleName, String emailPrefix) {
        Role role = roleRepository.findByName(roleName)
                .orElseGet(() -> roleRepository.save(Role.builder()
                        .name(roleName)
                        .description(roleName.equals("ROLE_ADMIN") ? "Administrator role" : "Standard customer role")
                        .build()));
        User user = userRepository.save(User.builder()
                .firstName("Visual")
                .lastName("Search")
                .email(emailPrefix + "-" + System.nanoTime() + "@example.com")
                .password(passwordEncoder.encode("Password123"))
                .phoneNumber("0")
                .isEnabled(true)
                .emailVerified(true)
                .role(role)
                .build());
        UserDetails userDetails = new org.springframework.security.core.userdetails.User(
                user.getEmail(),
                user.getPassword(),
                Collections.singletonList(new SimpleGrantedAuthority(user.getRole().getName())));
        return jwtService.generateToken(userDetails);
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("image", "reference.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }
}
