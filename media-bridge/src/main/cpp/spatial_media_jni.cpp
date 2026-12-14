#include <jni.h>

#include <clocale>
#include <cstdlib>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

extern "C" {
#include <libavcodec/jni.h>
}
#include <mpv/client.h>

namespace {

struct Player {
    mpv_handle* handle = nullptr;
    jobject surface = nullptr;
    std::string last_event_error;
};


Player* from_handle(jlong value) {
    return reinterpret_cast<Player*>(static_cast<intptr_t>(value));
}

jlong to_handle(Player* value) {
    return static_cast<jlong>(reinterpret_cast<intptr_t>(value));
}

std::string utf8(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

int set_wid(Player* player, jobject surface) {
    int64_t wid = static_cast<int64_t>(reinterpret_cast<intptr_t>(surface));
    return mpv_set_option(player->handle, "wid", MPV_FORMAT_INT64, &wid);
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    std::setlocale(LC_NUMERIC, "C");
    av_jni_set_java_vm(vm, nullptr);
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeCreate(
    JNIEnv* env,
    jobject
) {
    auto* player = new Player();
    player->handle = mpv_create();
    if (!player->handle) {
        delete player;
        return 0;
    }
    return to_handle(player);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeConfigureEnvironment(
    JNIEnv* env,
    jobject,
    jstring font_config,
    jstring font_cache
) {
    const std::string config = utf8(env, font_config);
    const std::string cache = utf8(env, font_cache);
    if (config.empty() || cache.empty()) return JNI_FALSE;
    return setenv("FONTCONFIG_FILE", config.c_str(), 1) == 0 &&
        setenv("FONTCONFIG_PATH", "", 1) == 0
        ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeSetOption(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name,
    jstring value
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return MPV_ERROR_UNINITIALIZED;
    const std::string option = utf8(env, name);
    const std::string setting = utf8(env, value);
    return mpv_set_option_string(player->handle, option.c_str(), setting.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeInitialize(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* player = from_handle(handle);
    return player && player->handle ? mpv_initialize(player->handle) : MPV_ERROR_UNINITIALIZED;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeAttachSurface(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject surface
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle || !surface) return MPV_ERROR_INVALID_PARAMETER;
    // A player owns exactly one Surface for its entire lifetime.
    if (player->surface) return MPV_ERROR_INVALID_PARAMETER;
    player->surface = env->NewGlobalRef(surface);
    return player->surface ? set_wid(player, player->surface) : MPV_ERROR_NOMEM;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeCommand(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobjectArray arguments
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle || !arguments) return MPV_ERROR_INVALID_PARAMETER;
    const jsize length = env->GetArrayLength(arguments);
    if (length <= 0 || length > 64) return MPV_ERROR_INVALID_PARAMETER;
    std::vector<std::string> owned;
    std::vector<const char*> values;
    owned.reserve(length);
    values.reserve(length + 1);
    for (jsize index = 0; index < length; ++index) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(arguments, index));
        owned.push_back(utf8(env, item));
        env->DeleteLocalRef(item);
    }
    for (const auto& item : owned) values.push_back(item.c_str());
    values.push_back(nullptr);
    return mpv_command(player->handle, values.data());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeSetFlag(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name,
    jboolean value
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return MPV_ERROR_UNINITIALIZED;
    const std::string property = utf8(env, name);
    int flag = value == JNI_TRUE ? 1 : 0;
    return mpv_set_property(player->handle, property.c_str(), MPV_FORMAT_FLAG, &flag);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeSetDouble(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name,
    jdouble value
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return MPV_ERROR_UNINITIALIZED;
    const std::string property = utf8(env, name);
    double number = value;
    return mpv_set_property(player->handle, property.c_str(), MPV_FORMAT_DOUBLE, &number);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeSetString(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name,
    jstring value
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return MPV_ERROR_UNINITIALIZED;
    const std::string property = utf8(env, name);
    const std::string setting = utf8(env, value);
    const char* chars = setting.c_str();
    return mpv_set_property(player->handle, property.c_str(), MPV_FORMAT_STRING, &chars);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeGetLong(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return INT64_MIN;
    const std::string property = utf8(env, name);
    int64_t value = INT64_MIN;
    return mpv_get_property(player->handle, property.c_str(), MPV_FORMAT_INT64, &value) >= 0
        ? static_cast<jlong>(value) : static_cast<jlong>(INT64_MIN);
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeGetDouble(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return __builtin_nan("");
    const std::string property = utf8(env, name);
    double value = 0.0;
    return mpv_get_property(player->handle, property.c_str(), MPV_FORMAT_DOUBLE, &value) >= 0
        ? value : __builtin_nan("");
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeGetFlag(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return -1;
    const std::string property = utf8(env, name);
    int value = 0;
    return mpv_get_property(player->handle, property.c_str(), MPV_FORMAT_FLAG, &value) >= 0
        ? value : -1;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeGetUtf8(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return nullptr;
    const std::string property = utf8(env, name);
    char* value = nullptr;
    if (mpv_get_property(player->handle, property.c_str(), MPV_FORMAT_STRING, &value) < 0) return nullptr;
    // mpv returns UTF-8, not JNI modified UTF-8 (emoji and malformed metadata
    // must not reach NewStringUTF). Bound metadata before crossing JNI.
    const auto length = value ? strnlen(value, 4096) : 0;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(length));
    if (result && length) env->SetByteArrayRegion(result, 0, static_cast<jsize>(length),
        reinterpret_cast<const jbyte*>(value));
    mpv_free(value);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeWaitEvent(
    JNIEnv*,
    jobject,
    jlong handle,
    jdouble timeout_seconds
) {
    auto* player = from_handle(handle);
    if (!player || !player->handle) return MPV_EVENT_SHUTDOWN;
    mpv_event* event = mpv_wait_event(player->handle, timeout_seconds);
    if (event->event_id == MPV_EVENT_END_FILE) {
        const auto* end = static_cast<mpv_event_end_file*>(event->data);
        player->last_event_error = end && end->error < 0 ? mpv_error_string(end->error) : "";
    }
    return event->event_id;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeLastEventError(
    JNIEnv* env,
    jobject,
    jlong handle
) {
    auto* player = from_handle(handle);
    if (!player || player->last_event_error.empty()) return nullptr;
    return env->NewStringUTF(player->last_event_error.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeDestroy(
    JNIEnv* env,
    jobject,
    jlong handle
) {
    auto* player = from_handle(handle);
    if (!player) return;
    if (player->handle) {
        mpv_terminate_destroy(player->handle);
        player->handle = nullptr;
    }
    if (player->surface) env->DeleteGlobalRef(player->surface);
    delete player;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_zkwz_spatialstudio_media_LibmpvNative_nativeErrorString(
    JNIEnv* env,
    jobject,
    jint error
) {
    return env->NewStringUTF(mpv_error_string(error));
}
