package kr.doggabi.masil.auth;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseUser;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.R;
import kr.doggabi.masil.collection.CollectionHttp;
import kr.doggabi.masil.databinding.ActivityMemberProfileBinding;
import kr.doggabi.masil.ui.SystemInsets;

public final class MemberProfileActivity extends AppCompatActivity {
    private static final String PATH = "/api/v1/members/me/profile";
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private FirebaseUser user;
    private EditText nickname;
    private ImageView preview;
    private TextView status;
    private Button choose;
    private Button remove;
    private Button save;
    private String image;
    private boolean loaded;

    private final androidx.activity.result.ActivityResultLauncher<String> photo =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null || !loaded || !active()) return;
                setEnabled(false);
                images.execute(() -> {
                    String encoded = null;
                    try {
                        Bitmap bitmap = ImageDecoder.decodeBitmap(
                                ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                                    var size = info.getSize();
                                    double scale = Math.min(1d, 512d / Math.max(size.getWidth(), size.getHeight()));
                                    decoder.setTargetSize(Math.max(1, (int) (size.getWidth() * scale)),
                                            Math.max(1, (int) (size.getHeight() * scale)));
                                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                                });
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        if (bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes) && bytes.size() <= 262144) {
                            encoded = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // Invalid selections leave the currently selected photo intact.
                    }
                    String selected = encoded;
                    runOnUiThread(() -> {
                        if (!active()) return;
                        if (selected == null) status.setText(R.string.profile_image_failed);
                        else {
                            status.setText("");
                            image = selected;
                            showImage();
                        }
                        setEnabled(true);
                    });
                });
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SystemInsets.enableDarkEdgeToEdge(this);
        var binding = ActivityMemberProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        SystemInsets.applyToContent(this, binding.getRoot(), null);
        binding.profileBack.setOnClickListener(view -> finish());
        nickname = binding.profileName;
        // 오류 말풍선이 저장 버튼을 가리므로 이름을 고치면 바로 지운다.
        nickname.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (nickname.getError() != null) nickname.setError(null);
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        preview = binding.profileImage;
        status = binding.profileStatus;
        choose = binding.profileChoose;
        remove = binding.profileRemove;
        save = binding.profileSave;
        user = AuthSession.currentUser(this);
        if (user == null || user.isAnonymous()) {
            finish();
            return;
        }
        choose.setOnClickListener(view -> photo.launch("image/*"));
        remove.setOnClickListener(view -> {
            image = null;
            showImage();
            status.setText("");
        });
        save.setOnClickListener(view -> {
            if (loaded) save();
            else load();
        });
        if (state != null && user.getUid().equals(state.getString("uid")) && state.getBoolean("loaded")) {
            nickname.setText(state.getString("nickname"));
            image = state.getString("image");
            loaded = true;
            showImage();
            setEnabled(true);
        } else {
            load();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("loaded", loaded);
        if (loaded) {
            state.putString("uid", user.getUid());
            state.putString("nickname", nickname.getText().toString());
            state.putString("image", image);
        }
    }

    private void load() {
        setEnabled(false);
        status.setText(R.string.account_checking_member);
        if (!CollectionHttp.configured()) {
            loadFailed();
            return;
        }
        CollectionHttp.send(user, "GET", PATH, null, result -> {
            if (!active()) return;
            if (!result.success()) {
                loadFailed();
                return;
            }
            try {
                JSONObject profile = new JSONObject(result.body);
                nickname.setText(profile.getString("nickname"));
                image = profile.isNull("imageBase64") ? null : profile.getString("imageBase64");
                loaded = true;
                showImage();
                status.setText("");
                setEnabled(true);
            } catch (JSONException invalid) {
                loadFailed();
            }
        });
    }

    private void loadFailed() {
        status.setText(R.string.profile_load_failed);
        save.setText(R.string.mypage_retry);
        save.setEnabled(true);
    }

    private void save() {
        if (!active()) return;
        String name = nickname.getText().toString().trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 12) {
            nickname.setError(getString(R.string.profile_name_invalid));
            return;
        }
        JSONObject profile = new JSONObject();
        try {
            profile.put("nickname", name);
            profile.put("imageBase64", image == null ? JSONObject.NULL : image);
        } catch (JSONException impossible) {
            status.setText(R.string.profile_save_failed);
            return;
        }
        setEnabled(false);
        status.setText(R.string.account_wait);
        CollectionHttp.send(user, "PUT", PATH, profile.toString(), result -> {
            if (!active()) return;
            if (result.success()) finish();
            else {
                status.setText(R.string.profile_save_failed);
                setEnabled(true);
            }
        });
    }

    private void setEnabled(boolean enabled) {
        nickname.setEnabled(enabled);
        choose.setEnabled(enabled);
        remove.setEnabled(enabled && image != null);
        save.setEnabled(enabled);
        save.setText(R.string.profile_save);
    }

    private void showImage() {
        if (image == null) {
            preview.setImageDrawable(null);
            preview.setVisibility(View.GONE);
        } else {
            try {
                byte[] data = Base64.decode(image, Base64.DEFAULT);
                preview.setImageBitmap(BitmapFactory.decodeByteArray(data, 0, data.length));
                preview.setVisibility(View.VISIBLE);
            } catch (IllegalArgumentException invalid) {
                preview.setImageDrawable(null);
                preview.setVisibility(View.GONE);
            }
        }
        remove.setEnabled(image != null);
    }

    private boolean active() {
        return !isFinishing() && !isDestroyed() && AuthSession.currentUser(this) == user;
    }

    @Override protected void onDestroy() {
        images.shutdownNow();
        super.onDestroy();
    }
}
