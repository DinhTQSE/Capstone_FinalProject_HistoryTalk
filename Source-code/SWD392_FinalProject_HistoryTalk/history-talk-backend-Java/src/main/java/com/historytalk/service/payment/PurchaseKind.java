package com.historytalk.service.payment;

/** How a tier purchase relates to the user's paid subscription chain. */
public enum PurchaseKind {
    /** No running or queued paid subscription. */
    NEW,
    /** Same tier level as the chain; the new period is queued after it. */
    RENEWAL,
    /** Higher tier level; the chain is replaced and its unused value credited. */
    UPGRADE
}
