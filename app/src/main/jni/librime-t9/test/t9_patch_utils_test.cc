// t9_patch_utils 单元测试
//
// 覆盖个人词库（translator/packs）补丁的纯判定逻辑：
//   - SanitizePackName：确定性 pack 名派生（杜绝 user_"" 畸形）
//   - EvaluatePacksState：合法保留 / 畸形修复 / 缺失补充
//   - StripPacksLines：只剔除畸形行，保留其他补丁（t9 四要素等）
#include <gtest/gtest.h>

#include "t9_patch_utils.h"

using rime::t9_patch_utils::EvaluatePacksState;
using rime::t9_patch_utils::HasPreeditLuaFilter;
using rime::t9_patch_utils::NormalizeImportedDictsBlock;
using rime::t9_patch_utils::ReadManagedBlock;
using rime::t9_patch_utils::ReplaceManagedBlock;
using rime::t9_patch_utils::PacksState;
using rime::t9_patch_utils::SanitizePackName;
using rime::t9_patch_utils::StripPacksLines;

// ── SanitizePackName ──

TEST(T9PatchUtilsTest, Sanitize_Keeps_Alnum_Underscore) {
  EXPECT_EQ(SanitizePackName("t9_pinyin"), "t9_pinyin");
  EXPECT_EQ(SanitizePackName("t9"), "t9");
}

TEST(T9PatchUtilsTest, Sanitize_Strips_Illegal_Chars) {
  EXPECT_EQ(SanitizePackName("rime_ice.t9"), "rime_icet9");
  EXPECT_EQ(SanitizePackName("a-b/c"), "abc");
}

TEST(T9PatchUtilsTest, Sanitize_Empty_When_All_Illegal) {
  EXPECT_EQ(SanitizePackName("\"\"'"), "");
  EXPECT_EQ(SanitizePackName(""), "");
}

// ── EvaluatePacksState ──

TEST(T9PatchUtilsTest, Evaluate_Keep_Valid_Pack) {
  const std::string content =
      "patch:\n"
      "  \"engine/processors/@before 0\": t9_processor\n"
      "  \"translator/packs\": [\"user_pinyin_simp\"]\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kKeep);
}

TEST(T9PatchUtilsTest, Evaluate_Keep_Unquoted_Pack) {
  const std::string content =
      "patch:\n"
      "  \"translator/packs\": [user_t9]\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kKeep);
}

TEST(T9PatchUtilsTest, Evaluate_Repair_Quoted_Empty_Value) {
  // 旧跨块正则捕获 custom_phrase.dictionary: "" → packName = user_"" → 畸形行
  const std::string content =
      "patch:\n"
      "  \"translator/packs\": [\"user_\"\"\"]\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kRepair);
}

TEST(T9PatchUtilsTest, Evaluate_Repair_Empty_List) {
  const std::string content =
      "patch:\n"
      "  \"translator/packs\": []\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kRepair);
}

TEST(T9PatchUtilsTest, Evaluate_Repair_Illegal_Name) {
  const std::string content =
      "patch:\n"
      "  \"translator/packs\": [\"user_\"\"]\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kRepair);
}

TEST(T9PatchUtilsTest, Evaluate_Missing_No_Packs_Line) {
  const std::string content =
      "patch:\n"
      "  \"engine/filters/@before 0\": t9_filter\n";
  EXPECT_EQ(EvaluatePacksState(content), PacksState::kMissing);
}

TEST(T9PatchUtilsTest, Evaluate_Missing_Empty_Content) {
  EXPECT_EQ(EvaluatePacksState(""), PacksState::kMissing);
}

// ── StripPacksLines ──

TEST(T9PatchUtilsTest, Strip_Removes_Only_Packs_Lines) {
  const std::string content =
      "patch:\n"
      "  \"engine/processors/@before 0\": t9_processor\n"
      "  \"translator/packs\": [\"user_\"\"\"]\n"
      "  \"t9/isDisplayOriginalPreedit\": false\n";
  const std::string stripped = StripPacksLines(content);
  EXPECT_EQ(stripped.find("translator/packs"), std::string::npos);
  EXPECT_NE(stripped.find("t9_processor"), std::string::npos);
  EXPECT_NE(stripped.find("isDisplayOriginalPreedit"), std::string::npos);
}

