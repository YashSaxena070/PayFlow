package com.payflow.identity.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.domain.Role;
import com.payflow.identity.dto.AddMemberRequest;
import com.payflow.identity.dto.AddMemberResponse;
import com.payflow.identity.dto.RoleResponse;
import com.payflow.identity.dto.TeamMemberResponse;
import com.payflow.identity.dto.UpdateMemberRequest;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.identity.service.TeamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/team")
@Tag(name = "Team")
public class TeamController {

    private final TeamService teamService;

    public TeamController(TeamService teamService) {
        this.teamService = teamService;
    }

    @GetMapping
    @Operation(summary = "List the merchant's team members")
    public ApiResponse<List<TeamMemberResponse>> list() {
        return ApiResponse.of(teamService.list(CurrentPrincipal.requireUser()), CorrelationIdContext.get());
    }

    @GetMapping("/roles")
    @Operation(summary = "Roles and the permissions each grants")
    public ApiResponse<List<RoleResponse>> roles() {
        return ApiResponse.of(Arrays.stream(Role.values()).map(r -> new RoleResponse(r.name(), r.label(),
                r.description(), r.permissions().stream().sorted().toList())).toList(), CorrelationIdContext.get());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('team:manage')")
    @Operation(summary = "Add a team member; new accounts get a one-time temporary password")
    public ApiResponse<AddMemberResponse> add(@Valid @RequestBody AddMemberRequest request) {
        return ApiResponse.of(teamService.add(CurrentPrincipal.requireUser(), request), CorrelationIdContext.get());
    }

    @PatchMapping("/{memberId}")
    @PreAuthorize("hasAuthority('team:manage')")
    @Operation(summary = "Change a member's role")
    public ApiResponse<TeamMemberResponse> update(@PathVariable UUID memberId, @Valid @RequestBody UpdateMemberRequest request) {
        return ApiResponse.of(teamService.changeRole(CurrentPrincipal.requireUser(), memberId, request.role()),
                CorrelationIdContext.get());
    }

    @DeleteMapping("/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('team:manage')")
    @Operation(summary = "Remove a member from the merchant")
    public void remove(@PathVariable UUID memberId) {
        teamService.remove(CurrentPrincipal.requireUser(), memberId);
    }
}
