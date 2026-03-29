package com.example.telegramproject.entity;

public enum RecurrenceType {
    NONE("Без повторения"),
    DAILY("Каждый день"),
    WEEKLY("Каждую неделю"),
    MONTHLY("Каждый месяц"),
    WEEKDAYS("По будням");

    private final String displayName;

    RecurrenceType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
