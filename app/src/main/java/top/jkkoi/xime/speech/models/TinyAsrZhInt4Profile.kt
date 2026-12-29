package top.jkkoi.xime.speech.models

import com.kingzcheung.xime.speech.models.AsrLayout
import com.kingzcheung.xime.speech.models.AsrModelProfile
import top.jkkoi.xime.model.TinyAsrModelResources

val TinyAsrZhInt4Profile = AsrModelProfile(
    id = TinyAsrModelResources.ID,
    name = "TinyASR 中文语音识别",
    description = "轻量级 INT4 普通话模型，支持实时识别和自动标点，完全离线运行。",
    language = "zh-Hans",
    size = "39.19MB",
    downloadUrl = TinyAsrModelResources.recognizer.url,
    layout = AsrLayout.TinyAsr(
        TinyAsrModelResources.recognizer.name,
        TinyAsrModelResources.vad.name,
        "zh-Hans",
    ),
)
