package com.a09.tts.auth;

import com.a09.tts.pojo.User;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@Profile("nodb")
public class InMemoryUserAccountStore implements UserAccountStore {
    private final ConcurrentHashMap<Integer, User> users = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> idsByUsername = new ConcurrentHashMap<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private final PasswordEncoder passwordEncoder;

    public InMemoryUserAccountStore(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
    }

    @PostConstruct
    void seed() {
        seed("admin", "admin123", Role.ADMIN);
        seed("demo", "demo123", Role.USER);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        Integer id = idsByUsername.get(username);
        return id == null ? Optional.empty() : Optional.ofNullable(users.get(id));
    }

    @Override
    public Optional<User> findById(Integer userId) {
        return Optional.ofNullable(users.get(userId));
    }

    @Override
    public synchronized User create(User user) {
        if (idsByUsername.containsKey(user.getUsername())) {
            throw new IllegalStateException("用户名已存在");
        }
        user.setUserId(sequence.incrementAndGet());
        users.put(user.getUserId(), user);
        idsByUsername.put(user.getUsername(), user.getUserId());
        return user;
    }

    @Override
    public void updatePassword(Integer userId, String passwordHash) {
        User user = users.get(userId);
        if (user != null) {
            user.setPasswordHash(passwordHash);
        }
    }

    private void seed(String username, String password, Role role) {
        User user = new User(username, passwordEncoder.encode(password), role, UserStatus.ACTIVE);
        create(user);
    }
}
