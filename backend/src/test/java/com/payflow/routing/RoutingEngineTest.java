package com.payflow.routing;

import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.provider.spi.GatewayDescriptor;
import com.payflow.provider.spi.NextActionType;
import com.payflow.routing.domain.RoutingConditions;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleConnector;
import com.payflow.routing.domain.RuleDefinition;
import com.payflow.routing.engine.ConnectorStats;
import com.payflow.routing.engine.RoutingDecision;
import com.payflow.routing.engine.RoutingEngine;
import com.payflow.routing.engine.RoutingInput;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;

class RoutingEngineTest {

    private static final UUID MERCHANT = UUID.randomUUID();

    private static final Map<GatewayCode, GatewayDescriptor> DESCRIPTORS = new EnumMap<>(GatewayCode.class);

    static {
        DESCRIPTORS.put(GatewayCode.STRIPE, descriptor(GatewayCode.STRIPE, Set.of("USD", "EUR", "INR"),
                Set.of("CARD", "WALLET"), Set.of()));
        DESCRIPTORS.put(GatewayCode.RAZORPAY, descriptor(GatewayCode.RAZORPAY, Set.of("INR", "USD"),
                Set.of("CARD", "UPI", "NETBANKING", "WALLET"), Set.of()));
        DESCRIPTORS.put(GatewayCode.CASHFREE, descriptor(GatewayCode.CASHFREE, Set.of("INR"),
                Set.of("CARD", "UPI", "NETBANKING"), Set.of("phone")));
        DESCRIPTORS.put(GatewayCode.PAYU, descriptor(GatewayCode.PAYU, Set.of("INR"),
                Set.of("CARD", "UPI"), Set.of("name", "email", "phone")));
        DESCRIPTORS.put(GatewayCode.ADYEN, descriptor(GatewayCode.ADYEN, Set.of("USD", "EUR"),
                Set.of("CARD"), Set.of()));
    }

    private static GatewayDescriptor descriptor(GatewayCode code, Set<String> currencies, Set<String> methods,
                                                Set<String> required) {
        return new GatewayDescriptor(code, code.code(), "test", NextActionType.REDIRECT, List.of(), currencies, methods,
                required, false, null, List.of(), null);
    }

    private static ResolvedConnector connector(GatewayCode code, int priority, int weight) {
        return new ResolvedConnector(MERCHANT, code, UUID.randomUUID(), UUID.randomUUID(), true, priority, weight,
                ConnectorMode.TEST, CredentialSource.MERCHANT, Map.of(), null);
    }

    private static ResolvedConnector disabled(GatewayCode code, int priority) {
        return new ResolvedConnector(MERCHANT, code, UUID.randomUUID(), UUID.randomUUID(), false, priority, 100,
                ConnectorMode.TEST, CredentialSource.MERCHANT, Map.of(), null);
    }

    private static RoutingEngine engine(RandomGenerator random, int explorationPercent) {
        return new RoutingEngine(DESCRIPTORS::get, random, explorationPercent, 20);
    }

    private static RoutingInput input(long amount, String currency, String method) {
        return new RoutingInput(amount, currency, method, new CustomerInfo(null, "Asha", "asha@example.com", null),
                Map.of(), null, Set.of());
    }

    private static List<String> route(RoutingDecision decision) {
        return decision.route().stream().map(s -> s.connector().code().code()).toList();
    }

