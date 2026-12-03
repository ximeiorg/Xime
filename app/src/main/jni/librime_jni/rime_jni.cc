// Xime Rime JNI 接口
// 基于 trime 的实现

#include <rime_api.h>
#include <rime/setup.h>
#include <rime/context.h>
#include <rime/service.h>
#include <rime/schema.h>
#include <rime/dict/reverse_lookup_dictionary.h>
#include <rime/config.h>
#include <rime/dict/db_utils.h>
#include <rime/dict/table_db.h>
#include <rime/dict/user_db.h>
#include <rime/lever/user_dict_manager.h>
#include "t9_processor.h"
#include "t9_patch_utils.h"
#include "t9_digit_userdict.h"
#include <jni.h>
#include <android/log.h>
#include <memory>
#include <string>
#include <vector>
#include <unistd.h> // for usleep
#include <cstring>  // for strcmp
#include <utility>  // for std::pair
#include <ctime>    // for time
#include <signal.h> // native crash 捕获
#include <fcntl.h>
#include <sys/stat.h>
#include <unwind.h> // 信号安全的 native 调用栈采集

#define LOG_TAG "XimeRime"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// 打字/输入高频路径的 LOGI/LOGD 写 logcat 会产生大量格式化+IPC 开销，
// 是前台耗电偏高的主因。
// 两级控制：
//   1) 编译期：RIME_JNI_VERBOSE_LOGGING 由 CMake 按构建类型定义
//      （Debug=1, Release=0）。Release 下宏展开为空语句，零开销。
//   2) 运行时：Debug 构建保留运行时开关 g_rime_jni_verbose_logging，
//      Kotlin 可通过 nativeSetVerboseLogging 手动切换，开发时不用重编。
//      默认关闭：打字高频路径的 Candidate[...] 等日志每次按键数十行，
//      需要排查时再在设置/代码中打开。
#ifndef RIME_JNI_VERBOSE_LOGGING
#define RIME_JNI_VERBOSE_LOGGING 0
#endif
#if RIME_JNI_VERBOSE_LOGGING == 1
// 默认关闭（运行时可经设置「调试日志」开关 → nativeSetVerboseLogging 打开）：
// 打字高频路径的 Candidate[...] 等日志每次按键数十行，需要排查时再开。
static volatile bool g_rime_jni_verbose_logging = false;
#define LOGI(...)                                                        \
    do                                                                   \
    {                                                                    \
        if (g_rime_jni_verbose_logging)                                  \
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__); \
    } while (0)
#define LOGD(...)                                                         \
    do                                                                    \
    {                                                                     \
        if (g_rime_jni_verbose_logging)                                   \
            __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__); \
    } while (0)
#else
#define LOGI(...) ((void)0)
#define LOGD(...) ((void)0)
#endif

extern void rime_require_module_lua();
extern void rime_require_module_octagram();
extern void rime_require_module_predict();
extern void rime_require_module_t9();

static void declare_librime_module_dependencies()
{
    rime_require_module_lua();
    rime_require_module_octagram();
    rime_require_module_predict();
    rime_require_module_t9();
}

struct ProcessResult
{
    bool processed = false;
    std::string committedText;
    std::string inputText;
    std::string preeditText;
    // raw input 内的光标位置（字符）；preedit 中的光标位置（UTF-8 字节偏移）
    int caretPos = 0;
    int preeditCursorPos = 0;
    std::vector<std::pair<std::string, std::string>> candidates;
    bool isAsciiMode = false;
    bool hasNextPage = false;
    bool hasPrevPage = false;
    // T9 快照（仅 T9 会话活跃时填充）：左侧面板状态 + 首音节候选（"pinyin|len,..."）。
    // 合并进 getProcessResult 一次返回，避免 Kotlin 侧重复 JNI 取数（每键 5→3 次）。
    std::string t9PanelState;
    std::string t9SyllableOptions;
};

struct CompositionResult
{
    std::string input;
    std::string preedit;
    // raw input 内的光标位置（字符）；preedit 中的光标位置（UTF-8 字节偏移）
    int caretPos = 0;
    int preeditCursorPos = 0;
    std::string committedText;
    std::vector<std::pair<std::string, std::string>> candidates;
    bool isAsciiMode = false;
    bool hasNextPage = false;
    bool hasPrevPage = false;
};

// Rime 单例类
class Rime
{
public:
    Rime() : rime(rime_get_api()) {}
    Rime(Rime const &) = delete;
    void operator=(Rime const &) = delete;

    static Rime &Instance()
    {
        static Rime instance;
        return instance;
    }

    void startup(const char *user_data_dir, const char *shared_data_dir)
    {
        if (!rime)
        {
            LOGE("Rime API not available");
            return;
        }

        declare_librime_module_dependencies();

        user_data_dir_ = user_data_dir;
        shared_data_dir_ = shared_data_dir;

        std::string log_dir = std::string(user_data_dir) + "/logs";

        RIME_STRUCT(RimeTraits, traits);
        traits.shared_data_dir = shared_data_dir;
        traits.user_data_dir = user_data_dir;
        traits.log_dir = log_dir.c_str();
        traits.min_log_level = 1;
        traits.app_name = "rime.kime";
        traits.distribution_name = "Xime";
        traits.distribution_code_name = "kime";
        traits.distribution_version = "1.0.0";

        LOGI("Setting up Rime with shared_data_dir=%s, user_data_dir=%s, log_dir=%s",
             shared_data_dir, user_data_dir, log_dir.c_str());

        rime->setup(&traits);
        LOGI("Rime setup completed");

        rime->initialize(&traits);
        LOGI("Rime initialize completed");
        initialized_ = true;

        // NOTE: startup 内不触发维护。维护统一由 Kotlin 侧
        // RimeConfigHelper.ensureDeployment() 决定（冷启动一次 / 用户部署每次），
        // 避免每次切换输入法都跑 librime 的部署流程。
    }

    bool createSession()
    {
        if (!rime)
            return false;
        session_id_ = rime->create_session();
        if (session_id_ != 0)
        {
            LOGI("Session created: %lu", (unsigned long)session_id_);
            // 会话重建后的初始 Schema 可能读到部署产物里的旧 page_size
            // （方案自带/第三方为 PC 默认 5），重新对齐到 app 覆盖值
            reapplyPageSizeIfNeeded();
        }
        else
        {
            LOGD("Session creation failed (engine may be maintaining)");
        }
        return session_id_ != 0;
    }

    bool hasSession()
    {
        return session_id_ != 0;
    }

    bool isMaintaining()
    {
        if (!rime)
            return false;
        // librime API 使用 is_maintenance_mode
        return rime->is_maintenance_mode();
    }

    std::string getCurrentSchema()
    {
        if (!rime || !session_id_)
            return "";

        // get_current_schema 需要 buffer 和 buffer_size 参数
        char buffer[256];
        if (rime->get_current_schema(session_id_, buffer, sizeof(buffer)))
        {
            return std::string(buffer);
        }
        return "";
    }

    bool processKey(int keycode, int mask)
    {
        if (!rime || !session_id_)
        {
            LOGE("processKey: rime or session not available");
            return false;
        }
        LOGD("processKey: keycode=%d, mask=%d", keycode, mask);
        bool result = rime->process_key(session_id_, keycode, mask);
        LOGD("processKey result: %d", result);
        return result;
    }

    ProcessResult processKeyAndGetResult(int keycode, int mask)
    {
        ProcessResult result;
        result.processed = false;
        result.isAsciiMode = false;
        result.hasNextPage = false;
        result.hasPrevPage = false;

        if (!rime || !session_id_)
        {
            LOGE("processKeyAndGetResult: rime or session not available");
            return result;
        }

        LOGD("processKeyAndGetResult: keycode=%d, mask=%d", keycode, mask);
        result.processed = rime->process_key(session_id_, keycode, mask);
        LOGD("processKeyAndGetResult: processed=%d", result.processed);
        readCurrentState(result);
        return result;
    }

    ProcessResult readResult(bool processed)
    {
        ProcessResult result;
        result.processed = processed;
        result.isAsciiMode = false;
        result.hasNextPage = false;
        result.hasPrevPage = false;
        if (!rime || !session_id_)
        {
            LOGE("readResult: rime or session not available");
            return result;
        }
        readCurrentState(result);
        return result;
    }

    void readCurrentState(ProcessResult &result)
    {
        RIME_STRUCT(RimeCommit, commit);
        if (rime->get_commit(session_id_, &commit))
        {
            result.committedText = commit.text ? commit.text : "";
            rime->free_commit(&commit);
        }

        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            const char *input = rime->get_input(session_id_);
            result.inputText = input ? input : "";
            result.preeditText = context.composition.preedit ? context.composition.preedit : "";
            result.caretPos = static_cast<int>(rime->get_caret_pos(session_id_));
            result.preeditCursorPos = context.composition.cursor_pos;
            LOGI("readCurrentState: input='%s' preedit='%s' num_candidates=%d", result.inputText.c_str(), result.preeditText.c_str(), context.menu.num_candidates);
            if (context.menu.num_candidates > 0)
            {
                for (int i = 0; i < context.menu.num_candidates; ++i)
                {
                    const char *text = context.menu.candidates[i].text;
                    const char *comment = context.menu.candidates[i].comment;
                    LOGI("Candidate[%d]: text='%s' comment='%s'", i, text ? text : "", comment ? comment : "");
                    result.candidates.push_back(std::make_pair(
                        text ? text : "",
                        comment ? comment : ""));
                }
            }
            result.hasNextPage = !context.menu.is_last_page;
            result.hasPrevPage = context.menu.page_no > 0;
            rime->free_context(&context);
        }
        else
        {
            const char *input = rime->get_input(session_id_);
            result.inputText = input ? input : "";
            result.preeditText = "";
        }

        RIME_STRUCT(RimeStatus, status);
        if (rime->get_status(session_id_, &status))
        {
            result.isAsciiMode = status.is_ascii_mode;
            rime->free_status(&status);
        }

