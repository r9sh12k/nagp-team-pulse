package com.teampulse.insight;

import com.teampulse.test.ArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Hexagonal-lite layering enforced on every build (Backend.md §10.2). insight-service owns no relational
 * tables, so the tenant-column rule for entities does not apply.
 */
@AnalyzeClasses(packages = "com.teampulse.insight", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainIsFrameworkFree = ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE;

    @ArchTest
    static final ArchRule controllersUseApplicationServices = ArchitectureRules.CONTROLLERS_DO_NOT_TOUCH_REPOSITORIES;

    @ArchTest
    static final ArchRule awsOnlyInInfrastructure = ArchitectureRules.AWS_SDK_ONLY_IN_INFRASTRUCTURE;
}
