package com.teampulse.identity.domain.employee;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A provisioned employee. Employees are created by admins or the HRIS import — never by signing in
 * (Backend.md §5.2). The password hash lives apart from the employee, in {@code employee_credential}.
 */
@Entity
@Table(name = "employee")
public class Employee extends BaseEntity {

    private static final Pattern EMPLOYEE_NO = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]{1,255}$");

    @Column(name = "employee_no", nullable = false, length = 40, updatable = false)
    private String employeeNo;

    @Column(name = "email", nullable = false, length = 320)
    private String email;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private EmployeeStatus status = EmployeeStatus.ACTIVE;

    protected Employee() {
        // for JPA
    }

    public Employee(String employeeNo, String email, String displayName, String timezone) {
        if (employeeNo == null || !EMPLOYEE_NO.matcher(employeeNo).matches()) {
            throw new InvalidRequestException("employeeNo", "employeeNo must be 1-40 characters of [A-Za-z0-9_-]");
        }
        this.employeeNo = employeeNo;
        updateProfile(email, displayName, timezone);
    }

    /** Updates the HR-owned profile attributes. */
    public final void updateProfile(String newEmail, String newDisplayName, String newTimezone) {
        requireActive();
        this.email = normalizeEmail(newEmail);
        if (newDisplayName == null || newDisplayName.isBlank() || newDisplayName.length() > 200) {
            throw new InvalidRequestException("displayName", "displayName must be 1-200 characters");
        }
        this.displayName = newDisplayName.trim();
        this.timezone = validZone(newTimezone);
    }

    /** Marks the employee as a leaver; tokens can no longer be issued or refreshed. */
    public void offboard() {
        requireActive();
        this.status = EmployeeStatus.LEAVER;
    }

    public boolean isActive() {
        return status == EmployeeStatus.ACTIVE;
    }

    private void requireActive() {
        if (status == EmployeeStatus.LEAVER) {
            throw new ConflictException("Employee " + getId() + " has left the organization");
        }
    }

    static String normalizeEmail(String raw) {
        if (raw == null || !EMAIL.matcher(raw.trim()).matches()) {
            throw new InvalidRequestException("email", "email is not a valid address");
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String validZone(String zone) {
        String candidate = zone == null || zone.isBlank() ? "UTC" : zone.trim();
        try {
            return ZoneId.of(candidate).getId();
        } catch (DateTimeException ex) {
            throw new InvalidRequestException("timezone", "timezone must be an IANA zone such as Asia/Kolkata");
        }
    }

    public String getEmployeeNo() {
        return employeeNo;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getTimezone() {
        return timezone;
    }

    public EmployeeStatus getStatus() {
        return status;
    }
}
