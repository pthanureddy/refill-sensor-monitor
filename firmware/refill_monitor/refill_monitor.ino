#include "level_monitor.h"

refill::LevelMonitor monitor;
uint32_t lastSampleMs;

void setup() {
  pinMode(A0, INPUT);
  pinMode(LED_BUILTIN, OUTPUT);
  digitalWrite(LED_BUILTIN, LOW);
  Serial.begin(115200);
  // Make the first observation on the first loop iteration.
  lastSampleMs = millis() - refill::kSamplePeriodMs;
}

void loop() {
  const uint32_t nowMs = millis();
  if (nowMs - lastSampleMs < refill::kSamplePeriodMs) return;
  lastSampleMs = nowMs;

  refill::Transition event;
  if (!monitor.observe(nowMs, analogRead(A0), event)) return;
  digitalWrite(LED_BUILTIN, refill::ledOn(event.state) ? HIGH : LOW);
  Serial.print(F("LEVEL,1,"));
  Serial.print(event.sequence);
  Serial.print(',');
  Serial.print(event.timestampMs);
  Serial.print(',');
  Serial.print(refill::stateName(event.state));
  Serial.print(',');
  Serial.print(event.adc);
  Serial.print('\n');
}
