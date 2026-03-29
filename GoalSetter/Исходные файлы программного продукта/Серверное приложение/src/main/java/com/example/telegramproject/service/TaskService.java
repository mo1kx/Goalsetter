package com.example.telegramproject.service;

import com.example.telegramproject.entity.*;
import com.example.telegramproject.repository.TagRepository;
import com.example.telegramproject.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Month;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class TaskService {
    private final TaskRepository taskRepository;
    private final TagRepository tagRepository;
    private static final Map<String, Integer> MONTHS_RU = new HashMap<>();

    static {
        MONTHS_RU.put("январь", 1);
        MONTHS_RU.put("февраль", 2);
        MONTHS_RU.put("март", 3);
        MONTHS_RU.put("апрель", 4);
        MONTHS_RU.put("май", 5);
        MONTHS_RU.put("июнь", 6);
        MONTHS_RU.put("июль", 7);
        MONTHS_RU.put("август", 8);
        MONTHS_RU.put("сентябрь", 9);
        MONTHS_RU.put("октябрь", 10);
        MONTHS_RU.put("ноябрь", 11);
        MONTHS_RU.put("декабрь", 12);
    }

    @Transactional
    public Task createTask(Task task) {
        processTags(task);
        return taskRepository.save(task);
    }

    @Transactional
    public Task updateTask(Long taskId, Task updatedTask) {
        Optional<Task> existingTaskOpt = taskRepository.findById(taskId);
        if (existingTaskOpt.isEmpty()) {
            throw new IllegalArgumentException("Задача с ID " + taskId + " не найдена");
        }
        
        Task existingTask = existingTaskOpt.get();
        
        // Обновляем поля целиком, включая null (нужно для "очистки" полей при редактировании)
        existingTask.setTitle(updatedTask.getTitle());
        existingTask.setDescription(updatedTask.getDescription());
        existingTask.setPriority(updatedTask.getPriority());
        existingTask.setCategory(updatedTask.getCategory());
        existingTask.setDueDate(updatedTask.getDueDate());
        existingTask.setReminderDate(updatedTask.getReminderDate());
        existingTask.setRecurrenceType(updatedTask.getRecurrenceType());
        
        // Обрабатываем теги заново
        processTags(existingTask);
        
        return taskRepository.save(existingTask);
    }

    private void processTags(Task task) {
        Set<Tag> tags = new HashSet<>();
        extractTags(task.getTitle(), tags);
        extractTags(task.getDescription(), tags);
        task.setTags(tags);
    }

    private void extractTags(String text, Set<Tag> tags) {
        if (text == null) return;
        Pattern pattern = Pattern.compile("#(\\w+)");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String tagName = matcher.group(1).toLowerCase();
            Tag tag = tagRepository.findByName(tagName)
                    .orElseGet(() -> tagRepository.save(new Tag(null, tagName)));
            tags.add(tag);
        }
    }

    public List<Task> searchTasks(User user, String query) {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isBlank()) {
            return List.of();
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);

        // Быстрые фильтры
        switch (lower) {
            case "сегодня" -> {
                return sorted(getTasksDueToday(user));
            }
            case "завтра" -> {
                LocalDateTime now = LocalDateTime.now();
                return sorted(taskRepository.findByUserAndDueDateBetweenAndStatusNot(
                        user,
                        now.plusDays(1).withHour(0).withMinute(0).withSecond(0),
                        now.plusDays(1).withHour(23).withMinute(59).withSecond(59),
                        TaskStatus.COMPLETED
                ));
            }
            case "неделя", "на неделе", "эта неделя" -> {
                return sorted(getTasksByFilter(user, "WEEK"));
            }
            case "месяц", "этот месяц" -> {
                LocalDateTime now = LocalDateTime.now();
                return sorted(taskRepository.findByUserAndDueMonthAndStatusNot(
                        user, now.getMonthValue(), now.getYear(), TaskStatus.COMPLETED
                ));
            }
            case "просроченные", "просрочено" -> {
                return sorted(getTasksByFilter(user, "OVERDUE"));
            }
            case "высокий", "высокий приоритет" -> {
                return sorted(getTasksByFilter(user, "PRIORITY_HIGH"));
            }
            case "средний", "средний приоритет" -> {
                return sorted(getTasksByFilter(user, "PRIORITY_MEDIUM"));
            }
            case "низкий", "низкий приоритет" -> {
                return sorted(getTasksByFilter(user, "PRIORITY_LOW"));
            }
            default -> {
                // дальше обычный поиск
            }
        }

        // Формат месяца: "март" / "03.2026" / "2026-03"
        MonthYearFilter monthYearFilter = parseMonthQuery(lower);
        if (monthYearFilter != null) {
            return sorted(taskRepository.findByUserAndDueMonthAndStatusNot(
                    user, monthYearFilter.month(), monthYearFilter.year(), TaskStatus.COMPLETED
            ));
        }

        // Теги: поддерживаем один или несколько тегов внутри запроса, например "#работа #срочно"
        Set<String> tags = extractTagNames(trimmed);
        if (!tags.isEmpty()) {
            Set<Long> seenIds = new HashSet<>();
            Set<Task> result = new HashSet<>();
            for (String tag : tags) {
                List<Task> found = taskRepository.findByUserAndTags_NameAndStatusNot(user, tag, TaskStatus.COMPLETED);
                for (Task t : found) {
                    if (t.getId() != null && seenIds.add(t.getId())) {
                        result.add(t);
                    }
                }
            }

            // Если в запросе есть и текст, и теги, фильтруем найденные по тегам результаты еще и по тексту
            String withoutTags = trimmed.replaceAll("#(\\w+)", " ").trim();
            String textPartLower = withoutTags.toLowerCase();
            List<Task> filtered = result.stream()
                    .filter(t -> {
                        if (textPartLower.isBlank()) return true;
                        boolean inTitle = t.getTitle() != null && t.getTitle().toLowerCase().contains(textPartLower);
                        boolean inDesc = t.getDescription() != null && t.getDescription().toLowerCase().contains(textPartLower);
                        return inTitle || inDesc;
                    })
                    .toList();

            return sorted(filtered);
        }
        
        // Поиск по дате (форматы: "2024-01-15", "2024-01-15 10:30", "сегодня", "завтра")
        if (isDateQuery(trimmed)) {
            return sorted(searchTasksByDate(user, trimmed));
        }
        
        // Текст: ищем и в названии, и в описании/категории
        List<Task> directText = taskRepository.searchByTitleOrDescription(user, trimmed, TaskStatus.COMPLETED);
        if (!directText.isEmpty()) {
            return sorted(directText);
        }

        // Fuzzy fallback (опечатки/близкие слова): "матемтика" -> "математика"
        return sorted(fuzzySearch(user, trimmed));
    }

    private List<Task> fuzzySearch(User user, String query) {
        List<String> queryTokens = tokenize(query);
        if (queryTokens.isEmpty()) {
            return List.of();
        }

        return getActiveTasks(user).stream()
                .filter(task -> matchesFuzzy(task, queryTokens))
                .toList();
    }

    private boolean matchesFuzzy(Task task, List<String> queryTokens) {
        StringBuilder sb = new StringBuilder();
        if (task.getTitle() != null) sb.append(task.getTitle()).append(' ');
        if (task.getDescription() != null) sb.append(task.getDescription()).append(' ');
        if (task.getCategory() != null && task.getCategory().getName() != null) sb.append(task.getCategory().getName()).append(' ');
        String searchable = sb.toString().toLowerCase(Locale.ROOT);

        List<String> taskTokens = tokenize(searchable).stream()
                .filter(t -> t.length() >= 3)
                .toList();
        if (taskTokens.isEmpty()) return false;

        for (String q : queryTokens) {
            if (q.length() < 3) continue;
            boolean tokenMatched = taskTokens.stream().anyMatch(t ->
                    isTokenMatch(q, t)
            );
            if (!tokenMatched) {
                return false;
            }
        }
        return true;
    }

    private boolean isTokenMatch(String queryToken, String taskToken) {
        // Точное/частичное совпадение в нормальном направлении
        if (taskToken.contains(queryToken)) {
            return true;
        }

        // Совпадение по общей "основе" слова (чтобы математика ~ математике)
        if (queryToken.length() >= 5 && taskToken.length() >= 5) {
            String qStem = queryToken.substring(0, Math.min(5, queryToken.length()));
            String tStem = taskToken.substring(0, Math.min(5, taskToken.length()));
            if (qStem.equals(tStem)) {
                return true;
            }
        }

        // Нечеткое совпадение только между сопоставимыми по длине словами
        int lenDiff = Math.abs(queryToken.length() - taskToken.length());
        if (lenDiff > 2) {
            return false;
        }
        return levenshteinDistance(queryToken, taskToken) <= fuzzyThreshold(queryToken);
    }

    private int fuzzyThreshold(String token) {
        if (token.length() <= 4) return 1;
        return 2;
    }

    private List<String> tokenize(String input) {
        if (input == null || input.isBlank()) return List.of();
        return Pattern.compile("[^\\p{L}\\p{N}]+")
                .splitAsStream(input.toLowerCase(Locale.ROOT))
                .filter(s -> !s.isBlank())
                .toList();
    }

    private int levenshteinDistance(String a, String b) {
        int n = a.length();
        int m = b.length();
        if (n == 0) return m;
        if (m == 0) return n;

        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;

        for (int i = 1; i <= n; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                );
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }

    private List<Task> sorted(List<Task> tasks) {
        return tasks.stream()
                .sorted(Comparator.comparing(Task::getCreatedAt,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .reversed()
                        .thenComparing(Task::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private MonthYearFilter parseMonthQuery(String lower) {
        if (MONTHS_RU.containsKey(lower)) {
            return new MonthYearFilter(MONTHS_RU.get(lower), null);
        }
        if (lower.matches("\\d{4}-\\d{2}")) {
            int year = Integer.parseInt(lower.substring(0, 4));
            int month = Integer.parseInt(lower.substring(5, 7));
            if (month >= 1 && month <= 12) return new MonthYearFilter(month, year);
        }
        if (lower.matches("\\d{2}\\.\\d{4}")) {
            int month = Integer.parseInt(lower.substring(0, 2));
            int year = Integer.parseInt(lower.substring(3, 7));
            if (month >= 1 && month <= 12) return new MonthYearFilter(month, year);
        }
        return null;
    }

    private record MonthYearFilter(int month, Integer year) {}
    
    private Set<String> extractTagNames(String text) {
        Set<String> tags = new HashSet<>();
        Pattern pattern = Pattern.compile("#(\\w+)");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String tagName = matcher.group(1).toLowerCase();
            if (!tagName.isBlank()) {
                tags.add(tagName);
            }
        }
        return tags;
    }

    private boolean isDateQuery(String query) {
        String lowerQuery = query.toLowerCase().trim();
        return lowerQuery.equals("сегодня") || 
               lowerQuery.equals("завтра") ||
               query.matches("\\d{4}-\\d{2}-\\d{2}") ||
               query.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}");
    }
    
    private List<Task> searchTasksByDate(User user, String query) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime startDate;
        LocalDateTime endDate;
        
        String lowerQuery = query.toLowerCase().trim();
        
        if (lowerQuery.equals("сегодня")) {
            startDate = now.withHour(0).withMinute(0).withSecond(0);
            endDate = now.withHour(23).withMinute(59).withSecond(59);
        } else if (lowerQuery.equals("завтра")) {
            startDate = now.plusDays(1).withHour(0).withMinute(0).withSecond(0);
            endDate = now.plusDays(1).withHour(23).withMinute(59).withSecond(59);
        } else if (query.matches("\\d{4}-\\d{2}-\\d{2}")) {
            // Формат: ГГГГ-ММ-ДД
            startDate = LocalDateTime.parse(query + "T00:00:00");
            endDate = LocalDateTime.parse(query + "T23:59:59");
        } else if (query.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")) {
            // Формат: ГГГГ-ММ-ДД ЧЧ:ММ
            String isoDate = query.replace(" ", "T") + ":00";
            startDate = LocalDateTime.parse(isoDate);
            endDate = startDate.plusHours(1); // Ищем в пределах часа
        } else {
            return List.of();
        }
        
        return taskRepository.findByUserAndDueDateBetweenAndStatusNot(user, startDate, endDate, TaskStatus.COMPLETED);
    }

    @Transactional
    public void completeTask(Long taskId) {
        taskRepository.findById(taskId).ifPresent(task -> {
            if (task.getRecurrenceType() != null && task.getRecurrenceType() != RecurrenceType.NONE) {
                // Если задача повторяющаяся, переносим дату
                LocalDateTime nextDueDate = calculateNextDueDate(task.getDueDate(), task.getRecurrenceType());
                task.setDueDate(nextDueDate);
                
                // Переносим и напоминание, если оно было
                if (task.getReminderDate() != null) {
                    task.setReminderDate(calculateNextDueDate(task.getReminderDate(), task.getRecurrenceType()));
                }
                
                taskRepository.save(task);
            } else {
                task.setStatus(TaskStatus.COMPLETED);
                taskRepository.save(task);
            }
        });
    }

    private LocalDateTime calculateNextDueDate(LocalDateTime current, RecurrenceType type) {
        if (current == null) return null;
        return switch (type) {
            case DAILY -> current.plusDays(1);
            case WEEKLY -> current.plusWeeks(1);
            case MONTHLY -> current.plusMonths(1);
            case WEEKDAYS -> {
                LocalDateTime next = current.plusDays(1);
                while (next.getDayOfWeek().getValue() > 5) { // 6 = Saturday, 7 = Sunday
                    next = next.plusDays(1);
                }
                yield next;
            }
            default -> current;
        };
    }

    public List<Task> getActiveTasks(User user) {
        return taskRepository.findByUserAndStatus(user, TaskStatus.PENDING);
    }

    public Optional<Task> getTaskById(Long taskId) {
        return taskRepository.findById(taskId);
    }

    public Optional<Task> getTaskByIdForUser(Long taskId, Long telegramId) {
        return taskRepository.findByIdAndUser_TelegramId(taskId, telegramId);
    }

    public void deleteTask(Long taskId) {
        taskRepository.deleteById(taskId);
    }

    public List<Task> getTasksByFilter(User user, String filter) {
        LocalDateTime now = LocalDateTime.now();
        return switch (filter) {
            case "TODAY" -> getTasksDueToday(user);
            case "WEEK" -> taskRepository.findByUserAndDueDateBetweenAndStatusNot(
                    user, now, now.plusWeeks(1), TaskStatus.COMPLETED);
            case "OVERDUE" -> taskRepository.findByUserAndDueDateBeforeAndStatusNot(
                    user, now, TaskStatus.COMPLETED);
            case "PRIORITY_HIGH" -> taskRepository.findByUserAndPriorityAndStatusNot(
                    user, TaskPriority.HIGH, TaskStatus.COMPLETED);
            case "PRIORITY_MEDIUM" -> taskRepository.findByUserAndPriorityAndStatusNot(
                    user, TaskPriority.MEDIUM, TaskStatus.COMPLETED);
            case "PRIORITY_LOW" -> taskRepository.findByUserAndPriorityAndStatusNot(
                    user, TaskPriority.LOW, TaskStatus.COMPLETED);
            default -> getActiveTasks(user);
        };
    }

    public List<Task> getTasksDueToday(User user) {
        LocalDateTime now = LocalDateTime.now();
        return taskRepository.findByUserAndDueDateBetweenAndStatusNot(
                user, 
                now.withHour(0).withMinute(0).withSecond(0), 
                now.withHour(23).withMinute(59).withSecond(59), 
                TaskStatus.COMPLETED);
    }
}
