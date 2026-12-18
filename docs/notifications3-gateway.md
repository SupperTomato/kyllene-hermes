# Notifications, round 3: what the gateway side needs

Nothing here is applied to any gateway. Luna works without all of it; each part only adds something.

## Push through shell hooks (Settings › Notifications › More notification settings › Push through shell hooks)

With no Luna plugin on the gateway, Hermes' own shell hooks can tell the phone when a reply finished, a turn waits
on an approval or a question, or a Kanban card finished or got blocked. The hook posts only ids to the phone's own ntfy
topic (`hp-` and 32 random hex digits, made by the app); the phone reads the rest over its signed-in connection.
Nothing the agent said, no command and no question crosses ntfy.

1. Turn the switch on in the app. It shows the `hooks:` block with this phone's topic URL; copy it.
2. On the gateway's computer save the script below as `~/.hermes/hooks/kyllene-hook-push.py` (the file name is shared with the original Kyllene app's setup, so one hook serves both).
3. Add the copied block to `~/.hermes/config.yaml` (merge with any `hooks:` you already have) and restart the gateway.
   A gateway skips shell hooks it hasn't been allowed to run: approve them once at a CLI prompt, or start it with
   `--accept-hooks` / `HERMES_ACCEPT_HOOKS=1` (or `hooks_auto_accept: true` in the config).

```yaml
hooks:
  on_session_end:
    - command: "python3 ~/.hermes/hooks/kyllene-hook-push.py https://ntfy.sh/hp-<32 hex digits>"
      timeout: 10
  on_human_input_request:
    - command: "python3 ~/.hermes/hooks/kyllene-hook-push.py https://ntfy.sh/hp-<32 hex digits>"
      timeout: 10
  kanban_task_completed:
    - command: "python3 ~/.hermes/hooks/kyllene-hook-push.py https://ntfy.sh/hp-<32 hex digits>"
      timeout: 10
  kanban_task_blocked:
    - command: "python3 ~/.hermes/hooks/kyllene-hook-push.py https://ntfy.sh/hp-<32 hex digits>"
      timeout: 10
```

What the phone does with each event (`Notify3HookListener`):

- `on_session_end` of a chat the app runs (`platform` `tui`/`gui`) that completed: the chat's last reply, through the
  same rules as any finished reply (muting, Desktop messages, quiet hours). Telegram, cron and other platforms' turns,
  and turns the user stopped, are dropped.
- `on_human_input_request` (`approval` or `clarify`): "Hermes needs you", opening the chat to answer.
- `kanban_task_completed` / `kanban_task_blocked`: the card is read and told like the Kanban alerts (when those are on).

The same event told by the live connection first isn't told again. The script exits 0 and prints nothing whatever
happens, so it never blocks or changes a turn. Standard library only:

