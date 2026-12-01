package com.splitsmart.app.ui;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.splitsmart.app.R;
import com.splitsmart.app.business.ExpenseManager;
import com.splitsmart.app.business.GroupManager;
import com.splitsmart.app.business.ReceiptManager;
import com.splitsmart.app.data.ReceiptApiClient;
import com.splitsmart.app.data.UserRepository;
import com.splitsmart.app.databinding.ActivityCreateExpenseBinding;
import com.splitsmart.app.model.Expense;
import com.splitsmart.app.model.ExpenseCategory;
import com.splitsmart.app.model.ExpenseShare;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.Receipt;
import com.splitsmart.app.model.SplitMethod;
import com.splitsmart.app.model.User;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CreateExpenseActivity extends AppCompatActivity {
    public static final String EXTRA_EXPENSE_ID = "expenseId";
    private static final String STATE_PARTICIPANTS = "participants";
    private static final String STATE_PAYER = "payerId";
    private static final String STATE_SPLIT_VALUES = "splitValues";
    private static final String STATE_DRAFT_RECEIPTS = "draftReceipts";
    private static final String STATE_REMOVED_RECEIPTS = "removedReceipts";
    private static final String STATE_SAVED_EXPENSE_ID = "savedExpenseId";

    private ActivityCreateExpenseBinding binding;
    private final ExpenseManager expenseManager = ExpenseManager.getInstance();
    private final GroupManager groupManager = GroupManager.getInstance();
    private final ReceiptManager receiptManager = ReceiptManager.getInstance();
    private final UserRepository userRepository = UserRepository.getInstance();

    private String groupId;
    private List<User> members = Collections.emptyList();
    private final Map<String, CheckBox> participantChecks = new LinkedHashMap<>();
    private final Map<String, EditText> valueInputs = new LinkedHashMap<>();
    private String editingExpenseId;
    /** Saved form state after a rotation or theme change; null on a fresh open. */
    private Bundle restoredState;
    /** Per-person split values to put back once the inputs are rebuilt. */
    private final Map<String, String> pendingSplitValues = new HashMap<>();
    private SplitMethod valuesMethod;

    /** Picked images not uploaded yet, as compressed files that survive a rotation. */
    private final ArrayList<String> draftReceipts = new ArrayList<>();
    /** Stored receipts to delete when the expense is saved. */
    private final ArrayList<String> removedReceipts = new ArrayList<>();
    private final Map<String, Bitmap> storedReceipts = new LinkedHashMap<>();
    private final Map<String, Bitmap> draftPreviews = new HashMap<>();
    /** False until we know how many receipts the expense already has. */
    private boolean receiptsLoaded;
    private boolean saving;
    private boolean preparingReceipt;
    private final ActivityResultLauncher<PickVisualMediaRequest> receiptPicker =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), this::onReceiptPicked);

    private final ActivityResultLauncher<Intent> receiptSplitter = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    pendingSplit = result.getData();
                    applyReceiptSplit();
                }
            });
    /** A receipt split waiting for the members to load. */
    private Intent pendingSplit;

    /** The saved expense, plus which receipt changes went through and why any did not. */
    private static class SaveResult {
        final String expenseId;
        /** Draft path -> stored receipt id. */
        final Map<String, String> uploaded = new LinkedHashMap<>();
        final List<String> deleted = new ArrayList<>();
        String receiptError;

        SaveResult(String expenseId) {
            this.expenseId = expenseId;
        }
    }

    /** Group members plus the expense being edited (null when creating). */
    private static class FormData {
        final List<User> members;
        final Expense existing;

        FormData(List<User> members, Expense existing) {
            this.members = members;
            this.existing = existing;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityCreateExpenseBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        String extra = getIntent().getStringExtra(HomeActivity.EXTRA_GROUP_ID);
        groupId = extra == null ? "" : extra;
        editingExpenseId = getIntent().getStringExtra(EXTRA_EXPENSE_ID);
        if (savedInstanceState != null) {
            // Set when the expense saved but a receipt didn't: a retry must not create it again.
            String savedId = savedInstanceState.getString(STATE_SAVED_EXPENSE_ID);
            if (savedId != null) editingExpenseId = savedId;
            ArrayList<String> drafts = savedInstanceState.getStringArrayList(STATE_DRAFT_RECEIPTS);
            if (drafts != null) draftReceipts.addAll(drafts);
            ArrayList<String> removed = savedInstanceState.getStringArrayList(STATE_REMOVED_RECEIPTS);
            if (removed != null) removedReceipts.addAll(removed);
        }
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(editingExpenseId == null ? getString(R.string.add_expense) : "Edit Expense");
        }

        // The creation date is generated automatically and can't be changed; edits keep the original date.
        binding.etDate.setText(UiUtils.todayIso());
        binding.etDate.setFocusable(false);
        binding.etDate.setFocusableInTouchMode(false);
        binding.etDate.setClickable(false);
        binding.etDate.setCursorVisible(false);
        binding.etDate.setLongClickable(false);
        binding.etDate.setInputType(InputType.TYPE_NULL);

        binding.spCategory.setAdapter(UiUtils.choiceAdapter(this, enumNames(ExpenseCategory.values())));
        binding.spCategory.setSelection(ExpenseCategory.OTHER.ordinal());

        binding.spSplitMethod.setAdapter(UiUtils.choiceAdapter(this, enumNames(SplitMethod.values())));

        UiUtils.onItemSelected(binding.spSplitMethod, position -> {
            rebuildSplitValueInputs();
            updateSharePreview();
        });
        UiUtils.onItemSelected(binding.spPayer, position -> {
            lockPayerAsParticipant();
            rebuildSplitValueInputs();
            updateSharePreview();
        });
        binding.etAmount.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) { updateSharePreview(); }
        });

        binding.btnSave.setOnClickListener(v -> save());
        binding.btnAddReceipt.setOnClickListener(v -> pickReceipt());
        binding.btnSplitReceipt.setVisibility(ReceiptApiClient.isConfigured() ? View.VISIBLE : View.GONE);
        binding.btnSplitReceipt.setOnClickListener(v -> chooseReceiptToSplit());
        restoredState = savedInstanceState;
        if (restoredState != null) {
            Bundle values = restoredState.getBundle(STATE_SPLIT_VALUES);
            if (values != null) {
                for (String uid : values.keySet()) pendingSplitValues.put(uid, values.getString(uid));
            }
        }
        loadMembers();
        loadReceipts();
    }

    private static List<String> enumNames(Enum<?>[] values) {
        List<String> names = new ArrayList<>();
        for (Enum<?> value : values) names.add(value.name());
        return names;
    }

    private static String label(User user) {
        return user.getName() + " (" + user.getEmail() + ")";
    }

    private void loadMembers() {
        if (groupId.trim().isEmpty()) {
            UiUtils.toast(this, "Missing group");
            finish();
            return;
        }
        binding.progress.setVisibility(View.VISIBLE);
        String expenseId = editingExpenseId;
        UiUtils.launchIo(this, () -> {
            Group group = groupManager.getGroup(groupId);
            List<User> users = new ArrayList<>();
            for (String uid : group.getMemberIds()) {
                User user = userRepository.getById(uid);
                if (user != null) users.add(user);
            }
            Expense existing = expenseId == null ? null : expenseManager.getExpense(expenseId);
            return new FormData(users, existing);
        }, data -> {
            binding.progress.setVisibility(View.GONE);
            members = data.members;
            Expense existing = data.existing;
            List<String> labels = new ArrayList<>();
            for (User user : members) labels.add(label(user));
            binding.spPayer.setAdapter(UiUtils.choiceAdapter(this, labels));
            binding.llParticipants.removeAllViews();
            participantChecks.clear();
            List<String> restoredParticipants = restoredState != null
                    ? restoredState.getStringArrayList(STATE_PARTICIPANTS) : null;
            for (User user : members) {
                MaterialCheckBox checkBox = new MaterialCheckBox(this);
                checkBox.setText(label(user));
                if (restoredParticipants != null) {
                    checkBox.setChecked(restoredParticipants.contains(user.getUid()));
                } else {
                    checkBox.setChecked(existing == null || existing.getParticipantIds().contains(user.getUid()));
                }
                checkBox.setOnCheckedChangeListener((button, checked) -> {
                    String payerId = currentPayerId();
                    if (payerId != null && user.getUid().equals(payerId) && !checked) {
                        // Payer cannot be deselected.
                        button.setChecked(true);
                        UiUtils.toast(this, "Payer must remain a participant");
                        return;
                    }
                    rebuildSplitValueInputs();
                    updateSharePreview();
                });
                participantChecks.put(user.getUid(), checkBox);
                binding.llParticipants.addView(checkBox);
            }
            // Text fields and the category/split spinners restore themselves after a rotation;
            // only fill them from the saved expense on a fresh open.
            if (existing != null && restoredState == null) {
                binding.etTitle.setText(existing.getTitle());
                binding.etAmount.setText(String.valueOf(existing.getAmount()));
                binding.etDate.setText(existing.getDate());
                binding.etNote.setText(existing.getNote());
                binding.spCategory.setSelection(existing.categoryEnum().ordinal());
                binding.spSplitMethod.setSelection(existing.splitMethodEnum().ordinal());
            }
            String payerId = restoredState != null ? restoredState.getString(STATE_PAYER)
                    : existing != null ? existing.getPayerId() : null;
            for (int i = 0; i < members.size(); i++) {
                if (members.get(i).getUid().equals(payerId)) {
                    binding.spPayer.setSelection(i);
                    break;
                }
            }
            lockPayerAsParticipant();
            rebuildSplitValueInputs();
            updateSharePreview();
            applyReceiptSplit();
        }, message -> {
            binding.progress.setVisibility(View.GONE);
            UiUtils.toast(this, message);
        });
    }


    private String currentPayerId() {
        int position = binding.spPayer.getSelectedItemPosition();
        if (members.isEmpty() || position < 0) return null;
        return members.get(position).getUid();
    }

    private void lockPayerAsParticipant() {
        String payerId = currentPayerId();
        if (payerId == null) return;
        CheckBox payerCheck = participantChecks.get(payerId);
        if (payerCheck != null) {
            payerCheck.setChecked(true);
            payerCheck.setEnabled(false);
        }
        for (Map.Entry<String, CheckBox> entry : participantChecks.entrySet()) {
            if (!entry.getKey().equals(payerId)) entry.getValue().setEnabled(true);
        }
    }

    private List<String> selectedParticipants() {
        String payerId = currentPayerId();
        List<String> selected = new ArrayList<>();
        for (Map.Entry<String, CheckBox> entry : participantChecks.entrySet()) {
            if (entry.getValue().isChecked()) selected.add(entry.getKey());
        }
        if (payerId != null && !selected.contains(payerId)) selected.add(0, payerId);
        return selected;
    }

    private SplitMethod selectedMethod() {
        int position = binding.spSplitMethod.getSelectedItemPosition();
        return position < 0 ? null : SplitMethod.values()[position];
    }

    private User memberById(String uid) {
        for (User user : members) {
            if (user.getUid().equals(uid)) return user;
        }
        return null;
    }

    private String nameOf(String uid) {
        User user = memberById(uid);
        return user != null ? user.getName() : uid;
    }

    private void rebuildSplitValueInputs() {
        SplitMethod method = selectedMethod();
        // Keep what was typed when only the participants change (not when the split method changes).
        Map<String, String> keep = new HashMap<>();
        if (method == valuesMethod) {
            for (Map.Entry<String, EditText> entry : valueInputs.entrySet()) {
                keep.put(entry.getKey(), UiUtils.text(entry.getValue()));
            }
        }
        keep.putAll(pendingSplitValues);
        binding.llSplitValues.removeAllViews();
        valueInputs.clear();
        valuesMethod = method;
        if (method == null) return;
        if (method == SplitMethod.EQUAL) {
            updateSharePreview();
            return;
        }

        TextView label = new TextView(this);
        label.setText(method == SplitMethod.EXACT ? "Exact amounts" : "Percentages");
        label.setTextAppearance(R.style.TextAppearance_SplitSmart_Section);
        label.setPadding(0, UiUtils.dp(this, 16), 0, UiUtils.dp(this, 8));
        binding.llSplitValues.addView(label);

        for (String uid : selectedParticipants()) {
            User user = memberById(uid);
            if (user == null) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, UiUtils.dp(this, 4), 0, UiUtils.dp(this, 4));

            TextView name = new TextView(this);
            name.setText(user.getName());
            name.setTextAppearance(R.style.TextAppearance_SplitSmart_Body);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            EditText input = new EditText(this);
            input.setBackgroundResource(R.drawable.background_card);
            int padding = UiUtils.dp(this, 12);
            input.setPadding(padding, padding, padding, padding);
            input.setMinHeight(UiUtils.dp(this, 48));
            input.setTextSize(14f);
            input.setHint(method == SplitMethod.EXACT ? "0.00" : "%");
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            input.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (keep.containsKey(uid)) input.setText(keep.get(uid));
            input.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable s) { updateSharePreview(); }
            });

            valueInputs.put(uid, input);
            row.addView(name);
            row.addView(input);
            binding.llSplitValues.addView(row);
        }
        if (!valueInputs.isEmpty()) pendingSplitValues.clear();
        updateSharePreview();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (participantChecks.isEmpty()) {
            // Members haven't loaded yet: carry the previous saved state forward.
            if (restoredState != null) {
                outState.putStringArrayList(STATE_PARTICIPANTS, restoredState.getStringArrayList(STATE_PARTICIPANTS));
                outState.putString(STATE_PAYER, restoredState.getString(STATE_PAYER));
            }
        } else {
            ArrayList<String> participants = new ArrayList<>();
            for (Map.Entry<String, CheckBox> entry : participantChecks.entrySet()) {
                if (entry.getValue().isChecked()) participants.add(entry.getKey());
            }
            outState.putStringArrayList(STATE_PARTICIPANTS, participants);
            outState.putString(STATE_PAYER, currentPayerId());
        }
        Bundle values = new Bundle();
        for (Map.Entry<String, String> entry : pendingSplitValues.entrySet()) values.putString(entry.getKey(), entry.getValue());
        for (Map.Entry<String, EditText> entry : valueInputs.entrySet()) {
            values.putString(entry.getKey(), UiUtils.text(entry.getValue()));
        }
        outState.putBundle(STATE_SPLIT_VALUES, values);
        outState.putStringArrayList(STATE_DRAFT_RECEIPTS, draftReceipts);
        outState.putStringArrayList(STATE_REMOVED_RECEIPTS, removedReceipts);
        outState.putString(STATE_SAVED_EXPENSE_ID, editingExpenseId);
    }

    /** Stored receipts (when editing) and previews of any drafts restored after a rotation. */
    private void loadReceipts() {
        String id = editingExpenseId;
        List<String> paths = new ArrayList<>(draftReceipts);
        updateReceiptButton();
        UiUtils.launchIo(this, () -> {
            Map<String, Bitmap> previews = new HashMap<>();
            for (String path : paths) {
                File file = new File(path);
                // The system may clear the cache while the app is in the background.
                if (file.exists()) {
                    previews.put(path, ReceiptImages.decode(Files.readAllBytes(file.toPath()), ReceiptImages.THUMBNAIL_PX));
                }
            }
            return previews;
        }, previews -> {
            draftPreviews.putAll(previews);
            for (String path : paths) {
                if (!previews.containsKey(path)) draftReceipts.remove(path);
            }
            showReceipts();
        });
        if (id == null) {
            receiptsLoaded = true;
            updateReceiptButton();
            return;
        }
        UiUtils.launchIo(this, () -> {
            Map<String, Bitmap> thumbnails = new LinkedHashMap<>();
            for (Receipt receipt : receiptManager.listReceipts(id)) {
                thumbnails.put(receipt.getId(), ReceiptImages.decode(receipt.imageBytes(), ReceiptImages.THUMBNAIL_PX));
            }
            return thumbnails;
        }, thumbnails -> {
            storedReceipts.putAll(thumbnails);
            receiptsLoaded = true;
            showReceipts();
        });
    }

    private int receiptCount() {
        int count = draftReceipts.size();
        for (String id : storedReceipts.keySet()) {
            if (!removedReceipts.contains(id)) count++;
        }
        return count;
    }

    private void updateReceiptButton() {
        binding.btnAddReceipt.setEnabled(receiptsLoaded && !saving && !preparingReceipt
                && receiptCount() < ReceiptManager.MAX_RECEIPTS);
        binding.btnSave.setEnabled(!saving && !preparingReceipt);
        binding.btnSplitReceipt.setEnabled(!saving && !preparingReceipt && receiptCount() > 0);
    }

    private void chooseReceiptToSplit() {
        List<Intent> choices = new ArrayList<>();
        for (String id : storedReceipts.keySet()) {
            if (removedReceipts.contains(id)) continue;
            choices.add(new Intent(this, ReceiptSplitActivity.class)
                    .putExtra(EXTRA_EXPENSE_ID, editingExpenseId)
                    .putExtra(ReceiptSplitActivity.EXTRA_RECEIPT_ID, id));
        }
        for (String path : draftReceipts) {
            choices.add(new Intent(this, ReceiptSplitActivity.class)
                    .putExtra(ReceiptSplitActivity.EXTRA_IMAGE_PATH, path));
        }
        for (Intent choice : choices) choice.putExtra(HomeActivity.EXTRA_GROUP_ID, groupId);
        if (choices.size() == 1) {
            receiptSplitter.launch(choices.get(0));
            return;
        }
        String[] labels = new String[choices.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(R.string.receipt_number, i + 1);
        new AlertDialog.Builder(this)
                .setTitle(R.string.choose_receipt)
                .setItems(labels, (dialog, which) -> receiptSplitter.launch(choices.get(which)))
                .show();
    }

    /** Fills the form as an Exact split. The user still reviews and saves it. */
    private void applyReceiptSplit() {
        if (pendingSplit == null || members.isEmpty()) return;
        List<String> ids = pendingSplit.getStringArrayListExtra(ReceiptSplitActivity.RESULT_USERS);
        long[] cents = pendingSplit.getLongArrayExtra(ReceiptSplitActivity.RESULT_CENTS);
        long total = pendingSplit.getLongExtra(ReceiptSplitActivity.RESULT_TOTAL, 0);
        String merchant = pendingSplit.getStringExtra(ReceiptSplitActivity.RESULT_MERCHANT);
        pendingSplit = null;
        if (ids == null || cents == null || ids.size() != cents.length) return;

        if (UiUtils.text(binding.etTitle).trim().isEmpty() && merchant != null) binding.etTitle.setText(merchant);
        binding.etAmount.setText(ReceiptSplitActivity.dollars(total));
        String payerId = currentPayerId();
        for (Map.Entry<String, CheckBox> entry : participantChecks.entrySet()) {
            entry.getValue().setChecked(ids.contains(entry.getKey()) || entry.getKey().equals(payerId));
        }
        // After the checkboxes, which rebuild the inputs and would use these up too early.
        pendingSplitValues.clear();
        for (String id : participantChecks.keySet()) {
            int index = ids.indexOf(id);
            pendingSplitValues.put(id, ReceiptSplitActivity.dollars(index < 0 ? 0 : cents[index]));
        }
        binding.spSplitMethod.setSelection(SplitMethod.EXACT.ordinal());
        rebuildSplitValueInputs();
        updateSharePreview();
        UiUtils.toast(this, getString(selectedParticipants().size() < 2
                ? R.string.split_needs_two : R.string.split_filled));
    }

    private void pickReceipt() {
        receiptPicker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    private void onReceiptPicked(Uri uri) {
        if (uri == null) return;
        if (receiptCount() >= ReceiptManager.MAX_RECEIPTS) {
            UiUtils.toast(this, getString(R.string.receipt_limit, ReceiptManager.MAX_RECEIPTS));
            return;
        }
        File folder = new File(getCacheDir(), "receipt-drafts");
        File file = new File(folder, UUID.randomUUID() + ".jpg");
        preparingReceipt = true;
        updateReceiptButton();
        binding.progress.setVisibility(View.VISIBLE);
        UiUtils.launchIo(this, () -> {
            byte[] image = ReceiptImages.compress(getContentResolver(), uri);
            Files.createDirectories(folder.toPath());
            Files.write(file.toPath(), image);
            return ReceiptImages.decode(image, ReceiptImages.THUMBNAIL_PX);
        }, preview -> {
            preparingReceipt = false;
            binding.progress.setVisibility(View.GONE);
            draftReceipts.add(file.getPath());
            draftPreviews.put(file.getPath(), preview);
            showReceipts();
        }, message -> {
            preparingReceipt = false;
            binding.progress.setVisibility(View.GONE);
            updateReceiptButton();
            UiUtils.toast(this, message);
        });
    }

    /** Rebuilds the thumbnail row. Tapping one offers to remove it. */
    private void showReceipts() {
        binding.llReceipts.removeAllViews();
        for (Map.Entry<String, Bitmap> entry : storedReceipts.entrySet()) {
            if (removedReceipts.contains(entry.getKey())) continue;
            addReceiptThumbnail(entry.getValue(), () -> removedReceipts.add(entry.getKey()));
        }
        for (String path : draftReceipts) {
            addReceiptThumbnail(draftPreviews.get(path), () -> {
                draftReceipts.remove(path);
                new File(path).delete();
            });
        }
        updateReceiptButton();
    }

    private void addReceiptThumbnail(Bitmap bitmap, Runnable remove) {
        ImageView view = ReceiptImages.thumbnail(this, bitmap,
                getString(R.string.remove_receipt_number, binding.llReceipts.getChildCount() + 1));
        view.setOnClickListener(v -> {
            if (saving) return;
            UiUtils.confirm(this, getString(R.string.remove_receipt),
                    getString(R.string.remove_receipt_confirm), () -> {
                        remove.run();
                        showReceipts();
                    });
        });
        binding.llReceipts.addView(view);
    }

    /** Applies receipt changes after the expense is saved, stopping at the first failure. */
    private SaveResult saveReceipts(String expenseId, List<String> removed, List<String> drafts) {
        SaveResult result = new SaveResult(expenseId);
        try {
            for (String id : removed) {
                receiptManager.deleteReceipt(expenseId, id);
                result.deleted.add(id);
            }
            for (String path : drafts) {
                Receipt receipt = receiptManager.addReceipt(expenseId,
                        Files.readAllBytes(new File(path).toPath()));
                result.uploaded.put(path, receipt.getId());
            }
        } catch (Exception e) {
            result.receiptError = e.getMessage() != null ? e.getMessage() : e.toString();
        }
        return result;
    }

    private void setSaving(boolean value) {
        saving = value;
        // A rotation would drop the result, and saving again would add a second expense.
        setRequestedOrientation(value ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        binding.progress.setVisibility(value ? View.VISIBLE : View.GONE);
        updateReceiptButton();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && !saving) {
            for (String path : draftReceipts) new File(path).delete();
        }
        super.onDestroy();
    }

    /** Reads the per-person inputs as a userId -> value map (blank or invalid counts as 0). */
    private Map<String, Double> inputValues() {
        Map<String, Double> values = new HashMap<>();
        for (Map.Entry<String, EditText> entry : valueInputs.entrySet()) {
            Double value = UiUtils.parseDouble(UiUtils.text(entry.getValue()));
            values.put(entry.getKey(), value != null ? value : 0.0);
        }
        return values;
    }

    private Map<String, Double> exactAmounts(SplitMethod method) {
        return method == SplitMethod.EXACT ? inputValues() : Collections.emptyMap();
    }

    private Map<String, Double> percentages(SplitMethod method) {
        return method == SplitMethod.PERCENTAGE ? inputValues() : Collections.emptyMap();
    }

    private List<ExpenseShare> computePreviewShares() {
        Double amount = UiUtils.parseDouble(UiUtils.text(binding.etAmount));
        SplitMethod method = selectedMethod();
        if (amount == null || method == null) return null;
        List<String> participants = selectedParticipants();
        if (participants.size() < 2) return null;
        try {
            return expenseManager.computeShares(amount, participants, method,
                    exactAmounts(method), percentages(method));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void updateSharePreview() {
        List<ExpenseShare> shares = computePreviewShares();
        View existing = binding.getRoot().findViewWithTag("sharePreview");
        if (existing != null) binding.llSplitValues.removeView(existing);
        if (shares == null) return;

        TextView preview = new TextView(this);
        preview.setTag("sharePreview");
        preview.setTextAppearance(R.style.TextAppearance_SplitSmart_Body);
        preview.setBackgroundResource(R.drawable.background_preview);
        int padding = UiUtils.dp(this, 16);
        preview.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = UiUtils.dp(this, 16);
        preview.setLayoutParams(params);

        StringBuilder text = new StringBuilder("Assigned shares:\n");
        for (ExpenseShare share : shares) {
            text.append("• ").append(nameOf(share.getUserId())).append(": ")
                    .append(UiUtils.formatMoney(share.getAmount())).append('\n');
        }
        preview.setText(text.toString());
        binding.llSplitValues.addView(preview);
    }

    private void save() {
        String title = UiUtils.text(binding.etTitle);
        Double amount = UiUtils.parseDouble(UiUtils.text(binding.etAmount));
        if (amount == null) {
            UiUtils.toast(this, "Enter a valid amount");
            return;
        }
        // New expenses get today's date; an edited expense keeps its original creation date.
        String date = editingExpenseId == null ? UiUtils.todayIso() : UiUtils.text(binding.etDate);
        String note = UiUtils.text(binding.etNote);
        ExpenseCategory category = ExpenseCategory.values()[binding.spCategory.getSelectedItemPosition()];
        SplitMethod method = SplitMethod.values()[binding.spSplitMethod.getSelectedItemPosition()];
        List<String> participants = selectedParticipants();
        if (members.isEmpty() || binding.spPayer.getSelectedItemPosition() < 0) {
            UiUtils.toast(this, "No members loaded");
            return;
        }
        String payerId = members.get(binding.spPayer.getSelectedItemPosition()).getUid();
        Map<String, Double> exact = exactAmounts(method);
        Map<String, Double> pct = percentages(method);

        List<ExpenseShare> shares;
        try {
            List<String> memberIds = new ArrayList<>();
            for (User user : members) memberIds.add(user.getUid());
            expenseManager.validateExpenseInput(amount, payerId, participants, memberIds);
            shares = expenseManager.computeShares(amount, participants, method, exact, pct);
        } catch (RuntimeException e) {
            UiUtils.toast(this, e.getMessage() != null ? e.getMessage() : "Invalid split");
            return;
        }

        StringBuilder message = new StringBuilder("Confirm shares (must sum to ")
                .append(UiUtils.formatMoney(amount)).append("):\n\n");
        for (ExpenseShare share : shares) {
            message.append(nameOf(share.getUserId())).append(": ")
                    .append(UiUtils.formatMoney(share.getAmount())).append('\n');
        }

        new AlertDialog.Builder(this)
                .setTitle("Review shares")
                .setMessage(message.toString())
                .setPositiveButton("Save", (dialog, which) ->
                        persist(title, amount, date, category, payerId, participants, method, note, exact, pct))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void persist(String title, double amount, String date, ExpenseCategory category, String payerId,
                         List<String> participants, SplitMethod method, String note,
                         Map<String, Double> exact, Map<String, Double> pct) {
        if (saving) return;
        setSaving(true);
        String id = editingExpenseId;
        List<String> removed = new ArrayList<>(removedReceipts);
        List<String> drafts = new ArrayList<>(draftReceipts);
        UiUtils.launchIo(this, () -> {
            Expense expense = id == null
                    ? expenseManager.createExpense(groupId, title, amount, date, category, payerId, participants,
                    method, note, exact, pct)
                    : expenseManager.editExpense(id, title, amount, category, payerId, participants,
                    method, note, exact, pct);
            return saveReceipts(expense.getId(), removed, drafts);
        }, result -> {
            setSaving(false);
            editingExpenseId = result.expenseId;
            removedReceipts.removeAll(result.deleted);
            for (String receiptId : result.deleted) storedReceipts.remove(receiptId);
            for (Map.Entry<String, String> entry : result.uploaded.entrySet()) {
                draftReceipts.remove(entry.getKey());
                new File(entry.getKey()).delete();
                storedReceipts.put(entry.getValue(), draftPreviews.get(entry.getKey()));
            }
            if (result.receiptError == null) {
                UiUtils.toast(this, "Saved");
                finish();
                return;
            }
            showReceipts();
            new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.receipts_not_saved, result.receiptError))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }, message -> {
            setSaving(false);
            UiUtils.toast(this, message);
        });
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
