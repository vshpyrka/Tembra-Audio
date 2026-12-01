"""Records carry no host name, no home-directory path and no signing team.

Round records are pushed to `perf-history`, which is public. `scrub_record` cleans a record before it is
written anywhere: a path under the repository becomes repository-relative, any other home-directory path
becomes `~/...`, the host name (and its first DNS label) becomes `machine_id()`, a stable hash of the
machine's hardware id that names no one, and the Apple signing team becomes `<team>`. The team reaches a
record through Xcode's and the phone's error texts: the project builds the device bundle identifier as
`${BUNDLE_ID}${TEAM_ID}`, so a failure to install or launch names it (a failed round's `failure_reason`)."""

import functools
import hashlib
import os
import re
import subprocess
import sys
from typing import Any, Dict, Optional

HOME_PATH = re.compile(r"/(?:Users|home)/[^/\s\"']+(/|(?=[\s\"']|$))")

TEAM_MASK = "<team>"

# A reverse-DNS identifier directly followed by a team's ten capitals and digits: `com.example.app` + `A1B2C3D4E5`.
# It holds wherever the team is not known (a record written on a machine without `Config.xcconfig`).
TEAM_IN_BUNDLE_ID = re.compile(r"\b((?:[a-z][a-z0-9-]*\.)+[a-z][a-z0-9-]*)[A-Z0-9]{10}(?![A-Za-z0-9])")


def shorten_home(text: str) -> str:
    """`/Users/<name>/x` and `/home/<name>/x` become `~/x`; a bare `/Users/<name>` becomes `~`."""
    return HOME_PATH.sub(lambda m: "~/" if m.group(1) else "~", text)


def _hardware_id() -> Optional[str]:
    """The Mac's IOPlatformUUID or Linux's /etc/machine-id; None when neither can be read."""
    try:
        if sys.platform == "darwin":
            out = subprocess.run(["ioreg", "-rd1", "-c", "IOPlatformExpertDevice"],
                                 capture_output=True, text=True, timeout=10).stdout
            found = re.search(r'"IOPlatformUUID"\s*=\s*"([^"]+)"', out)
            return found.group(1) if found else None
        with open("/etc/machine-id") as fh:
            return fh.read().strip() or None
    except (OSError, subprocess.SubprocessError):
        return None


@functools.lru_cache(maxsize=None)
def machine_id() -> str:
    """`machine-` and 8 hex digits of a hash of the hardware id: the same on every round of one machine."""
    hardware = _hardware_id()
    if not hardware:
        return "machine-unknown"
    return "machine-" + hashlib.sha256(f"tracepulse:{hardware}".encode()).hexdigest()[:8]


def signing_team(app_root: str) -> str:
    """`TEAM_ID` of `iosApp/Configuration/Config.xcconfig` under the Gradle root; "" where there is none."""
    try:
        with open(os.path.join(app_root, "iosApp", "Configuration", "Config.xcconfig")) as fh:
            for line in fh:
                key, _, value = line.strip().partition("=")
                if key.strip() == "TEAM_ID":
                    return value.strip()
    except OSError:
        pass
    return ""


def mask_team(text: str, team: str = "") -> str:
    """The signing team as `<team>`: every occurrence of a known one, and the suffix of any bundle identifier."""
    if team:
        text = text.replace(team, TEAM_MASK)
    return TEAM_IN_BUNDLE_ID.sub(lambda m: m.group(1) + TEAM_MASK, text)


def scrub_text(text: str, repo_root: str, home: str, host: str, machine: str, team: str = "") -> str:
    """One string with the repository prefix removed, home paths shortened, the host name and the team replaced."""
    text = mask_team(text, team)
    if repo_root:
        text = text.replace(repo_root.rstrip("/") + "/", "")
    for term in sorted({host, host.split(".")[0]} - {""}, key=len, reverse=True):
        text = re.sub(re.escape(term), machine, text, flags=re.IGNORECASE)
    if home and home != "/":
        home = home.rstrip("/")
        text = re.sub(re.escape(home) + r"(?=/|$|[\s\"'])", "~", text)
    return shorten_home(text)


def scrub_record(data: Dict[str, Any], repo_root: str, home: str, host: str, machine: str,
                 team: str = "") -> Dict[str, Any]:
    """A cleaned copy of a record dict: every string value goes through `scrub_text`; the input is unchanged."""

    def clean(value: Any) -> Any:
        if isinstance(value, str):
            return scrub_text(value, repo_root, home, host, machine, team)
        if isinstance(value, list):
            return [clean(v) for v in value]
        if isinstance(value, dict):
            return {k: clean(v) for k, v in value.items()}
        return value

    return clean(data)


def default_scrub(data: Dict[str, Any], repo_root: str, team: str = "") -> Dict[str, Any]:
    """`scrub_record` with this machine's home, host name and `machine_id()`, and the signing team if known."""
    import socket
    return scrub_record(data, repo_root, os.path.expanduser("~"), socket.gethostname(), machine_id(), team)
