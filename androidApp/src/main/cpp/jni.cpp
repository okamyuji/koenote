#include <jni.h>

#include <string>
#include <vector>

#include "kn_engine.h"

#define JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_work_okamyuji_koenote_NativeBridge_##name

namespace {

kn_engine *engine_of(jlong handle) { return reinterpret_cast<kn_engine *>(handle); }

std::string string_of(JNIEnv *env, jobjectArray array, jsize index) {
  auto item = static_cast<jstring>(env->GetObjectArrayElement(array, index));
  auto chars = env->GetStringUTFChars(item, nullptr);
  std::string result(chars);
  env->ReleaseStringUTFChars(item, chars);
  env->DeleteLocalRef(item);
  return result;
}

jbyteArray bytes_of(JNIEnv *env, const void *data, jsize size) {
  auto result = env->NewByteArray(size);
  env->SetByteArrayRegion(result, 0, size, static_cast<const jbyte *>(data));
  return result;
}

// 例外が起きる呼び出しの間も配列を必ず戻す
struct Samples {
  JNIEnv *env;
  jfloatArray array;
  jfloat *data;
  jsize size;
  Samples(JNIEnv *e, jfloatArray a) : env(e), array(a), data(e->GetFloatArrayElements(a, nullptr)), size(e->GetArrayLength(a)) {}
  ~Samples() { env->ReleaseFloatArrayElements(array, data, JNI_ABORT); }
};

}  // namespace

JNI(jlong, create)(JNIEnv *env, jobject, jobjectArray strings, jintArray numbers, jfloat threshold, jfloat word_score) {
  std::vector<std::string> s;
  for (jsize i = 0; i < env->GetArrayLength(strings); i++) s.push_back(string_of(env, strings, i));
  jint n[4];
  env->GetIntArrayRegion(numbers, 0, 4, n);
  kn_config config = {s[0].c_str(), s[1].c_str(), s[2].c_str(), s[3].c_str(), s[4].c_str(), s[5].c_str(),
                      s[6].c_str(), s[7].c_str(), s[8].c_str(), s[9].c_str(), s[10].c_str(), n[0], n[1], n[2], n[3], threshold, word_score};
  char error[512] = "";
  auto engine = kn_create(&config, error, sizeof error);
  if (!engine) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error);
  return reinterpret_cast<jlong>(engine);
}

JNI(void, destroy)(JNIEnv *, jobject, jlong handle) { kn_destroy(engine_of(handle)); }

JNI(jboolean, isSpeech)(JNIEnv *env, jobject, jlong handle, jfloatArray window) {
  return kn_is_speech(engine_of(handle), Samples(env, window).data) != 0;
}

// 単語を0区切りのUTF-8で返す。時刻はtimesの先頭から順に入れる。失敗ならnull
JNI(jbyteArray, transcribe)(JNIEnv *env, jobject, jlong handle, jfloatArray pcm, jobjectArray times) {
  kn_text text;
  Samples samples(env, pcm);
  if (!kn_transcribe(engine_of(handle), samples.data, samples.size, &text)) return nullptr;
  std::string joined;
  for (int32_t i = 0; i < text.count; i++) joined.append(text.tokens[i]).push_back('\0');
  auto array = env->NewFloatArray(text.count);
  env->SetFloatArrayRegion(array, 0, text.count, text.times);
  env->SetObjectArrayElement(times, 0, array);
  return bytes_of(env, joined.data(), static_cast<jsize>(joined.size()));
}

// 失敗ならnull
JNI(jbyteArray, punctuate)(JNIEnv *env, jobject, jlong handle, jcharArray text) {
  std::vector<jchar> chars(env->GetArrayLength(text));
  env->GetCharArrayRegion(text, 0, static_cast<jsize>(chars.size()), chars.data());
  std::vector<uint8_t> marks(chars.size());
  auto size = static_cast<int32_t>(chars.size());
  return kn_punctuate(engine_of(handle), chars.data(), size, marks.data()) ? bytes_of(env, marks.data(), size) : nullptr;
}

JNI(void, feedSpeakers)(JNIEnv *env, jobject, jlong handle, jfloatArray pcm) {
  Samples samples(env, pcm);
  kn_feed_speakers(engine_of(handle), samples.data, samples.size);
}

JNI(void, finishSpeakers)(JNIEnv *, jobject, jlong handle) { kn_finish_speakers(engine_of(handle)); }

JNI(jbyteArray, nextSpeakers)(JNIEnv *env, jobject, jlong handle) {
  kn_speakers speakers;
  int32_t status = kn_next_speakers(engine_of(handle), &speakers);
  if (status < 0) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "話者を分けられませんでした");
  return status == 1 ? bytes_of(env, speakers.masks, speakers.frames) : nullptr;
}
