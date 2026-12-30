package com.payflow.payment;

import com.payflow.payment.service.FailureClassifier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FailureClassifierTest {

    @ParameterizedTest(name = "{0} / {1} -> {2}")
    @CsvSource(delimiter = '|', nullValues = "null", value = {
            // Gateway or bank side: another gateway may get through
            "bank_technical_error      | Payment failed due to a technical issue at the bank   | true",
            "gateway_technical_error   | null                                                   | true",
            "payment_timed_out         | Payment was not completed on time                     | true",
            "SERVER_ERROR              | null                                                   | true",
            "refused                   | Acquirer Error                                         | true",
            "refused                   | Issuer Unavailable                                     | true",
            "BANK_DOWN                 | null                                                   | true",
            // Customer or account side: would fail at any gateway
            "insufficient_funds        | Your account has insufficient balance                  | false",
            "incorrect_pin             | null                                                   | false",
            "incorrect_otp             | null                                                   | false",
            "payment_cancelled         | Customer cancelled the payment                         | false",
            "user_dropped              | The customer left the payment page                     | false",
            "refused                   | Not enough balance                                     | false",
            "refused                   | CVC Declined                                           | false",
            "card_blocked              | null                                                   | false",
            // A technical word does not override a customer cause
            "bank_technical_error      | Incorrect PIN entered                                  | false",
            // Unknown or missing: never move the customer without a reason
            "BAD_REQUEST_ERROR         | Payment failed                                         | false",
            "null                      | null                                                   | false",
    })
    void classifiesDeclines(String code, String message, boolean expected) {
        assertEquals(expected, FailureClassifier.worthAnotherGateway(code, message));
    }
}
