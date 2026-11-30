package com.splitsmart.app.model;

/** A received reminder with the sender's name for the Reminders tab. */
public class IncomingReminder {
    private final Reminder reminder;
    private final String fromName;

    public IncomingReminder(Reminder reminder, String fromName) {
        this.reminder = reminder;
        this.fromName = fromName;
    }

    public Reminder getReminder() { return reminder; }
    public String getFromName() { return fromName; }
}
