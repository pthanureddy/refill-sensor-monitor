# Verification record

The same C++ implementation was built for the Uno and for host-side tests. The software emulator loaded the compiled Uno HEX file and exercised timer, ADC, GPIO and UART peripherals. Fixture voltages are ideal inputs.

| Layer | Run configuration | Observed result |
| --- | --- | --- |
| Firmware | Arduino CLI 1.6.0, Arduino AVR Boards 1.8.6, arduino:avr:uno | 2,582 bytes of 32,256 bytes of application flash. Global variables use 250 of 2,048 bytes of SRAM. |
| State machine | GCC 16.1.0, C++11 with warnings treated as errors | Five native test groups passed, including a sweep of all 1,024 ADC codes, stability, recovery and timer rollover. |
| Firmware I/O | Node.js 24.22.3, AVR8js 0.21.1, 16 MHz emulated ATmega328P | Three tests passed for sampling and startup, input chatter, and observable serial/LED transitions. |
| Capture diagnostics | Python 3.11, standard-library unittest | Six tests passed for normal capture, malformed records, sequence gaps, duplicate/impossible transitions and rollover. |
| Virtual fixture acceptance | JDK 17.0.15, Node.js 24.22.3, AVR8js 0.21.1, same compiled Uno program | Nine dwell steps passed, with six UART transitions. Thirteen corrupted copies were rejected for the expected reasons. Changing the plan voltage also caused rejection of a stale capture. |

## Virtual fixture acceptance

The fixture includes short refill chatter, a sustained refill input, an open lead, a short, an off-band voltage and recovery. The plan specifies expected observations in advance. The capture tool reads only the stimulus columns. It saves raw serial records and D13 observations for a separate Java verifier. Here are the final four rows from a local run:

```text
UART  off-band  1943  LEVEL,1,5,1940,invalid,737  -
END   off-band  2030  HIGH                         3600
UART  recovery  2243  LEVEL,1,6,2240,normal,512   -
END   recovery  2330  LOW                          2500
```

Columns above are shown with spaces for readability. The capture file uses tabs. On recovery the firmware reported 2240 ms at confirmation. The UART receiver observed the newline at 2243 ms and the emulator read D13 low at 2330 ms. A corrupted copy with D13 stuck high at this step yielded `recovery: LED HIGH, expected LOW`.

The other rejection cases cover missing and duplicate transitions, chatter, sequence, state, ADC tolerance, early firmware timestamps, late UART arrival, clock disagreement, shortened dwell, incorrect A0 stimulus and trailing data. Passing this software test establishes behavior for the listed stimuli in AVR8js. The condition of physical leads, connectors and switch contacts requires separate measurements.

## Tracing an event

The replay drives A0 at 2.5 V, 5/3 V, 5 V, 0 V, 3.6 V and 2.5 V for 300 ms each. The compiled sketch emits six serial events. Its final event marks recovery to normal at 1700 ms with ADC code 512. The capture reader reports zero missing events. Run the following after compiling the firmware and installing the Node dependencies:

```sh
node examples/replay.mjs > build/replayed.csv
diff -u examples/serial-session.csv build/replayed.csv
python tools/inspect_capture.py build/replayed.csv
```

The published CI workflow repeats the board build, tests and replay on Linux. The flash and global SRAM figures are compiler reports, and do not measure runtime stack or physical current consumption. Supply noise, the switch, real wiring and long-term performance remain unmeasured.
