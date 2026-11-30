// Self-implemented streaming zipformer2 transducer model (MNN backend).
//
// Reference algorithm: sherpa-onnx (https://github.com/k2-fsa/sherpa-onnx),
// Apache-2.0. Independent implementation on top of MNN.
#include "zipformer2_model.h"

#include <android/log.h>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <map>
#include <numeric>
#include <sstream>
#include <stdexcept>
#include <string>

#include "mnn_backend.h"

#define LOG_TAG "Zipformer2Model"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace xime_asr {

namespace {

constexpr int kCpuThreads = 2;

int g_backend_type = xime_mnn::kBackendCpu;
int g_backend_used = xime_mnn::kBackendCpu;

}  // namespace

void SetBackendType(int type) { g_backend_type = type; }
int BackendType() { return g_backend_type; }
int BackendUsed() { return g_backend_used; }

namespace {


struct Net {
  std::shared_ptr<MNN::Interpreter> net;
  MNN::Session *session = nullptr;

  ~Net() {
    if (net && session) net->releaseSession(session);
    session = nullptr;
  }
};

std::vector<std::string> BuildEncoderInputNames(int layers) {
  std::vector<std::string> v;
  v.emplace_back("x");
  for (int i = 0; i < layers; ++i) {
    const std::string s = std::to_string(i);
    v.push_back("cached_key_" + s);
    v.push_back("cached_nonlin_attn_" + s);
    v.push_back("cached_val1_" + s);
    v.push_back("cached_val2_" + s);
    v.push_back("cached_conv1_" + s);
    v.push_back("cached_conv2_" + s);
  }
  v.emplace_back("embed_states");
  v.emplace_back("processed_lens");
  return v;
}

std::vector<std::string> BuildEncoderOutputNames(int layers) {
  std::vector<std::string> v;
  v.emplace_back("encoder_out");
  for (int i = 0; i < layers; ++i) {
    const std::string s = std::to_string(i);
    v.push_back("new_cached_key_" + s);
    v.push_back("new_cached_nonlin_attn_" + s);
    v.push_back("new_cached_val1_" + s);
    v.push_back("new_cached_val2_" + s);
    v.push_back("new_cached_conv1_" + s);
    v.push_back("new_cached_conv2_" + s);
  }
  v.emplace_back("new_embed_states");
  v.emplace_back("new_processed_lens");
  return v;
}

std::map<std::string, std::string> ReadMetaFile(const std::string &path) {
  std::ifstream f(path);
  std::map<std::string, std::string> meta;
  if (!f) return meta;
  std::string line;
  while (std::getline(f, line)) {
    if (line.empty() || line[0] == '#') continue;
    const auto eq = line.find('=');
    if (eq == std::string::npos) continue;
    meta[line.substr(0, eq)] = line.substr(eq + 1);
  }
  return meta;
}

std::vector<int32_t> ParseIntList(const std::string &s) {
  std::vector<int32_t> out;
  std::stringstream ss(s);
  std::string item;
  while (std::getline(ss, item, ',')) {
    if (item.empty()) continue;
    out.push_back(std::stoi(item));
  }
  return out;
}

bool SameShape(const std::vector<int> &cur, const std::vector<int64_t> &want) {
  if (cur.size() != want.size()) return false;
  for (size_t i = 0; i < cur.size(); ++i) {
    if (static_cast<int64_t>(cur[i]) != want[i]) return false;
  }
  return true;
}

std::vector<int> ToIntShape(const std::vector<int64_t> &s) {
  std::vector<int> out(s.size());
  for (size_t i = 0; i < s.size(); ++i) out[i] = static_cast<int>(s[i]);
  return out;
}

}  // namespace

struct Zipformer2Model::Impl {
  Net encoder;
  Net decoder;
  Net joiner;

  explicit Impl(const AsrModelPaths &paths);
};

