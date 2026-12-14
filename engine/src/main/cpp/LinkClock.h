// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// Ableton Link, as the audio engine sees it: a shared tempo, a shared beat timeline and (optionally)
// shared start / stop between apps on the same network. The engine only talks to this interface:
// LinkSync.cpp implements it with the real Link library (in its own translation unit, because Link
// needs C++ exceptions and the rest of the engine is built without them), and the host tests drive
// the engine with a scripted fake.
//
// Every call here is made on the audio thread and must be realtime-safe (Link's audio-thread API is).
#include <cstdint>

namespace linkc {

/** One reading of the session, taken at the start of an audio block. */
struct Frame {
    int peers = 0;          // other Link apps in the session
    double tempo = 120.0;   // the session's tempo (BPM)
    double beat = 0.0;      // the session's beat at the moment this block's first frame is heard
    bool playing = false;   // the session's transport (meaningful with start / stop sync)
    bool absolute = false;  // [beat] is the song position (MIDI clock after START / CONTINUE): lock beat for beat, not
                            // just within the bar, and start at once rather than waiting for a bar line
};

/** Beats per bar: phases are matched within this (Link's "quantum"). */
constexpr double kQuantum = 4.0;

class Clock {
public:
    virtual ~Clock() = default;
    /** Link is on: fill [f] for a block heard at [heardMicros] on Link's clock. False when Link is off. */
    virtual bool capture(int64_t heardMicros, Frame& f) = 0;
    /** This app changed the tempo: tell the session (at [atMicros]). */
    virtual void commitTempo(double bpm, int64_t atMicros) = 0;
    /** This app started or stopped. Starting maps beat 0 to [atMicros] when alone (so bar 1 is bar 1 for
     *  everyone who joins), keeps the session's phase when not; with start / stop sync it also starts or
     *  stops the session's transport. */
    virtual void commitPlaying(bool playing, int64_t atMicros) = 0;
    /** Share start / stop with the session. */
    virtual bool startStopSync() const = 0;
    /** Now, on Link's clock (microseconds). */
    virtual int64_t nowMicros() const = 0;
};

}  // namespace linkc
