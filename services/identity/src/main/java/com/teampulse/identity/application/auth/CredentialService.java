package com.teampulse.identity.application.auth;

import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.domain.employee.Employee;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.security.CurrentUser;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.ForbiddenOperationException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Email + password credentials (ADR-005, amended): verification for the login page, an admin-set password
 * (onboarding, reset) and a self-service change. Only a slow salted hash is stored.
 *
 * <p>Guessing is bounded per account: after {@code maxFailedAttempts} wrong passwords the account is locked for
 * {@code lockout}. Unknown emails, wrong passwords, leavers and accounts without a password all answer the same
 * way and take the same time (a dummy hash is checked), so the login page does not reveal who has an account.
 */
@Service
public class CredentialService {

    private static final Logger log = LoggerFactory.getLogger(CredentialService.class);

    /** Outcome of a sign-in attempt; deliberately coarse. */
    public sealed interface LoginResult {
        record Success(UUID employeeId) implements LoginResult {
        }

        record Locked(Instant until) implements LoginResult {
        }

        record Rejected() implements LoginResult {
        }
    }

    @ConfigurationProperties("teampulse.auth.password-login")
    public record LoginPolicy(Integer maxFailedAttempts, Duration lockout) {
        public LoginPolicy {
            maxFailedAttempts = maxFailedAttempts == null ? 5 : maxFailedAttempts;
            lockout = lockout == null ? Duration.ofMinutes(15) : lockout;
        }
    }

    private record Credential(UUID employeeId, UUID orgId, String hash, int failedAttempts, Instant lockedUntil) {
    }

    private final EmployeeRepository employees;
    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final AuditTrail audit;
    private final Clock clock;
    private final LoginPolicy policy;
    private final TransactionTemplate tx;
    private volatile String dummyHash;

    public CredentialService(EmployeeRepository employees, JdbcClient jdbc, PasswordEncoder encoder, AuditTrail audit,
                             Clock clock, LoginPolicy policy, PlatformTransactionManager txManager) {
        this.employees = employees;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.audit = audit;
        this.clock = clock;
        this.policy = policy;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------ sign-in

    public LoginResult authenticate(String email, String rawPassword) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        Optional<Employee> employee = normalized.isEmpty() ? Optional.empty()
                : TenantContext.callAsSystem(() -> tx.execute(status -> employees.findByEmail(normalized)));
        Optional<Credential> credential = employee.filter(Employee::isActive).flatMap(e -> find(e.getId()));
        if (credential.isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            encoder.matches(rawPassword == null ? "" : rawPassword, dummyHash()); // same cost as a real check
            return new LoginResult.Rejected();
        }

        Credential c = credential.get();
        Instant now = clock.instant();
        if (c.lockedUntil() != null && c.lockedUntil().isAfter(now)) {
            encoder.matches(rawPassword, dummyHash());
            return new LoginResult.Locked(c.lockedUntil());
        }
        if (encoder.matches(rawPassword, c.hash())) {
            if (c.failedAttempts() > 0 || c.lockedUntil() != null) {
                jdbc.sql("UPDATE employee_credential SET failed_attempts = 0, locked_until = NULL, updated_at = now() "
                        + "WHERE employee_id = :id").param("id", c.employeeId()).update();
            }
            return new LoginResult.Success(c.employeeId());
        }
        return recordFailure(c, now);
    }

    private LoginResult recordFailure(Credential c, Instant now) {
        // A lock that has run out starts a fresh count
        int attempts = (c.lockedUntil() != null ? 0 : c.failedAttempts()) + 1;
        Instant lockUntil = attempts >= policy.maxFailedAttempts() ? now.plus(policy.lockout()) : null;
        jdbc.sql("""
                        UPDATE employee_credential SET failed_attempts = :attempts, locked_until = :until, updated_at = now()
                        WHERE employee_id = :id""")
                .param("attempts", lockUntil != null ? 0 : attempts)
                .param("until", lockUntil == null ? null : Timestamp.from(lockUntil))
                .param("id", c.employeeId())
                .update();
        if (lockUntil != null) {
            log.info("Account locked after {} failed sign-ins (employee {})", attempts, c.employeeId());
            TenantContext.runInTenant(c.orgId(), () -> tx.executeWithoutResult(status -> audit.recordAs(c.employeeId(),
                    "ACCOUNT_LOCKED", "EMPLOYEE", c.employeeId(), Map.of("minutes", policy.lockout().toMinutes()))));
            return new LoginResult.Locked(lockUntil);
        }
        return new LoginResult.Rejected();
    }

