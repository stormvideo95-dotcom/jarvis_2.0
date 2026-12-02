package be.ictstorm.jarvisscreen;

import android.os.Build;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Jarvis Screen: a Kiosk Satellite plugin that makes the kiosk a screen for Jarvis 2.0 on the Pi.
 *
 * - The mic streams to the Pi (like the round board); the Pi hears the wake word and the question.
 * - The Pi answers here: this screen plays Jarvis' voice and shows cards and the conversation.
 * - Face Recognition (Ground Control) tells Jarvis who is at the screen, so it can say hi.
 */
public final class JarvisScreenPlugin implements KioskPlugin, ScreenUi.Actions, MicStreamer.Listener {
    private static final String OVERLAY = "home";

    private PluginHost host;
    private final ScreenUi ui = new ScreenUi(this);
    private final Speaker speaker = new Speaker();
    private ExecutorService calls;
    private ScheduledExecutorService timer;
    private ScheduledFuture<?> comeBack;

    // settings
    private String piUrl = "", jarvisKey = "";
    private boolean listen = true, greet = true;
    private int dashboardMinutes = 2;

    // links to the Pi
    private volatile PiLink link;
    private volatile Thread poller;
    private volatile boolean running;
    private MicStreamer mic;
    private volatile String micProblem = "";
    private volatile boolean screenShown;

