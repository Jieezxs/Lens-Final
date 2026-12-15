package com.example.lens;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class UserTranslationsActivity extends AppCompatActivity {

    public static final String EXTRA_USER_DOC_KEY = "extra_user_doc_key";
    public static final String EXTRA_USER_EMAIL = "extra_user_email";

    private FirebaseFirestore db;
    private TextView tvTotalTranslations;
    private TextView tvUserAccountCreated;
    private TranslationAdapter adapter;
    private List<TranslationItem> translationList;
    private ListenerRegistration translationsListener;
    private String userDocKey;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_user_translations);

        db = FirebaseFirestore.getInstance();

        userDocKey = getIntent().getStringExtra(EXTRA_USER_DOC_KEY);
        String userEmail = getIntent().getStringExtra(EXTRA_USER_EMAIL);

        if (userDocKey == null || userDocKey.trim().isEmpty()) {
            Toast.makeText(this, "Invalid user account", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        userDocKey = userDocKey.toLowerCase().trim();

        Button btnBack = findViewById(R.id.btnUserTransBack);
        TextView tvEmail = findViewById(R.id.tvUserTransEmail);
        tvUserAccountCreated = findViewById(R.id.tvUserAccountCreated);
        tvTotalTranslations = findViewById(R.id.tvUserTotalTranslations);
        RecyclerView rvTranslations = findViewById(R.id.rvUserTranslations);

        btnBack.setOnClickListener(v -> finish());
        tvEmail.setText(userEmail != null && !userEmail.isEmpty() ? userEmail : userDocKey);

        rvTranslations.setLayoutManager(new LinearLayoutManager(this));
        translationList = new ArrayList<>();
        adapter = new TranslationAdapter(translationList);
        rvTranslations.setAdapter(adapter);

        loadUserAccountDetails();
        listenToUserTranslations();
    }

    private void loadUserAccountDetails() {
        db.collection("account")
                .document(userDocKey)
                .get()
                .addOnSuccessListener(doc -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (doc.exists()) {
                        Timestamp createdAt = doc.getTimestamp("createdAt");
                        if (createdAt != null) {
                            // Naka-lock na sa Philippine Time (Asia/Manila)
                            tvUserAccountCreated.setText("Account Created: " + FirestoreManager.formatToPhilippineTime(createdAt));
                        } else {
                            tvUserAccountCreated.setText("Account Created: Not recorded");
                        }
                    } else {
                        tvUserAccountCreated.setText("Account Created: Not available");
                    }
                })
                .addOnFailureListener(e -> {
                    if (isFinishing() || isDestroyed()) return;
                    tvUserAccountCreated.setText("Account Created: Error loading");
                });
    }

    private void listenToUserTranslations() {
        translationsListener = db.collection("account")
                .document(userDocKey)
                .collection("translations")
                .addSnapshotListener((value, error) -> {
                    if (error != null) {
                        Toast.makeText(this, "Error loading translations: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (value != null) {
                        List<DocumentSnapshot> docs = new ArrayList<>(value.getDocuments());
                        Collections.sort(docs, (d1, d2) -> {
                            Timestamp t1 = d1.getTimestamp("timestamp");
                            Timestamp t2 = d2.getTimestamp("timestamp");
                            if (t1 == null && t2 == null) return 0;
                            if (t1 == null) return -1;
                            if (t2 == null) return 1;
                            return t2.compareTo(t1);
                        });

                        translationList.clear();
                        for (DocumentSnapshot doc : docs) {
                            String id = doc.getId();
                            String original = doc.getString("originalText");
                            String translated = doc.getString("translatedText");
                            String sourceLang = doc.getString("sourceLang");
                            String targetLang = doc.getString("targetLang");
                            Timestamp ts = doc.getTimestamp("timestamp");

                            // Naka-lock na sa Philippine Time (Asia/Manila)
                            String formattedTime = ts != null
                                    ? FirestoreManager.formatToPhilippineTime(ts)
                                    : "No timestamp";

                            translationList.add(new TranslationItem(id, original, translated, sourceLang, targetLang, formattedTime));
                        }

                        tvTotalTranslations.setText("Total Translations: " + translationList.size());
                        adapter.notifyDataSetChanged();
                    }
                });
    }

    private void deleteTranslation(TranslationItem item) {
        db.collection("account")
                .document(userDocKey)
                .collection("translations")
                .document(item.id)
                .delete()
                .addOnSuccessListener(unused ->
                        Toast.makeText(this, "Translation removed", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e ->
                        Toast.makeText(this, "Failed to remove: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (translationsListener != null) translationsListener.remove();
    }

    static class TranslationItem {
        String id, originalText, translatedText, sourceLang, targetLang, formattedTime;

        TranslationItem(String id, String originalText, String translatedText, String sourceLang, String targetLang, String formattedTime) {
            this.id = id;
            this.originalText = originalText != null ? originalText.trim() : "";
            this.translatedText = translatedText != null ? translatedText.trim() : "";
            this.sourceLang = (sourceLang != null && !sourceLang.trim().isEmpty()) ? sourceLang.trim() : "Source";
            this.targetLang = (targetLang != null && !targetLang.trim().isEmpty()) ? targetLang.trim() : "Target";
            this.formattedTime = formattedTime;
        }
    }

    class TranslationAdapter extends RecyclerView.Adapter<TranslationAdapter.ViewHolder> {
        private final List<TranslationItem> items;

        TranslationAdapter(List<TranslationItem> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_admin_translation, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            TranslationItem item = items.get(position);
            String cleanText = item.originalText.isEmpty() ? "(None)" : item.originalText;
            String cleanTranslated = item.translatedText.isEmpty() ? "(None)" : item.translatedText;

            holder.tvLang.setText(item.sourceLang + " -> " + item.targetLang);
            holder.tvTimestamp.setText(item.formattedTime);
            holder.tvText.setText("Text: " + cleanText);
            holder.tvTranslated.setText("Translated: " + cleanTranslated);

            holder.btnRemove.setOnClickListener(v ->
                    new AlertDialog.Builder(UserTranslationsActivity.this)
                            .setTitle("Remove Translation")
                            .setMessage("Remove this translation record?")
                            .setPositiveButton("Remove", (dialog, which) -> deleteTranslation(item))
                            .setNegativeButton("Cancel", null)
                            .show());
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvLang, tvTimestamp, tvText, tvTranslated;
            Button btnRemove;

            ViewHolder(View itemView) {
                super(itemView);
                tvLang = itemView.findViewById(R.id.tvItemLang);
                tvTimestamp = itemView.findViewById(R.id.tvItemTimestamp);
                tvText = itemView.findViewById(R.id.tvItemText);
                tvTranslated = itemView.findViewById(R.id.tvItemTranslated);
                btnRemove = itemView.findViewById(R.id.btnRemoveTranslation);
            }
        }
    }
}