package com.example.telegramproject;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class TelegramprojectApplication {
    public static void main(String[] args) {
        SpringApplication.run(TelegramprojectApplication.class, args);
    }
}