Zipformer2Model::Impl::Impl(const AsrModelPaths &paths) {
  auto load = [](Net &n, const std::string &path) {
    MNN::Interpreter *raw = MNN::Interpreter::createFromFile(path.c_str());
    if (!raw) {
      LOGE("Failed to load MNN model: %s", path.c_str());
      throw std::runtime_error("load mnn model failed: " + path);
    }
    n.net = std::shared_ptr<MNN::Interpreter>(raw, [](MNN::Interpreter *p) {
      MNN::Interpreter::destroy(p);
    });

    // 与联想/手写一致：ARMv8.2+ 走 fp16，其余设备自动退化到 fp32
    const auto precision = MNN::BackendConfig::Precision_Low;
    MNN::ScheduleConfig cfg;
    MNN::BackendConfig backend;
    const int resolved = xime_mnn::ResolveBackend(g_backend_type);
    xime_mnn::ApplyBackend(cfg, backend, resolved, kCpuThreads, precision);

    n.session = n.net->createSession(cfg);
    if (!n.session && xime_mnn::IsGpu(resolved)) {
      LOGW("OpenCL session failed, falling back to CPU: %s", path.c_str());
      xime_mnn::ApplyBackend(cfg, backend, xime_mnn::kBackendCpu, kCpuThreads, precision);
      n.session = n.net->createSession(cfg);
      g_backend_used = xime_mnn::kBackendCpu;
    } else if (n.session) {
      g_backend_used = resolved;
    }
    if (!n.session) {
      LOGE("Failed to create MNN session: %s", path.c_str());
      throw std::runtime_error("create mnn session failed: " + path);
    }
  };

  load(encoder, paths.encoder);
  load(decoder, paths.decoder);
  load(joiner, paths.joiner);
}

Zipformer2Model::Zipformer2Model(const AsrModelPaths &paths)
    : impl_(new Impl(paths)) {
  // ---- 元数据（sidecar，由转换时从 ONNX metadata 导出）----
  const std::string meta_path = paths.encoder + ".meta";
  auto meta = ReadMetaFile(meta_path);
  if (meta.empty()) {
    LOGE("encoder meta file missing/empty: %s", meta_path.c_str());
    throw std::runtime_error("encoder meta missing");
  }
  auto read_int = [&](const char *key, int32_t def) {
    auto it = meta.find(key);
    if (it == meta.end() || it->second.empty()) return def;
    return std::stoi(it->second);
  };

  decode_chunk_len_ = read_int("decode_chunk_len", 0);
  if (decode_chunk_len_ <= 0) {
    throw std::runtime_error("encoder meta missing decode_chunk_len");
  }
  if (meta.count("feature") && meta["feature"] == "whisper") {
    use_whisper_feature_ = true;
  }

  if (meta.count("num_encoder_layers")) {
    num_encoder_layers_ = ParseIntList(meta["num_encoder_layers"]);
  }
  int layers = std::accumulate(num_encoder_layers_.begin(),
                               num_encoder_layers_.end(), 0);

  // 元数据缺失时按 cached_key_* 探测层数，避免硬编码
  if (layers <= 0) {
    for (int i = 0;; ++i) {
      const std::string probe = "cached_key_" + std::to_string(i);
      if (!impl_->encoder.net->getSessionInput(impl_->encoder.session,
                                               probe.c_str())) {
        layers = i;
        break;
      }
    }
    num_encoder_layers_ = {layers};
  }
  if (layers <= 0) throw std::runtime_error("cannot determine encoder layers");

  encoder_input_names_ = BuildEncoderInputNames(layers);
  encoder_output_names_ = BuildEncoderOutputNames(layers);

  // T 与特征维取自 x 的实际形状
  if (MNN::Tensor *x = impl_->encoder.net->getSessionInput(
          impl_->encoder.session, "x")) {
    const auto shape = x->shape();
    if (shape.size() == 3) {
      T_ = shape[1];
      feature_dim_ = shape[2];
    }
  }
  if (T_ <= 0) T_ = read_int("T", 0);
  if (T_ <= 0) throw std::runtime_error("cannot determine encoder chunk size");

  // decoder: y (N, context_size) -> decoder_out (N, dim)
  decoder_input_names_.emplace_back("y");
  decoder_output_names_.emplace_back("decoder_out");
  if (MNN::Tensor *y = impl_->decoder.net->getSessionInput(
          impl_->decoder.session, "y")) {
    const auto shape = y->shape();
    if (shape.size() == 2 && shape[1] > 0) context_size_ = shape[1];
  }
  context_size_ = read_int("context_size", context_size_);

  // joiner: encoder_out + decoder_out -> logit
  joiner_input_names_ = {"encoder_out", "decoder_out"};
  joiner_output_names_ = {"logit"};
  vocab_size_ = read_int("vocab_size", 0);

  if (context_size_ <= 0) throw std::runtime_error("cannot determine context_size");
  LOGI("encoder: T=%d decode_chunk_len=%d layers=%d feature_dim=%d feature=%s",
       T_, decode_chunk_len_, layers, feature_dim_,
       use_whisper_feature_ ? "whisper" : "fbank");
  LOGI("decoder: context_size=%d vocab_size=%d", context_size_, vocab_size_);
}

