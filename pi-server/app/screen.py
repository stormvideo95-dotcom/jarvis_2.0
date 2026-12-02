"""The Jarvis Screen: Storm's Oppo A52 running Kiosk Satellite with the Jarvis Screen plugin.

The plugin streams the Oppo's mic to the Pi (own UDP port, same packets as the board),
long-polls /api/screen/events for what to do (play Jarvis' voice, show a card, listen...)
and reports who Face Recognition sees at the screen.
"""
import itertools
import threading
import time
from collections import deque

BOOT = str(int(time.time()))          # changes when Jarvis restarts, so the plugin resyncs
ONLINE_S = 45                         # plugin polls at least every 25 s

_cond = threading.Condition()
_events: deque = deque(maxlen=60)
_ids = itertools.count(1)
_last_id = 0

state = {"last_seen": 0.0, "device": "", "ip": None,
         "person": "", "name": "", "since": 0.0}
_greeted: dict = {}                   # name -> time we last said hi
GREET_AGAIN_S = 30 * 60

_speaking_until = 0.0
_speaking_text = ""
_cancel = threading.Event()

origin = threading.local()            # origin.screen = True while handling a command from the screen


# ---- events for the plugin ----------------------------------------------------------
def push(kind: str, **data):
    global _last_id
    with _cond:
        _last_id = next(_ids)
        _events.append({"id": _last_id, "type": kind, "time": time.strftime("%H:%M:%S"), **data})
        _cond.notify_all()


def wait(after: int, boot: str, timeout: float = 25.0) -> dict:
    """Long poll: events newer than `after`, or an empty list after `timeout` seconds."""
    state["last_seen"] = time.time()
    if boot != BOOT or after < 0 or after > _last_id:
        return {"boot": BOOT, "last": _last_id, "events": []}
    end = time.time() + timeout
    with _cond:
        while True:
            new = [e for e in _events if e["id"] > after]
            left = end - time.time()
            if new or left <= 0:
                state["last_seen"] = time.time()
                return {"boot": BOOT, "last": _last_id, "events": new}
            _cond.wait(left)


def online() -> bool:
    return time.time() - state["last_seen"] < ONLINE_S


def from_screen() -> bool:
    return bool(getattr(origin, "screen", False)) and online()


# ---- Jarvis' voice on the screen ---------------------------------------------------------
def speak(url: str, seconds: float, text: str, then=None):
    """Let the Oppo play Jarvis' answer; run `then` when it is done (unless "stop" was said)."""
    global _speaking_until, _speaking_text
    _cancel.clear()
    _speaking_until = time.time() + seconds + 1.0
    _speaking_text = text
    push("say", url=url, text=text, seconds=round(seconds, 2))

    def done():
        global _speaking_until, _speaking_text
        stopped = _cancel.wait(seconds + 1.2)
        _speaking_until = 0.0
        _speaking_text = ""
        if not stopped and then is not None:
            then()
    threading.Thread(target=done, daemon=True).start()


def talking():
    return _speaking_text if time.time() < _speaking_until else None


def stop_speaking():
    global _speaking_until
    if time.time() < _speaking_until:
        _cancel.set()
        _speaking_until = 0.0
        push("stop")


# ---- cards -------------------------------------------------------------------------------
def _clip(value, n):
    return str(value or "").strip()[:n]


def show(card) -> bool:
    """Show a card from the AI: {"title", "big", "text", "items": [...]}."""
    if not isinstance(card, dict):
        return False
    items = card.get("items") if isinstance(card.get("items"), list) else []
    clean = {"title": _clip(card.get("title"), 60), "big": _clip(card.get("big"), 24),
             "text": _clip(card.get("text"), 400), "items": [_clip(i, 80) for i in items[:8] if _clip(i, 80)]}
    if not any((clean["title"], clean["big"], clean["text"], clean["items"])):
        return False
    push("card", **clean)
    return True


def reply(heard: str, said: str):
    push("reply", heard=_clip(heard, 300), said=_clip(said, 600))


# ---- who is at the screen ------------------------------------------------------------------
def face(event: str, name: str, person: str = "") -> str | None:
    """Face Recognition on the Oppo. Returns a greeting to say, or None."""
    name = _clip(name, 40)
    if event == "arrived" and name:
        state.update(name=name, person=_clip(person, 60), since=time.time())
        last = _greeted.get(name.lower(), 0)
        if time.time() - last > GREET_AGAIN_S:
            _greeted[name.lower()] = time.time()
            hour = time.localtime().tm_hour
            hello = "Goeiemorgen" if 5 <= hour < 12 else "Goeiemiddag" if hour < 18 else "Goeienavond"
            return f"{hello} {name.split()[0]}."
    elif event == "left" and name and name == state["name"]:
        state.update(name="", person="", since=0.0)
    return None


def prompt_block() -> str:
    if not online():
        return ""
    who = state["name"]
    lines = ["\n\nJe hebt een scherm (de Oppo van Storm). Je mag iets laten ZIEN op dat scherm door een extra veld",
             '"show" toe te voegen aan je JSON: {"say": ..., "action": ..., "show": {"title": "<kort>",',
             '"big": "<groot getal of woord, optioneel>", "text": "<uitleg, optioneel>", "items": ["<lijstje, optioneel>"]}}.',
             'Gebruik "show" wanneer iets beter te lezen is dan te horen (lijstjes, recepten, getallen, stappen,',
             'vertalingen, uitleg) of als Storm vraagt om iets te tonen ("laat zien", "toon", "op het scherm").',
             'Anders "show": null. "say" blijft kort; de details mogen in "show".']
    if who:
        lines.append(f"Aan het scherm staat nu: {who}. Spreek die persoon aan bij naam als dat natuurlijk is.")
    return "\n".join(lines)


def status() -> dict:
    return {"online": online(), "at_screen": state["name"] or None,
            "last_seen": time.strftime("%H:%M:%S", time.localtime(state["last_seen"])) if state["last_seen"] else None}
