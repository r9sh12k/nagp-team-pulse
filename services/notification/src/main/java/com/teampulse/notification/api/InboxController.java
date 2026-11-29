package com.teampulse.notification.api;

import com.teampulse.notification.application.InboxService;
import com.teampulse.notification.application.InboxService.Inbox;
import com.teampulse.notification.application.InboxService.PreferenceView;
import com.teampulse.notification.domain.NotificationType;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Inbox and notification preferences (P6.1). Self only. */
@RestController
@RequestMapping("/api/v1/me")
public class InboxController {

    private final InboxService inbox;

    public InboxController(InboxService inbox) {
        this.inbox = inbox;
    }

    @GetMapping("/notifications")
    public Inbox notifications(@RequestParam(defaultValue = "false") boolean unread,
                               @RequestParam(required = false) Integer limit,
                               @RequestParam(required = false) String cursor) {
        return inbox.inbox(unread, PageQuery.of(limit, cursor));
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable UUID id) {
        inbox.markRead(id);
    }

    @PostMapping("/notifications/read-all")
    public Map<String, Integer> markAllRead() {
        return Map.of("marked", inbox.markAllRead());
    }

    @GetMapping("/notification-preferences")
    public PreferenceView preferences() {
        return inbox.preferences();
    }

    @PutMapping("/notification-preferences")
    public PreferenceView updatePreferences(@Valid @RequestBody PreferenceRequest request) {
        return inbox.updatePreferences(new PreferenceView(request.emailEnabled(), request.quietStart(),
                request.quietEnd(), request.emailOptOuts()));
    }

    public record PreferenceRequest(boolean emailEnabled, LocalTime quietStart, LocalTime quietEnd,
                                    Set<NotificationType> emailOptOuts) {
    }
}
