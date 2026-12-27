// SPDX-License-Identifier: GPL-3.0-only
// What goes wrong in native code, such as too little memory, reaches Java as an exception. A C++ exception that
// leaves a JNI function would end the whole app instead.
#pragma once
#include <jni.h>

namespace guard {

inline void refuse(JNIEnv* env, const char* type, const char* why) {
    if (env->ExceptionCheck()) return;  // Java knows already.
    jclass found = env->FindClass(type);
    if (found) env->ThrowNew(found, why);
}

// Runs the body of a JNI function; the result is failed if anything was thrown in it.
template <typename Result, typename Body>
Result run(JNIEnv* env, Result failed, Body body) noexcept {
    try {
        return body();
    } catch (...) {
        refuse(env, "java/lang/IllegalStateException", "The native engine has failed");
        return failed;
    }
}

template <typename Body>
void run(JNIEnv* env, Body body) noexcept {
    run(env, 0, [&] {
        body();
        return 0;
    });
}

}  // namespace guard
