package com.teampulse.habit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** habit-service: personal goals and team goals, with privacy built in (Backend.md §5.3, Phase 2). */
@SpringBootApplication
public class HabitServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(HabitServiceApplication.class, args);
    }
}
