package com.splitsmart.app.business;

import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.User;

import java.util.List;

/** Reads receipt photos and matches items to people. Calls block and may throw. */
public interface ReceiptReader {
    ReceiptBill read(String groupId, byte[] jpeg) throws Exception;

    /**
     * Fills in who had each item from the description; items it can't match keep their people.
     * Returns a note about anything unclear, or an empty string.
     */
    String assign(String groupId, ReceiptBill bill, List<User> members, String speakerId,
                  String statement) throws Exception;
}
