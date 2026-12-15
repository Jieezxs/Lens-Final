package com.example.lens;

import android.content.Intent;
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
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AdminDashboardActivity extends AppCompatActivity {

    private static final String ROLE_ADMIN = "Admin";
    private static final String ROLE_USER = "User";

    private FirebaseFirestore db;
    private TextView tvTotalUsers;
    private UserAdapter adapter;
    private List<UserItem> userList;
    private ListenerRegistration usersListener;
    private String currentAdminEmail;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_dashboard);

        db = FirebaseFirestore.getInstance();
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        currentAdminEmail = (currentUser != null && currentUser.getEmail() != null)
                ? currentUser.getEmail().toLowerCase().trim() : "";

        tvTotalUsers = findViewById(R.id.tvTotalUsers);
        Button btnAdminBack = findViewById(R.id.btnAdminBack);
        RecyclerView rvAdminUsers = findViewById(R.id.rvAdminUsers);

        btnAdminBack.setOnClickListener(v -> finish());

        rvAdminUsers.setLayoutManager(new LinearLayoutManager(this));
        userList = new ArrayList<>();
        adapter = new UserAdapter(userList);
        rvAdminUsers.setAdapter(adapter);

        listenToUsers();
    }

    private void listenToUsers() {
        usersListener = db.collection("account")
                .addSnapshotListener((value, error) -> {
                    if (error != null) {
                        Toast.makeText(this, "Error loading users: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (value != null) {
                        userList.clear();
                        for (DocumentSnapshot doc : value.getDocuments()) {
                            Boolean isDeleted = doc.getBoolean("isDeleted");
                            if (Boolean.TRUE.equals(isDeleted)) {
                                continue;
                            }

                            String docKey = doc.getId().toLowerCase().trim();
                            String email = doc.getString("email");
                            if (email == null || email.isEmpty()) email = docKey;
                            String role = doc.getString("role");

                            // Kuhaon ang createdAt timestamp ug i-format sa Philippine Time
                            Timestamp createdAtTs = doc.getTimestamp("createdAt");
                            String joinedPhTime = createdAtTs != null
                                    ? FirestoreManager.formatToPhilippineTime(createdAtTs)
                                    : "Unknown";

                            userList.add(new UserItem(docKey, email, role, joinedPhTime));
                        }
                        tvTotalUsers.setText(String.valueOf(userList.size()));
                        adapter.notifyDataSetChanged();
                    }
                });
    }

    private void updateUserRole(String docKey, String newRole) {
        String normalizedKey = docKey.toLowerCase().trim();
        Map<String, Object> updates = new HashMap<>();
        updates.put("role", newRole);
        updates.put("updatedAt", FieldValue.serverTimestamp()); // Tamper-proof server time

        db.collection("account").document(normalizedKey)
                .set(updates, SetOptions.merge())
                .addOnSuccessListener(unused ->
                        Toast.makeText(this, "Role updated to " + newRole, Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e ->
                        Toast.makeText(this, "Failed to update role: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    private void deleteUserRecord(String docKey) {
        String normalizedKey = docKey.toLowerCase().trim();
        db.collection("account").document(normalizedKey).collection("translations").get()
                .addOnCompleteListener(task -> {
                    WriteBatch batch = db.batch();
                    if (task.isSuccessful() && task.getResult() != null) {
                        for (DocumentSnapshot doc : task.getResult()) {
                            batch.delete(doc.getReference());
                        }
                    }

                    Map<String, Object> deleteFlag = new HashMap<>();
                    deleteFlag.put("isDeleted", true);
                    deleteFlag.put("role", ROLE_USER);
                    deleteFlag.put("deletedAt", FieldValue.serverTimestamp()); // Tamper-proof server time
                    batch.set(db.collection("account").document(normalizedKey), deleteFlag, SetOptions.merge());

                    batch.commit()
                            .addOnSuccessListener(unused ->
                                    Toast.makeText(this, "User removed and account scheduled for deletion", Toast.LENGTH_SHORT).show())
                            .addOnFailureListener(e ->
                                    Toast.makeText(this, "Failed to remove user: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (usersListener != null) usersListener.remove();
    }

    static class UserItem {
        String docKey, email, role, joinedDate;

        UserItem(String docKey, String email, String role, String joinedDate) {
            this.docKey = docKey;
            this.email = email != null ? email : docKey;
            this.role = (role != null && !role.isEmpty()) ? role : ROLE_USER;
            this.joinedDate = joinedDate;
        }
    }

    class UserAdapter extends RecyclerView.Adapter<UserAdapter.ViewHolder> {
        private final List<UserItem> users;

        UserAdapter(List<UserItem> users) {
            this.users = users;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_admin_user, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            UserItem user = users.get(position);
            holder.tvEmail.setText(user.email);

            boolean isAdmin = ROLE_ADMIN.equalsIgnoreCase(user.role);
            holder.tvRole.setText("Role: " + (isAdmin ? "Admin" : "User") + "\nJoined: " + user.joinedDate);
            holder.btnToggleRole.setText(isAdmin ? "Demote to User" : "Make Admin");

            holder.itemView.setOnClickListener(v -> {
                Intent intent = new Intent(AdminDashboardActivity.this, UserTranslationsActivity.class);
                intent.putExtra(UserTranslationsActivity.EXTRA_USER_DOC_KEY, user.docKey);
                intent.putExtra(UserTranslationsActivity.EXTRA_USER_EMAIL, user.email);
                startActivity(intent);
            });

            if (user.docKey.equalsIgnoreCase(currentAdminEmail)) {
                holder.btnToggleRole.setEnabled(false);
                holder.btnDeleteUser.setEnabled(false);
                holder.btnToggleRole.setAlpha(0.5f);
                holder.btnDeleteUser.setAlpha(0.5f);
            } else {
                holder.btnToggleRole.setEnabled(true);
                holder.btnDeleteUser.setEnabled(true);
                holder.btnToggleRole.setAlpha(1.0f);
                holder.btnDeleteUser.setAlpha(1.0f);

                holder.btnToggleRole.setOnClickListener(v -> {
                    String nextRole = isAdmin ? ROLE_USER : ROLE_ADMIN;
                    updateUserRole(user.docKey, nextRole);
                });

                holder.btnDeleteUser.setOnClickListener(v -> {
                    new AlertDialog.Builder(AdminDashboardActivity.this)
                            .setTitle("Remove User")
                            .setMessage("Remove " + user.email + " and delete their account?")
                            .setPositiveButton("Remove", (dialog, which) -> deleteUserRecord(user.docKey))
                            .setNegativeButton("Cancel", null)
                            .show();
                });
            }
        }

        @Override
        public int getItemCount() {
            return users.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvEmail, tvRole;
            Button btnToggleRole, btnDeleteUser;

            ViewHolder(View itemView) {
                super(itemView);
                tvEmail = itemView.findViewById(R.id.tvAdminUserEmail);
                tvRole = itemView.findViewById(R.id.tvAdminUserRole);
                btnToggleRole = itemView.findViewById(R.id.btnToggleRole);
                btnDeleteUser = itemView.findViewById(R.id.btnAdminDeleteUser);
            }
        }
    }
}