# Refill Sensor Monitor

Arduino Uno R3 firmware monitors a two-wire, resistor-supervised level switch. A simple dry contact can say whether a container needs refilling; this circuit also gives distinguishable readings for a disconnected lead and a short to ground. The intended user is someone diagnosing a refill station through its USB serial port.

The repository contains an independent, AI-assisted portfolio implementation. The firmware was built for the ATmega328P and exercised in software emulation. The electrical design is a reference circuit. No physical installation, calibration or field trial has been performed.

## Circuit and behavior

Use the Uno's default AVcc ADC reference. A0 is the junction below. Put the two remote resistors at the switch end of the cable to distinguish a cable disconnect from an open switch.

```text
Uno 5 V ---[10 kΩ]---+---- A0
                     |
                     +----- sense lead -----+----[10 kΩ]------------+
                                            |                       |
                                            +----[10 kΩ]---switch---+
                                                                    |
Uno GND ------------------ return lead -----------------------------+
```

The switch closes when a refill is needed. With the switch open and the remote unit connected, the 10 kΩ pull-up and 10 kΩ return put A0 at approximately half the supply voltage. Closing the switch puts the two return resistors in parallel (5 kΩ), moving A0 to roughly one-third of the supply. An unplugged remote unit leaves A0 pulled high. A short from the sense lead to ground pulls it low.

| Input at A0 (10-bit code) | Report | Operator interpretation |
| --- | --- | --- |
| 0–50 | short | Inspect the sense and return leads for a short. |
| 300–380 | refill | The connected switch has closed. |
| 465–560 | normal | The connected switch is open. |
| 970–1023 | open | Inspect the connector and continuity of the return lead. |
| Other readings | invalid | Check resistor values and connections against the drawing. |

The firmware polls every 20 ms. It confirms a new class after at least 200 ms in that class, then lights the built-in LED for refill or fault states. The LED is off at boot and in normal operation. A stable state produces one serial event; jitter inside a band produces no additional events. The thresholds are design choices for a nominal 5 V setup. Faults that mimic a valid resistance cannot be distinguished with this circuit. Cable resistance, ADC noise, resistor tolerance and LED behavior on an actual assembly still require bench measurement.

## Build and test

Requires Arduino CLI 1.6.0, Arduino AVR Boards 1.8.6, a C++11 compiler for native tests, Node.js 22+, and Python 3.11+. Commands below use a POSIX shell from the repository root.

```sh
arduino-cli core update-index
arduino-cli core install arduino:avr@1.8.6
arduino-cli compile --fqbn arduino:avr:uno --output-dir build/uno firmware/refill_monitor

g++ -std=c++11 -Wall -Wextra -Werror -pedantic firmware/refill_monitor/level_monitor.cpp tests/native.cpp -o build/native-tests
./build/native-tests

npm ci
npm test
python -m unittest discover -s tests -p 'test_*.py' -v
python tools/inspect_capture.py examples/serial-session.csv
```

The native suite exercises the state machine without Arduino libraries, including band edges and time rollover. The emulator suite runs the **compiled Uno HEX**, drives the emulated ADC, and observes serial output and the LED pin. It exercises software behavior at chosen voltages. CI builds for the board, runs the three test layers, and retains the firmware binary as a build artifact.

## Serial interface

The port runs at 115200 baud, 8N1. Each newline-delimited record uses this schema:

```text
LEVEL,1,sequence,uptime_ms,state,adc
```

`sequence` starts at 1 after boot and advances only on a confirmed transition. Both counters are unsigned 32-bit values. `adc` is the reading when the new class was confirmed. For example, `LEVEL,1,2,500,refill,341` means the second transition was recorded at 500 ms with ADC code 341. There is no heartbeat, persistent count, or network connection on the Uno.

Use `python tools/inspect_capture.py CAPTURE.csv` to summarize one boot session, or use `-` to read standard input. The inspector accepts captures that start midway through a session, flags malformed records and sequence gaps, and reports the last valid state. Start a new capture after each reset. Exit 0 denotes a consistent capture, 1 denotes data issues and 2 an input or command-line error. The supplied emulator capture reports six events, ending in `normal`, with no sequence gaps.

## Project layout

- `firmware/refill_monitor/` contains the C++ state machine and the Uno adapter for ADC, LED, timing and serial output.
- `tests/native.cpp` tests the state machine. `tests/emulator/` tests the compiled program, while `tests/test_capture.py` tests the capture reader.
- `tools/inspect_capture.py` assists with diagnosing captured events. `examples/serial-session.csv` illustrates the versioned protocol.
- [Verification record](docs/verification.md) describes the actual test environment and results.

[Arduino Uno R3 documentation](https://docs.arduino.cc/hardware/uno-rev3/) · [AVR8js emulator](https://github.com/wokwi/avr8js)
