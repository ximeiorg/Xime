// T9 方案补丁工具函数集
//
// 设计目标：
//   1. 为 nativeEnsureT9SchemaPatches（rime_jni.cc）提供个人词库
//      （translator/packs）补丁的纯判定函数。
//   2. 保证 pack 名确定性派生（user_<schemaId>，仅保留 [A-Za-z0-9_]），
//      从根源杜绝 user_"" 类畸形（如第三方九键方案 custom_phrase.dictionary: ""
//      被旧跨块正则捕获后写入畸形 YAML）。
//   3. 纯算法（无 RIME 依赖），纳入 T9_ALGO_ONLY_BUILD 独立单测。
//
// 背景（2026-08）：维护者要求 PersonalDictManager 保持 main 原样（统一优化中），
// 九键方案 custom.yaml 的 packs 治理权收归 C++：合法补丁尊重、畸形补丁修复、
// 缺失补丁补充，全部收敛到 nativeEnsureT9SchemaPatches 既有四阶段管线。

#ifndef T9_PATCH_UTILS_H_
#define T9_PATCH_UTILS_H_

#include <optional>
#include <string>

namespace rime {
namespace t9_patch_utils {

// 从 schemaId 派生确定性 pack 名：仅保留 [A-Za-z0-9_]。
// 全部字符非法时返回空串，调用方应跳过 packs 写入（防御）。
std::string SanitizePackName(const std::string& schema_id);

// custom.yaml 中 translator/packs 补丁的状态
enum class PacksState {
  kKeep,    // 存在且合法（^user_[A-Za-z0-9_]+$）→ 尊重已有配置，不干预
  kRepair,  // 存在但畸形（引号包裹空值 / user_"" / 非法字符）→ 需替换
  kMissing  // 无 → 需写入
};

// 判定 custom.yaml 中现有 translator/packs 行的状态。
// 兼容 PersonalDictManager 的写入格式：  "translator/packs": ["user_xxx"]。
// 当存在该行时（kKeep/kRepair），out_name（可空）会收到提取到的 pack 名，
// 供调用方定位对应的 .dict.yaml / .table.bin 产物。
PacksState EvaluatePacksState(const std::string& custom_yaml_content,
                              std::string* out_name = nullptr);

// 剔除 custom.yaml 中所有含 translator/packs 的行（kRepair 场景先清理畸形行）。
// 不触碰其他行（PersonalDictManager 写入的合法补丁与 t9 补丁均保留），
// 被剔除键行的子项一并剔除，保证结果仍是合法 YAML。
std::string StripPacksLines(const std::string& custom_yaml_content);

// 修复历史损坏的「导入词库」托管块（issue #1369）：
// 旧版 StripPacksLines 会把块内的 "translator/packs/+": 键行误剥，留下孤立的
// "- xime_import_xxx" 列表项，整份 custom.yaml 解析失败 → 九键补丁全部失效
// （左侧候选区退回符号栏）。按块内实际条目重建块；条目为空则整块移除。
// 幂等：块已合法时原样返回。
std::string NormalizeImportedDictsBlock(const std::string& custom_yaml_content);

// ── 通用托管块（与 Kotlin SchemaCustomPatch 同一协议）──
//
// `<schema>.custom.yaml` 是 librime 唯一的方案级补丁入口，多个功能必须共用，
// 因此每个功能只操作自己的 `# >>> xime:<id>` / `# <<< xime:<id>` 块，
// 块外内容（第三方方案自带 patch、用户手写内容）一律原样保留。
//
// 读取块内文本；块不存在返回 nullopt。
std::optional<std::string> ReadManagedBlock(const std::string& text,
                                            const std::string& begin_marker,
                                            const std::string& end_marker);

// 替换（或新建）托管块；body 为空表示移除该块。body 为相对 `patch:` 的片段。
std::string ReplaceManagedBlock(const std::string& text,
                                const std::string& begin_marker,
                                const std::string& end_marker,
                                const std::string& body);

// 判定内容是否自带 preedit 管理型 lua filter（如带声调方案的 super_comment_preedit）：
// 任意 `lua_filter@` 引用名含 "preedit" 即命中。相较旧版全表 "preedit" 子串
// 扫描，不误伤仅含 preedit_format / 注释提及 preedit 的三方方案。
// 命中时 DoEnsureT9SchemaPatches 默认 t9/isDisplayOriginalPreedit: true。
bool HasPreeditLuaFilter(const std::string& content);

}  // namespace t9_patch_utils
}  // namespace rime

#endif  // T9_PATCH_UTILS_H_
