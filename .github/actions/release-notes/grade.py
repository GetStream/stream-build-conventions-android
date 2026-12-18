"""Grade proposed release notes: a score out of 100 and a color.

Measured points come from the notes and the facts. Judged points and the behavior-change gate come
from one model call with JUDGE.md. A failed gate caps the score at 59, or below YELLOW if that is
lower, so it is never above red.

    green   score >= GREEN   publish without review
    yellow  score >= YELLOW  a person reviews before publishing
    red     below YELLOW     a person reviews before publishing
"""

import json
import os
import re
import subprocess

GREEN = 85
YELLOW = 60
GATE_CAP = 59
JUDGE_PATH = os.path.join(os.path.dirname(__file__), "JUDGE.md")

ENTRY_WORDS = 35
CEILING = 600
INTERNAL_LABELS = {"pr:internal", "pr:ci", "pr:test"}
USER_LABELS = {"pr:bug", "pr:new-feature", "pr:improvement", "pr:breaking-change"}

JUDGE_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "required": ["behavior_changes", "upgrade_safety", "scannability", "specificity", "findings"],
    "properties": {
        "behavior_changes": {
            "type": "array",
            "items": {
                "type": "object",
                "additionalProperties": False,
                "required": ["pr", "change", "disclosed"],
                "properties": {
                    "pr": {"type": "integer"},
                    "change": {"type": "string"},
                    "disclosed": {"type": "boolean"},
                },
            },
        },
        "upgrade_safety": {"type": "integer"},
        "scannability": {"type": "integer"},
        "specificity": {"type": "integer"},
        "findings": {"type": "array", "items": {"type": "string"}},
    },
}
JUDGED_MAX = {"upgrade_safety": 25, "scannability": 15, "specificity": 10}


def color(score, green=GREEN, yellow=YELLOW):
    return "green" if score >= green else "yellow" if score >= yellow else "red"


def is_internal(pr):
    login = (pr.get("author") or {}).get("login", "")
    return bool(INTERNAL_LABELS & set(pr["labels"])) or login.startswith("app/") or login.endswith("[bot]")


def outside_table(markdown):
    """The rendered notes without the upgrade table, which is never cut for length."""
    return re.sub(r"^## Upgrade notes.*?(?=^## |\Z)", "", markdown, flags=re.S | re.M)


def brevity(notes, rendered):
    from cleanup import readable_words

    words = readable_words(outside_table(rendered))
    ceiling = 15 if words <= CEILING else 10 if words <= 700 else 5 if words <= 850 else 0
    long_entries = [i["text"] for i in notes["items"]
                    if i["section"] != "internal" and len(i["text"].split()) > ENTRY_WORDS]
    return {"score": max(0, ceiling - len(long_entries)), "max": 15, "words": words, "long_entries": len(long_entries)}


def concision(notes, user_facing):
    texts = [f"{n['change']} {n['what_to_do']}" for n in notes["upgrade_notes"]]
    texts += [i["text"] for i in notes["items"] if i["section"] != "internal"]
    per_pr = sum(len(t) for t in texts) / max(1, len(user_facing))
    per_pr_pts = 4 if per_pr <= 250 else 3 if per_pr <= 350 else 2 if per_pr <= 450 else 1 if per_pr <= 600 else 0
    entry_prs = [n for i in notes["items"] if i["section"] != "internal" for n in i["prs"]]
    repeated = len({n for n in entry_prs if entry_prs.count(n) > 1})
    no_action = sum(1 for n in notes["upgrade_notes"] if re.match(r"^\s*none\.?\s*$", n["what_to_do"], re.I))
    score = per_pr_pts + max(0, 3 - repeated) + (3 if not no_action else 0)
    return {"score": score, "max": 10, "chars_per_pr": round(per_pr), "repeated_links": repeated}


def classification(notes, prs):
    by_number = {pr["number"]: pr for pr in prs}
    placed = {}
    for item in notes["items"]:
        for n in item["prs"]:
            placed.setdefault(n, set()).add(item["section"])
    misplaced = []
    for n, sections in placed.items():
        pr = by_number.get(n)
        if not pr:
            continue
        if is_internal(pr) and sections - {"internal"}:
            misplaced.append(n)
        elif USER_LABELS & set(pr["labels"]) and sections == {"internal"}:
            misplaced.append(n)
    return {"score": max(0, 10 - 2 * len(misplaced)), "max": 10, "misplaced": sorted(misplaced)}


API_NAME = re.compile(r"`([A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*)(?:\(\))?`")


def unknown_api_names(rendered, tag):
    """Backticked API names that do not occur in the sources at the tag."""
    names = set()
    for name in API_NAME.findall(rendered):
        if name.islower() and "_" not in name and "." not in name:
            continue  # a plain word
        if "." in name and all(re.fullmatch(r"[a-z_][a-z0-9_]*", part) for part in name.split(".")):
            continue  # a package name
        if name.isupper() and "_" not in name:
            continue
        names.add(name)
    unknown = []
    for name in sorted(names):
        leaf = name.split(".")[-1]
        found = subprocess.run(["git", "grep", "-q", "-w", "-F", leaf, tag, "--",
                                "*.kt", "*.api", "*.xml", "*.kts", "*.proto"], capture_output=True)
        if found.returncode == 1:
            unknown.append(name)
    return unknown


