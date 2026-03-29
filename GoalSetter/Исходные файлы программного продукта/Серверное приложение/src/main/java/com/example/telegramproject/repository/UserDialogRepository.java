package com.example.telegramproject.repository;

import com.example.telegramproject.entity.UserDialog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserDialogRepository extends JpaRepository<UserDialog, Long> {

    Optional<UserDialog> findByUserId(Long userId);
}
