package com.a09.tts.auth;

import com.a09.tts.pojo.User;

import java.util.Optional;

public interface UserAccountStore {
    Optional<User> findByUsername(String username);
    Optional<User> findByPhone(String phone);
    Optional<User> findById(Integer userId);
    User create(User user);
    void updatePassword(Integer userId, String passwordHash);
}
