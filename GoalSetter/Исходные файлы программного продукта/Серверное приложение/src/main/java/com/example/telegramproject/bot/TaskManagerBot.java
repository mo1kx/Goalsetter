package com.example.telegramproject.bot;

import com.example.telegramproject.config.BotConfig;
import com.example.telegramproject.entity.*;
import com.example.telegramproject.service.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class TaskManagerBot extends TelegramLongPollingBot {

    private final BotConfig botConfig;
    private final UserService userService;
    private final TaskService taskService;
    private final UserDialogService dialogService;
    private final CategoryService categoryService;
    private final StatisticsService statisticsService;
    private final Map<Long, Integer> lastBotMessageByChat = new ConcurrentHashMap<>();
    private final Set<Long> usersWaitingSearchInput = ConcurrentHashMap.newKeySet();
    private static final Map<String, Integer> WEEKDAY_MAP = new HashMap<>();

    static {
        WEEKDAY_MAP.put("понедельник", 1);
        WEEKDAY_MAP.put("вторник", 2);
        WEEKDAY_MAP.put("среда", 3);
        WEEKDAY_MAP.put("четверг", 4);
        WEEKDAY_MAP.put("пятница", 5);
        WEEKDAY_MAP.put("суббота", 6);
        WEEKDAY_MAP.put("воскресенье", 7);
    }

    public TaskManagerBot(BotConfig botConfig, UserService userService, TaskService taskService,
                          UserDialogService dialogService, CategoryService categoryService,
                          StatisticsService statisticsService) {
        super(botConfig.getToken());
        log.info("Initializing TaskManagerBot with name: {} and token: {}...",
                botConfig.getName(),
                botConfig.getToken().substring(0, 5) + "...");
        this.botConfig = botConfig;
        this.userService = userService;
        this.taskService = taskService;
        this.dialogService = dialogService;
        this.categoryService = categoryService;
        this.statisticsService = statisticsService;
    }

    @Override
    public String getBotUsername() {
        return botConfig.getName();
    }

    @Override
    public void onUpdateReceived(Update update) {
        try {
            if (update.hasMessage() && update.getMessage().hasText()) {
                handleTextMessage(update);
            } else if (update.hasCallbackQuery()) {
                handleCallbackQuery(update);
            }
        } catch (Exception e) {
            log.error("Error processing update", e);
            // Чтобы пользователь не видел "тишину", сообщим о проблеме.
            try {
                if (update.hasMessage()) {
                    long chatId = update.getMessage().getChatId();
                    sendTransientMessage(chatId, "Ошибка обработки. Попробуйте еще раз.");
                }
            } catch (Exception ignored) {
                // Ничего
            }
        }
    }

    private void handleTextMessage(Update update) {
        String text = update.getMessage().getText();
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();

        // Регистрируем пользователя, если его нет
        userService.registerUser(userId, update.getMessage().getFrom().getFirstName(),
                                update.getMessage().getFrom().getUserName());

        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        DialogState state = dialogOpt.map(UserDialog::getState).orElse(DialogState.NONE);
        boolean waitingSearchInput = usersWaitingSearchInput.contains(userId);

        // Поддержка алиасов: нормализуем текст, чтобы кнопки reply-клавиатуры распознавались даже при пробелах/эмодзи
        String normalizedText = text.trim().toLowerCase().replaceAll("\\s+", " ");

        // Ввод поискового запроса после нажатия кнопки "Поиск":
        // любой текст ищем по задачам, но команды со слешем оставляем как команды.
        if (waitingSearchInput && !normalizedText.contains("поиск") && !text.startsWith("/")) {
            try {
                processSearch(chatId, userId, text);
            } catch (Exception searchEx) {
                log.error("Search failed for userId={} query='{}'", userId, text, searchEx);
                sendMessage(chatId, "Ошибка поиска. Проверь запрос и попробуй еще раз.");
            } finally {
                usersWaitingSearchInput.remove(userId);
            }
            return;
        }
        if (normalizedText.equals("➕ новая задача")) {
            startNewTaskDialog(chatId, userId);
            return;
        }
        if (normalizedText.equals("новая задача")) {
            startNewTaskDialog(chatId, userId);
            return;
        }
        if (normalizedText.equals("📋 мои задачи")) {
            showTaskList(chatId, userId);
            return;
        }
        if (normalizedText.equals("мои задачи")) {
            showTaskList(chatId, userId);
            return;
        }
        if (normalizedText.equals("✏️ редактировать")) {
            startEditTaskDialog(chatId, userId);
            return;
        }
        if (normalizedText.equals("редактировать")) {
            startEditTaskDialog(chatId, userId);
            return;
        }
        // Кнопка поиска должна отрабатываться всегда, независимо от точного текста (эмодзи/пробелы)
        if (normalizedText.contains("поиск") && !waitingSearchInput) {
            try {
                startSearchDialog(chatId, userId);
            } catch (Exception e) {
                log.error("Failed to start search flow for userId {}", userId, e);
                sendMessage(chatId, "Не удалось открыть поиск. Попробуй еще раз.");
            }
            return;
        }
        if (normalizedText.equals("📊 статистика")) {
            showStatistics(chatId, userId);
            return;
        }
        if (normalizedText.equals("статистика")) {
            showStatistics(chatId, userId);
            return;
        }
        if (normalizedText.equals("🔔 уведомления")) {
            showNotificationsSettings(chatId, userId);
            return;
        }
        if (normalizedText.equals("уведомления")) {
            showNotificationsSettings(chatId, userId);
            return;
        }
        if (normalizedText.equals("❓ помощь")) {
            sendHelpMessage(chatId);
            return;
        }
        if (normalizedText.equals("помощь")) {
            sendHelpMessage(chatId);
            return;
        }
        if (normalizedText.equals("new task") || normalizedText.equals("/new task") ||
                normalizedText.equals("новая задача") || normalizedText.equals("/новая задача")) {
            startNewTaskDialog(chatId, userId);
            return;
        }

        if (text.startsWith("/") && !"/skip".equalsIgnoreCase(text.trim())) {
            handleCommand(chatId, userId, text);
            return;
        }

        // Быстрое создание задачи из обычной фразы (когда пользователь не в диалоге)
        if (state == DialogState.NONE) {
            if (tryCreateQuickTask(chatId, userId, text)) {
                return;
            }
        }

        switch (state) {
            case WAITING_FOR_TASK_TITLE -> processTaskTitle(chatId, userId, text);
            case WAITING_FOR_TASK_DESCRIPTION -> processTaskDescription(chatId, userId, text);
            case WAITING_FOR_TASK_PRIORITY -> processPrioritySelection(chatId, userId, text);
            case WAITING_FOR_TASK_CATEGORY -> processCategorySelection(chatId, userId, text);
            case WAITING_FOR_TASK_DUE_DATE -> processTaskDueDate(chatId, userId, text);
            // Состояния для редактирования
            case WAITING_FOR_EDIT_TASK_TITLE -> processEditTaskTitle(chatId, userId, text);
            case WAITING_FOR_EDIT_TASK_DESCRIPTION -> processEditTaskDescription(chatId, userId, text);
            case WAITING_FOR_EDIT_TASK_DUE_DATE -> processEditTaskDueDate(chatId, userId, text);
            default -> sendTransientMessage(chatId, "Не понял сообщение. Нажмите /help.");
        }
    }

    private boolean tryCreateQuickTask(long chatId, long userId, String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.length() < 3) return false;

        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.equals("ок") || lower.equals("спасибо") || lower.equals("понял")) return false;

        Optional<User> userOpt = userService.findById(userId);
        if (userOpt.isEmpty()) return false;

        ParsedQuickTask parsed = parseQuickTask(text);
        if (parsed.title() == null || parsed.title().isBlank()) return false;

        Task task = Task.builder()
                .user(userOpt.get())
                .title(parsed.title())
                .description(null)
                .priority(parsed.priority())
                .category(null)
                .dueDate(parsed.dueDate())
                .reminderDate(null)
                .recurrenceType(RecurrenceType.NONE)
                .status(TaskStatus.PENDING)
                .build();

        taskService.createTask(task);

        StringBuilder ack = new StringBuilder("✅ Быстро добавил задачу: *")
                .append(escapeMarkdown(parsed.title()))
                .append("*");
        if (parsed.dueDate() != null) {
            ack.append("\n⏰ ").append(parsed.dueDate().toString().replace("T", " "));
        }
        ack.append("\n⚡ ").append(parsed.priority().getDisplayName());
        sendMessage(chatId, ack.toString());
        return true;
    }

    private ParsedQuickTask parseQuickTask(String rawText) {
        String lower = rawText.toLowerCase(Locale.ROOT).trim();

        TaskPriority priority = TaskPriority.MEDIUM;
        if (lower.contains("срочно") || lower.contains("важно") || lower.contains("асап") || lower.contains("urgent")) {
            priority = TaskPriority.HIGH;
        } else if (lower.contains("не срочно") || lower.contains("можно потом")) {
            priority = TaskPriority.LOW;
        }

        LocalDateTime dueDate = null;
        LocalDateTime base = LocalDateTime.now();
        LocalDateTime dayBase = base;
        boolean hasDayHint = false;
        boolean hasTimeHint = false;

        if (lower.contains("послезавтра")) {
            dayBase = base.plusDays(2);
            hasDayHint = true;
        } else if (lower.contains("завтра")) {
            dayBase = base.plusDays(1);
            hasDayHint = true;
        } else if (lower.contains("сегодня")) {
            dayBase = base;
            hasDayHint = true;
        } else {
            for (Map.Entry<String, Integer> e : WEEKDAY_MAP.entrySet()) {
                if (lower.contains(e.getKey())) {
                    int target = e.getValue();
                    int current = base.getDayOfWeek().getValue();
                    int shift = target - current;
                    if (shift <= 0) shift += 7;
                    dayBase = base.plusDays(shift);
                    hasDayHint = true;
                    break;
                }
            }
        }

        LocalTime time = null;
        Matcher explicitTime = Pattern.compile("\\b(\\d{1,2})[:.](\\d{2})\\b").matcher(lower);
        if (explicitTime.find()) {
            int hour = Integer.parseInt(explicitTime.group(1));
            int minute = Integer.parseInt(explicitTime.group(2));
            if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
                time = LocalTime.of(hour, minute);
                hasTimeHint = true;
            }
        } else {
            Matcher shortTime = Pattern.compile("\\bв\\s*(\\d{1,2})\\b").matcher(lower);
            if (shortTime.find()) {
                int hour = Integer.parseInt(shortTime.group(1));
                if (hour >= 0 && hour <= 23) {
                    time = LocalTime.of(hour, 0);
                    hasTimeHint = true;
                }
            }
        }

        if (time == null) {
            if (lower.contains("после полудня")) {
                time = LocalTime.of(12, 0);
                hasTimeHint = true;
            } else if (lower.contains("утром")) {
                time = LocalTime.of(9, 0);
                hasTimeHint = true;
            } else if (lower.contains("днем") || lower.contains("днём")) {
                time = LocalTime.of(14, 0);
                hasTimeHint = true;
            } else if (lower.contains("вечером")) {
                time = LocalTime.of(19, 0);
                hasTimeHint = true;
            } else if (lower.contains("ночью")) {
                time = LocalTime.of(22, 0);
                hasTimeHint = true;
            }
        }

        if (hasDayHint || hasTimeHint) {
            LocalTime finalTime = time != null ? time : LocalTime.of(12, 0);
            dueDate = LocalDateTime.of(dayBase.toLocalDate(), finalTime);
        }

        String cleaned = lower;
        cleaned = cleaned.replaceAll("\\b(сегодня|завтра|послезавтра)\\b", " ");
        cleaned = cleaned.replaceAll("\\b(понедельник|вторник|среда|четверг|пятница|суббота|воскресенье)\\b", " ");
        cleaned = cleaned.replaceAll("\\b(срочно|важно|асап|urgent|не срочно|можно потом)\\b", " ");
        cleaned = cleaned.replaceAll("\\b(утром|днем|днём|вечером|ночью|после полудня)\\b", " ");
        cleaned = cleaned.replaceAll("\\bв\\s*\\d{1,2}(?:[:.]\\d{2})?\\b", " ");
        cleaned = cleaned.replaceAll("\\b\\d{1,2}[:.]\\d{2}\\b", " ");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();

        String title = cleaned.isBlank() ? rawText.trim() : cleaned;
        title = Character.toUpperCase(title.charAt(0)) + title.substring(1);

        return new ParsedQuickTask(title, priority, dueDate);
    }

    private record ParsedQuickTask(String title, TaskPriority priority, LocalDateTime dueDate) {}

    private void handleCommand(long chatId, long userId, String command) {
        usersWaitingSearchInput.remove(userId);

        // Сбрасываем текущий диалог при любой команде (кроме тех, что внутри диалога, если такие будут)
        if (!command.equals("/skip")) {
            dialogService.resetDialog(userId);
        }

        if (command.startsWith("/search") || command.startsWith("/serch")) {
            String[] parts = command.split(" ", 2);
            if (parts.length < 2 || parts[1].trim().isEmpty()) {
                startSearchDialog(chatId, userId);
            } else {
                processSearch(chatId, userId, parts[1].trim());
            }
            return;
        }

        switch (command) {
            case "/start" -> sendWelcomeMessage(chatId, userId);
            case "/newtask" -> startNewTaskDialog(chatId, userId);
            case "/tasks" -> showTaskList(chatId, userId);
            case "/edit" -> startEditTaskDialog(chatId, userId);
            case "/stats" -> showStatistics(chatId, userId);
            case "/notifications" -> showNotificationsSettings(chatId, userId);
            case "/cancel" -> sendMessage(chatId, "Действие отменено.");
            case "/help" -> sendHelpMessage(chatId);
            default -> sendTransientMessage(chatId, "Такой команды нет. Нажмите /help.");
        }
    }

    private void processSearch(long chatId, long userId, String query) {
        String trimmedQuery = query == null ? "" : query.trim();
        if (trimmedQuery.isEmpty()) {
            sendTransientMessage(chatId, "Введите запрос для поиска.");
            return;
        }

        Optional<User> userOpt = userService.findById(userId);
        if (userOpt.isEmpty()) {
            sendMessage(chatId, "Пользователь не найден. Нажмите /start и попробуйте снова.");
            return;
        }
        User user = userOpt.get();
        List<Task> tasks = taskService.searchTasks(user, trimmedQuery);

        if (tasks.isEmpty()) {
            String searchType = getSearchTypeLabel(trimmedQuery);
            SendMessage empty = new SendMessage();
            empty.setChatId(String.valueOf(chatId));
            empty.setParseMode("Markdown");
            empty.setText(String.format(
                    "🔍 *Поиск*\n\n" +
                            "Ничего не найдено по запросу: \"%s\" (%s)\n\n" +
                            "Попробуйте другой запрос или фильтр.",
                    escapeMarkdown(trimmedQuery), searchType
            ));
            empty.setReplyMarkup(emptyStateKeyboard());
            try {
                executeAndReplaceLast(chatId, empty);
            } catch (TelegramApiException e) {
                log.error("Error showing empty search state", e);
                sendTransientMessage(chatId, "Ничего не найдено. Попробуй изменить запрос.");
            }
            return;
        }

        String searchType = getSearchTypeLabel(trimmedQuery);

        int total = tasks.size();
        int maxToShow = 8;
        List<Task> tasksToShow = tasks.subList(0, Math.min(maxToShow, total));

        StringBuilder sb = new StringBuilder(String.format(
                "🔍 *Поиск (%s)*\nНайдено: *%d*\n\n",
                searchType, total
        ));
        sb.append(String.format("Запрос: \"%s\"\n\n", escapeMarkdown(trimmedQuery)));
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (Task task : tasksToShow) {
            sb.append("🗂 *").append(escapeMarkdown(task.getTitle())).append("*\n");
            if (task.getDescription() != null && !task.getDescription().isBlank()) {
                sb.append("📝 ").append(escapeMarkdown(task.getDescription())).append("\n");
            }
            sb.append("⚡ ").append(task.getPriority().getDisplayName()).append("\n");
            sb.append("📁 ").append(task.getCategory() != null ? escapeMarkdown(task.getCategory().getName()) : "Без категории").append("\n");
            if (task.getDueDate() != null) {
                sb.append("⏰ ").append(task.getDueDate().toString().replace("T", " ")).append("\n");
            }
            sb.append("\n");

            rows.add(List.of(
                createBtn("✅ Готово", "DONE_" + task.getId()),
                createBtn("✏️ Изменить", "EDIT_" + task.getId()),
                createBtn("🗑 Удалить", "DELETE_" + task.getId())
            ));
        }
        rows.add(List.of(
                createBtn("🔄 Новый поиск", "NAV_SEARCH"),
                createBtn("📋 Все задачи", "NAV_TASKS")
        ));

        markup.setKeyboard(rows);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(sb.toString());
        message.setParseMode("Markdown");
        message.setReplyMarkup(markup);

        if (total > maxToShow) {
            message.setText(sb + String.format("\nПоказаны первые *%d* из *%d*. Уточни запрос.", maxToShow, total));
        }

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing search results", e);
            sendMessage(chatId, "Ошибка при выполнении поиска. Убедитесь, что текст не содержит спецсимволов.");
        }
    }

    private String getSearchTypeLabel(String trimmedQuery) {
        if (trimmedQuery == null) return "по тексту";
        String qLower = trimmedQuery.toLowerCase();
        if (trimmedQuery.contains("#")) return "по тегам";
        if (qLower.equals("сегодня") || qLower.equals("завтра") || trimmedQuery.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return "по дате";
        }
        return "по тексту";
    }

    private void showTaskList(long chatId, long userId) {
        showTaskList(chatId, userId, "ALL");
    }

    private void showTaskList(long chatId, long userId, String filter) {
        Optional<User> userOpt = userService.findById(userId);
        if (userOpt.isEmpty()) {
            sendMessage(chatId, "Пользователь не найден. Нажмите /start и попробуйте снова.");
            return;
        }
        User user = userOpt.get();
        List<Task> tasks = taskService.getTasksByFilter(user, filter);

        String title = switch (filter) {
            case "TODAY" -> "📅 *Задачи на сегодня:*";
            case "WEEK" -> "🗓️ *Задачи на неделю:*";
            case "OVERDUE" -> "⚠️ *Просроченные задачи:*";
            case "PRIORITY_HIGH" -> "🔴 *Задачи с высоким приоритетом:*";
            case "PRIORITY_MEDIUM" -> "🟡 *Задачи со средним приоритетом:*";
            case "PRIORITY_LOW" -> "🟢 *Задачи с низким приоритетом:*";
            default -> "📋 *Все активные задачи:*";
        };

        if (tasks.isEmpty()) {
            SendMessage empty = new SendMessage();
            empty.setChatId(String.valueOf(chatId));
            empty.setParseMode("Markdown");
            empty.setText(title + "\n\nПока пусто 👀");
            empty.setReplyMarkup(emptyStateKeyboard());
            try {
                executeAndReplaceLast(chatId, empty);
            } catch (TelegramApiException e) {
                log.error("Error showing empty task state", e);
                sendMessage(chatId, "Задач не найдено.");
            }
            return;
        }

        StringBuilder sb = new StringBuilder(title).append("\n\n");
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        // Кнопки фильтров в начале
        rows.add(List.of(
            createBtn("📋 Все", "FILTER_ALL"),
            createBtn("📅 Сегодня", "FILTER_TODAY"),
            createBtn("🗓 Неделя", "FILTER_WEEK"),
            createBtn("⚠️ Просроч.", "FILTER_OVERDUE")
        ));
        rows.add(List.of(
            createBtn("🔴 Высокий", "FILTER_PRIORITY_HIGH"),
            createBtn("🟡 Средний", "FILTER_PRIORITY_MEDIUM"),
            createBtn("🟢 Низкий", "FILTER_PRIORITY_LOW")
        ));

        for (Task task : tasks) {
            sb.append("🗂 *").append(escapeMarkdown(task.getTitle())).append("*\n");
            if (task.getDescription() != null && !task.getDescription().isBlank()) {
                sb.append("📝 ").append(escapeMarkdown(task.getDescription())).append("\n");
            }
            sb.append("⚡ ").append(task.getPriority().getDisplayName()).append("\n");
            sb.append("📁 ").append(task.getCategory() != null ? escapeMarkdown(task.getCategory().getName()) : "Без категории").append("\n");
            if (task.getDueDate() != null) {
                sb.append("⏰ ").append(task.getDueDate().toString().replace("T", " ")).append("\n");
            }
            if (task.getRecurrenceType() != null && task.getRecurrenceType() != RecurrenceType.NONE) {
                sb.append("♻️ ").append(task.getRecurrenceType().getDisplayName()).append("\n");
            }
            sb.append("\n");

            rows.add(List.of(
                createBtn("✅ Готово", "DONE_" + task.getId()),
                createBtn("✏️ Изменить", "EDIT_" + task.getId()),
                createBtn("🗑 Удалить", "DELETE_" + task.getId())
            ));
        }
        rows.add(List.of(
                createBtn("🔍 Поиск", "NAV_SEARCH"),
                createBtn("➕ Новая", "NAV_NEW")
        ));

        markup.setKeyboard(rows);

        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(sb.toString());
        message.setParseMode("Markdown");
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing task list", e);
            sendMessage(chatId, "Ошибка при выводе списка задач.");
        }
    }

    private void showFilterButtons(long chatId) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Фильтр задач:");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        rows.add(List.of(
            createBtn("📋 Все", "FILTER_ALL"),
            createBtn("📅 Сегодня", "FILTER_TODAY"),
            createBtn("🗓 Неделя", "FILTER_WEEK"),
            createBtn("⚠️ Просроч.", "FILTER_OVERDUE")
        ));
        rows.add(List.of(
            createBtn("🔴 Высокий", "FILTER_PRIORITY_HIGH"),
            createBtn("🟡 Средний", "FILTER_PRIORITY_MEDIUM"),
            createBtn("🟢 Низкий", "FILTER_PRIORITY_LOW")
        ));
        markup.setKeyboard(rows);

        message.setReplyMarkup(markup);
        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing filter buttons", e);
        }
    }

    private void showStatistics(long chatId, long userId) {
        Optional<User> userOpt = userService.findById(userId);
        if (userOpt.isEmpty()) {
            sendMessage(chatId, "Пользователь не найден. Нажмите /start и попробуйте снова.");
            return;
        }
        User user = userOpt.get();
        Map<String, Object> stats = statisticsService.getUserStatistics(user);

        long total = (long) stats.get("total");
        long completed = (long) stats.get("completed");
        long weekly = (long) stats.get("weekly");
        long daily = (long) stats.get("daily");
        double rate = (double) stats.get("rate");
        int streak = (int) stats.get("streak");

        String streakEmoji = getStreakEmoji(streak);
        String streakMessage = streak > 0
            ? String.format("%s Серия дней без пропусков: *%d день(ей)*", streakEmoji, streak)
            : "💔 Серия дней: *0 дней*\n(Выполни задачу сегодня, чтобы начать серию!)";

        String message = String.format(
            "📊 *Твоя статистика:*\n\n" +
            "✅ Выполнено всего: *%d*\n" +
            "📅 Выполнено сегодня: *%d*\n" +
            "📈 Выполнено за неделю: *%d*\n" +
            "📝 Создано задач: *%d*\n" +
            "🎯 Процент успеха: *%.1f%%*\n\n" +
            "%s\n\n" +
            "%s",
            completed, daily, weekly, total, rate,
            getProgressBar(rate),
            streakMessage
        );

        sendMessage(chatId, message);
    }

    private String getStreakEmoji(int streak) {
        if (streak == 0) return "💔";
        if (streak < 3) return "🔥";
        if (streak < 7) return "🔥🔥";
        if (streak < 14) return "🔥🔥🔥";
        if (streak < 30) return "⭐";
        if (streak < 60) return "⭐⭐";
        return "⭐⭐⭐";
    }

    private String getProgressBar(double percentage) {
        int bars = (int) (percentage / 10);
        StringBuilder sb = new StringBuilder("Progress: [");
        for (int i = 0; i < 10; i++) {
            if (i < bars) sb.append("🔵");
            else sb.append("⚪");
        }
        sb.append(String.format("] %.0f%%", percentage));
        return sb.toString();
    }

    private void sendHelpMessage(long chatId) {
        String help = "⚡ *Быстрые команды:*\n\n" +
                "/newtask — новая задача\n" +
                "/tasks — мои задачи\n" +
                "/edit — изменить задачу\n" +
                "/search текст|#тег|сегодня (или /serch — алиас)\n" +
                "/stats — прогресс\n" +
                "/notifications — уведомления\n" +
                "/cancel — отмена\n" +
                "/help — помощь";
        sendMessage(chatId, help, mainMenuKeyboard());
    }

    private void showNotificationsSettings(long chatId, long userId) {
        boolean enabled = userService.areNotificationsEnabled(userId);

        String status = enabled ? "✅ Включены" : "🔕 Выключены";
        String description = enabled
            ? "Ты получаешь:\n• ☀️ Утренний список дел (9:00)\n• 📌 Напоминание о задачах (18:00)\n• 🌙 Вечерний отчёт (21:00)\n• ⏰ Напоминания о дедлайнах"
            : "Уведомления отключены. Ты не будешь получать автоматические напоминания.";

        String message = String.format("🔔 *Уведомления*\n\nСтатус: %s\n\n%s", status, description);

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        if (enabled) {
            rows.add(List.of(createBtn("🔕 Выключить", "NOTIF_OFF")));
        } else {
            rows.add(List.of(createBtn("✅ Включить", "NOTIF_ON")));
        }

        markup.setKeyboard(rows);

        SendMessage sendMessage = new SendMessage();
        sendMessage.setChatId(String.valueOf(chatId));
        sendMessage.setText(message);
        sendMessage.setParseMode("Markdown");
        sendMessage.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, sendMessage);
        } catch (TelegramApiException e) {
            log.error("Error showing notifications settings", e);
            sendMessage(chatId, "Ошибка при отображении настроек уведомлений.");
        }
    }

    private void startNewTaskDialog(long chatId, long userId) {
        log.info("Starting new task dialog for userId: {}", userId);
        dialogService.resetDialog(userId);
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_TITLE);
        sendTransientMessage(chatId, "Название задачи:");
    }

    private void processTaskTitle(long chatId, long userId, String title) {
        dialogService.addData(userId, "title", title);
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_DESCRIPTION);
        sendTransientMessage(chatId, "Описание (или /skip):");
    }

    private void processTaskDescription(long chatId, long userId, String description) {
        if (!description.equals("/skip")) {
            dialogService.addData(userId, "description", description);
        }
        showPriorityKeyboard(chatId, userId);
    }

    private void showPriorityKeyboard(long chatId, long userId) {
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_PRIORITY);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Приоритет:");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (TaskPriority priority : TaskPriority.values()) {
            InlineKeyboardButton button = new InlineKeyboardButton();
            button.setText(priority.getDisplayName());
            button.setCallbackData("PRIORITY_" + priority.name());
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(button);
            rows.add(row);
        }
        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing priority keyboard", e);
        }
    }

    private void handleCallbackQuery(Update update) {
        String data = update.getCallbackQuery().getData();
        long chatId = update.getCallbackQuery().getMessage().getChatId();
        long userId = update.getCallbackQuery().getFrom().getId();

        // Регистрируем пользователя при нажатии кнопки (если ещё не зарегистрирован)
        userService.registerUser(userId,
                update.getCallbackQuery().getFrom().getFirstName(),
                update.getCallbackQuery().getFrom().getUserName());

        // Ответ на callback, чтобы убрать индикатор загрузки на кнопке
        try {
            AnswerCallbackQuery answer = new AnswerCallbackQuery(update.getCallbackQuery().getId());
            execute(answer);
        } catch (TelegramApiException e) {
            log.warn("Failed to answer callback query: {}", e.getMessage());
        }

        if (data.startsWith("REMINDER_")) {
            processReminderSelection(chatId, userId, Integer.parseInt(data.replace("REMINDER_", "")));
        } else if (data.startsWith("RECURRENCE_")) {
            processRecurrenceSelection(chatId, userId, data.replace("RECURRENCE_", ""));
        } else if (data.startsWith("PRIORITY_")) {
            processPrioritySelection(chatId, userId, data.replace("PRIORITY_", ""));
        } else if (data.startsWith("CATEGORY_")) {
            processCategorySelection(chatId, userId, data.replace("CATEGORY_", ""));
        } else if (data.startsWith("DONE_")) {
            processTaskDone(chatId, userId, Long.parseLong(data.replace("DONE_", "")));
        } else if (data.startsWith("DELETE_")) {
            processTaskDelete(chatId, userId, Long.parseLong(data.replace("DELETE_", "")));
        } else if (data.startsWith("FILTER_")) {
            showTaskList(chatId, userId, data.replace("FILTER_", ""));
        } else if (data.startsWith("SEARCH_Q_")) {
            processSearch(chatId, userId, mapQuickSearchToQuery(data.replace("SEARCH_Q_", "")));
            usersWaitingSearchInput.remove(userId);
        } else if (data.equals("NAV_SEARCH")) {
            startSearchDialog(chatId, userId);
        } else if (data.equals("NAV_TASKS")) {
            showTaskList(chatId, userId);
        } else if (data.equals("NAV_NEW")) {
            startNewTaskDialog(chatId, userId);
        } else if (data.startsWith("EDIT_FIELD_")) {
            processEditFieldSelection(chatId, userId, data.replace("EDIT_FIELD_", ""));
        } else if (data.startsWith("EDIT_")) {
            String editData = data.replace("EDIT_", "");
            if (editData.matches("\\d+")) {
                // Это ID задачи
                processEditTaskSelection(chatId, userId, Long.parseLong(editData));
            } else if (editData.equals("SAVE")) {
                saveEditedTask(chatId, userId);
            } else if (editData.equals("CANCEL")) {
                dialogService.resetDialog(userId);
                sendMessage(chatId, "Редактирование отменено.");
            } else if (editData.startsWith("PRIORITY_")) {
                processEditPrioritySelection(chatId, userId, editData.replace("PRIORITY_", ""));
            } else if (editData.startsWith("CATEGORY_")) {
                processEditCategorySelection(chatId, userId, editData.replace("CATEGORY_", ""));
            } else if (editData.startsWith("REMIND_")) {
                processEditReminderSelection(chatId, userId, Integer.parseInt(editData.replace("REMIND_", "")));
            } else if (editData.startsWith("RECURRENCE_")) {
                processEditRecurrenceSelection(chatId, userId, editData.replace("RECURRENCE_", ""));
            }
        } else if (data.startsWith("NOTIF_")) {
            String action = data.replace("NOTIF_", "");
            if (action.equals("ON")) {
                userService.toggleNotifications(userId, true);
                sendMessage(chatId, "✅ Уведомления включены!\n\nТеперь ты будешь получать:\n" +
                        "• ☀️ Утренний список дел (9:00)\n" +
                        "• 📌 Напоминание о незакрытых задачах (18:00)\n" +
                        "• 🌙 Вечерний отчёт (21:00)\n" +
                        "• ⏰ Напоминания о дедлайнах");
            } else if (action.equals("OFF")) {
                userService.toggleNotifications(userId, false);
                sendMessage(chatId, "🔕 Уведомления выключены.\n\nИспользуй /notifications чтобы включить их снова.");
            }
        } else {
            sendTransientMessage(chatId, "Кнопка устарела. Откройте актуальное меню командой /tasks или /help.");
        }
    }

    private void startSearchDialog(long chatId, long userId) {
        usersWaitingSearchInput.add(userId);

        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setParseMode("Markdown");
        message.setText("🔎 *Поиск задач*\n\n" +
                "Выберите фильтр кнопкой *или* напишите любой текст.\n" +
                "Я ищу по названию, описанию, категории, тегам и дате.\n" +
                "Можно с опечатками: `матемтика` → `математика`.");
        message.setReplyMarkup(searchQuickKeyboard());

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing search dialog", e);
            sendTransientMessage(chatId, "Поиск. Введите запрос: текст / #тег / сегодня / завтра / месяц / категория");
        }
    }

    private InlineKeyboardMarkup searchQuickKeyboard() {
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(
                createBtn("📅 Сегодня", "SEARCH_Q_TODAY"),
                createBtn("➡️ Завтра", "SEARCH_Q_TOMORROW")
        ));
        rows.add(List.of(
                createBtn("🗓 Неделя", "SEARCH_Q_WEEK"),
                createBtn("🗂 Месяц", "SEARCH_Q_MONTH")
        ));
        rows.add(List.of(
                createBtn("⚠️ Просроченные", "SEARCH_Q_OVERDUE"),
                createBtn("🔴 Высокий", "SEARCH_Q_HIGH")
        ));

        markup.setKeyboard(rows);
        return markup;
    }

    private String mapQuickSearchToQuery(String quick) {
        return switch (quick) {
            case "TODAY" -> "сегодня";
            case "TOMORROW" -> "завтра";
            case "WEEK" -> "неделя";
            case "MONTH" -> "месяц";
            case "OVERDUE" -> "просроченные";
            case "HIGH" -> "высокий приоритет";
            default -> "";
        };
    }

    private InlineKeyboardMarkup emptyStateKeyboard() {
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        rows.add(List.of(
                createBtn("➕ Создать задачу", "NAV_NEW"),
                createBtn("🔍 Поиск", "NAV_SEARCH")
        ));
        rows.add(List.of(createBtn("📋 Все задачи", "NAV_TASKS")));
        markup.setKeyboard(rows);
        return markup;
    }

    private void processReminderSelection(long chatId, long userId, int minutes) {
        log.info("Processing reminder selection: {} minutes for userId: {}", minutes, userId);
        if (minutes > 0) {
            dialogService.addData(userId, "reminderMinutes", String.valueOf(minutes));
        }
        showRecurrenceKeyboard(chatId, userId);
    }

    private void showRecurrenceKeyboard(long chatId, long userId) {
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_RECURRENCE);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Как часто повторять задачу?");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(createBtn("Один раз", "RECURRENCE_NONE")));
        rows.add(List.of(createBtn("Ежедневно", "RECURRENCE_DAILY"), createBtn("Еженедельно", "RECURRENCE_WEEKLY")));
        rows.add(List.of(createBtn("Ежемесячно", "RECURRENCE_MONTHLY"), createBtn("По будням", "RECURRENCE_WEEKDAYS")));

        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing recurrence keyboard", e);
        }
    }

    private void processRecurrenceSelection(long chatId, long userId, String recurrence) {
        log.info("Processing recurrence selection: {} for userId: {}", recurrence, userId);
        if (!recurrence.equals("NONE")) {
            dialogService.addData(userId, "recurrence", recurrence);
        }
        saveTaskAndFinish(chatId, userId);
    }

    private void processTaskDone(long chatId, long userId, Long taskId) {
        Optional<Task> taskOpt = taskService.getTaskByIdForUser(taskId, userId);
        if (taskOpt.isEmpty()) {
            sendMessage(chatId, "У вас нет доступа к этой задаче.");
            return;
        }

        Task before = taskOpt.get();
        RecurrenceType recurrenceType = before.getRecurrenceType();

        taskService.completeTask(taskId);

        // Досчитываем состояние после переноса/закрытия
        Optional<Task> afterOpt = taskService.getTaskByIdForUser(taskId, userId);
        Task after = afterOpt.orElse(before);

        if (recurrenceType != null && recurrenceType != RecurrenceType.NONE) {
            String nextDue = after.getDueDate() != null ? after.getDueDate().toString().replace("T", " ") : "следующий дедлайн";
            sendMessage(chatId, "✅ Выполнено! Следующее: " + nextDue);
        } else {
            sendMessage(chatId, "✅ Выполнено. Задача закрыта.");
        }
        showTaskList(chatId, userId); // Показываем обновленный список
    }

    private void processTaskDelete(long chatId, long userId, Long taskId) {
        Optional<Task> taskOpt = taskService.getTaskByIdForUser(taskId, userId);
        if (taskOpt.isEmpty()) {
            sendMessage(chatId, "У вас нет доступа к этой задаче.");
            return;
        }
        taskService.deleteTask(taskId);
        sendMessage(chatId, "❌ Задача удалена.");
        showTaskList(chatId, userId); // Показываем обновленный список
    }

    private void processPrioritySelection(long chatId, long userId, String priorityInput) {
        log.info("Processing priority selection: {} for userId: {}", priorityInput, userId);
        String priorityName = null;
        String normInput = priorityInput.trim();
        String normInputLetters = normInput.replaceAll("[^\\p{L}\\s]", "");
        for (TaskPriority p : TaskPriority.values()) {
            String display = p.getDisplayName();
            String displayLetters = display.replaceAll("[^\\p{L}\\s]", "");
            if (p.name().equalsIgnoreCase(normInput)
                    || display.equalsIgnoreCase(normInput)
                    || displayLetters.equalsIgnoreCase(normInputLetters)) {
                priorityName = p.name();
                break;
            }
        }

        if (priorityName == null) {
            sendMessage(chatId, "Выберите приоритет кнопкой или напишите: Низкий / Средний / Высокий.");
            return;
        }

        dialogService.addData(userId, "priority", priorityName);
        showCategoryKeyboard(chatId, userId);
    }

    private void showCategoryKeyboard(long chatId, long userId) {
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_CATEGORY);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Категория:");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (Category category : categoryService.getAllCategories()) {
            InlineKeyboardButton button = new InlineKeyboardButton();
            button.setText(category.getName());
            button.setCallbackData("CATEGORY_" + category.getName());
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(button);
            rows.add(row);
        }
        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing category keyboard", e);
        }
    }

    private void processCategorySelection(long chatId, long userId, String categoryInput) {
        log.info("Processing category selection: {} for userId: {}", categoryInput, userId);
        Optional<Category> category = categoryService.findByName(categoryInput);
        if (category.isEmpty()) {
            // Пытаемся найти без учета регистра
            category = categoryService.getAllCategories().stream()
                    .filter(c -> c.getName().equalsIgnoreCase(categoryInput))
                    .findFirst();
        }

        if (category.isEmpty()) {
            sendMessage(chatId, "Такой категории нет. Выберите кнопку или напишите название.");
            return;
        }

        dialogService.addData(userId, "category", category.get().getName());
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_DUE_DATE);
        sendTransientMessage(chatId, "Дедлайн: ГГГГ-ММ-ДД ЧЧ:ММ (или /skip)");
    }

    private void processTaskDueDate(long chatId, long userId, String dateStr) {
        log.info("Processing due date selection: {} for userId: {}", dateStr, userId);
        if (!dateStr.equals("/skip")) {
            try {
                String isoDate = dateStr.replace(" ", "T") + ":00";
                LocalDateTime.parse(isoDate);
                dialogService.addData(userId, "dueDate", isoDate);
                showReminderKeyboard(chatId, userId);
            } catch (DateTimeParseException e) {
                sendTransientMessage(chatId, "Неверный формат даты. Попробуйте еще раз или напишите /skip:");
            }
        } else {
            saveTaskAndFinish(chatId, userId);
        }
    }

    private void showReminderKeyboard(long chatId, long userId) {
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_TASK_REMINDER_TIME);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("За сколько времени до дедлайна напомнить?");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(createBtn("15 мин", "REMINDER_15"), createBtn("30 мин", "REMINDER_30")));
        rows.add(List.of(createBtn("1 час", "REMINDER_60"), createBtn("2 часа", "REMINDER_120")));
        rows.add(List.of(createBtn("1 день", "REMINDER_1440"), createBtn("Без напоминания", "REMINDER_0")));

        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing reminder keyboard", e);
        }
    }

    private InlineKeyboardButton createBtn(String text, String data) {
        InlineKeyboardButton btn = new InlineKeyboardButton();
        btn.setText(text);
        btn.setCallbackData(data);
        return btn;
    }

    private void saveTaskAndFinish(long chatId, long userId) {
        log.info("Starting saveTaskAndFinish for userId: {}", userId);
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isEmpty()) {
            log.error("No dialog found for userId: {}", userId);
            sendMessage(chatId, "Ошибка: данные диалога не найдены. Попробуйте создать задачу заново.");
            return;
        }
        UserDialog dialog = dialogOpt.get();
        User user = userService.findById(userId).orElse(null);
        if (user == null) {
            log.error("No user found for userId: {}", userId);
            sendMessage(chatId, "Ошибка: пользователь не найден.");
            return;
        }

        try {
            log.info("Dialog data for saving: {}", dialog.getData());

            String title = dialog.getData().get("title");
            if (title == null || title.isEmpty()) {
                sendMessage(chatId, "Ошибка: Название задачи не может быть пустым.");
                return;
            }
            if (title.length() > 255) {
                log.warn("Title length {} exceeds 255 for userId: {}. It will be truncated.", title.length(), userId);
                title = title.substring(0, 255);
            }

            LocalDateTime dueDate = dialog.getData().containsKey("dueDate")
                ? LocalDateTime.parse(dialog.getData().get("dueDate"))
                : null;

            LocalDateTime reminderDate = null;
            if (dueDate != null && dialog.getData().containsKey("reminderMinutes")) {
                int minutes = 0;
                try {
                    minutes = Integer.parseInt(dialog.getData().get("reminderMinutes"));
                } catch (NumberFormatException nfe) {
                    log.warn("Invalid reminderMinutes '{}' for userId: {}. Ignoring reminder.", dialog.getData().get("reminderMinutes"), userId);
                    minutes = 0;
                }
                reminderDate = dueDate.minusMinutes(minutes);
            }

            RecurrenceType recurrenceType = RecurrenceType.NONE;
            if (dialog.getData().containsKey("recurrence")) {
                String recurrenceRaw = dialog.getData().get("recurrence");
                try {
                    recurrenceType = RecurrenceType.valueOf(recurrenceRaw.trim().toUpperCase());
                } catch (IllegalArgumentException ex) {
                    log.warn("Unknown recurrence value '{}' for userId: {}. Fallback to NONE", recurrenceRaw, userId);
                    recurrenceType = RecurrenceType.NONE;
                }
            }

            TaskPriority priority = TaskPriority.MEDIUM;
            if (dialog.getData().containsKey("priority")) {
                String priorityRaw = dialog.getData().get("priority");
                try {
                    priority = TaskPriority.valueOf(priorityRaw.trim().toUpperCase());
                } catch (IllegalArgumentException ex) {
                    log.warn("Unknown priority value '{}' for userId: {}. Fallback to MEDIUM", priorityRaw, userId);
                    priority = TaskPriority.MEDIUM;
                }
            }

            String categoryStr = dialog.getData().get("category");
            Category category = null;
            if (categoryStr != null && !categoryStr.isBlank()) {
                category = categoryService.findByName(categoryStr).orElse(null);
                if (category == null) {
                    log.warn("Category '{}' not found for userId: {}. Saving task without category.", categoryStr, userId);
                }
            }

            Task task = Task.builder()
                    .user(user)
                    .title(title)
                    .description(normalizeDescription(dialog.getData().get("description")))
                    .priority(priority)
                    .category(category)
                    .dueDate(dueDate)
                    .reminderDate(reminderDate)
                    .recurrenceType(recurrenceType)
                    .status(TaskStatus.PENDING)
                    .build();

            taskService.createTask(task);
            sendMessage(chatId, "✅ Готово! Задача создана.");
            log.info("Task successfully created for userId: {}", userId);
            try {
                dialogService.resetDialog(userId);
            } catch (Exception resetEx) {
                log.warn("Failed to reset dialog for userId: {} after task creation. Dialog will be recreated on next action.", userId, resetEx);
            }
        } catch (Exception e) {
            log.error("Error saving task for userId: {}", userId, e);
            try {
                String rawTitle = dialog.getData().get("title");
                String titleFallback = rawTitle != null && !rawTitle.isEmpty() ? rawTitle : "Задача";
                Task minimal = Task.builder()
                        .user(user)
                        .title(titleFallback.length() > 255 ? titleFallback.substring(0, 255) : titleFallback)
                        .status(TaskStatus.PENDING)
                        .priority(TaskPriority.MEDIUM)
                        .recurrenceType(RecurrenceType.NONE)
                        .build();
                taskService.createTask(minimal);
                sendMessage(chatId, "✅ Задача сохранена в упрощённом виде. Вы можете отредактировать её позже через /edit.");
                log.info("Minimal task saved for userId: {}", userId);
            } catch (Exception fallbackEx) {
                log.error("Fallback save also failed for userId: {}", userId, fallbackEx);
                sendMessage(chatId, "Ошибка сохранения. Попробуйте еще раз.");
            }
        }
    }

    private String escapeMarkdown(String text) {
        if (text == null) return "";
        return text.replace("_", "\\_")
                .replace("*", "\\*")
                .replace("[", "\\[")
                .replace("`", "\\`")
                .replace("#", "\\#");
    }

    private String normalizeDescription(String desc) {
        if (desc == null) return null;
        if (desc.length() > 1000) {
            log.warn("Description length {} exceeds 1000. It will be truncated.", desc.length());
            return desc.substring(0, 1000);
        }
        return desc;
    }

    private void sendMessage(long chatId, String text) {
        sendMessage(chatId, text, null);
    }

    private void sendMessage(long chatId, String text, ReplyKeyboardMarkup replyKeyboard) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(text);
        message.setParseMode("Markdown"); // Включаем Markdown по умолчанию
        message.setReplyMarkup(replyKeyboard != null ? replyKeyboard : mainMenuKeyboard());
        try {
            Message sent = execute(message);
            lastBotMessageByChat.put(chatId, sent.getMessageId());
        } catch (TelegramApiException e) {
            log.error("Error sending message", e);
        }
    }

    private void executeAndReplaceLast(long chatId, SendMessage message) throws TelegramApiException {
        Message sent = execute(message);
        lastBotMessageByChat.put(chatId, sent.getMessageId());
    }

    private void sendTransientMessage(long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(text);
        message.setParseMode("Markdown");
        message.setReplyMarkup(mainMenuKeyboard());
        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error sending transient message", e);
        }
    }

    // ========== МЕТОДЫ РЕДАКТИРОВАНИЯ ЗАДАЧ ==========

    private void startEditTaskDialog(long chatId, long userId) {
        User user = userService.findById(userId).orElse(null);
        if (user == null) {
            sendMessage(chatId, "Ошибка: пользователь не найден.");
            return;
        }

        List<Task> activeTasks = taskService.getActiveTasks(user);
        if (activeTasks.isEmpty()) {
            sendMessage(chatId, "У вас нет активных задач для редактирования.");
            return;
        }

        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_TASK_SELECTION);

        StringBuilder sb = new StringBuilder("✏️ *Выберите задачу:*\n\n");
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (Task task : activeTasks) {
            sb.append("🗂 *").append(escapeMarkdown(task.getTitle())).append("*\n");
            if (task.getDueDate() != null) {
                sb.append("⏰ ").append(task.getDueDate().toString().replace("T", " ")).append("\n");
            }
            sb.append("\n");

            rows.add(List.of(createBtn("✏️ Редактировать", "EDIT_" + task.getId())));
        }

        markup.setKeyboard(rows);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(sb.toString());
        message.setParseMode("Markdown");
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit task list", e);
            sendMessage(chatId, "Ошибка при выводе списка задач.");
        }
    }

    private void processEditTaskSelection(long chatId, long userId, Long taskId) {
        Optional<Task> taskOpt = taskService.getTaskByIdForUser(taskId, userId);
        if (taskOpt.isEmpty()) {
            sendMessage(chatId, "Задача не найдена.");
            return;
        }

        Task task = taskOpt.get();

        // Сохраняем ID задачи в диалоге
        dialogService.addData(userId, "editTaskId", String.valueOf(taskId));
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);

        // Показываем текущие данные задачи и кнопки выбора поля
        StringBuilder sb = new StringBuilder("✏️ *Редактирование:*\n\n");
        sb.append(String.format("*Название:* %s\n", escapeMarkdown(task.getTitle())));
        sb.append(String.format("*Описание:* %s\n",
            task.getDescription() != null ? escapeMarkdown(task.getDescription()) : "Нет"));
        sb.append(String.format("*Приоритет:* %s\n", task.getPriority().getDisplayName()));
        sb.append(String.format("*Категория:* %s\n",
            task.getCategory() != null ? escapeMarkdown(task.getCategory().getName()) : "Нет"));
        sb.append(String.format("*Дедлайн:* %s\n",
            task.getDueDate() != null ? task.getDueDate().toString().replace("T", " ") : "Нет"));
        if (task.getRecurrenceType() != null && task.getRecurrenceType() != RecurrenceType.NONE) {
            sb.append(String.format("*Повтор:* %s\n", task.getRecurrenceType().getDisplayName()));
        }
        sb.append("\n*Что хотите изменить?*");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(createBtn("📝 Название", "EDIT_FIELD_TITLE")));
        rows.add(List.of(createBtn("📄 Описание", "EDIT_FIELD_DESCRIPTION")));
        rows.add(List.of(createBtn("🔴 Приоритет", "EDIT_FIELD_PRIORITY")));
        rows.add(List.of(createBtn("📁 Категория", "EDIT_FIELD_CATEGORY")));
        rows.add(List.of(createBtn("📅 Дедлайн", "EDIT_FIELD_DUE_DATE")));
        rows.add(List.of(createBtn("⏰ Напоминание", "EDIT_FIELD_REMINDER")));
        rows.add(List.of(createBtn("♻️ Повтор", "EDIT_FIELD_RECURRENCE")));
        rows.add(List.of(createBtn("✅ Сохранить", "EDIT_SAVE"), createBtn("❌ Отмена", "EDIT_CANCEL")));

        markup.setKeyboard(rows);
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(sb.toString());
        message.setParseMode("Markdown");
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit field selection", e);
            sendMessage(chatId, "Ошибка при отображении меню редактирования.");
        }
    }

    private void processEditFieldSelection(long chatId, long userId, String field) {
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isEmpty() || !dialogOpt.get().getData().containsKey("editTaskId")) {
            sendMessage(chatId, "Ошибка: данные редактирования не найдены.");
            return;
        }

        Long taskId = Long.parseLong(dialogOpt.get().getData().get("editTaskId"));
        Optional<Task> taskOpt = taskService.getTaskById(taskId);
        if (taskOpt.isEmpty()) {
            sendMessage(chatId, "Задача не найдена.");
            return;
        }

        Task task = taskOpt.get();

        switch (field) {
            case "TITLE" -> {
                dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_TASK_TITLE);
                sendTransientMessage(chatId, String.format("Текущее: *%s*\n\nНовое название:", escapeMarkdown(task.getTitle())));
            }
            case "DESCRIPTION" -> {
                dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_TASK_DESCRIPTION);
                String currentDesc = task.getDescription() != null ? escapeMarkdown(task.getDescription()) : "Нет";
                sendTransientMessage(chatId, String.format("Текущее: *%s*\n\nНовое описание (или /skip):", currentDesc));
            }
            case "PRIORITY" -> {
                showEditPriorityKeyboard(chatId, userId);
            }
            case "CATEGORY" -> {
                showEditCategoryKeyboard(chatId, userId);
            }
            case "DUE_DATE" -> {
                dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_TASK_DUE_DATE);
                String currentDate = task.getDueDate() != null ? task.getDueDate().toString().replace("T", " ") : "Нет";
                sendTransientMessage(chatId, String.format("Текущий дедлайн: *%s*\n\nНовый дедлайн ГГГГ-ММ-ДД ЧЧ:ММ (или /skip):", currentDate));
            }
            case "REMINDER" -> {
                showEditReminderKeyboard(chatId, userId);
            }
            case "RECURRENCE" -> {
                showEditRecurrenceKeyboard(chatId, userId);
            }
            case "SAVE" -> {
                saveEditedTask(chatId, userId);
            }
            case "CANCEL" -> {
                dialogService.resetDialog(userId);
                sendMessage(chatId, "Редактирование отменено.");
            }
        }
    }

    private void processEditTaskTitle(long chatId, long userId, String title) {
        dialogService.addData(userId, "editTitle", title);
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        sendMessage(chatId, "✅ Название обновлено. Можно менять дальше или нажать «Сохранить».");
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void processEditTaskDescription(long chatId, long userId, String description) {
        if (!description.equals("/skip")) {
            dialogService.addData(userId, "editDescription", description);
        } else {
            dialogService.addData(userId, "editDescription", "");
        }
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        sendMessage(chatId, "✅ Описание обновлено. Можно менять дальше или нажать «Сохранить».");
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void processEditTaskDueDate(long chatId, long userId, String dateStr) {
        if (!dateStr.equals("/skip")) {
            try {
                String isoDate = dateStr.replace(" ", "T") + ":00";
                LocalDateTime.parse(isoDate);
                dialogService.addData(userId, "editDueDate", isoDate);
                dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
                sendMessage(chatId, "✅ Дедлайн обновлен. Можно менять дальше или нажать «Сохранить».");
                // Показываем меню выбора поля снова
                Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
                if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
                    processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
                }
            } catch (DateTimeParseException e) {
                sendTransientMessage(chatId, "Неверный формат даты. Попробуйте еще раз или напишите /skip:");
            }
        } else {
            dialogService.addData(userId, "editDueDate", "");
            dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
            sendMessage(chatId, "✅ Дедлайн удален. Можно менять дальше или нажать «Сохранить».");
            Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
            if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
                processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
            }
        }
    }

    private void showEditPriorityKeyboard(long chatId, long userId) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Новый приоритет:");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (TaskPriority priority : TaskPriority.values()) {
            InlineKeyboardButton button = new InlineKeyboardButton();
            button.setText(priority.getDisplayName());
            button.setCallbackData("EDIT_PRIORITY_" + priority.name());
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(button);
            rows.add(row);
        }
        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit priority keyboard", e);
        }
    }

    private void showEditCategoryKeyboard(long chatId, long userId) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Новая категория:");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (Category category : categoryService.getAllCategories()) {
            InlineKeyboardButton button = new InlineKeyboardButton();
            button.setText(category.getName());
            button.setCallbackData("EDIT_CATEGORY_" + category.getName());
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(button);
            rows.add(row);
        }
        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit category keyboard", e);
        }
    }

    private void showEditReminderKeyboard(long chatId, long userId) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("За сколько времени до дедлайна напомнить?");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(createBtn("15 мин", "EDIT_REMIND_15"), createBtn("30 мин", "EDIT_REMIND_30")));
        rows.add(List.of(createBtn("1 час", "EDIT_REMIND_60"), createBtn("2 часа", "EDIT_REMIND_120")));
        rows.add(List.of(createBtn("1 день", "EDIT_REMIND_1440"), createBtn("Без напоминания", "EDIT_REMIND_0")));

        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit reminder keyboard", e);
        }
    }

    private void showEditRecurrenceKeyboard(long chatId, long userId) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText("Как часто повторять задачу?");

        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        rows.add(List.of(createBtn("Один раз", "EDIT_RECURRENCE_NONE")));
        rows.add(List.of(createBtn("Ежедневно", "EDIT_RECURRENCE_DAILY"), createBtn("Еженедельно", "EDIT_RECURRENCE_WEEKLY")));
        rows.add(List.of(createBtn("Ежемесячно", "EDIT_RECURRENCE_MONTHLY"), createBtn("По будням", "EDIT_RECURRENCE_WEEKDAYS")));

        markup.setKeyboard(rows);
        message.setReplyMarkup(markup);

        try {
            executeAndReplaceLast(chatId, message);
        } catch (TelegramApiException e) {
            log.error("Error showing edit recurrence keyboard", e);
        }
    }

    private void processEditPrioritySelection(long chatId, long userId, String priority) {
        dialogService.addData(userId, "editPriority", priority);
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        sendMessage(chatId, "✅ Приоритет обновлен. Можно менять дальше или нажать «Сохранить».");
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void processEditCategorySelection(long chatId, long userId, String categoryName) {
        dialogService.addData(userId, "editCategory", categoryName);
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        sendMessage(chatId, "✅ Категория обновлена. Можно менять дальше или нажать «Сохранить».");
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void processEditReminderSelection(long chatId, long userId, int minutes) {
        dialogService.addData(userId, "editReminderMinutes", String.valueOf(minutes));
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        if (minutes > 0) {
            sendMessage(chatId, "✅ Напоминание установлено. Можно менять дальше или нажать «Сохранить».");
        } else {
            sendMessage(chatId, "✅ Напоминание удалено. Можно менять дальше или нажать «Сохранить».");
        }
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void processEditRecurrenceSelection(long chatId, long userId, String recurrence) {
        if (!recurrence.equals("NONE")) {
            dialogService.addData(userId, "editRecurrence", recurrence);
        } else {
            dialogService.addData(userId, "editRecurrence", "NONE");
        }
        dialogService.setDialogState(userId, DialogState.WAITING_FOR_EDIT_FIELD_SELECTION);
        sendMessage(chatId, "✅ Повтор обновлен. Можно менять дальше или нажать «Сохранить».");
        // Показываем меню выбора поля снова
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isPresent() && dialogOpt.get().getData().containsKey("editTaskId")) {
            processEditTaskSelection(chatId, userId, Long.parseLong(dialogOpt.get().getData().get("editTaskId")));
        }
    }

    private void saveEditedTask(long chatId, long userId) {
        Optional<UserDialog> dialogOpt = dialogService.getDialog(userId);
        if (dialogOpt.isEmpty() || !dialogOpt.get().getData().containsKey("editTaskId")) {
            sendMessage(chatId, "Ошибка: данные редактирования не найдены.");
            return;
        }

        UserDialog dialog = dialogOpt.get();
        Long taskId = Long.parseLong(dialog.getData().get("editTaskId"));
        Optional<Task> taskOpt = taskService.getTaskByIdForUser(taskId, userId);

        if (taskOpt.isEmpty()) {
            sendMessage(chatId, "Задача не найдена.");
            dialogService.resetDialog(userId);
            return;
        }

        Task existingTask = taskOpt.get();

        try {
            Task.TaskBuilder builder = Task.builder()
                    .id(existingTask.getId())
                    .status(existingTask.getStatus())
                    .createdAt(existingTask.getCreatedAt());

            // Обновляем только измененные поля
            if (dialog.getData().containsKey("editTitle")) {
                builder.title(dialog.getData().get("editTitle"));
            } else {
                builder.title(existingTask.getTitle());
            }

            if (dialog.getData().containsKey("editDescription")) {
                String desc = dialog.getData().get("editDescription");
                builder.description(desc.isEmpty() ? null : desc);
            } else {
                builder.description(existingTask.getDescription());
            }

            if (dialog.getData().containsKey("editPriority")) {
                builder.priority(TaskPriority.valueOf(dialog.getData().get("editPriority")));
            } else {
                builder.priority(existingTask.getPriority());
            }

            if (dialog.getData().containsKey("editCategory")) {
                String categoryName = dialog.getData().get("editCategory");
                builder.category(categoryService.findByName(categoryName).orElse(null));
            } else {
                builder.category(existingTask.getCategory());
            }

            if (dialog.getData().containsKey("editDueDate")) {
                String dueDateStr = dialog.getData().get("editDueDate");
                LocalDateTime dueDate = dueDateStr.isEmpty() ? null : LocalDateTime.parse(dueDateStr);
                builder.dueDate(dueDate);

                // Обновляем напоминание, если оно было изменено
                if (dialog.getData().containsKey("editReminderMinutes")) {
                    int minutes = Integer.parseInt(dialog.getData().get("editReminderMinutes"));
                    builder.reminderDate(minutes > 0 && dueDate != null ? dueDate.minusMinutes(minutes) : null);
                } else if (dueDate != null && existingTask.getReminderDate() != null) {
                    // Сохраняем старое напоминание, если дедлайн не изменился
                    builder.reminderDate(existingTask.getReminderDate());
                } else {
                    builder.reminderDate(null);
                }
            } else {
                builder.dueDate(existingTask.getDueDate());
                builder.reminderDate(existingTask.getReminderDate());
            }

            if (dialog.getData().containsKey("editRecurrence")) {
                builder.recurrenceType(RecurrenceType.valueOf(dialog.getData().get("editRecurrence")));
            } else {
                builder.recurrenceType(existingTask.getRecurrenceType());
            }

            Task updatedTask = builder.build();
            taskService.updateTask(taskId, updatedTask);

            dialogService.resetDialog(userId);
            sendMessage(chatId, "✅ Задача обновлена.");

        } catch (Exception e) {
            log.error("Error saving edited task", e);
            sendMessage(chatId, "Ошибка сохранения изменений. Попробуйте еще раз.");
        }
    }

    private void sendWelcomeMessage(long chatId, long userId) {
        String firstName = userService.findById(userId)
                .map(User::getFirstName)
                .orElse("Друг");

        String welcome = "Привет, " + firstName + "! 👋\n\n" +
                "Я помогу планировать задачи и не забывать о дедлайнах.\n\n" +
                "🚀 *Быстрый старт:*\n" +
                "• /newtask — создать задачу\n" +
                "• /tasks — список задач\n" +
                "• /stats — прогресс\n\n" +
                "Подсказки: /help";

        sendMessage(chatId, welcome, mainMenuKeyboard());
    }

    private ReplyKeyboardMarkup mainMenuKeyboard() {
        ReplyKeyboardMarkup markup = new ReplyKeyboardMarkup();
        markup.setResizeKeyboard(true);
        markup.setSelective(true);
        markup.setOneTimeKeyboard(false);
        markup.setIsPersistent(true);

        List<KeyboardRow> rows = new ArrayList<>();

        KeyboardRow row1 = new KeyboardRow();
        row1.add("➕ Новая задача");
        row1.add("📋 Мои задачи");
        rows.add(row1);

        KeyboardRow row2 = new KeyboardRow();
        row2.add("✏️ Редактировать");
        row2.add("🔍 Поиск");
        rows.add(row2);

        KeyboardRow row3 = new KeyboardRow();
        row3.add("📊 Статистика");
        row3.add("🔔 Уведомления");
        row3.add("❓ Помощь");
        rows.add(row3);

        markup.setKeyboard(rows);
        return markup;
    }
}
