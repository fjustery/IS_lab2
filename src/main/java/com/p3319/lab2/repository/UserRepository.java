package com.p3319.lab2.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.stereotype.Repository;

import com.p3319.lab2.entity.User;
import jakarta.persistence.QueryHint;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    @QueryHints(@QueryHint(name = "org.hibernate.cacheable", value = "true"))
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
}
