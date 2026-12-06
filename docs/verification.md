# Verification record

The same C++ implementation was built for the Uno and for host-side tests. The software emulator loaded the compiled Uno HEX file and exercised timer, ADC, GPIO and UART peripherals. Fixture voltages are ideal inputs.

| Layer | Run configuration | Observed result |
| --- | --- | --- |
| Firmware | Arduino CLI 1.6.0, Arduino AVR Boards 1.8.6, arduino:avr:uno | 2,582 bytes of 32,256 bytes of application flash. Global variables use 250 of 2,048 bytes of SRAM. |
| State machine | GCC 16.1.0, C++11 with warnings treated as errors | Five native test groups passed, including a sweep of all 1,024 ADC codes, stability, recovery and timer rollover. |
| Firmware I/O | Node.js 24.22.3, AVR8js 0.21.1, 16 MHz emulated ATmega328P | Three tests passed for sampling and startup, input chatter, and observable serial/LED transitions. |
| Capture diagnostics | Python 3.11, standard-library unittest | Six tests passed for normal capture, malformed records, sequence gaps, duplicate/impossible transitions and rollover. |

## Tracing an event

The replay drives A0 at 2.5 V, 5/3 V, 5 V, 0 V, 3.6 V and 2.5 V for 300 ms each. The compiled sketch emits six serial events. Its final event marks recovery to normal at 1700 ms with ADC code 512. The capture reader reports zero missing events. Run the following after compiling the firmware and installing the Node dependencies:

```sh
node examples/replay.mjs > build/replayed.csv
diff -u examples/serial-session.csv build/replayed.csv
python tools/inspect_capture.py build/replayed.csv
```

The published CI workflow repeats the board build, tests and replay on Linux. The flash and global SRAM figures are compiler reports, and do not measure runtime stack or physical current consumption. Supply noise, the switch, real wiring and long-term performance remain unmeasured.
