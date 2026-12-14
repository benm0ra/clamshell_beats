// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// The real Ableton Link session (see LinkClock.h). Created once with the engine; off until enabled.
// enable() / setStartStopSync() / peers() are for the app's thread; the linkc::Clock methods are for
// the audio thread. Link's own network threads run only while it's enabled.
#include "LinkClock.h"
#include <atomic>
#include <memory>

class LinkSync final : public linkc::Clock {
public:
    explicit LinkSync(double bpm);
    ~LinkSync() override;
    LinkSync(const LinkSync&) = delete;
    LinkSync& operator=(const LinkSync&) = delete;

    // ---- app thread ----
    void enable(bool on);
    bool enabled() const { return mOn.load(std::memory_order_acquire); }
    void setStartStopSync(bool on);
    int peers() const;

    // ---- audio thread (linkc::Clock) ----
    bool capture(int64_t heardMicros, linkc::Frame& f) override;
    void commitTempo(double bpm, int64_t atMicros) override;
    void commitPlaying(bool playing, int64_t atMicros) override;
    bool startStopSync() const override { return mStartStop.load(std::memory_order_relaxed); }
    int64_t nowMicros() const override;

private:
    struct Impl;
    std::unique_ptr<Impl> mImpl;
    std::atomic<bool> mOn{false}, mStartStop{false};
};
