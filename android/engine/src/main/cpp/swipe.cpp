// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>

#include <memory>
#include <vector>

#include "guard.h"
#include "swipe_net.h"

// As many as SwipeEncoder.java lets through: x and y of 64 keys.
constexpr int KEY_NUMBERS = 128;

extern "C" JNIEXPORT jlong JNICALL Java_hu_keyboard_engine_SwipeEncoder_openNative(JNIEnv* env, jclass, jbyteArray file) {
    return guard::run(env, jlong{0}, [&]() -> jlong {
        if (!file) return 0;
        std::vector<uint8_t> bytes(env->GetArrayLength(file));
        env->GetByteArrayRegion(file, 0, bytes.size(), reinterpret_cast<jbyte*>(bytes.data()));
        auto net = std::make_unique<swipe::Net>();
        return net->load(bytes.data(), bytes.size()) ? reinterpret_cast<jlong>(net.release()) : 0;
    });
}

extern "C" JNIEXPORT void JNICALL Java_hu_keyboard_engine_SwipeEncoder_closeNative(JNIEnv* env, jclass, jlong handle) {
    guard::run(env, [&] { delete reinterpret_cast<swipe::Net*>(handle); });
}

extern "C" JNIEXPORT void JNICALL Java_hu_keyboard_engine_SwipeEncoder_runNative(
    JNIEnv* env, jclass, jlong handle, jfloatArray points, jfloatArray keys, jfloat plain, jfloatArray out) {
    guard::run(env, [&] {
        auto net = reinterpret_cast<const swipe::Net*>(handle);
        const int numbers = keys ? env->GetArrayLength(keys) : 0, count = numbers / 2;
        if (!net || !points || !out || numbers < 2 || numbers % 2 != 0 || numbers > KEY_NUMBERS ||
            env->GetArrayLength(points) != 3 * swipe::POINTS ||
            env->GetArrayLength(out) != swipe::STEPS * (count + 1)) {
            guard::refuse(env, "java/lang/IllegalArgumentException", "Not a path over the keys");
            return;
        }
        std::vector<float> path(3 * swipe::POINTS), middles(2 * count), result(swipe::STEPS * (count + 1));
        env->GetFloatArrayRegion(points, 0, path.size(), path.data());
        env->GetFloatArrayRegion(keys, 0, middles.size(), middles.data());
        if (net->run(path.data(), middles.data(), count, plain, result.data()))
            env->SetFloatArrayRegion(out, 0, result.size(), result.data());
        else
            guard::refuse(env, "java/lang/IllegalArgumentException", "A place that is no number");
    });
}