    // ------------------------------------------------------------------ management

    /** Sets (or resets) an employee's password on their behalf: onboarding and "forgot password" via the admin. */
    @Transactional
    public void setPassword(UUID employeeId, String newPassword) {
        UUID me = CurrentUser.require().employeeId();
        if (me.equals(employeeId)) {
            throw new ForbiddenOperationException("Change your own password from your profile");
        }
        Employee employee = employees.findById(employeeId)
                .orElseThrow(() -> ResourceNotFoundException.of("Employee", employeeId));
        if (!employee.isActive()) {
            throw new ConflictException("Leavers cannot be given a password");
        }
        PasswordPolicy.check(newPassword, employee.getEmail());
        store(employee, newPassword);
        audit.record("PASSWORD_SET", "EMPLOYEE", employeeId, Map.of());
    }

    /** The signed-in employee changes their own password; the current one must be supplied. */
    @Transactional
    public void changeOwn(String currentPassword, String newPassword) {
        UUID me = CurrentUser.require().employeeId();
        Employee employee = employees.findById(me).orElseThrow(() -> ResourceNotFoundException.of("Employee", me));
        Credential credential = find(me).orElseThrow(
                () -> new ConflictException("No password is set for your account yet: ask an admin to set one"));
        if (currentPassword == null || !encoder.matches(currentPassword, credential.hash())) {
            throw new InvalidRequestException("currentPassword", "Current password is incorrect");
        }
        if (currentPassword.equals(newPassword)) {
            throw new InvalidRequestException("newPassword", "Choose a password you have not used just now");
        }
        PasswordPolicy.check(newPassword, employee.getEmail());
        store(employee, newPassword);
        audit.record("PASSWORD_CHANGED", "EMPLOYEE", me, Map.of());
    }

    /** Local-profile bootstrap only: gives an existing employee a first password if they have none. */
    public boolean setInitialPasswordIfMissing(String email, String password) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        Optional<Employee> employee = TenantContext.callAsSystem(() -> tx.execute(status -> employees.findByEmail(normalized)));
        if (employee.isEmpty() || !employee.get().isActive() || find(employee.get().getId()).isPresent()) {
            return false;
        }
        store(employee.get(), password);
        return true;
    }

    public boolean hasPassword(UUID employeeId) {
        return find(employeeId).isPresent();
    }

    /** Offboarding: the credential goes with the person. */
    public void delete(UUID employeeId) {
        jdbc.sql("DELETE FROM employee_credential WHERE employee_id = :id").param("id", employeeId).update();
    }

    private void store(Employee employee, String rawPassword) {
        jdbc.sql("""
                        INSERT INTO employee_credential (employee_id, org_id, password_hash, password_changed_at)
                        VALUES (:id, :org, :hash, :now)
                        ON CONFLICT (employee_id) DO UPDATE SET password_hash = EXCLUDED.password_hash,
                            failed_attempts = 0, locked_until = NULL, password_changed_at = EXCLUDED.password_changed_at,
                            updated_at = now()""")
                .param("id", employee.getId())
                .param("org", employee.getOrgId())
                .param("hash", encoder.encode(rawPassword))
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    private Optional<Credential> find(UUID employeeId) {
        return jdbc.sql("""
                        SELECT employee_id, org_id, password_hash, failed_attempts, locked_until
                        FROM employee_credential WHERE employee_id = :id""")
                .param("id", employeeId)
                .query((rs, i) -> new Credential(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getInt(4), rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()))
                .optional();
    }

    private String dummyHash() {
        String h = dummyHash;
        if (h == null) {
            dummyHash = h = encoder.encode(UUID.randomUUID().toString());
        }
        return h;
    }
}
