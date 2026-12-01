package com.splitsmart.app.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** One receipt line and who had it. Parts are relative: 2 and 1 means two thirds and one third. */
public class ReceiptItem {
    private String name;
    private int quantity;
    private long cents;
    private Map<String, Integer> parts = new LinkedHashMap<>();

    public ReceiptItem(String name, int quantity, long cents) {
        this.name = name;
        this.quantity = quantity;
        this.cents = cents;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getQuantity() { return quantity; }
    public long getCents() { return cents; }
    public void setCents(long cents) { this.cents = cents; }
    /** User id to parts. */
    public Map<String, Integer> getParts() { return parts; }
    public void setParts(Map<String, Integer> parts) { this.parts = new LinkedHashMap<>(parts); }
}
