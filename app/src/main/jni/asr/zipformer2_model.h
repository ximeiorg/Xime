// Self-implemented streaming zipformer2 transducer model (MNN backend).
//
// Reference algorithm: sherpa-onnx (https://github.com/k2-fsa/sherpa-onnx),
// Apache-2.0. This is an independent implementation on top of MNN.
#pragma once

#include <cstdint>
#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "tensor.h"

namespace xime_asr {

struct AsrModelPaths {
  std::string encoder;  // encoder.mnn
  std::string decoder;  // decoder.mnn
  std::string joiner;   // joiner.mnn
};

// 0=CPU 1=OpenCL。进程级开关，必须在构造 Zipformer2Model 之前设置；
// GPU 不可用时每个 session 各自回落 CPU，可用 BackendUsed() 查实际生效值。
void SetBackendType(int type);
int BackendType();
int BackendUsed();

// Streaming zipformer2 transducer model: loads encoder/decoder/joiner MNN
// graphs, reads structural parameters from the sidecar `<encoder>.meta`
// (MNN 的 C++ 运行时只暴露 model version，读不到 ONNX 自定义元数据),
// and exposes encoder/decoder/joiner inference plus state management.
class Zipformer2Model {
 public:
  explicit Zipformer2Model(const AsrModelPaths &paths);
  ~Zipformer2Model();

  // ---- encoder ----
  // features: (N, T, feat_dim)；states: 除 x 以外的全部 encoder 输入
  // （含 embed_states 与 processed_lens，顺序与模型声明一致）。
  std::pair<Tensor, std::vector<Tensor>> RunEncoder(
      const Tensor &features, const std::vector<Tensor> &states);

  std::vector<Tensor> GetEncoderInitStates() const;

  std::vector<Tensor> StackStates(
      const std::vector<std::vector<Tensor>> &states) const;

  std::vector<std::vector<Tensor>> UnStackStates(
      const std::vector<Tensor> &states) const;

  // ---- decoder ----
  Tensor RunDecoder(const Tensor &decoder_input);

  // ---- joiner ----
  Tensor RunJoiner(const Tensor &encoder_out, const Tensor &decoder_out);

  // ---- model params ----
  int32_t ContextSize() const { return context_size_; }
  int32_t ChunkSize() const { return T_; }
  int32_t ChunkShift() const { return decode_chunk_len_; }
  int32_t VocabSize() const { return vocab_size_; }
  int32_t SubsamplingFactor() const { return 4; }
  bool UseWhisperFeature() const { return use_whisper_feature_; }

  // Build decoder input (N, context_size) from token sequences.
  Tensor BuildDecoderInput(const std::vector<std::vector<int64_t>> &token_seqs) const;

 private:
  struct Impl;
  std::unique_ptr<Impl> impl_;

  std::vector<std::string> encoder_input_names_;
  std::vector<std::string> encoder_output_names_;
  std::vector<std::string> decoder_input_names_;
  std::vector<std::string> decoder_output_names_;
  std::vector<std::string> joiner_input_names_;
  std::vector<std::string> joiner_output_names_;

  std::vector<int32_t> num_encoder_layers_;

  int32_t T_ = 0;
  int32_t decode_chunk_len_ = 0;
  int32_t context_size_ = 0;
  int32_t vocab_size_ = 0;
  int32_t feature_dim_ = 80;
  bool use_whisper_feature_ = false;
};

}  // namespace xime_asr
