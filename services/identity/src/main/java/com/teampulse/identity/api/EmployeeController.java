package com.teampulse.identity.api;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.identity.application.employee.EmployeeCommands;
import com.teampulse.identity.application.employee.EmployeeService;
import com.teampulse.identity.application.employee.EmployeeView;
import com.teampulse.identity.application.importing.EmployeeImportService;
import com.teampulse.identity.application.importing.EmployeeImportService.ImportJobView;
import com.teampulse.identity.domain.employee.EmployeeStatus;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

/** Employees, home nodes and HRIS imports — ORG_ADMIN only (Backend.md §8.2). */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).ORG_MANAGE)")
public class EmployeeController {

    /** 25,000 rows of HR attributes fit comfortably below this limit. */
    private static final long MAX_IMPORT_BYTES = 10L * 1024 * 1024;

    private final EmployeeService employees;
    private final EmployeeImportService imports;
    private final CredentialService credentials;

    public EmployeeController(EmployeeService employees, EmployeeImportService imports, CredentialService credentials) {
        this.employees = employees;
        this.imports = imports;
        this.credentials = credentials;
    }

    @GetMapping("/employees")
    public CursorPage<EmployeeView> list(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) EmployeeStatus status,
                                         @RequestParam(required = false) Integer limit,
                                         @RequestParam(required = false) String cursor) {
        return employees.list(q, status, PageQuery.of(limit, cursor));
    }

    @PostMapping("/employees")
    public ResponseEntity<EmployeeView> create(@Valid @RequestBody CreateEmployeeRequest request) {
        EmployeeView created = employees.create(new EmployeeCommands.CreateEmployee(request.employeeNo(),
                request.email(), request.displayName(), request.timezone(), request.homeNodeId(), request.projectRole()));
        return ResponseEntity.status(HttpStatus.CREATED).eTag(ETags.of(created.version())).body(created);
    }

    @GetMapping("/employees/{id}")
    public ResponseEntity<EmployeeView> get(@PathVariable UUID id) {
        EmployeeView view = employees.get(id);
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(view);
    }

    @PatchMapping("/employees/{id}")
    public ResponseEntity<EmployeeView> update(@PathVariable UUID id,
                                               @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                               @Valid @RequestBody UpdateEmployeeRequest request) {
        EmployeeView updated = employees.update(id, ETags.requireVersion(ifMatch),
                new EmployeeCommands.UpdateEmployee(request.email(), request.displayName(), request.timezone()));
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(updated);
    }

    @PutMapping("/employees/{id}/primary-membership")
    public EmployeeView changeHome(@PathVariable UUID id, @Valid @RequestBody ChangeHomeRequest request) {
        return employees.changeHome(id, new EmployeeCommands.ChangeHome(request.nodeId(), request.projectRole(),
                request.effectiveFrom()));
    }

    /** Sets or resets someone's password (onboarding, "forgot password"); never your own (use /me/password). */
    @PutMapping("/employees/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPassword(@PathVariable UUID id, @Valid @RequestBody SetPasswordRequest request) {
        credentials.setPassword(id, request.password());
    }

    public record SetPasswordRequest(@NotBlank @Size(max = 128) String password) {
    }

    @PostMapping("/employees/{id}/offboard")
    public EmployeeView offboard(@PathVariable UUID id) {
        return employees.offboard(id);
    }

    @PostMapping(value = "/employee-imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportJobView> importCsv(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new InvalidRequestException("file", "The file exceeds " + MAX_IMPORT_BYTES / (1024 * 1024) + " MB");
        }
        ImportJobView job = imports.submit(new String(file.getBytes(), StandardCharsets.UTF_8));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job);
    }

    @GetMapping("/employee-imports/{jobId}")
    public ImportJobView importStatus(@PathVariable UUID jobId) {
        return imports.get(jobId);
    }

    public record CreateEmployeeRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String employeeNo,
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 200) String displayName,
            @Size(max = 64) String timezone,
            UUID homeNodeId,
            @Size(max = 40) String projectRole) {
    }

    public record UpdateEmployeeRequest(@Email @Size(max = 320) String email, @Size(min = 1, max = 200) String displayName,
                                        @Size(max = 64) String timezone) {
    }

    public record ChangeHomeRequest(@NotNull UUID nodeId, @Size(max = 40) String projectRole, LocalDate effectiveFrom) {
    }
}
