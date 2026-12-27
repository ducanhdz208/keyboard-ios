// SPDX-License-Identifier: GPL-3.0-only
// Runs the swipe encoder: 64 points of a finger's path in, for each of 32 moments how likely each key
// is meant out. A small temporal convolution net, trained by tools/swipe/. No dependencies.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

namespace swipe {

constexpr int POINTS = 64, STEPS = 32, WAVES = 8, INPUTS = 25;
constexpr float PI = 3.14159265358979f;

class Net {
  public:
    // The file: "SWP1", then as 32-bit numbers the kernel, the expansion, the width of the early and
    // of the late blocks and how many of each, their dilations, and then all weights as 16-bit floats. A file that is
    // too short or holds no numbers is refused as soon as that shows, before there is memory set aside for the rest.
    bool load(const uint8_t* data, size_t size) {
        Reader in{data, size};
        if (size < 28 || std::memcmp(data, "SWP1", 4) != 0) return false;
        in.at = 4;
        kernel = in.number();
        expand = in.number();
        early = in.number();
        late = in.number();
        int first = in.number(), second = in.number();
        if (kernel < 1 || kernel > 15 || expand < 1 || expand > 8 || early < 1 || early > 512 ||
            late < 1 || late > 512 || first < 0 || first > 16 || second < 0 || second > 16)
            return false;
        blocks.assign(first + second, {});
        for (auto& b : blocks) {
            b.dilation = in.number();
            if (b.dilation < 1 || b.dilation > 64) return false;
        }
        stem = in.layer(INPUTS, early);
        for (int i = 0; i < first + second && in.good; i++) {
            Block& b = blocks[i];
            b.width = i < first ? early : late;
            b.near = in.floats(kernel * b.width);
            b.shift = in.floats(b.width);
            b.up = in.layer(b.width, 2 * expand * b.width);
            b.down = in.layer(expand * b.width, b.width);
        }
        if (!in.good) return false;
        firstBlocks = first;
        pool = in.layer(2 * early, late);
        scale = in.floats(late);
        shift = in.floats(late);
        where = in.layer(late, WAVES * WAVES);
        when = in.layer(late, 1);
        return in.good && in.at == size;
    }

    // points: x, y and time of 64 points, all from 0 to 1. keys: the middle of each key, x and y.
    // out: 32 rows of the log chance of no key and of each key. False, and nothing written, if a place is no number.
    bool run(const float* points, const float* keys, int count, float plain, float* out) const {
        if (!numbers(points, 3 * POINTS) || !numbers(keys, 2 * count) || !std::isfinite(plain)) return false;
        std::vector<float> in(POINTS * INPUTS), x(POINTS * early), y, up, tmp;
        features(points, plain, in.data());
        apply(stem, in.data(), POINTS, x.data());
        for (int i = 0; i < firstBlocks; i++) block(blocks[i], x, POINTS, y, up, tmp);
        // Two moments of the early blocks lie side by side in x, just as the next layer takes them.
        std::vector<float> h(STEPS * late);
        apply(pool, x.data(), STEPS, h.data());
        for (size_t i = firstBlocks; i < blocks.size(); i++) block(blocks[i], h, STEPS, y, up, tmp);
        for (int t = 0; t < STEPS; t++)
            for (int c = 0; c < late; c++) h[t * late + c] = h[t * late + c] * scale[c] + shift[c];
        std::vector<float> waves(STEPS * WAVES * WAVES), gate(STEPS), basis(count * WAVES * WAVES);
        apply(where, h.data(), STEPS, waves.data());
        apply(when, h.data(), STEPS, gate.data());
        for (int k = 0; k < count; k++)
            for (int u = 0; u < WAVES; u++)
                for (int v = 0; v < WAVES; v++)
                    basis[(k * WAVES + u) * WAVES + v] =
                        std::cos(PI * keys[2 * k] * u) * std::cos(PI * keys[2 * k + 1] * v);
        for (int t = 0; t < STEPS; t++) {
            float* row = out + t * (count + 1);
            float most = -1e30f, sum = 0;
            for (int k = 0; k < count; k++) {
                float z = 0;
                for (int i = 0; i < WAVES * WAVES; i++) z += waves[t * WAVES * WAVES + i] * basis[k * WAVES * WAVES + i];
                row[k + 1] = z;
                most = std::max(most, z);
            }
            for (int k = 0; k < count; k++) sum += std::exp(row[k + 1] - most);
            float all = most + std::log(sum), some = -soft(-gate[t]);
            row[0] = -soft(gate[t]);
            for (int k = 0; k < count; k++) row[k + 1] += some - all;
        }
        return true;
    }

  private:
    struct Layer {
        int in = 0, out = 0;
        std::vector<float> weights, bias;  // weights by input, then output
    };
    struct Block {
        int width = 0, dilation = 1;
        std::vector<float> near, shift;  // near by place in the kernel, then channel
        Layer up, down;
    };
    struct Reader {
        const uint8_t* data;
        size_t size, at = 0;
        bool good = true;
        int number() {
            int32_t v = 0;
            if (!good || size - at < 4) {
                good = false;
                return 0;
            }
            std::memcpy(&v, data + at, 4);
            at += 4;
            return v;
        }
        std::vector<float> floats(size_t n) {
            if (!good || n > (size - at) / 2) {
                good = false;
                return {};
            }
            std::vector<float> v(n);
            for (size_t i = 0; i < n; i++, at += 2) {
                uint16_t h;
                std::memcpy(&h, data + at, 2);
                v[i] = half(h);
            }
            return v;
        }
        Layer layer(int in, int out) {
            Layer l;
            l.in = in;
            l.out = out;
            l.weights = floats(static_cast<size_t>(in) * out);
            l.bias = floats(out);
            return l;
        }
        float half(uint16_t h) {
            int e = (h >> 10) & 31, m = h & 1023;
            if (e == 31) {  // Infinite, or no number at all.
                good = false;
                return 0;
            }
            float v = e == 0 ? std::ldexp(static_cast<float>(m), -24) : std::ldexp(static_cast<float>(m + 1024), e - 25);
            return h & 0x8000 ? -v : v;
        }
    };

