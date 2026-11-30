package com.splitsmart.app.ui;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.splitsmart.app.R;
import com.splitsmart.app.business.AccountManager;
import com.splitsmart.app.business.ExpenseManager;
import com.splitsmart.app.business.ReceiptManager;
import com.splitsmart.app.databinding.ActivityReceiptViewerBinding;
import com.splitsmart.app.model.Receipt;

/** One receipt, full size. The expense creator can also delete it here. */
public class ReceiptViewerActivity extends AppCompatActivity {
    public static final String EXTRA_RECEIPT_ID = "receiptId";

    private ActivityReceiptViewerBinding binding;
    private final ReceiptManager receiptManager = ReceiptManager.getInstance();
    private final ExpenseManager expenseManager = ExpenseManager.getInstance();
    private final AccountManager accountManager = AccountManager.getInstance();
    private String expenseId;
    private String receiptId;

    private static class ReceiptView {
        final Bitmap bitmap;
        final boolean isCreator;

        ReceiptView(Bitmap bitmap, boolean isCreator) {
            this.bitmap = bitmap;
            this.isCreator = isCreator;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityReceiptViewerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.receipt);
        }
        expenseId = getIntent().getStringExtra(CreateExpenseActivity.EXTRA_EXPENSE_ID);
        receiptId = getIntent().getStringExtra(EXTRA_RECEIPT_ID);
        if (expenseId == null || receiptId == null) {
            UiUtils.toast(this, getString(R.string.receipt_not_found));
            finish();
            return;
        }
        binding.btnDeleteReceipt.setOnClickListener(v -> UiUtils.confirm(this,
                getString(R.string.delete_receipt), getString(R.string.delete_receipt_confirm), this::delete));
        load();
    }

    private void load() {
        binding.progress.setVisibility(View.VISIBLE);
        String notFound = getString(R.string.receipt_not_found);
        UiUtils.launchIo(this, () -> {
            boolean isCreator = expenseManager.getExpense(expenseId).getCreatorId()
                    .equals(accountManager.currentUid());
            for (Receipt receipt : receiptManager.listReceipts(expenseId)) {
                if (receipt.getId().equals(receiptId)) {
                    return new ReceiptView(ReceiptImages.decode(receipt.imageBytes(), ReceiptImages.FULL_PX), isCreator);
                }
            }
            throw new IllegalArgumentException(notFound);
        }, view -> {
            binding.progress.setVisibility(View.GONE);
            binding.ivReceipt.setImageBitmap(view.bitmap);
            binding.btnDeleteReceipt.setVisibility(view.isCreator ? View.VISIBLE : View.GONE);
        }, message -> {
            UiUtils.toast(this, message);
            finish();
        });
    }

    private void delete() {
        binding.progress.setVisibility(View.VISIBLE);
        binding.btnDeleteReceipt.setEnabled(false);
        UiUtils.launchIo(this, () -> {
            receiptManager.deleteReceipt(expenseId, receiptId);
            return null;
        }, ignored -> {
            UiUtils.toast(this, "Deleted");
            finish();
        }, message -> {
            binding.progress.setVisibility(View.GONE);
            binding.btnDeleteReceipt.setEnabled(true);
            UiUtils.toast(this, message);
        });
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
