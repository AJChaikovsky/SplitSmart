package com.splitsmart.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.splitsmart.app.business.ReminderManager;
import com.splitsmart.app.model.IncomingReminder;
import com.splitsmart.app.model.Reminder;
import com.splitsmart.app.ui.HomeActivity;

import org.hamcrest.Matcher;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** Black-box tests for the Reminders tab (BB-35 and BB-36). Needs the reminder rules deployed. */
@RunWith(AndroidJUnit4.class)
public class RemindersTabTest extends EspressoTestBase {
    private List<IncomingReminder> received;

    @Before
    public void signInAndRead() {
        TestAccount.ensureSignedIn();
        received = ReminderManager.getInstance().listReceived();
    }

    private static ViewAction clickToggleInFirstRow() {
        return new ViewAction() {
            @Override
            public Matcher<View> getConstraints() {
                return allOf(isDisplayed(), hasDescendant(withId(R.id.btnToggleRead)));
            }

            @Override
            public String getDescription() {
                return "click the read/unread button in the first row";
            }

            @Override
            public void perform(UiController controller, View view) {
                RecyclerView.ViewHolder row = ((RecyclerView) view).findViewHolderForAdapterPosition(0);
                ((ViewGroup) row.itemView).findViewById(R.id.btnToggleRead).performClick();
                controller.loopMainThreadUntilIdle();
            }
        };
    }

    private static boolean isRead(String id) {
        for (IncomingReminder item : ReminderManager.getInstance().listReceived()) {
            if (item.getReminder().getId().equals(id)) return item.getReminder().isRead();
        }
        throw new AssertionError("Reminder disappeared");
    }

    /**
     * BB-35: the tab has no + button and shows the empty message or each reminder's details.
     * Rationale: requirement check; the expected state depends on the test account, read first.
     */
    @Test
    public void tabShowsEmptyStateOrReminderDetails() {
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.nav_reminders)).perform(click());
            onView(withId(R.id.tvHeaderTitle)).check(matches(withText(R.string.your_reminders)));
            onView(withId(R.id.fabCreate)).check(matches(not(isDisplayed())));
            if (received.isEmpty()) {
                onView(withId(R.id.tvEmptyReminders)).check(matches(isDisplayed()));
            } else {
                Reminder first = received.get(0).getReminder();
                String headline = String.format(java.util.Locale.US, "%s reminded you to pay $%.2f",
                        received.get(0).getFromName(), first.getAmount());
                onView(withId(R.id.rvReminders)).check(matches(allOf(
                        hasDescendant(withText(headline)), hasDescendant(withText(first.getGroupName())))));
            }
        }
    }

    /**
     * BB-36: the button flips a reminder between read and unread, and the change is stored.
     * Rationale: state transition in both directions; ends in the state it started.
     */
    @Test
    public void readStateTogglesBothWays() {
        assumeTrue("The test account needs a received reminder", !received.isEmpty());
        Reminder first = received.get(0).getReminder();
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.nav_reminders)).perform(click());
            onView(withId(R.id.rvReminders)).perform(clickToggleInFirstRow());
            onView(withId(R.id.rvReminders)).check(matches(isDisplayed()));
            assertEquals(!first.isRead(), isRead(first.getId()));
            onView(withId(R.id.rvReminders)).perform(clickToggleInFirstRow());
            onView(withId(R.id.rvReminders)).check(matches(isDisplayed()));
            assertEquals(first.isRead(), isRead(first.getId()));
        }
    }
}
