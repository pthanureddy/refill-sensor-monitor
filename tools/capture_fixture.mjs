import { readFileSync, writeFileSync } from "node:fs";
import { PinState } from "avr8js";
import { Uno } from "../tests/emulator/uno.mjs";

// Expectations stay in the Java verifier. Only the first three columns drive A0.
function readStimuli(path) {
  const [header, ...rows] = readFileSync(path, "utf8").trimEnd().split(/\r?\n/);
  if (header.split("\t").slice(0, 3).join("\t") !== "step\tmillivolts\tduration_ms" || !rows.length) {
    throw new Error("fixture must contain step, millivolts and duration_ms");
  }
  const ids = new Set();
  return rows.map((row) => {
    const [id, mv, ms] = row.split("\t");
    if (!/^[a-z][a-z0-9-]*$/.test(id) || ids.has(id)) throw new Error("invalid or duplicate step: " + id);
    if (!/^\d+$/.test(mv) || Number(mv) > 5000) throw new Error(id + ": millivolts outside 0..5000");
    if (!/^\d+$/.test(ms) || Number(ms) < 1 || Number(ms) > 10000) throw new Error(id + ": duration outside 1..10000 ms");
    ids.add(id);
    return { id, volts: Number(mv) / 1000, duration: Number(ms) };
  });
}

const [planPath, destination] = process.argv.slice(2);
if (!planPath || !destination) throw new Error("usage: node tools/capture_fixture.mjs PLAN.tsv CAPTURE.tsv");
const rows = ["kind\tstep\tboard_ms\tvalue\ta0_millivolts"];
let activeStep;
const board = new Uno((line, millis) => {
  rows.push(["UART", activeStep, Math.round(millis), line, "-"].join("\t"));
});
for (const step of readStimuli(planPath)) {
  activeStep = step.id;
  board.drive(step.volts, step.duration);
  // PinState also identifies input or pull-up configurations. Preserve them as a failing observation.
  const pin = board.lamp;
  const level = pin === PinState.High ? "HIGH" : pin === PinState.Low ? "LOW" : "NOT_OUTPUT";
  const millivolts = Math.round(board.adc.channelValues[0] * 1000);
  rows.push(["END", activeStep, Math.round(board.millis), level, millivolts].join("\t"));
}
writeFileSync(destination, rows.join("\n") + "\n", "utf8");
