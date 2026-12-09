# 贡献指南

感谢你考虑为 Xime 输入法贡献代码！请花一点时间阅读以下指南。

## 理念

首先要说明的是： Xime 输入法一直希望保持简洁。
如果你希望的功能太过于偏离 Xime 的愿景的PR 会被拒绝。
一个产品如果想要长久，就需要保持克制和可扩展性，哪怕你有一个好点子，也应该经过充分的考量与讨论，以避免引入难以维护的臃肿和复杂的交互。

## 唯一规则
你必须理解自己的代码。如果你无法解释你的改动做了什么，以及它们如何与系统其余部分交互，你的 PR 将被关闭。
使用 AI 编写代码是可以的。但不加理解地提交 AI 生成的垃圾内容则不行。

## 贡献流程

1. **先提 Issue，后提 PR**
   - 所有功能新增、修改或重构，**必须先创建一个 Issue**，详细说明你要做什么、为什么做以及实现思路
   - Bug 修复也建议先提 Issue 说明问题，避免重复工作
   - Issue 通过讨论达成共识后，再开始编码
   - 提交 Issue 必须通过人工提交，禁止使用 AI 生成 Issue

2. **最小修改原则**
   - PR 应只包含实现该功能或修复该 Bug **所需的最小改动**
   - 不要在同一个 PR 中混合多个不相关的改动
   - 不要"顺便"重构无关代码或修改代码风格
   - 严格遵守 [AGENTS.md](AGENTS.md) 中的工作规则

3. **Commit 签名**
   - 所有提交必须经过 **GPG 签名**
   - 确保 Git 配置了签名密钥：
     ```bash
     git config --global user.signingkey <你的密钥ID>
     git config --global commit.gpgsign true
     ```
   - 未签名的 commit 将被拒绝

## 编码规范

- 遵循项目现有代码风格
- Kotlin 代码遵循 [Kotlin 官方编码规范](https://kotlinlang.org/docs/coding-conventions.html)
- Jetpack Compose 代码遵循 Compose 最佳实践
- 当觉得有必要时，添加单元测试

## PR 提交检查清单

- [ ] 关联的 Issue 已创建并讨论通过
  - 正文写 `Closes #123` 或在右侧 **Development** 面板关联；未关联的 PR 会先收到提醒，满 24 小时仍未关联将被自动关闭
- [ ] 改动符合最小修改原则
- [ ] 所有 commit 均已 GPG 签名
- [ ] 本地构建通过：`./gradlew assembleDebug --quiet`
- [ ] 测试通过：`./gradlew test`
- [ ] 已更新相关文档（如有需要）

## 提交信息格式

```
<类型>(<范围>): <描述>

[可选的详细说明]
```

类型参考：
- `feat` — 新功能
- `fix` — Bug 修复
- `refactor` — 重构
- `docs` — 文档
- `test` — 测试
- `chore` — 构建/工具链

---

再次感谢你的贡献！
