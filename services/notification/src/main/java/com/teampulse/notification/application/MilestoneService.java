package com.teampulse.notification.application;

import com.teampulse.events.ChallengeEvents.BadgeAwarded;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.events.ChallengeEvents.ChallengeProgressUpdated;
import com.teampulse.events.ChallengeEvents.ChallengePublished;
import com.teampulse.events.TrackingEvents.StreakMilestoneReached;
import com.teampulse.notification.domain.NotificationType;
import com.teampulse.notification.infrastructure.persistence.RecipientRepository;
import com.teampulse.notification.infrastructure.persistence.ReminderScheduleRepository;
import com.teampulse.notification.domain.ReminderSchedule;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Milestone and challenge messages (P6.2). Reference keys make every message idempotent per recipient.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class MilestoneService {

    static final int FAN_OUT_PAGE = 500;
    private static final List<Integer> PROGRESS_THRESHOLDS = List.of(50, 100);

    private final NotificationService notifications;
    private final RecipientRepository recipients;
    private final ReminderScheduleRepository schedules;

    public MilestoneService(NotificationService notifications, RecipientRepository recipients,
                            ReminderScheduleRepository schedules) {
        this.notifications = notifications;
        this.recipients = recipients;
        this.schedules = schedules;
    }

    public void onBadge(BadgeAwarded badge) {
        notifications.notify(badge.employeeId(), NotificationType.BADGE_AWARDED, "badge:" + badge.badgeCode(),
                Map.of("badge", badge.badgeName()));
    }

    public void onStreakMilestone(StreakMilestoneReached m) {
        String activity = schedules.findById(m.habitId()).map(ReminderSchedule::getActivityType).orElse("wellness");
        notifications.notify(m.employeeId(), NotificationType.STREAK_MILESTONE,
                "streak:" + m.habitId() + ":" + m.milestone(),
                Map.of("milestone", Integer.toString(m.milestone()), "activity", activity));
    }

    /** 50 % and 100 % of the individual goal, each at most once per challenge. */
    public void onChallengeProgress(ChallengeProgressUpdated p) {
        if (p.progressPct() == null) {
            return;
        }
        for (int threshold : PROGRESS_THRESHOLDS) {
            if (p.progressPct() >= threshold) {
                notifications.notify(p.employeeId(), NotificationType.CHALLENGE_PROGRESS,
                        "challenge:" + p.challengeId() + ":progress:" + threshold,
                        Map.of("percent", Integer.toString(threshold), "challenge", "your challenge"));
            }
        }
    }

    /** In-app fan-out to every recipient homed under the challenge scope, in pages. */
    public int onChallengePublished(ChallengePublished published) {
        var challenge = published.challenge();
        int notified = 0;
        UUID after = new UUID(0L, 0L);
        List<UUID> page;
        do {
            page = recipients.idsUnder(challenge.scopePath(), after, Limit.of(FAN_OUT_PAGE));
            for (UUID recipient : page) {
                if (notifications.notify(recipient, NotificationType.CHALLENGE_PUBLISHED,
                        "challenge:" + challenge.challengeId() + ":published", Map.of("challenge", challenge.name()))) {
                    notified++;
                }
            }
            if (!page.isEmpty()) {
                after = page.getLast();
            }
        } while (page.size() == FAN_OUT_PAGE);
        return notified;
    }

    public void onChallengeCompleted(ChallengeCompleted completed) {
        for (UUID member : completed.podiumMemberIds()) {
            notifications.notify(member, NotificationType.CHALLENGE_COMPLETED,
                    "challenge:" + completed.challenge().challengeId() + ":podium",
                    Map.of("challenge", completed.challenge().name()));
        }
    }
}
