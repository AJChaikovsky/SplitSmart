package com.splitsmart.app.model;

import java.util.HashMap;
import java.util.Map;

/** A payment reminder. The amount is what the recipient owed when it was sent. */
public class Reminder {
    private String id = "";
    private String groupId = "";
    private String groupName = "";
    private String fromUserId = "";
    private String toUserId = "";
    private double amount = 0.0;
    private long createdAt = 0L;
    private boolean read = false;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public String getFromUserId() { return fromUserId; }
    public void setFromUserId(String fromUserId) { this.fromUserId = fromUserId; }
    public String getToUserId() { return toUserId; }
    public void setToUserId(String toUserId) { this.toUserId = toUserId; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("groupId", groupId);
        map.put("groupName", groupName);
        map.put("fromUserId", fromUserId);
        map.put("toUserId", toUserId);
        map.put("amount", amount);
        map.put("createdAt", createdAt);
        map.put("read", read);
        return map;
    }

    public static Reminder fromMap(Map<String, Object> map) {
        Reminder reminder = new Reminder();
        reminder.id = MapReader.str(map, "id", "");
        reminder.groupId = MapReader.str(map, "groupId", "");
        reminder.groupName = MapReader.str(map, "groupName", "");
        reminder.fromUserId = MapReader.str(map, "fromUserId", "");
        reminder.toUserId = MapReader.str(map, "toUserId", "");
        reminder.amount = MapReader.dbl(map, "amount", 0.0);
        reminder.createdAt = MapReader.lng(map, "createdAt", 0L);
        reminder.read = Boolean.TRUE.equals(map.get("read"));
        return reminder;
    }
}