```python
#!/usr/bin/env python3
"""Luna push through Hermes shell hooks: posts a content-free event to the phone's ntfy topic.

Hermes runs this for the hooks listed in config.yaml (on_session_end, on_human_input_request,
kanban_task_completed, kanban_task_blocked) with the hook's JSON on stdin. Only ids cross ntfy: the hook's name,
the profile, the session or Kanban card, and a few flags. Never the reply, the command or the question; the phone
reads those itself over its own signed-in connection.

Usage (in config.yaml, as Settings > Notifications > More notification settings shows it):
    python3 ~/.hermes/hooks/kyllene-hook-push.py https://ntfy.sh/hp-<32 hex digits>

Standard library only. Always exits 0 and prints nothing, so it never blocks or changes a turn.
"""
import json
import re
import sys
import urllib.request

TOPIC_URL = re.compile(r"^https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/hp-[0-9a-f]{32}$")
EXTRA_KEYS = ("platform", "completed", "interrupted", "failed", "kind", "request_id", "turn_id", "board", "task_id")


def slim(event: dict) -> dict:
    extra = event.get("extra") if isinstance(event.get("extra"), dict) else {}
    out = {
        "hook_event_name": event.get("hook_event_name"),
        "profile": event.get("profile") or "default",
        "session_id": event.get("session_id") or "",
        "extra": {k: extra[k] for k in EXTRA_KEYS if k in extra and isinstance(extra[k], (str, bool, int))},
    }
    # Kanban hooks name the card in their kwargs, which Hermes puts under extra.
    for key in ("task_id", "board"):
        value = event.get(key) or extra.get(key)
        if isinstance(value, str) and value:
            out[key] = value
    return out


def main() -> int:
    if len(sys.argv) != 2 or not TOPIC_URL.match(sys.argv[1]):
        return 0
    try:
        event = json.loads(sys.stdin.read() or "{}")
    except ValueError:
        return 0
    if not isinstance(event, dict) or event.get("hook_event_name") not in (
        "on_session_end", "on_human_input_request", "kanban_task_completed", "kanban_task_blocked",
    ):
        return 0
    body = json.dumps(slim(event), separators=(",", ":")).encode()
    request = urllib.request.Request(sys.argv[1], data=body, method="POST", headers={"Content-Type": "application/json"})
    try:
        urllib.request.urlopen(request, timeout=8).read()
    except Exception:
        pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
```

## Desktop messages: "When away" (optional gateway patch)

Hermes keeps which client the user was last active at (`gateway/session_presence.py`) but only hands it to plugins.
Without a change Luna guesses: a reply to a prompt sent from another device notifies when that prompt is over
5 minutes old (Hermes' own `active_seconds` default). With the patch below the gateway answers `client.presence` and
the phone asks it instead. Check `authority` against the transport's real attribute before applying.

```diff
--- a/tui_gateway/methods_voice.py
+++ b/tui_gateway/methods_voice.py
@@ -456,6 +456,31 @@ def _(rid, params: dict) -> dict:
     return _ok(rid, {})
 
 
+ACTIVE_SECONDS = 300
+
+
+@method("client.presence")
+def _(rid, params: dict) -> dict:
+    """Whether the user is active at a client OTHER than the caller (input within ACTIVE_SECONDS), from the
+    presence Hermes already keeps (gateway/session_presence.py). Read-only; names and kinds are the labels the
+    clients chose, never an authentication."""
+    from gateway.session_presence import active_clients
+    caller = _caller_transport()
+    authority = getattr(caller, "authority", None)
+    if authority is None:
+        return _ok(rid, {"active": False, "clients": []})
+    others = []
+    for entry in active_clients(authority):
+        if entry.get("transport_id") == id(caller):
+            continue
+        others.append({"kind": entry.get("kind"), "idle_seconds": entry.get("idle_seconds")})
+    active = any(c["idle_seconds"] is not None and c["idle_seconds"] < ACTIVE_SECONDS for c in others)
+    return _ok(rid, {"active": active, "clients": others})
+
+
 @method("ping")
 def _(rid, params: dict) -> dict:
     """Cheapest liveness probe, answered on the WS reader thread (works while every agent is mid-turn)

--- a/gateway/session_presence.py
+++ b/gateway/session_presence.py
@@ -249,7 +249,7 @@ def _client_entry(transport, seen_here) -> dict:
     identity = getattr(transport, 'client_identity', None) or {}
     idle, basis, can_alert = seen_here or (None,) * 3
     return {'name': identity.get('name'), 'kind': identity.get('kind'), 'idle_seconds': idle,
-            'basis': basis, 'can_alert': can_alert}
+            'basis': basis, 'can_alert': can_alert, 'transport_id': id(transport)}
 
 
 def viewers(authority, session_id) -> list[dict]:
```

## The gateway's own Inbox

Nothing needed: Hermes 1.0's session authority answers `inbox.list` / `inbox.read`, and Luna's Inbox reads it
first, falling back to herald-push on older gateways.
