import assert from "node:assert/strict";
import test from "node:test";
import { PinState } from "avr8js";
import { Uno } from "./uno.mjs";

const normal = { volts: 2.5, adc: 512, state: "normal", lamp: PinState.Low };
const refill = { volts: 5 / 3, adc: 341, state: "refill", lamp: PinState.High };
const open = { volts: 5, adc: 1023, state: "open", lamp: PinState.High };
const short = { volts: 0, adc: 0, state: "short", lamp: PinState.High };
const invalid = { volts: 3.6, adc: 737, state: "invalid", lamp: PinState.High };

function assertTransition(board, expected, sequence, firstSample) {
  assert.equal(board.lines.length, sequence, "one complete record per accepted transition");
  const fields = board.lines[sequence - 1].split(",");
  assert.equal(fields.length, 6, "wire record has exactly six fields");
  const [prefix, version, seq, clock, state, adc] = fields;
  assert.deepEqual([prefix, version, seq], ["LEVEL", "1", String(sequence)]);
  assert.equal(state, expected.state);
  assert.equal(adc, String(expected.adc));
  assert.match(clock, /^\d+$/);
  // Arduino millis() advances on timer0 overflow and may trail the ideal clock
  // by nearly 2 ms. A transition can also wait until the next 20 ms sample.
  const delay = Number(clock) - firstSample;
  assert.ok(delay >= 198 && delay <= 222, `sequence ${sequence}: stable for ${delay} ms`);
  assert.equal(board.lamp, expected.lamp, "D13 must be configured as an output at the correct level");
}

test("Uno sketch samples A0 every 20 ms and confirms initial state before transmission", () => {
  const board = new Uno();
  board.drive(normal.volts, 190);
  assert.equal(board.lines.length, 0);
  board.drive(normal.volts, 105);
  assertTransition(board, normal, 1, board.samples[0]);
  assert.ok(board.samples.length >= 13);
  for (let i = 1; i < board.samples.length; i++) {
    const gap = board.samples[i] - board.samples[i - 1];
    assert.ok(gap >= 18 && gap <= 22, `ADC sampling interval ${gap} ms`);
  }
  assert.ok(board.serial.txEnable);
  assert.ok(Math.abs(board.serial.baudRate / 115200 - 1) < 0.03, "serial must match the 115200 baud capture protocol");
  board.drive(normal.volts, 300);
  assert.equal(board.lines.length, 1, "stable input must not repeat a transition");
});

test("interrupted candidates restart the 200 ms qualification interval", () => {
  const board = new Uno();
  board.drive(normal.volts, 300);
  for (const signal of [refill, invalid, refill, normal]) {
    board.drive(signal.volts, 120);
    assert.equal(board.lines.length, 1);
    assert.equal(board.lamp, PinState.Low, "chatter must not illuminate the warning LED");
  }
  const firstSampleIndex = board.samples.length;
  board.drive(refill.volts, 185);
  assert.equal(board.lines.length, 1);
  assert.equal(board.lamp, PinState.Low);
  board.drive(refill.volts, 115);
  assertTransition(board, refill, 2, board.samples[firstSampleIndex]);
});

test("observable GPIO and serial distinguish refill, wiring faults and recovery", () => {
  const board = new Uno();
  const transitions = [normal, refill, open, short, invalid, normal];
  for (const [index, signal] of transitions.entries()) {
    const firstSampleIndex = board.samples.length;
    board.drive(signal.volts, 300);
    assertTransition(board, signal, index + 1, board.samples[firstSampleIndex]);
  }
  board.drive(normal.volts, 300);
  assert.equal(board.lines.length, transitions.length);
  assert.equal(board.lamp, PinState.Low);
});
