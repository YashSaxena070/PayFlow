package com.payflow.notification.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.PayflowException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSecurityTest {

    private static final String SECRET = "wh" + "sec_" + "unitTestSigningSecret0123456789";

    @Test
    void signatureHeaderVerifiesAgainstTheRawBody() {
        String body = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\"}";
        long now = 1_765_000_000L;
        String header = WebhookSigner.header(SECRET, now, body);

        assertThat(header).matches("t=1765000000,v1=[0-9a-f]{64}");
        assertThat(WebhookSigner.verify(SECRET, header, body, now + 30, 300)).isTrue();
    }

    @Test
    void signatureRejectsTamperingWrongSecretsAndOldTimestamps() {
        String body = "{\"id\":\"evt_1\",\"amount\":100}";
        long now = 1_765_000_000L;
        String header = WebhookSigner.header(SECRET, now, body);

        assertThat(WebhookSigner.verify(SECRET, header, body.replace("100", "900"), now, 300)).isFalse();
        assertThat(WebhookSigner.verify("wh" + "sec_" + "another", header, body, now, 300)).isFalse();
        assertThat(WebhookSigner.verify(SECRET, header, body, now + 301, 300)).isFalse();
        assertThat(WebhookSigner.verify(SECRET, "v1=abc", body, now, 300)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://127.0.0.1/hook",
            "https://10.0.4.2/hook",
            "https://172.20.1.1/hook",
            "https://192.168.1.10/hook",
            "https://169.254.169.254/latest/meta-data",
            "https://100.64.0.7/hook",
            "https://0.0.0.0/hook",
            "https://[::1]/hook",
            "https://[fd12:3456::1]/hook",
            "https://[::ffff:10.0.0.1]/hook",
            "https://localhost/hook",
            "https://metadata.internal/hook"
    })
    void privateAndReservedTargetsAreRejected(String url) {
        WebhookTargetGuard guard = new WebhookTargetGuard(new PayflowProperties());

        assertThatThrownBy(() -> guard.validate(url)).isInstanceOf(PayflowException.class);
        assertThat(guard.blockedReason(url)).isNotNull();
    }

    @Test
    void urlsMustUseHttpsAndCarryNoCredentials() {
        WebhookTargetGuard guard = new WebhookTargetGuard(new PayflowProperties());

        assertThatThrownBy(() -> guard.validate("http://93.184.216.34/hook"))
                .isInstanceOf(PayflowException.class).hasMessageContaining("https");
        assertThatThrownBy(() -> guard.validate("https://user:pass@93.184.216.34/hook"))
                .isInstanceOf(PayflowException.class).hasMessageContaining("credentials");
        assertThatThrownBy(() -> guard.validate("ftp://93.184.216.34/hook")).isInstanceOf(PayflowException.class);
        assertThat(guard.validate("https://93.184.216.34/webhooks/fluxpay")).isEqualTo("https://93.184.216.34/webhooks/fluxpay");
    }

    @Test
    void privateTargetsCanBeAllowedForLocalDevelopment() {
        PayflowProperties properties = new PayflowProperties();
        properties.getWebhooks().setAllowPrivateTargets(true);
        WebhookTargetGuard guard = new WebhookTargetGuard(properties);

        assertThat(guard.validate("http://localhost:4000/hooks")).isEqualTo("http://localhost:4000/hooks");
        assertThat(guard.blockedReason("http://127.0.0.1:4000/hooks")).isNull();
    }

    @Test
    void publicAddressesArePublic() throws Exception {
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("93.184.216.34"))).isTrue();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946"))).isTrue();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("198.51.100.7"))).isFalse();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("2001:db8::1"))).isFalse();
    }
}
