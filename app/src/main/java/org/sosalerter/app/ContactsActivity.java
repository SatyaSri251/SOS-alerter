package org.sosalerter.app;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.safety.SmsHelper;
import org.sosalerter.app.ui.MainViewModel;

import java.util.ArrayList;
import java.util.List;

/** Trusted Contacts: add/edit/delete, primary vs secondary, per-contact permissions, response status. */
public class ContactsActivity extends AppCompatActivity {

    private MainViewModel vm;
    private final List<Contact> contacts = new ArrayList<>();
    private Adapter adapter;
    private TextView tvEmpty;
    private TextInputEditText dialogName, dialogPhone;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            adapter.notifyDataSetChanged();
            handler.postDelayed(this, 3000L);
        }
    };

    private final ActivityResultLauncher<Intent> picker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                Uri uri = result.getData().getData();
                if (uri == null) return;
                try (Cursor c = getContentResolver().query(uri, new String[]{
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        if (dialogName != null) dialogName.setText(c.getString(0));
                        if (dialogPhone != null) dialogPhone.setText(c.getString(1));
                    }
                } catch (Exception e) {
                    Toast.makeText(this, R.string.contact_pick_failed, Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_contacts);
        Ui.header(this, R.string.contacts_title);
        tvEmpty = findViewById(R.id.tvEmpty);
        RecyclerView rv = findViewById(R.id.rvContacts);
        adapter = new Adapter();
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setAdapter(adapter);
        findViewById(R.id.fabAdd).setOnClickListener(v -> showDialog(null));

        vm = new ViewModelProvider(this).get(MainViewModel.class);
        vm.getAllContacts().observe(this, list -> {
            contacts.clear();
            if (list != null) contacts.addAll(list);
            tvEmpty.setVisibility(contacts.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();
        });
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    private void showDialog(final Contact existing) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_contact, null);
        dialogName = v.findViewById(R.id.etCName);
        dialogPhone = v.findViewById(R.id.etCPhone);
        if (existing != null) {
            dialogName.setText(existing.getName());
            dialogPhone.setText(existing.getPhoneNumber());
        }
        v.findViewById(R.id.btnPickContact).setOnClickListener(b ->
                picker.launch(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)));
        new MaterialAlertDialogBuilder(this)
                .setTitle(existing == null ? R.string.contacts_add : R.string.edit)
                .setView(v)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = String.valueOf(dialogName.getText()).trim();
                    String phone = String.valueOf(dialogPhone.getText()).trim();
                    if (name.isEmpty() || SafetyPrefs.normalize(phone).length() < 6) {
                        Toast.makeText(this, R.string.contact_invalid, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (existing == null) {
                        vm.insertContact(new Contact(name, phone, contacts.size() + 1));
                    } else {
                        existing.setName(name);
                        existing.setPhoneNumber(phone);
                        vm.updateContact(existing);
                    }
                })
                .show();
    }

    private void makePrimary(Contact target) {
        int next = 2;
        for (Contact c : contacts) {
            if (c.getId() == target.getId()) {
                c.setPriority(1);
            } else {
                c.setPriority(next++);
            }
            vm.updateContact(c);
        }
        Toast.makeText(this, getString(R.string.contacts_now_primary, target.getName()), Toast.LENGTH_SHORT).show();
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            TextView initial, name, phone, role, status;
            Chip sos, journey, checkin;
            MaterialButton primary, test;
            View edit, delete;
            VH(View v) {
                super(v);
                initial = v.findViewById(R.id.tvInitial);
                name = v.findViewById(R.id.tvName);
                phone = v.findViewById(R.id.tvPhone);
                role = v.findViewById(R.id.tvRole);
                status = v.findViewById(R.id.tvStatus);
                sos = v.findViewById(R.id.chipSos);
                journey = v.findViewById(R.id.chipJourney);
                checkin = v.findViewById(R.id.chipCheckin);
                primary = v.findViewById(R.id.btnPrimary);
                test = v.findViewById(R.id.btnTest);
                edit = v.findViewById(R.id.btnEdit);
                delete = v.findViewById(R.id.btnDelete);
            }
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_contact_card, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            final Contact c = contacts.get(position);
            h.initial.setText(c.getName().isEmpty() ? "?" : c.getName().substring(0, 1).toUpperCase());
            h.name.setText(c.getName());
            h.phone.setText(c.getPhoneNumber());
            boolean isPrimary = position == 0;
            h.role.setText(isPrimary ? R.string.role_primary : (position == 1 ? R.string.role_secondary : R.string.role_trusted));
            h.primary.setVisibility(isPrimary ? View.GONE : View.VISIBLE);

            int perms = SafetyPrefs.getPerms(ContactsActivity.this, c.getId());
            bindChip(h.sos, c, perms, SafetyPrefs.PERM_SOS);
            bindChip(h.journey, c, perms, SafetyPrefs.PERM_JOURNEY);
            bindChip(h.checkin, c, perms, SafetyPrefs.PERM_CHECKIN);

            bindStatus(h.status, c.getPhoneNumber());
            h.status.setOnClickListener(v -> cycleStatus(c));

            h.primary.setOnClickListener(v -> makePrimary(c));
            h.edit.setOnClickListener(v -> showDialog(c));
            h.delete.setOnClickListener(v -> new MaterialAlertDialogBuilder(ContactsActivity.this)
                    .setTitle(R.string.delete)
                    .setMessage(getString(R.string.contacts_delete_confirm, c.getName()))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete, (d, w) -> vm.deleteContact(c))
                    .show());
            h.test.setOnClickListener(v -> {
                if (!SmsHelper.hasSmsPermission(ContactsActivity.this)) {
                    Toast.makeText(ContactsActivity.this, R.string.grant_permissions_then_retry, Toast.LENGTH_LONG).show();
                    return;
                }
                SmsHelper.sendSms(ContactsActivity.this, c.getPhoneNumber(),
                        "Test message from SafeLine: " + SmsHelper.userName(ContactsActivity.this)
                                + " added you as a trusted contact. No action needed.", "Test");
                Toast.makeText(ContactsActivity.this, R.string.contacts_test_sent, Toast.LENGTH_SHORT).show();
            });
        }

        private void bindChip(Chip chip, final Contact c, int perms, final int bit) {
            chip.setOnCheckedChangeListener(null);
            chip.setChecked((perms & bit) != 0);
            chip.setOnCheckedChangeListener((b, checked) -> {
                int cur = SafetyPrefs.getPerms(ContactsActivity.this, c.getId());
                SafetyPrefs.setPerms(ContactsActivity.this, c.getId(), checked ? (cur | bit) : (cur & ~bit));
            });
        }

        @Override public int getItemCount() { return contacts.size(); }
    }

    private void bindStatus(TextView tv, String phone) {
        String st = SafetyPrefs.getResponse(this, phone);
        int label, color, bg;
        switch (st) {
            case "RESPONDED": label = R.string.status_responded; color = R.color.accent_green; bg = R.color.soft_green_bg; break;
            case "CALLING": label = R.string.status_calling; color = R.color.accent_blue; bg = R.color.soft_blue_bg; break;
            case "DELIVERED": label = R.string.status_delivered; color = R.color.accent_green; bg = R.color.soft_green_bg; break;
            case "SENT": label = R.string.status_sent; color = R.color.accent_blue; bg = R.color.soft_blue_bg; break;
            case "QUEUED": label = R.string.status_queued; color = R.color.accent_amber; bg = R.color.soft_amber_bg; break;
            case "FAILED": label = R.string.status_failed; color = R.color.panic_red; bg = R.color.soft_red_bg; break;
            default: label = R.string.status_none; color = R.color.text_secondary; bg = R.color.m3_surface_variant; break;
        }
        long t = SafetyPrefs.getResponseTime(this, phone);
        String text = getString(label) + (t > 0 && !"NONE".equals(st) ? " · " + Ui.ago(this, t) : "");
        tv.setText(text);
        tv.setTextColor(ContextCompat.getColor(this, color));
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setCornerRadius(Ui.dp(this, 14));
        gd.setColor(ContextCompat.getColor(this, bg));
        tv.setBackground(gd);
    }

    /** Lets the user manually mark a contact: none -> calling -> responded -> none. */
    private void cycleStatus(Contact c) {
        String cur = SafetyPrefs.getResponse(this, c.getPhoneNumber());
        String next = "CALLING".equals(cur) ? "RESPONDED" : "RESPONDED".equals(cur) ? "NONE" : "CALLING";
        SafetyPrefs.setResponse(this, c.getPhoneNumber(), next);
        adapter.notifyDataSetChanged();
        Toast.makeText(this, R.string.status_manual_hint, Toast.LENGTH_SHORT).show();
    }
}
