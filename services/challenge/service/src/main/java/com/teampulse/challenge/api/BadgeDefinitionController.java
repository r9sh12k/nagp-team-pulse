package com.teampulse.challenge.api;

import com.teampulse.challenge.application.BadgeDefinitionService;
import com.teampulse.challenge.application.BadgeDefinitionService.BadgeDefinitionView;
import com.teampulse.challenge.application.BadgeDefinitionService.PublishedRules;
import com.teampulse.challenge.domain.BadgeRuleType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/** Badge definitions — WELLNESS_ADMIN only (P4.5). */
@RestController
@RequestMapping("/api/v1/badge-definitions")
@PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).BADGE_MANAGE)")
public class BadgeDefinitionController {

    private final BadgeDefinitionService badges;

    public BadgeDefinitionController(BadgeDefinitionService badges) {
        this.badges = badges;
    }

    @GetMapping
    public List<BadgeDefinitionView> list() {
        return badges.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BadgeDefinitionView create(@Valid @RequestBody BadgeRequest request) {
        return badges.create(request.toView(request.code()));
    }

    @PatchMapping("/{code}")
    public BadgeDefinitionView update(@PathVariable String code, @Valid @RequestBody BadgeRequest request) {
        return badges.update(code, request.toView(code));
    }

    @PostMapping("/publish")
    public PublishedRules publish() {
        return badges.publish();
    }

    public record BadgeRequest(
            @Pattern(regexp = "[A-Z][A-Z0-9_]{1,39}") String code,
            @NotBlank @Size(max = 80) String name,
            @Size(max = 500) String description,
            @NotNull BadgeRuleType ruleType,
            BigDecimal threshold,
            String activityType,
            Boolean active) {

        BadgeDefinitionView toView(String effectiveCode) {
            return new BadgeDefinitionView(effectiveCode, name, description, ruleType, threshold, activityType,
                    active == null || active);
        }
    }
}