TEST(T9PatchUtilsTest, Strip_No_Packs_Line_Keeps_Content) {
  const std::string content =
      "patch:\n"
      "  \"t9/isDisplayOriginalPreedit\": false\n";
  const std::string stripped = StripPacksLines(content);
  EXPECT_NE(stripped.find("t9/isDisplayOriginalPreedit"), std::string::npos);
  EXPECT_EQ(stripped.find("translator/packs"), std::string::npos);
}

// ── 导入词库托管块（issue #1369：九键挂载导入词库后左侧候选区失效）──
//
// ImportedDictManager 用 "translator/packs/+": 追加语义挂在注释块里；
// T9 补丁逻辑必须整体跳过该块，否则会把键行当畸形剥掉、留下孤立列表项，
// 整份 custom.yaml 解析失败 → t9_processor 等补丁全部失效。

static const std::string kImportedBlock =
    "  # >>> xime-imported-dicts\n"
    "  \"translator/packs/+\":\n"
    "    - xime_import_ab12cd34\n"
    "  # <<< xime-imported-dicts\n";

TEST(T9PatchUtilsTest, Evaluate_Skips_Imported_Dicts_Block) {
  const std::string content =
      "patch:\n" + kImportedBlock +
      "  \"engine/processors/@before 0\": t9_processor\n";
  std::string name = "sentinel";
  EXPECT_EQ(EvaluatePacksState(content, &name), PacksState::kMissing);
  EXPECT_EQ(name, "sentinel");  // 不得把块内 packs/+ 误当个人词库提取
}

TEST(T9PatchUtilsTest, Evaluate_Keeps_Personal_Pack_Beside_Imported_Block) {
  const std::string content =
      "patch:\n" + kImportedBlock +
      "  \"translator/packs\": [\"user_wanxiang_t9\"]\n";
  std::string name;
  EXPECT_EQ(EvaluatePacksState(content, &name), PacksState::kKeep);
  EXPECT_EQ(name, "user_wanxiang_t9");
}

TEST(T9PatchUtilsTest, Strip_Keeps_Imported_Dicts_Block) {
  const std::string content =
      "patch:\n" + kImportedBlock +
      "  \"translator/packs\": [\"user_\"\"\"]\n";
  const std::string stripped = StripPacksLines(content);
  EXPECT_NE(stripped.find("xime_import_ab12cd34"), std::string::npos);
  EXPECT_NE(stripped.find("xime-imported-dicts"), std::string::npos);
  EXPECT_EQ(stripped.find("user_\""), std::string::npos);  // 畸形行仍被清掉
}

TEST(T9PatchUtilsTest, Strip_Drops_Children_Of_Removed_Key) {
  // 块状列表形态：键行与其子项必须一起删，否则残留 "- user_bad" 使 YAML 失效
  const std::string content =
      "patch:\n"
      "  \"translator/packs\":\n"
      "    - user_bad\n"
      "  \"engine/filters/@before 0\": t9_filter\n";
  const std::string stripped = StripPacksLines(content);
  EXPECT_EQ(stripped.find("user_bad"), std::string::npos);
  EXPECT_NE(stripped.find("t9_filter"), std::string::npos);
}

TEST(T9PatchUtilsTest, Normalize_Repairs_Orphan_Items) {
  // 旧版误剥后的真实形态：键行没了，只剩孤立列表项
  const std::string broken =
      "patch:\n"
      "  # >>> xime-imported-dicts\n"
      "    - xime_import_ab12cd34\n"
      "  # <<< xime-imported-dicts\n"
      "  \"engine/processors/@before 0\": t9_processor\n";
  const std::string fixed = NormalizeImportedDictsBlock(broken);
  EXPECT_NE(fixed.find("  \"translator/packs/+\":\n"), std::string::npos);
  EXPECT_NE(fixed.find("    - xime_import_ab12cd34\n"), std::string::npos);
  EXPECT_NE(fixed.find("t9_processor"), std::string::npos);
  EXPECT_EQ(NormalizeImportedDictsBlock(fixed), fixed);  // 幂等
}

