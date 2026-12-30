package com.payflow.identity.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User extends AssignedIdEntity {

    public enum Status { ACTIVE, DISABLED }

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", length = 150)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private Status status;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    /** TOTP secret, encrypted with the platform key. Set during setup; active once totpEnabledAt is set. */
    @Column(name = "totp_secret_ciphertext", columnDefinition = "TEXT")
    private String totpSecretCiphertext;

    @Column(name = "totp_enabled_at")
    private Instant totpEnabledAt;

    /** Last accepted TOTP time step, so a code cannot be used twice. */
    @Column(name = "totp_last_step")
    private Long totpLastStep;

    /** JSON array of SHA-256 hashes of the unused recovery codes. */
    @Column(name = "recovery_code_hashes", columnDefinition = "TEXT")
    private String recoveryCodeHashes;

    protected User() {
    }

    public User(String email, String passwordHash, String fullName, Instant now) {
        this.id = UUID.randomUUID();
        this.email = normalizeEmail(email);
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.status = Status.ACTIVE;
        this.createdAt = now;
        this.passwordChangedAt = now;
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public void recordFailedLogin(int maxFailures, java.time.Duration lockout, Instant now) {
        failedLoginCount++;
        if (failedLoginCount >= maxFailures) {
            lockedUntil = now.plus(lockout);
            failedLoginCount = 0;
        }
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginCount = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public void changePassword(String newHash, Instant now) {
        this.passwordHash = newHash;
        this.passwordChangedAt = now;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public int getFailedLoginCount() { return failedLoginCount; }
    public Instant getLockedUntil() { return lockedUntil; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public Instant getPasswordChangedAt() { return passwordChangedAt; }
    public Instant getCreatedAt() { return createdAt; }

    public boolean isEmailVerified() { return emailVerifiedAt != null; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public void markEmailVerified(Instant now) { if (emailVerifiedAt == null) emailVerifiedAt = now; }

    public boolean isMfaEnabled() { return totpEnabledAt != null && totpSecretCiphertext != null; }
    public String getTotpSecretCiphertext() { return totpSecretCiphertext; }
    public Long getTotpLastStep() { return totpLastStep; }
    public void setTotpLastStep(long step) { this.totpLastStep = step; }
    public String getRecoveryCodeHashes() { return recoveryCodeHashes; }
    public void setRecoveryCodeHashes(String hashes) { this.recoveryCodeHashes = hashes; }

    /** Stores a new, not yet confirmed secret; any earlier setup is replaced. */
    public void startMfaSetup(String secretCiphertext) {
        if (isMfaEnabled()) {
            throw new IllegalStateException("Two-factor authentication is already on");
        }
        this.totpSecretCiphertext = secretCiphertext;
        this.totpLastStep = null;
    }

    public void enableMfa(String recoveryHashes, long step, Instant now) {
        this.totpEnabledAt = now;
        this.recoveryCodeHashes = recoveryHashes;
        this.totpLastStep = step;
    }

    public void disableMfa() {
        this.totpEnabledAt = null;
        this.totpSecretCiphertext = null;
        this.totpLastStep = null;
        this.recoveryCodeHashes = null;
    }
}
