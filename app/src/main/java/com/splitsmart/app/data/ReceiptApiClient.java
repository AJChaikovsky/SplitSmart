package com.splitsmart.app.data;

import com.google.firebase.auth.FirebaseUser;
import com.splitsmart.app.BuildConfig;
import com.splitsmart.app.business.ReceiptReader;
import com.splitsmart.app.model.ReceiptBill;
import com.splitsmart.app.model.User;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Calls the receipt server (see worker/), which holds the Claude API key. */
public class ReceiptApiClient implements ReceiptReader {
    private static volatile ReceiptReader instance;

    public static ReceiptReader getInstance() {
        if (instance == null) {
            synchronized (ReceiptApiClient.class) {
                if (instance == null) instance = new ReceiptApiClient();
            }
        }
        return instance;
    }

    /** Lets UI tests replace the server; null goes back to the real one. */
    public static void setInstance(ReceiptReader reader) {
        instance = reader;
    }

    /** False until receiptApiUrl is set in gradle.properties or local.properties. */
    public static boolean isConfigured() {
        return instance != null || !BuildConfig.RECEIPT_API_URL.isEmpty();
    }

    @Override
    public ReceiptBill read(String groupId, byte[] jpeg) throws Exception {
        String answer = post("/v1/read", groupId, "image/jpeg", jpeg);
        try {
            if (!ReceiptJson.isReceipt(answer)) throw new IOException("That photo doesn't look like a receipt");
            return ReceiptJson.bill(answer);
        } catch (JSONException e) {
            throw new IOException("The receipt could not be read. Try again", e);
        }
    }

    @Override
    public String assign(String groupId, ReceiptBill bill, List<User> members, String speakerId,
                         String statement) throws Exception {
        String request = ReceiptJson.assignRequest(bill, members, speakerId, statement);
        String answer = post("/v1/assign", groupId, "application/json", request.getBytes(StandardCharsets.UTF_8));
        try {
            return ReceiptJson.applyAssignments(answer, bill, members);
        } catch (JSONException e) {
            throw new IOException("The items could not be matched. Try again", e);
        }
    }

    private static String post(String path, String groupId, String type, byte[] body) throws IOException {
        if (BuildConfig.RECEIPT_API_URL.isEmpty()) throw new IOException("Receipt splitting is not set up yet");
        FirebaseUser user = FirebaseAuthManager.getInstance().currentUser();
        if (user == null) throw new IllegalStateException("Not logged in");
        String token = TaskAwaiter.await(user.getIdToken(false)).getToken();

        HttpURLConnection connection = (HttpURLConnection) new URL(BuildConfig.RECEIPT_API_URL + path).openConnection();
        try {
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(130_000); // The server may try Claude twice, 60 seconds each.
            connection.setInstanceFollowRedirects(false); // Never carry the login token elsewhere.
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            connection.setRequestProperty("Content-Type", type);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-Group-Id", groupId);
            int status;
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
            }
            status = connection.getResponseCode();
            String answer = text(status < 400 ? connection.getInputStream() : connection.getErrorStream());
            if (status != 200) throw new IOException(errorMessage(answer));
            return answer;
        } catch (java.net.SocketTimeoutException e) {
            throw new IOException("The receipt reader took too long. Try again", e);
        } catch (java.net.ConnectException | java.net.UnknownHostException e) {
            throw new IOException("Could not reach the receipt reader", e);
        } finally {
            connection.disconnect();
        }
    }

    private static String errorMessage(String answer) {
        try {
            return new JSONObject(answer).getString("error");
        } catch (JSONException e) {
            return "The receipt reader is unavailable";
        }
    }

    private static String text(InputStream stream) throws IOException {
        if (stream == null) return "";
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }
}
