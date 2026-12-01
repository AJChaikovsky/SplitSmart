package com.splitsmart.app.ui;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.splitsmart.app.R;
import com.splitsmart.app.business.AccountManager;
import com.splitsmart.app.business.GroupManager;
import com.splitsmart.app.business.ReceiptManager;
import com.splitsmart.app.business.ReceiptSplitManager;
import com.splitsmart.app.data.ReceiptApiClient;
import com.splitsmart.app.data.ReceiptJson;
import com.splitsmart.app.data.UserRepository;
import com.splitsmart.app.databinding.ActivityReceiptSplitBinding;
import com.splitsmart.app.model.Receipt;
import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.ReceiptItem;
import com.splitsmart.app.model.User;

import org.json.JSONException;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads a receipt, matches items to people from a description, and lets the user fix anything
 * before the shares go back to the expense form. Nothing is sent until the user taps a button.
 */
public class ReceiptSplitActivity extends AppCompatActivity {
    public static final String EXTRA_IMAGE_PATH = "imagePath";
    public static final String EXTRA_RECEIPT_ID = "receiptId";
    public static final String RESULT_MERCHANT = "merchant";
    public static final String RESULT_TOTAL = "totalCents";
    public static final String RESULT_USERS = "userIds";
    public static final String RESULT_CENTS = "cents";
    private static final String STATE_BILL = "bill";
    private static final String STATE_UNCLEAR = "unclear";
    private static final long MAX_CENTS = 10_000_000;

    private ActivityReceiptSplitBinding binding;
    private final GroupManager groupManager = GroupManager.getInstance();
    private final ReceiptManager receiptManager = ReceiptManager.getInstance();
    private final ReceiptSplitManager splitManager = new ReceiptSplitManager();
    private final UserRepository userRepository = UserRepository.getInstance();
    private final AccountManager accountManager = AccountManager.getInstance();

    private String groupId;
    private byte[] image;
    private ReceiptBill bill;
    private String unclear = "";
    private final List<User> members = new ArrayList<>();
    private boolean busy;

    private static class Loaded {
        final byte[] image;
        final Bitmap preview;
        final List<User> members;

