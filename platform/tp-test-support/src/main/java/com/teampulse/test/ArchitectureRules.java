package com.teampulse.test;

import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Hexagonal-lite layering rules shared by every service (Backend.md §10.2). Each service has one test:
 *
 * <pre>{@code
 * @AnalyzeClasses(packages = "com.teampulse.habit")
 * class ArchitectureTest {
 *     @ArchTest static final ArchRule domain = ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE;
 *     ...
 * }
 * }</pre>
 */
public final class ArchitectureRules {

    /** The domain depends on nothing outside the JDK, Jakarta Persistence/Validation, Hibernate annotations and shared types. */
    public static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = classes()
            .that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "java..", "jakarta.persistence..", "jakarta.validation..", "org.hibernate.annotations..", "org.hibernate.type..",
                    "com.teampulse.events..", "com.teampulse.persistence", "com.teampulse.security",
                    "com.teampulse.web.error..", "..domain..")
            .because("domain logic must stay testable without Spring Web or AWS (Backend.md §10.2)");

    /** Controllers go through application services, never straight to repositories. */
    public static final ArchRule CONTROLLERS_DO_NOT_TOUCH_REPOSITORIES = noClasses()
            .that().resideInAPackage("..api..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
            .because("controllers must use application services (Backend.md §10.2)");

    /** Only infrastructure adapters may use the AWS SDK. */
    public static final ArchRule AWS_SDK_ONLY_IN_INFRASTRUCTURE = noClasses()
            .that().resideOutsideOfPackage("..infrastructure..")
            .should().dependOnClassesThat().resideInAPackage("software.amazon.awssdk..")
            .because("AWS-specific adapters sit behind ports (ADR-027)");

    /** Every entity carries the tenant discriminator through BaseEntity (invariant I8). */
    public static final ArchRule ENTITIES_EXTEND_BASE_ENTITY = classes()
            .that().areAnnotatedWith(Entity.class)
            .should().beAssignableTo(com.teampulse.persistence.BaseEntity.class)
            .because("every table carries org_id via @TenantId (ADR-007)");

    private ArchitectureRules() {
    }
}
