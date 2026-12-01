package com.historytalk.service.payment;

/** How a tier purchase relates to the user's paid subscription chain. */
public enum PurchaseKind {
    /** No running paid subscription. */
    NEW,
    /** Tier with strictly more features; the chain is replaced and its unused value credited. */
    UPGRADE
}
