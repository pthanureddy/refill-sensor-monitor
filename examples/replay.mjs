import { Uno } from "../tests/emulator/uno.mjs";

// Hold each input voltage for 300 ms; the firmware itself generates the records.
const board = new Uno();
for (const volts of [2.5, 5 / 3, 5, 0, 3.6, 2.5]) {
  board.drive(volts, 300);
}
process.stdout.write(board.lines.join("\n") + "\n");
