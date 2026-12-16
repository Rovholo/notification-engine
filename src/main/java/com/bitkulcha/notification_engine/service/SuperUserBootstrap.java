package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes the first super user on start up: the registered user whose email is in homeq.super-user-email, but only
 * while nobody is a super user yet. After that, super users are made in the admin API, so the setting can't be used
 * to take over the service later.
 */
@Slf4j
@Component
public class SuperUserBootstrap implements ApplicationRunner {

    private final UserRepository userRepository;
    private final String email;

    public SuperUserBootstrap(UserRepository userRepository, @Value("${homeq.super-user-email:}") String email) {
        this.userRepository = userRepository;
        this.email = email;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || userRepository.existsWithRole(Role.SUPER_USER)) return;
        userRepository.findByTypedEmail(email).ifPresentOrElse(user -> {
            user.getRoles().add(Role.SUPER_USER);
            user.touch();
            log.info("Made user {} the first super user", user.getId());
        }, () -> log.warn("No user has the super user email, so there is still no super user"));
    }
}
