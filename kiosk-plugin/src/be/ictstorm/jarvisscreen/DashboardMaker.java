package be.ictstorm.jarvisscreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds the "Oppo" dashboard in Home Assistant from Storm's own devices: 5 landscape screens to
 * swipe between with Compass (Home, Lichten, Muziek, Camera's, Foto's). Everything stays editable
 * in Home Assistant afterwards. Talks to HA through Kiosk Satellite's own connection (haCall).
 */
final class DashboardMaker {
    static final String URL_PATH = "oppo-jarvis";
    private static final String SUB = "jarvis-dashboard-entities";

    private static final String TEMPLATE =
        "{{ {"
        + "'lights': (states.light | map(attribute='entity_id') | list)[:16],"
        + "'switches': (states.switch | selectattr('entity_id','search','kerst|lamp|licht|light|led|stekker|plug') | map(attribute='entity_id') | list)[:8],"
        + "'weather': (states.weather | map(attribute='entity_id') | list)[:1],"
        + "'temps': (states.sensor | selectattr('attributes.device_class','defined') | selectattr('attributes.device_class','eq','temperature') | map(attribute='entity_id') | list)[:4],"
        + "'media': (states.media_player | map(attribute='entity_id') | list)[:4],"
        + "'cameras': (states.camera | map(attribute='entity_id') | list)[:4],"
        + "'persons': (states.person | map(attribute='entity_id') | list)[:4]"
        + "} | tojson }}";

    private final PluginHost host;
    private String run;

    DashboardMaker(PluginHost host) {
        this.host = host;
    }

    boolean busy() {
        return run != null;
    }

