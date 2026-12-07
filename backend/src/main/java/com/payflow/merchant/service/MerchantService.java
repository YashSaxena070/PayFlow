package com.payflow.merchant.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.PayflowException;
import com.payflow.common.web.Urls;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.dto.MerchantResponse;
import com.payflow.merchant.dto.UpdateMerchantRequest;
import com.payflow.merchant.repository.MerchantRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class MerchantService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");
    private static final Set<String> COUNTRIES = Set.of(Locale.getISOCountries());

    private final MerchantRepository repository;
    private final ApplicationEventPublisher events;
    private final AuditService audit;
    private final PayflowProperties properties;
    private final Clock clock;

    public MerchantService(MerchantRepository repository, ApplicationEventPublisher events, AuditService audit,
                           PayflowProperties properties, Clock clock) {
        this.repository = repository;
        this.events = events;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public Merchant create(String name, String supportEmail, String countryCode) {
        String country = normalizeCountry(countryCode);
        Merchant merchant = repository.save(new Merchant(name.strip(), supportEmail, country, clock.instant()));
        events.publishEvent(new MerchantCreatedEvent(merchant.getId()));
        return merchant;
    }

    @Transactional(readOnly = true)
    public Merchant require(UUID merchantId) {
        return repository.findById(merchantId).orElseThrow(() -> PayflowException.notFound("Merchant"));
    }

    @Transactional(readOnly = true)
    public MerchantResponse get(UUID merchantId) {
        return MerchantResponse.from(require(merchantId), properties.getEnvironment());
    }

    @Transactional
    public MerchantResponse update(UUID merchantId, UpdateMerchantRequest request) {
        Merchant merchant = require(merchantId);
        Map<String, Object> changes = new LinkedHashMap<>();
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw PayflowException.validation("name must not be blank");
            }
            merchant.setName(request.name().strip());
            changes.put("name", merchant.getName());
        }
        if (request.supportEmail() != null) {
            String email = request.supportEmail().strip();
            if (!email.isEmpty() && !EMAIL.matcher(email).matches()) {
                throw PayflowException.validation("supportEmail must be a valid email address");
            }
            merchant.setSupportEmail(email.isEmpty() ? null : email);
            changes.put("supportEmail", merchant.getSupportEmail());
        }
        if (request.websiteUrl() != null) {
            merchant.setWebsiteUrl(Urls.requireHttpUrl(request.websiteUrl(), "websiteUrl"));
            changes.put("websiteUrl", merchant.getWebsiteUrl());
        }
        if (request.defaultReturnUrl() != null) {
            merchant.setDefaultReturnUrl(Urls.requireHttpUrl(request.defaultReturnUrl(), "defaultReturnUrl"));
            changes.put("defaultReturnUrl", merchant.getDefaultReturnUrl());
        }
        if (request.countryCode() != null) {
            merchant.setCountryCode(normalizeCountry(request.countryCode()));
            changes.put("countryCode", merchant.getCountryCode());
        }
        if (request.brandColor() != null) {
            String color = request.brandColor().strip();
            if (!color.isEmpty() && !COLOR.matcher(color).matches()) {
                throw PayflowException.validation("brandColor must be a hex color such as #FF5A36");
            }
            merchant.setBrandColor(color.isEmpty() ? null : color.toUpperCase(Locale.ROOT));
            changes.put("brandColor", merchant.getBrandColor());
        }
        merchant.setUpdatedAt(clock.instant());
        audit.record(merchantId, "merchant.updated", "merchant", merchantId, changes);
        return MerchantResponse.from(merchant, properties.getEnvironment());
    }

    private static String normalizeCountry(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String upper = code.strip().toUpperCase(Locale.ROOT);
        if (!COUNTRIES.contains(upper)) {
            throw PayflowException.validation("countryCode must be a 2 letter ISO 3166 country code");
        }
        return upper;
    }
}
