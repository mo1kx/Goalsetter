package com.example.telegramproject.service;

import com.example.telegramproject.entity.Task;
import com.example.telegramproject.entity.User;
import com.example.telegramproject.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StatisticsService {

    private final TaskRepository taskRepository;

    public Map<String, Object> getUserStatistics(User user) {
        Map<String, Object> stats = new HashMap<>();
        
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime endOfDay = today.atTime(23, 59, 59);
        LocalDateTime startOfWeek = now.minusWeeks(1);
        
        long totalTasks = taskRepository.countAllTasks(user);
        long completedTasks = taskRepository.countAllCompletedTasks(user);
        long weeklyCompleted = taskRepository.countCompletedTasksInPeriod(user, startOfWeek, now);
        long dailyCompleted = taskRepository.countCompletedTasksInPeriod(user, startOfDay, endOfDay);
        
        double completionRate = totalTasks == 0 ? 0 : (double) completedTasks / totalTasks * 100;
        
        // Подсчет streak (серии дней без пропусков)
        int streak = calculateStreak(user, today);
        
        stats.put("total", totalTasks);
        stats.put("completed", completedTasks);
        stats.put("weekly", weeklyCompleted);
        stats.put("daily", dailyCompleted);
        stats.put("rate", completionRate);
        stats.put("streak", streak);
        
        return stats;
    }
    
    /**
     * Подсчитывает серию дней без пропусков (streak).
     * Streak считается, если пользователь выполнял хотя бы одну задачу каждый день подряд.
     * 
     * @param user пользователь
     * @param today сегодняшняя дата
     * @return количество дней подряд
     */
    private int calculateStreak(User user, LocalDate today) {
        // Получаем все выполненные задачи за последние 365 дней
        LocalDateTime startDate = today.minusDays(365).atStartOfDay();
        List<Task> completedTasks = taskRepository.findByUserAndStatus(user, 
                com.example.telegramproject.entity.TaskStatus.COMPLETED);
        
        // Извлекаем уникальные даты выполнения задач
        Set<LocalDate> completedDates = completedTasks.stream()
                .filter(task -> task.getUpdatedAt() != null)
                .map(task -> task.getUpdatedAt().toLocalDate())
                .filter(date -> !date.isAfter(today))
                .collect(Collectors.toSet());
        
        if (completedDates.isEmpty()) {
            return 0;
        }
        
        // Проверяем streak с сегодняшнего дня назад
        int streak = 0;
        LocalDate checkDate = today;
        
        // Если сегодня уже есть выполненные задачи, начинаем с сегодня
        // Если нет, начинаем со вчера
        if (!completedDates.contains(today)) {
            checkDate = today.minusDays(1);
        }
        
        // Подсчитываем последовательные дни
        while (completedDates.contains(checkDate) && !checkDate.isBefore(today.minusDays(365))) {
            streak++;
            checkDate = checkDate.minusDays(1);
        }
        
        return streak;
    }
}
