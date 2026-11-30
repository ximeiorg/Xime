#include "tensor.h"

#include <algorithm>
#include <stdexcept>

namespace xime_asr {
namespace tensor_ops {

void Fill(Tensor &t, float v) { std::fill(t.f32.begin(), t.f32.end(), v); }
void Fill(Tensor &t, int32_t v) { std::fill(t.i32.begin(), t.i32.end(), v); }

Tensor Cat(const std::vector<const Tensor *> &ins, int64_t axis) {
  if (ins.empty()) throw std::runtime_error("Cat: no inputs");
  const auto &shape0 = ins[0]->shape;
  const int64_t rank = static_cast<int64_t>(shape0.size());
  if (axis < 0) axis += rank;

  int64_t inner = 1, outer = 1;
  for (int64_t i = axis + 1; i < rank; ++i) inner *= shape0[i];
  for (int64_t i = 0; i < axis; ++i) outer *= shape0[i];

  int64_t sum_axis = 0;
  for (auto *in : ins) sum_axis += in->shape[axis];

  std::vector<int64_t> out_shape = shape0;
  out_shape[axis] = sum_axis;
  const bool is_int = ins[0]->is_int;

  Tensor out = Tensor::Like(out_shape, is_int);
  if (is_int) {
    int32_t *dst = out.i32.data();
    for (int64_t o = 0; o < outer; ++o) {
      for (auto *in : ins) {
        const int32_t *src = in->i32.data() + static_cast<size_t>(o) * in->shape[axis] * inner;
        size_t cnt = static_cast<size_t>(in->shape[axis]) * inner;
        std::copy(src, src + cnt, dst);
        dst += cnt;
      }
    }
  } else {
    float *dst = out.f32.data();
    for (int64_t o = 0; o < outer; ++o) {
      for (auto *in : ins) {
        const float *src = in->f32.data() + static_cast<size_t>(o) * in->shape[axis] * inner;
        size_t cnt = static_cast<size_t>(in->shape[axis]) * inner;
        std::copy(src, src + cnt, dst);
        dst += cnt;
      }
    }
  }
  return out;
}

std::vector<Tensor> Unbind(const Tensor &in, int64_t axis) {
  const int64_t rank = static_cast<int64_t>(in.shape.size());
  if (axis < 0) axis += rank;
  const int64_t n = in.shape[axis];

  int64_t inner = 1, outer = 1;
  for (int64_t i = axis + 1; i < rank; ++i) inner *= in.shape[i];
  for (int64_t i = 0; i < axis; ++i) outer *= in.shape[i];

  std::vector<int64_t> out_shape = in.shape;
  out_shape[axis] = 1;

  std::vector<Tensor> out;
  out.reserve(static_cast<size_t>(n));
  for (int64_t i = 0; i < n; ++i) {
    Tensor t = Tensor::Like(out_shape, in.is_int);
    if (in.is_int) {
      const int32_t *src = in.i32.data();
      int32_t *dst = t.i32.data();
      for (int64_t o = 0; o < outer; ++o) {
        size_t sb = static_cast<size_t>(o) * n * inner + static_cast<size_t>(i) * inner;
        std::copy(src + sb, src + sb + inner, dst + static_cast<size_t>(o) * inner);
      }
    } else {
      const float *src = in.f32.data();
      float *dst = t.f32.data();
      for (int64_t o = 0; o < outer; ++o) {
        size_t sb = static_cast<size_t>(o) * n * inner + static_cast<size_t>(i) * inner;
        std::copy(src + sb, src + sb + inner, dst + static_cast<size_t>(o) * inner);
      }
    }
    out.push_back(std::move(t));
  }
  return out;
}

}  // namespace tensor_ops
}  // namespace xime_asr