Zipformer2Model::~Zipformer2Model() = default;

std::vector<Tensor> Zipformer2Model::GetEncoderInitStates() const {
  std::vector<Tensor> ans;
  for (size_t i = 1; i < encoder_input_names_.size(); ++i) {
    const std::string &name = encoder_input_names_[i];
    MNN::Tensor *t = impl_->encoder.net->getSessionInput(
        impl_->encoder.session, name.c_str());
    if (!t) {
      throw std::runtime_error("encoder input missing: " + name);
    }
    std::vector<int64_t> shape;
    for (int d : t->shape()) shape.push_back(d <= 0 ? 1 : d);  // 动态 batch -> 1
    const bool is_int = name == "processed_lens";
    ans.push_back(Tensor::Zeros(shape, is_int));
  }
  return ans;
}

namespace {

// 按需 resize：形状未变时跳过 resizeSession（每 chunk 都重设代价明显）
void EnsureShapes(Net &n, const std::vector<std::pair<std::string, const Tensor *>> &feed) {
  bool need = false;
  for (const auto &kv : feed) {
    MNN::Tensor *t = n.net->getSessionInput(n.session, kv.first.c_str());
    if (!t) continue;
    if (!SameShape(t->shape(), kv.second->shape)) {
      n.net->resizeTensor(t, ToIntShape(kv.second->shape));
      need = true;
    }
  }
  if (need) n.net->resizeSession(n.session);
}

void CopyIn(Net &n, const std::string &name, const Tensor &v) {
  MNN::Tensor *dst = n.net->getSessionInput(n.session, name.c_str());
  if (!dst) throw std::runtime_error("input missing: " + name);
  MNN::Tensor host(dst, dst->getDimensionType());
  if (v.is_int) {
    std::memcpy(host.host<int32_t>(), v.i32.data(), v.bytes());
  } else {
    std::memcpy(host.host<float>(), v.f32.data(), v.bytes());
  }
  dst->copyFromHostTensor(&host);
}

Tensor ReadOut(Net &n, const std::string &name) {
  MNN::Tensor *src = n.net->getSessionOutput(n.session, name.c_str());
  if (!src) throw std::runtime_error("output missing: " + name);
  MNN::Tensor host(src, src->getDimensionType());
  src->copyToHostTensor(&host);

  Tensor out;
  for (int d : host.shape()) out.shape.push_back(d);
  const auto type = src->getType();
  out.is_int = type.code == halide_type_int;
  if (out.is_int) {
    out.i32.assign(out.Numel(), 0);
    std::memcpy(out.i32.data(), host.host<int32_t>(), out.bytes());
  } else {
    out.f32.assign(out.Numel(), 0.0f);
    std::memcpy(out.f32.data(), host.host<float>(), out.bytes());
  }
  return out;
}

void Run(Net &n, const std::vector<std::pair<std::string, const Tensor *>> &feed) {
  EnsureShapes(n, feed);
  for (const auto &kv : feed) CopyIn(n, kv.first, *kv.second);
  n.net->runSession(n.session);
}

}  // namespace

std::pair<Tensor, std::vector<Tensor>> Zipformer2Model::RunEncoder(
    const Tensor &features, const std::vector<Tensor> &states) {
  if (states.size() + 1 != encoder_input_names_.size()) {
    throw std::runtime_error("encoder state count mismatch");
  }
  std::vector<std::pair<std::string, const Tensor *>> feed;
  feed.reserve(states.size() + 1);
  feed.emplace_back(encoder_input_names_[0], &features);
  for (size_t i = 0; i < states.size(); ++i) {
    feed.emplace_back(encoder_input_names_[i + 1], &states[i]);
  }
  Run(impl_->encoder, feed);

  Tensor encoder_out = ReadOut(impl_->encoder, encoder_output_names_[0]);
  std::vector<Tensor> next_states;
  next_states.reserve(encoder_output_names_.size() - 1);
  for (size_t i = 1; i < encoder_output_names_.size(); ++i) {
    next_states.push_back(ReadOut(impl_->encoder, encoder_output_names_[i]));
  }
  return {std::move(encoder_out), std::move(next_states)};
}

Tensor Zipformer2Model::RunDecoder(const Tensor &decoder_input) {
  std::vector<std::pair<std::string, const Tensor *>> feed;
  feed.emplace_back(decoder_input_names_[0], &decoder_input);
  Run(impl_->decoder, feed);
  return ReadOut(impl_->decoder, decoder_output_names_[0]);
}

