package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.exception.SuperUserRequiredException;
import com.bitkulcha.notification_engine.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Whether someone is a super user, by their roles as they are now rather than as their access token says. */
@Component
public class SuperUserCheck {

    private final UserRepository userRepository;

    public SuperUserCheck(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public boolean isSuperUser(UUID userId) {
        return userId != null && userRepository.findById(userId)
                .map(user -> user.getRoles().contains(Role.SUPER_USER))
                .orElse(false);
    }

    public void require(UUID userId, String message) {
        if (!isSuperUser(userId)) throw new SuperUserRequiredException(message);
    }
}
