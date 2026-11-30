// 轻量张量：形状 + 连续数据（float 或 int32）。
//
// ASR 推理的状态搬运只需要"形状 + 数据"，与具体推理框架无关：
// 从 MNN session 输出拷出来、拼/拆 batch、再喂回去。用它替代原先的
// Ort::Value，使 Cat/Unbind 等逻辑与运行时解耦。
#pragma once

#include <cstdint>
#include <cstring>
#include <vector>

namespace xime_asr {

struct Tensor {
  std::vector<int64_t> shape;
  std::vector<float> f32;
  std::vector<int32_t> i32;
  bool is_int = false;

  size_t Numel() const {
    size_t n = 1;
    for (auto d : shape) n *= static_cast<size_t>(d);
    return n;
  }
  bool valid() const { return !shape.empty(); }
  size_t bytes() const {
    return Numel() * (is_int ? sizeof(int32_t) : sizeof(float));
  }
  const void *raw() const { return is_int ? static_cast<const void *>(i32.data())
                                         : static_cast<const void *>(f32.data()); }
  void *raw() { return is_int ? static_cast<void *>(i32.data())
                              : static_cast<void *>(f32.data()); }
  const float *data() const { return f32.data(); }

  static Tensor Zeros(const std::vector<int64_t> &shape, bool is_int) {
    Tensor t;
    t.shape = shape;
    t.is_int = is_int;
    size_t n = t.Numel();
    if (is_int) {
      t.i32.assign(n, 0);
    } else {
      t.f32.assign(n, 0.0f);
    }
    return t;
  }

  static Tensor Like(const std::vector<int64_t> &shape, bool is_int) {
    return Zeros(shape, is_int);
  }
};

namespace tensor_ops {

/** 沿 axis 拼接（同 dtype、同 rank）。 */
Tensor Cat(const std::vector<const Tensor *> &ins, int64_t axis);

/** 沿 axis 拆成 axis 维长度个切片（每片该维长度为 1）。 */
std::vector<Tensor> Unbind(const Tensor &in, int64_t axis);

void Fill(Tensor &t, float v);
void Fill(Tensor &t, int32_t v);

}  // namespace tensor_ops
}  // namespace xime_asr