        Loaded(byte[] image, Bitmap preview, List<User> members) {
            this.image = image;
            this.preview = preview;
            this.members = members;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityReceiptSplitBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.split_from_receipt);
        }
        groupId = getIntent().getStringExtra(HomeActivity.EXTRA_GROUP_ID);
        if (groupId == null) {
            UiUtils.toast(this, getString(R.string.missing_group));
            finish();
            return;
        }
        if (savedInstanceState != null) {
            unclear = savedInstanceState.getString(STATE_UNCLEAR, "");
            String saved = savedInstanceState.getString(STATE_BILL);
            try {
                if (saved != null) bill = ReceiptJson.bill(saved);
            } catch (JSONException e) {
                bill = null; // The photo can be read again.
            }
        }
        binding.btnRead.setOnClickListener(v -> read());
        binding.btnMatch.setOnClickListener(v -> match());
        binding.btnAddItem.setOnClickListener(v -> editItem(new ReceiptItem("", 1, 0), true));
        binding.btnUse.setOnClickListener(v -> use());
        onAmount(binding.etTax, cents -> bill.setTaxCents(cents));
        onAmount(binding.etTip, cents -> bill.setTipCents(cents));
        onAmount(binding.etFees, cents -> bill.setFeeCents(cents));
        onAmount(binding.etDiscount, cents -> bill.setDiscountCents(cents));
        onAmount(binding.etTotal, cents -> bill.setTotalCents(cents));
        load();
    }

    private void load() {
        setBusy(true);
        String path = getIntent().getStringExtra(EXTRA_IMAGE_PATH);
        String expenseId = getIntent().getStringExtra(CreateExpenseActivity.EXTRA_EXPENSE_ID);
        String receiptId = getIntent().getStringExtra(EXTRA_RECEIPT_ID);
        String notFound = getString(R.string.receipt_not_found);
        UiUtils.launchIo(this, () -> {
            byte[] bytes = null;
            if (path != null) {
                bytes = Files.readAllBytes(new File(path).toPath());
            } else if (expenseId != null) {
                for (Receipt receipt : receiptManager.listReceipts(expenseId)) {
                    if (receipt.getId().equals(receiptId)) bytes = receipt.imageBytes();
                }
            }
            if (bytes == null) throw new IllegalArgumentException(notFound);
            List<User> users = new ArrayList<>();
            for (String uid : groupManager.getGroup(groupId).getMemberIds()) {
                User user = userRepository.getById(uid);
                if (user != null) users.add(user);
            }
            return new Loaded(bytes, ReceiptImages.decode(bytes, ReceiptImages.FULL_PX), users);
        }, loaded -> {
            image = loaded.image;
            members.addAll(loaded.members);
            binding.ivReceipt.setImageBitmap(loaded.preview);
            setBusy(false);
            if (bill != null) showBill();
        }, message -> {
            UiUtils.toast(this, message);
            finish();
        });
    }

    private void read() {
        setBusy(true);
        UiUtils.launchIo(this, () -> ReceiptApiClient.getInstance().read(groupId, image), result -> {
            setBusy(false);
            bill = result;
            unclear = "";
            showBill();
        }, this::showError);
    }

    private void match() {
        String statement = UiUtils.text(binding.etStatement).trim();
        if (statement.isEmpty()) {
            UiUtils.toast(this, getString(R.string.who_had_what));
            return;
        }
        if (bill.getItems().isEmpty()) {
            UiUtils.toast(this, "Add at least one item");
            return;
        }
        setBusy(true);
        UiUtils.launchIo(this, () -> ReceiptApiClient.getInstance().assign(groupId, bill, members,
                accountManager.currentUid(), statement), note -> {
            setBusy(false);
            unclear = note;
            showItems();
        }, this::showError);
    }

    private void showError(String message) {
        setBusy(false);
        // A dialog, since these explain what to do next and a toast can cut them off.
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton(android.R.string.ok, null).show();
    }

    private void setBusy(boolean value) {
        busy = value;
        // A rotation would drop an answer that has already been paid for.
        setRequestedOrientation(value ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        binding.progress.setVisibility(value ? View.VISIBLE : View.GONE);
        binding.btnRead.setEnabled(!value && image != null);
        binding.btnMatch.setEnabled(!value);
        binding.btnAddItem.setEnabled(!value);
        if (bill != null) showShares();
    }

    private void showBill() {
        binding.panelReview.setVisibility(View.VISIBLE);
        showAmount(binding.etTax, bill.getTaxCents());
        showAmount(binding.etTip, bill.getTipCents());
        showAmount(binding.etFees, bill.getFeeCents());
        showAmount(binding.etDiscount, bill.getDiscountCents());
        showAmount(binding.etTotal, bill.getTotalCents());
        showItems();
    }

    private void showItems() {
        binding.tvUnclear.setText(unclear);
        binding.tvUnclear.setVisibility(unclear.isEmpty() ? View.GONE : View.VISIBLE);
        binding.llItems.removeAllViews();
        for (ReceiptItem item : bill.getItems()) {
            TextView row = new TextView(this);
            TextViewCompat.setTextAppearance(row, R.style.TextAppearance_SplitSmart_Body);
            row.setBackgroundResource(R.drawable.background_card);
            int padding = UiUtils.dp(this, 14);
            row.setPadding(padding, padding, padding, padding);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = UiUtils.dp(this, 8);
            row.setLayoutParams(params);
            String quantity = item.getQuantity() > 1 ? " ×" + item.getQuantity() : "";
            row.setText(item.getName() + quantity + " · " + ReceiptSplitManager.money(item.getCents())
                    + "\n" + people(item));
            if (item.getParts().isEmpty() && item.getCents() > 0) {
                row.setTextColor(ContextCompat.getColor(this, R.color.error));
            }
            row.setOnClickListener(v -> editItem(item, false));
            binding.llItems.addView(row);
        }
        showShares();
    }

    private String people(ReceiptItem item) {
        boolean even = true;
        for (int parts : item.getParts().values()) even &= parts == item.getParts().values().iterator().next();
        List<String> names = new ArrayList<>();
        for (User member : members) {
            Integer parts = item.getParts().get(member.getUid());
            if (parts != null) names.add(even ? member.getName() : member.getName() + " ×" + parts);
        }
        return names.isEmpty() ? getString(R.string.item_nobody) : String.join(", ", names);
    }

    private Map<String, Long> shares() {
        List<String> ids = new ArrayList<>();
        for (User member : members) ids.add(member.getUid());
        return splitManager.computeShares(bill, ids);
    }

    /** Shows the shares, or what still needs fixing before they can be used. */
    private void showShares() {
        boolean valid = false;
        StringBuilder text = new StringBuilder();
        try {
            for (Map.Entry<String, Long> share : shares().entrySet()) {
                if (share.getValue() == 0) continue;
                if (text.length() > 0) text.append('\n');
                text.append(nameOf(share.getKey())).append(": ").append(ReceiptSplitManager.money(share.getValue()));
            }
            valid = true;
        } catch (IllegalArgumentException e) {
            text.append(e.getMessage());
        }
        binding.tvShares.setText(text);
        binding.tvShares.setTextColor(ContextCompat.getColor(this, valid ? R.color.text_primary : R.color.error));
        binding.btnUse.setEnabled(valid && !busy);
    }

    private String nameOf(String uid) {
        for (User member : members) if (member.getUid().equals(uid)) return member.getName();
        return uid;
    }

    private void editItem(ReceiptItem item, boolean isNew) {
        if (busy) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = UiUtils.dp(this, 20);
        form.setPadding(padding, padding / 2, padding, 0);
        EditText name = new EditText(this);
        name.setHint(R.string.item_name);
        name.setText(item.getName());
        form.addView(name);
        EditText price = new EditText(this);
        price.setHint(R.string.item_price);
        price.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (!isNew) price.setText(dollars(item.getCents()));
        form.addView(price);
        TextView label = new TextView(this);
        label.setText(R.string.who_had_it);
        label.setPadding(0, padding / 2, 0, 0);
        form.addView(label);
        Map<String, CheckBox> checks = new LinkedHashMap<>();
        for (User member : members) {
            MaterialCheckBox check = new MaterialCheckBox(this);
            check.setText(member.getName());
            check.setChecked(item.getParts().containsKey(member.getUid()));
            checks.put(member.getUid(), check);
            form.addView(check);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(isNew ? R.string.add_item : R.string.edit_item)
                .setView(scroll)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(android.R.string.cancel, null);
        if (!isNew) {
            builder.setNeutralButton(R.string.remove_member, (dialog, which) -> {
                bill.getItems().remove(item);
                showItems();
            });
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        // Set here so an invalid entry keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String newName = UiUtils.text(name).trim();
            long cents = cents(UiUtils.text(price));
            if (newName.isEmpty() || cents < 0 || UiUtils.text(price).trim().isEmpty()) {
                UiUtils.toast(this, getString(R.string.item_invalid));
                return;
            }
            Map<String, Integer> parts = new LinkedHashMap<>();
            for (Map.Entry<String, CheckBox> check : checks.entrySet()) {
                if (!check.getValue().isChecked()) continue;
                Integer before = item.getParts().get(check.getKey());
                parts.put(check.getKey(), before != null ? before : 1);
            }
            item.setName(newName);
            item.setCents(cents);
            item.setParts(parts);
            if (isNew) bill.getItems().add(item);
            dialog.dismiss();
            showItems();
        });
    }

    private void use() {
        Map<String, Long> shares;
        try {
            shares = shares();
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        ArrayList<String> ids = new ArrayList<>();
        List<Long> amounts = new ArrayList<>();
        for (Map.Entry<String, Long> share : shares.entrySet()) {
            if (share.getValue() == 0) continue;
            ids.add(share.getKey());
            amounts.add(share.getValue());
        }
        long[] cents = new long[amounts.size()];
        for (int i = 0; i < cents.length; i++) cents[i] = amounts.get(i);
        setResult(RESULT_OK, new Intent()
                .putExtra(RESULT_MERCHANT, bill.getMerchant())
                .putExtra(RESULT_TOTAL, bill.getTotalCents())
                .putStringArrayListExtra(RESULT_USERS, ids)
                .putExtra(RESULT_CENTS, cents));
        finish();
    }

    private void onAmount(EditText input, UiUtils.Callback<Long> change) {
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                // The bill is still being restored while members load.
                if (bill == null || members.isEmpty()) return;
                change.accept(cents(s.toString()));
                showShares();
            }
        });
    }

    private static void showAmount(EditText input, long cents) {
        input.setText(cents < 0 ? "" : dollars(cents));
    }

    static String dollars(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }

    /** Whole cents; blank is 0 and anything invalid is -1, which the split refuses. */
    static long cents(String text) {
        if (text.trim().isEmpty()) return 0;
        try {
            long cents = new BigDecimal(text.trim()).movePointRight(2).longValueExact();
            return cents >= 0 && cents <= MAX_CENTS ? cents : -1;
        } catch (ArithmeticException | NumberFormatException e) {
            return -1;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_UNCLEAR, unclear);
        try {
            if (bill != null) outState.putString(STATE_BILL, ReceiptJson.toJson(bill));
        } catch (JSONException e) {
            // The photo can be read again.
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
