package com.splitsmart.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.CheckBox;
import android.widget.EditText;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.splitsmart.app.business.GroupManager;
import com.splitsmart.app.business.ReceiptReader;
import com.splitsmart.app.data.ReceiptApiClient;
import com.splitsmart.app.data.UserRepository;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.ReceiptItem;
import com.splitsmart.app.model.User;
import com.splitsmart.app.ui.CreateExpenseActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Black-box tests for Split from receipt (BB-37 to BB-39). The photo picker and the receipt server
 * are replaced, so nothing is sent to Claude, and nothing is saved to Firebase.
 */
@RunWith(AndroidJUnit4.class)
public class ReceiptSplitTest extends EspressoTestBase {
    private String groupId;
    private User first;
    private final FakeReader reader = new FakeReader();

    /** Pizza for two people, plus a salad nobody claimed. */
    private static class FakeReader implements ReceiptReader {
        String error;
        String statement;

        @Override
        public ReceiptBill read(String groupId, byte[] jpeg) throws IOException {
            if (error != null) throw new IOException(error);
            ReceiptBill bill = new ReceiptBill();
            bill.setMerchant("Trojan Pizza");
            bill.getItems().add(new ReceiptItem("Pizza", 1, 2000));
            bill.getItems().add(new ReceiptItem("Salad", 1, 1000));
            bill.setTaxCents(300);
            bill.setTotalCents(3300);
            return bill;
        }

        @Override
        public String assign(String groupId, ReceiptBill bill, List<User> members, String speakerId, String text) {
            statement = text;
            bill.getItems().get(0).getParts().put(members.get(0).getUid(), 1);
            bill.getItems().get(0).getParts().put(members.get(1).getUid(), 1);
            return "Who had the salad?";
        }
    }

    @Before
    public void setUp() throws Exception {
        TestAccount.ensureSignedIn();
        for (Group group : GroupManager.getInstance().listGroupsForCurrentUser()) {
            if (group.getMemberIds().size() >= 2 && groupId == null) {
                groupId = group.getId();
                first = UserRepository.getInstance().getById(group.getMemberIds().get(0));
            }
        }
        assumeTrue("The test account needs a group with two members", groupId != null);
        ReceiptApiClient.setInstance(reader);

        Context context = ApplicationProvider.getApplicationContext();
        File file = new File(context.getCacheDir(), "espresso-receipt.png");
        try (FileOutputStream out = new FileOutputStream(file)) {
            Bitmap.createBitmap(300, 400, Bitmap.Config.RGB_565).compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        intending(anyOf(
                hasAction(MediaStore.ACTION_PICK_IMAGES),
                hasAction(ActivityResultContracts.PickVisualMedia.ACTION_SYSTEM_FALLBACK_PICK_IMAGES),
                hasAction(Intent.ACTION_OPEN_DOCUMENT))).respondWith(new Instrumentation.ActivityResult(
                Activity.RESULT_OK, new Intent().setData(Uri.fromFile(file))));
    }

    @After
    public void restoreReader() {
        ReceiptApiClient.setInstance(null);
    }

    private ActivityScenario<CreateExpenseActivity> openSplit() {
        ActivityScenario<CreateExpenseActivity> scenario =
                ActivityScenario.launch(EspressoGroup.addExpenseIntent(groupId));
        onView(withId(R.id.btnSplitReceipt)).check(matches(not(isEnabled())));
        onView(withId(R.id.btnAddReceipt)).perform(scrollTo(), click());
        onView(withId(R.id.btnSplitReceipt)).perform(scrollTo(), click());
        onView(withId(R.id.btnRead)).perform(scrollTo(), click());
        return scenario;
    }

    private static void match() {
        onView(withId(R.id.etStatement)).perform(scrollTo(), replaceText("We shared the pizza"), closeSoftKeyboard());
        onView(withId(R.id.btnMatch)).perform(scrollTo(), click());
    }

    /**
     * BB-37: read, describe, fix the unclear item by hand, and the form gets an Exact split.
     * Rationale: main use case end to end, including the part Claude could not match.
     */
    @Test
    public void splitFillsTheExpenseForm() {
        try (ActivityScenario<CreateExpenseActivity> ignored = openSplit()) {
            onView(withId(R.id.btnUse)).perform(scrollTo()).check(matches(not(isEnabled())));
            match();
            assertEquals("We shared the pizza", reader.statement);
            onView(withId(R.id.tvUnclear)).perform(scrollTo()).check(matches(withText("Who had the salad?")));
            onView(withId(R.id.tvShares)).check(matches(withText("Choose who had Salad")));

            onView(withText(containsString("Salad · $10.00"))).perform(scrollTo(), click());
            onView(allOf(isAssignableFrom(CheckBox.class), withText(first.getName()))).inRoot(isDialog())
                    .perform(scrollTo(), click());
            onView(withText(R.string.save)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.btnUse)).perform(scrollTo(), click());

            onView(withId(R.id.etTitle)).check(matches(withText("Trojan Pizza")));
            onView(withId(R.id.etAmount)).check(matches(withText("33.00")));
            // Pizza 10 + salad 10 + tax 2 for the first member; pizza 10 + tax 1 for the second.
            onView(allOf(isAssignableFrom(EditText.class), withText("22.00"),
                    isDescendantOfA(withId(R.id.llSplitValues)))).perform(scrollTo()).check(matches(isDisplayed()));
            onView(allOf(isAssignableFrom(EditText.class), withText("11.00"),
                    isDescendantOfA(withId(R.id.llSplitValues)))).perform(scrollTo()).check(matches(isDisplayed()));
        }
    }

    /**
     * BB-38: a total that doesn't match the lines can't be used until it is corrected.
     * Rationale: boundary of one cent.
     */
    @Test
    public void mismatchedTotalIsBlocked() {
        try (ActivityScenario<CreateExpenseActivity> ignored = openSplit()) {
            match();
            onView(withText(containsString("Salad · $10.00"))).perform(scrollTo(), click());
            onView(allOf(isAssignableFrom(CheckBox.class), withText(first.getName()))).inRoot(isDialog())
                    .perform(scrollTo(), click());
            onView(withText(R.string.save)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.etTotal)).perform(scrollTo(), replaceText("33.01"), closeSoftKeyboard());
            onView(withId(R.id.tvShares)).perform(scrollTo())
                    .check(matches(withText("The lines add up to $33.00 but the receipt total is $33.01")));
            onView(withId(R.id.btnUse)).check(matches(not(isEnabled())));
            onView(withId(R.id.etTotal)).perform(scrollTo(), replaceText("33.00"), closeSoftKeyboard());
            onView(withId(R.id.btnUse)).perform(scrollTo()).check(matches(isEnabled()));
        }
    }

    /**
     * BB-39: when the receipt can't be read, the reason is shown and manual entry still works.
     * Rationale: error guessing; the feature depends on an outside service.
     */
    @Test
    public void readFailureIsExplained() {
        reader.error = "The receipt reader is unavailable";
        try (ActivityScenario<CreateExpenseActivity> ignored = openSplit()) {
            onView(withText(reader.error)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.panelReview)).check(matches(withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
            onView(withId(R.id.btnRead)).check(matches(isEnabled()));
            androidx.test.espresso.Espresso.pressBack();
            onView(withId(R.id.btnSave)).perform(scrollTo()).check(matches(isEnabled()));
        }
    }
}
