#!/usr/bin/env python3
"""Summarize exact disposable Studio/Platform lifecycle tags without raw payloads."""
from collections import Counter
import re
import sys

PACKAGES = (
    "studio.gba.app.dialogueqa",
    "studio.gba.app.dialogueqa.test",
    "com.android.documentsui",
    "com.google.android.documentsui",
    "com.android.systemui",
)
TAGS = (
    "am_proc_start", "am_proc_died", "am_anr", "am_crash", "wm_create_activity",
    "wm_resume_activity", "wm_finish_activity", "wm_destroy_activity",
)
EVENT = re.compile(r"^[VDIWEF]/(\w+)\s*\(\s*\d+\):\s*(.*)$")
IDENTIFIER = re.compile(r"[A-Za-z0-9_.:$]+(?:/[A-Za-z0-9_.:$]+)?")
# Match only exact whole structured fields, not arbitrary message fragments or
# a different package ending in a visually similar name.
OWNER = re.compile(r"^(?:" + "|".join(re.escape(x) for x in sorted(PACKAGES, key=len, reverse=True)) +
                   r")(?=$|[:/])")


def summarize(lines):
    events = Counter()
    for line in lines:
        match = EVENT.match(line)
        if not match or match[1] not in TAGS or len(match[2]) > 4096:
            continue
        fields = match[2].strip().removeprefix("[").removesuffix("]").split(",")
        owners = set()
        for field in fields:
            field = field.strip()
            if IDENTIFIER.fullmatch(field):
                owner = OWNER.match(field)
                if owner:
                    owners.add(owner[0])
        events.update((package, match[1]) for package in owners)
    return events


def main():
    events = summarize(sys.stdin)
    if not events:
        print("No matching package lifecycle events in bounded guest buffer.")
    for package in PACKAGES:
        values = [f"{tag}={events[package, tag]}" for tag in TAGS if events[package, tag]]
        if values:
            print(package, " ".join(values))


if __name__ == "__main__":
    main()
