package com.splitsmart.app.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.User;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** White-box tests for the receipt server's JSON (WB-52 to WB-54). */
public class ReceiptJsonTest {
    private static final String BILL = "{\"isReceipt\":true,\"merchant\":\"Cafe\",\"taxCents\":1,\"tipCents\":2,"
            + "\"feeCents\":3,\"discountCents\":4,\"totalCents\":1502,\"items\":["
            + "{\"name\":\"Tea\",\"quantity\":2,\"cents\":500},{\"name\":\"Cake\",\"quantity\":1,\"cents\":1000}]}";
    private final List<User> members = Arrays.asList(
            new User("uid-ann", "Ann", "ann@usc.edu", "1000000001"),
            new User("uid-bob", "Bob", "bob@usc.edu", "1000000002"));

    /** WB-52: a bill, with who had what, survives a round trip unchanged. */
    @Test
    public void billRoundTrips() throws Exception {
        ReceiptBill bill = ReceiptJson.bill(BILL);
        assertTrue(ReceiptJson.isReceipt(BILL));
        assertEquals(bill.getTotalCents(), bill.computedCents());
        bill.getItems().get(0).getParts().put("uid-bob", 2);
        ReceiptBill again = ReceiptJson.bill(ReceiptJson.toJson(bill));
        assertEquals("Cafe", again.getMerchant());
        assertEquals(Integer.valueOf(2), again.getItems().get(0).getParts().get("uid-bob"));
        assertEquals(1502, again.computedCents());
        assertThrows(JSONException.class, () -> ReceiptJson.bill("{}"));
    }

    /** WB-53: the request marks the speaker and leaves out user ids and emails. */
    @Test
    public void requestHidesUserIdsAndEmails() throws Exception {
        String request = ReceiptJson.assignRequest(ReceiptJson.bill(BILL), members, "uid-bob", "I had tea");
        assertFalse(request.contains("uid-") || request.contains("@usc.edu"));
        JSONObject json = new JSONObject(request);
        assertTrue(json.getJSONArray("members").getJSONObject(1).getBoolean("isSpeaker"));
        assertFalse(json.getJSONArray("members").getJSONObject(0).getBoolean("isSpeaker"));
    }

    /** WB-54: matches are applied, unmatched items keep their people, and a bad answer changes nothing. */
    @Test
    public void answerIsAppliedAllOrNothing() throws Exception {
        ReceiptBill bill = ReceiptJson.bill(BILL);
        bill.getItems().get(1).getParts().put("uid-ann", 1);
        String good = "{\"unclear\":\"Cake?\",\"assignments\":[{\"item\":\"i0\",\"people\":[{\"member\":\"p1\",\"parts\":2}]}]}";
        assertEquals("Cake?", ReceiptJson.applyAssignments(good, bill, members));
        assertEquals(Integer.valueOf(2), bill.getItems().get(0).getParts().get("uid-bob"));
        assertTrue(bill.getItems().get(1).getParts().containsKey("uid-ann"));
        for (String id : new String[]{"i2", "i-1", "x0", "i", ""}) {
            String bad = "{\"unclear\":\"\",\"assignments\":[{\"item\":\"i1\",\"people\":[{\"member\":\"p1\",\"parts\":1}]},"
                    + "{\"item\":\"" + id + "\",\"people\":[]}]}";
            assertThrows(JSONException.class, () -> ReceiptJson.applyAssignments(bad, bill, members));
        }
        assertTrue(bill.getItems().get(1).getParts().containsKey("uid-ann"));
    }
}