Tensor Zipformer2Model::RunJoiner(const Tensor &encoder_out,
                                  const Tensor &decoder_out) {
  // 按模型声明的输入顺序喂入（转换后 encoder_out 在前）
  std::vector<std::pair<std::string, const Tensor *>> feed;
  const bool enc_first =
      joiner_input_names_[0].find("encoder") != std::string::npos;
  if (enc_first) {
    feed.emplace_back(joiner_input_names_[0], &encoder_out);
    feed.emplace_back(joiner_input_names_[1], &decoder_out);
  } else {
    feed.emplace_back(joiner_input_names_[0], &decoder_out);
    feed.emplace_back(joiner_input_names_[1], &encoder_out);
  }
  Run(impl_->joiner, feed);
  return ReadOut(impl_->joiner, joiner_output_names_[0]);
}

std::vector<Tensor> Zipformer2Model::StackStates(
    const std::vector<std::vector<Tensor>> &states) const {
  const int32_t batch_size = static_cast<int32_t>(states.size());
  std::vector<Tensor> ans;
  const int32_t num_states = static_cast<int32_t>(states[0].size());
  ans.reserve(static_cast<size_t>(num_states));

  for (int32_t i = 0; i < (num_states - 2) / 6; ++i) {
    const int32_t axes[6] = {1, 1, 1, 1, 0, 0};
    for (int32_t k = 0; k < 6; ++k) {
      std::vector<const Tensor *> refs;
      refs.reserve(static_cast<size_t>(batch_size));
      for (int32_t n = 0; n < batch_size; ++n) {
        refs.push_back(&states[static_cast<size_t>(n)][static_cast<size_t>(6 * i + k)]);
      }
      ans.push_back(tensor_ops::Cat(refs, axes[k]));
    }
  }

  for (int32_t tail = 2; tail >= 1; --tail) {
    std::vector<const Tensor *> refs;
    for (int32_t n = 0; n < batch_size; ++n) {
      refs.push_back(&states[static_cast<size_t>(n)][static_cast<size_t>(num_states - tail)]);
    }
    ans.push_back(tensor_ops::Cat(refs, 0));
  }
  return ans;
}

std::vector<std::vector<Tensor>> Zipformer2Model::UnStackStates(
    const std::vector<Tensor> &states) const {
  const int32_t m = std::accumulate(num_encoder_layers_.begin(),
                                    num_encoder_layers_.end(), 0);
  if (states.empty() || states[0].shape.size() < 2) {
    throw std::runtime_error("invalid encoder states");
  }
  const int32_t batch_size = static_cast<int32_t>(states[0].shape[1]);
  std::vector<std::vector<Tensor>> ans(static_cast<size_t>(batch_size));

  const int32_t axes[6] = {1, 1, 1, 1, 0, 0};
  for (int32_t i = 0; i < m; ++i) {
    for (int32_t k = 0; k < 6; ++k) {
      auto parts = tensor_ops::Unbind(states[static_cast<size_t>(i * 6 + k)], axes[k]);
      for (int32_t n = 0; n < batch_size; ++n) {
        ans[static_cast<size_t>(n)].push_back(std::move(parts[static_cast<size_t>(n)]));
      }
    }
  }
  {
    auto parts = tensor_ops::Unbind(states[static_cast<size_t>(m * 6)], 0);
    for (int32_t n = 0; n < batch_size; ++n) {
      ans[static_cast<size_t>(n)].push_back(std::move(parts[static_cast<size_t>(n)]));
    }
  }
  {
    auto parts = tensor_ops::Unbind(states[static_cast<size_t>(m * 6 + 1)], 0);
    for (int32_t n = 0; n < batch_size; ++n) {
      ans[static_cast<size_t>(n)].push_back(std::move(parts[static_cast<size_t>(n)]));
    }
  }
  return ans;
}

Tensor Zipformer2Model::BuildDecoderInput(
    const std::vector<std::vector<int64_t>> &token_seqs) const {
  const int32_t batch = static_cast<int32_t>(token_seqs.size());
  Tensor v = Tensor::Zeros({batch, context_size_}, true);
  int32_t *p = v.i32.data();
  for (const auto &t : token_seqs) {
    const auto begin = t.end() - context_size_;
    for (auto it = begin; it != t.end(); ++it) *p++ = static_cast<int32_t>(*it);
  }
  return v;
}

}  // namespace xime_asr
