package com.workshop.loanservice.regression;

public enum DifferenceCategory {
    STATUS_CHANGED,
    HEADER_CHANGED,
    MISSING_FIELD,
    EXTRA_FIELD,
    ORDER_CHANGED,
    VALUE_CHANGED,
    TYPE_CHANGED,
    NUMERIC_SCALE_ONLY,
    /** Same JSON content, but the raw bytes differ (field order, whitespace or escaping). */
    RAW_FORMAT_CHANGED
}
