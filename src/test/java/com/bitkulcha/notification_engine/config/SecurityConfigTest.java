package com.bitkulcha.notification_engine.config;

import com.bitkulcha.notification_engine.controller.AdminController;
import com.bitkulcha.notification_engine.controller.AdminMessageController;
import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import com.bitkulcha.notification_engine.domain.model.AdminMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.security.AccessToken;
import com.bitkulcha.notification_engine.security.JwtAuthenticationFilter;
import com.bitkulcha.notification_engine.security.JwtService;
import com.bitkulcha.notification_engine.service.AdminMessageService;
import com.bitkulcha.notification_engine.service.AdminService;
import com.bitkulcha.notification_engine.service.AdminUserService;
import com.bitkulcha.notification_engine.service.AnnouncementService;
import com.bitkulcha.notification_engine.service.BillingAccountService;
import com.bitkulcha.notification_engine.service.HouseLimits;
import com.bitkulcha.notification_engine.service.PaymentNoticeService;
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

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    private static final String MESSAGE_REQUEST = "{\"channel\":\"EMAIL\",\"target\":\"USER\","
            + "\"userEmail\":\"a@b.com\",\"title\":\"Hi\",\"body\":\"Hello\"}";

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, JwtAuthenticationFilter.class, AdminMessageController.class, AdminController.class})
    static class TestConfig {
        @Bean
        JwtService jwtService() {
            return mock(JwtService.class);
        }

        @Bean
        AdminMessageService adminMessageService() {
            return mock(AdminMessageService.class);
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

        @Bean
        BillingAccountService billingAccountService() {
            return mock(BillingAccountService.class);
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AdminMessageService messageService;

    @Autowired
    private AdminService adminService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(jwtService, messageService, adminService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void messages_withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(post("/admin/messages").contentType(MediaType.APPLICATION_JSON).content(MESSAGE_REQUEST))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(messageService);
    }

    @Test
    void messages_asUserWithoutAdminRole_isForbidden() throws Exception {
        when(jwtService.validate("user-token")).thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of())));

        mockMvc.perform(post("/admin/messages")
                        .header("Authorization", "Bearer user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MESSAGE_REQUEST))
                .andExpect(status().isForbidden());

        verifyNoInteractions(messageService);
    }

    @Test
    void messages_asAdmin_areSent() throws Exception {
        UUID adminId = UUID.randomUUID();
        when(jwtService.validate("admin-token")).thenReturn(Optional.of(new AccessToken(adminId, Set.of(Role.ADMIN))));
        when(messageService.send(eq(adminId), eq(MessageChannelEnum.EMAIL), eq(MessageTargetEnum.USER),
                eq("a@b.com"), any(), eq("Hi"), eq("Hello"), any())).thenReturn(AdminMessageModelImmtbl.builder()
                .id(UUID.randomUUID()).channel(MessageChannelEnum.EMAIL).target(MessageTargetEnum.USER).title("Hi")
                .body("Hello").recipients(1).failed(0).sentAt(Instant.now()).build());

        mockMvc.perform(post("/admin/messages")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MESSAGE_REQUEST))
                .andExpect(status().isCreated());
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

    @Test
    void admin_asSuperUserWithoutTheAdminRole_isAllowed() throws Exception {
        when(jwtService.validate("super-token"))
                .thenReturn(Optional.of(new AccessToken(UUID.randomUUID(), Set.of(Role.SUPER_USER))));
        when(adminService.listUsers()).thenReturn(List.of());

        mockMvc.perform(get("/admin/users").header("Authorization", "Bearer super-token"))
                .andExpect(status().isOk());
    }
}
