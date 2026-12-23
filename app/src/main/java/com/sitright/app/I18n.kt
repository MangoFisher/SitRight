package com.sitright.app

import java.util.Locale

/** 当前应用语言是否为中文（跟随系统语言；Android 系统语言切换后 Activity 会重建）。 */
fun isChineseLocale(): Boolean = Locale.getDefault().language == "zh"

/**
 * 轻量双语文案：中文系统返回中文，其他语言（包括英文及其他未支持语言）兜底返回英文。
 * 带 args 时按 String.format 占位符（如 %s / %d / %.1f）替换。
 */
fun tr(zh: String, en: String, vararg args: Any?): String {
    val template = if (isChineseLocale()) zh else en
    return if (args.isEmpty()) template else String.format(Locale.US, template, *args)
}
/** PIN 键盘按键的显示文案（内部逻辑仍使用“清空 / 删除”作为按键键值）。 */
fun pinKeyLabel(key: String): String = when (key) {
    "清空" -> tr("清空", "Clear")
    "删除" -> tr("删除", "Del")
    else -> key
}
