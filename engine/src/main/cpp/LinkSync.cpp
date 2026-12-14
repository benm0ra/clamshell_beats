// SPDX-License-Identifier: GPL-3.0-or-later
// Ableton Link (GPL-2.0-or-later, third_party/link) behind linkc::Clock. This file is compiled with
// C++ exceptions on (Link and asio need them); nothing from it throws into the engine: every entry
// point is noexcept-wrapped and Link's audio-thread calls don't throw.
#include "LinkSync.h"
#include <ableton/Link.hpp>
#include <chrono>

struct LinkSync::Impl {
    ableton::Link link;
    explicit Impl(double bpm) : link(bpm) {}
};

LinkSync::LinkSync(double bpm) {
    try { mImpl = std::make_unique<Impl>(bpm); } catch (...) { mImpl.reset(); }   // no network stack: Link stays unavailable
}

LinkSync::~LinkSync() {
    try { if (mImpl) mImpl->link.enable(false); } catch (...) {}
}

void LinkSync::enable(bool on) {
    if (!mImpl) return;
    try { mImpl->link.enable(on); mOn.store(on, std::memory_order_release); } catch (...) { mOn.store(false, std::memory_order_release); }
}

void LinkSync::setStartStopSync(bool on) {
    mStartStop.store(on, std::memory_order_relaxed);
    if (!mImpl) return;
    try { mImpl->link.enableStartStopSync(on); } catch (...) {}
}

int LinkSync::peers() const {
    if (!mImpl || !enabled()) return 0;
    try { return (int)mImpl->link.numPeers(); } catch (...) { return 0; }
}

bool LinkSync::capture(int64_t heardMicros, linkc::Frame& f) {
    if (!mImpl || !enabled()) return false;
    const auto t = std::chrono::microseconds(heardMicros);
    const auto s = mImpl->link.captureAudioSessionState();
    f.peers = (int)mImpl->link.numPeers();
    f.tempo = s.tempo();
    f.beat = s.beatAtTime(t, linkc::kQuantum);
    f.playing = s.isPlaying();
    return true;
}

void LinkSync::commitTempo(double bpm, int64_t atMicros) {
    if (!mImpl || !enabled()) return;
    auto s = mImpl->link.captureAudioSessionState();
    s.setTempo(bpm, std::chrono::microseconds(atMicros));
    mImpl->link.commitAudioSessionState(s);
}

void LinkSync::commitPlaying(bool playing, int64_t atMicros) {
    if (!mImpl || !enabled()) return;
    const auto t = std::chrono::microseconds(atMicros);
    auto s = mImpl->link.captureAudioSessionState();
    if (playing) {
        // alone: beat 0 is now (bar 1 lines up for whoever joins); with peers: the session keeps its phase
        if (mImpl->link.numPeers() == 0) s.requestBeatAtTime(0.0, t, linkc::kQuantum);
        if (startStopSync()) s.setIsPlaying(true, t);
    } else if (startStopSync()) {
        s.setIsPlaying(false, t);
    }
    mImpl->link.commitAudioSessionState(s);
}

int64_t LinkSync::nowMicros() const {
    if (!mImpl) return 0;
    return mImpl->link.clock().micros().count();
}
