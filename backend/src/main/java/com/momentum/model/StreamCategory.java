package com.momentum.model;

/** Constant names are the exact values stored in the database and sent as JSON. */
public enum StreamCategory {
    weekday, weekend, everyday,
    /** Legacy; treated like everyday. */
    custom
}