    /** Step 1: ask HA which devices exist (a one-shot template). */
    void start(String runId) {
        run = runId;
        report("running", "Je apparaten opzoeken in Home Assistant…");
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "render_template");
        msg.put("template", TEMPLATE);
        try {
            host.haSubscribe(SUB, msg, new PluginHost.CommandCallback() {
                @Override public void onResult(boolean ok, Object data, String error) {
                    if (!ok) fail("Home Assistant gaf een fout: " + error);
                }
            });
        } catch (RuntimeException e) {
            fail("Kan Home Assistant niet bereiken: " + e.getMessage());
        }
    }

    /** The template answer arrives as an event. */
    void onTemplate(Map<String, Object> payload) {
        if (run == null || !"event".equals(payload.get("type"))) return;
        try {
            host.haUnsubscribe(SUB);
        } catch (RuntimeException ignored) {
        }
        try {
            Object ev = payload.get("event");
            Object result = ev instanceof Map ? ((Map<?, ?>) ev).get("result") : null;
            JSONObject found = result instanceof Map ? new JSONObject((Map<?, ?>) result) : new JSONObject(String.valueOf(result));
            createDashboard(found);
        } catch (Exception e) {
            fail("Kon je apparaten niet lezen: " + e.getMessage());
        }
    }

    // Step 2: make the dashboard (or keep the one that exists), step 3: save its screens.
    private void createDashboard(final JSONObject found) {
        report("running", "Dashboard maken…");
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "lovelace/dashboards/create");
        msg.put("url_path", URL_PATH);
        msg.put("title", "Oppo");
        msg.put("icon", "mdi:tablet-dashboard");
        msg.put("show_in_sidebar", true);
        msg.put("require_admin", false);
        msg.put("mode", "storage");
        host.haCall(msg, new PluginHost.CommandCallback() {
            @Override public void onResult(boolean ok, Object data, String error) {
                // "already exists" is fine: we fill the existing Oppo dashboard again
                if (!ok && (error == null || !error.toLowerCase().contains("exist"))) {
                    fail("Dashboard maken lukte niet: " + error);
                    return;
                }
                save(found);
            }
        });
    }

    private void save(JSONObject found) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "lovelace/config/save");
        msg.put("url_path", URL_PATH);
        msg.put("config", config(found));
        host.haCall(msg, new PluginHost.CommandCallback() {
            @Override public void onResult(boolean ok, Object data, String error) {
                if (!ok) {
                    fail("Schermen opslaan lukte niet: " + error);
                    return;
                }
                done("Klaar! Dashboard \"Oppo\" met 5 schermen staat in Home Assistant. "
                    + "Zet ze nu in Instellingen → Navigatie → Compass.");
            }
        });
    }

    // ---- the dashboard itself ------------------------------------------------------------------
    static Map<String, Object> config(JSONObject f) {
        List<String> lights = list(f, "lights"), switches = list(f, "switches"), weather = list(f, "weather");
        List<String> temps = list(f, "temps"), media = list(f, "media"), cameras = list(f, "cameras");
        List<String> persons = list(f, "persons");

        List<Object> views = new ArrayList<>();

        // 1. Home
        List<Object> homeSections = new ArrayList<>();
        List<Object> now = new ArrayList<>();
        now.add(heading("Nu", "mdi:clock-outline"));
        if (!weather.isEmpty()) {
            Map<String, Object> w = card("weather-forecast");
            w.put("entity", weather.get(0));
            w.put("forecast_type", "daily");
            w.put("show_forecast", true);
            now.add(w);
        }
        for (String t : temps) now.add(tile(t, null));
        for (String p : persons) now.add(tile(p, null));
        if (now.size() == 1) now.add(markdown("Voeg hier weer of temperatuur toe: ✏️ → **Kaart toevoegen**."));
        homeSections.add(section(now));
        List<Object> quick = new ArrayList<>();
        quick.add(heading("Lichten", "mdi:lightbulb-group"));
        for (String l : first(lights, 6)) quick.add(tile(l, "toggle"));
        for (String s : first(switches, 4)) quick.add(tile(s, "toggle"));
        if (quick.size() == 1) quick.add(markdown("Nog geen lichten gevonden."));
        homeSections.add(section(quick));
        List<Object> music = new ArrayList<>();
        music.add(heading("Muziek", "mdi:music"));
        if (!media.isEmpty()) {
            Map<String, Object> m = card("media-control");
            m.put("entity", media.get(0));
            music.add(m);
        } else {
            music.add(markdown("Geen speakers gevonden."));
        }
        homeSections.add(section(music));
        views.add(view("Home", "home", "mdi:home", homeSections));

        // 2. Lichten
        List<Object> all = new ArrayList<>();
        all.add(heading("Alle lichten", "mdi:lightbulb-on"));
        for (String l : lights) all.add(tile(l, "light-brightness"));
        for (String s : switches) all.add(tile(s, "toggle"));
        if (all.size() == 1) all.add(markdown("Nog geen lichten gevonden."));
        views.add(view("Lichten", "lichten", "mdi:lightbulb-group", Collections.<Object>singletonList(section(all))));

        // 3. Muziek
        List<Object> mus = new ArrayList<>();
        for (String m : media) {
            Map<String, Object> c = card("media-control");
            c.put("entity", m);
            mus.add(section(Arrays.<Object>asList(c)));
        }
        if (mus.isEmpty()) mus.add(section(Arrays.<Object>asList(markdown("Geen speakers gevonden."))));
        views.add(view("Muziek", "muziek", "mdi:music", mus));

        // 4. Camera's
        List<Object> cams = new ArrayList<>();
        for (String c : cameras) {
            Map<String, Object> pic = card("picture-entity");
            pic.put("entity", c);
            pic.put("camera_view", "auto");
            pic.put("show_state", false);
            cams.add(section(Arrays.<Object>asList(pic)));
        }
        if (cams.isEmpty()) cams.add(section(Arrays.<Object>asList(markdown("Geen camera's gevonden. Voeg er later een toe met ✏️ → **Kaart toevoegen** → Afbeelding-entiteit."))));
        views.add(view("Camera's", "cameras", "mdi:cctv", cams));

        // 5. Foto's: an empty screen to fill yourself
        views.add(view("Foto's", "fotos", "mdi:image-multiple", Collections.<Object>singletonList(section(Arrays.<Object>asList(
            heading("Foto's", "mdi:image"),
            markdown("## Jouw scherm\nTik op ✏️ rechtsboven → **Kaart toevoegen** → **Afbeelding** om een foto toe te voegen.\n"
                + "Ook mooi: **Diavoorstelling**, **Markdown**, **Knop** of een **Kalender**."))))));

        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("title", "Oppo");
        cfg.put("views", views);
        return cfg;
    }

    private static Map<String, Object> view(String title, String path, String icon, List<Object> sections) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("type", "sections");
        v.put("title", title);
        v.put("path", path);
        v.put("icon", icon);
        v.put("max_columns", 3);
        v.put("dense_section_placement", true);
        v.put("sections", sections);
        return v;
    }

    private static Map<String, Object> section(List<Object> cards) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "grid");
        s.put("cards", cards);
        return s;
    }

    private static Map<String, Object> card(String type) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("type", type);
        return c;
    }

    private static Map<String, Object> heading(String text, String icon) {
        Map<String, Object> h = card("heading");
        h.put("heading", text);
        h.put("icon", icon);
        h.put("heading_style", "title");
        return h;
    }

    private static Map<String, Object> markdown(String text) {
        Map<String, Object> m = card("markdown");
        m.put("content", text);
        return m;
    }

    private static Map<String, Object> tile(String entity, String feature) {
        Map<String, Object> t = card("tile");
        t.put("entity", entity);
        if (feature != null) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("type", feature);
            t.put("features", Collections.<Object>singletonList(f));
            if ("light-brightness".equals(feature)) t.put("features_position", "bottom");
        }
        return t;
    }

    private static List<String> list(JSONObject f, String key) {
        List<String> out = new ArrayList<>();
        JSONArray arr = f.optJSONArray(key);
        for (int i = 0; arr != null && i < arr.length(); i++) {
            String id = arr.optString(i, "");
            if (id.matches("[a-z_]+\\.[a-z0-9_]+")) out.add(id);
        }
        return out;
    }

    private static List<String> first(List<String> l, int n) {
        return l.size() <= n ? l : l.subList(0, n);
    }

    // ---- reporting to the settings button -----------------------------------------------------
    private void report(String state, String message) {
        String r = run;
        if (r == null) return;
        try {
            host.setupResult(r, state, message);
        } catch (RuntimeException ignored) {
        }
    }

    private void done(String message) {
        report("success", message);
        run = null;
    }

    private void fail(String message) {
        report("error", message);
        try {
            host.haUnsubscribe(SUB);
        } catch (RuntimeException ignored) {
        }
        run = null;
    }

    void cancel() {
        run = null;
        try {
            host.haUnsubscribe(SUB);
        } catch (RuntimeException ignored) {
        }
    }
}