        // ── T9 快照（一次 JNI 返回左栏状态 + 首音节候选）──
        // 仅在 T9 处理器活跃时填充；非 T9 场景保持空字符串，Kotlin 侧用默认值兜底。
        rime::T9Processor *t9proc = rime::T9ProcessorRequire();
        if (t9proc)
        {
            result.t9PanelState = t9proc->GetLeftPanelState();
            // 从面板状态解析当前数字段（第 5 段，已内含分词键锁定/unassigned/选择回退），
            // 为空时回退到 input 中的纯数字（无分隔符的常规输入）。
            std::string panelDigits;
            {
                const std::string &s = result.t9PanelState;
                size_t p = 0;
                for (int i = 0; i < 4 && p != std::string::npos; ++i)
                {
                    p = s.find(';', p + 1);
                }
                if (p != std::string::npos)
                {
                    size_t end = s.find(';', p + 1);
                    panelDigits = s.substr(p + 1, end - p - 1);
                }
            }
            if (panelDigits.empty())
            {
                for (char c : result.inputText)
                {
                    if (c >= '0' && c <= '9')
                        panelDigits += c;
                }
            }
            std::vector<std::string> options;
            t9proc->GetFirstSyllableOptions(panelDigits, 20, options);
            std::string joined;
            for (size_t i = 0; i < options.size(); ++i)
            {
                if (i > 0)
                    joined += ",";
                joined += options[i];
            }
            result.t9SyllableOptions = joined;
        }
    }

    bool setInput(const char *input)
    {
        if (!rime || !session_id_)
        {
            LOGE("setInput: rime or session not available");
            return false;
        }
        if (!input || strlen(input) == 0)
        {
            LOGD("setInput: empty input, clearing composition");
            rime->clear_composition(session_id_);
            return true;
        }
        LOGD("setInput: '%s'", input);
        return rime->set_input(session_id_, input);
    }

    CompositionResult getComposition()
    {
        CompositionResult result;
        if (!rime || !session_id_)
        {
            LOGE("getComposition: rime or session not available");
            return result;
        }

        // 1. raw input
        const char *input = rime->get_input(session_id_);
        result.input = input ? input : "";
        result.caretPos = static_cast<int>(rime->get_caret_pos(session_id_));

        // 2. context: preedit + candidates + pagination
        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            if (context.composition.preedit)
            {
                result.preedit = context.composition.preedit;
            }
            result.preeditCursorPos = context.composition.cursor_pos;
            LOGI("getComposition: input='%s' num_candidates=%d", result.input.c_str(), context.menu.num_candidates);
            for (int i = 0; i < context.menu.num_candidates; ++i)
            {
                const char *text = context.menu.candidates[i].text;
                const char *comment = context.menu.candidates[i].comment;
                LOGI("Candidate[%d]: text='%s' comment='%s'", i, text ? text : "", comment ? comment : "");
                result.candidates.push_back(std::make_pair(
                    text ? text : "",
                    comment ? comment : ""));
            }
            result.hasNextPage = !context.menu.is_last_page;
            result.hasPrevPage = context.menu.page_no > 0;
            rime->free_context(&context);
        }

        // 3. commit text（统一返回，避免调用方额外查询）
        RIME_STRUCT(RimeCommit, commit);
        if (rime->get_commit(session_id_, &commit))
        {
            result.committedText = commit.text ? commit.text : "";
            rime->free_commit(&commit);
        }

        // 4. status: ascii mode
        RIME_STRUCT(RimeStatus, status);
        if (rime->get_status(session_id_, &status))
        {
            result.isAsciiMode = status.is_ascii_mode;
            rime->free_status(&status);
        }

        return result;
    }

    const char *getInput()
    {
        if (!rime || !session_id_)
            return "";
        const char *input = rime->get_input(session_id_);
        LOGD("getInput: '%s'", input ? input : "(null)");
        return input ? input : "";
    }

    // 组合态应上屏的编码：取 Rime 的 script text，不包含 segment prompt。
    // 九键 preedit 会附带方案提示（如「〔表情：😮〕」），不能直接提交。
    std::string getCompositionCommitCode()
    {
        if (!session_id_)
            return "";
        rime::an<rime::Session> session(rime::Service::instance().GetSession(session_id_));
        if (!session)
            return "";
        rime::Context *ctx = session->context();
        if (!ctx || !ctx->IsComposing())
            return "";
        std::string text = ctx->composition().GetScriptText(false);
        // candidate preedit 里 \t 之后是方案提示，不属于编码。
        auto tab = text.find('\t');
        if (tab != std::string::npos)
            text.erase(tab);
        return text;
    }

    void getCandidates(std::vector<std::string> &candidates)
    {
        if (!rime || !session_id_)
            return;

        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            LOGD("getCandidates: num_candidates=%d", context.menu.num_candidates);
            if (context.menu.num_candidates > 0)
            {
                for (int i = 0; i < context.menu.num_candidates; ++i)
                {
                    const char *text = context.menu.candidates[i].text;
                    LOGD("Candidate %d: '%s'", i, text ? text : "(null)");
                    candidates.push_back(text ? text : "");
                }
            }
            rime->free_context(&context);
        }
        else
        {
            LOGD("getCandidates: no context available");
        }
    }

    void getCandidatesWithComments(std::vector<std::pair<std::string, std::string>> &candidates)
    {
        if (!rime || !session_id_)
            return;

        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            LOGD("getCandidatesWithComments: num_candidates=%d", context.menu.num_candidates);
            if (context.menu.num_candidates > 0)
            {
                for (int i = 0; i < context.menu.num_candidates; ++i)
                {
                    const char *text = context.menu.candidates[i].text;
                    const char *comment = context.menu.candidates[i].comment;
                    candidates.push_back(std::make_pair(
                        text ? text : "",
                        comment ? comment : ""));
                }
            }
            rime->free_context(&context);
        }
    }

    bool selectCandidate(int index)
    {
        if (!rime || !session_id_)
            return false;
        return rime->select_candidate_on_current_page(session_id_, index);
    }

    // 跨页遍历整个候选列表（librime candidate_list 迭代器，与引擎分页无关），
    // 供候选展开页本地分页使用；maxCount 防御超大列表。
    bool getAllCandidates(std::vector<std::pair<std::string, std::string>> &candidates,
                          size_t maxCount)
    {
        if (!rime || !session_id_)
            return false;
        RimeCandidateListIterator iterator;
        if (!rime->candidate_list_begin(session_id_, &iterator))
            return false;
        while (candidates.size() < maxCount && rime->candidate_list_next(&iterator))
        {
            const char *text = iterator.candidate.text;
            const char *comment = iterator.candidate.comment;
            candidates.push_back(std::make_pair(
                text ? text : "",
                comment ? comment : ""));
        }
        rime->candidate_list_end(&iterator);
        LOGD("getAllCandidates: collected=%zu (max=%zu)", candidates.size(), maxCount);
        return true;
    }

    // 按候选列表全局索引选词（跨页，与 candidate_list 遍历顺序一致）
    bool selectCandidateByGlobalIndex(int index)
    {
        if (!rime || !session_id_ || index < 0)
        {
            LOGD("selectCandidateByGlobalIndex: invalid state, index=%d", index);
            return false;
        }
        bool result = rime->select_candidate(session_id_, static_cast<size_t>(index));
        LOGD("selectCandidateByGlobalIndex: index=%d -> %d", index, result ? 1 : 0);
        return result;
    }

    // 删除当前页候选（标准 C API delete_candidate_on_current_page）：
    // librime 对 Phrase 候选执行 userdb tombstone（UpdateEntry -1），
    // 即自造词/调频词删除；非用户词由 rime 侧自行判定，无副作用。
    bool deleteCandidateOnCurrentPage(int index)
    {
        if (!rime || !session_id_)
            return false;
        return rime->delete_candidate_on_current_page(session_id_, index);
    }

    // 按候选列表全局索引删除（跨页，与 candidate_list 遍历顺序一致），
    // 供候选展开页本地分页长按删除自造词。
    bool deleteCandidateByGlobalIndex(int index)
    {
        if (!rime || !session_id_ || index < 0)
        {
            LOGD("deleteCandidateByGlobalIndex: invalid state, index=%d", index);
            return false;
        }
        bool result = rime->delete_candidate(session_id_, static_cast<size_t>(index));
        LOGD("deleteCandidateByGlobalIndex: index=%d -> %d", index, result ? 1 : 0);
        return result;
    }

    // ---- 旁路会话：只读查询任意编码的候选，不干扰主会话组合 ----
    void destroyBypassSession()
    {
        if (bypass_session_id_ && rime)
        {
            rime->destroy_session(bypass_session_id_);
        }
        bypass_session_id_ = 0;
        bypass_schema_.clear();
    }

    // 在独立会话上 set_input(input) 后按 candidate_list 跨页遍历候选，
    // 只读、结束即清组合；maxCount 防御超大列表。
    void bypassLookup(const std::string &input,
                      std::vector<std::pair<std::string, std::string>> &out,
                      size_t maxCount)
    {
        if (!rime || input.empty())
            return;
        if (bypass_session_id_ == 0)
        {
            bypass_session_id_ = rime->create_session();
            if (bypass_session_id_ == 0)
            {
                LOGD("bypassLookup: create_session failed");
                return;
            }
        }
        // 与主会话方案对齐（方案切换后重选）
        std::string schema = getCurrentSchema();
        if (!schema.empty() && schema != bypass_schema_)
        {
            rime->select_schema(bypass_session_id_, schema.c_str());
            bypass_schema_ = schema;
        }
        if (!rime->set_input(bypass_session_id_, input.c_str()))
        {
            LOGD("bypassLookup: set_input('%s') failed", input.c_str());
            return;
        }
        RimeCandidateListIterator iterator;
        if (rime->candidate_list_begin(bypass_session_id_, &iterator))
        {
            while (out.size() < maxCount && rime->candidate_list_next(&iterator))
            {
                out.push_back(std::make_pair(
                    iterator.candidate.text ? iterator.candidate.text : "",
                    iterator.candidate.comment ? iterator.candidate.comment : ""));
            }
            rime->candidate_list_end(&iterator);
        }
        rime->clear_composition(bypass_session_id_);
    }

    bool pageDown()
    {
        if (!rime || !session_id_)
            return false;
        return rime->process_key(session_id_, 0xFF56, 0);
    }

    bool pageUp()
    {
        if (!rime || !session_id_)
            return false;
        return rime->process_key(session_id_, 0xFF55, 0);
    }

    bool hasNextPage()
    {
        if (!rime || !session_id_)
            return false;
        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            bool result = !context.menu.is_last_page;
            rime->free_context(&context);
            return result;
        }
        return false;
    }

    bool hasPrevPage()
    {
        if (!rime || !session_id_)
            return false;
        RIME_STRUCT(RimeContext, context);
        if (rime->get_context(session_id_, &context))
        {
            bool result = context.menu.page_no > 0;
            rime->free_context(&context);
            return result;
        }
        return false;
    }

    std::string commit()
    {
        std::string result;
        if (!rime || !session_id_)
            return result;

        RIME_STRUCT(RimeCommit, commit);
        if (rime->get_commit(session_id_, &commit))
        {
            result = commit.text ? commit.text : "";
            LOGD("commit: '%s'", result.c_str());
            rime->free_commit(&commit);
        }
        return result;
    }

    void clearComposition()
    {
        if (!rime || !session_id_)
            return;
        rime->clear_composition(session_id_);
    }

    bool toggleAsciiMode()
    {
        if (!rime || !session_id_)
        {
            LOGE("toggleAsciiMode: rime or session not available");
            return false;
        }

        // 获取当前 ascii_mode 状态
        RIME_STRUCT(RimeStatus, status);
        if (!rime->get_status(session_id_, &status))
        {
            LOGE("toggleAsciiMode: failed to get status");
            return false;
        }

        bool current_ascii_mode = status.is_ascii_mode;
        rime->free_status(&status);

        LOGI("toggleAsciiMode: current ascii_mode=%s", current_ascii_mode ? "true" : "false");

        // 切换状态
        bool new_ascii_mode = !current_ascii_mode;

        // 使用 set_option 来设置 ascii_mode
        rime->set_option(session_id_, "ascii_mode", new_ascii_mode);

        // 验证是否设置成功
        RIME_STRUCT(RimeStatus, new_status);
        if (rime->get_status(session_id_, &new_status))
        {
            bool result = new_status.is_ascii_mode == new_ascii_mode;
            LOGI("toggleAsciiMode: new ascii_mode=%s, result=%s",
                 new_status.is_ascii_mode ? "true" : "false",
                 result ? "success" : "failed");
            rime->free_status(&new_status);
            return result;
        }

        return true;
    }

    bool isAsciiMode()
    {
        if (!rime || !session_id_)
            return false;

        RIME_STRUCT(RimeStatus, status);
        if (rime->get_status(session_id_, &status))
        {
            bool result = status.is_ascii_mode;
            rime->free_status(&status);
            return result;
        }
        return false;
    }

    bool switchSchema(const char *schema_id)
    {
        if (!rime || !session_id_)
        {
            LOGE("switchSchema: rime or session not available");
            return false;
        }

        LOGI("switchSchema: switching to '%s'", schema_id);

        // 直接切换方案，不验证方案是否存在（get_schema_list 不读 default.custom.yaml 的 patch）
        bool result = rime->select_schema(session_id_, schema_id);
        LOGI("select_schema result: %s", result ? "true" : "false");

        if (result)
        {
            // 验证切换是否成功
            char current_schema[256];
            if (rime->get_current_schema(session_id_, current_schema, sizeof(current_schema)))
            {
                LOGI("Current schema after switch: %s", current_schema);
                return strcmp(current_schema, schema_id) == 0;
            }
        }

        return result;
    }

    void getAvailableSchemas(std::vector<std::pair<std::string, std::string>> &schemas)
    {
        if (!rime)
            return;

        RimeSchemaList schema_list = {0};
        if (rime->get_schema_list(&schema_list))
        {
            LOGI("Available schemas: %zu", schema_list.size);
            for (size_t i = 0; i < schema_list.size; i++)
            {
                std::string id = schema_list.list[i].schema_id ? schema_list.list[i].schema_id : "";
                std::string name = schema_list.list[i].name ? schema_list.list[i].name : "";
                schemas.push_back(std::make_pair(id, name));
                LOGI("  Schema %zu: %s (%s)", i, id.c_str(), name.c_str());
            }
            rime->free_schema_list(&schema_list);
        }
        else
        {
            LOGD("No schemas available yet (deployment may still be running)");
        }
    }

    // 查找词汇的编码
    // 使用 reverse_lookup_dictionary API 反查字符编码
    bool lookupText(const char *text, std::string &outCode)
    {
        if (!rime || !text)
            return false;
        LOGD("lookupText: word='%s'", text);

        auto *component = rime::ReverseLookupDictionary::Require("reverse_lookup_dictionary");
        if (!component)
        {
            LOGD("lookupText: component not available");
            return false;
        }
        auto *rldc = dynamic_cast<rime::ReverseLookupDictionaryComponent *>(component);
        if (!rldc)
        {
            LOGD("lookupText: not ReverseLookupDictionaryComponent");
            return false;
        }

        // 先查当前 schema 使用的字典
        if (session_id_)
        {
            char schema_id[256] = {0};
            if (rime->get_current_schema(session_id_, schema_id, sizeof(schema_id)))
            {
                RimeConfig config = {0};
                if (rime->schema_open(schema_id, &config))
                {
                    const char *dict = rime->config_get_cstring(&config, "translator/dictionary");
                    if (dict)
                    {
                        LOGD("lookupText: schema '%s' uses dict '%s'", schema_id, dict);
                        auto d = rldc->Create(dict);
                        if (d && d->Load())
                        {
                            std::string r;
                            if (d->ReverseLookup(text, &r))
                            {
                                outCode = r;
                                delete d;
                                rime->config_close(&config);
                                return true;
                            }
                        }
                        delete d;
                    }
                    // 也查 reverse_lookup 字典
                    const char *rev = rime->config_get_cstring(&config, "reverse_lookup/dictionary");
                    if (rev)
                    {
                        LOGD("lookupText: schema '%s' reverse_lookup dict '%s'", schema_id, rev);
                        auto d = rldc->Create(rev);
                        if (d && d->Load())
                        {
                            std::string r;
                            if (d->ReverseLookup(text, &r))
                            {
                                outCode = r;
                                delete d;
                                rime->config_close(&config);
                                return true;
                            }
                        }
                        delete d;
                    }
                    rime->config_close(&config);
                }
            }
        }

        return false;
    }

    /**
     * 部署/维护：销毁会话 → 触发 librime 维护 → 等结束 → 重建会话。
     *
     * 维护（workspace_update）会卸载已加载的方案与词典，旧会话继续使用会查不到任何
     * 词条（表现为部署后打不出中文、必须重启 app），所以部署前后必须成对销毁/重建会话。
     *
     * @param full false 时 librime 先按数据目录顶层 yaml 的 mtime 快速判断有无改动，
     *   无改动直接返回；true 时跳过该判断，逐方案按 __build_info/timestamps 比对
     *   所有引用文件（含 __include 的自定义 yaml），未变化的文件仍不会重编。
     *   用户主动部署/安装替换用 true，冷启动自检用 false。
     */
    bool deploy(bool full)
    {
        if (!rime)
        {
            LOGE("deploy: rime not available");
            return false;
        }

        LOGI("Starting deployment (full_check=%s)...", full ? "true" : "false");

        // 先销毁旧session
        destroyBypassSession();
        if (session_id_)
        {
            LOGI("Destroying old session before deployment");
            rime->destroy_session(session_id_);
            session_id_ = 0;
        }

        rime->start_maintenance(full);

        // 等待部署完成。大词库编译可能很久，但必须有上限：维护线程异常卡死时，
        // 部署调用不返回会长期占用 rimeLock，键盘所有查询降级为空（表现为没反应）。
        constexpr int kDeployTimeoutSeconds = 600;
        int wait_count = 0;
        while (rime->is_maintenance_mode())
        {
            if (wait_count >= kDeployTimeoutSeconds * 10)
            {
                LOGE("Deployment timed out after %d seconds", kDeployTimeoutSeconds);
                return false;
            }
            usleep(100000); // 100ms
            wait_count++;
            if (wait_count % 10 == 0)
            {
                LOGI("Waiting for deployment... (%d seconds)", wait_count / 10);
            }
        }

        // 重新创建session
        LOGI("Creating new session after deployment");
        session_id_ = rime->create_session();
        if (!session_id_)
        {
            LOGE("Failed to create session after deployment");
            return false;
        }
        LOGI("New session created: %lu", (unsigned long)session_id_);
        reapplyPageSizeIfNeeded();

        LOGI("Deployment completed successfully");
        return true;
    }

    /**
     * 用户词典同步（librime 原生 sync）：合并 sync 目录下其他设备的快照进 userdb，
     * 并导出本机快照（TSV 文本，经时间戳合并，无 leveldb 文件级覆盖的一致性风险）。
     * 与 deploy() 同构：销毁会话 → 触发同步任务 → 轮询维护结束 → 重建会话。
     */
    bool syncUserData()
    {
        if (!rime)
        {
            LOGE("syncUserData: rime not available");
            return false;
        }

        // sync 输出/合并目录固定在用户数据目录下。librime 默认 sync_dir 为
        // 相对路径 "sync"，在 Android 会落到进程 CWD（无权限）导致静默失败。
        // rime::path 的字符串构造在非 Windows 下为 explicit，需显式构造后赋值
        rime::Service::instance().deployer().sync_dir =
            rime::path(user_data_dir_ + "/sync");
        LOGI("Syncing user data, sync_dir=%s/sync", user_data_dir_.c_str());

        // 与 deploy() 一致先销毁旧会话；同步任务内部亦会清理全部会话
        destroyBypassSession();
        if (session_id_)
        {
            rime->destroy_session(session_id_);
            session_id_ = 0;
        }

        // levers 模块注册的部署任务（installation_update/backup_config_files/
        // user_dict_sync）需先加载模块组：start_maintenance 路径内部会
        // LoadModules(kDeployerModules)，而 sync_user_data 不会——冷启动后
        // 直接同步会报 unknown deployment task 并失败。
        rime::LoadModules(rime::kDeployerModules);

        // T9 数字词库长期持有 <user_data_dir>/t9_digit.userdb 的 leveldb 锁，
        // user_dict_sync 的 Backup/Restore 在同进程再 Open 会被 leveldb 拒绝
        // （"already held by process"）⇒ 同步期间先让出句柄，结束后立刻拿回
        rime::T9DigitUserDict::ReleaseDb();

        Bool result = rime->sync_user_data();
        if (!result)
        {
            LOGE("syncUserData: sync_user_data() returned false");
            rime::T9DigitUserDict::AcquireDb();
            return false;
        }

        // user_dict_sync 是部署任务，等待维护结束（与 deploy() 同款轮询）
        int wait_count = 0;
        while (rime->is_maintenance_mode())
        {
            usleep(100000); // 100ms
            wait_count++;
            if (wait_count % 10 == 0)
            {
                LOGI("Waiting for user dict sync... (%d seconds)", wait_count / 10);
            }
        }

        rime::T9DigitUserDict::AcquireDb();

        // 重建会话
        session_id_ = rime->create_session();
        if (!session_id_)
        {
            LOGE("Failed to create session after sync");
            return false;
        }
        reapplyPageSizeIfNeeded();

        LOGI("User dict sync completed successfully");
        return true;
    }

    /**
     * 用户词库操作统一包装：librime 要求这些操作前用户词典处于**关闭**状态
     * （user_dict_manager.h "the user dict should be closed before the following
     * operations"），且 leveldb 在同一进程内重复加锁会失败 ⇒
     * 先销毁会话 → 执行 op → 重建会话（与 syncUserData / deploy 同款）。
     *
     * 另外要先把 T9 数字词库（app 自己的 `t9_digit.userdb`）句柄让出来：它长期持有
     * leveldb 锁，`UserDictManager` 在同进程再 Open 会被 leveldb PosixLockTable 直接拒绝
     * （"lock ... already held by process"）——真机上表现为
     * `Error opening db 't9_digit' read-only.` / 九键数字自造词永不进备份。
     */
    template <typename F>
    auto withUserDictClosed(F op) -> decltype(op())
    {
        rime::T9DigitUserDict::ReleaseDb();
        if (session_id_)
        {
            rime->destroy_session(session_id_);
            session_id_ = 0;
        }
        auto result = op();
        session_id_ = rime->create_session();
        if (!session_id_)
        {
            LOGE("Failed to create session after user dict operation");
        }
        else
        {
            reapplyPageSizeIfNeeded();
        }
        rime::T9DigitUserDict::AcquireDb();
        return result;
    }

    /** 取 userdb 组件（Export/Import 都依赖它；缺失时不能构造 UserDictManager）。 */
    rime::UserDb::Component *requireUserDbComponent(const char *where)
    {
        rime::LoadModules(rime::kDeployerModules);
        rime::UserDb::Component *component = rime::UserDb::Require("userdb");
        if (!component)
        {
            LOGE("%s: userdb component not registered", where);
        }
        return component;
    }

    /**
     * 读取用户词库词条为文本码表文本（词<TAB>码<TAB>频率），不落盘。
     * 库不存在/为空/打不开时返回空串（调用方按"暂无词条"处理）。
     */
    std::string readUserDictText(const std::string &dict_name)
    {
        if (!rime)
        {
            LOGE("readUserDictText: rime not available");
            return std::string();
        }
        rime::UserDb::Component *component = requireUserDbComponent("readUserDictText");
        if (!component)
        {
            return std::string();
        }

        return withUserDictClosed([&]() -> std::string
                                  {
            std::string text;
            rime::the<rime::Db> db(component->Create(dict_name));
            if (!db->OpenReadOnly()) {
                LOGE("readUserDictText: cannot open '%s'", dict_name.c_str());
                return text;
            }
            if (!rime::UserDbHelper(db.get()).IsUserDb()) {
                LOGE("readUserDictText: '%s' is not a userdb", dict_name.c_str());
                db->Close();
                return text;
            }
            {
                // DbSource 构造即 QueryMetadata() + QueryAll()；逐条读原始记录。
                // 它持有的 leveldb 游标必须**先于** db->Close() 析构：否则 leveldb 会
                // 因 VersionSet 中仍有活跃 Version 而触发断言崩溃
                // （leveldb/db/version_set.cc: dummy_versions_.next_ == &dummy_versions_）。
                rime::DbSource source(db.get());
                std::string key, value;
                int count = 0;
                while (source.Get(&key, &value)) {
                    // 现成的「库记录 -> 码表行」转换：产出 [词, 码, 频率]，
                    // 并跳过已被标记删除的条目（commits < 0）
                    rime::Tsv row;
                    if (!rime::TableDb::format.formatter(key, value, &row))
                        continue;
                    for (size_t i = 0; i < row.size(); ++i) {
                        if (i) text += '\t';
                        text += row[i];
                    }
                    text += '\n';
                    ++count;
                }
                LOGI("readUserDictText: '%s' -> %d entr(ies)", dict_name.c_str(), count);
            }
            db->Close();
            return text; });
    }

    /**
     * 导出用户词库为文本码表文件（`词<TAB>码<TAB>频率` + `#@` 元数据注释头）。
     * 走 librime 的 `UserDictManager::Export` —— 与 PC 端（小狼毫/鼠须管）**同一实现**，
     * 文件可互通；只导出未删除的条目（commits < 0 的会被跳过）。
     * 返回导出条目数，失败返回 -1。
     */
    int exportUserDict(const std::string &dict_name, const std::string &text_file)
    {
        if (!rime)
        {
            LOGE("exportUserDict: rime not available");
            return -1;
        }
        if (!requireUserDbComponent("exportUserDict"))
        {
            return -1;
        }
        return withUserDictClosed([&]() -> int
                                  {
            rime::UserDictManager manager(&rime::Service::instance().deployer());
            // rime::path 的 string 构造是 explicit（故意禁掉隐式转换），
            // 且它内部按 UTF-8 -> 本地编码转换，正好匹配 Kotlin 传来的 UTF-8 路径
            int count = manager.Export(dict_name, rime::path(text_file));
            LOGI("exportUserDict: '%s' -> %d entr(ies)", dict_name.c_str(), count);
            return count; });
    }

    /**
     * 从文本码表文件导入用户词库（`词<TAB>码[<TAB>频率]`，`#` 注释与 `#@` 元数据行忽略）。
     * 走 librime 的 `UserDictManager::Import`，**合并**语义（同词条取较大 commits，
     * 负 commits 视为删除标记），不会清空原有条目。
     * 返回导入条目数，失败返回 -1。
     */
    int importUserDict(const std::string &dict_name, const std::string &text_file)
    {
        if (!rime)
        {
            LOGE("importUserDict: rime not available");
            return -1;
        }
        if (!requireUserDbComponent("importUserDict"))
        {
            return -1;
        }
        return withUserDictClosed([&]() -> int
                                  {
            rime::UserDictManager manager(&rime::Service::instance().deployer());
            int count = manager.Import(dict_name, rime::path(text_file));
            LOGI("importUserDict: '%s' <- %d entr(ies)", dict_name.c_str(), count);
            return count; });
    }

    /**
     * 合并一个用户词库快照（`<词典名>.userdb.txt`，含 `#@/db_name` 元数据）进目标词库，
     * 走 librime 的 `UserDictManager::Restore`（时间戳合并语义，与词库同步同一条通道）。
     *
     * 与 `syncUserData()` 的区别是**不要求目标词库已存在**：`Synchronize` 只处理
     * `GetUserDictList`（本机已有 `<词典名>.userdb` 目录）列出的词典，换机/清数据后
     * 本机一个用户词库都没有，快照会被静默跳过；这里目标库名取自快照元数据，缺失则创建。
     * 返回是否合并成功。
     */
    bool restoreUserDict(const std::string &snapshot_file)
    {
        if (!rime)
        {
            LOGE("restoreUserDict: rime not available");
            return false;
        }
        if (!requireUserDbComponent("restoreUserDict"))
        {
            return false;
        }
        return withUserDictClosed([&]() -> bool
                                  {
            rime::UserDictManager manager(&rime::Service::instance().deployer());
            bool ok = manager.Restore(rime::path(snapshot_file));
            LOGI("restoreUserDict: '%s' -> %s", snapshot_file.c_str(), ok ? "merged" : "failed");
            return ok; });
    }

    // 把记住的每页候选数覆盖值注入引擎（值来自 app 设置页，非 cpp 写死）：
    // 1) 修改方案配置缓存：schema_open 打开的 ConfigData 由组件按 id 弱引用共享，
    //    此处写入后，之后构造的所有 Schema 都会读到覆盖值；
    // 2) 当前会话正在使用该方案时，幂等重构造 Schema 立即生效——Schema 仅在
    //    构造时读取 menu/page_size（FetchUsefulConfigItems），只改配置对已构造的
    //    Schema 无效。旧实现只有第 1 步，部署/会话重建后无人再调 setPageSize 时
    //    候选数漂移回方案自带值（内置/第三方方案多为 PC 默认 5，不适配手机）。
    void applyPageSizeOverride(const char *schema_id)
    {
        if (!rime || page_size_override_ <= 0 || !schema_id)
            return;
        // 先拷贝：入参可能来自旧 Schema 的 schema_id()，下面 ApplySchema 会释放它，
        // 直接沿用指针会读到已释放内存（日志里出现 '0s$~'、'h?|' 这类乱码方案 id 即是此因）
        const std::string sid(schema_id);
        RimeConfig config;
        if (rime->schema_open(sid.c_str(), &config))
        {
            rime->config_set_int(&config, "menu/page_size", page_size_override_);
            rime->config_close(&config);
        }
        else
        {
            LOGE("applyPageSizeOverride: schema_open failed for '%s'", sid.c_str());
        }
        if (!session_id_)
            return;
        auto session = rime::Service::instance().GetSession(
            static_cast<rime::SessionId>(session_id_));
        if (!session)
            return;
        auto schema = session->schema();
        // 仅当会话正用该方案时幂等刷新（重构造 Schema 读到覆盖值）；
        // 目标方案与当前不同时只写缓存，随后的 switchSchema 自然生效
        if (!schema || schema->schema_id() != sid)
            return;
        // 已是覆盖值：无需重建。ApplySchema 会重建全部组件（含用户词典，开销很大），
        // 旧实现每次 onStartInput / 每次用户词库操作后都会无条件重建一次；
        // 重建期间并发进入引擎也是 SIGSEGV 的温床（session/config 被替换）
        if (schema->page_size() == page_size_override_)
            return;
        session->ApplySchema(new rime::Schema(sid));
        LOGI("applyPageSizeOverride: re-applied schema '%s' (menu/page_size=%d)",
             sid.c_str(), page_size_override_);
    }

    // 会话重建（创建/部署）后重新对齐覆盖值；无覆盖值时为空操作
    void reapplyPageSizeIfNeeded()
    {
        if (page_size_override_ <= 0 || !session_id_ || !rime)
            return;
        auto session = rime::Service::instance().GetSession(
            static_cast<rime::SessionId>(session_id_));
        if (!session)
            return;
        auto schema = session->schema();
        if (!schema)
            return;
        applyPageSizeOverride(schema->schema_id().c_str());
    }

    void setPageSize(const char *schema_id, int page_size)
    {
        if (!rime)
        {
            LOGE("setPageSize: rime not available");
            return;
        }
        if (page_size <= 0)
            return;
        page_size_override_ = page_size;
        applyPageSizeOverride(schema_id);
    }

    void setOption(const char *option, Bool value)
    {
        if (!rime || !session_id_)
        {
            LOGE("setOption: rime or session not available");
            return;
        }
        rime->set_option(session_id_, option, value);
        LOGI("setOption: %s = %s", option, value ? "true" : "false");
    }

    Bool getOption(const char *option)
    {
        if (!rime || !session_id_)
        {
            LOGE("getOption: rime or session not available");
            return false;
        }
        Bool result = rime->get_option(session_id_, option);
        LOGD("getOption: %s = %s", option, result ? "true" : "false");
        return result;
    }

    void destroy()
    {
        if (rime)
        {
            destroyBypassSession();
            if (session_id_)
            {
                rime->destroy_session(session_id_);
                session_id_ = 0;
            }
            rime->finalize();
        }
        initialized_ = false;
    }

    // 读取方案配置中的字符串项（schema + custom.yaml patch 合并后的最终值）
    std::string getSchemaString(const char *schema_id, const char *key)
    {
        if (!rime || !initialized_)
        {
            LOGE("getSchemaString: rime not initialized");
            return "";
        }
        RimeConfig config;
        if (!rime->schema_open(schema_id, &config))
        {
            return "";
        }
        std::string value;
        const char *str = rime->config_get_cstring(&config, key);
        if (str)
        {
            value = str;
        }
        rime->config_close(&config);
        return value;
    }

    // 读取方案配置中的列表项（schema + custom.yaml patch 合并后的最终值）
    std::vector<std::string> getSchemaList(const char *schema_id, const char *key)
    {
        std::vector<std::string> items;
        if (!rime || !initialized_)
        {
            LOGE("getSchemaList: rime not initialized");
            return items;
        }
        RimeConfig config;
        if (!rime->schema_open(schema_id, &config))
        {
            return items;
        }
        RimeConfigIterator iter;
        if (rime->config_begin_list(&iter, &config, key))
        {
            while (rime->config_next(&iter))
            {
                const char *value = rime->config_get_cstring(&config, iter.path);
                if (value)
                {
                    items.emplace_back(value);
                }
            }
            rime->config_end(&iter);
        }
        rime->config_close(&config);
        return items;
    }

    // 读取 user.yaml 用户状态字符串（user_config 组件 auto_save=true）
    std::string getUserConfigString(const char *key)
    {
        if (!rime || !initialized_)
        {
            LOGE("getUserConfigString: rime not initialized");
            return "";
        }
        RimeConfig config;
        if (!rime->user_config_open("user", &config))
        {
            return "";
        }
        std::string value;
        const char *str = rime->config_get_cstring(&config, key);
        if (str)
        {
            value = str;
        }
        rime->config_close(&config);
        return value;
    }

    // 读取 user.yaml 用户状态布尔值
    bool getUserConfigBool(const char *key)
    {
        if (!rime || !initialized_)
            return false;
        RimeConfig config;
        if (!rime->user_config_open("user", &config))
            return false;
        Bool value = False;
        rime->config_get_bool(&config, key, &value);
        rime->config_close(&config);
        return value == True;
    }

    // 读取 user.yaml 布尔值：-1 键不存在，0 false，1 true。
    // 用于区分「用户显式关闭」与「从未设置」——后者应保留方案 switches.reset 默认值。
    int getUserConfigBoolState(const char *key)
    {
        if (!rime || !initialized_)
            return -1;
        RimeConfig config;
        if (!rime->user_config_open("user", &config))
            return -1;
        Bool value = False;
        Bool found = rime->config_get_bool(&config, key, &value);
        rime->config_close(&config);
        if (found != True)
            return -1;
        return value == True ? 1 : 0;
    }

    // 写 user.yaml 用户状态字符串（user_config 组件 auto_save=true）
    bool setUserConfigString(const char *key, const char *value)
    {
        if (!rime || !initialized_)
        {
            LOGE("setUserConfigString: rime not initialized");
            return false;
        }
        RimeConfig config;
        if (!rime->user_config_open("user", &config))
            return false;
        bool result = rime->config_set_string(&config, key, value);
        rime->config_close(&config);
        return result;
    }

    // 写 user.yaml 用户状态布尔值
    bool setUserConfigBool(const char *key, bool value)
    {
        if (!rime || !initialized_)
            return false;
        RimeConfig config;
        if (!rime->user_config_open("user", &config))
            return false;
        bool result = rime->config_set_bool(&config, key, value ? True : False);
        rime->config_close(&config);
        return result;
    }

    // 数据目录访问器（供 T9 schema 补丁注入等 JNI 逻辑读取 schema/custom.yaml）
    const std::string &get_user_data_dir() const { return user_data_dir_; }
    const std::string &get_shared_data_dir() const { return shared_data_dir_; }

