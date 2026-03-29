package com.example.telegramproject.scheduler;

import com.example.telegramproject.entity.Task;
import com.example.telegramproject.entity.User;
import com.example.telegramproject.repository.TaskRepository;
import com.example.telegramproject.repository.UserRepository;
import com.example.telegramproject.service.NotificationService;
import com.example.telegramproject.service.TaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationScheduler {

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final TaskService taskService;

    @Scheduled(fixedRate = 60000) // Раз в минуту
    @Transactional
    public void checkDeadlines() {
        LocalDateTime now = LocalDateTime.now();
        List<Task> tasksToRemind = taskRepository.findTasksToRemind(now);

        for (Task task : tasksToRemind) {
            String text = String.format("⏰ *Напоминание!*\nЗадача: %s\nДедлайн: %s",
                    task.getTitle(),
                    task.getDueDate().toString().replace("T", " "));
            
            notificationService.sendNotification(task.getUser().getTelegramId(), text);
            
            // Убираем дату напоминания, чтобы не слать повторно
            task.setReminderDate(null);
            taskRepository.save(task);
        }
    }

    @Scheduled(cron = "0 0 9 * * *") // Каждый день в 9 утра
    public void sendMorningSummary() {
        List<User> users = userRepository.findAll();
        for (User user : users) {
            if (user.getNotificationsEnabled() == null || !user.getNotificationsEnabled()) {
                continue;
            }
            
            List<Task> todayTasks = taskService.getTasksDueToday(user);
            if (!todayTasks.isEmpty()) {
                StringBuilder sb = new StringBuilder("☀️ *Доброе утро!*\n\n📋 Твои задачи на сегодня:\n\n");
                int index = 1;
                for (Task t : todayTasks) {
                    String priorityEmoji = switch (t.getPriority()) {
                        case HIGH -> "🔴";
                        case MEDIUM -> "🟡";
                        case LOW -> "🟢";
                    };
                    sb.append(String.format("%d. %s %s", index++, priorityEmoji, t.getTitle()));
                    if (t.getDueDate() != null && t.getDueDate().getHour() != 0) {
                        sb.append(String.format(" (до %02d:%02d)", 
                            t.getDueDate().getHour(), t.getDueDate().getMinute()));
                    }
                    sb.append("\n");
                }
                sb.append("\n💪 Удачи в выполнении задач!");
                notificationService.sendNotification(user.getTelegramId(), sb.toString());
            } else {
                // Если нет задач на сегодня, можно отправить мотивационное сообщение
                notificationService.sendNotification(user.getTelegramId(), 
                    "☀️ *Доброе утро!*\n\nСегодня у тебя нет запланированных задач. Отличный день для отдыха! 😊");
            }
        }
    }
    
    @Scheduled(cron = "0 0 21 * * *") // Каждый день в 21:00
    public void sendEveningReport() {
        List<User> users = userRepository.findAll();
        for (User user : users) {
            if (user.getNotificationsEnabled() == null || !user.getNotificationsEnabled()) {
                continue;
            }
            
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime startOfDay = now.withHour(0).withMinute(0).withSecond(0);
            LocalDateTime endOfDay = now.withHour(23).withMinute(59).withSecond(59);
            
            // Получаем выполненные задачи за сегодня
            List<Task> completedToday = taskRepository.findByUserAndStatus(user, 
                    com.example.telegramproject.entity.TaskStatus.COMPLETED)
                    .stream()
                    .filter(task -> task.getUpdatedAt() != null && 
                            task.getUpdatedAt().isAfter(startOfDay) && 
                            task.getUpdatedAt().isBefore(endOfDay))
                    .toList();
            
            // Получаем активные задачи
            List<Task> activeTasks = taskService.getActiveTasks(user);
            
            StringBuilder sb = new StringBuilder("🌙 *Вечерний отчёт*\n\n");
            
            if (!completedToday.isEmpty()) {
                sb.append("✅ *Выполнено сегодня:* ").append(completedToday.size()).append("\n\n");
                int index = 1;
                for (Task t : completedToday) {
                    sb.append(String.format("%d. %s\n", index++, t.getTitle()));
                }
                sb.append("\n");
            } else {
                sb.append("📝 Сегодня не было выполнено задач.\n\n");
            }
            
            if (!activeTasks.isEmpty()) {
                long overdueCount = activeTasks.stream()
                        .filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(now))
                        .count();
                
                sb.append("📋 *Активных задач:* ").append(activeTasks.size());
                if (overdueCount > 0) {
                    sb.append(" (⚠️ просрочено: ").append(overdueCount).append(")");
                }
                sb.append("\n\n");
                
                if (overdueCount > 0) {
                    sb.append("⚠️ *Просроченные задачи:*\n");
                    activeTasks.stream()
                            .filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(now))
                            .limit(5)
                            .forEach(t -> sb.append("• ").append(t.getTitle()).append("\n"));
                    sb.append("\n");
                }
            } else {
                sb.append("🎉 Отлично! Все задачи выполнены!\n\n");
            }
            
            sb.append("💤 Хорошего отдыха!");
            notificationService.sendNotification(user.getTelegramId(), sb.toString());
        }
    }
    
    @Scheduled(cron = "0 0 18 * * *") // Каждый день в 18:00
    public void sendUnclosedTasksReminder() {
        List<User> users = userRepository.findAll();
        for (User user : users) {
            if (user.getNotificationsEnabled() == null || !user.getNotificationsEnabled()) {
                continue;
            }
            
            List<Task> activeTasks = taskService.getActiveTasks(user);
            
            if (activeTasks.isEmpty()) {
                continue; // Нет активных задач, не отправляем напоминание
            }
            
            LocalDateTime now = LocalDateTime.now();
            long overdueCount = activeTasks.stream()
                    .filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(now))
                    .count();
            
            StringBuilder sb = new StringBuilder("📌 *Напоминание*\n\n");
            
            if (overdueCount > 0) {
                sb.append(String.format("⚠️ У тебя *%d просроченных* задач!\n\n", overdueCount));
                activeTasks.stream()
                        .filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(now))
                        .limit(3)
                        .forEach(t -> sb.append("• ").append(t.getTitle()).append("\n"));
                sb.append("\n");
            }
            
            sb.append(String.format("📋 У тебя *%d незакрытых* задач", activeTasks.size()));
            
            if (activeTasks.size() <= 3) {
                sb.append(":\n\n");
                activeTasks.forEach(t -> {
                    String priorityEmoji = switch (t.getPriority()) {
                        case HIGH -> "🔴";
                        case MEDIUM -> "🟡";
                        case LOW -> "🟢";
                    };
                    sb.append(String.format("%s %s", priorityEmoji, t.getTitle()));
                    if (t.getDueDate() != null) {
                        if (t.getDueDate().isBefore(now)) {
                            sb.append(" ⚠️ просрочено");
                        } else {
                            sb.append(String.format(" (до %s)", 
                                t.getDueDate().toLocalDate().toString()));
                        }
                    }
                    sb.append("\n");
                });
            } else {
                sb.append(".\n\nИспользуй /tasks чтобы посмотреть все задачи.");
            }
            
            notificationService.sendNotification(user.getTelegramId(), sb.toString());
        }
    }
}
