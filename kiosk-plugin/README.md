# Jarvis Screen

A [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) plugin that turns an old phone or tablet
(Storm's Oppo A52) into a screen for Jarvis 2.0.

```
Oppo mic ──UDP──▶ Jarvis on the Pi (wake word, question, answer)
Oppo screen ◀──── Jarvis: voice, cards, "Hoi Storm"
Face Recognition (Ground Control) ──▶ who is at the screen
```

- **Bubble**: Jarvis is a small round bubble in the corner, over every screen (Compass included).
  Ring colour: green = connected, orange = mic problem, red = no Pi. **Tap** = talk, **hold** = open/close the panel.
- **Say "Hey Jarvis"**: the Pi hears it, the bubble pulses, a dark panel opens with what you said and the answer.
  Jarvis talks on the Oppo, not on the Nest.
- **Jarvis shows things**: lists, numbers, steps, recipes, translations appear as a card in the panel.
- **Face**: when Face Recognition sees you, the screen wakes and Jarvis greets you (once every 30 minutes).
- **Oppo dashboard**: plugin page → **Maak dashboard** builds a dark landscape dashboard "Oppo" in Home Assistant
  from your own devices, with 5 screens: Home, Lichten, Muziek, Camera's, Foto's. Swipe between them with
  Kiosk Satellite's Compass navigation. Edit everything in HA (✏️ → Kaart toevoegen).
- Anything can put a card in the panel: `POST /api/screen/show` with the Jarvis key, for example from Home Assistant.

## Google-style screens (custom page)

Jarvis also serves a Material You screen at `http://<pi-ip>:8790/screen/?s=home` (also `lichten`, `muziek`, `fotos`).
Add each as a Kiosk Satellite Custom Page with **Share Home Assistant connection** on, then put them in Compass.
Tap the pencil to edit: add cards (lights, switches, sensors, music, cameras, weather, scenes, people, photos),
move them, change their size or remove them. The layout is saved in Home Assistant (user data `jarvis_screen_v1`).

## Install

1. **Pi**: run the normal Jarvis update command (see the main README). Nothing else to set.
2. **Ground Control** (face recognition) on the Umbrel, once:
   ```bash
   docker run -d --name ground-control --network host --restart unless-stopped \
     -e HA_URL=http://127.0.0.1:8123 -v ground-control:/data \
     ghcr.io/jxlarrea/kiosk-satellite-ground-control
   ```
3. **Oppo**: install Kiosk Satellite (2026.11.32 or newer) and connect it to Home Assistant.
   - Settings → **Voice Satellite: off** (the plugin uses the mic for Jarvis).
   - Settings → Camera → **Enable camera**.
   - Settings → Ground Control → **Enable Ground Control**, approve the kiosk in the Ground Control page
     (`http://<pi-ip>:10900`, Kiosks), then Vision Match → **Enable Vision Match** → **Enroll a face**.
4. Download **JarvisScreen-plugin.zip** from Releases → *Jarvis Screen plugin* on the Oppo.
   Kiosk Satellite → Settings → Plugin Manager → turn on **Enable Plugins** → Developer Tools →
   **Install from ZIP** → trust → turn **Jarvis Screen** on.
5. On the plugin page fill in **Jarvis address** (`http://192.168.0.249:8790`) and **Jarvis key** (`JARVIS_KEY`).
6. Tap **Maak dashboard**. Then Settings → Navigation → **Compass**: centre = Oppo › Home, left = Lichten and
   Camera's, right = Muziek and Foto's. Settings → Home Assistant → Theme → **Dark**.

The status line at the top of the screen says what's wrong if something is missing (green dot = all good).

## Build

`python3 tools/build.py . --android-platform 35` with an Android SDK (GitHub Actions does it on every push).
`sdk/` and `tools/` come from the Kiosk Satellite plugin template (Apache-2.0).
