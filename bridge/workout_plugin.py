"""fauxmo plugin: an Alexa "smart plug" that runs fixed treadmill actions.
on/off start treadmill.py in the background and return at once (Alexa expects a quick answer).
Only the fixed actions start/end/split exist; nothing Alexa sends is passed to a command."""
import subprocess
import os as _os, sys as _sys  # treaddash: shared config (treaddash_config.py next to this file)
_sys.path.insert(0, _os.path.dirname(_os.path.abspath(__file__)))
from treaddash_config import CFG, APP_DIR, wolf2tcx_args  # noqa: E402,F401

from fauxmo.plugins import FauxmoPlugin

SCRIPT = _os.path.join(APP_DIR, "treadmill.py")
LOG = _os.path.join(CFG["log_dir"], "treadmill.log")
ALLOWED = {"start", "end", "split", "upload", ""}


class WorkoutPlugin(FauxmoPlugin):
    def __init__(self, name: str, port: int, on_cmd: str = "", off_cmd: str = "") -> None:
        if on_cmd not in ALLOWED or off_cmd not in ALLOWED:
            raise ValueError("unknown action")
        self.on_cmd, self.off_cmd, self.state = on_cmd, off_cmd, "off"
        super().__init__(name=name, port=port)

    def _run(self, action: str) -> bool:
        if not action:
            return True
        if action == "end":    # stop a start that is still waiting for the workout
            subprocess.run(["pkill", "-f", f"{SCRIPT} start"], check=False)
        with open(LOG, "a") as log:
            subprocess.Popen([_sys.executable, SCRIPT, action], stdout=log, stderr=log,
                             stdin=subprocess.DEVNULL, start_new_session=True)
        return True

    def on(self) -> bool:
        self.state = "on"
        return self._run(self.on_cmd)

    def off(self) -> bool:
        self.state = "off"
        return self._run(self.off_cmd)

    def get_state(self) -> str:
        return self.state
