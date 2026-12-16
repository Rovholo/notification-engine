package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByEmail(String email);

    @Query("SELECT COUNT(u) > 0 FROM UserEntity u JOIN u.roles r WHERE r = :role")
    boolean existsWithRole(Role role);

    List<UserEntity> findAllByEmailIgnoreCase(String email);

    /** Emails are stored as typed, so an exact match wins and otherwise a single case-insensitive match is used. */
    default Optional<UserEntity> findByTypedEmail(String email) {
        String typed = email.strip();
        Optional<UserEntity> exact = findByEmail(typed);
        if (exact.isPresent()) return exact;
        List<UserEntity> matches = findAllByEmailIgnoreCase(typed);
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }
}
