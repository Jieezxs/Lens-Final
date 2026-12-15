package com.example.lens;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.WriteBatch;

import java.util.HashMap;
import java.util.Map;

public class HomeActivity extends AppCompatActivity {

    private static final String ROLE_ADMIN = "Admin";
    private static final String ROLE_USER = "User";

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private Button btnHomeAdmin;
    private String currentUserEmail = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();
        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser == null) {
            goToLogin();
            return;
        }

        currentUserEmail = currentUser.getEmail() != null
                ? currentUser.getEmail().toLowerCase().trim()
                : "";

        TextView tvUserEmail = findViewById(R.id.tvUserEmail);
        tvUserEmail.setText("Logged in as: " + currentUserEmail);

        Button btnHomeTranslate = findViewById(R.id.btnHomeTranslate);
        Button btnHomeHistory = findViewById(R.id.btnHomeHistory);
        Button btnHomeAccount = findViewById(R.id.btnHomeAccount);
        btnHomeAdmin = findViewById(R.id.btnHomeAdmin);
        btnHomeAdmin.setVisibility(View.GONE);

        btnHomeTranslate.setOnClickListener(v -> {
            Intent intent = new Intent(HomeActivity.this, MainActivity.class);
            startActivity(intent);
        });

        btnHomeHistory.setOnClickListener(v -> {
            Intent intent = new Intent(HomeActivity.this, HistoryActivity.class);
            startActivity(intent);
        });

        btnHomeAccount.setOnClickListener(v -> {
            Intent intent = new Intent(HomeActivity.this, AccountActivity.class);
            startActivity(intent);
        });

        btnHomeAdmin.setOnClickListener(v -> {
            Intent intent = new Intent(HomeActivity.this, AdminDashboardActivity.class);
            startActivity(intent);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser == null) {
            goToLogin();
            return;
        }

        currentUser.reload().addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed()) return;

            if (!task.isSuccessful()) {
                if (!(task.getException() instanceof FirebaseNetworkException)) {
                    if (!currentUserEmail.isEmpty()) {
                        db.collection("account").document(currentUserEmail).collection("translations").get()
                                .addOnCompleteListener(transTask -> {
                                    WriteBatch batch = db.batch();
                                    if (transTask.isSuccessful() && transTask.getResult() != null) {
                                        for (DocumentSnapshot doc : transTask.getResult()) {
                                            batch.delete(doc.getReference());
                                        }
                                    }
                                    batch.delete(db.collection("account").document(currentUserEmail));
                                    batch.commit().addOnCompleteListener(commitTask -> {
                                        mAuth.signOut();
                                        Toast.makeText(HomeActivity.this, "Your account no longer exists.", Toast.LENGTH_LONG).show();
                                        goToLogin();
                                    });
                                });
                    } else {
                        mAuth.signOut();
                        Toast.makeText(HomeActivity.this, "Your account no longer exists.", Toast.LENGTH_LONG).show();
                        goToLogin();
                    }
                }
                return;
            }

            if (!currentUserEmail.isEmpty()) {
                syncUserAndCheckAdminRole(currentUser, currentUserEmail);
            }
        });
    }

    private void syncUserAndCheckAdminRole(FirebaseUser user, String emailKey) {
        db.collection("account").document(emailKey).get()
                .addOnSuccessListener(documentSnapshot -> {
                    if (isFinishing() || isDestroyed()) return;

                    if (documentSnapshot.exists()) {
                        if (Boolean.TRUE.equals(documentSnapshot.getBoolean("isDeleted"))) {
                            db.collection("account").document(emailKey).delete()
                                    .addOnCompleteListener(delDocTask -> {
                                        user.delete().addOnCompleteListener(delAuthTask -> {
                                            mAuth.signOut();
                                            Toast.makeText(this, "Your account has been removed by the admin.", Toast.LENGTH_LONG).show();
                                            goToLogin();
                                        });
                                    });
                            return;
                        }

                        String role = documentSnapshot.getString("role");
                        if (ROLE_ADMIN.equals(role)) {
                            btnHomeAdmin.setVisibility(View.VISIBLE);
                        } else {
                            btnHomeAdmin.setVisibility(View.GONE);
                        }
                    } else {
                        btnHomeAdmin.setVisibility(View.GONE);
                        Map<String, Object> userProfile = new HashMap<>();
                        userProfile.put("uid", user.getUid());
                        userProfile.put("email", emailKey);
                        userProfile.put("role", ROLE_USER);
                        userProfile.put("createdAt", FieldValue.serverTimestamp());

                        db.collection("account").document(emailKey).set(userProfile);
                    }
                })
                .addOnFailureListener(e -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnHomeAdmin.setVisibility(View.GONE);
                });
    }

    private void goToLogin() {
        Intent intent = new Intent(HomeActivity.this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}