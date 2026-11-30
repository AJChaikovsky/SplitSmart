package com.splitsmart.app.data;

import com.splitsmart.app.model.Receipt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class ReceiptRepository {
    /** An expense has three fixed receipt ids, so the security rules can enforce the limit. */
    public static final List<String> SLOTS = Collections.unmodifiableList(Arrays.asList("1", "2", "3"));

    private static volatile ReceiptRepository instance;

    private final FirestoreManager firestore;

    public ReceiptRepository() {
        this(FirestoreManager.getInstance());
    }

    public ReceiptRepository(FirestoreManager firestore) {
        this.firestore = firestore;
    }

    public static ReceiptRepository getInstance() {
        if (instance == null) {
            synchronized (ReceiptRepository.class) {
                if (instance == null) instance = new ReceiptRepository();
            }
        }
        return instance;
    }

    public Receipt save(Receipt receipt) {
        firestore.setDocument(FirestoreManager.receiptsOf(receipt.getExpenseId()), receipt.getId(), receipt.toMap());
        return receipt;
    }

    /** An expense's receipts, oldest first. */
    public List<Receipt> getByExpense(String expenseId) {
        List<Receipt> receipts = new ArrayList<>();
        for (Map<String, Object> data : firestore.queryEquals(
                FirestoreManager.receiptsOf(expenseId), "expenseId", expenseId)) {
            receipts.add(Receipt.fromMap(data));
        }
        receipts.sort(Comparator.comparingLong(Receipt::getCreatedAt));
        return receipts;
    }

    public void delete(String expenseId, String receiptId) {
        firestore.deleteDocument(FirestoreManager.receiptsOf(expenseId), receiptId);
    }
}
