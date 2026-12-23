// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>

#include <memory>
#include <vector>

#include "swipe_net.h"

extern "C" JNIEXPORT jlong JNICALL Java_hu_keyboard_engine_SwipeEncoder_openNative(JNIEnv* env, jclass, jbyteArray file) {
    std::vector<uint8_t> bytes(env->GetArrayLength(file));
    env->GetByteArrayRegion(file, 0, bytes.size(), reinterpret_cast<jbyte*>(bytes.data()));
    auto net = std::make_unique<swipe::Net>();
    return net->load(bytes.data(), bytes.size()) ? reinterpret_cast<jlong>(net.release()) : 0;
}

extern "C" JNIEXPORT void JNICALL Java_hu_keyboard_engine_SwipeEncoder_closeNative(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<swipe::Net*>(handle);
}

extern "C" JNIEXPORT void JNICALL Java_hu_keyboard_engine_SwipeEncoder_runNative(
    JNIEnv* env, jclass, jlong handle, jfloatArray points, jfloatArray keys, jfloat plain, jfloatArray out) {
    auto net = reinterpret_cast<const swipe::Net*>(handle);
    const int count = env->GetArrayLength(keys) / 2;
    if (!net || count < 1 || env->GetArrayLength(points) != 3 * swipe::POINTS ||
        env->GetArrayLength(out) != swipe::STEPS * (count + 1))
        return;
    std::vector<float> path(3 * swipe::POINTS), middles(2 * count), result(swipe::STEPS * (count + 1));
    env->GetFloatArrayRegion(points, 0, path.size(), path.data());
    env->GetFloatArrayRegion(keys, 0, middles.size(), middles.data());
    net->run(path.data(), middles.data(), count, plain, result.data());
    env->SetFloatArrayRegion(out, 0, result.size(), result.data());
}
