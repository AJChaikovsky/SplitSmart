package com.splitsmart.app.business;

import static com.splitsmart.app.business.Preconditions.require;
import static com.splitsmart.app.business.Preconditions.requireFound;
import static com.splitsmart.app.business.Preconditions.requireState;

import com.splitsmart.app.data.GroupRepository;
import com.splitsmart.app.data.ReminderRepository;
import com.splitsmart.app.data.UserRepository;
import com.splitsmart.app.model.Group;
import com.splitsmart.app.model.IncomingReminder;
import com.splitsmart.app.model.Reminder;
import com.splitsmart.app.model.User;

import java.util.ArrayList;
import java.util.List;

/** Payment reminders from a member who is owed money to the member who owes it. */
public class ReminderManager {
    private static volatile ReminderManager instance;

    private final ReminderRepository reminderRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final BalanceManager balanceManager;
    private final AccountManager accountManager;

    public ReminderManager() {
        this(ReminderRepository.getInstance(), GroupRepository.getInstance(), UserRepository.getInstance(),
                BalanceManager.getInstance(), AccountManager.getInstance());
    }

    public ReminderManager(ReminderRepository reminderRepository, GroupRepository groupRepository,
                           UserRepository userRepository, BalanceManager balanceManager,
                           AccountManager accountManager) {
        this.reminderRepository = reminderRepository;
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
        this.balanceManager = balanceManager;
        this.accountManager = accountManager;
    }

    public static ReminderManager getInstance() {
        if (instance == null) {
            synchronized (ReminderManager.class) {
                if (instance == null) instance = new ReminderManager();
            }
        }
        return instance;
    }

    /** Reminds {@code toUserId} of what they owe you in this group right now. */
    public Reminder sendReminder(String groupId, String toUserId) {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        require(!toUserId.equals(uid), "You cannot remind yourself");
        Group group = requireFound(groupRepository.getById(groupId), "Group not found");
        require(group.getMemberIds().contains(uid), "You must be a group member to send reminders");
        require(group.getMemberIds().contains(toUserId), "This person is no longer in the group");

        double owed = balanceManager.amountOwed(toUserId, uid, balanceManager.getBalancesForGroup(groupId));
        require(owed > 0, "This person doesn't owe you money in this group");

        Reminder reminder = new Reminder();
        reminder.setGroupId(groupId);
        reminder.setGroupName(group.getName());
        reminder.setFromUserId(uid);
        reminder.setToUserId(toUserId);
        reminder.setAmount(owed);
        reminder.setCreatedAt(System.currentTimeMillis());
        return reminderRepository.save(reminder);
    }

    /** Reminders you have received, newest first. */
    public List<IncomingReminder> listReceived() {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        List<IncomingReminder> result = new ArrayList<>();
        for (Reminder reminder : reminderRepository.listIncoming(uid)) {
            User from = userRepository.getById(reminder.getFromUserId());
            result.add(new IncomingReminder(reminder,
                    from != null ? from.getName() : SummaryManager.shortId(reminder.getFromUserId())));
        }
        return result;
    }

    public int countUnread() {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        int count = 0;
        for (Reminder reminder : reminderRepository.listIncoming(uid)) {
            if (!reminder.isRead()) count++;
        }
        return count;
    }

    public void setRead(String reminderId, boolean read) {
        String uid = requireState(accountManager.currentUid(), "Not logged in");
        Reminder reminder = requireFound(reminderRepository.getById(reminderId), "Reminder not found");
        require(reminder.getToUserId().equals(uid), "Only the recipient can mark this reminder");
        reminderRepository.setRead(reminderId, read);
    }
}
