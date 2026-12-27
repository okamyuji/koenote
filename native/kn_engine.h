// 発話判定、文字起こし、話者分離をまとめた層。音声はすべて16kHz、モノラル、-1〜1のfloat
// 1つのkn_engineは1つのスレッドから使う。返したポインターは次の同じ関数の呼び出しまで有効
#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define KN_SPEECH_WINDOW 512

typedef struct kn_engine kn_engine;

typedef struct {
  const char *type;  // transducer、nemo_transducer、sense_voice
  const char *encoder;
  const char *decoder;
  const char *joiner;
  const char *model;  // sense_voiceだけで使う
  const char *tokens;
  const char *vad;
  const char *diarization;
  const char *punctuation;  // 空なら句読点を付けない
  const char *punctuation_vocab;
  const char *words;  // 優先する言葉を「/」で区切る。空なら使わない。transducerだけで使える
  int32_t feature_dim;
  int32_t threads;
  int32_t diarization_threads;
  int32_t diarization_chunk_ms;
  float speech_threshold;
  float word_score;
} kn_config;

typedef struct {
  int32_t count;
  const char *const *tokens;
  const float *times;  // 渡した音声の先頭からの秒数
} kn_text;

typedef struct {
  int64_t start_frame;  // 10ミリ秒を1とする位置
  int32_t frames;
  const uint8_t *masks;  // ビットiが話者iの発話を表す
} kn_speakers;

// 失敗するとNULLを返し、理由をerrorに書く
kn_engine *kn_create(const kn_config *config, char *error, int32_t error_size);
void kn_destroy(kn_engine *engine);

// KN_SPEECH_WINDOW個の標本を渡し、発話中なら1を返す
int32_t kn_is_speech(kn_engine *engine, const float *window);

// 成功なら1、失敗なら0
int32_t kn_transcribe(kn_engine *engine, const float *pcm, int32_t n, kn_text *out);

// 一度に渡せる文字数の上限
#define KN_MAX_PUNCTUATED 510
// 句読点のない文を渡し、各文字の後ろに付く記号をmarksに書く。0はなし、1は「、」、2は「。」、3は「？」
// 成功なら1、失敗なら0
int32_t kn_punctuate(kn_engine *engine, const uint16_t *text, int32_t n, uint8_t *marks);

void kn_feed_speakers(kn_engine *engine, const float *pcm, int32_t n);
void kn_finish_speakers(kn_engine *engine);
// 結果があれば1、なければ0、失敗なら-1
int32_t kn_next_speakers(kn_engine *engine, kn_speakers *out);

#ifdef __cplusplus
}
#endif
