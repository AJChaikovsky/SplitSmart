package com.splitsmart.app.business;

import static com.splitsmart.app.business.Preconditions.require;

import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.ReceiptItem;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Turns an assigned receipt into each person's exact share. All math is in whole cents. */
public class ReceiptSplitManager {
    /**
     * Each person's cents, in member order, adding up to exactly the receipt total. Shared items
     * split by parts; tax, tip, fees and discounts follow what each person ordered.
     */
    public Map<String, Long> computeShares(ReceiptBill bill, Collection<String> memberIds) {
        require(!bill.getItems().isEmpty(), "Add at least one item");
        require(bill.getTotalCents() > 0, "Enter the receipt total");
        for (long cents : new long[]{bill.getTaxCents(), bill.getTipCents(), bill.getFeeCents(),
                bill.getDiscountCents()}) {
            require(cents >= 0, "Amounts can't be negative");
        }

        Map<String, Long> ordered = new LinkedHashMap<>();
        for (String id : memberIds) ordered.put(id, 0L);
        for (ReceiptItem item : bill.getItems()) {
            require(item.getCents() >= 0, "Amounts can't be negative");
            if (item.getCents() == 0) continue;
            require(!item.getParts().isEmpty(), "Choose who had " + item.getName());
            // Member order, so leftover cents never depend on the order people were tapped in.
            Map<String, Long> weights = new LinkedHashMap<>();
            for (String id : memberIds) {
                Integer parts = item.getParts().get(id);
                if (parts != null) {
                    require(parts > 0, "Choose who had " + item.getName());
                    weights.put(id, (long) parts);
                }
            }
            require(weights.size() == item.getParts().size(),
                    "Someone who had " + item.getName() + " is not in the group");
            for (Map.Entry<String, Long> share : allocate(item.getCents(), weights).entrySet()) {
                ordered.merge(share.getKey(), share.getValue(), Long::sum);
            }
        }

        long itemTotal = bill.itemCents();
        require(itemTotal > 0, "Add at least one item with a price");
        long computed = bill.computedCents();
        require(computed == bill.getTotalCents(), "The lines add up to " + money(computed)
                + " but the receipt total is " + money(bill.getTotalCents()));

        long extra = bill.getTotalCents() - itemTotal;
        Map<String, Long> extras = allocate(Math.abs(extra), ordered);
        Map<String, Long> shares = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : ordered.entrySet()) {
            long part = extras.get(entry.getKey());
            shares.put(entry.getKey(), entry.getValue() + (extra >= 0 ? part : -part));
        }
        return shares;
    }

    /** Splits cents by weight; leftover cents go to the largest remainders, earlier people first. */
    static Map<String, Long> allocate(long cents, Map<String, Long> weights) {
        BigInteger totalWeight = BigInteger.ZERO;
        for (long weight : weights.values()) totalWeight = totalWeight.add(BigInteger.valueOf(weight));
        Map<String, Long> result = new LinkedHashMap<>();
        Map<String, BigInteger> remainders = new LinkedHashMap<>();
        long given = 0;
        for (Map.Entry<String, Long> entry : weights.entrySet()) {
            BigInteger[] share = BigInteger.valueOf(cents).multiply(BigInteger.valueOf(entry.getValue()))
                    .divideAndRemainder(totalWeight);
            result.put(entry.getKey(), share[0].longValue());
            remainders.put(entry.getKey(), share[1]);
            given += share[0].longValue();
        }
        List<String> order = new ArrayList<>(weights.keySet());
        order.sort((a, b) -> remainders.get(b).compareTo(remainders.get(a)));
        for (int i = 0; i < cents - given; i++) result.merge(order.get(i), 1L, Long::sum);
        return result;
    }

    public static String money(long cents) {
        return String.format(Locale.US, "%s$%d.%02d", cents < 0 ? "-" : "", Math.abs(cents) / 100, Math.abs(cents) % 100);
    }
}
