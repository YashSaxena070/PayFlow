package com.payflow.routing.engine;

import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.provider.spi.GatewayDescriptor;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleConnector;
import com.payflow.routing.domain.RuleDefinition;
import com.payflow.routing.engine.RoutingDecision.Exclusion;
import com.payflow.routing.engine.RoutingDecision.RouteStep;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.random.RandomGenerator;

/**
 * Pure routing logic: filters the merchant's connectors down to the ones that can take a payment, finds the
 * first matching rule and orders the candidates with the rule's strategy. It performs no I/O.
 */
public final class RoutingEngine {

    private final Function<GatewayCode, GatewayDescriptor> descriptors;
    private final RandomGenerator random;
    private final int explorationPercent;
    private final int priorStrength;

    /**
     * @param explorationPercent share of SUCCESS_RATE decisions that try a non-leading connector, to keep its
     *                           statistics fresh
     * @param priorStrength      how many attempts a connector needs before its own success rate outweighs the
     *                           pooled rate of all candidates
     */
    public RoutingEngine(Function<GatewayCode, GatewayDescriptor> descriptors, RandomGenerator random,
                         int explorationPercent, int priorStrength) {
        this.descriptors = descriptors;
        this.random = random;
        this.explorationPercent = Math.max(0, Math.min(50, explorationPercent));
        this.priorStrength = Math.max(1, priorStrength);
    }

    public RoutingDecision decide(RoutingInput in, List<ResolvedConnector> connectors, List<RuleDefinition> rules,
                                  Set<GatewayCode> openCircuits, Map<GatewayCode, ConnectorStats> stats) {
        Map<GatewayCode, ResolvedConnector> eligible = new LinkedHashMap<>();
        List<Exclusion> excluded = new ArrayList<>();
        connectors.stream()
                .sorted(Comparator.comparingInt(ResolvedConnector::priority).thenComparing(c -> c.code().code()))
                .forEach(c -> {
                    String reason = ineligibility(c, in, openCircuits);
                    if (reason == null) {
                        eligible.put(c.code(), c);
                    } else {
                        excluded.add(new Exclusion(c.code().code(), reason));
                    }
                });

        if (in.requestedConnector() != null) {
            return requested(in.requestedConnector(), eligible, excluded);
        }

        List<String> skipped = new ArrayList<>();
        List<RuleDefinition> ordered = rules.stream()
                .sorted(Comparator.comparingInt(RuleDefinition::priority))
                .toList();
        for (RuleDefinition rule : ordered) {
            if (!rule.conditions().matches(in.amountMinor(), in.currency(), in.paymentMethod(), in.metadata())) {
                continue;
            }
            List<Candidate> pool = pool(rule, eligible);
            if (pool.isEmpty()) {
                skipped.add("Rule '" + rule.name() + "' matched, but none of its connectors can take this payment.");
                continue;
            }
            List<RouteStep> route = demoteTried(order(rule.strategy(), pool, stats), in.previouslyTried());
            String lead = "Matched rule '" + rule.name() + "' (" + rule.conditions().describe() + ").";
            return new RoutingDecision(rule.strategy(), rule.id(), rule.name(), rule.conditions().describe(), route,
                    excluded, summary(skipped, lead, rule.strategy(), route));
        }

        if (eligible.isEmpty()) {
            String summary;
            if (connectors.isEmpty()) {
                summary = "No connectors are set up. Connect a gateway under Connectors.";
            } else if (skipped.isEmpty()) {
                summary = "No connector can take this payment. See the excluded connectors for the reasons.";
            } else {
                summary = String.join(" ", skipped)
                        + " No other connector can take it either; see the excluded connectors for the reasons.";
            }
            return new RoutingDecision(RoutingStrategy.PRIORITY, null, null, null, List.of(), excluded, summary);
        }
        List<Candidate> pool = eligible.values().stream().map(c -> new Candidate(c, c.weight())).toList();
        List<RouteStep> route = demoteTried(order(RoutingStrategy.PRIORITY, pool, stats), in.previouslyTried());
        String lead = !skipped.isEmpty() ? "Connector priority decides instead."
                : rules.isEmpty() ? "No routing rules are set up, so connector priority decides."
                : "No routing rule matched, so connector priority decides.";
        return new RoutingDecision(RoutingStrategy.PRIORITY, null, null, null, route, excluded,
                summary(skipped, lead, RoutingStrategy.PRIORITY, route));
    }

