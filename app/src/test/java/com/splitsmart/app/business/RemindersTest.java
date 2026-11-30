package com.splitsmart.app.business;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.splitsmart.app.data.FirestoreManager;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.IncomingReminder;
import com.splitsmart.app.model.Reminder;
import com.splitsmart.app.model.User;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/** White-box tests for payment reminders (WB-35 to WB-39). */
public class RemindersTest {
    private final TestBackend app = new TestBackend();
    private User ann, bob, cat;
    private Group group;

    @Before
    public void setUp() {
        ann = app.user("Ann", "1000000001");
        bob = app.user("Bob", "1000000002");
        cat = app.user("Cat", "1000000003");
        group = app.group("Trip", ann, bob, cat);
    }

    private void refused(String message, String toUserId) {
        Exception e = assertThrows(IllegalArgumentException.class,
                () -> app.reminderManager.sendReminder(group.getId(), toUserId));
        assertEquals(message, e.getMessage());
        assertEquals(0, app.db.count(FirestoreManager.COLLECTION_REMINDERS));
    }

    /** WB-35: the reminder stores sender, recipient, group and the amount owed, and arrives unread. */
    @Test
    public void reminderCarriesSenderAmountAndGroup() {
        app.equalExpense(group, ann, "Dinner", 30.0, ann, ann, bob);
        app.signIn(ann);
        app.reminderManager.sendReminder(group.getId(), bob.getUid());

        app.signIn(bob);
        List<IncomingReminder> received = app.reminderManager.listReceived();
        assertEquals(1, received.size());
        Reminder reminder = received.get(0).getReminder();
        assertEquals("Ann", received.get(0).getFromName());
        assertEquals(15.0, reminder.getAmount(), 0.001);
        assertEquals("Trip", reminder.getGroupName());
        assertFalse(reminder.isRead());
        app.signIn(ann);
        assertTrue("Sender does not receive it", app.reminderManager.listReceived().isEmpty());
    }

    /** WB-36: each case where nothing is owed to the sender is refused. */
    @Test
    public void refusedWhenNothingIsOwedToSender() {
        app.signIn(ann);
        refused("You cannot remind yourself", ann.getUid());
        refused("This person doesn't owe you money in this group", bob.getUid());
        app.equalExpense(group, ann, "Dinner", 30.0, ann, ann, bob);
        app.signIn(bob);
        refused("This person doesn't owe you money in this group", ann.getUid());
    }

    /** WB-37: both people must be members, even when a debt is left over. */
    @Test
    public void refusedWhenEitherPersonIsNotAMember() {
        app.equalExpense(group, ann, "Dinner", 30.0, ann, ann, bob);
        User dan = app.user("Dan", "1000000004");
        app.signIn(dan);
        refused("You must be a group member to send reminders", bob.getUid());
        app.signIn(bob);
        app.groupManager.leaveGroup(group.getId());
        app.signIn(ann);
        refused("This person is no longer in the group", bob.getUid());
    }

    /** WB-38: partial payment lowers the next reminder; full payment blocks it; old ones keep their amount. */
    @Test
    public void amountFollowsSettlements() {
        app.equalExpense(group, ann, "Dinner", 30.0, ann, ann, bob);
        app.signIn(ann);
        Reminder first = app.reminderManager.sendReminder(group.getId(), bob.getUid());
        app.signIn(bob);
        app.settlementManager.createSettlement(group.getId(), bob.getUid(), ann.getUid(), 5.0, TestBackend.TODAY, "");
        app.signIn(ann);
        assertEquals(10.0, app.reminderManager.sendReminder(group.getId(), bob.getUid()).getAmount(), 0.001);
        assertEquals(15.0, app.reminders.getById(first.getId()).getAmount(), 0.001);
        app.signIn(bob);
        app.settlementManager.createSettlement(group.getId(), bob.getUid(), ann.getUid(), 10.0, TestBackend.TODAY, "");
        app.signIn(ann);
        assertThrows(IllegalArgumentException.class,
                () -> app.reminderManager.sendReminder(group.getId(), bob.getUid()));
    }

    /** WB-39: only the recipient toggles read and unread, and nothing else changes. */
    @Test
    public void onlyRecipientMarksReadAndUnread() {
        app.equalExpense(group, ann, "Dinner", 30.0, ann, ann, bob);
        app.signIn(ann);
        String id = app.reminderManager.sendReminder(group.getId(), bob.getUid()).getId();
        assertThrows(IllegalArgumentException.class, () -> app.reminderManager.setRead(id, true));

        app.signIn(bob);
        assertEquals(1, app.reminderManager.countUnread());
        app.reminderManager.setRead(id, true);
        assertEquals(0, app.reminderManager.countUnread());
        assertTrue(app.reminders.getById(id).isRead());
        assertEquals(15.0, app.reminders.getById(id).getAmount(), 0.001);
        app.reminderManager.setRead(id, false);
        assertEquals(1, app.reminderManager.countUnread());
        assertThrows(IllegalArgumentException.class, () -> app.reminderManager.setRead("missing", true));
    }
}
