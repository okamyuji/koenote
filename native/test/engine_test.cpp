#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>

#include "../kn_engine.h"

static int failures = 0;

static void check(bool ok, const char *name) {
  printf("%s %s\n", ok ? "PASS" : "FAIL", name);
  if (!ok) failures++;
}

static std::vector<float> read_wav(const std::string &path) {
  std::ifstream in(path, std::ios::binary);
  std::vector<char> bytes((std::istreambuf_iterator<char>(in)), {});
  const char tag[] = "data";
  auto at = std::search(bytes.begin(), bytes.end(), tag, tag + 4);
  if (at == bytes.end()) {
    fprintf(stderr, "音声を読めません: %s\n", path.c_str());
    exit(2);
  }
  auto begin = reinterpret_cast<const int16_t *>(&*(at + 8));
  auto end = reinterpret_cast<const int16_t *>(bytes.data() + bytes.size() - (bytes.end() - at) % 2);
  std::vector<float> pcm;
  for (auto p = begin; p < end; p++) pcm.push_back(*p / 32768.0f);
  return pcm;
}

static int count_speech(kn_engine *engine, const std::vector<float> &pcm) {
  int speech = 0;
  for (size_t i = 0; i + KN_SPEECH_WINDOW <= pcm.size(); i += KN_SPEECH_WINDOW)
    speech += kn_is_speech(engine, pcm.data() + i);
  return speech;
}

static void test_text(kn_engine *engine, const std::vector<float> &pcm) {
  kn_text text = {};
  check(kn_transcribe(engine, pcm.data(), (int32_t)pcm.size(), &text) == 1, "文字起こしが成功する");
  std::string joined;
  for (int i = 0; i < text.count; i++) joined += text.tokens[i];
  check(joined.find("絶望的") != std::string::npos, "話した言葉が文字になる");
  check(text.count > 0 && std::is_sorted(text.times, text.times + text.count), "単語の時刻が順に並ぶ");
}

static void test_short_text(kn_engine *engine) {
  std::vector<float> silence(1600);
  kn_text text = {};
  check(kn_transcribe(engine, silence.data(), 160, &text) == 1 && text.count == 0, "0.1秒未満は文字なしで成功する");
  check(kn_transcribe(engine, silence.data(), 1600, &text) == 1, "0.1秒の音声を処理できる");
}

static std::string punctuate(kn_engine *engine, const std::u16string &text) {
  std::vector<uint8_t> marks(text.size() + 1, 9);
  if (!kn_punctuate(engine, reinterpret_cast<const uint16_t *>(text.data()), (int32_t)text.size(), marks.data())) return "失敗";
  std::string result;
  for (size_t i = 0; i < text.size(); i++) result += static_cast<char>('0' + marks[i]);
  return marks[text.size()] == 9 ? result : "範囲外に書いた";
}

static void test_punctuation(kn_engine *engine) {
  // 明日の会議は何時からですか？資料は私が用意しておくので、先に始めていてください。
  check(punctuate(engine, u"明日の会議は何時からですか資料は私が用意しておくので先に始めていてください") ==
            "0000000000003000000000000100000000002",
        "句読点と疑問符の位置が分かる");
  check(punctuate(engine, u"𠮟A\u00e9").size() == 4, "語彙にない文字を渡しても落ちない");
  check(punctuate(engine, std::u16string(KN_MAX_PUNCTUATED, u'あ')).size() == KN_MAX_PUNCTUATED, "上限の長さを処理できる");
  check(punctuate(engine, std::u16string(KN_MAX_PUNCTUATED + 1, u'あ')) == "失敗", "上限を超えたら失敗を返す");
  check(punctuate(engine, u"") == "失敗", "空なら失敗を返す");
}

static void test_speech(kn_engine *engine, const std::vector<float> &pcm) {
  check(count_speech(engine, pcm) > (int)(pcm.size() / KN_SPEECH_WINDOW / 2), "話している間を発話と判定する");
  std::vector<float> silence(32000);
  count_speech(engine, silence);
  check(count_speech(engine, silence) == 0, "話し終えたあとの無音を発話と判定しない");
}