def judge_input(rendered, facts):
    keys = ("release", "pull_requests", "public_api_removals", "default_value_changes",
            "manifest_changes", "proguard_changes", "dependency_changes")
    return {"notes": rendered, **{k: facts[k] for k in keys if k in facts}}


def grade(notes, rendered, facts, prs, tag, judge, green=GREEN, yellow=YELLOW):
    """Return the grade report for `notes`, which already passed validation."""
    user_facing = [pr for pr in prs if not is_internal(pr)]
    measured = {
        "brevity": brevity(notes, rendered),
        "concision": concision(notes, user_facing),
        "classification": classification(notes, prs),
        # Headings and contributors come from the renderer, so they are always consistent and complete.
        "consistency": {"score": 10, "max": 10},
        "credit": {"score": 5, "max": 5},
    }
    judged = judge([{"role": "user", "content": json.dumps(judge_input(rendered, facts))}])
    points = {k: max(0, min(top, int(judged[k]))) for k, top in JUDGED_MAX.items()}
    undisclosed = [c for c in judged["behavior_changes"] if not c["disclosed"]]
    unknown = unknown_api_names(rendered, tag)
    gates = {
        "behavior changes disclosed": not undisclosed,
        "API names exist": not unknown,
    }
    raw = sum(points.values()) + sum(m["score"] for m in measured.values())
    # Below `yellow` as well, so a failed gate stays red when a caller lowers the thresholds.
    score = min(raw, GATE_CAP, yellow - 1) if not all(gates.values()) else raw
    return {
        "score": score,
        "raw": raw,
        "color": color(score, green, yellow),
        "gates": gates,
        "judged": points,
        "measured": measured,
        "undisclosed": undisclosed,
        "unknown_api_names": unknown,
        "findings": judged["findings"],
    }


def feedback(report):
    """The message that asks for a rewrite after a grade that is not green."""
    lines = [f"A reviewer graded these notes {report['score']}/100 ({report['color']}). Rewrite them to fix:"]
    lines += [f"- Behavior change not disclosed as an upgrade note (#{c['pr']}): {c['change']}"
              for c in report["undisclosed"]]
    lines += [f"- `{name}` does not exist in the code; name the real API or drop the backticks"
              for name in report["unknown_api_names"]]
    lines += [f"- {finding}" for finding in report["findings"]]
    lines += measured_feedback(report["measured"])
    return "\n".join(lines)


def measured_feedback(measured):
    """One line for each measured part that lost points, saying what cost them."""
    lines = []
    brevity, concision, placed = measured["brevity"], measured["concision"], measured["classification"]
    if brevity["score"] < brevity["max"]:
        if brevity["words"] > CEILING:
            lines.append(f"- The page is {brevity['words']} words outside the upgrade table; merge related "
                         f"entries to get under {CEILING}.")
        if brevity["long_entries"]:
            lines.append(f"- Entries over {ENTRY_WORDS} words: {brevity['long_entries']}; shorten them.")
    if concision["score"] < concision["max"]:
        if concision["chars_per_pr"] > 250:
            lines.append(f"- Entries average {concision['chars_per_pr']} characters per user-facing pull "
                         "request; keep only the specifics that matter to an app.")
        if concision["repeated_links"]:
            lines.append(f"- Pull requests cited by more than one entry: {concision['repeated_links']}; "
                         "merge those entries.")
    if placed["misplaced"]:
        numbers = ", ".join(f"#{n}" for n in placed["misplaced"])
        lines.append(f"- Wrong section for {numbers}: internal pull requests belong in `internal`, "
                     "user-facing ones outside it.")
    return lines


def one_line(report):
    """A short summary for a notification."""
    issues = [f"#{c['pr']} not disclosed" for c in report["undisclosed"]]
    issues += [f"unknown `{n}`" for n in report["unknown_api_names"]]
    issues += report["findings"]
    return "; ".join(issues[:3]).replace("\n", " ") or "no findings"


def report_markdown(report):
    mark = {"green": "🟢", "yellow": "🟡", "red": "🔴"}[report["color"]]
    lines = [f"{mark} **{report['score']}/100 ({report['color']})**"
             + (f", capped from {report['raw']} by a failed gate" if report["score"] != report["raw"] else ""), ""]
    lines += ["| Part | Points |", "|---|---|"]
    for key, top in JUDGED_MAX.items():
        lines.append(f"| {key.replace('_', ' ').capitalize()} (judged) | {report['judged'][key]} / {top} |")
    for key, part in report["measured"].items():
        lines.append(f"| {key.capitalize()} | {part['score']} / {part['max']} |")
    lines += ["", "**Gates:** " + ", ".join(f"{name} {'✓' if ok else '✗'}" for name, ok in report["gates"].items())]
    if report["undisclosed"]:
        lines += ["", "**Not disclosed:**"] + [f"- #{c['pr']}: {c['change']}" for c in report["undisclosed"]]
    if report["unknown_api_names"]:
        lines += ["", "**Unknown API names:** " + ", ".join(f"`{n}`" for n in report["unknown_api_names"])]
    if report["findings"]:
        lines += ["", "**Findings:**"] + [f"- {f}" for f in report["findings"]]
    return "\n".join(lines) + "\n"
