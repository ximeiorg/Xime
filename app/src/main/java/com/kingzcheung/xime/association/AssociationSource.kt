package com.kingzcheung.xime.association

/** 联想候选来源：自动（模型 + 本地词库）、仅本地词库、仅 AI 模型。 */
enum class AssociationSource(val wire: String) {
    AUTO("auto"),
    LOCAL("local"),
    MODEL("model");

    val usesModel: Boolean get() = this != LOCAL
    val usesLocal: Boolean get() = this != MODEL

    companion object {
        fun fromWire(value: String?): AssociationSource =
            entries.firstOrNull { it.wire == value } ?: AUTO
    }
}
