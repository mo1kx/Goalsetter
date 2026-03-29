package com.example.telegramproject.service;

import com.example.telegramproject.entity.DialogState;
import com.example.telegramproject.entity.UserDialog;
import com.example.telegramproject.repository.UserDialogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserDialogService {
    private final UserDialogRepository userDialogRepository;

    public Optional<UserDialog> getDialog(Long userId) {
        return userDialogRepository.findByUserId(userId);
    }

    @Transactional
    public void setDialogState(Long userId, DialogState state) {
        UserDialog dialog = userDialogRepository.findByUserId(userId)
                .orElseGet(() -> userDialogRepository.save(UserDialog.builder()
                        .userId(userId)
                        .state(state)
                        .data(new HashMap<>())
                        .build()));
        dialog.setState(state);
        userDialogRepository.save(dialog);
    }

    @Transactional
    public void addData(Long userId, String key, String value) {
        UserDialog dialog = userDialogRepository.findByUserId(userId)
                .orElseGet(() -> {
                    UserDialog newDialog = UserDialog.builder().userId(userId).state(DialogState.NONE).data(new HashMap<>()).build();
                    return userDialogRepository.save(newDialog);
                });
        dialog.addData(key, value);
        userDialogRepository.save(dialog);
    }

    @Transactional
    public void resetDialog(Long userId) {
        userDialogRepository.findByUserId(userId).ifPresent(dialog -> {
            try {
                userDialogRepository.delete(dialog);
            } catch (Exception ex) {
                // Fallback: if delete fails due to schema mismatch, clear and save
                dialog.setState(DialogState.NONE);
                dialog.getData().clear();
                userDialogRepository.save(dialog);
            }
        });
    }
}