    @Test
    void withoutRulesConnectorPriorityDecidesAndIneligibleConnectorsAreExplained() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.RAZORPAY, 2, 100),
                connector(GatewayCode.STRIPE, 1, 100), connector(GatewayCode.CASHFREE, 3, 100),
                connector(GatewayCode.PAYU, 4, 100), disabled(GatewayCode.ADYEN, 5));

        RoutingDecision decision = engine(new Random(1), 0).decide(input(49_900, "USD", null), connectors, List.of(),
                Set.of(), Map.of());

        assertThat(route(decision)).containsExactly("stripe", "razorpay");
        assertThat(decision.strategy()).isEqualTo(RoutingStrategy.PRIORITY);
        assertThat(decision.excluded()).extracting(RoutingDecision.Exclusion::connector)
                .containsExactlyInAnyOrder("cashfree", "payu", "adyen");
        assertThat(decision.excluded()).filteredOn(e -> e.connector().equals("cashfree"))
                .extracting(RoutingDecision.Exclusion::reason).containsExactly("Does not accept USD.");
        assertThat(decision.excluded()).filteredOn(e -> e.connector().equals("adyen"))
                .extracting(RoutingDecision.Exclusion::reason).containsExactly("Switched off in the connector settings.");
        assertThat(decision.summary()).contains("Failover: razorpay");
    }

    @Test
    void methodsRequiredCustomerFieldsAndOpenCircuitsExcludeConnectors() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100), connector(GatewayCode.CASHFREE, 3, 100),
                connector(GatewayCode.PAYU, 4, 100));

        RoutingDecision decision = engine(new Random(1), 0).decide(input(10_000, "INR", "UPI"), connectors, List.of(),
                Set.of(GatewayCode.RAZORPAY), Map.of());

        assertThat(route(decision)).isEmpty();
        Map<String, String> reasons = new java.util.HashMap<>();
        decision.excluded().forEach(e -> reasons.put(e.connector(), e.reason()));
        assertThat(reasons.get("stripe")).isEqualTo("Does not offer upi payments.");
        assertThat(reasons.get("razorpay")).contains("circuit breaker");
        assertThat(reasons.get("cashfree")).isEqualTo("Needs the customer's phone.");
        assertThat(reasons.get("payu")).isEqualTo("Needs the customer's phone.");
    }

    @Test
    void firstMatchingRuleWinsAndARuleWithoutEligibleConnectorsFallsThrough() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100));
        RuleDefinition adyenForLargeUsd = new RuleDefinition(UUID.randomUUID(), "Large USD on Adyen", 1,
                RoutingStrategy.PRIORITY, new RoutingConditions(List.of("USD"), List.of(), 100_000L, null, Map.of()),
                List.of(new RuleConnector("adyen", null)));
        RuleDefinition inrToRazorpay = new RuleDefinition(UUID.randomUUID(), "INR to Razorpay", 2,
                RoutingStrategy.PRIORITY, new RoutingConditions(List.of("INR"), List.of(), null, null, Map.of()),
                List.of(new RuleConnector("razorpay", null), new RuleConnector("stripe", null)));
        RuleDefinition everythingElse = new RuleDefinition(UUID.randomUUID(), "Default", 3, RoutingStrategy.PRIORITY,
                RoutingConditions.ANY, List.of(new RuleConnector("stripe", null)));
        List<RuleDefinition> rules = List.of(everythingElse, inrToRazorpay, adyenForLargeUsd);
        RoutingEngine engine = engine(new Random(1), 0);

        RoutingDecision inr = engine.decide(input(5_000, "INR", null), connectors, rules, Set.of(), Map.of());
        assertThat(route(inr)).containsExactly("razorpay", "stripe");
        assertThat(inr.ruleName()).isEqualTo("INR to Razorpay");

        RoutingDecision largeUsd = engine.decide(input(250_000, "USD", null), connectors, rules, Set.of(), Map.of());
        assertThat(largeUsd.ruleName()).isEqualTo("Default");
        assertThat(route(largeUsd)).containsExactly("stripe");
        assertThat(largeUsd.summary()).contains("Large USD on Adyen").contains("none of its connectors");
    }

    @Test
    void weightedSplitFollowsTheConfiguredWeights() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100));
        RuleDefinition split = new RuleDefinition(UUID.randomUUID(), "70/30", 1, RoutingStrategy.WEIGHTED,
                RoutingConditions.ANY, List.of(new RuleConnector("stripe", 70), new RuleConnector("razorpay", 30)));
        RoutingEngine engine = engine(new Random(42), 0);

        int stripeFirst = 0;
        int runs = 10_000;
        for (int i = 0; i < runs; i++) {
            RoutingDecision decision = engine.decide(input(1_000, "USD", null), connectors, List.of(split), Set.of(),
                    Map.of());
            assertThat(decision.route()).hasSize(2);
            if (decision.route().get(0).connector().code() == GatewayCode.STRIPE) {
                stripeFirst++;
            }
        }
        assertThat(stripeFirst / (double) runs).isBetween(0.67, 0.73);
    }

    @Test
    void successRateShrinksSmallSamplesTowardsThePooledRate() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 2, 100),
                connector(GatewayCode.RAZORPAY, 1, 100));
        RuleDefinition bySuccess = new RuleDefinition(UUID.randomUUID(), "Best success", 1,
                RoutingStrategy.SUCCESS_RATE, RoutingConditions.ANY, List.of());
        Map<GatewayCode, ConnectorStats> stats = Map.of(
                GatewayCode.STRIPE, new ConnectorStats(100, 98),
                GatewayCode.RAZORPAY, new ConnectorStats(2, 2));

        RoutingDecision decision = engine(new Random(3), 0).decide(input(1_000, "USD", null), connectors,
                List.of(bySuccess), Set.of(), stats);

        // Razorpay is 2 for 2, but two attempts say little; Stripe's 98% over 100 attempts ranks first.
        assertThat(route(decision)).containsExactly("stripe", "razorpay");
        assertThat(decision.route().get(0).note()).contains("98.0%");
    }

    @Test
    void successRateExploresNonLeadersAtTheConfiguredRate() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100));
        RuleDefinition bySuccess = new RuleDefinition(UUID.randomUUID(), "Best success", 1,
                RoutingStrategy.SUCCESS_RATE, RoutingConditions.ANY, List.of());
        Map<GatewayCode, ConnectorStats> stats = Map.of(
                GatewayCode.STRIPE, new ConnectorStats(500, 480),
                GatewayCode.RAZORPAY, new ConnectorStats(500, 400));
        RoutingEngine engine = engine(new Random(11), 10);

        int explored = 0;
        int runs = 5_000;
        for (int i = 0; i < runs; i++) {
            RoutingDecision decision = engine.decide(input(1_000, "USD", null), connectors, List.of(bySuccess),
                    Set.of(), stats);
            if (decision.route().get(0).connector().code() == GatewayCode.RAZORPAY) {
                explored++;
                assertThat(decision.route().get(0).note()).startsWith("Exploration pick");
            }
        }
        assertThat(explored / (double) runs).isBetween(0.08, 0.12);
    }

    @Test
    void requestedConnectorSkipsRulesAndExplainsWhenItCannotTakeThePayment() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100), connector(GatewayCode.CASHFREE, 3, 100));
        RuleDefinition alwaysStripe = new RuleDefinition(UUID.randomUUID(), "Stripe only", 1,
                RoutingStrategy.PRIORITY, RoutingConditions.ANY, List.of(new RuleConnector("stripe", null)));
        RoutingEngine engine = engine(new Random(1), 0);

        RoutingDecision requested = engine.decide(new RoutingInput(1_000, "INR", null, null, Map.of(),
                GatewayCode.RAZORPAY, Set.of()), connectors, List.of(alwaysStripe), Set.of(), Map.of());
        assertThat(route(requested)).containsExactly("razorpay");
        assertThat(requested.requestedConnector()).isEqualTo("razorpay");

        RoutingDecision impossible = engine.decide(new RoutingInput(1_000, "USD", null, null, Map.of(),
                GatewayCode.CASHFREE, Set.of()), connectors, List.of(alwaysStripe), Set.of(), Map.of());
        assertThat(impossible.route()).isEmpty();
        assertThat(impossible.summary()).contains("cashfree").contains("Does not accept USD.");
    }

    @Test
    void connectorsAlreadyTriedForThePaymentMoveToTheEnd() {
        List<ResolvedConnector> connectors = List.of(connector(GatewayCode.STRIPE, 1, 100),
                connector(GatewayCode.RAZORPAY, 2, 100));

        RoutingDecision decision = engine(new Random(1), 0).decide(new RoutingInput(1_000, "USD", null, null,
                Map.of(), null, Set.of(GatewayCode.STRIPE)), connectors, List.of(), Set.of(), Map.of());

        assertThat(route(decision)).containsExactly("razorpay", "stripe");
        assertThat(decision.route().get(1).note()).startsWith("Already tried");
    }
}
