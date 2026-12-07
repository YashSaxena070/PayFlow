package com.payflow.identity.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import com.payflow.merchant.domain.Merchant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Membership of a user in a merchant account, with the role they hold there. */
@Entity
@Table(name = "merchant_users")
public class MerchantUser extends AssignedIdEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private Role role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MerchantUser() {
    }

    public MerchantUser(Merchant merchant, User user, Role role, Instant now) {
        this.id = UUID.randomUUID();
        this.merchant = merchant;
        this.user = user;
        this.role = role;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public Merchant getMerchant() { return merchant; }
    public User getUser() { return user; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Instant getCreatedAt() { return createdAt; }
}
