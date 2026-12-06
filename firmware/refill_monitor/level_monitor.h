#pragma once

#include <stdint.h>

namespace refill {

constexpr uint32_t kSamplePeriodMs = 20;
constexpr uint32_t kConfirmationMs = 200;

enum class LevelState : uint8_t { Unknown, Short, Refill, Normal, Open, Invalid };

LevelState classify(uint16_t adc);
const char* stateName(LevelState state);
bool ledOn(LevelState state);

struct Transition {
  uint32_t sequence;
  uint32_t timestampMs;
  LevelState state;
  uint16_t adc;
};

class LevelMonitor {
 public:
  // Returns true and writes event once when the confirmed state changes.
  bool observe(uint32_t nowMs, uint16_t adc, Transition& event);
  LevelState confirmed() const { return confirmed_; }

 private:
  LevelState confirmed_ = LevelState::Unknown;
  LevelState candidate_ = LevelState::Unknown;
  uint32_t candidateSinceMs_ = 0;
  uint32_t sequence_ = 0;
};

}  // namespace refill
