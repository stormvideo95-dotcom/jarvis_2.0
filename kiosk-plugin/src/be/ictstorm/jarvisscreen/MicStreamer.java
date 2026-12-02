package be.ictstorm.jarvisscreen;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/**
 * Streams this screen's microphone to Jarvis, exactly like the round board does in wake word mode:
 * every UDP packet is the 16-byte Jarvis key (zero padded) followed by 16-bit mono PCM at 16 kHz.
 * The Pi listens for the wake word, so nothing is recorded or kept here.
 */
final class MicStreamer implements Runnable {
    interface Listener {
        void onMicState(boolean streaming, String problem);
    }

    private static final int RATE = 16000;
    private static final int FRAME_SAMPLES = 1280;     // 80 ms, what openWakeWord wants

    private final String host;
    private final int port;
    private final byte[] key = new byte[16];
    private final Listener listener;
    private volatile boolean running = true;
    private Thread thread;

    MicStreamer(String host, int port, String jarvisKey, Listener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
        byte[] k = (jarvisKey == null ? "" : jarvisKey).getBytes(StandardCharsets.UTF_8);
        System.arraycopy(k, 0, key, 0, Math.min(16, k.length));
    }

    void start() {
        thread = new Thread(this, "jarvis-screen-mic");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    int port() {
        return port;
    }

    @Override
    public void run() {
        int backoff = 2000;
        while (running) {
            String problem = streamOnce();
            if (!running) break;
            listener.onMicState(false, problem);
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(30000, backoff * 2);
        }
        listener.onMicState(false, null);
    }

    /** Streams until stopped or something breaks; returns what went wrong. */
    private String streamOnce() {
        AudioRecord rec = null;
        DatagramSocket sock = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME_SAMPLES * 2 * 4));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                return "Microphone busy. Turn Voice Satellite off in Kiosk Satellite.";
            }
            sock = new DatagramSocket();
            InetAddress addr = InetAddress.getByName(host);
            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                return "Microphone busy. Turn Voice Satellite off in Kiosk Satellite.";
            }
            short[] pcm = new short[FRAME_SAMPLES];
            byte[] packet = new byte[16 + FRAME_SAMPLES * 2];
            System.arraycopy(key, 0, packet, 0, 16);
            boolean told = false;
            int silentReads = 0;
            while (running) {
                int n = rec.read(pcm, 0, FRAME_SAMPLES);
                if (n <= 0) {
                    if (++silentReads > 50) return "The microphone stopped giving sound.";
                    continue;
                }
                silentReads = 0;
                for (int i = 0; i < n; i++) {
                    packet[16 + i * 2] = (byte) (pcm[i] & 0xff);
                    packet[17 + i * 2] = (byte) ((pcm[i] >> 8) & 0xff);
                }
                sock.send(new DatagramPacket(packet, 16 + n * 2, addr, port));
                if (!told) {
                    told = true;
                    listener.onMicState(true, null);
                }
            }
            return null;
        } catch (SecurityException e) {
            return "Kiosk Satellite has no microphone permission.";
        } catch (Exception e) {
            return "Microphone: " + e.getClass().getSimpleName();
        } finally {
            if (rec != null) {
                try {
                    rec.stop();
                } catch (Exception ignored) {
                }
                rec.release();
            }
            if (sock != null) sock.close();
        }
    }
}
