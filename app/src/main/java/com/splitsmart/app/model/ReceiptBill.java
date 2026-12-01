package com.splitsmart.app.model;

import java.util.ArrayList;
import java.util.List;

/** A receipt as read from its photo, in whole cents. */
public class ReceiptBill {
    private String merchant = "";
    private final List<ReceiptItem> items = new ArrayList<>();
    private long taxCents;
    private long tipCents;
    private long feeCents;
    private long discountCents;
    private long totalCents;

    public String getMerchant() { return merchant; }
    public void setMerchant(String merchant) { this.merchant = merchant; }
    public List<ReceiptItem> getItems() { return items; }
    public long getTaxCents() { return taxCents; }
    public void setTaxCents(long taxCents) { this.taxCents = taxCents; }
    public long getTipCents() { return tipCents; }
    public void setTipCents(long tipCents) { this.tipCents = tipCents; }
    public long getFeeCents() { return feeCents; }
    public void setFeeCents(long feeCents) { this.feeCents = feeCents; }
    public long getDiscountCents() { return discountCents; }
    public void setDiscountCents(long discountCents) { this.discountCents = discountCents; }
    public long getTotalCents() { return totalCents; }
    public void setTotalCents(long totalCents) { this.totalCents = totalCents; }

    public long itemCents() {
        long sum = 0;
        for (ReceiptItem item : items) sum += item.getCents();
        return sum;
    }

    /** What the lines come to; must equal the receipt total before splitting. */
    public long computedCents() {
        return itemCents() + taxCents + tipCents + feeCents - discountCents;
    }
}
