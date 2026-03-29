package com.example.telegramproject.entity;

import jakarta.persistence.*;
import lombok.*;
import java.util.HashMap;
import java.util.Map;

@Entity
@Table(name = "user_dialogs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserDialog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Enumerated(EnumType.STRING)
    private DialogState state;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "dialog_data", joinColumns = @JoinColumn(name = "dialog_id", referencedColumnName = "id"))
    @MapKeyColumn(name = "data_key")
    @Column(name = "data_value")
    @Builder.Default
    private Map<String, String> data = new HashMap<>();

    public void addData(String key, String value) {
        data.put(key, value);
    }
}
