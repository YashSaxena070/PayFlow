package com.payflow.merchant.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "merchants")
public class Merchant extends AssignedIdEntity {

    public static final String ACTIVE = "ACTIVE";

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 50)
    private String status;

    @Column(name = "support_email")
    private String supportEmail;

    @Column(name = "website_url", length = 500)
    private String websiteUrl;

    @Column(name = "default_return_url", length = 1000)
    private String defaultReturnUrl;

    @Column(name = "country_code", length = 2)
    private String countryCode;

    @Column(name = "brand_color", length = 7)
    private String brandColor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Merchant() {
    }

    public Merchant(String name, String supportEmail, String countryCode, Instant now) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.status = ACTIVE;
        this.supportEmail = supportEmail;
        this.countryCode = countryCode;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return ACTIVE.equals(status);
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSupportEmail() { return supportEmail; }
    public void setSupportEmail(String supportEmail) { this.supportEmail = supportEmail; }
    public String getWebsiteUrl() { return websiteUrl; }
    public void setWebsiteUrl(String websiteUrl) { this.websiteUrl = websiteUrl; }
    public String getDefaultReturnUrl() { return defaultReturnUrl; }
    public void setDefaultReturnUrl(String defaultReturnUrl) { this.defaultReturnUrl = defaultReturnUrl; }
    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public String getBrandColor() { return brandColor; }
    public void setBrandColor(String brandColor) { this.brandColor = brandColor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
