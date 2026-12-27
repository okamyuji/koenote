#include "kn_engine.h"

#include <cstdio>
#include <cstring>
#include <exception>
#include <fstream>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "sherpa-onnx-c-api.h"

namespace {

constexpr int32_t kSampleRate = 16000;
// 発話の区切りは呼び出し側で決める。ここでは発話中かどうかだけを使う
constexpr float kVadMaxSpeechSeconds = 30;
constexpr float kVadBufferSeconds = 60;
// これより短い音声はモデルが受け付けない
constexpr int32_t kMinTextSamples = 1600;

template <auto Destroy>
struct Deleter {
  template <typename T>
  void operator()(const T *p) const {
    Destroy(p);
  }
};

template <typename T, auto Destroy>
using Handle = std::unique_ptr<const T, Deleter<Destroy>>;

using Vad = Handle<SherpaOnnxVoiceActivityDetector, SherpaOnnxDestroyVoiceActivityDetector>;
using Recognizer = Handle<SherpaOnnxOfflineRecognizer, SherpaOnnxDestroyOfflineRecognizer>;
using Diarizer = Handle<SherpaOnnxOnlineSpeakerDiarization, SherpaOnnxDestroyOnlineSpeakerDiarization>;
using OnlineStream = Handle<SherpaOnnxOnlineStream, SherpaOnnxDestroyOnlineStream>;
using TextStream = Handle<SherpaOnnxOfflineStream, SherpaOnnxDestroyOfflineStream>;
using TextResult = Handle<SherpaOnnxOfflineRecognizerResult, SherpaOnnxDestroyOfflineRecognizerResult>;

void require_file(const char *path) {
  if (!path || !std::ifstream(path)) throw std::runtime_error(std::string("ファイルを開けません: ") + (path ? path : ""));
}

template <typename T>
T require(T handle, const char *name) {
  if (!handle) throw std::runtime_error(std::string("読み込めません: ") + name);
  return handle;
}

Vad create_vad(const kn_config &c) {
  require_file(c.vad);
  SherpaOnnxVadModelConfig vad = {};
  vad.silero_vad.model = c.vad;
  vad.silero_vad.threshold = c.speech_threshold;
  vad.silero_vad.min_silence_duration = 0.1f;
  vad.silero_vad.min_speech_duration = 0.1f;
  vad.silero_vad.window_size = KN_SPEECH_WINDOW;
  vad.silero_vad.max_speech_duration = kVadMaxSpeechSeconds;
  vad.num_threads = 1;
  vad.provider = "cpu";
  return require(Vad(SherpaOnnxCreateVoiceActivityDetector(&vad, kVadBufferSeconds)), "発話判定のモデル");
}

Recognizer create_recognizer(const kn_config &c) {
  require_file(c.tokens);
  SherpaOnnxOfflineRecognizerConfig config = {};
  config.feat_config = {kSampleRate, c.feature_dim};
  config.decoding_method = "greedy_search";
  auto &model = config.model_config;
  model.tokens = c.tokens;
  model.num_threads = c.threads;
  model.provider = "cpu";
  std::string type = c.type ? c.type : "";
  if (type == "transducer" || type == "nemo_transducer") {
    require_file(c.encoder);
    require_file(c.decoder);
    require_file(c.joiner);
    model.transducer = {c.encoder, c.decoder, c.joiner};
    model.model_type = c.type;
  } else if (type == "sense_voice") {
    require_file(c.model);
    model.sense_voice.model = c.model;
    model.sense_voice.language = "ja";
    model.sense_voice.use_itn = 1;
  } else {
    throw std::runtime_error("対応していないモデルの種類です: " + type);
  }
  return require(Recognizer(SherpaOnnxCreateOfflineRecognizer(&config)), "文字起こしのモデル");
}

Diarizer create_diarizer(const kn_config &c) {
  require_file(c.diarization);
  SherpaOnnxOnlineSpeakerDiarizationConfig config = {};
  config.model = c.diarization;
  config.chunk_size_ms = c.diarization_chunk_ms;
  config.num_threads = c.diarization_threads;
  config.provider = "cpu";
  return require(Diarizer(SherpaOnnxCreateOnlineSpeakerDiarization(&config)), "話者分離のモデル");
}

}  // namespace

