package com.splitsmart.app.business;

import static com.splitsmart.app.business.Preconditions.require;
import static com.splitsmart.app.business.Preconditions.requireFound;
import static com.splitsmart.app.business.Preconditions.requireState;

import com.splitsmart.app.data.ExpenseRepository;
import com.splitsmart.app.data.GroupRepository;
import com.splitsmart.app.data.ReceiptRepository;
import com.splitsmart.app.model.Expense;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.Receipt;

import java.util.ArrayList;
import java.util.List;

/** Receipt images on an expense: its creator adds and deletes them, any group member views them. */
public class ReceiptManager {
    public static final int MAX_RECEIPTS = ReceiptRepository.SLOTS.size();
    /** Base64 grows this by a third, which still fits Firestore's 1 MiB document limit. */
    public static final int MAX_IMAGE_BYTES = 600 * 1024;

    private static volatile ReceiptManager instance;

    private final ReceiptRepository receiptRepository;
    private final ExpenseRepository expenseRepository;
    private final GroupRepository groupRepository;
    private final AccountManager accountManager;

    public ReceiptManager() {
        this(ReceiptRepository.getInstance(), ExpenseRepository.getInstance(), GroupRepository.getInstance(),
                AccountManager.getInstance());
    }

    public ReceiptManager(ReceiptRepository receiptRepository, ExpenseRepository expenseRepository,
                          GroupRepository groupRepository, AccountManager accountManager) {
        this.receiptRepository = receiptRepository;
        this.expenseRepository = expenseRepository;
        this.groupRepository = groupRepository;
        this.accountManager = accountManager;
    }

    public static ReceiptManager getInstance() {
        if (instance == null) {
            synchronized (ReceiptManager.class) {
                if (instance == null) instance = new ReceiptManager();
            }
        }
        return instance;
    }

    public Receipt addReceipt(String expenseId, byte[] jpeg) {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        require(jpeg != null && jpeg.length > 0, "Receipt image is empty");
        require(jpeg.length <= MAX_IMAGE_BYTES, "Receipt image is too large");
        Expense expense = requireCreator(expenseId, uid, "Only the creator can add receipts");
        requireMember(expense, uid);

        List<String> free = new ArrayList<>(ReceiptRepository.SLOTS);
        for (Receipt receipt : receiptRepository.getByExpense(expenseId)) free.remove(receipt.getId());
        require(!free.isEmpty(), "An expense can have at most " + MAX_RECEIPTS + " receipts");

        Receipt receipt = new Receipt();
        receipt.setId(free.get(0));
        receipt.setExpenseId(expenseId);
        receipt.setUploaderId(uid);
        receipt.setImageBytes(jpeg);
        receipt.setCreatedAt(System.currentTimeMillis());
        return receiptRepository.save(receipt);
    }

    public List<Receipt> listReceipts(String expenseId) {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        requireMember(requireFound(expenseRepository.getById(expenseId), "Expense not found"), uid);
        return receiptRepository.getByExpense(expenseId);
    }

    public void deleteReceipt(String expenseId, String receiptId) {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        requireCreator(expenseId, uid, "Only the creator can delete receipts");
        receiptRepository.delete(expenseId, receiptId);
    }

    private Expense requireCreator(String expenseId, String uid, String message) {
        Expense expense = requireFound(expenseRepository.getById(expenseId), "Expense not found");
        require(expense.getCreatorId().equals(uid), message);
        return expense;
    }

    private void requireMember(Expense expense, String uid) {
        Group group = requireFound(groupRepository.getById(expense.getGroupId()), "Group not found");
        require(group.getMemberIds().contains(uid), "You must be a group member to use receipts");
    }
}
