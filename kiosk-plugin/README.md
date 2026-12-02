# Jarvis Screen

A [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) plugin that turns an old phone or tablet
(Storm's Oppo A52) into a screen for Jarvis 2.0.

```
Oppo mic ──UDP──▶ Jarvis on the Pi (wake word, question, answer)
Oppo screen ◀──── Jarvis: voice, cards, "Hoi Storm"
Face Recognition (Ground Control) ──▶ who is at the screen
```

- **Say "Hey Jarvis"** (or the wake word chosen on the Jarvis page). The Pi hears it, the Oppo beeps,
  Jarvis answers on the Oppo's speaker, not on the Nest.
- **Jarvis shows things**: lists, numbers, steps, recipes, translations appear as a card.
  Ask *"laat zien..."* / *"toon op het scherm..."*, or Jarvis decides by itself when reading beats listening.
  Also when you ask on the round board, the card still shows on the Oppo.
- **Face**: when Face Recognition sees you, the screen wakes, says *Hoi Storm* and Jarvis greets you
  (once every 30 minutes). Jarvis knows who is in front of the screen.
- **Praat met Jarvis** button: talk without the wake word. **Dashboard** switches to the HA dashboard; the small **Jarvis** button in the corner switches back.
- Anything can put a card on the screen: `POST /api/screen/show` with the Jarvis key, for example from Home Assistant.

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

The status line at the top of the screen says what's wrong if something is missing (green dot = all good).

## Build

`python3 tools/build.py . --android-platform 35` with an Android SDK (GitHub Actions does it on every push).
`sdk/` and `tools/` come from the Kiosk Satellite plugin template (Apache-2.0).
