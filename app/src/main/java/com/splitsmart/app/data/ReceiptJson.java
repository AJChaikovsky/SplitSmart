package com.splitsmart.app.data;

import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.ReceiptItem;
import com.splitsmart.app.model.User;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON for the receipt server, and for keeping a bill through a rotation. */
public final class ReceiptJson {
    private ReceiptJson() {
    }

    public static ReceiptBill bill(String text) throws JSONException {
        JSONObject json = new JSONObject(text);
        ReceiptBill bill = new ReceiptBill();
        bill.setMerchant(json.getString("merchant"));
        bill.setTaxCents(json.getLong("taxCents"));
        bill.setTipCents(json.getLong("tipCents"));
        bill.setFeeCents(json.getLong("feeCents"));
        bill.setDiscountCents(json.getLong("discountCents"));
        bill.setTotalCents(json.getLong("totalCents"));
        JSONArray items = json.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject entry = items.getJSONObject(i);
            ReceiptItem item = new ReceiptItem(entry.getString("name"), entry.getInt("quantity"), entry.getLong("cents"));
            JSONObject parts = entry.optJSONObject("parts");
            if (parts != null) {
                for (Iterator<String> ids = parts.keys(); ids.hasNext(); ) {
                    String id = ids.next();
                    item.getParts().put(id, parts.getInt(id));
                }
            }
            bill.getItems().add(item);
        }
        return bill;
    }

    public static boolean isReceipt(String text) throws JSONException {
        return new JSONObject(text).getBoolean("isReceipt");
    }

    public static String toJson(ReceiptBill bill) throws JSONException {
        JSONArray items = new JSONArray();
        for (ReceiptItem item : bill.getItems()) {
            items.put(new JSONObject().put("name", item.getName()).put("quantity", item.getQuantity())
                    .put("cents", item.getCents()).put("parts", new JSONObject(item.getParts())));
        }
        return new JSONObject().put("merchant", bill.getMerchant()).put("taxCents", bill.getTaxCents())
                .put("tipCents", bill.getTipCents()).put("feeCents", bill.getFeeCents())
                .put("discountCents", bill.getDiscountCents()).put("totalCents", bill.getTotalCents())
                .put("items", items).toString();
    }

    /** Names people p1, p2... so real user ids and emails stay in the app. */
    static String assignRequest(ReceiptBill bill, List<User> members, String speakerId, String statement)
            throws JSONException {
        JSONArray items = new JSONArray();
        for (int i = 0; i < bill.getItems().size(); i++) {
            ReceiptItem item = bill.getItems().get(i);
            items.put(new JSONObject().put("id", "i" + i).put("name", item.getName()).put("quantity", item.getQuantity()));
        }
        JSONArray people = new JSONArray();
        for (int i = 0; i < members.size(); i++) {
            User member = members.get(i);
            people.put(new JSONObject().put("id", "p" + i).put("name", member.getName())
                    .put("isSpeaker", member.getUid().equals(speakerId)));
        }
        return new JSONObject().put("statement", statement).put("items", items).put("members", people).toString();
    }

    /** Applies the answer to the bill and returns its note. */
    static String applyAssignments(String text, ReceiptBill bill, List<User> members) throws JSONException {
        JSONObject json = new JSONObject(text);
        JSONArray assignments = json.getJSONArray("assignments");
        Map<Integer, Map<String, Integer>> matched = new LinkedHashMap<>();
        for (int i = 0; i < assignments.length(); i++) {
            JSONObject entry = assignments.getJSONObject(i);
            Map<String, Integer> parts = new LinkedHashMap<>();
            JSONArray people = entry.getJSONArray("people");
            for (int j = 0; j < people.length(); j++) {
                JSONObject person = people.getJSONObject(j);
                int index = index(person.getString("member"), 'p', members.size());
                parts.put(members.get(index).getUid(), person.getInt("parts"));
            }
            matched.put(index(entry.getString("item"), 'i', bill.getItems().size()), parts);
        }
        // Nothing changes unless the whole answer was valid.
        for (Map.Entry<Integer, Map<String, Integer>> entry : matched.entrySet()) {
            bill.getItems().get(entry.getKey()).setParts(entry.getValue());
        }
        return json.getString("unclear");
    }

    private static int index(String id, char prefix, int size) throws JSONException {
        try {
            int index = Integer.parseInt(id.substring(1));
            if (id.charAt(0) == prefix && index >= 0 && index < size) return index;
        } catch (RuntimeException ignored) {
            // Falls through to the same error.
        }
        throw new JSONException("Unknown id " + id);
    }
}
