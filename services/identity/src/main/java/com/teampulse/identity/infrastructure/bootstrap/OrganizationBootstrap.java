package com.teampulse.identity.infrastructure.bootstrap;

import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.events.IdentityEvents.EmployeeOnboarded;
import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.events.IdentityEvents.OrgNodeCreated;
import com.teampulse.events.UuidV7;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.domain.access.GrantSource;
import com.teampulse.identity.domain.access.RoleAssignment;
import com.teampulse.identity.domain.employee.Employee;
import com.teampulse.identity.domain.employee.NodeMembership;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.identity.infrastructure.persistence.NodeMembershipRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.identity.infrastructure.persistence.RoleAssignmentRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.security.NodeType;
import com.teampulse.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * Creates the first organization and its first ORG_ADMIN when the database has none, solving the
 * chicken-and-egg problem that every hierarchy change needs an ORG_ADMIN. Idempotent: does nothing once
 * any organization exists. Enabled with {@code teampulse.bootstrap.enabled=true}.
 */
@Component
@ConditionalOnProperty(name = "teampulse.bootstrap.enabled", havingValue = "true")
public class OrganizationBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OrganizationBootstrap.class);

    private final BootstrapProperties properties;
    private final OrgNodeRepository nodes;
    private final EmployeeRepository employees;
    private final NodeMembershipRepository memberships;
    private final RoleAssignmentRepository grants;
    private final OutboxWriter outbox;
    private final AuditTrail audit;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final CredentialService credentials;

    public OrganizationBootstrap(BootstrapProperties properties, OrgNodeRepository nodes, EmployeeRepository employees,
                                 NodeMembershipRepository memberships, RoleAssignmentRepository grants,
                                 OutboxWriter outbox, AuditTrail audit, PlatformTransactionManager txManager,
                                 Clock clock, CredentialService credentials) {
        this.credentials = credentials;
        this.properties = properties;
        this.nodes = nodes;
        this.employees = employees;
        this.memberships = memberships;
        this.grants = grants;
        this.outbox = outbox;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Boolean exists = TenantContext.callAsSystem(() -> tx.execute(status -> nodes.anyOrganizationExists()));
        if (Boolean.TRUE.equals(exists)) {
            log.debug("Organization already present; bootstrap skipped");
        } else {
            UUID orgId = UuidV7.next();
            TenantContext.runInTenant(orgId, () -> tx.executeWithoutResult(status -> createOrganization(orgId)));
            log.info("Bootstrapped organization {} with its first ORG_ADMIN", orgId);
        }
        // The first admin's initial password (local: application-local.yml; AWS: the bootstrap-admin-password
        // secret). Never overwrites one.
        String password = properties.adminInitialPassword();
        if (password != null && !password.isBlank()
                && credentials.setInitialPasswordIfMissing(properties.adminEmail(), password)) {
            log.info("Set the bootstrap admin's initial password");
        }
    }

    private void createOrganization(UUID orgId) {
        OrgNode org = nodes.save(OrgNode.organization(orgId, properties.orgCode(), properties.orgName()));
        outbox.append(new OrgNodeCreated(orgId, NodeType.ORG.name(), null, org.getCode(), org.getName(), org.getPath()));

        Employee admin = employees.save(new Employee(properties.adminEmployeeNo(), properties.adminEmail(),
                properties.adminDisplayName(), properties.adminTimezone()));
        memberships.save(NodeMembership.primary(admin.getId(), orgId, null, LocalDate.now(clock.withZone(ZoneOffset.UTC))));
        grants.save(RoleAssignment.grant(admin.getId(), Role.ORG_ADMIN, orgId, NodeType.ORG, GrantSource.MANUAL,
                null, null, clock.instant()));

        outbox.append(new EmployeeOnboarded(new EmployeeProfile(admin.getId(), admin.getEmployeeNo(), admin.getEmail(),
                admin.getDisplayName(), admin.getTimezone(), org.getPath())));
        audit.recordAs(null, "ORG_BOOTSTRAPPED", "ORG_NODE", orgId, Map.of("adminId", admin.getId()));
    }

    /** {@code teampulse.bootstrap.*}: the first organization and administrator. */
    @ConfigurationProperties("teampulse.bootstrap")
    public record BootstrapProperties(boolean enabled, String orgCode, String orgName, String adminEmployeeNo,
                                      String adminEmail, String adminDisplayName, String adminTimezone,
                                      String adminInitialPassword) {
    }
}