static void test_speakers(kn_engine *engine, const std::vector<float> &pcm) {
  kn_speakers speakers = {};
  check(kn_next_speakers(engine, &speakers) == 0, "音声が足りない間は話者の結果がない");
  kn_feed_speakers(engine, pcm.data(), (int32_t)pcm.size());
  kn_finish_speakers(engine);
  int64_t next = 0, spoken = 0;
  int status;
  bool contiguous = true;
  while ((status = kn_next_speakers(engine, &speakers)) == 1) {
    contiguous = contiguous && speakers.start_frame == next;
    next = speakers.start_frame + speakers.frames;
    spoken += speakers.frames - std::count(speakers.masks, speakers.masks + speakers.frames, 0);
  }
  check(status == 0, "話者分離が失敗せずに終わる");
  check(contiguous && next * 160 >= (int64_t)pcm.size() - 160, "話者の結果が音声全体を途切れなく覆う");
  check(spoken > next / 2, "話している間に話者が付く");
}

static std::string creation_error(const kn_config &config) {
  char error[256] = "";
  kn_engine *engine = kn_create(&config, error, sizeof error);
  if (engine) {
    kn_destroy(engine);
    return "";
  }
  return error[0] ? error : "理由なし";
}

static std::string text_with(const kn_config &base, const char *words, float score, const std::vector<float> &pcm) {
  kn_config config = base;
  config.words = words;
  config.word_score = score;
  char error[256] = "";
  kn_engine *engine = kn_create(&config, error, sizeof error);
  if (!engine) return error;
  kn_text text = {};
  std::string joined = "失敗";
  if (kn_transcribe(engine, pcm.data(), (int32_t)pcm.size(), &text)) {
    joined.clear();
    for (int i = 0; i < text.count; i++) joined += text.tokens[i];
  }
  kn_destroy(engine);
  return joined;
}

static void test_words(const kn_config &config, const std::vector<float> &pcm) {
  check(text_with(config, "川口花/てんすう", 5, pcm).find("てんすう") != std::string::npos, "登録した言葉を優先する");
  check(text_with(config, "川口花/コーヒーズ", 3, pcm).find("絶望的") != std::string::npos, "関係のない言葉を登録しても本文が変わらない");
}

static void test_failures(const kn_config &config, const std::string &missing) {
  kn_config broken = config;
  broken.encoder = missing.c_str();
  check(creation_error(broken).find(missing) != std::string::npos, "足りないファイルの名前を理由に含める");
  broken = config;
  broken.type = "unknown";
  check(creation_error(broken).find("unknown") != std::string::npos, "知らない種類の名前を理由に含める");
  broken = config;
  broken.encoder = config.tokens;
  check(!creation_error(broken).empty(), "壊れたモデルでも落ちずに失敗を返す");
  broken = config;
  broken.punctuation_vocab = config.tokens;
  check(creation_error(broken).find("[CLS]") != std::string::npos, "語彙の取り違えを理由に含める");
  kn_destroy(nullptr);
}

int main(int argc, char **argv) {
  if (argc != 2) {
    fprintf(stderr, "使い方: engine_test <リポジトリの場所>\n");
    return 2;
  }
  std::string root = argv[1], asr = root + "/models/kanaria/";
  std::string encoder = asr + "encoder.q8.onnx", decoder = asr + "decoder.onnx", joiner = asr + "joiner.onnx",
              tokens = asr + "tokens.txt", vad = root + "/models/vad/silero_vad.onnx",
              diarization = root + "/models/diarization/diarization.onnx",
              punctuation = root + "/models/punctuation/punctuation.onnx", vocab = root + "/models/punctuation/vocab.txt";
  kn_config config = {"transducer", encoder.c_str(), decoder.c_str(), joiner.c_str(), "", tokens.c_str(),
                      vad.c_str(),  diarization.c_str(), punctuation.c_str(), vocab.c_str(), "", 80, 2, 2, 27200, 0.4f, 3.0f};
  char error[256] = "";
  kn_engine *engine = kn_create(&config, error, sizeof error);
  check(engine != nullptr, "正しい設定で作れる");
  if (!engine) fprintf(stderr, "%s\n", error);
  if (engine) {
    auto pcm = read_wav(root + "/native/deps/audio/speech.wav");
    test_text(engine, pcm);
    test_short_text(engine);
    test_punctuation(engine);
    test_speech(engine, pcm);
    test_speakers(engine, pcm);
    kn_destroy(engine);
  }
  test_words(config, read_wav(root + "/native/deps/audio/speech.wav"));
  test_failures(config, asr + "missing.onnx");
  return failures ? 1 : 0;
}
