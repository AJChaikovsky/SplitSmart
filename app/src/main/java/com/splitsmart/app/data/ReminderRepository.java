package com.splitsmart.app.data;

import com.splitsmart.app.model.Reminder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ReminderRepository {
    private static volatile ReminderRepository instance;

    private final FirestoreManager firestore;

    public ReminderRepository() {
        this(FirestoreManager.getInstance());
    }

    public ReminderRepository(FirestoreManager firestore) {
        this.firestore = firestore;
    }

    public static ReminderRepository getInstance() {
        if (instance == null) {
            synchronized (ReminderRepository.class) {
                if (instance == null) instance = new ReminderRepository();
            }
        }
        return instance;
    }

    /** Saves the reminder, assigning a new id if it has none, and returns it. */
    public Reminder save(Reminder reminder) {
        if (reminder.getId().trim().isEmpty()) reminder.setId(UUID.randomUUID().toString());
        firestore.setDocument(FirestoreManager.COLLECTION_REMINDERS, reminder.getId(), reminder.toMap());
        return reminder;
    }

    public Reminder getById(String id) {
        Map<String, Object> data = firestore.getDocument(FirestoreManager.COLLECTION_REMINDERS, id);
        return data == null ? null : Reminder.fromMap(data);
    }

    /** Reminders sent to this user, newest first. */
    public List<Reminder> listIncoming(String userId) {
        List<Reminder> reminders = new ArrayList<>();
        for (Map<String, Object> data : firestore.queryEquals(
                FirestoreManager.COLLECTION_REMINDERS, "toUserId", userId)) {
            reminders.add(Reminder.fromMap(data));
        }
        reminders.sort(Comparator.comparingLong(Reminder::getCreatedAt).reversed());
        return reminders;
    }

    /** Changes only the read flag; the security rules reject any other change. */
    public void setRead(String id, boolean read) {
        firestore.updateDocument(FirestoreManager.COLLECTION_REMINDERS, id,
                Collections.singletonMap("read", read));
    }
}
