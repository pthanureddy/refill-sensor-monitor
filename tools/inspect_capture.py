"""Summarize a single-boot serial capture from the refill monitor."""

import argparse
from collections import Counter
from collections.abc import Iterable
import json
from pathlib import Path
import sys


ADC_BANDS = {"short": (0, 50), "refill": (300, 380), "normal": (465, 560), "open": (970, 1023)}
MODULUS = 2**32


def unsigned(text: str, maximum: int) -> int:
    if not text.isascii() or not text.isdigit() or len(text) > 10:
        raise ValueError("invalid unsigned integer")
    value = int(text)
    if value > maximum:
        raise ValueError(f"value exceeds {maximum}")
    return value


def parse_record(line: str) -> tuple[int, int, str, int]:
    fields = line.rstrip("\r\n").split(",")
    if len(fields) != 6 or fields[:2] != ["LEVEL", "1"]:
        raise ValueError("expected a six-field LEVEL version 1 record")
    sequence = unsigned(fields[2], MODULUS - 1)
    uptime_ms = unsigned(fields[3], MODULUS - 1)
    state = fields[4]
    if state != "invalid" and state not in ADC_BANDS:
        raise ValueError(f"unknown state {state!r}")
    adc = unsigned(fields[5], 1023)
    expected = next((name for name, (low, high) in ADC_BANDS.items() if low <= adc <= high), "invalid")
    if state != expected:
        raise ValueError(f"ADC {adc} indicates {expected}, record says {state}")
    return sequence, uptime_ms, state, adc


def inspect(lines: Iterable[str]) -> dict:
    counts = Counter()
    issues = []
    last = None
    missing = 0
    for number, line in enumerate(lines, start=1):
        if not line.strip():
            continue
        try:
            sequence, uptime, state, adc = parse_record(line)
        except ValueError as exc:
            issues.append({"line": number, "reason": str(exc)})
            continue
        if last is not None:
            distance = (sequence - last["sequence"]) % MODULUS
            if distance == 0 or distance >= MODULUS // 2:
                issues.append({"line": number, "reason": "repeated or out-of-order sequence"})
                continue
            if distance == 1 and state == last["state"]:
                issues.append({"line": number, "reason": "adjacent events repeat the same state"})
                continue
            if distance > 1:
                lost = distance - 1
                missing += lost
                issues.append({"line": number, "reason": f"missing {lost} sequence number(s)"})
        last = {"sequence": sequence, "uptime_ms": uptime, "state": state, "adc": adc}
        counts[state] += 1
    if last is None:
        issues.append({"reason": "no valid records"})
    return {
        "events": sum(counts.values()),
        "state_counts": dict(sorted(counts.items())),
        "missing_events": missing,
        "last": last,
        "issues": issues,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", help="path to a serial capture, or - for standard input")
    args = parser.parse_args()
    try:
        if args.capture == "-":
            report = inspect(sys.stdin)
        else:
            with Path(args.capture).open(encoding="utf-8") as stream:
                report = inspect(stream)
    except (OSError, UnicodeError) as exc:
        parser.exit(2, f"Unable to read capture: {exc}\n")
    print(json.dumps(report, indent=2))
    return int(bool(report["issues"]))


if __name__ == "__main__":
    raise SystemExit(main())
