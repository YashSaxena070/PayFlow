package com.payflow.identity.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.Role;
import com.payflow.identity.domain.User;
import com.payflow.identity.dto.AddMemberRequest;
import com.payflow.identity.dto.AddMemberResponse;
import com.payflow.identity.dto.TeamMemberResponse;
import com.payflow.identity.repository.MerchantUserRepository;
import com.payflow.identity.repository.UserRepository;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.service.MerchantService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TeamService {

    private final MerchantUserRepository memberships;
    private final UserRepository users;
    private final MerchantService merchantService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final Clock clock;

    public TeamService(MerchantUserRepository memberships, UserRepository users, MerchantService merchantService,
                       PasswordEncoder passwordEncoder, AuditService audit, Clock clock) {
        this.memberships = memberships;
        this.users = users;
        this.merchantService = merchantService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TeamMemberResponse> list(AuthPrincipal principal) {
        return memberships.findByMerchantId(principal.merchantId()).stream()
                .map(m -> TeamMemberResponse.from(m, principal.userId())).toList();
    }

    /**
     * Adds a person to the merchant. Existing FluxPay users keep their password; for a new person an account is
     * created with a one-time temporary password, returned once, that they should change after signing in.
     */
    @Transactional
    public AddMemberResponse add(AuthPrincipal principal, AddMemberRequest request) {
        Merchant merchant = merchantService.require(principal.merchantId());
        String email = User.normalizeEmail(request.email());
        Instant now = clock.instant();
        String temporaryPassword = null;
        User user = users.findByEmail(email).orElse(null);
        if (user == null) {
            temporaryPassword = Tokens.temporaryPassword();
            String name = request.fullName() == null || request.fullName().isBlank() ? null : request.fullName().strip();
            user = users.save(new User(email, passwordEncoder.encode(temporaryPassword), name, now));
        } else if (memberships.findMembership(merchant.getId(), user.getId()).isPresent()) {
            throw new PayflowException(ErrorCode.CONFLICT, email + " is already a member of this merchant");
        }
        MerchantUser membership = memberships.save(new MerchantUser(merchant, user, request.role(), now));
        audit.record(merchant.getId(), "team.member_added", "user", user.getId(),
                Map.of("email", email, "role", request.role().name(), "newAccount", temporaryPassword != null));
        return new AddMemberResponse(TeamMemberResponse.from(membership, principal.userId()), temporaryPassword);
    }

    @Transactional
    public TeamMemberResponse changeRole(AuthPrincipal principal, UUID membershipId, Role role) {
        MerchantUser membership = memberships.findByIdAndMerchantId(membershipId, principal.merchantId())
                .orElseThrow(() -> PayflowException.notFound("Team member"));
        if (membership.getRole() == Role.ADMIN && role != Role.ADMIN) {
            ensureAnotherAdmin(principal.merchantId());
        }
        Role previous = membership.getRole();
        membership.setRole(role);
        audit.record(principal.merchantId(), "team.role_changed", "user", membership.getUser().getId(),
                Map.of("email", membership.getUser().getEmail(), "from", previous.name(), "to", role.name()));
        return TeamMemberResponse.from(membership, principal.userId());
    }

    @Transactional
    public void remove(AuthPrincipal principal, UUID membershipId) {
        MerchantUser membership = memberships.findByIdAndMerchantId(membershipId, principal.merchantId())
                .orElseThrow(() -> PayflowException.notFound("Team member"));
        if (membership.getRole() == Role.ADMIN) {
            ensureAnotherAdmin(principal.merchantId());
        }
        memberships.delete(membership);
        audit.record(principal.merchantId(), "team.member_removed", "user", membership.getUser().getId(),
                Map.of("email", membership.getUser().getEmail()));
    }

    private void ensureAnotherAdmin(UUID merchantId) {
        if (memberships.countActiveByMerchantIdAndRole(merchantId, Role.ADMIN) <= 1) {
            throw new PayflowException(ErrorCode.LAST_ADMIN);
        }
    }
}
