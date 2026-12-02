package be.ictstorm.jarvisscreen;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;

/** Plays Jarvis' voice (a WAV on the Pi) and the "I'm listening" beep. Everything runs on the main thread. */
final class Speaker {
    interface Done {
        void run();
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private ToneGenerator tone;

    void play(final String url, final Done done) {
        main.post(new Runnable() {
            @Override public void run() {
                release();
                try {
                    final MediaPlayer p = new MediaPlayer();
                    player = p;
                    p.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                    p.setDataSource(url);
                    p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        @Override public void onPrepared(MediaPlayer mp) {
                            try {
                                mp.start();
                            } catch (Exception e) {
                                finish(p, done);
                            }
                        }
                    });
                    p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        @Override public void onCompletion(MediaPlayer mp) {
                            finish(p, done);
                        }
                    });
                    p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                            finish(p, done);
                            return true;
                        }
                    });
                    p.prepareAsync();
                } catch (Exception e) {
                    release();
                    safe(done);
                }
            }
        });
    }

    void beep() {
        main.post(new Runnable() {
            @Override public void run() {
                try {
                    if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
                    tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 180);
                } catch (Exception ignored) {
                }
            }
        });
    }

    void stop() {
        main.post(new Runnable() {
            @Override public void run() {
                release();
            }
        });
    }

    void shutdown() {
        main.post(new Runnable() {
            @Override public void run() {
                release();
                if (tone != null) {
                    tone.release();
                    tone = null;
                }
            }
        });
    }

    private void finish(MediaPlayer p, Done done) {
        if (player == p) release();
        safe(done);
    }

    private void release() {
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try {
                p.stop();
            } catch (Exception ignored) {
            }
            p.release();
        }
    }

    private static void safe(Done done) {
        try {
            if (done != null) done.run();
        } catch (Exception ignored) {
        }
    }
}
