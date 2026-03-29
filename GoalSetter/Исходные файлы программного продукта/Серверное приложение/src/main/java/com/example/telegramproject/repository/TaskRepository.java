package com.example.telegramproject.repository;

import com.example.telegramproject.entity.Task;
import com.example.telegramproject.entity.TaskPriority;
import com.example.telegramproject.entity.TaskStatus;
import com.example.telegramproject.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findByUser(User user);
    List<Task> findByUserAndStatus(User user, TaskStatus status);

    Optional<Task> findByIdAndUser_TelegramId(Long taskId, Long telegramId);

    List<Task> findByUserAndDueDateBeforeAndStatusNot(User user, LocalDateTime date, TaskStatus status);

    List<Task> findByUserAndDueDateBetweenAndStatusNot(User user, LocalDateTime start, LocalDateTime end, TaskStatus status);

    List<Task> findByUserAndTitleContainingIgnoreCaseAndStatusNot(User user, String title, TaskStatus status);

    @Query("""
        select t
        from Task t
        left join t.category c
        where t.user = :user
          and t.status != :status
          and (
            lower(t.title) like lower(concat('%', :q, '%'))
            or lower(coalesce(t.description, '')) like lower(concat('%', :q, '%'))
            or lower(coalesce(c.name, '')) like lower(concat('%', :q, '%'))
          )
    """)
    List<Task> searchByTitleOrDescription(@Param("user") User user,
                                            @Param("q") String query,
                                            @Param("status") TaskStatus status);

    List<Task> findByUserAndTags_NameAndStatusNot(User user, String tagName, TaskStatus status);

    @Query("SELECT COUNT(t) FROM Task t WHERE t.user = :user AND t.status = 'COMPLETED' AND t.updatedAt >= :start AND t.updatedAt <= :end")
    long countCompletedTasksInPeriod(@Param("user") User user, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT COUNT(t) FROM Task t WHERE t.user = :user AND t.status = 'COMPLETED'")
    long countAllCompletedTasks(@Param("user") User user);

    @Query("SELECT COUNT(t) FROM Task t WHERE t.user = :user")
    long countAllTasks(@Param("user") User user);

    @Query("SELECT t FROM Task t WHERE t.reminderDate IS NOT NULL AND t.reminderDate <= :now AND t.status != 'COMPLETED'")
    List<Task> findTasksToRemind(@Param("now") LocalDateTime now);
    
    List<Task> findByUserAndPriorityAndStatusNot(User user, TaskPriority priority, TaskStatus status);

    @Query("""
        select t
        from Task t
        where t.user = :user
          and t.status != :status
          and t.dueDate is not null
          and function('month', t.dueDate) = :month
          and (:year is null or function('year', t.dueDate) = :year)
    """)
    List<Task> findByUserAndDueMonthAndStatusNot(@Param("user") User user,
                                                 @Param("month") int month,
                                                 @Param("year") Integer year,
                                                 @Param("status") TaskStatus status);
}