TEST(T9PatchUtilsTest, Normalize_Noop_On_Healthy_Block) {
  const std::string content =
      "patch:\n" + kImportedBlock +
      "  \"engine/processors/@before 0\": t9_processor\n";
  EXPECT_EQ(NormalizeImportedDictsBlock(content), content);
}

TEST(T9PatchUtilsTest, Normalize_Noop_Without_Markers) {
  const std::string content =
      "patch:\n"
      "  \"translator/packs\": [\"user_t9\"]\n";
  EXPECT_EQ(NormalizeImportedDictsBlock(content), content);
}

TEST(T9PatchUtilsTest, Normalize_Noop_When_End_Marker_Missing) {
  const std::string content =
      "patch:\n"
      "  # >>> xime-imported-dicts\n"
      "  \"translator/packs/+\":\n"
      "    - xime_import_ab12cd34\n";
  EXPECT_EQ(NormalizeImportedDictsBlock(content), content);
}

TEST(T9PatchUtilsTest, Normalize_Removes_Empty_Block) {
  const std::string content =
      "patch:\n"
      "  # >>> xime-imported-dicts\n"
      "  # <<< xime-imported-dicts\n"
      "  \"engine/processors/@before 0\": t9_processor\n";
  const std::string fixed = NormalizeImportedDictsBlock(content);
  EXPECT_EQ(fixed.find("xime-imported-dicts"), std::string::npos);
  EXPECT_NE(fixed.find("t9_processor"), std::string::npos);
}

TEST(T9PatchUtilsTest, Normalize_Dedupes_And_Drops_Illegal_Names) {
  const std::string content =
      "patch:\n"
      "  # >>> xime-imported-dicts\n"
      "    - xime_import_a\n"
      "    - xime_import_a\n"
      "    - xime_import_b\n"
      "  # <<< xime-imported-dicts\n";
  const std::string fixed = NormalizeImportedDictsBlock(content);
  EXPECT_EQ(fixed.find("xime_import_a"), fixed.rfind("xime_import_a"));
  EXPECT_NE(fixed.find("xime_import_b"), std::string::npos);
}

TEST(T9PatchUtilsTest, Normalize_Parses_Inline_List_Form) {
  const std::string content =
      "patch:\n"
      "  # >>> xime-imported-dicts\n"
      "  \"translator/packs/+\": [xime_import_a, \"xime_import_b\"]\n"
      "  # <<< xime-imported-dicts\n";
  const std::string fixed = NormalizeImportedDictsBlock(content);
  EXPECT_NE(fixed.find("    - xime_import_a\n"), std::string::npos);
  EXPECT_NE(fixed.find("    - xime_import_b\n"), std::string::npos);
}

// ── HasPreeditLuaFilter（isDisplayOriginalPreedit 默认值启发式）──

TEST(T9PatchUtilsTest, PreeditFilter_Detects_Wanxiang_Schema) {
  // 带声调九键方案：filters 段含 lua_filter@*super_comment_preedit 引用
  const std::string content =
      "engine:\n"
      "  filters:\n"
      "    - lua_filter@*wanxiang.super_lookup\n"
      "    - lua_filter@*wanxiang.super_comment_preedit\n"
      "    - lua_filter@*wanxiang.super_filter\n"
      "    - uniquifier\n";
  EXPECT_TRUE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Detects_CustomYaml_Patch) {
  // 用户经 custom.yaml 追加的 lua preedit filter（补丁管线亦需识别）
  const std::string content =
      "patch:\n"
      "  \"engine/filters/+prepend\": [lua_filter@*wanxiang.super_comment_preedit]\n"
      "  \"t9/isDisplayOriginalPreedit\": true\n";
  EXPECT_TRUE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Ignores_PreeditFormat_Only) {
  // 仅含 preedit_format（翻译器层格式器，非 lua preedit filter）→ 不命中
  const std::string content =
      "translator:\n"
      "  preedit_format:\n"
      "    - xlit/ABCDEFGHIJKLMNOPQRSTUVWXYZ/abcdefghijklmnopqrstuvwxyz/\n";
  EXPECT_FALSE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Ignores_Comment_Mention) {
  // 注释提及 preedit（无 lua_filter@）→ 不命中（旧全表子串扫描会误判）
  const std::string content =
      "engine:\n"
      "  filters:\n"
      "    # 注释说明：此方案由 t9_filter 管理 preedit\n"
      "    - t9_filter\n";
  EXPECT_FALSE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Ignores_LuaTranslator) {
  // lua_translator 不是 filter（不参与候选过滤），名称含 preedit 亦不命中
  const std::string content =
      "engine:\n"
      "  translators:\n"
      "    - lua_translator@*wanxiang.preedit_demo\n";
  EXPECT_FALSE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Ignores_Doc_Example_In_Comment) {
  // 行首注释中的 lua_filter@ 示例（文档）不参与判定
  const std::string content =
      "# 用法示例：lua_filter@*my.preedit_filter\n"
      "engine:\n"
      "  filters:\n"
      "    - uniquifier\n";
  EXPECT_FALSE(HasPreeditLuaFilter(content));
}

