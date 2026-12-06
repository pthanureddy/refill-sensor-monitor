#include "level_monitor.h"

namespace refill {

LevelState classify(uint16_t adc) {
  if (adc <= 50) return LevelState::Short;
  if (adc >= 300 && adc <= 380) return LevelState::Refill;
  if (adc >= 465 && adc <= 560) return LevelState::Normal;
  if (adc >= 970 && adc <= 1023) return LevelState::Open;
  return LevelState::Invalid;
}

const char* stateName(LevelState state) {
  switch (state) {
    case LevelState::Short: return "short";
    case LevelState::Refill: return "refill";
    case LevelState::Normal: return "normal";
    case LevelState::Open: return "open";
    case LevelState::Invalid: return "invalid";
    default: return "unknown";
  }
}

bool ledOn(LevelState state) {
  return state != LevelState::Unknown && state != LevelState::Normal;
}

bool LevelMonitor::observe(uint32_t nowMs, uint16_t adc, Transition& event) {
  const LevelState observed = classify(adc);
  if (observed != candidate_) {
    candidate_ = observed;
    candidateSinceMs_ = nowMs;
    return false;
  }
  // Unsigned elapsed time remains valid across the millis() counter rollover.
  if (candidate_ == confirmed_ || nowMs - candidateSinceMs_ < kConfirmationMs) {
    return false;
  }

  confirmed_ = candidate_;
  event = {++sequence_, nowMs, confirmed_, adc};
  return true;
}

}  // namespace refill
