package com.payflow.reconciliation.dto;

import java.util.List;

public record ReconciliationSummary(long open, List<TypeCount> openByType) {

    public record TypeCount(String type, String label, long count, List<String> resolutions) {
    }
}
