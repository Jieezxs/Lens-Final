package com.example.lens;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.SetOptions;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

public class FirestoreManager {

    public static final String ROLE_ADMIN = "Admin";
    public static final String ROLE_USER = "User";
    public static final String PH_TIMEZONE = "Asia/Manila";

    private final FirebaseFirestore db;

    public interface OnSaveListener {
        void onSuccess(String documentId);
        void onFailure(Exception e);
    }

    public interface OnHistoryLoadedListener {
        void onLoaded(List<HistoryActivity.HistoryItem> historyItems);
        void onError(Exception e);
    }

    public interface OnDeleteListener {
        void onSuccess();
        void onFailure(Exception e);
    }

    public FirestoreManager() {
        db = FirebaseFirestore.getInstance();
    }

    // Helper method aron ma-format ang bisan unsang Firestore Timestamp ngadto sa Philippine Time
    public static String formatToPhilippineTime(Timestamp ts) {
        if (ts == null) return "Just now";
        SimpleDateFormat sdf = new SimpleDateFormat("MMM dd, yyyy hh:mm a", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone(PH_TIMEZONE));
        return sdf.format(ts.toDate());
    }

    private String getUserDocKey() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return null;
        if (user.getEmail() != null && !user.getEmail().isEmpty()) {
            return user.getEmail().toLowerCase().trim();
        }
        return user.getUid();
    }

    private CollectionReference getUserTranslationsRef(String userKey) {
        return db.collection("account").document(userKey).collection("translations");
    }

    private void ensureUserDocumentInfo(FirebaseUser user, String userKey) {
        if (user == null || userKey == null) return;

        db.collection("account").document(userKey).get()
                .addOnSuccessListener(doc -> {
                    Map<String, Object> userInfo = new HashMap<>();
                    userInfo.put("uid", user.getUid());
                    userInfo.put("email", user.getEmail() != null ? user.getEmail().toLowerCase().trim() : userKey);

                    String existingRole = doc.exists() ? doc.getString("role") : null;
                    if (existingRole == null || existingRole.trim().isEmpty()) {
                        userInfo.put("role", ROLE_USER);
                    }

                    if (!doc.exists() || doc.getTimestamp("createdAt") == null) {
                        userInfo.put("createdAt", FieldValue.serverTimestamp());
                    }

                    db.collection("account").document(userKey)
                            .set(userInfo, SetOptions.merge());
                });
    }

    public void saveScannedText(String text, String sourceLang, OnSaveListener listener) {
        if (text == null || text.trim().isEmpty()) return;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String userKey = getUserDocKey();
        if (user == null || userKey == null) {
            if (listener != null) listener.onFailure(new Exception("User not logged in"));
            return;
        }

        ensureUserDocumentInfo(user, userKey);

        Map<String, Object> record = new HashMap<>();
        record.put("userId", user.getUid());
        record.put("userEmail", user.getEmail() != null ? user.getEmail() : "");
        record.put("originalText", text);
        record.put("translatedText", "");
        record.put("sourceLang", (sourceLang != null && !sourceLang.isEmpty()) ? sourceLang : "Original");
        record.put("targetLang", "");
        record.put("timestamp", FieldValue.serverTimestamp());

        getUserTranslationsRef(userKey)
                .add(record)
                .addOnSuccessListener(doc -> {
                    if (listener != null) listener.onSuccess(doc.getId());
                })
                .addOnFailureListener(e -> {
                    if (listener != null) listener.onFailure(e);
                });
    }

    public void updateTranslation(String documentId, String originalText, String sourceLang, String targetLang, String translatedText, OnSaveListener listener) {
        if (originalText == null || originalText.trim().isEmpty()) return;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String userKey = getUserDocKey();
        if (user == null || userKey == null) {
            if (listener != null) listener.onFailure(new Exception("User not logged in"));
            return;
        }

        ensureUserDocumentInfo(user, userKey);

        Map<String, Object> record = new HashMap<>();
        record.put("userId", user.getUid());
        record.put("userEmail", user.getEmail() != null ? user.getEmail() : "");
        record.put("originalText", originalText);
        record.put("translatedText", translatedText);
        record.put("sourceLang", (sourceLang != null && !sourceLang.isEmpty()) ? sourceLang : "Original");
        record.put("targetLang", (targetLang != null && !targetLang.isEmpty()) ? targetLang : "Translated");
        record.put("timestamp", FieldValue.serverTimestamp());

        if (documentId != null && !documentId.isEmpty()) {
            getUserTranslationsRef(userKey)
                    .document(documentId)
                    .set(record)
                    .addOnSuccessListener(aVoid -> {
                        if (listener != null) listener.onSuccess(documentId);
                    })
                    .addOnFailureListener(e -> {
                        if (listener != null) listener.onFailure(e);
                    });
        } else {
            getUserTranslationsRef(userKey)
                    .add(record)
                    .addOnSuccessListener(doc -> {
                        if (listener != null) listener.onSuccess(doc.getId());
                    })
                    .addOnFailureListener(e -> {
                        if (listener != null) listener.onFailure(e);
                    });
        }
    }

    public ListenerRegistration listenToHistory(OnHistoryLoadedListener listener) {
        String userKey = getUserDocKey();
        if (userKey == null) {
            if (listener != null) listener.onError(new Exception("User not logged in"));
            return null;
        }

        return getUserTranslationsRef(userKey)
                .addSnapshotListener((value, error) -> {
                    if (error != null) {
                        if (listener != null) listener.onError(error);
                        return;
                    }
                    if (value != null && listener != null) {
                        List<DocumentSnapshot> docs = new ArrayList<>(value.getDocuments());
                        Collections.sort(docs, (d1, d2) -> {
                            Timestamp t1 = d1.getTimestamp("timestamp");
                            Timestamp t2 = d2.getTimestamp("timestamp");
                            if (t1 == null && t2 == null) return 0;
                            if (t1 == null) return -1;
                            if (t2 == null) return 1;
                            return t2.compareTo(t1);
                        });

                        List<HistoryActivity.HistoryItem> historyList = new ArrayList<>();
                        for (DocumentSnapshot doc : docs) {
                            Timestamp ts = doc.getTimestamp("timestamp");
                            String formattedTime = formatToPhilippineTime(ts);

                            historyList.add(new HistoryActivity.HistoryItem(
                                    doc.getId(),
                                    doc.getString("originalText"),
                                    doc.getString("translatedText"),
                                    doc.getString("sourceLang"),
                                    doc.getString("targetLang"),
                                    formattedTime
                            ));
                        }
                        listener.onLoaded(historyList);
                    }
                });
    }

    public void deleteHistoryItem(String documentId, OnDeleteListener listener) {
        String userKey = getUserDocKey();
        if (userKey == null || documentId == null || documentId.isEmpty()) return;

        getUserTranslationsRef(userKey)
                .document(documentId)
                .delete()
                .addOnSuccessListener(aVoid -> {
                    if (listener != null) listener.onSuccess();
                })
                .addOnFailureListener(e -> {
                    if (listener != null) listener.onFailure(e);
                });
    }
}