    static bool numbers(const float* v, int n) {
        return std::all_of(v, v + n, [](float one) { return std::isfinite(one); });
    }

    static float soft(float v) { return v > 0 ? v + std::log1p(std::exp(-v)) : std::log1p(std::exp(v)); }

    // rows of x times the weights; four inputs at a time, which the compiler turns into vector code.
    static void apply(const Layer& l, const float* __restrict x, int rows, float* __restrict y) {
        const int n = l.out;
        for (int r = 0; r < rows; r++, x += l.in, y += n) {
            std::memcpy(y, l.bias.data(), n * sizeof(float));
            const float* w = l.weights.data();
            int i = 0;
            for (; i + 4 <= l.in; i += 4, w += 4 * n) {
                const float a = x[i], b = x[i + 1], c = x[i + 2], d = x[i + 3];
                const float *__restrict wa = w, *__restrict wb = w + n, *__restrict wc = w + 2 * n, *__restrict wd = w + 3 * n;
                for (int o = 0; o < n; o++) y[o] += a * wa[o] + b * wb[o] + c * wc[o] + d * wd[o];
            }
            for (; i < l.in; i++, w += n)
                for (int o = 0; o < n; o++) y[o] += x[i] * w[o];
        }
    }

    // 1 / (1 + e^-v), close enough and without a table, so that it runs as vector code. What is no number must not be
    // turned into a whole one below.
    static void gateBy(float* __restrict a, const float* __restrict b, int n) {
        for (int i = 0; i < n; i++) {
            const float in = std::isfinite(b[i]) ? b[i] : 0.f;
            float v = std::min(std::max(-in, -30.f), 30.f) * 1.44269504f;
            float whole = std::floor(v), part = v - whole;
            float p = 1.f + part * (0.693147180f + part * (0.240226507f + part * (0.0555041087f + part * (0.00961812911f + part * 0.00133335581f))));
            int32_t bits = (static_cast<int32_t>(whole) + 127) << 23;
            float two;
            std::memcpy(&two, &bits, 4);
            a[i] /= 1.f + p * two;
        }
    }

    void block(const Block& b, std::vector<float>& x, int rows, std::vector<float>& y, std::vector<float>& up,
               std::vector<float>& back) const {
        const int w = b.width, half = kernel / 2;
        y.resize(rows * w);
        for (int t = 0; t < rows; t++) {
            float* __restrict out = &y[t * w];
            std::memcpy(out, b.shift.data(), w * sizeof(float));
            for (int k = 0; k < kernel; k++) {
                int from = t + (k - half) * b.dilation;
                if (from < 0 || from >= rows) continue;
                const float *__restrict in = &x[from * w], *__restrict near = &b.near[k * w];
                for (int c = 0; c < w; c++) out[c] += in[c] * near[c];
            }
        }
        const int m = expand * w;
        up.resize(2 * m);
        back.resize(w);
        for (int t = 0; t < rows; t++) {
            apply(b.up, &y[t * w], 1, up.data());
            gateBy(up.data(), up.data() + m, m);
            apply(b.down, up.data(), 1, back.data());
            for (int c = 0; c < w; c++) x[t * w + c] += back[c];
        }
    }

    static void features(const float* p, float plain, float* out) {
        static const float S[7] = {-2, 3, 6, 7, 6, 3, -2}, D[7] = {-3, -2, -1, 0, 1, 2, 3}, A[7] = {5, 0, -3, -4, -3, 0, 5};
        for (int t = 0; t < POINTS; t++, out += INPUTS) {
            float s[3] = {}, d[3] = {}, a[3] = {};
            for (int k = 0; k < 7; k++) {
                const float* q = p + 3 * std::min(std::max(t + k - 3, 0), POINTS - 1);
                for (int i = 0; i < 3; i++) {
                    s[i] += q[i] * S[k] / 21;
                    d[i] += q[i] * D[k] / 28;
                    a[i] += q[i] * A[k] / 42;
                }
            }
            float x = s[0], y = s[1], vx = d[0] * 30, vy = d[1] * 10, ax = a[0] * 100, ay = a[1] * 35;
            float v2 = vx * vx + vy * vy, dt = d[2] * 40;
            out[0] = x * 2 - 1;
            out[1] = y * 2 - 1;
            out[2] = vx;
            out[3] = vy;
            out[4] = clamp(ax, 4);
            out[5] = clamp(ay, 4);
            out[6] = std::sqrt(v2 + 1e-6f);
            out[7] = clamp((vx * ay - vy * ax) / (v2 + 0.02f), 3);
            out[8] = dt;
            out[9] = std::log(std::max(dt, 0.f) + 0.05f);
            for (int u = 1; u < WAVES; u++) {
                out[9 + u] = std::cos(PI * u * x);
                out[16 + u] = std::cos(PI * u * y);
            }
            out[24] = plain;
        }
    }
    static float clamp(float v, float most) { return std::min(std::max(v, -most), most); }

    int kernel = 0, expand = 0, early = 0, late = 0, firstBlocks = 0;
    Layer stem, pool, where, when;
    std::vector<Block> blocks;
    std::vector<float> scale, shift;
};

}  // namespace swipe
