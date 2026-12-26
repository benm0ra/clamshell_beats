// SPDX-License-Identifier: GPL-3.0-or-later
// Every factory synth sound and drum kit, measured the way a player browses them: is any of them silent, stuck,
// clipping, off centre (DC), or so loud or quiet beside its own family that stepping through the list jumps?
// (A few FM and organ chords carry up to -27 dBFS of DC from the waveform itself; the check is for more than that.)
// The tables come from FactoryPresets.kt (tools/gen-preset-fixture.py; run-host-tests.sh does it).
//
//   preset_level            the checks (CI)
//   preset_level --csv      the whole table as CSV, one line per sound / kit / pad
//
// Synth sounds: a middle note, a low note and a four-note chord, each at velocity 0.5 and 1.0, held 3 s, then let go
// until the sound is gone. Loudness is BS.1770 (Loudness.h, the app's own meter). A sound's LEVEL is the mean over the
// six takes of the loudest 400 ms, so a pluck and a slow pad are each judged at their fullest.
// The checks play the velocity 1.0 takes only (velocity moves every sound's level alike), on every core, to stay quick.
// Kits: every pad alone at full velocity, and one bar-long beat for the kit's LEVEL.
#include "Synth.h"
#include "DrumSynth.h"
#include "Loudness.h"
#include "factory_presets.inc"
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <map>
#include <string>
#include <thread>
#include <vector>

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[240]; std::snprintf(b_, 240, __VA_ARGS__); \
    std::printf("%-88s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
#define PROBLEM(...) CHECK(false, __VA_ARGS__)
constexpr int SR = 48000, BLOCK = 192;
static_assert(sizeof(FactoryPatch::p) / sizeof(float) == synth::kParamCount, "fixture and engine disagree on the synth params");
static_assert(sizeof(FactoryKit::p[0]) / sizeof(float) == drums::kParamCount && sizeof(FactoryKit::bus) / sizeof(float) == drums::kBusParamCount,
              "fixture and engine disagree on the drum params");

static double dB(double x) { return 20.0 * std::log10(std::max(x, 1e-10)); }

struct Take {
    double lufs = -100, loudest = -100;   // integrated, loudest 400 ms
    double peak = 0, truePeak = 0;        // linear
    double dc = 0;                        // |mean| while held, linear
    double tail = 0;                      // seconds after note-off until it stays 60 dB under its loudest 10 ms
    double corr = 1, monoLoss = 0;        // L/R correlation, dB lost when summed to mono
    double hf = -100;                     // energy above 12 kHz against the whole, dB
    bool finite = true, ends = true;
};

// Inter-sample peak: 4x oversampling with a 16-tap windowed sinc, near the loud samples only.
static double truePeak(const std::vector<float>& x, double samplePeak) {
    struct Taps { float h[3][16]; };
    static const Taps taps4x = [] {
        Taps t4;
        for (int f = 0; f < 3; ++f) for (int k = 0; k < 16; ++k) {
            const double t = (k - 7) - (f + 1) / 4.0, w = 0.5 + 0.5 * std::cos(M_PI * t / 8.5);
            t4.h[f][k] = (float)(std::sin(M_PI * t) / (M_PI * t) * w);
        }
        return t4;
    }();
    double pk = samplePeak;
    const int n = (int)x.size() / 2;
    for (int c = 0; c < 2; ++c) for (int i = 7; i + 9 < n; ++i) {
        if (std::fabs(x[2 * i + c]) < 0.6 * samplePeak && std::fabs(x[2 * (i + 1) + c]) < 0.6 * samplePeak) continue;
        for (const auto& taps : taps4x.h) {
            double s = 0;
            for (int k = 0; k < 16; ++k) s += taps[k] * x[2 * (i - 7 + k) + c];
            pk = std::max(pk, std::fabs(s));
        }
    }
    return pk;
}

// [x] interleaved stereo, note-off at frame [off]; [ends]: the engine says the sound finished.
static bool gFull = false;                        // --csv: also what only the table shows (soft takes, true peak, drum tails)

static Take measure(const std::vector<float>& x, int off, bool ends) {
    Take t;
    t.ends = ends;
    const int n = (int)x.size() / 2;
    meter::Loudness m;
    m.setSampleRate(SR);
    double ll = 0, rr = 0, lr = 0, mono = 0, sumL = 0, sumR = 0, hi = 0;
    // 4th-order Butterworth high-pass at 12 kHz: two biquads
    meter::Biquad hp[2][2];
    for (int s = 0; s < 2; ++s) {
        const double K = std::tan(M_PI * 12000.0 / SR), Q = s ? 1.30656296 : 0.54119610, a0 = 1 + K / Q + K * K;
        for (int c = 0; c < 2; ++c) { hp[c][s].b0 = 1 / a0; hp[c][s].b1 = -2 / a0; hp[c][s].b2 = 1 / a0; hp[c][s].a1 = 2 * (K * K - 1) / a0; hp[c][s].a2 = (1 - K / Q + K * K) / a0; }
    }
    const float tiny = 1e-15f;                   // keeps the meters' filters out of denormals (very slow) in the silences
    const int win = SR / 100;
    std::vector<double> env;
    double acc = 0;
    for (int i = 0; i < n; ++i) {
        const float l = x[2 * i], r = x[2 * i + 1];
        if (!std::isfinite(l) || !std::isfinite(r)) { t.finite = false; return t; }
        t.peak = std::max({t.peak, (double)std::fabs(l), (double)std::fabs(r)});
        m.process(l + tiny, r + tiny);
        if (i % (SR / 10) == SR / 10 - 1) t.loudest = std::max(t.loudest, (double)m.momentary());
        ll += (double)l * l; rr += (double)r * r; lr += (double)l * r; mono += 0.25 * ((double)l + r) * ((double)l + r);
        if (i < off) { sumL += l; sumR += r; }
        const double hl = hp[0][1].process(hp[0][0].process(l + tiny)), hr = hp[1][1].process(hp[1][0].process(r + tiny));
        hi += hl * hl + hr * hr;
        acc += (double)l * l + (double)r * r;
        if (i % win == win - 1) { env.push_back(std::sqrt(acc / (2 * win))); acc = 0; }
    }
    t.lufs = m.integrated();
    t.truePeak = gFull ? truePeak(x, t.peak) : t.peak;
    t.dc = std::max(std::fabs(sumL), std::fabs(sumR)) / std::max(1, off);
    const double top = env.empty() ? 0 : *std::max_element(env.begin(), env.end());
    int last = 0;
    for (int k = 0; k < (int)env.size(); ++k) if (env[(size_t)k] > top * 1e-3) last = k + 1;
    t.tail = std::max(0.0, last * 0.01 - (double)off / SR);
    if (ll > 1e-12 && rr > 1e-12) t.corr = lr / std::sqrt(ll * rr);
    if (ll + rr > 1e-12) { t.monoLoss = 10 * std::log10(std::max(mono, 1e-12) / (0.5 * (ll + rr))); t.hf = 10 * std::log10(std::max(hi / (ll + rr), 1e-10)); }
    return t;
}

// ---------------- synth ----------------
constexpr int kTakes = 6;                         // mid, low, chord at velocity 0.5; the same at 1.0
constexpr double kHoldS = 3.0, kTailMaxS = 12.0;  // the longest factory release is 4 s

static Take playSynth(const FactoryPatch& fp, const std::vector<int>& notes, float vel) {
    synth::Synth s;
    s.setSampleRate(SR);
    for (int i = 0; i < synth::kParamCount; ++i) s.setParam(i, fp.p[i]);
    const int off = (int)(kHoldS * SR), maxLen = off + (int)(kTailMaxS * SR);
    std::vector<float> out;
    out.reserve(2 * (size_t)maxLen);
    for (int k : notes) s.noteOn(k, vel);
    int quiet = 0;
    for (int f = 0; f < maxLen && quiet < SR / 4; f += BLOCK) {      // 250 ms past the last voice: the chorus empties
        if (f == off) for (int k : notes) s.noteOff(k);
        s.setClock((double)f / SR * 2.0, 2.0 / SR, false);           // 120 BPM, stopped: a player auditioning sounds
        out.resize(out.size() + 2 * BLOCK, 0.f);
        s.render(out.data() + out.size() - 2 * BLOCK, nullptr, BLOCK);
        quiet = f >= off && !s.anyActive() ? quiet + BLOCK : 0;
    }
    return measure(out, off, !s.anyActive());
}

struct Sound { std::string name, category; Take t[kTakes]; int first = 0; double level = 0, lufs = 0, ref = 0; };

static Sound measureSynth(const FactoryPatch& fp) {
    Sound s;
    s.name = fp.name; s.category = fp.category; s.first = gFull ? 0 : kTakes / 2;
    const bool low = s.category == "BASS" || s.category == "SUB808";    // basses are played an octave lower
    const int mid = low ? 48 : 60;
    for (int v = gFull ? 0 : 1; v < 2; ++v) {
        const float vel = v ? 1.f : 0.5f;
        s.t[3 * v] = playSynth(fp, {mid}, vel);
        s.t[3 * v + 1] = playSynth(fp, {mid - 12}, vel);
        s.t[3 * v + 2] = playSynth(fp, {48, 52, 55, 59}, vel);
    }
    for (int i = s.first; i < kTakes; ++i) { s.level += s.t[i].loudest / (kTakes - s.first); s.lufs += s.t[i].lufs / (kTakes - s.first); }
    return s;
}

// ---------------- drums ----------------
struct Pad { std::string name; int model; Take t; };
struct Kit { std::string name; Pad pad[16]; Take beat; };

static void load(drums::DrumSynth& d, const FactoryKit& k) {
    d.setSampleRate(SR);
    for (int s = 0; s < 16; ++s) for (int i = 0; i < drums::kParamCount; ++i) d.setParam(s, i, k.p[s][i]);
    for (int i = 0; i < drums::kBusParamCount; ++i) d.setParam(drums::kBusSlot, i, k.bus[i]);
}

static Kit measureKit(const FactoryKit& fk) {
    Kit k;
    k.name = fk.name;
    for (int s = 0; s < 16; ++s) {
        drums::DrumSynth d;
        load(d, fk);
        d.trigger(s, 1.f);
        std::vector<float> out(2 * 5 * SR, 0.f);
        for (int f = 0; f < 5 * SR && (gFull || d.active(s)); f += BLOCK) d.render(out.data() + 2 * f, std::min(BLOCK, 5 * SR - f));
        k.pad[s] = {fk.pad[s], (int)fk.p[s][0], measure(out, 0, !d.active(s))};
    }
    // Two bars at 96 BPM: kick, snare + clap, hats, a tom and the seventh pad. The same hits for every kit.
    drums::DrumSynth d;
    load(d, fk);
    const char* row[8] = {"x..x..x...x..x..", "....x.......x...", "............x...", "x.x.x.x.x.x.x...", "..............x.", "...........x....", ".......x........", ""};
    const float vel[8] = {1.f, 1.f, 0.7f, 0.8f, 0.7f, 0.7f, 0.7f, 0.f};
    const int step = SR * 60 / 96 / 4 / BLOCK * BLOCK, len = 32 * step;
    std::vector<float> out(2 * (size_t)len, 0.f);
    for (int f = 0; f < len; f += BLOCK) {
        if (f % step == 0) for (int s = 0; s < 7; ++s) if (row[s][(f / step) % 16] == 'x') d.trigger(s, vel[s]);
        d.render(out.data() + 2 * f, BLOCK);
    }
    k.beat = measure(out, len, true);
    return k;
}

static double median(std::vector<double> v) {
    std::sort(v.begin(), v.end());
    const size_t n = v.size();
    return n == 0 ? 0 : n % 2 ? v[n / 2] : 0.5 * (v[n / 2 - 1] + v[n / 2]);
}

int main(int argc, char** argv) {
    const bool csv = gFull = argc > 1 && !std::strcmp(argv[1], "--csv");
    std::vector<Sound> sounds((size_t)kFactoryCount);
    std::vector<Kit> kits((size_t)kFactoryKitCount);
    std::atomic<int> next{0};
    std::vector<std::thread> pool;
    for (unsigned w = 0; w < std::max(1u, std::thread::hardware_concurrency()); ++w) pool.emplace_back([&] {
        for (int i; (i = next.fetch_add(1)) < kFactoryCount + kFactoryKitCount;) {
            if (i < kFactoryCount) sounds[(size_t)i] = measureSynth(kFactory[i]);
            else kits[(size_t)(i - kFactoryCount)] = measureKit(kFactoryKits[i - kFactoryCount]);
        }
    });
    for (auto& t : pool) t.join();

    std::map<std::string, std::vector<double>> byCat;
    for (const Sound& s : sounds) byCat[s.category].push_back(s.level);
    for (Sound& s : sounds) s.ref = median(byCat[s.category]);
    std::vector<double> kitLevels;
    for (const Kit& k : kits) kitLevels.push_back(k.beat.lufs);
    const double kitRef = median(kitLevels);

    if (csv) {
        std::printf("family,sound,level_lufs,from_family_db,integrated_lufs,mid_lufs,low_lufs,chord_lufs,peak_dbfs,true_peak_dbtp,dc_dbfs,tail_s,correlation,mono_loss_db,above_12k_db\n");
        auto line = [](const std::string& fam, const std::string& name, double level, double from, double lufs, double a, double b, double c, const Take& w) {
            std::printf("%s,%s,%.1f,%+.1f,%.1f,%.1f,%.1f,%.1f,%.1f,%.1f,%.0f,%.2f,%.2f,%.1f,%.0f\n", fam.c_str(), name.c_str(), level, from, lufs, a, b, c,
                        dB(w.peak), dB(w.truePeak), dB(w.dc), w.tail, w.corr, w.monoLoss, w.hf);
        };
        for (const Sound& s : sounds) {
            Take w = s.t[0];                      // the worst of the six takes
            for (const Take& t : s.t) {
                w.peak = std::max(w.peak, t.peak); w.truePeak = std::max(w.truePeak, t.truePeak); w.dc = std::max(w.dc, t.dc); w.tail = std::max(w.tail, t.tail);
                w.corr = std::min(w.corr, t.corr); w.monoLoss = std::min(w.monoLoss, t.monoLoss); w.hf = std::max(w.hf, t.hf);
            }
            line(s.category, s.name, s.level, s.level - s.ref, s.lufs, s.t[3].loudest, s.t[4].loudest, s.t[5].loudest, w);
        }
        for (const Kit& k : kits) line("KIT", k.name, k.beat.lufs, k.beat.lufs - kitRef, k.beat.lufs, 0, 0, 0, k.beat);
        std::map<int, std::vector<double>> byModel;
        for (const Kit& k : kits) for (const Pad& p : k.pad) byModel[p.model].push_back(p.t.loudest);
        for (const Kit& k : kits) for (const Pad& p : k.pad)
            line("DRUM PAD", k.name + " / " + p.name, p.t.loudest, p.t.loudest - median(byModel[p.model]), p.t.lufs, 0, 0, 0, p.t);
        return 0;
    }

    for (const Sound& s : sounds) {
        for (int i = s.first; i < kTakes; ++i) {
            static const char* const kTake[] = {"mid, soft", "low, soft", "chord, soft", "mid, hard", "low, hard", "chord, hard"};
            const Take& t = s.t[i];
            const char* n = s.name.c_str();
            if (!t.finite) { PROBLEM("%s (%s): NaN or infinity", n, kTake[i]); continue; }
            if (t.loudest < -45) PROBLEM("%s (%s): as good as silent (%.1f LUFS)", n, kTake[i], t.loudest);
            if (t.peak > 1.0) PROBLEM("%s (%s): clips (%+.1f dBFS)", n, kTake[i], dB(t.peak));
            if (t.dc > 0.05) PROBLEM("%s (%s): DC offset %.0f dBFS", n, kTake[i], dB(t.dc));
            if (!t.ends) PROBLEM("%s (%s): still sounding %.0f s after note-off", n, kTake[i], kTailMaxS);
        }
        CHECK(std::fabs(s.level - s.ref) <= 6.0, "%-8s %-16s %6.1f LUFS, %+.1f dB from its family", s.category.c_str(), s.name.c_str(), s.level, s.level - s.ref);
    }
    for (const Kit& k : kits) {
        for (const Pad& p : k.pad) {
            if (!p.t.finite) { PROBLEM("%s / %s: NaN or infinity", k.name.c_str(), p.name.c_str()); continue; }
            if (p.t.peak < 0.02) PROBLEM("%s / %s: as good as silent (peak %.1f dBFS)", k.name.c_str(), p.name.c_str(), dB(p.t.peak));
            if (p.t.peak > 1.0) PROBLEM("%s / %s: clips (%+.1f dBFS)", k.name.c_str(), p.name.c_str(), dB(p.t.peak));
            if (!p.t.ends) PROBLEM("%s / %s: still sounding after 5 s", k.name.c_str(), p.name.c_str());
        }
        CHECK(std::fabs(k.beat.lufs - kitRef) <= 6.0, "KIT      %-16s %6.1f LUFS, %+.1f dB from the other kits", k.name.c_str(), k.beat.lufs, k.beat.lufs - kitRef);
    }
    if (fails) std::printf("\n%d FAILED\n", fails);
    else std::printf("\n%zu factory sounds and %zu kits: none silent, stuck or clipping, all within 6 dB of their family\n", sounds.size(), kits.size());
    return fails != 0;
}
