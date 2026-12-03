#include "t9_patch_utils.h"

#include <algorithm>
#include <cctype>
#include <sstream>
#include <vector>

namespace rime {
namespace t9_patch_utils {

// app 托管的「导入词库」块标记（ImportedDictManager 写入）。
// 块内的 "translator/packs/+": [...] 是**追加**语义，与个人词库的
// "translator/packs": [...] 覆盖语义并存；归 Kotlin 侧维护。
// T9 补丁逻辑必须整体跳过该块：旧版会把 packs/+ 键行当畸形剥掉、
// 留下孤立的列表项，整份 custom.yaml 解析失败（issue #1369：
// 万象九键挂载导入词库后左侧候选区退回符号栏）。
static constexpr const char* kImportedBlockBegin = "# >>> xime-imported-dicts";
static constexpr const char* kImportedBlockEnd = "# <<< xime-imported-dicts";

static bool IsImportedBlockBegin(const std::string& line) {
  return line.find(kImportedBlockBegin) != std::string::npos;
}

static bool IsImportedBlockEnd(const std::string& line) {
  return line.find(kImportedBlockEnd) != std::string::npos;
}

std::string SanitizePackName(const std::string& schema_id) {
  std::string result;
  result.reserve(schema_id.size());
  for (char c : schema_id) {
    if (std::isalnum(static_cast<unsigned char>(c)) || c == '_') {
      result += c;
    }
  }
  return result;
}

// 从一行文本中提取 translator/packs 的包名。
// 兼容两种形态：
//   "translator/packs": ["user_xxx"]      （含引号，PersonalDictManager / 本模块写入）
//   translator/packs: [user_xxx]          （无引号）
// 仅提取第一个 token；token 的边界由引号/空白/逗号/右括号界定。
// 返回空串表示「有该 key 但值为空」→ 视为畸形；无该 key 返回 nullopt。
static std::optional<std::string> ExtractPackToken(const std::string& line) {
  const size_t colon = line.find(':');
  if (colon == std::string::npos) return std::nullopt;

  const size_t lb = line.find('[', colon);
  const size_t rb = line.find(']', colon);
  if (lb != std::string::npos && rb != std::string::npos && rb > lb) {
    // [] 包裹形式：取第一个 token
    const std::string inner = line.substr(lb + 1, rb - lb - 1);
    const size_t s = inner.find_first_not_of(" \t\"'");
    if (s == std::string::npos) return std::string();  // 空列表 → 畸形
    const size_t e = inner.find_first_of(" \t\"',]", s);
    return inner.substr(s, e == std::string::npos ? std::string::npos : e - s);
  }

  // 无 [] 的裸值形式：translator/packs: user_xxx
  const std::string after = line.substr(colon + 1);
  const size_t s = after.find_first_not_of(" \t\"'");
  if (s == std::string::npos) return std::string();  // 空值 → 畸形
  const size_t e = after.find_first_of(" \t\"'", s);
  return after.substr(s, e == std::string::npos ? std::string::npos : e - s);
}

PacksState EvaluatePacksState(const std::string& custom_yaml_content,
                              std::string* out_name) {
  bool in_imported_block = false;
  size_t pos = 0;
  while (pos < custom_yaml_content.size()) {
    const size_t eol = custom_yaml_content.find('\n', pos);
    const size_t end = eol == std::string::npos ? custom_yaml_content.size() : eol;
    std::string line = custom_yaml_content.substr(pos, end - pos);

    if (in_imported_block) {
      if (IsImportedBlockEnd(line)) in_imported_block = false;
    } else if (IsImportedBlockBegin(line)) {
      in_imported_block = true;
    } else {
      // 去行首空白，判定是否为 translator/packs 键行
      const size_t s = line.find_first_not_of(" \t\r");
      if (s != std::string::npos &&
          line.find("translator/packs") != std::string::npos) {
        auto token = ExtractPackToken(line.substr(s));
        if (!token.has_value()) return PacksState::kMissing;  // 键形式不符，视为缺失
        const std::string& name = *token;
        if (out_name) *out_name = name;
        // 合法：user_ 前缀 + 后缀仅 [A-Za-z0-9_]
        const bool valid =
            name.rfind("user_", 0) == 0 && name.size() > 5 &&
            std::all_of(name.begin() + 5, name.end(), [](char c) {
              return std::isalnum(static_cast<unsigned char>(c)) || c == '_';
            });
        return valid ? PacksState::kKeep : PacksState::kRepair;
      }
    }
    if (eol == std::string::npos) break;
    pos = eol + 1;
  }
  return PacksState::kMissing;
}

std::string StripPacksLines(const std::string& custom_yaml_content) {
  std::string result;
  bool in_imported_block = false;
  // 被剔除的 packs 键行若带子项（块状列表 / 嵌套值），子项必须一起剔除，
  // 否则残留的 "- xxx" 会让整份 YAML 解析失败。
  bool dropping_children = false;
  size_t dropped_indent = 0;

  size_t pos = 0;
  while (pos < custom_yaml_content.size()) {
    const size_t eol = custom_yaml_content.find('\n', pos);
    const size_t end = eol == std::string::npos ? custom_yaml_content.size() : eol;
    std::string line = custom_yaml_content.substr(pos, end - pos);

    bool keep = true;
    if (in_imported_block) {
      if (IsImportedBlockEnd(line)) in_imported_block = false;
    } else if (IsImportedBlockBegin(line)) {
      in_imported_block = true;
    } else {
      const size_t s = line.find_first_not_of(" \t\r");
      if (dropping_children) {
        if (s != std::string::npos && s > dropped_indent) {
          keep = false;  // 仍是被剔除键行的子项
        } else {
          dropping_children = false;
        }
      }
      if (keep && s != std::string::npos &&
          line.find("translator/packs") != std::string::npos) {
        keep = false;
        dropping_children = true;
        dropped_indent = s;
      }
    }
    if (keep) {
      result += line;
      result += '\n';
    }
    if (eol == std::string::npos) break;
    pos = eol + 1;
  }
  return result;
}

std::string NormalizeImportedDictsBlock(const std::string& custom_yaml_content) {
  const size_t begin = custom_yaml_content.find(kImportedBlockBegin);
  if (begin == std::string::npos) return custom_yaml_content;
  const size_t end_marker = custom_yaml_content.find(kImportedBlockEnd, begin);
  if (end_marker == std::string::npos) return custom_yaml_content;

  // 块首行行首位置（含缩进），块尾到行尾。
  const size_t begin_line = custom_yaml_content.rfind('\n', begin);
  const size_t block_start = begin_line == std::string::npos ? 0 : begin_line + 1;
  size_t block_end = custom_yaml_content.find('\n', end_marker);
  block_end = block_end == std::string::npos ? custom_yaml_content.size() : block_end + 1;

  // 从块内收集实际存在的词库名：列表项 "- name" 与内联 "[a, b]" 两种写法。
  std::vector<std::string> names;
  const std::string inner =
      custom_yaml_content.substr(begin, end_marker - begin);
  std::istringstream iss(inner);
  std::string line;
  while (std::getline(iss, line)) {
    if (!line.empty() && line.back() == '\r') line.pop_back();
    const size_t s = line.find_first_not_of(" \t");
    if (s == std::string::npos || line[s] == '#') continue;
    const size_t lb = line.find('[', s);
    const size_t rb = line.find(']', lb == std::string::npos ? 0 : lb);
    if (lb != std::string::npos && rb != std::string::npos && rb > lb) {
      std::stringstream tokens(line.substr(lb + 1, rb - lb - 1));
      std::string token;
      while (std::getline(tokens, token, ',')) {
        const size_t ts = token.find_first_not_of(" \t\"'");
        if (ts == std::string::npos) continue;
        const size_t te = token.find_last_not_of(" \t\"'");
        names.push_back(token.substr(ts, te - ts + 1));
      }
    } else if (line[s] == '-') {
      const size_t ts = line.find_first_not_of(" \t\"'", s + 1);
      if (ts == std::string::npos) continue;
      const size_t te = line.find_last_not_of(" \t\"'");
      names.push_back(line.substr(ts, te - ts + 1));
    }
  }

  // 只接受 ImportedDictManager 的合法命名，避免把误命中内容写回。
  std::vector<std::string> valid;
  for (const auto& name : names) {
    if (name.empty()) continue;
    const bool ok = std::all_of(name.begin(), name.end(), [](char c) {
      return std::isalnum(static_cast<unsigned char>(c)) || c == '_' || c == '-';
    });
    if (ok && std::find(valid.begin(), valid.end(), name) == valid.end()) {
      valid.push_back(name);
    }
  }

  std::string rebuilt;
  if (!valid.empty()) {
    rebuilt = "  " + std::string(kImportedBlockBegin) + "\n" +
              "  \"translator/packs/+\":\n";
    for (const auto& name : valid) rebuilt += "    - " + name + "\n";
    rebuilt += "  " + std::string(kImportedBlockEnd) + "\n";
  }
  return custom_yaml_content.substr(0, block_start) + rebuilt +
         custom_yaml_content.substr(block_end);
}

namespace {

std::string TrimRight(const std::string& s) {
  size_t end = s.size();
  while (end > 0 && (s[end - 1] == '\n' || s[end - 1] == '\r' || s[end - 1] == ' ' ||
                     s[end - 1] == '\t'))
    --end;
  return s.substr(0, end);
}

std::string Trim(const std::string& s) {
  const size_t b = s.find_first_not_of(" \t\r");
  if (b == std::string::npos) return "";
  const size_t e = s.find_last_not_of(" \t\r");
  return s.substr(b, e - b + 1);
}

}  // namespace

std::optional<std::string> ReadManagedBlock(const std::string& text,
                                            const std::string& begin_marker,
                                            const std::string& end_marker) {
  size_t pos = 0;
  bool inside = false;
  std::string body;
  while (pos < text.size()) {
    const size_t eol = text.find('\n', pos);
    const size_t end = eol == std::string::npos ? text.size() : eol;
    const std::string line = text.substr(pos, end - pos);
    const std::string trimmed = Trim(line);
    if (!inside) {
      if (trimmed == begin_marker) inside = true;
    } else if (trimmed == end_marker) {
      return body;
    } else {
      body += line;
      body += '\n';
    }
    if (eol == std::string::npos) break;
    pos = eol + 1;
  }
  return std::nullopt;
}

std::string ReplaceManagedBlock(const std::string& text,
                                const std::string& begin_marker,
                                const std::string& end_marker,
                                const std::string& body) {
  // 先摘旧块
  std::string without;
  {
    size_t pos = 0;
    bool inside = false;
    while (pos < text.size()) {
      const size_t eol = text.find('\n', pos);
      const size_t end = eol == std::string::npos ? text.size() : eol;
      const std::string line = text.substr(pos, end - pos);
      const std::string trimmed = Trim(line);
      if (!inside) {
        if (trimmed == begin_marker) {
          inside = true;
        } else {
          without += line;
          without += '\n';
        }
      } else if (trimmed == end_marker) {
        inside = false;
      }
      if (eol == std::string::npos) break;
      pos = eol + 1;
    }
  }
  std::string base = TrimRight(without);
  if (body.empty() || Trim(body).empty()) return base.empty() ? "" : base + "\n";

  std::string rendered = "  " + begin_marker + "\n" + TrimRight(body) + "\n  " + end_marker;

  if (base.empty()) return "patch:\n" + rendered + "\n";

  // 找 `patch:` 行（跳过 `patch: {}` 内联空映射）
  size_t pos = 0;
  while (pos < base.size()) {
    const size_t eol = base.find('\n', pos);
    const size_t end = eol == std::string::npos ? base.size() : eol;
    const std::string line = base.substr(pos, end - pos);
    const std::string trimmed = Trim(line);
    if (trimmed == "patch:" || trimmed.rfind("patch:", 0) == 0) {
      if (trimmed == "patch: {}" || trimmed == "patch:{}") {
        const std::string head = base.substr(0, pos) + "patch:";
        const std::string tail = eol == std::string::npos ? "" : base.substr(eol);
        return head + "\n" + rendered + tail + "\n";
      }
      if (trimmed == "patch:") {
        const std::string head = base.substr(0, pos + line.size());
        const std::string tail = eol == std::string::npos ? "" : base.substr(eol);
        return head + "\n" + rendered + tail + "\n";
      }
    }
    if (eol == std::string::npos) break;
    pos = eol + 1;
  }
  return base + "\n\npatch:\n" + rendered + "\n";
}

bool HasPreeditLuaFilter(const std::string& content) {
  // 逐行扫描 `lua_filter@` 引用名，含 "preedit" 即命中。
  // 行首注释跳过（避免示例误判）；引用名用"包含"匹配（兼容
  // *super_comment_preedit 前缀写法）。
  std::istringstream iss(content);
  std::string line;
  while (std::getline(iss, line)) {
    if (!line.empty() && line.back() == '\r') line.pop_back();
    const size_t first = line.find_first_not_of(" \t");
    if (first == std::string::npos || line[first] == '#') continue;

    const size_t pos = line.find("lua_filter@");
    if (pos == std::string::npos) continue;
    size_t name_start = pos + std::string("lua_filter@").size();
    size_t name_end = name_start;
    while (name_end < line.size() && line[name_end] != ' ' && line[name_end] != '\t' &&
           line[name_end] != '#' && line[name_end] != ']' && line[name_end] != '"' &&
           line[name_end] != '\r') {
      ++name_end;
    }
    const std::string ref = line.substr(name_start, name_end - name_start);
    if (ref.find("preedit") != std::string::npos) {
      return true;
    }
  }
  return false;
}

}  // namespace t9_patch_utils
}  // namespace rime
