package com.splitsmart.app.business;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.splitsmart.app.data.FirestoreManager;
import com.splitsmart.app.model.Expense;
import com.splitsmart.app.model.ExpenseCategory;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.Receipt;
import com.splitsmart.app.model.SplitMethod;
import com.splitsmart.app.model.User;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

/** White-box tests for receipts (WB-40 to WB-45). */
public class ReceiptsTest {
    private static final byte[] IMAGE = {(byte) 0xFF, (byte) 0xD8, 0, 7, -1};

    private final TestBackend app = new TestBackend();
    private User ann, bob;
    private Group group;
    private Expense expense;

    @Before
    public void setUp() {
        ann = app.user("Ann", "1000000001");
        bob = app.user("Bob", "1000000002");
        group = app.group("Trip", ann, bob);
        // Bob creates it, so group-owner and expense-creator permissions can be told apart.
        expense = app.equalExpense(group, bob, "Dinner", 30.0, bob, ann, bob);
    }

    private int stored() {
        return app.db.count(FirestoreManager.receiptsOf(expense.getId()));
    }

    /** WB-40: image bytes survive storage, link to the expense, and any member can view them. */
    @Test
    public void membersViewStoredReceipt() {
        app.receiptManager.addReceipt(expense.getId(), IMAGE);
        app.signIn(ann);
        List<Receipt> receipts = app.receiptManager.listReceipts(expense.getId());
        assertEquals(1, receipts.size());
        assertArrayEquals(IMAGE, receipts.get(0).imageBytes());
        assertEquals(expense.getId(), receipts.get(0).getExpenseId());
        assertEquals(bob.getUid(), receipts.get(0).getUploaderId());
    }

    /** WB-41: only the expense creator adds and deletes; outsiders cannot even view. */
    @Test
    public void onlyCreatorChangesAndOnlyMembersView() {
        String id = app.receiptManager.addReceipt(expense.getId(), IMAGE).getId();
        app.signIn(ann);
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.addReceipt(expense.getId(), IMAGE));
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.deleteReceipt(expense.getId(), id));
        app.signIn(app.user("Dan", "1000000004"));
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.listReceipts(expense.getId()));
        app.signIn(bob);
        app.receiptManager.deleteReceipt(expense.getId(), id);
        assertEquals(0, stored());
    }

    /** WB-42: limit boundary; deleting one frees its place without overwriting the others. */
    @Test
    public void threeReceiptLimitAndReuse() {
        for (int i = 0; i < 3; i++) app.receiptManager.addReceipt(expense.getId(), IMAGE);
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.addReceipt(expense.getId(), IMAGE));
        app.receiptManager.deleteReceipt(expense.getId(), "2");
        assertEquals("2", app.receiptManager.addReceipt(expense.getId(), IMAGE).getId());
        assertEquals(3, stored());
    }

    /** WB-43: image size boundaries: empty, exactly the limit, one byte over. */
    @Test
    public void imageSizeBoundaries() {
        assertThrows(IllegalArgumentException.class,
                () -> app.receiptManager.addReceipt(expense.getId(), new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.addReceipt(
                expense.getId(), new byte[ReceiptManager.MAX_IMAGE_BYTES + 1]));
        Receipt largest = app.receiptManager.addReceipt(expense.getId(), new byte[ReceiptManager.MAX_IMAGE_BYTES]);
        assertEquals("Same limit as firestore.rules", 819200,
                ((String) largest.toMap().get("imageBase64")).length());
    }

    /** WB-44: deleting an expense, or its group as the owner, deletes the receipts. */
    @Test
    public void deletingExpenseOrGroupDeletesReceipts() {
        app.receiptManager.addReceipt(expense.getId(), IMAGE);
        app.expenseManager.deleteExpense(expense.getId());
        assertEquals(0, stored());
        assertThrows(IllegalArgumentException.class, () -> app.receiptManager.listReceipts(expense.getId()));

        expense = app.equalExpense(group, bob, "Taxi", 20.0, bob, ann, bob);
        app.receiptManager.addReceipt(expense.getId(), IMAGE);
        app.signIn(ann);
        app.groupManager.deleteGroup(group.getId());
        assertEquals(0, stored());
    }

    /** WB-45: editing the expense keeps its receipts. */
    @Test
    public void editingExpenseKeepsReceipts() {
        app.receiptManager.addReceipt(expense.getId(), IMAGE);
        app.expenseManager.editExpense(expense.getId(), "Lunch", 20.0, ExpenseCategory.FOOD, bob.getUid(),
                TestBackend.ids(ann, bob), SplitMethod.EQUAL, "", Collections.emptyMap(), Collections.emptyMap());
        assertEquals(1, app.receiptManager.listReceipts(expense.getId()).size());
        assertTrue(app.expenseManager.getExpense(expense.getId()).getTitle().equals("Lunch"));
    }
}
