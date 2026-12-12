package org.sosalerter.app;

import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.ui.MainViewModel;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/** Emergency Evidence vault: recordings and photos captured during SOS, shared or deleted only by the user. */
public class EvidenceActivity extends AppCompatActivity {

    private final List<EmergencySession> items = new ArrayList<>();
    private Adapter adapter;
    private TextView tvEmpty;
    private MediaPlayer player;
    private String playingPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_evidence);
        Ui.header(this, R.string.feature_evidence);
        tvEmpty = findViewById(R.id.tvEvEmpty);
        RecyclerView rv = findViewById(R.id.rvEvidence);
        adapter = new Adapter();
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setAdapter(adapter);
        MainViewModel vm = new ViewModelProvider(this).get(MainViewModel.class);
        vm.getAllSessions().observe(this, list -> {
            items.clear();
            if (list != null) {
                for (EmergencySession s : list) {
                    if (exists(s.getAudioPath()) || exists(s.getFrontPhotoPath()) || exists(s.getRearPhotoPath())) items.add(s);
                }
            }
            tvEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();
        });
    }

    private static boolean exists(String p) {
        return p != null && !p.isEmpty() && new File(p).exists();
    }

    private void play(String path) {
        try {
            if (player != null) { player.release(); player = null; }
            if (path.equals(playingPath)) { playingPath = null; return; }
            player = new MediaPlayer();
            player.setDataSource(path);
            player.prepare();
            player.start();
            playingPath = path;
            player.setOnCompletionListener(mp -> { playingPath = null; mp.release(); player = null; });
        } catch (Exception e) {
            Toast.makeText(this, R.string.evidence_play_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void share(EmergencySession s) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (String p : new String[]{s.getAudioPath(), s.getFrontPhotoPath(), s.getRearPhotoPath()}) {
            if (exists(p)) {
                uris.add(FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", new File(p)));
            }
        }
        if (uris.isEmpty()) return;
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE);
        send.setType("*/*");
        send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, getString(R.string.evidence_share)));
    }

    private void delete(final EmergencySession s) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete)
                .setMessage(R.string.evidence_delete_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> Executors.newSingleThreadExecutor().execute(() -> {
                    for (String p : new String[]{s.getAudioPath(), s.getFrontPhotoPath(), s.getRearPhotoPath()}) {
                        if (exists(p)) //noinspection ResultOfMethodCallIgnored
                            new File(p).delete();
                    }
                    s.setAudioPath(null);
                    s.setFrontPhotoPath(null);
                    s.setRearPhotoPath(null);
                    AppDatabase.getDatabase(this).emergencySessionDao().update(s);
                }))
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) player.release();
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            TextView title, meta;
            MaterialButton play, share, del;
            VH(View v) {
                super(v);
                title = v.findViewById(R.id.tvEvTitle);
                meta = v.findViewById(R.id.tvEvMeta);
                play = v.findViewById(R.id.btnEvPlay);
                share = v.findViewById(R.id.btnEvShare);
                del = v.findViewById(R.id.btnEvDelete);
            }
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_evidence, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int i) {
            final EmergencySession s = items.get(i);
            h.title.setText(Ui.dateTime(s.getStartTime()) + " · " + s.getTriggerType());
            StringBuilder sb = new StringBuilder();
            if (exists(s.getAudioPath())) sb.append(getString(R.string.evidence_audio)).append("  ");
            if (exists(s.getFrontPhotoPath())) sb.append(getString(R.string.evidence_front)).append("  ");
            if (exists(s.getRearPhotoPath())) sb.append(getString(R.string.evidence_rear));
            h.meta.setText(sb.toString().trim());
            h.play.setVisibility(exists(s.getAudioPath()) ? View.VISIBLE : View.GONE);
            h.play.setOnClickListener(v -> play(s.getAudioPath()));
            h.share.setOnClickListener(v -> share(s));
            h.del.setOnClickListener(v -> delete(s));
        }

        @Override public int getItemCount() { return items.size(); }
    }
}
