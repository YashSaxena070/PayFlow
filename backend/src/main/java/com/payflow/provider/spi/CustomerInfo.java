package com.payflow.provider.spi;

public record CustomerInfo(String id, String name, String email, String phone) {

    public boolean has(String field) {
        String value = switch (field) {
            case "name" -> name;
            case "email" -> email;
            case "phone" -> phone;
            default -> null;
        };
        return value != null && !value.isBlank();
    }
}
