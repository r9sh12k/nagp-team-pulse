package com.teampulse.tracking.api;

import com.teampulse.tracking.application.ProgressService;
import com.teampulse.tracking.application.ProgressService.HabitProgress;
import com.teampulse.tracking.application.port.StreakReader.StreakView;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Purpose-built reads for progress rings/cards and the streak list (P3.5). Self only. */
@RestController
@RequestMapping("/api/v1/me")
public class ProgressController {

    private final ProgressService progress;

    public ProgressController(ProgressService progress) {
        this.progress = progress;
    }

    @GetMapping("/streaks")
    public List<StreakView> streaks() {
        return progress.myStreaks();
    }

    @GetMapping("/progress")
    public List<HabitProgress> progress(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return progress.myProgress(date);
    }
}