    // ---- lifecycle ------------------------------------------------------------------------
    @Override
    public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        running = true;
        calls = Executors.newSingleThreadExecutor();
        timer = Executors.newSingleThreadScheduledExecutor();
        readSettings(settings);
        showScreen();
        subscribe("face.recognition");
        subscribe("face.arrival");
        try {
            host.executeCommand("getFaceRecognition", Collections.<String, Object>emptyMap(), new PluginHost.CommandCallback() {
                @Override public void onResult(boolean ok, Object data, String error) {
                    if (ok && data instanceof Map) ui.setPerson(str(((Map<?, ?>) data).get("name")));
                }
            });
        } catch (RuntimeException e) {
            host.log("Face Recognition not available: " + e.getMessage());
        }
        connect();
    }

    @Override
    public synchronized void configure(Map<String, Object> settings) {
        String oldUrl = piUrl, oldKey = jarvisKey;
        boolean oldListen = listen;
        readSettings(settings);
        if (running && (!oldUrl.equals(piUrl) || !oldKey.equals(jarvisKey) || oldListen != listen)) {
            disconnect();
            connect();
        }
    }

    @Override
    public void execute(String command, Map<String, Object> arguments) {
        if ("showScreen".equals(command)) showScreen();
        else if ("hideScreen".equals(command)) hideScreen();
        else if ("talk".equals(command)) onTalk();
    }

    @Override
    public void onEvent(String event, Map<String, Object> payload) {
        if ("ks.face.recognition".equals(event)) {
            ui.setPerson(str(payload.get("name")));
        } else if ("ks.face.arrival".equals(event)) {
            final String what = str(payload.get("event"));
            final String name = str(payload.get("name"));
            final String person = str(payload.get("person"));
            if ("arrived".equals(what)) {
                ui.setPerson(name);
                showScreen();
                control("stopScreensaver");
            }
            call(new Runnable() {
                @Override public void run() {
                    PiLink l = link;
                    if (l == null || !l.configured()) return;
                    try {
                        l.post("/api/screen/face", new JSONObject()
                            .put("event", what).put("name", name).put("person", person).put("greet", greet));
                    } catch (Exception e) {
                        log("Face to Jarvis failed: " + e.getMessage());
                    }
                }
            });
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        disconnect();
        if (comeBack != null) comeBack.cancel(false);
        if (timer != null) timer.shutdownNow();
        if (calls != null) calls.shutdownNow();
        speaker.shutdown();
        ui.stop();
    }

    private void readSettings(Map<String, Object> s) {
        piUrl = str(s.get("piUrl"));
        jarvisKey = str(s.get("jarvisKey"));
        listen = !Boolean.FALSE.equals(s.get("listen"));
        greet = !Boolean.FALSE.equals(s.get("greet"));
        ui.setCardSeconds(num(s.get("cardSeconds"), 60));
        dashboardMinutes = num(s.get("dashboardMinutes"), 2);
    }

    // ---- the screen -----------------------------------------------------------------------
    private void showScreen() {
        if (comeBack != null) comeBack.cancel(false);
        if (screenShown) return;
        screenShown = true;
        try {
            OverlaySpec spec = OverlaySpec.fullScreen().closeOnBack(false);
            try {
                spec.enter(OverlaySpec.FADE).exit(OverlaySpec.FADE);
            } catch (LinkageError ignored) {
                // older Kiosk Satellite without transitions
            }
            host.showOverlay(OVERLAY, spec, ui);
        } catch (RuntimeException e) {
            screenShown = false;
            log("Could not show the Jarvis screen: " + e.getMessage());
        }
    }

    private void hideScreen() {
        screenShown = false;
        try {
            host.hideOverlay(OVERLAY);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onTalk() {
        ui.setMode(ScreenUi.LISTENING, null);
        speaker.beep();
        call(new Runnable() {
            @Override public void run() {
                PiLink l = link;
                if (l == null || !l.configured()) {
                    ui.setMode(ScreenUi.IDLE, null);
                    ui.setProblem("Vul het Jarvis adres en de key in bij de plugin");
                    return;
                }
                try {
                    l.post("/api/screen/listen", new JSONObject());
                } catch (Exception e) {
                    ui.setMode(ScreenUi.IDLE, null);
                    ui.setProblem("Jarvis niet bereikbaar");
                }
            }
        });
    }

    @Override
    public void onDashboard() {
        hideScreen();
        if (timer == null || timer.isShutdown()) return;
        comeBack = timer.schedule(new Runnable() {
            @Override public void run() {
                if (running) showScreen();
            }
        }, dashboardMinutes, TimeUnit.MINUTES);
    }

    // ---- link to the Pi ---------------------------------------------------------------------
    private void connect() {
        final PiLink l = new PiLink(piUrl, jarvisKey);
        link = l;
        if (!l.configured() || jarvisKey.isEmpty()) {
            ui.setConnected(false, "Vul het Jarvis adres en de key in bij de plugin");
            host.status("Set the Jarvis address and key.", true);
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() { pollLoop(l); }
        }, "jarvis-screen-events");
        t.setDaemon(true);
        poller = t;
        t.start();
    }

    private void disconnect() {
        Thread t = poller;
        poller = null;
        PiLink l = link;
        link = null;
        if (l != null) l.abort();
        if (t != null) t.interrupt();
        stopMic();
    }

    private void pollLoop(PiLink l) {
        long after = -1;
        String boot = "";
        long backoff = 2000;
        String device = Build.MANUFACTURER + " " + Build.MODEL;
        while (running && poller == Thread.currentThread()) {
            try {
                JSONObject res = l.events(after, boot, device);
                if (poller != Thread.currentThread()) break;
                String b = res.optString("boot");
                if (!b.equals(boot)) {          // first contact or Jarvis restarted
                    boot = b;
                    after = res.optLong("last", 0);
                } else {
                    JSONArray events = res.optJSONArray("events");
                    for (int i = 0; events != null && i < events.length(); i++) {
                        JSONObject e = events.getJSONObject(i);
                        after = Math.max(after, e.optLong("id"));
                        handle(e);
                    }
                }
                ensureMic(l, res.optInt("udp", 0));
                ui.setConnected(true, micProblem);
                status(micProblem.isEmpty() ? "Connected to Jarvis" : micProblem, !micProblem.isEmpty());
                backoff = 2000;
            } catch (Exception e) {
                if (!running || poller != Thread.currentThread()) break;
                String why = e.getMessage() != null && e.getMessage().contains("key")
                    ? "Verkeerde Jarvis key" : "Jarvis niet bereikbaar";
                ui.setConnected(false, why);
                status(why + " (" + e.getClass().getSimpleName() + ")", true);
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    break;
                }
                backoff = Math.min(30000, backoff * 2);
            }
        }
    }

    private void handle(JSONObject e) {
        String type = e.optString("type");
        if ("wake".equals(type)) {
            ui.setMode(ScreenUi.LISTENING, null);
            speaker.beep();
            wake();
        } else if ("thinking".equals(type)) {
            ui.setMode(ScreenUi.THINKING, null);
        } else if ("idle".equals(type)) {
            ui.setMode(ScreenUi.IDLE, null);
        } else if ("say".equals(type)) {
            wake();
            ui.setMode(ScreenUi.SPEAKING, e.optString("text"));
            speaker.play(e.optString("url"), new Speaker.Done() {
                @Override public void run() { ui.setMode(ScreenUi.IDLE, ""); }
            });
        } else if ("stop".equals(type)) {
            speaker.stop();
            ui.setMode(ScreenUi.IDLE, "");
        } else if ("reply".equals(type)) {
            ui.showReply(e.optString("heard"), e.optString("said"));
        } else if ("card".equals(type)) {
            List<String> items = new ArrayList<>();
            JSONArray arr = e.optJSONArray("items");
            for (int i = 0; arr != null && i < arr.length(); i++) items.add(arr.optString(i));
            wake();
            ui.showCard(e.optString("title"), e.optString("big"), e.optString("text"), items);
        } else if ("clear".equals(type)) {
            ui.clearCard();
        }
    }

    /** Jarvis does something: make sure the screen is on and visible. */
    private void wake() {
        showScreen();
        control("stopScreensaver");
    }

    // ---- microphone -------------------------------------------------------------------------
    private synchronized void ensureMic(PiLink l, int port) {
        if (!listen || port <= 0) {
            stopMic();
            micProblem = listen ? "" : "Wake word staat uit (tik op Praat met Jarvis)";
            return;
        }
        if (mic != null && mic.port() == port) return;
        stopMic();
        mic = new MicStreamer(l.host(), port, jarvisKey, this);
        mic.start();
    }

    private synchronized void stopMic() {
        if (mic != null) {
            mic.stop();
            mic = null;
        }
    }

    @Override
    public void onMicState(boolean streaming, String problem) {
        micProblem = streaming || problem == null ? "" : problem;
        ui.setProblem(micProblem);
    }

    // ---- helpers ----------------------------------------------------------------------------
    private void subscribe(String event) {
        try {
            host.subscribe(event);
        } catch (RuntimeException e) {
            log("Can't follow " + event + ": " + e.getMessage());
        }
    }

    private void control(String command) {
        try {
            host.executeCommand(command, Collections.<String, Object>emptyMap(), new PluginHost.CommandCallback() {
                @Override public void onResult(boolean ok, Object data, String error) { }
            });
        } catch (RuntimeException ignored) {
            // stopped session or rate limit: the screen stays as it is
        }
    }

    private void call(Runnable r) {
        ExecutorService c = calls;
        if (c != null && !c.isShutdown()) {
            try {
                c.execute(r);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void status(String text, boolean error) {
        try {
            host.status(text, error);
        } catch (RuntimeException ignored) {
        }
    }

    private void log(String text) {
        try {
            host.log(text);
        } catch (RuntimeException ignored) {
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static int num(Object o, int fallback) {
        return o instanceof Number ? ((Number) o).intValue() : fallback;
    }
}
