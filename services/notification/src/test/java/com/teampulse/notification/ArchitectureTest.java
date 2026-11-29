package com.teampulse.notification;

import com.teampulse.test.ArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Hexagonal-lite layering enforced on every build (Backend.md §10.2). */
@AnalyzeClasses(packages = "com.teampulse.notification", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainIsFrameworkFree = ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE;

    @ArchTest
    static final ArchRule controllersUseApplicationServices = ArchitectureRules.CONTROLLERS_DO_NOT_TOUCH_REPOSITORIES;

    @ArchTest
    static final ArchRule awsOnlyInInfrastructure = ArchitectureRules.AWS_SDK_ONLY_IN_INFRASTRUCTURE;

    @ArchTest
    static final ArchRule entitiesCarryTenant = ArchitectureRules.ENTITIES_EXTEND_BASE_ENTITY;
}
