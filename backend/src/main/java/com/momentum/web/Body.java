package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;

/**
 * A JSON request body read field by field. PATCH needs to tell "left out" (keep) apart from
 * "sent as null" (clear), which plain records can't, so every body goes through this.
 * Invalid values answer 422.
 */
public final class Body {

    private final JsonNode node;

    public Body(JsonNode node) {
        if (node != null && !node.isNull() && !node.isObject()) {
            throw ApiException.invalid("Request body must be a JSON object");
        }
        this.node = node == null ? NullNode.getInstance() : node;
    }

    /** The field was sent, possibly as null. */
    public boolean has(String field) {
        return node.has(field);
    }

    private JsonNode value(String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value;
    }

    public String str(String field, int minLength, int maxLength) {
        JsonNode value = value(field);
        if (value == null) return null;
        if (!value.isTextual()) throw ApiException.invalid(field + ": must be a string");
        String text = value.asText();
        if (text.length() < minLength) throw ApiException.invalid(field + ": must have at least " + minLength + " character(s)");
        if (text.length() > maxLength) throw ApiException.invalid(field + ": must have at most " + maxLength + " characters");
        return text;
    }

    public String str(String field) {
        return str(field, 0, Integer.MAX_VALUE);
    }

    public Long id(String field) {
        JsonNode value = value(field);
        if (value == null) return null;
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw ApiException.invalid(field + ": must be an integer");
        }
        return value.asLong();
    }

    public Long requiredId(String field) {
        Long value = id(field);
        if (value == null) throw ApiException.invalid(field + ": field required");
        return value;
    }

    public Integer integer(String field, Integer min, Integer max) {
        JsonNode value = value(field);
        if (value == null) return null;
        if (!value.isIntegralNumber() && !(value.isFloatingPointNumber() && value.asDouble() == Math.rint(value.asDouble()))) {
            throw ApiException.invalid(field + ": must be an integer");
        }
        int number = value.asInt();
        if (min != null && number < min) throw ApiException.invalid(field + ": must be at least " + min);
        if (max != null && number > max) throw ApiException.invalid(field + ": must be at most " + max);
        return number;
    }

    public Double number(String field, double min, double max) {
        JsonNode value = value(field);
        if (value == null) return null;
        if (!value.isNumber()) throw ApiException.invalid(field + ": must be a number");
        double number = value.asDouble();
        if (number < min || number > max) throw ApiException.invalid(field + ": must be between " + min + " and " + max);
        return number;
    }

    public Boolean bool(String field) {
        JsonNode value = value(field);
        if (value == null) return null;
        if (!value.isBoolean()) throw ApiException.invalid(field + ": must be true or false");
        return value.asBoolean();
    }

    public <E extends Enum<E>> E enumValue(String field, Class<E> type) {
        JsonNode value = value(field);
        if (value == null) return null;
        try {
            return Enum.valueOf(type, value.asText());
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid(field + ": invalid value '" + value.asText() + "'");
        }
    }

    public JsonNode raw(String field) {
        return value(field);
    }
}
