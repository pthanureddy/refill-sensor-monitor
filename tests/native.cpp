#include "../firmware/refill_monitor/level_monitor.h"

#include <cstdlib>
#include <cstring>
#include <iostream>

using refill::LevelMonitor;
using refill::LevelState;
using refill::Transition;

namespace {

void require(bool condition, const char* message) {
  if (!condition) {
    std::cerr << "FAIL: " << message << '\n';
    std::exit(1);
  }
}

void checkBands() {
  struct Band { uint16_t first, last; LevelState state; };
  const Band bands[] = {
      {0, 50, LevelState::Short},       {51, 299, LevelState::Invalid},
      {300, 380, LevelState::Refill},   {381, 464, LevelState::Invalid},
      {465, 560, LevelState::Normal},   {561, 969, LevelState::Invalid},
      {970, 1023, LevelState::Open}};
  for (const Band& band : bands) {
    for (uint16_t adc = band.first; adc <= band.last; ++adc) {
      require(refill::classify(adc) == band.state, "ADC classification");
    }
  }
}

void checkStateOutputs() {
  struct StateOutput { LevelState state; const char* name; bool led; };
  const StateOutput states[] = {
      {LevelState::Unknown, "unknown", false}, {LevelState::Short, "short", true},
      {LevelState::Refill, "refill", true}, {LevelState::Normal, "normal", false},
      {LevelState::Open, "open", true}, {LevelState::Invalid, "invalid", true}};
  for (const StateOutput& output : states) {
    require(std::strcmp(refill::stateName(output.state), output.name) == 0,
            "wire state name");
    require(refill::ledOn(output.state) == output.led, "LED indication");
  }
}

void checkInitialConfirmationAndJitter() {
  LevelMonitor monitor;
  Transition event{};
  for (uint32_t time = 0; time < 200; time += 20) {
    const uint16_t adc = time % 40 == 0 ? 465 : 560;
    require(!monitor.observe(time, adc, event), "in-band jitter confirms too early");
    require(monitor.confirmed() == LevelState::Unknown, "boot state before confirmation");
  }
  require(!monitor.observe(199, 500, event), "199 ms must not confirm");
  require(monitor.observe(200, 512, event), "200 ms must confirm");
  require(event.state == LevelState::Normal && event.sequence == 1 &&
          event.timestampMs == 200 && event.adc == 512, "first event fields");
  require(!monitor.observe(220, 530, event), "no duplicate at next sample");
  require(!monitor.observe(9000, 490, event), "no duplicate after stable period");
}

void checkChatterFaultAndRecovery() {
  LevelMonitor monitor;
  Transition event{};
  require(!monitor.observe(0, 338, event), "initial refill wait");
  require(!monitor.observe(180, 295, event), "out-of-band chatter restarts wait");
  require(!monitor.observe(200, 380, event), "return to refill starts new interval");
  require(!monitor.observe(380, 300, event), "chatter cannot accumulate dwell time");
  require(monitor.observe(400, 330, event) && event.sequence == 1, "refill after chatter");
  require(!monitor.observe(420, 600, event), "new fault waits for confirmation");
  require(monitor.confirmed() == LevelState::Refill, "keep prior state while confirming");
  require(monitor.observe(620, 800, event) && event.state == LevelState::Invalid &&
          event.sequence == 2, "invalid band jitter counts as same fault");
  require(!monitor.observe(640, 1023, event), "open fault starts new interval");
  require(monitor.observe(840, 970, event) && event.state == LevelState::Open &&
          event.sequence == 3, "transition between fault types");
  require(!monitor.observe(860, 4, event), "short fault starts new interval");
  require(monitor.observe(1060, 0, event) && event.state == LevelState::Short &&
          event.sequence == 4, "short fault confirmed");
  require(!monitor.observe(1080, 495, event), "recovery waits for confirmation");
  require(refill::ledOn(monitor.confirmed()), "fault LED remains on during recovery");
  require(monitor.observe(1280, 510, event) && event.state == LevelState::Normal &&
          event.sequence == 5, "recovery emits next event");
  require(!refill::ledOn(monitor.confirmed()), "normal recovery clears LED");
}

void checkTimerRollover() {
  LevelMonitor monitor;
  Transition event{};
  const uint32_t start = UINT32_MAX - 99;
  require(!monitor.observe(start, 475, event), "first sample before timer rollover");
  require(!monitor.observe(99, 515, event), "rollover after 199 ms");
  require(monitor.observe(100, 510, event), "rollover after 200 ms");
  require(event.timestampMs == 100 && event.sequence == 1, "wrapped timestamp in event");
  require(!monitor.observe(120, 520, event), "no duplicate after rollover");
}

}  // namespace

int main() {
  checkBands();
  checkStateOutputs();
  checkInitialConfirmationAndJitter();
  checkChatterFaultAndRecovery();
  checkTimerRollover();
  std::cout << "PASS: 5 native level monitor test groups\n";
}
