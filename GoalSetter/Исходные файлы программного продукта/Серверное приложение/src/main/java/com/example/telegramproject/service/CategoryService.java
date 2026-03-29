package com.example.telegramproject.service;

import com.example.telegramproject.entity.Category;
import com.example.telegramproject.repository.CategoryRepository;
import lombok.RequiredArgsConstructor;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CategoryService {
    private final CategoryRepository categoryRepository;

    @PostConstruct
    public void init() {
        if (categoryRepository.count() == 0) {
            categoryRepository.save(new Category(null, "Работа", "💼"));
            categoryRepository.save(new Category(null, "Личное", "🏠"));
            categoryRepository.save(new Category(null, "Учеба", "📚"));
            categoryRepository.save(new Category(null, "Здоровье", "🍎"));
            categoryRepository.save(new Category(null, "Финансы", "💰"));
        }
    }

    public List<Category> getAllCategories() {
        return categoryRepository.findAll();
    }

    public Optional<Category> findByName(String name) {
        return categoryRepository.findByName(name);
    }
}
