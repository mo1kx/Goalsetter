package com.example.telegramproject.service;

import com.example.telegramproject.bot.TaskManagerBot;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

@Slf4j
@Service
public class NotificationService {

    private final TaskManagerBot bot;

    public NotificationService(@Lazy TaskManagerBot bot) {
        this.bot = bot;
    }

    public void sendNotification(Long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        message.setParseMode("Markdown");

        try {
            bot.execute(message);
        } catch (TelegramApiException e) {
            log.error("Error sending notification to {}: {}", chatId, e.getMessage());
        }
    }
}
