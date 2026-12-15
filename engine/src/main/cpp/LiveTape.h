// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <atomic>
#include <algorithm>
#include <cstdint>
#include <memory>

// One live writer. The reader takes a bounded historical slice without stopping playback.
// Reset only with the stream stopped and the reader excluded by mStreamMtx.
template<int Capacity = 1 << 21>
class LiveTape {
    static_assert((Capacity & (Capacity - 1)) == 0 && Capacity > 0);
    static_assert(std::atomic<int32_t>::is_always_lock_free);
    std::unique_ptr<std::atomic<int32_t>[]> data;
    std::atomic<int64_t> reserved{0}, published{0};
    int64_t start = 0;
public:
    void reset() {
        if (!data) data = std::make_unique<std::atomic<int32_t>[]>(Capacity);
        start = published.load() + Capacity;
        reserved.store(start);
        published.store(start);
    }
    int64_t cursor() const { return published.load(std::memory_order_acquire); }
    void push(const float* stereo, int n) {
        if (!data || n <= 0) return;
        auto pos = published.load(std::memory_order_relaxed);
        reserved.store(pos + n, std::memory_order_release);
        auto pcm = [](float x) -> uint32_t {
            return uint16_t(int16_t(std::clamp(x, -1.f, 1.f) * 32767.f));
        };
        for (int i = 0; i < n; ++i) {
            const auto pair = pcm(stereo[2*i]) | (pcm(stereo[2*i+1]) << 16);
            data[(pos+i) & (Capacity-1)].store(int32_t(pair), std::memory_order_release);
        }
        published.store(pos+n, std::memory_order_release);
    }
    bool copy(int64_t end, int count, int32_t* dst) const {
        if (!data || count <= 0 || count > Capacity || end > cursor() || end < start + count) return false;
        const auto begin = end - count;
        for (int i = 0; i < count; ++i)
            dst[i] = data[(begin+i) & (Capacity-1)].load(std::memory_order_acquire);
        return reserved.load(std::memory_order_acquire) <= begin + Capacity;
    }
};
