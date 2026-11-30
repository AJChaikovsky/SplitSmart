package com.splitsmart.app.model;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** A compressed JPEG receipt image attached to one expense. */
public class Receipt {
    private String id = "";
    private String expenseId = "";
    private String uploaderId = "";
    private String imageBase64 = "";
    private long createdAt = 0L;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getExpenseId() { return expenseId; }
    public void setExpenseId(String expenseId) { this.expenseId = expenseId; }
    public String getUploaderId() { return uploaderId; }
    public void setUploaderId(String uploaderId) { this.uploaderId = uploaderId; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    public byte[] imageBytes() {
        return Base64.getDecoder().decode(imageBase64);
    }

    public void setImageBytes(byte[] image) {
        imageBase64 = Base64.getEncoder().encodeToString(image);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("expenseId", expenseId);
        map.put("uploaderId", uploaderId);
        map.put("imageBase64", imageBase64);
        map.put("createdAt", createdAt);
        return map;
    }

    public static Receipt fromMap(Map<String, Object> map) {
        Receipt receipt = new Receipt();
        receipt.id = MapReader.str(map, "id", "");
        receipt.expenseId = MapReader.str(map, "expenseId", "");
        receipt.uploaderId = MapReader.str(map, "uploaderId", "");
        receipt.imageBase64 = MapReader.str(map, "imageBase64", "");
        receipt.createdAt = MapReader.lng(map, "createdAt", 0L);
        return receipt;
    }
}
