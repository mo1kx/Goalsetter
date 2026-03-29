package com.example.telegramproject.service;

import com.example.telegramproject.entity.User;
import com.example.telegramproject.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;

    public Optional<User> findById(Long telegramId) {
        return userRepository.findById(telegramId);
    }

    @Transactional
    public User registerUser(Long telegramId, String firstName, String username) {
        return userRepository.findById(telegramId)
                .orElseGet(() -> userRepository.save(User.builder()
                        .telegramId(telegramId)
                        .firstName(firstName)
                        .username(username)
                        .build()));
    }

    @Transactional
    public void save(User user) {
        userRepository.save(user);
    }
    
    @Transactional
    public void toggleNotifications(Long telegramId, boolean enabled) {
        Optional<User> userOpt = userRepository.findById(telegramId);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            user.setNotificationsEnabled(enabled);
            userRepository.save(user);
        }
    }
    
    public boolean areNotificationsEnabled(Long telegramId) {
        return userRepository.findById(telegramId)
                .map(user -> user.getNotificationsEnabled() != null && user.getNotificationsEnabled())
                .orElse(true); // По умолчанию включены
    }
}
