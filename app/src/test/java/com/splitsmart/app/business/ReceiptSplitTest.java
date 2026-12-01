package com.splitsmart.app.business;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.splitsmart.app.model.ExpenseShare;
import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.ReceiptItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** White-box tests for receipt split math (WB-46 to WB-51). */
public class ReceiptSplitTest {
    private static final List<String> ALL = Arrays.asList("ann", "bob", "cat");
    private final ReceiptSplitManager splitter = new ReceiptSplitManager();

    private static ReceiptItem item(String name, long cents, String... people) {
        ReceiptItem item = new ReceiptItem(name, 1, cents);
        for (String person : people) item.getParts().put(person, 1);
        return item;
    }

    private static ReceiptBill bill(long total, ReceiptItem... items) {
        ReceiptBill bill = new ReceiptBill();
        bill.getItems().addAll(Arrays.asList(items));
        bill.setTotalCents(total);
        return bill;
    }

    private void check(ReceiptBill bill, long ann, long bob, long cat) {
        Map<String, Long> shares = splitter.computeShares(bill, ALL);
        assertEquals(Arrays.asList(ann, bob, cat), new ArrayList<>(shares.values()));
    }

    private void refused(String message, ReceiptBill bill) {
        Exception e = assertThrows(IllegalArgumentException.class, () -> splitter.computeShares(bill, ALL));
        assertEquals(message, e.getMessage());
    }

    /** WB-46: shared items split evenly; tax and tip follow what each person ordered. */
    @Test
    public void extrasFollowWhatEachPersonOrdered() {
        ReceiptBill bill = bill(4320, item("Pizza", 2000, "ann", "bob"), item("Salad", 1000, "cat"),
                item("Soda", 600, "bob"));
        bill.setTaxCents(360);
        bill.setTipCents(360);
        check(bill, 1200, 1920, 1200);
    }

    /** WB-47: parts weight a shared item, and leftover cents don't depend on tap order. */
    @Test
    public void partsAndLeftoverCents() {
        ReceiptItem beers = item("Beer", 1800);
        beers.getParts().put("bob", 2);
        beers.getParts().put("ann", 1);
        check(bill(1800, beers), 600, 1200, 0);
        check(bill(100, item("Gum", 100, "ann", "bob", "cat")), 34, 33, 33);
        check(bill(100, item("Gum", 100, "cat", "bob", "ann")), 34, 33, 33);
    }

    /** WB-48: discounts lower shares, down to nothing at the boundary, and never below zero. */
    @Test
    public void discountsNeverMakeAShareNegative() {
        ReceiptBill bill = bill(1500, item("A", 1500, "ann"), item("B", 500, "bob"));
        bill.setDiscountCents(500);
        check(bill, 1125, 375, 0);
        ReceiptBill nearlyFree = bill(1, item("A", 99, "ann"), item("B", 1, "bob"));
        nearlyFree.setDiscountCents(99);
        for (long share : splitter.computeShares(nearlyFree, ALL).values()) assertTrue(share >= 0);
    }

    /** WB-49: lines must equal the printed total, one cent either way is refused. */
    @Test
    public void totalMustMatchExactly() {
        check(bill(1000, item("A", 1000, "ann")), 1000, 0, 0);
        refused("The lines add up to $10.00 but the receipt total is $10.01", bill(1001, item("A", 1000, "ann")));
        refused("The lines add up to $10.00 but the receipt total is $9.99", bill(999, item("A", 1000, "ann")));
    }

    /** WB-50: each incomplete or invalid bill is refused with its own message. */
    @Test
    public void invalidBillsAreRefused() {
        refused("Add at least one item", bill(100));
        refused("Enter the receipt total", bill(0, item("A", 0, "ann")));
        refused("Choose who had A", bill(100, item("A", 100)));
        refused("Someone who had A is not in the group", bill(100, item("A", 100, "zed")));
        refused("Amounts can't be negative", bill(100, item("A", -1, "ann")));
        ReceiptBill negativeTip = bill(100, item("A", 100, "ann"));
        negativeTip.setTipCents(-1);
        refused("Amounts can't be negative", negativeTip);
        ReceiptBill onlyTip = bill(100, item("Water", 0));
        onlyTip.setTipCents(100);
        refused("Add at least one item with a price", onlyTip);
        check(bill(100, item("Free water", 0), item("A", 100, "ann")), 100, 0, 0);
    }

    /** WB-51: random bills always add up exactly and pass the app's own Exact split check. */
    @Test
    public void randomBillsAlwaysAddUpExactly() {
        Random random = new Random(7);
        for (int round = 0; round < 2000; round++) {
            ReceiptBill bill = new ReceiptBill();
            for (int i = 0; i <= random.nextInt(8); i++) {
                ReceiptItem item = item("Item", 1 + random.nextInt(5000), ALL.get(random.nextInt(3)));
                for (String id : ALL) if (random.nextBoolean()) item.getParts().put(id, 1 + random.nextInt(4));
                bill.getItems().add(item);
            }
            bill.setTaxCents(random.nextInt(900));
            bill.setTipCents(random.nextInt(900));
            bill.setDiscountCents(random.nextInt((int) bill.itemCents()));
            bill.setTotalCents(bill.computedCents());
            Map<String, Double> exact = new HashMap<>();
            for (Map.Entry<String, Long> share : splitter.computeShares(bill, ALL).entrySet()) {
                assertTrue(share.getValue() >= 0);
                exact.put(share.getKey(), MoneyUtils.fromCents(share.getValue()));
            }
            List<ExpenseShare> shares = new ExactSplitCalculator().calculate(
                    MoneyUtils.fromCents(bill.getTotalCents()), ALL, exact, Collections.emptyMap());
            assertEquals(3, shares.size());
        }
    }
}