private:
    RimeApi *rime;
    RimeSessionId session_id_ = 0;
    // 旁路会话（只读查询编码→候选，供智能纠错），与主会话独立
    RimeSessionId bypass_session_id_ = 0;
    std::string bypass_schema_;
    std::string user_data_dir_;
    std::string shared_data_dir_;
    bool initialized_ = false;
    // app 设置的每页候选数覆盖值（<=0 表示未设置）；会话重建后由
    // reapplyPageSizeIfNeeded 重新对齐，保证不被方案自带值（PC 默认 5）漂移
    int page_size_override_ = 0;
};

extern "C"
{

    static jclass gRimeProcessResultClass = nullptr;
    static jmethodID gRimeProcessResultCtor = nullptr;
    static jclass gRimeCompositionClass = nullptr;
    static jmethodID gRimeCompositionCtor = nullptr;
    static jclass gRimeCandidateClass = nullptr;
    static jmethodID gRimeCandidateCtor = nullptr;

    static void ensureJniCache(JNIEnv *env)
    {
        if (!gRimeCandidateClass)
        {
            jclass cls = env->FindClass("com/kingzcheung/xime/rime/RimeCandidate");
            gRimeCandidateClass = (jclass)env->NewGlobalRef(cls);
            gRimeCandidateCtor = env->GetMethodID(gRimeCandidateClass, "<init>",
                                                  "(Ljava/lang/String;Ljava/lang/String;)V");
            env->DeleteLocalRef(cls);
        }
        if (!gRimeProcessResultClass)
        {
            jclass cls = env->FindClass("com/kingzcheung/xime/rime/RimeProcessResult");
            gRimeProcessResultClass = (jclass)env->NewGlobalRef(cls);
            gRimeProcessResultCtor = env->GetMethodID(gRimeProcessResultClass, "<init>",
                                                      "(ZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;[Lcom/kingzcheung/xime/rime/RimeCandidate;ZZZLjava/lang/String;Ljava/lang/String;II)V");
            env->DeleteLocalRef(cls);
        }
        if (!gRimeCompositionClass)
        {
            jclass cls = env->FindClass("com/kingzcheung/xime/rime/RimeComposition");
            gRimeCompositionClass = (jclass)env->NewGlobalRef(cls);
            gRimeCompositionCtor = env->GetMethodID(gRimeCompositionClass, "<init>",
                                                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;[Lcom/kingzcheung/xime/rime/RimeCandidate;ZZZII)V");
            env->DeleteLocalRef(cls);
        }
    }

    // 运行时切换 verbose 日志（仅 Debug 构建生效，Release 下为空操作）
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetVerboseLogging(
        JNIEnv *env,
        jobject thiz,
        jboolean enabled)
    {
#if RIME_JNI_VERBOSE_LOGGING == 1
        g_rime_jni_verbose_logging = enabled;
#else
        (void)env;
        (void)thiz;
        (void)enabled;
#endif
    }

    // 初始化 Rime 引擎
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeInitialize(
        JNIEnv *env,
        jobject thiz,
        jstring user_data_dir,
        jstring shared_data_dir)
    {
        const char *user_dir = env->GetStringUTFChars(user_data_dir, nullptr);
        const char *shared_dir = env->GetStringUTFChars(shared_data_dir, nullptr);

        LOGI("Initializing Rime engine with user_dir=%s, shared_dir=%s", user_dir, shared_dir);
        Rime::Instance().startup(user_dir, shared_dir);

        // 初始化 T9 数字序列用户词典持久化路径（全局唯一，不依赖 schema 部署）。
        // SetFilePath 内部 loaded_ 标志防重复 Open。
        {
            static bool t9_db_initialized = false;
            if (!t9_db_initialized)
            {
                rime::T9DigitUserDict::SetFilePath(
                    std::string(user_dir) + "/t9_digit.userdb");
                t9_db_initialized = true;
            }
        }

        env->ReleaseStringUTFChars(user_data_dir, user_dir);
        env->ReleaseStringUTFChars(shared_data_dir, shared_dir);
    }

    // 创建会话（startup 只初始化引擎，session 延迟创建）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeCreateSession(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().createSession() ? JNI_TRUE : JNI_FALSE;
    }

    // 检查会话是否存在
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeHasSession(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().hasSession() ? JNI_TRUE : JNI_FALSE;
    }

    // 检查是否正在维护
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeIsMaintaining(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().isMaintaining() ? JNI_TRUE : JNI_FALSE;
    }

    // 获取当前方案
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetCurrentSchema(
        JNIEnv *env,
        jobject thiz)
    {
        std::string schema = Rime::Instance().getCurrentSchema();
        return env->NewStringUTF(schema.c_str());
    }

    // 处理按键输入
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeProcessKey(
        JNIEnv *env,
        jobject thiz,
        jint keycode,
        jint mask)
    {
        return Rime::Instance().processKey(keycode, mask) ? JNI_TRUE : JNI_FALSE;
    }

    JNIEXPORT jobject JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeProcessKeyAndGetResult(
        JNIEnv *env,
        jobject thiz,
        jint keycode,
        jint mask)
    {
        ensureJniCache(env);

        ProcessResult result = Rime::Instance().processKeyAndGetResult(keycode, mask);

        jobjectArray candidateArray = env->NewObjectArray(
            result.candidates.size(), gRimeCandidateClass, nullptr);

        for (size_t i = 0; i < result.candidates.size(); ++i)
        {
            jstring text = env->NewStringUTF(result.candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(result.candidates[i].second.c_str());
            jobject candidate = env->NewObject(gRimeCandidateClass, gRimeCandidateCtor, text, comment);
            env->SetObjectArrayElement(candidateArray, i, candidate);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(candidate);
        }

        jstring jCommitted = env->NewStringUTF(result.committedText.c_str());
        jstring jInput = env->NewStringUTF(result.inputText.c_str());
        jstring jPreedit = env->NewStringUTF(result.preeditText.c_str());
        jstring jT9Panel = env->NewStringUTF(result.t9PanelState.c_str());
        jstring jT9Options = env->NewStringUTF(result.t9SyllableOptions.c_str());

        jobject jResult = env->NewObject(gRimeProcessResultClass, gRimeProcessResultCtor,
                                         result.processed ? JNI_TRUE : JNI_FALSE,
                                         jCommitted,
                                         jInput,
                                         jPreedit,
                                         candidateArray,
                                         result.isAsciiMode ? JNI_TRUE : JNI_FALSE,
                                         result.hasNextPage ? JNI_TRUE : JNI_FALSE,
                                         result.hasPrevPage ? JNI_TRUE : JNI_FALSE,
                                         jT9Panel,
                                         jT9Options,
                                         result.caretPos,
                                         result.preeditCursorPos);

        env->DeleteLocalRef(jCommitted);
        env->DeleteLocalRef(jInput);
        env->DeleteLocalRef(jPreedit);
        env->DeleteLocalRef(jT9Panel);
        env->DeleteLocalRef(jT9Options);
        env->DeleteLocalRef(candidateArray);

        return jResult;
    }

    JNIEXPORT jobject JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetProcessResult(
        JNIEnv *env,
        jobject thiz,
        jboolean processed)
    {
        ensureJniCache(env);

        ProcessResult result = Rime::Instance().readResult(processed);

        jobjectArray candidateArray = env->NewObjectArray(
            result.candidates.size(), gRimeCandidateClass, nullptr);

        for (size_t i = 0; i < result.candidates.size(); ++i)
        {
            jstring text = env->NewStringUTF(result.candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(result.candidates[i].second.c_str());
            jobject candidate = env->NewObject(gRimeCandidateClass, gRimeCandidateCtor, text, comment);
            env->SetObjectArrayElement(candidateArray, i, candidate);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(candidate);
        }

        jstring jCommitted = env->NewStringUTF(result.committedText.c_str());
        jstring jInput = env->NewStringUTF(result.inputText.c_str());
        jstring jPreedit = env->NewStringUTF(result.preeditText.c_str());
        jstring jT9Panel = env->NewStringUTF(result.t9PanelState.c_str());
        jstring jT9Options = env->NewStringUTF(result.t9SyllableOptions.c_str());

        jobject jResult = env->NewObject(gRimeProcessResultClass, gRimeProcessResultCtor,
                                         result.processed ? JNI_TRUE : JNI_FALSE,
                                         jCommitted,
                                         jInput,
                                         jPreedit,
                                         candidateArray,
                                         result.isAsciiMode ? JNI_TRUE : JNI_FALSE,
                                         result.hasNextPage ? JNI_TRUE : JNI_FALSE,
                                         result.hasPrevPage ? JNI_TRUE : JNI_FALSE,
                                         jT9Panel,
                                         jT9Options,
                                         result.caretPos,
                                         result.preeditCursorPos);

        env->DeleteLocalRef(jCommitted);
        env->DeleteLocalRef(jInput);
        env->DeleteLocalRef(jPreedit);
        env->DeleteLocalRef(jT9Panel);
        env->DeleteLocalRef(jT9Options);
        env->DeleteLocalRef(candidateArray);

        return jResult;
    }

    // 设置输入字符串（替代逐字符 processKey，减少 JNI 调用次数）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetInput(
        JNIEnv *env,
        jobject thiz,
        jstring input)
    {
        const char *input_str = env->GetStringUTFChars(input, nullptr);
        if (!input_str)
        {
            LOGE("nativeSetInput: null input");
            return JNI_FALSE;
        }
        bool result = Rime::Instance().setInput(input_str);
        env->ReleaseStringUTFChars(input, input_str);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // 一次性获取当前 composition 全部信息：input/preedit/commit/candidates/paging/ascii_mode
    // 将 updateUI 所需的多次 JNI 查询合并为一次，减少 JNI 往返开销。
    JNIEXPORT jobject JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetComposition(
        JNIEnv *env,
        jobject thiz)
    {
        ensureJniCache(env);

        CompositionResult result = Rime::Instance().getComposition();

        jobjectArray candidateArray = env->NewObjectArray(
            result.candidates.size(), gRimeCandidateClass, nullptr);

        for (size_t i = 0; i < result.candidates.size(); ++i)
        {
            jstring text = env->NewStringUTF(result.candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(result.candidates[i].second.c_str());
            jobject candidate = env->NewObject(gRimeCandidateClass, gRimeCandidateCtor, text, comment);
            env->SetObjectArrayElement(candidateArray, i, candidate);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(candidate);
        }

        jstring jInput = env->NewStringUTF(result.input.c_str());
        jstring jPreedit = env->NewStringUTF(result.preedit.c_str());
        jstring jCommitted = env->NewStringUTF(result.committedText.c_str());

        jobject jComposition = env->NewObject(gRimeCompositionClass, gRimeCompositionCtor,
                                              jInput,
                                              jPreedit,
                                              jCommitted,
                                              candidateArray,
                                              result.hasNextPage ? JNI_TRUE : JNI_FALSE,
                                              result.hasPrevPage ? JNI_TRUE : JNI_FALSE,
                                              result.isAsciiMode ? JNI_TRUE : JNI_FALSE,
                                              result.caretPos,
                                              result.preeditCursorPos);

        env->DeleteLocalRef(jInput);
        env->DeleteLocalRef(jPreedit);
        env->DeleteLocalRef(jCommitted);
        env->DeleteLocalRef(candidateArray);

        return jComposition;
    }

    // 获取候选词列表
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetCandidates(
        JNIEnv *env,
        jobject thiz)
    {
        std::vector<std::string> candidates;
        Rime::Instance().getCandidates(candidates);

        jclass stringClass = env->FindClass("java/lang/String");
        jobjectArray result = env->NewObjectArray(candidates.size(), stringClass, nullptr);

        for (size_t i = 0; i < candidates.size(); ++i)
        {
            jstring str = env->NewStringUTF(candidates[i].c_str());
            env->SetObjectArrayElement(result, i, str);
            env->DeleteLocalRef(str);
        }

        return result;
    }

    // 获取候选词列表（包含编码注释）
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetCandidatesWithComments(
        JNIEnv *env,
        jobject thiz)
    {
        std::vector<std::pair<std::string, std::string>> candidates;
        Rime::Instance().getCandidatesWithComments(candidates);

        jclass stringClass = env->FindClass("java/lang/String");
        jclass stringArrayClass = env->FindClass("[Ljava/lang/String;");

        jobjectArray result = env->NewObjectArray(candidates.size(), stringArrayClass, nullptr);

        for (size_t i = 0; i < candidates.size(); ++i)
        {
            jobjectArray pair = env->NewObjectArray(2, stringClass, nullptr);
            jstring text = env->NewStringUTF(candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(candidates[i].second.c_str());
            env->SetObjectArrayElement(pair, 0, text);
            env->SetObjectArrayElement(pair, 1, comment);
            env->SetObjectArrayElement(result, i, pair);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(pair);
        }

        return result;
    }

    // 获取输入文本
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetInput(
        JNIEnv *env,
        jobject thiz)
    {
        return env->NewStringUTF(Rime::Instance().getInput());
    }

    // 获取组合态应上屏的编码（不含方案 prompt）
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetCompositionCommitCode(
        JNIEnv *env,
        jobject thiz)
    {
        std::string code = Rime::Instance().getCompositionCommitCode();
        return env->NewStringUTF(code.c_str());
    }

    // 选择候选词
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSelectCandidate(
        JNIEnv *env,
        jobject thiz,
        jint index)
    {
        return Rime::Instance().selectCandidate(index) ? JNI_TRUE : JNI_FALSE;
    }

    // 获取全量候选列表（跨页遍历，含编码注释），maxCount 为收集上限
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetAllCandidates(
        JNIEnv *env,
        jobject thiz,
        jint maxCount)
    {
        std::vector<std::pair<std::string, std::string>> candidates;
        Rime::Instance().getAllCandidates(candidates, static_cast<size_t>(maxCount));

        jclass stringClass = env->FindClass("java/lang/String");
        jclass stringArrayClass = env->FindClass("[Ljava/lang/String;");

        jobjectArray result = env->NewObjectArray(candidates.size(), stringArrayClass, nullptr);

        for (size_t i = 0; i < candidates.size(); ++i)
        {
            jobjectArray pair = env->NewObjectArray(2, stringClass, nullptr);
            jstring text = env->NewStringUTF(candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(candidates[i].second.c_str());
            env->SetObjectArrayElement(pair, 0, text);
            env->SetObjectArrayElement(pair, 1, comment);
            env->SetObjectArrayElement(result, i, pair);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(pair);
        }

        return result;
    }

    // 旁路会话只读查询：给定编码 input，返回候选 [[text,comment],...]（不干扰主会话）
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeBypassLookup(
        JNIEnv *env,
        jobject thiz,
        jstring input,
        jint maxCount)
    {
        std::vector<std::pair<std::string, std::string>> candidates;
        if (input != nullptr)
        {
            const char *in = env->GetStringUTFChars(input, nullptr);
            Rime::Instance().bypassLookup(in ? in : "", candidates, static_cast<size_t>(maxCount));
            if (in)
                env->ReleaseStringUTFChars(input, in);
        }

        jclass stringClass = env->FindClass("java/lang/String");
        jclass stringArrayClass = env->FindClass("[Ljava/lang/String;");
        jobjectArray result = env->NewObjectArray(candidates.size(), stringArrayClass, nullptr);
        for (size_t i = 0; i < candidates.size(); ++i)
        {
            jobjectArray pair = env->NewObjectArray(2, stringClass, nullptr);
            jstring text = env->NewStringUTF(candidates[i].first.c_str());
            jstring comment = env->NewStringUTF(candidates[i].second.c_str());
            env->SetObjectArrayElement(pair, 0, text);
            env->SetObjectArrayElement(pair, 1, comment);
            env->SetObjectArrayElement(result, i, pair);
            env->DeleteLocalRef(text);
            env->DeleteLocalRef(comment);
            env->DeleteLocalRef(pair);
        }
        return result;
    }

    // 按候选列表全局索引选词（跨页，供展开页本地分页点选）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSelectCandidateByGlobalIndex(
        JNIEnv *env,
        jobject thiz,
        jint index)
    {
        return Rime::Instance().selectCandidateByGlobalIndex(index) ? JNI_TRUE : JNI_FALSE;
    }

    // 删除当前页候选（长按候选栏删除自造词）：标准 C API
    // delete_candidate_on_current_page，index 为当前页内索引。
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeDeleteCandidateOnCurrentPage(
        JNIEnv *env,
        jobject thiz,
        jint index)
    {
        return Rime::Instance().deleteCandidateOnCurrentPage(index) ? JNI_TRUE : JNI_FALSE;
    }

    // 按候选列表全局索引删除（跨页，供候选展开页长按删除自造词）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeDeleteCandidateByGlobalIndex(
        JNIEnv *env,
        jobject thiz,
        jint index)
    {
        return Rime::Instance().deleteCandidateByGlobalIndex(index) ? JNI_TRUE : JNI_FALSE;
    }

    // 翻页 - 下一页
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativePageDown(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().pageDown() ? JNI_TRUE : JNI_FALSE;
    }

    // 翻页 - 上一页
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativePageUp(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().pageUp() ? JNI_TRUE : JNI_FALSE;
    }

    // 是否有下一页
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeHasNextPage(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().hasNextPage() ? JNI_TRUE : JNI_FALSE;
    }

    // 是否有上一页
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeHasPrevPage(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().hasPrevPage() ? JNI_TRUE : JNI_FALSE;
    }

    // 提交文本
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeCommit(
        JNIEnv *env,
        jobject thiz)
    {
        std::string text = Rime::Instance().commit();
        return env->NewStringUTF(text.c_str());
    }

    // 清除组合
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeClearComposition(
        JNIEnv *env,
        jobject thiz)
    {
        Rime::Instance().clearComposition();
    }

    // 切换中英文模式（ascii_mode）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeToggleAsciiMode(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().toggleAsciiMode() ? JNI_TRUE : JNI_FALSE;
    }

    // 获取当前是否为英文模式
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeIsAsciiMode(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().isAsciiMode() ? JNI_TRUE : JNI_FALSE;
    }

    // 切换输入方案
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSwitchSchema(
        JNIEnv *env,
        jobject thiz,
        jstring schema_id)
    {
        const char *schema = env->GetStringUTFChars(schema_id, nullptr);
        bool result = Rime::Instance().switchSchema(schema);
        env->ReleaseStringUTFChars(schema_id, schema);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // 确保个人词库源文件存在（pack_name 形如 user_t9 → user_t9.dict.yaml）。
    // 与 Kotlin PersonalDictManager.DEFAULT_HEADER 的 dict 头保持一致，
    // 供 librime 编译 translator/packs 引用的用户词典。
    static void EnsureT9PackDictFile(const std::string &user_data_dir,
                                     const std::string &pack_name)
    {
        if (pack_name.empty())
            return;
        std::string path = user_data_dir + "/" + pack_name + ".dict.yaml";
        FILE *f = fopen(path.c_str(), "r");
        if (f)
        {
            fclose(f);
            return;
        }
        f = fopen(path.c_str(), "w");
        if (!f)
        {
            LOGE("T9Patches: failed to create pack dict file '%s'", path.c_str());
            return;
        }
        const std::string header =
            "# Rime dict\n"
            "---\n"
            "name: " +
            pack_name + "\n"
                        "version: '1.0'\n"
                        "sort: original\n"
                        "use_preset_vocabulary: false\n"
                        "...\n";
        fwrite(header.c_str(), 1, header.size(), f);
        fclose(f);
        LOGI("T9Patches: created pack dict file '%s'", path.c_str());
    }

    // 判断个人词库是否尚未编译（build/<pack_name>.table.bin 缺失）。
    // 用于「补丁写入后词库未编译 → 需要部署」的幂等判定：
    // 编译完成后 table.bin 存在，后续不再触发部署。
    static bool T9PackTableBinMissing(const std::string &user_data_dir,
                                      const std::string &pack_name)
    {
        if (pack_name.empty())
            return false;
        std::string path = user_data_dir + "/build/" + pack_name + ".table.bin";
        FILE *f = fopen(path.c_str(), "r");
        if (f)
        {
            fclose(f);
            return false;
        }
        return true;
    }

    // 读取文件全文到 out（文件不存在或读取失败返回 false）。
    static bool ReadFileToString(const std::string &path, std::string &out)
    {
        FILE *f = fopen(path.c_str(), "r");
        if (!f)
            return false;
        char buf[8192];
        size_t n;
        while ((n = fread(buf, 1, sizeof(buf), f)) > 0)
        {
            out.append(buf, n);
        }
        fclose(f);
        return true;
    }

    // 读取 custom.yaml 中某个补丁键当前的值（取最后一次出现），去掉引号与注释。
    // 用于把用户/旧版显式写下的值搬进托管块，避免被默认值覆盖。
    static std::string FindPatchValue(const std::string &text, const std::string &key)
    {
        std::string value;
        size_t pos = 0;
        while (pos < text.size())
        {
            const size_t eol = text.find('\n', pos);
            const size_t end = eol == std::string::npos ? text.size() : eol;
            const std::string line = text.substr(pos, end - pos);
            const size_t k = line.find(key);
            if (k != std::string::npos)
            {
                const size_t colon = line.find(':', k + key.size());
                if (colon != std::string::npos)
                {
                    std::string v = line.substr(colon + 1);
                    const size_t hash = v.find('#');
                    if (hash != std::string::npos) v = v.substr(0, hash);
                    const size_t b = v.find_first_not_of(" \t\"'");
                    const size_t e = v.find_last_not_of(" \t\"'");
                    if (b != std::string::npos) value = v.substr(b, e - b + 1);
                }
            }
            if (eol == std::string::npos) break;
            pos = eol + 1;
        }
        return value;
    }

    // 摘掉旧版无标记的 t9 补丁行（仅首次迁移时调用一次）。跳过所有 xime 托管块。
    static std::string StripLegacyT9Lines(const std::string &text)
    {
        static const char *kNeedles[] = {
            "engine/processors/@before 0",
            "engine/filters/@before 0",
            "t9/isDisplayOriginalPreedit",
            "engine/translators/@after 0",
            "engine/translators/@before 0",
            "t9/enable_date_translator",
            "\"translator/packs\"",
            "translator/packs:",
            "t9_user_translator",
            "derive/^([a-z])",
            "derive/^([zcs]h)",
            "enable_abbrev_recall",
        };
        std::string out;
        size_t pos = 0;
        bool inside_block = false;
        while (pos < text.size())
        {
            const size_t eol = text.find('\n', pos);
            const size_t end = eol == std::string::npos ? text.size() : eol;
            const std::string line = text.substr(pos, end - pos);
            const size_t first = line.find_first_not_of(" \t\r");
            const std::string trimmed =
                first == std::string::npos ? "" : line.substr(first);
            if (!inside_block && trimmed.rfind("# >>> xime", 0) == 0)
            {
                inside_block = true;
            }
            else if (inside_block && trimmed.rfind("# <<< xime", 0) == 0)
            {
                inside_block = false;
            }
            bool drop = false;
            if (!inside_block)
            {
                for (const char *needle : kNeedles)
                {
                    if (line.find(needle) != std::string::npos)
                    {
                        drop = true;
                        break;
                    }
                }
            }
            if (!drop)
            {
                out += line;
                out += '\n';
            }
            if (eol == std::string::npos) break;
            pos = eol + 1;
        }
        return out;
    }

    // 确保 T9 方案 schema 补丁已注入到 custom.yaml（幂等）。
    //   - 判定 T9 方案：schema_id 含 "t9"，或 schema.yaml 的 schema_id 字段含 "t9"。
    //   - 补齐缺失组件：t9_processor / t9_filter / t9_date_translator /
    //     t9/isDisplayOriginalPreedit / t9/enable_date_translator（schema 已有则尊重）。
    //   - 修复畸形 translator/packs（个人词库），合法补丁尊重、缺失交由 PersonalDictManager。
    // 返回 true 表示写入后词库/补丁尚未编译，调用方可据此触发部署。
    static jboolean DoEnsureT9SchemaPatches(
        JNIEnv *env,
        const char *schema,
        const std::string &user_data_dir,
        const std::string &shared_data_dir)
    {
        // 读 schema.yaml（先 user_data_dir 后 shared_data_dir，兼容 .schema.yaml/.yaml）。
        std::string schema_content;
        for (const auto &ext : {".schema.yaml", ".yaml"})
        {
            if (ReadFileToString(user_data_dir + "/" + schema + ext, schema_content) ||
                ReadFileToString(shared_data_dir + "/" + schema + ext, schema_content))
            {
                break;
            }
            schema_content.clear();
        }

        // 判定 T9 方案：JNI schema_id 含 "t9"，或 schema.yaml 的 schema_id 字段含 "t9"。
        bool is_t9_schema = false;
        std::string sid(schema);
        for (auto &c : sid)
            c = static_cast<char>(tolower(c));
        if (sid.find("t9") != std::string::npos)
        {
            is_t9_schema = true;
        }
        if (!is_t9_schema && !schema_content.empty())
        {
            auto pos = schema_content.find("schema_id:");
            if (pos != std::string::npos)
            {
                auto line_end = schema_content.find('\n', pos);
                auto line = schema_content.substr(
                    pos, line_end == std::string::npos ? line_end : line_end - pos);
                for (auto &c : line)
                    c = static_cast<char>(tolower(c));
                if (line.find("t9") != std::string::npos)
                {
                    is_t9_schema = true;
                }
            }
        }
        if (!is_t9_schema)
        {
            return JNI_FALSE;
        }
        // 未找到 schema 文件 → 方案可能已卸载，不写补丁。
        if (schema_content.empty())
        {
            LOGI("T9Patches: schema file for '%s' not found on disk, skip", schema);
            return JNI_FALSE;
        }

        // 读 custom.yaml 已有补丁。
        std::string custom_path = user_data_dir + "/" + schema + ".custom.yaml";
        std::string existing_content;
        ReadFileToString(custom_path, existing_content);

        // 先修复旧版误剥「导入词库」托管块留下的损坏 YAML（issue #1369），
        // 修复结果立即落盘：后续步骤即便无需追加补丁，损坏文件也必须被救回来。
        {
            const std::string repaired =
                rime::t9_patch_utils::NormalizeImportedDictsBlock(existing_content);
            if (repaired != existing_content) {
                FILE *rf = fopen(custom_path.c_str(), "w");
                if (rf)
                {
                    fwrite(repaired.c_str(), 1, repaired.size(), rf);
                    fclose(rf);
                    existing_content = repaired;
                    LOGI("T9Patches: repaired imported-dicts block in '%s'", custom_path.c_str());
                }
            }
        }

        // ── 托管块协议（与 Kotlin SchemaCustomPatch 一致）──
        // 只维护自己的 `# >>> xime:t9` 块，块外内容（第三方方案自带 patch、
        // 用户手写内容）原样保留。旧版把 t9 补丁裸插在 patch: 下、并会按内容
        // 扫描删行（issue #1369 的成因），首次运行时把那些无标记行一次性收编进块。
        static const char *kT9Begin = "# >>> xime:t9";
        static const char *kT9End = "# <<< xime:t9";
        const bool migrating =
            !rime::t9_patch_utils::ReadManagedBlock(existing_content, kT9Begin, kT9End)
                 .has_value();

        // 方案自带 preedit 管理型 lua filter（如带声调方案的 super_comment_preedit）
        // → 默认 isDisplayOriginalPreedit: true（透传，让方案 lua 管理 preedit）；
        // 否则（t9_pinyin 无声调方案）默认 false。
        const bool has_preedit_filter =
            rime::t9_patch_utils::HasPreeditLuaFilter(schema_content) ||
            rime::t9_patch_utils::HasPreeditLuaFilter(existing_content);

        std::vector<std::string> lines;
        if (schema_content.find("t9_processor") == std::string::npos)
        {
            lines.push_back("  \"engine/processors/@before 0\": t9_processor");
        }
        if (schema_content.find("t9_filter") == std::string::npos)
        {
            lines.push_back("  \"engine/filters/@before 0\": t9_filter");
        }
        if (schema_content.find("isDisplayOriginalPreedit") == std::string::npos)
        {
            const std::string v =
                FindPatchValue(existing_content, "t9/isDisplayOriginalPreedit");
            lines.push_back("  \"t9/isDisplayOriginalPreedit\": " +
                            (v.empty() ? std::string(has_preedit_filter ? "true" : "false") : v));
        }
        if (schema_content.find("t9_date_translator") == std::string::npos)
        {
            lines.push_back("  \"engine/translators/@after 0\": t9_date_translator");
        }
        if (schema_content.find("enable_date_translator") == std::string::npos)
        {
            const std::string v =
                FindPatchValue(existing_content, "t9/enable_date_translator");
            lines.push_back("  \"t9/enable_date_translator\": " + (v.empty() ? std::string("true") : v));
        }

        // 个人词库（user_<schemaId>）：合法则保留，畸形则修成确定性名字。
        const std::string canonical_pack =
            "user_" + rime::t9_patch_utils::SanitizePackName(schema);
        bool need_packs_patch = false;
        std::string actual_pack_name;
        if (!canonical_pack.empty())
        {
            switch (rime::t9_patch_utils::EvaluatePacksState(existing_content, &actual_pack_name))
            {
            case rime::t9_patch_utils::PacksState::kKeep:
                lines.push_back("  \"translator/packs\": [\"" + actual_pack_name + "\"]");
                break;
            case rime::t9_patch_utils::PacksState::kRepair:
                actual_pack_name = canonical_pack;
                need_packs_patch = true;
                lines.push_back("  \"translator/packs\": [\"" + actual_pack_name + "\"]");
                break;
            case rime::t9_patch_utils::PacksState::kMissing:
                break;
            }
        }

        std::string body;
        for (const auto &line : lines)
            body += line + "\n";

        std::string base = existing_content;
        if (migrating)
            base = StripLegacyT9Lines(base);
        const std::string next =
            rime::t9_patch_utils::ReplaceManagedBlock(base, kT9Begin, kT9End, body);

        if (next != existing_content)
        {
            if (next.empty())
            {
                remove(custom_path.c_str());
            }
            else
            {
                FILE *f = fopen(custom_path.c_str(), "w");
                if (!f)
                {
                    LOGE("T9Patches: failed to write custom.yaml '%s'", custom_path.c_str());
                    return JNI_FALSE;
                }
                fwrite(next.c_str(), 1, next.size(), f);
                fclose(f);
            }
            LOGI("T9Patches: wrote t9 block in '%s' (migrating=%d)", custom_path.c_str(),
                 migrating ? 1 : 0);
        }

        // 写入合法 packs 补丁后，确保对应个人词库文件存在（否则 librime 编译时 pack 源缺失）。
        if (need_packs_patch)
            EnsureT9PackDictFile(user_data_dir, actual_pack_name);

        // 返回 true 表示词库/补丁尚未编译，调用方可据此触发部署。
        const bool need_deploy = T9PackTableBinMissing(user_data_dir, actual_pack_name);
        return need_deploy ? JNI_TRUE : JNI_FALSE;
    }

    // 校验一份 YAML 配置能否被 librime 解析（部署前守卫用）。
    // 解析失败时 librime 会静默丢弃整份 custom.yaml，部署却仍返回成功，
    // 表现为「方案看起来正常、补丁却全没了」（issue #1369 的隐蔽之处）。
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeValidateConfigFile(
        JNIEnv *env,
        jobject thiz,
        jstring file_path)
    {
        const char *p = env->GetStringUTFChars(file_path, nullptr);
        rime::Config config;
        const bool ok = config.LoadFromFile(rime::path(p));
        env->ReleaseStringUTFChars(file_path, p);
        return ok ? JNI_TRUE : JNI_FALSE;
    }

    // 引擎已初始化路径：目录取自 Rime::Instance()
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeEnsureT9SchemaPatches(
        JNIEnv *env,
        jobject thiz,
        jstring schema_id)
    {
        const char *schema = env->GetStringUTFChars(schema_id, nullptr);
        jboolean result = DoEnsureT9SchemaPatches(env, schema,
                                                  Rime::Instance().get_user_data_dir(),
                                                  Rime::Instance().get_shared_data_dir());
        env->ReleaseStringUTFChars(schema_id, schema);
        return result;
    }

    // 获取可用方案列表
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetAvailableSchemas(
        JNIEnv *env,
        jobject thiz)
    {
        std::vector<std::pair<std::string, std::string>> schemas;
        Rime::Instance().getAvailableSchemas(schemas);

        jclass stringClass = env->FindClass("java/lang/String");
        if (!stringClass)
            return nullptr;

        jobjectArray result = env->NewObjectArray(schemas.size(), stringClass, nullptr);
        if (!result)
            return nullptr;

        for (size_t i = 0; i < schemas.size(); ++i)
        {
            jstring str = env->NewStringUTF(schemas[i].first.c_str());
            env->SetObjectArrayElement(result, i, str);
            env->DeleteLocalRef(str);
        }

        return result;
    }

    // 读取方案配置列表项（schema + custom.yaml patch 合并后的最终值）
    JNIEXPORT jobjectArray JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetSchemaList(
        JNIEnv *env,
        jobject thiz,
        jstring schema_id,
        jstring key)
    {
        const char *schema = env->GetStringUTFChars(schema_id, nullptr);
        if (!schema)
            return nullptr;
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
        {
            env->ReleaseStringUTFChars(schema_id, schema);
            return nullptr;
        }
        std::vector<std::string> items = Rime::Instance().getSchemaList(schema, key_ptr);
        env->ReleaseStringUTFChars(schema_id, schema);
        env->ReleaseStringUTFChars(key, key_ptr);

        jclass stringClass = env->FindClass("java/lang/String");
        if (!stringClass)
            return nullptr;

        jobjectArray result = env->NewObjectArray(items.size(), stringClass, nullptr);
        if (!result)
            return nullptr;

        for (size_t i = 0; i < items.size(); ++i)
        {
            jstring str = env->NewStringUTF(items[i].c_str());
            env->SetObjectArrayElement(result, i, str);
            env->DeleteLocalRef(str);
        }
        return result;
    }

    // 读取方案配置字符串项（schema + custom.yaml patch 合并后的最终值）
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetSchemaString(
        JNIEnv *env,
        jobject thiz,
        jstring schema_id,
        jstring key)
    {
        const char *schema = env->GetStringUTFChars(schema_id, nullptr);
        if (!schema)
            return nullptr;
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
        {
            env->ReleaseStringUTFChars(schema_id, schema);
            return nullptr;
        }
        std::string value = Rime::Instance().getSchemaString(schema, key_ptr);
        env->ReleaseStringUTFChars(schema_id, schema);
        env->ReleaseStringUTFChars(key, key_ptr);
        return value.empty() ? nullptr : env->NewStringUTF(value.c_str());
    }

    // 读取 user.yaml 用户状态字符串
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetUserConfigString(
        JNIEnv *env,
        jobject thiz,
        jstring key)
    {
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
            return nullptr;
        std::string value = Rime::Instance().getUserConfigString(key_ptr);
        env->ReleaseStringUTFChars(key, key_ptr);
        return value.empty() ? nullptr : env->NewStringUTF(value.c_str());
    }

    // 读取 user.yaml 用户状态布尔值
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetUserConfigBool(
        JNIEnv *env,
        jobject thiz,
        jstring key)
    {
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
            return JNI_FALSE;
        bool value = Rime::Instance().getUserConfigBool(key_ptr);
        env->ReleaseStringUTFChars(key, key_ptr);
        return value ? JNI_TRUE : JNI_FALSE;
    }

    // 读取 user.yaml 布尔值三态：-1 不存在，0 false，1 true
    JNIEXPORT jint JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetUserConfigBoolOrNull(
        JNIEnv *env,
        jobject thiz,
        jstring key)
    {
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
            return -1;
        int value = Rime::Instance().getUserConfigBoolState(key_ptr);
        env->ReleaseStringUTFChars(key, key_ptr);
        return value;
    }

    // 写 user.yaml 用户状态字符串
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetUserConfigString(
        JNIEnv *env,
        jobject thiz,
        jstring key,
        jstring value)
    {
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
            return JNI_FALSE;
        const char *value_ptr = env->GetStringUTFChars(value, nullptr);
        if (!value_ptr)
        {
            env->ReleaseStringUTFChars(key, key_ptr);
            return JNI_FALSE;
        }
        bool result = Rime::Instance().setUserConfigString(key_ptr, value_ptr);
        env->ReleaseStringUTFChars(key, key_ptr);
        env->ReleaseStringUTFChars(value, value_ptr);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // 写 user.yaml 用户状态布尔值
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetUserConfigBool(
        JNIEnv *env,
        jobject thiz,
        jstring key,
        jboolean value)
    {
        const char *key_ptr = env->GetStringUTFChars(key, nullptr);
        if (!key_ptr)
            return JNI_FALSE;
        bool result = Rime::Instance().setUserConfigBool(key_ptr, value == JNI_TRUE);
        env->ReleaseStringUTFChars(key, key_ptr);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // 设置 Rime 选项
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetOption(
        JNIEnv *env,
        jobject thiz,
        jstring option,
        jboolean value)
    {
        const char *option_ptr = env->GetStringUTFChars(option, nullptr);
        if (!option_ptr)
            return;
        Rime::Instance().setOption(option_ptr, value == JNI_TRUE);
        env->ReleaseStringUTFChars(option, option_ptr);
    }

    // 读取 Rime 选项
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeGetOption(
        JNIEnv *env,
        jobject thiz,
        jstring option)
    {
        const char *option_ptr = env->GetStringUTFChars(option, nullptr);
        if (!option_ptr)
            return JNI_FALSE;
        Bool result = Rime::Instance().getOption(option_ptr);
        env->ReleaseStringUTFChars(option, option_ptr);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // 销毁引擎
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeDestroy(
        JNIEnv *env,
        jobject thiz)
    {
        LOGI("Destroying Rime engine");
        // Compact T9 数字词典（flush WAL 为 .ldb），确保进程退出时数据持久化。
        rime::T9DigitUserDict::CompactDb();
        Rime::Instance().destroy();
    }

    // 部署（full=true 时跳过顶层 mtime 快速判断，逐方案比对所有引用文件）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeDeploy(
        JNIEnv *env,
        jobject thiz,
        jboolean full)
    {
        LOGI("Deploying Rime engine (full_check=%s)", full ? "true" : "false");
        return Rime::Instance().deploy(full == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
    }

    // 用户词典同步：合并 sync 目录下已有快照 + 导出本机快照，阻塞至维护结束
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSyncUserData(
        JNIEnv *env,
        jobject thiz)
    {
        return Rime::Instance().syncUserData() ? JNI_TRUE : JNI_FALSE;
    }

    // 读取用户词库为文本码表文本（词<TAB>码<TAB>频率）；不落盘，空库/失败返回 null
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeReadUserDictText(
        JNIEnv *env,
        jobject thiz,
        jstring dict_name)
    {
        if (!dict_name)
            return nullptr;
        const char *name = env->GetStringUTFChars(dict_name, nullptr);
        if (!name)
            return nullptr;
        std::string text = Rime::Instance().readUserDictText(name);
        env->ReleaseStringUTFChars(dict_name, name);
        if (text.empty())
            return nullptr;
        return env->NewStringUTF(text.c_str());
    }

    // 导出用户词库为文本码表文件（词<TAB>码<TAB>频率，带 #@ 元数据头）；返回条目数，失败 -1
    JNIEXPORT jint JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeExportUserDict(
        JNIEnv *env,
        jobject thiz,
        jstring dict_name,
        jstring text_file)
    {
        if (!dict_name || !text_file)
            return -1;
        const char *name = env->GetStringUTFChars(dict_name, nullptr);
        const char *file = env->GetStringUTFChars(text_file, nullptr);
        jint count = -1;
        if (name && file)
        {
            count = static_cast<jint>(Rime::Instance().exportUserDict(name, file));
        }
        if (name)
            env->ReleaseStringUTFChars(dict_name, name);
        if (file)
            env->ReleaseStringUTFChars(text_file, file);
        return count;
    }

    // 从文本码表文件导入用户词库（合并语义，不清空原有条目）；返回条目数，失败 -1
    JNIEXPORT jint JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeImportUserDict(
        JNIEnv *env,
        jobject thiz,
        jstring dict_name,
        jstring text_file)
    {
        if (!dict_name || !text_file)
            return -1;
        const char *name = env->GetStringUTFChars(dict_name, nullptr);
        const char *file = env->GetStringUTFChars(text_file, nullptr);
        jint count = -1;
        if (name && file)
        {
            count = static_cast<jint>(Rime::Instance().importUserDict(name, file));
        }
        if (name)
            env->ReleaseStringUTFChars(dict_name, name);
        if (file)
            env->ReleaseStringUTFChars(text_file, file);
        return count;
    }

    // 合并用户词库快照（<词典名>.userdb.txt，目标库不存在时按快照元数据创建）；成功 true
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeRestoreUserDict(
        JNIEnv *env,
        jobject thiz,
        jstring snapshot_file)
    {
        if (!snapshot_file)
            return JNI_FALSE;
        const char *file = env->GetStringUTFChars(snapshot_file, nullptr);
        if (!file)
            return JNI_FALSE;
        bool ok = Rime::Instance().restoreUserDict(file);
        env->ReleaseStringUTFChars(snapshot_file, file);
        return ok ? JNI_TRUE : JNI_FALSE;
    }

    // 查询词汇编码
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeLookupText(
        JNIEnv *env,
        jobject thiz,
        jstring text)
    {
        const char *text_ptr = env->GetStringUTFChars(text, nullptr);
        std::string code;
        bool found = Rime::Instance().lookupText(text_ptr, code);
        env->ReleaseStringUTFChars(text, text_ptr);

        if (found && !code.empty())
        {
            return env->NewStringUTF(code.c_str());
        }
        return env->NewStringUTF("");
    }

    // 设置候选词每页数量
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeSetPageSize(
        JNIEnv *env,
        jobject thiz,
        jstring schema_id,
        jint page_size)
    {
        const char *schema = env->GetStringUTFChars(schema_id, nullptr);
        if (!schema)
            return;
        Rime::Instance().setPageSize(schema, page_size);
        env->ReleaseStringUTFChars(schema_id, schema);
    }

    // 检查 Rime 模块是否已注册（用于测试插件集成）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeIsModuleRegistered(
        JNIEnv *env,
        jobject thiz,
        jstring module_name)
    {
        const char *name = env->GetStringUTFChars(module_name, nullptr);
        if (!name)
            return JNI_FALSE;

        bool found = false;
        RimeApi *api = rime_get_api();
        if (api && RIME_API_AVAILABLE(api, find_module))
        {
            RimeModule *m = api->find_module(name);
            found = (m != nullptr);
        }
        else
        {
            RimeModule *m = RimeFindModule(name);
            found = (m != nullptr);
        }

        LOGI("Module check: '%s' -> %s", name, found ? "FOUND" : "NOT FOUND");
        env->ReleaseStringUTFChars(module_name, name);
        return found ? JNI_TRUE : JNI_FALSE;
    }

    // ═══════════════════════════════════════════════════════════
    // T9 Processor JNI 接口
    // ═══════════════════════════════════════════════════════════

    // 右选候选：根据候选拼音与文本长度执行右侧选词（消费计算）。
    // 委托给 T9RightCommitHandler 三层消费算法（设计稿 §6.2）。
    // 注：传入候选拼音注释（comment）、候选文本与候选词字数，而非索引，避免翻页后索引错位。
    // 用户词典调频不在此处进行——由 Kotlin 在 full commit 上屏后经 nativeT9Memorize 单独调用。
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9SelectCandidate(
        JNIEnv *env,
        jobject thiz,
        jstring pinyin,
        jstring text,
        jint text_length)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
        {
            LOGE("nativeT9SelectCandidate: no active T9Processor");
            return JNI_FALSE;
        }
        const char *p = env->GetStringUTFChars(pinyin, nullptr);
        if (!p)
            return JNI_FALSE;
        std::string candidate_text;
        if (text)
        {
            const char *t = env->GetStringUTFChars(text, nullptr);
            if (t)
            {
                candidate_text.assign(t);
                env->ReleaseStringUTFChars(text, t);
            }
        }
        bool result = proc->SelectCandidate(std::string(p), candidate_text, text_length);
        env->ReleaseStringUTFChars(pinyin, p);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    // T9 用户词典写入/回滚公共实现（memorize=true → commits=+1；false → commits=-1）。
    // 调频文本与拼音由 Kotlin 在 full commit 上屏后传入（Kotlin 上屏路径为唯一真相源）。
    static jboolean T9DictUpdate(JNIEnv *env, jstring text, jstring pinyin, bool memorize)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
        {
            LOGE("T9DictUpdate: no active T9Processor");
            return JNI_FALSE;
        }
        const char *t = env->GetStringUTFChars(text, nullptr);
        if (!t)
            return JNI_FALSE;
        std::string p;
        if (pinyin)
        {
            const char *pp = env->GetStringUTFChars(pinyin, nullptr);
            if (pp)
            {
                p.assign(pp);
                env->ReleaseStringUTFChars(pinyin, pp);
            }
        }
        bool result = memorize ? proc->MemorizeEntry(std::string(t), p)
                               : proc->ForgetEntry(std::string(t), p);
        env->ReleaseStringUTFChars(text, t);
        return result ? JNI_TRUE : JNI_FALSE;
    }

    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9Memorize(
        JNIEnv *env,
        jobject thiz,
        jstring text,
        jstring pinyin)
    {
        return T9DictUpdate(env, text, pinyin, true);
    }

    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9Forget(
        JNIEnv *env,
        jobject thiz,
        jstring text,
        jstring pinyin)
    {
        return T9DictUpdate(env, text, pinyin, false);
    }

    // 直接选择拼音（替代 SelectSyllable 的候选索引方式）
    JNIEXPORT jboolean JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9SelectPinyinDirect(
        JNIEnv *env,
        jobject thiz,
        jstring pinyin,
        jint digit_length)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return JNI_FALSE;
        const char *p = env->GetStringUTFChars(pinyin, nullptr);
        if (!p)
            return JNI_FALSE;
        proc->SelectPinyinDirect(std::string(p), digit_length);
        env->ReleaseStringUTFChars(pinyin, p);
        return JNI_TRUE;
    }

    // 清空 T9Processor 全部状态（buffer + undo + state machine）+ RIME composition。
    // mode=0: 仅清 RIME composition（保留 local state）
    // mode=1: 清 composition + 重置 local state（clearAll 场景）
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9ClearComposition(
        JNIEnv *env,
        jobject thiz,
        jint mode)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return;
        proc->ClearComposition(mode);
    }

    // 执行 T9Processor 累积的待发送引擎动作（set_input → compose / clear 等）。
    // 异步 flush 模型：T9 处理器在 processKey 内只标记 pending（SendToRime），
    // 真正触发引擎的调用延迟到此处执行，由应用层在 processKey 之后的
    // 后台线程调用，避免引擎 compose 阻塞 UI 线程。
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9FlushRimeInput(
        JNIEnv *env,
        jobject thiz)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return;
        proc->FlushRimeInput();
    }

    // 获取并消费 P1 撤销 RightCommit 的计数。
    // 每次 P1 撤销自增 1，Kotlin 层每次查询后自减，避免重复消费。
    JNIEXPORT jint JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9GetAndConsumeUndoneRightCommitCount(
        JNIEnv *env,
        jobject thiz)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return 0;
        return proc->GetAndConsumeUndoneRightCommitCount();
    }

    // 获取 t9_processor 中的剩余数字（partial commit 后重新发送到 RIME）
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9GetRemainingDigits(
        JNIEnv *env,
        jobject thiz)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return env->NewStringUTF("");
        std::string digits = proc->GetRemainingDigits();
        return env->NewStringUTF(digits.c_str());
    }

    // 获取左侧面板状态（格式：STATE;PINYIN;DIGIT_LEN;SEL_DIGITS;PANEL_DIGITS;LEFT_LOCKED）
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9GetLeftPanelState(
        JNIEnv *env,
        jobject thiz)
    {
        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
            return env->NewStringUTF("IDLE;;;;;0");
        std::string state = proc->GetLeftPanelState();
        return env->NewStringUTF(state.c_str());
    }

    // 获取首音节候选列表（P3 方案 A：替代 Kotlin T9PinyinMap.firstSyllableOptions）
    // 返回格式 "pinyin|digitLength" 逗号分隔，如 "ji|2,li|2,j|1,k|1,l|1"
    JNIEXPORT jstring JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeT9GetFirstSyllableOptions(
        JNIEnv *env,
        jobject thiz,
        jstring j_digits,
        jint j_max_results)
    {
        const char *digits = env->GetStringUTFChars(j_digits, nullptr);
        if (!digits)
            return env->NewStringUTF("");

        rime::T9Processor *proc = rime::T9ProcessorRequire();
        if (!proc)
        {
            env->ReleaseStringUTFChars(j_digits, digits);
            return env->NewStringUTF("");
        }

        std::vector<std::string> options;
        proc->GetFirstSyllableOptions(digits, j_max_results, options);
        env->ReleaseStringUTFChars(j_digits, digits);

        // 序列化为 "pinyin|digitLength,pinyin|digitLength,..."
        std::string result;
        for (size_t i = 0; i < options.size(); i++)
        {
            if (i > 0)
                result += ",";
            result += options[i];
        }
        return env->NewStringUTF(result.c_str());
    }

    // ===== Native 崩溃捕获 =====
    // librime 部署/编译发生在 native 层，SIGSEGV 等信号崩溃不经过 Java 的
    // UncaughtExceptionHandler，日志文件里不会留下任何痕迹。这里在进程内注册
    // 信号处理器，把信号号、出错地址和 native 调用栈写入预打开的文件描述符。
    // 信号处理函数内只使用异步信号安全的调用（write / _Unwind_Backtrace /
    // 手工格式化），不触碰 Java（JNI/ART 均非信号安全）、不调用 malloc。
    // 写入后恢复默认处理器并 re-raise，保证系统 tombstone 照常生成。

    static int g_native_crash_fd = -1;
    static bool g_signal_handler_installed = false;

    static void xime_safe_write(const char *s)
    {
        if (g_native_crash_fd < 0 || !s)
            return;
        size_t len = strlen(s);
        size_t off = 0;
        while (off < len)
        {
            ssize_t n = write(g_native_crash_fd, s + off, len - off);
            if (n <= 0)
                return;
            off += (size_t)n;
        }
    }

    static void xime_safe_write_hex(uintptr_t v)
    {
        char buf[2 + sizeof(uintptr_t) * 2 + 1];
        size_t n = 0;
        buf[n++] = '0';
        buf[n++] = 'x';
        if (v == 0)
            buf[n++] = '0';
        char tmp[sizeof(uintptr_t) * 2];
        int t = 0;
        while (v)
        {
            int d = v & 0xf;
            tmp[t++] = d < 10 ? ('0' + d) : ('a' + d - 10);
            v >>= 4;
        }
        while (t)
            buf[n++] = tmp[--t];
        buf[n] = '\0';
        xime_safe_write(buf);
    }

    struct XimeBacktraceState
    {
        uintptr_t frames[32];
        int count;
    };

    static _Unwind_Reason_Code xime_trace_fn(struct _Unwind_Context *ctx, void *data)
    {
        XimeBacktraceState *state = (XimeBacktraceState *)data;
        if (state->count >= 32)
            return _URC_END_OF_STACK;
        uintptr_t pc = _Unwind_GetIP(ctx);
        if (pc)
            state->frames[state->count++] = pc;
        return _URC_NO_REASON;
    }

    static void xime_native_crash_handler(int sig, siginfo_t *info, void * /*uctx*/)
    {
        if (g_native_crash_fd >= 0)
        {
            xime_safe_write("\n==== NATIVE CRASH ====\nsignal=");
            xime_safe_write_hex((uintptr_t)sig);
            xime_safe_write(" fault_addr=");
            xime_safe_write_hex((uintptr_t)info->si_addr);
            xime_safe_write("\nbacktrace:\n");
            XimeBacktraceState bt;
            bt.count = 0;
            _Unwind_Backtrace(xime_trace_fn, &bt);
            for (int i = 0; i < bt.count; i++)
            {
                xime_safe_write("  #");
                xime_safe_write_hex((uintptr_t)i);
                xime_safe_write(" ");
                xime_safe_write_hex(bt.frames[i]);
                xime_safe_write("\n");
            }
            xime_safe_write("==== END ====\n");
            fsync(g_native_crash_fd);
        }
        // 恢复默认处理器后重发信号，交还系统生成 tombstone
        signal(sig, SIG_DFL);
        raise(sig);
    }

    // 预打开崩溃日志文件并注册信号处理器。fd 在初始化期打开（而非 handler 内），
    // 避免 signal-unsafe 的 open 调用。
    JNIEXPORT void JNICALL
    Java_com_kingzcheung_xime_rime_RimeEngine_nativeInstallSignalHandler(
        JNIEnv *env,
        jobject thiz,
        jstring user_data_dir)
    {
        if (g_signal_handler_installed)
            return;
        const char *user_dir = env->GetStringUTFChars(user_data_dir, nullptr);
        if (!user_dir)
            return;

        // 崩溃日志与 FileLogger 同放 {filesDir}/logs/（rime 目录的上一级）
        std::string logs_dir = std::string(user_dir) + "/../logs";
        mkdir(logs_dir.c_str(), 0755);
        std::string log_path = logs_dir + "/native_crash.log";
        struct stat st;
        if (stat(log_path.c_str(), &st) == 0 && st.st_size > 1024 * 1024)
        {
            unlink(log_path.c_str());
        }
        g_native_crash_fd = open(log_path.c_str(), O_WRONLY | O_CREAT | O_APPEND, 0644);

        // 预热 unwinder，避免信号处理函数内首次执行触发惰性初始化分配内存
        {
            XimeBacktraceState warmup;
            warmup.count = 0;
            _Unwind_Backtrace(xime_trace_fn, &warmup);
        }

        struct sigaction sa;
        memset(&sa, 0, sizeof(sa));
        sa.sa_sigaction = xime_native_crash_handler;
        sa.sa_flags = SA_SIGINFO;
        sigaction(SIGSEGV, &sa, nullptr);
        sigaction(SIGABRT, &sa, nullptr);
        sigaction(SIGBUS, &sa, nullptr);
        sigaction(SIGFPE, &sa, nullptr);
        sigaction(SIGILL, &sa, nullptr);

        g_signal_handler_installed = true;
        LOGI("native crash signal handler installed, log: %s", log_path.c_str());
        env->ReleaseStringUTFChars(user_data_dir, user_dir);
    }

} // extern "C"