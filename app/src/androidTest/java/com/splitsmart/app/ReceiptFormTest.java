package com.splitsmart.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasChildCount;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.splitsmart.app.business.GroupManager;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.ui.CreateExpenseActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * Black-box tests for receipts on the Add Expense form (BB-32 to BB-34). The photo picker is
 * stubbed to return a generated image. Nothing is saved, so no data is left in Firebase.
 */
@RunWith(AndroidJUnit4.class)
public class ReceiptFormTest extends EspressoTestBase {
    private String groupId;

    @Before
    public void stubPicker() throws Exception {
        TestAccount.ensureSignedIn();
        List<Group> groups = GroupManager.getInstance().listGroupsForCurrentUser();
        assumeTrue("The test account needs a group", !groups.isEmpty());
        groupId = groups.get(0).getId();
        Context context = ApplicationProvider.getApplicationContext();
        File file = new File(context.getCacheDir(), "espresso-receipt.png");
        // Larger than the stored size, so the shrinking code runs too.
        Bitmap bitmap = Bitmap.createBitmap(2400, 3200, Bitmap.Config.RGB_565);
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        Instrumentation.ActivityResult picked = new Instrumentation.ActivityResult(
                Activity.RESULT_OK, new Intent().setData(Uri.fromFile(file)));
        // The picker's action depends on the Android version.
        intending(anyOf(
                hasAction(MediaStore.ACTION_PICK_IMAGES),
                hasAction(ActivityResultContracts.PickVisualMedia.ACTION_SYSTEM_FALLBACK_PICK_IMAGES),
                hasAction(Intent.ACTION_OPEN_DOCUMENT))).respondWith(picked);
    }

    private ActivityScenario<CreateExpenseActivity> launchForm() {
        return ActivityScenario.launch(EspressoGroup.addExpenseIntent(groupId));
    }

    private static void addReceipt() {
        onView(withId(R.id.btnAddReceipt)).perform(scrollTo(), click());
    }

    private static void assertReceipts(int count) {
        onView(withId(R.id.llReceipts)).check(matches(hasChildCount(count)));
    }

    /**
     * BB-32: picked images appear on the form, and Add receipt turns off at three.
     * Rationale: requirement check plus the upper boundary of the receipt limit.
     */
    @Test
    public void pickedReceiptsAppearUpToThree() {
        try (ActivityScenario<CreateExpenseActivity> ignored = launchForm()) {
            assertReceipts(0);
            addReceipt();
            assertReceipts(1);
            addReceipt();
            onView(withId(R.id.btnAddReceipt)).check(matches(isEnabled()));
            addReceipt();
            assertReceipts(3);
            onView(withId(R.id.btnAddReceipt)).check(matches(not(isEnabled())));
        }
    }

    /**
     * BB-33: a picked receipt is removed only after confirming.
     * Rationale: both outcomes of the confirmation (No, then Yes).
     */
    @Test
    public void receiptIsRemovedOnlyAfterConfirming() {
        try (ActivityScenario<CreateExpenseActivity> ignored = launchForm()) {
            addReceipt();
            onView(withContentDescription("Remove receipt 1")).perform(scrollTo(), click());
            onView(withText("No")).inRoot(isDialog()).perform(click());
            assertReceipts(1);
            onView(withContentDescription("Remove receipt 1")).perform(scrollTo(), click());
            onView(withText("Yes")).inRoot(isDialog()).perform(click());
            assertReceipts(0);
        }
    }

    /**
     * BB-34: a picked receipt survives the screen being recreated.
     * Rationale: error guessing; rotation destroys the form before anything is saved.
     */
    @Test
    public void pickedReceiptSurvivesRecreation() {
        try (ActivityScenario<CreateExpenseActivity> scenario = launchForm()) {
            addReceipt();
            assertReceipts(1);
            scenario.recreate();
            assertReceipts(1);
        }
    }
}
