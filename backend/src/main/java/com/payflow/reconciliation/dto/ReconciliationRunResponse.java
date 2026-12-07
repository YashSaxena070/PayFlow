package com.payflow.reconciliation.dto;

/** What an on-demand reconciliation run checked. */
public record ReconciliationRunResponse(int paymentsChecked, int refundsChecked, int paymentsChanged,
                                        int refundsChanged, long openCases) {
}
