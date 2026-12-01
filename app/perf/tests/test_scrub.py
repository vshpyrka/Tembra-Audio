"""Records carry no host name, no home-directory path and no signing team (scrub.py): the `perf-history` branch is
public."""

import re

from tracepulse import scrub
from tracepulse.scrub import machine_id, mask_team, scrub_record, scrub_text, signing_team

REPO = "/Users/alice/Work/Tembra Audio"
TEAM = "A1B2C3D4E5"  # made up: ten capitals and digits, as Apple's team identifiers are


def _record():
    return {
        "machine": {"hostname": "machine-0123abcd", "os": "Darwin 27.0.0", "tool_version": "0.2.0"},
        "checks": [{"name": "java_home", "passed": True, "value": "/Users/alice/Library/Java/temurin-21.jdk/Contents/Home"},
                   {"name": "battery", "passed": True, "value": 87, "limit": 50}],
        "artifacts": [{"kind": "trace", "path": f"{REPO}/app/perf/data/rounds/r1/startup.perfetto-trace"},
                      {"kind": "log", "path": "/Volumes/External/perf/data/rounds/r1/gradle.log"}],
        "failure_reason": f"7: launch failed at {REPO}/app/perf/data/r1 on Alices-MacBook-Pro.local (alices-macbook-pro)",
        "session": {"index": 1, "size": 5},
    }


def test_machine_id_is_a_stable_hash_of_the_hardware_id(monkeypatch):
    monkeypatch.setattr(scrub, "_hardware_id", lambda: "6F1C2D3E-0000-4000-8000-1234567890AB")
    scrub.machine_id.cache_clear()
    first = machine_id()
    scrub.machine_id.cache_clear()
    assert re.fullmatch(r"machine-[0-9a-f]{8}", first)
    assert machine_id() == first
    assert "6f1c2d3e" not in first


def test_machine_id_without_a_hardware_id_names_no_one(monkeypatch):
    monkeypatch.setattr(scrub, "_hardware_id", lambda: None)
    scrub.machine_id.cache_clear()
    try:
        assert machine_id() == "machine-unknown"
    finally:
        scrub.machine_id.cache_clear()


def test_scrub_text_makes_repo_paths_relative_and_shortens_home_paths():
    kw = dict(repo_root=REPO, home="/Users/alice", host="Alices-MacBook-Pro.local", machine="machine-0123abcd")
    assert scrub_text(f"{REPO}/app/perf/data/x.json", **kw) == "app/perf/data/x.json"
    assert scrub_text("/Users/alice/Library/Java", **kw) == "~/Library/Java"
    assert scrub_text("/Users/alice", **kw) == "~"
    assert scrub_text("cache in /home/bob/.gradle and /Users/carol", **kw) == "cache in ~/.gradle and ~"
    assert scrub_text("on ALICES-MACBOOK-PRO", **kw) == "on machine-0123abcd"
    assert scrub_text("/Volumes/External/perf/x", **kw) == "/Volumes/External/perf/x"


def test_scrub_record_leaves_no_host_name_or_home_path_and_keeps_the_input():
    record = _record()
    before = repr(record)
    out = scrub_record(record, repo_root=REPO, home="/Users/alice", host="Alices-MacBook-Pro.local",
                       machine="machine-0123abcd")
    assert repr(record) == before, "the input is not changed"
    text = repr(out)
    assert "/Users/" not in text and "alice" not in text.lower()
    assert out["artifacts"][0]["path"] == "app/perf/data/rounds/r1/startup.perfetto-trace"
    assert out["artifacts"][1]["path"] == "/Volumes/External/perf/data/rounds/r1/gradle.log"
    assert out["checks"][0]["value"] == "~/Library/Java/temurin-21.jdk/Contents/Home"
    assert out["checks"][1] == {"name": "battery", "passed": True, "value": 87, "limit": 50}
    assert out["failure_reason"] == "7: launch failed at app/perf/data/r1 on machine-0123abcd (machine-0123abcd)"
    assert out["session"] == {"index": 1, "size": 5}


def test_the_signing_team_is_masked_where_it_is_known_and_in_any_bundle_identifier():
    kw = dict(repo_root=REPO, home="/Users/alice", host="Alices-MacBook-Pro.local", machine="machine-0123abcd")
    # Xcode's text when the runner cannot be installed: the device bundle identifier is `${BUNDLE_ID}${TEAM_ID}`
    reason = (f"Failed to install embedded profile for com.example.app{TEAM}.perftests.xctrunner : 0xe8008011 "
              f"(This provisioning profile has expired.) for team {TEAM}")
    assert scrub_text(reason, team=TEAM, **kw) == (
        "Failed to install embedded profile for com.example.app<team>.perftests.xctrunner : 0xe8008011 "
        "(This provisioning profile has expired.) for team <team>")
    # on a machine without Config.xcconfig the team is not known: the bundle identifier's suffix still goes
    assert scrub_text(reason, **kw) == (
        "Failed to install embedded profile for com.example.app<team>.perftests.xctrunner : 0xe8008011 "
        f"(This provisioning profile has expired.) for team {TEAM}")
    assert mask_team(f"Unable to launch audio.example.app{TEAM}") == "Unable to launch audio.example.app<team>"


def test_what_is_not_a_signing_team_is_left_alone():
    for text in ("com.example.app.perftests.xctrunner", "audio.tembra.perf.EffectsJourneyBenchmark#effectsJourney",
                 "device 00008110-001049660E3A401E", "serial 19021FDEE001AH", "org.junit.ComparisonFailure",
                 "app/perf/data/rounds/20261130T191246Z_013-track-effects/perf.xcresult",
                 "com.android.permissioncontroller:id/permission_allow_button", "0xe8008011"):
        assert mask_team(text) == text
        assert mask_team(text, TEAM) == text


def test_scrub_record_masks_the_team_in_every_string():
    record = _record()
    record["failure_reason"] = f"1: Unable to launch com.example.app{TEAM}.perftests.xctrunner"
    record["checks"].append({"name": "signing", "passed": False, "value": f"team {TEAM}"})
    out = scrub_record(record, repo_root=REPO, home="/Users/alice", host="Alices-MacBook-Pro.local",
                       machine="machine-0123abcd", team=TEAM)
    assert TEAM not in repr(out)
    assert out["failure_reason"] == "1: Unable to launch com.example.app<team>.perftests.xctrunner"
    assert out["checks"][-1]["value"] == "team <team>"


def test_signing_team_reads_the_xcconfig_and_is_empty_without_one(tmp_path):
    assert signing_team(str(tmp_path)) == ""
    folder = tmp_path / "iosApp" / "Configuration"
    folder.mkdir(parents=True)
    (folder / "Config.xcconfig").write_text(f"// local signing\nBUNDLE_ID = com.example.app\nTEAM_ID = {TEAM}\n")
    assert signing_team(str(tmp_path)) == TEAM
