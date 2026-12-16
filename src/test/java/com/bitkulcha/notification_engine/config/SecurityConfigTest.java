package com.bitkulcha.notification_engine.config;

import com.bitkulcha.notification_engine.controller.AdminController;
import com.bitkulcha.notification_engine.controller.NotificationController;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.security.AccessToken;
import com.bitkulcha.notification_engine.security.JwtAuthenticationFilter;
import com.bitkulcha.notification_engine.security.JwtService;
import com.bitkulcha.notification_engine.service.AdminService;
import com.bitkulcha.notification_engine.service.AdminUserService;
import com.bitkulcha.notification_engine.service.AnnouncementService;
import com.bitkulcha.notification_engine.service.HouseLimits;
import com.bitkulcha.notification_engine.service.PaymentNoticeService;
import com.bitkulcha.notification_engine.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig(SecurityConfigTest.TestConfig.class)
class SecurityConfigTest {

    private static final String EMAIL_REQUEST =
            "{\"type\":\"EMAIL\",\"message\":{\"to\":[\"a@b.com\"],\"subject\":\"Hi\",\"body\":\"Hello\"}}";

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, JwtAuthenticationFilter.class, NotificationController.class, AdminController.class})
    static class TestConfig {
        @Bean
        JwtService jwtService() {
            return mock(JwtService.class);
        }

        @Bean
        NotificationService notificationService() {
            return mock(NotificationService.class);
        }

        @Bean
        AdminService adminService() {
            return mock(AdminService.class);
        }

        @Bean
        AnnouncementService announcementService() {
            return mock(AnnouncementService.class);
        }

        @Bean
        HouseLimits houseLimits() {
            return new HouseLimits(30, 10);
        }

        @Bean
        PaymentNoticeService paymentNoticeService() {
            return mock(PaymentNoticeService.class);
        }

        @Bean
        AdminUserService adminUserService() {
            return mock(AdminUserService.class);
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private AdminService adminService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(jwtService, notificationService, adminService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void notification_withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(post("/admin/notification").contentType(MediaType.APPLICATION_JSON).content(EMAIL_REQUEST))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(notificationService);
    }

    @Test
    void notification_asUserWithoutAdminRole_isForbidden() throws Exception {
        when(jwtService.validate("user-token")).thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of())));

        mockMvc.perform(post("/admin/notification")
                        .header("Authorization", "Bearer user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EMAIL_REQUEST))
                .andExpect(status().isForbidden());

        verifyNoInteractions(notificationService);
    }

    @Test
    void notification_asAdmin_isAllowed() throws Exception {
        when(jwtService.validate("admin-token"))
                .thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of(Role.ADMIN))));

        mockMvc.perform(post("/admin/notification")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EMAIL_REQUEST))
                .andExpect(status().isOk());

        verify(notificationService).sendEmailMessage(any());
    }

    @Test
    void admin_withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(get("/admin/users")).andExpect(status().isUnauthorized());

        verifyNoInteractions(adminService);
    }

    @Test
    void admin_asUserWithoutAdminRole_isForbidden() throws Exception {
        when(jwtService.validate("user-token")).thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of())));

        mockMvc.perform(get("/admin/users").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/houses").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminService);
    }

    @Test
    void admin_asAdmin_isAllowed() throws Exception {
        when(jwtService.validate("admin-token"))
                .thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of(Role.ADMIN))));
        when(adminService.listUsers()).thenReturn(List.of());

        mockMvc.perform(get("/admin/users").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk());

        verify(adminService).listUsers();
    }
}
