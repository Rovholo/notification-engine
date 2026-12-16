package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:jpa-auditing-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class JpaAuditingIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void savingEntity_withoutAnAuthenticatedUser_leavesUpdatedByNull() {
        UserEntity user = newUser("Alice", "alice@example.com");

        UserEntity saved = userRepository.saveAndFlush(user);

        assertThat(saved.getUpdatedBy()).isNull();
    }

    @Test
    void updatingEntity_asAnAuthenticatedUser_stampsUpdatedByWithThatUsersId() {
        UserEntity saved = userRepository.saveAndFlush(newUser("Bob", "bob@example.com"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(saved.getId(), null, List.of()));

        saved.setSurname("Jones-Smith");
        UserEntity updated = userRepository.saveAndFlush(saved);

        assertThat(updated.getUpdatedBy()).isEqualTo(saved.getId());
    }

    @Test
    void updatingEntity_withoutAUserAfterSomeoneElse_clearsUpdatedByAndMovesUpdatedAt() throws InterruptedException {
        UserEntity saved = userRepository.saveAndFlush(newUser("Carol", "carol@example.com"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(saved.getId(), null, List.of()));
        saved.setSurname("Jones");
        UserEntity byCarol = userRepository.saveAndFlush(saved);
        Instant carolTime = byCarol.getUpdatedAt();
        SecurityContextHolder.clearContext();
        Thread.sleep(5);

        byCarol.setCell("0820000000");
        UserEntity bySystem = userRepository.saveAndFlush(byCarol);

        assertThat(bySystem.getUpdatedBy()).isNull();
        assertThat(bySystem.getUpdatedAt()).isAfter(carolTime);
    }

    private UserEntity newUser(String name, String email) {
        UserEntity user = new UserEntity();
        user.setName(name);
        user.setSurname("Smith");
        user.setEmail(email);
        return user;
    }
}
