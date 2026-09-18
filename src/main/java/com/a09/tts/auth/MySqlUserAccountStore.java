package com.a09.tts.auth;

import com.a09.tts.mapper.UserMapper;
import com.a09.tts.pojo.User;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class MySqlUserAccountStore implements UserAccountStore {
    private final UserMapper userMapper;

    public MySqlUserAccountStore(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return Optional.ofNullable(userMapper.findByUsername(username));
    }

    @Override
    public Optional<User> findByPhone(String phone) {
        return Optional.ofNullable(userMapper.findByPhone(phone));
    }

    @Override
    public Optional<User> findById(Integer userId) {
        return Optional.ofNullable(userMapper.findById(userId));
    }

    @Override
    public User create(User user) {
        userMapper.register(user);
        return user;
    }

    @Override
    public void updatePassword(Integer userId, String passwordHash) {
        userMapper.updatePassword(userId, passwordHash);
    }
}