    // ------------------------------------------------------------------------------------------------------------

    private record Candidate(ResolvedConnector connector, int weight) {
    }

    String ineligibility(ResolvedConnector c, RoutingInput in, Set<GatewayCode> openCircuits) {
        if (c.unavailableReason() != null) {
            return c.unavailableReason();
        }
        if (!c.enabled()) {
            return "Switched off in the connector settings.";
        }
        GatewayDescriptor descriptor = descriptors.apply(c.code());
        if (!descriptor.currencies().contains(in.currency())) {
            return "Does not accept " + in.currency() + ".";
        }
        if (in.paymentMethod() != null && !descriptor.methods().contains(in.paymentMethod())) {
            return "Does not offer " + in.paymentMethod().toLowerCase(Locale.ROOT).replace('_', ' ') + " payments.";
        }
        CustomerInfo customer = in.customer();
        List<String> missing = descriptor.requiredCustomerFields().stream()
                .filter(field -> customer == null || !customer.has(field))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            return "Needs the customer's " + String.join(" and ", missing) + ".";
        }
        if (openCircuits.contains(c.code())) {
            return "Paused: its circuit breaker opened after repeated gateway errors.";
        }
        return null;
    }

    private RoutingDecision requested(GatewayCode code, Map<GatewayCode, ResolvedConnector> eligible,
                                      List<Exclusion> excluded) {
        ResolvedConnector connector = eligible.get(code);
        if (connector == null) {
            String reason = excluded.stream()
                    .filter(e -> e.connector().equals(code.code()))
                    .map(Exclusion::reason)
                    .findFirst()
                    .orElse("It is not set up for this account.");
            return new RoutingDecision(RoutingStrategy.PRIORITY, null, null, null, List.of(), excluded,
                    "The requested connector " + code.code() + " cannot take this payment. " + reason, code.code());
        }
        return new RoutingDecision(RoutingStrategy.PRIORITY, null, null, null,
                List.of(new RouteStep(connector, "Requested in the API call.")), excluded,
                "Routed to " + code.code() + " because the API call asked for it; routing rules were skipped.",
                code.code());
    }

    private List<Candidate> pool(RuleDefinition rule, Map<GatewayCode, ResolvedConnector> eligible) {
        if (rule.connectors().isEmpty()) {
            return eligible.values().stream().map(c -> new Candidate(c, c.weight())).toList();
        }
        List<Candidate> pool = new ArrayList<>();
        for (RuleConnector rc : rule.connectors()) {
            GatewayCode.find(rc.connector())
                    .map(eligible::get)
                    .ifPresent(c -> pool.add(new Candidate(c, rc.weightOrDefault())));
        }
        return pool;
    }

    private List<RouteStep> order(RoutingStrategy strategy, List<Candidate> pool, Map<GatewayCode, ConnectorStats> stats) {
        return switch (strategy) {
            case PRIORITY -> priority(pool);
            case WEIGHTED -> weighted(pool);
            case SUCCESS_RATE -> successRate(pool, stats);
        };
    }

    private List<RouteStep> priority(List<Candidate> pool) {
        List<RouteStep> route = new ArrayList<>();
        for (int i = 0; i < pool.size(); i++) {
            route.add(new RouteStep(pool.get(i).connector(), i == 0 ? "First in priority order." : fallback(i)));
        }
        return route;
    }

    private List<RouteStep> weighted(List<Candidate> pool) {
        int total = pool.stream().mapToInt(c -> Math.max(0, c.weight())).sum();
        if (total <= 0) {
            List<RouteStep> route = priority(pool);
            route.set(0, new RouteStep(route.get(0).connector(), "Every weight is 0, so the first connector leads."));
            return route;
        }
        int draw = random.nextInt(total);
        int chosen = 0;
        for (int i = 0, cumulative = 0; i < pool.size(); i++) {
            cumulative += Math.max(0, pool.get(i).weight());
            if (draw < cumulative) {
                chosen = i;
                break;
            }
        }
        Candidate winner = pool.get(chosen);
        List<RouteStep> route = new ArrayList<>();
        route.add(new RouteStep(winner.connector(), "Won the weighted split (weight " + winner.weight() + " of "
                + total + ", " + percent((double) winner.weight() / total) + " of traffic)."));
        for (Candidate c : pool) {
            if (c != winner) {
                route.add(new RouteStep(c.connector(), fallback(route.size())));
            }
        }
        return route;
    }

    private List<RouteStep> successRate(List<Candidate> pool, Map<GatewayCode, ConnectorStats> stats) {
        long attempts = 0;
        long successes = 0;
        for (Candidate c : pool) {
            ConnectorStats s = stats.getOrDefault(c.connector().code(), ConnectorStats.NONE);
            attempts += s.attempts();
            successes += s.successes();
        }
        double pooled = (successes + 1.0) / (attempts + 2.0);
        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < pool.size(); i++) {
            ResolvedConnector c = pool.get(i).connector();
            ConnectorStats s = stats.getOrDefault(c.code(), ConnectorStats.NONE);
            double score = (s.successes() + pooled * priorStrength) / (s.attempts() + priorStrength);
            scored.add(new Scored(c, s, score, i));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparingInt(Scored::position));

        boolean explore = scored.size() > 1 && explorationPercent > 0 && random.nextInt(100) < explorationPercent;
        if (explore) {
            Scored picked = scored.remove(1 + random.nextInt(scored.size() - 1));
            scored.add(0, picked);
        }
        List<RouteStep> route = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) {
            Scored s = scored.get(i);
            String rate = s.stats().attempts() == 0 ? "No finished attempts in the window yet."
                    : "Success rate " + percent(s.stats().rate()) + " over " + s.stats().attempts() + " attempts.";
            String note = i == 0 && explore ? "Exploration pick, to keep its statistics current. " + rate
                    : i == 0 ? "Best expected success rate. " + rate
                    : fallback(i) + " " + rate;
            route.add(new RouteStep(s.connector(), note));
        }
        return route;
    }

    private record Scored(ResolvedConnector connector, ConnectorStats stats, double score, int position) {
    }

    private static List<RouteStep> demoteTried(List<RouteStep> route, Set<GatewayCode> tried) {
        if (tried.isEmpty()) {
            return route;
        }
        List<RouteStep> fresh = new ArrayList<>();
        List<RouteStep> repeat = new ArrayList<>();
        for (RouteStep step : route) {
            if (tried.contains(step.connector().code())) {
                repeat.add(new RouteStep(step.connector(), "Already tried for this payment, so it goes last. " + step.note()));
            } else {
                fresh.add(step);
            }
        }
        fresh.addAll(repeat);
        return fresh;
    }

    private static String summary(List<String> skipped, String lead, RoutingStrategy strategy, List<RouteStep> route) {
        StringBuilder text = new StringBuilder();
        skipped.forEach(s -> text.append(s).append(' '));
        text.append(lead).append(' ');
        text.append(strategy.label()).append(" chose ").append(route.get(0).connector().code().code()).append('.');
        if (route.size() > 1) {
            text.append(" Failover: ")
                    .append(String.join(" → ", route.subList(1, route.size()).stream()
                            .map(s -> s.connector().code().code()).toList()))
                    .append('.');
        }
        return text.toString();
    }

    private static String fallback(int index) {
        return "Failover #" + index + ".";
    }

    private static String percent(Double value) {
        return value == null ? "n/a" : String.format(Locale.ROOT, "%.1f%%", value * 100);
    }
}