// 宣言の順がそのまま破棄の逆順になる。ストリームは本体より先に破棄する
struct kn_engine {
  Vad vad;
  Recognizer recognizer;
  Diarizer diarizer;
  OnlineStream speech;
  OnlineStream speakers;
  TextStream text_stream;
  TextResult text;

  explicit kn_engine(const kn_config &c)
      : vad(create_vad(c)),
        recognizer(create_recognizer(c)),
        diarizer(create_diarizer(c)),
        speech(require(OnlineStream(SherpaOnnxVoiceActivityDetectorCreateStream(vad.get())), "発話判定の入力")),
        speakers(require(OnlineStream(SherpaOnnxOnlineSpeakerDiarizationCreateStream(diarizer.get())), "話者分離の入力")) {}
};

kn_engine *kn_create(const kn_config *config, char *error, int32_t error_size) {
  try {
    return new kn_engine(*config);
  } catch (const std::exception &e) {
    snprintf(error, error_size, "%s", e.what());
  } catch (...) {
    snprintf(error, error_size, "モデルの読み込みに失敗しました");
  }
  return nullptr;
}

void kn_destroy(kn_engine *engine) { delete engine; }

int32_t kn_is_speech(kn_engine *engine, const float *window) {
  auto vad = engine->vad.get();
  auto stream = engine->speech.get();
  SherpaOnnxOnlineStreamAcceptWaveform(stream, kSampleRate, window, KN_SPEECH_WINDOW);
  while (SherpaOnnxVoiceActivityDetectorIsReady(vad, stream)) {
    SherpaOnnxVoiceActivityDetectorProcess(vad, stream);
    while (!SherpaOnnxVoiceActivityDetectorEmptyWithStream(vad, stream)) SherpaOnnxVoiceActivityDetectorPopWithStream(vad, stream);
  }
  return SherpaOnnxVoiceActivityDetectorDetectedWithStream(vad, stream);
}

void kn_reset_speech(kn_engine *engine) {
  SherpaOnnxVoiceActivityDetectorResetWithStream(engine->vad.get(), engine->speech.get());
}

int32_t kn_transcribe(kn_engine *engine, const float *pcm, int32_t n, kn_text *out) {
  *out = {};
  if (n < kMinTextSamples) return 1;
  try {
    engine->text.reset();
    engine->text_stream.reset(SherpaOnnxCreateOfflineStream(engine->recognizer.get()));
    SherpaOnnxAcceptWaveformOffline(engine->text_stream.get(), kSampleRate, pcm, n);
    SherpaOnnxDecodeOfflineStream(engine->recognizer.get(), engine->text_stream.get());
    engine->text.reset(SherpaOnnxGetOfflineStreamResult(engine->text_stream.get()));
  } catch (...) {
    return 0;
  }
  auto result = engine->text.get();
  if (!result) return 0;
  if (result->timestamps && result->tokens_arr) *out = {result->count, result->tokens_arr, result->timestamps};
  return 1;
}

void kn_feed_speakers(kn_engine *engine, const float *pcm, int32_t n) {
  SherpaOnnxOnlineStreamAcceptWaveform(engine->speakers.get(), kSampleRate, pcm, n);
}

void kn_finish_speakers(kn_engine *engine) { SherpaOnnxOnlineStreamInputFinished(engine->speakers.get()); }

int32_t kn_next_speakers(kn_engine *engine, kn_speakers *out) {
  auto diarizer = engine->diarizer.get();
  auto stream = engine->speakers.get();
  *out = {};
  int32_t ready = SherpaOnnxOnlineSpeakerDiarizationIsReady(diarizer, stream);
  if (ready <= 0) return ready;
  SherpaOnnxOnlineSpeakerDiarizationResult result = {};
  if (!SherpaOnnxOnlineSpeakerDiarizationDecodeStream(diarizer, stream) ||
      !SherpaOnnxOnlineSpeakerDiarizationGetResult(diarizer, stream, &result)) {
    return -1;
  }
  *out = {result.start_frame, result.num_frames, result.speaker_activity};
  return 1;
}
