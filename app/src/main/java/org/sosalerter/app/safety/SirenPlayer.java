package org.sosalerter.app.safety;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Generates a wailing siren with AudioTrack so it works with no internet and no audio files. */
public class SirenPlayer {
    private volatile boolean running = false;
    private Thread thread;
    private AudioTrack track;

    public boolean isRunning() { return running; }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(() -> {
            final int rate = 22050;
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(min, rate / 4 * 2);
            try {
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                track.play();
                short[] buf = new short[1024];
                double phase = 0;
                long n = 0;
                while (running) {
                    for (int i = 0; i < buf.length; i++) {
                        double t = (n++ % (rate * 2L)) / (double) (rate * 2L);   // 2 s sweep cycle
                        double tri = t < 0.5 ? t * 2 : (1 - t) * 2;               // 0..1..0
                        double freq = 650 + 850 * tri;
                        phase += 2 * Math.PI * freq / rate;
                        if (phase > 2 * Math.PI) phase -= 2 * Math.PI;
                        buf[i] = (short) (Math.sin(phase) * 30000);
                    }
                    track.write(buf, 0, buf.length);
                }
            } catch (Exception ignored) {
            } finally {
                try { if (track != null) { track.stop(); track.release(); } } catch (Exception ignored) {}
                track = null;
            }
        }, "siren");
        thread.start();
    }

    public synchronized void stop() {
        running = false;
    }
}