TEST(T9PatchUtilsTest, PreeditFilter_Empty_Content) {
  EXPECT_FALSE(HasPreeditLuaFilter(""));
}

// ── 通用托管块（与 Kotlin SchemaCustomPatch 同一协议）──

static const char* kBegin = "# >>> xime:t9";
static const char* kEnd = "# <<< xime:t9";

TEST(T9ManagedBlockTest, Read_Returns_Body_And_Nullopt_When_Missing) {
  const std::string text =
      "patch:\n"
      "  # >>> xime:t9\n"
      "  \"a\": 1\n"
      "  # <<< xime:t9\n";
  auto body = ReadManagedBlock(text, kBegin, kEnd);
  ASSERT_TRUE(body.has_value());
  EXPECT_NE(body->find("\"a\": 1"), std::string::npos);
  EXPECT_FALSE(ReadManagedBlock("patch:\n  b: 2\n", kBegin, kEnd).has_value());
}

TEST(T9ManagedBlockTest, Replace_Creates_Block_And_Keeps_Others) {
  const std::string text = "patch:\n  menu/page_size: 7\n";
  const std::string next = ReplaceManagedBlock(text, kBegin, kEnd, "  \"a\": 1\n");
  EXPECT_NE(next.find("# >>> xime:t9"), std::string::npos);
  EXPECT_NE(next.find("  \"a\": 1"), std::string::npos);
  EXPECT_NE(next.find("menu/page_size: 7"), std::string::npos);
  // 幂等
  EXPECT_EQ(ReplaceManagedBlock(next, kBegin, kEnd, "  \"a\": 1\n"), next);
}

TEST(T9ManagedBlockTest, Replace_Empty_Body_Removes_Block) {
  const std::string text =
      "patch:\n"
      "  # >>> xime:t9\n"
      "  \"a\": 1\n"
      "  # <<< xime:t9\n"
      "  menu/page_size: 7\n";
  const std::string next = ReplaceManagedBlock(text, kBegin, kEnd, "");
  EXPECT_EQ(next.find("xime:t9"), std::string::npos);
  EXPECT_NE(next.find("menu/page_size: 7"), std::string::npos);
}

TEST(T9ManagedBlockTest, Two_Blocks_Coexist) {
  const std::string a = ReplaceManagedBlock("", "# >>> xime:t9", "# <<< xime:t9", "  \"a\": 1\n");
  const std::string b = ReplaceManagedBlock(a, "# >>> xime:correction",
                                           "# <<< xime:correction", "  \"b\": 2\n");
  EXPECT_NE(b.find("\"a\": 1"), std::string::npos);
  EXPECT_NE(b.find("\"b\": 2"), std::string::npos);
  // 改一个不影响另一个
  const std::string c = ReplaceManagedBlock(b, "# >>> xime:t9", "# <<< xime:t9", "  \"a\": 3\n");
  EXPECT_NE(c.find("\"a\": 3"), std::string::npos);
  EXPECT_EQ(c.find("\"a\": 1"), std::string::npos);
  EXPECT_NE(c.find("\"b\": 2"), std::string::npos);
}
