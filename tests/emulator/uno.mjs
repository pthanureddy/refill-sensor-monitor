import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import MemoryMap from "nrf-intel-hex";
import {
  AVRADC, AVRIOPort, AVRTimer, AVRUSART, CPU, adcConfig, avrInstruction,
  portBConfig, timer0Config, usart0Config,
} from "avr8js";

const FLASH_BYTES = 32 * 1024;
const CPU_HZ = 16_000_000;
const CYCLES_PER_MS = CPU_HZ / 1000;

function loadSketch() {
  const filename = process.env.FIRMWARE_HEX
    || new URL("../../build/uno/refill_monitor.ino.hex", import.meta.url);
  const blocks = MemoryMap.fromHex(readFileSync(filename, "utf8"));
  assert.ok(blocks.has(0), "Uno application must include the reset vector at address zero");
  const flash = new Uint8Array(FLASH_BYTES).fill(0xff);
  for (const [offset, bytes] of blocks) {
    assert.ok(offset + bytes.length <= FLASH_BYTES, "HEX exceeds ATmega328P flash");
    flash.set(bytes, offset);
  }
  const words = new Uint16Array(FLASH_BYTES / 2);
  const bytes = new DataView(flash.buffer);
  for (let i = 0; i < words.length; i++) {
    words[i] = bytes.getUint16(2 * i, true);
  }
  return words;
}

export class Uno {
  constructor(onLine = () => {}) {
    this.cpu = new CPU(loadSketch());
    this.timer = new AVRTimer(this.cpu, timer0Config);
    this.portB = new AVRIOPort(this.cpu, portBConfig);
    this.adc = new AVRADC(this.cpu, adcConfig);
    this.adc.avcc = 5;
    this.serial = new AVRUSART(this.cpu, usart0Config, CPU_HZ);
    this.samples = [];
    this.lines = [];
    const convert = this.adc.onADCRead;
    this.adc.onADCRead = (input) => {
      assert.equal(input.channel, 0, "sensor must be sampled on A0");
      this.samples.push(this.millis);
      convert(input);
    };
    this.serial.onLineTransmit = (raw) => {
      const line = raw.replace(/\r$/, "");
      this.lines.push(line);
      onLine(line, this.millis);
    };
  }

  get millis() {
    return this.cpu.cycles / CYCLES_PER_MS;
  }

  get lamp() {
    return this.portB.pinState(5); // Uno D13 maps to PB5.
  }

  drive(volts, durationMs) {
    this.adc.channelValues[0] = volts;
    const end = this.cpu.cycles + durationMs * CYCLES_PER_MS;
    while (this.cpu.cycles < end) {
      avrInstruction(this.cpu);
      this.cpu.tick();
    }
  }
}
