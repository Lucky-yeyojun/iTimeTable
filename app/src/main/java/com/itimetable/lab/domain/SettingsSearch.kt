package com.itimetable.lab.domain

import java.util.Locale

/** Local navigation metadata only. No course content or credentials enter search. */
data class SettingsDestination(
    val id: String,
    val title: String,
    val path: String,
    val route: String,
    val anchor: String = "",
    val keywords: String = "",
)

object SettingsSearch {
    val destinations =
        listOf(
            SettingsDestination(
                "table",
                "当前课表",
                "课表 · 课表数据",
                "tableSettings",
                keywords = "名称 学期 周数 timetable semester",
            ),
            SettingsDestination("tables", "课表管理", "课表", "tables", keywords = "新建 重命名 复制 删除 切换"),
            SettingsDestination(
                "monday",
                "首周周一日期",
                "课表 · 课表数据",
                "tableSettings",
                "第一周的第一天",
                "开学 第一周 周一 monday start date",
            ),
            SettingsDestination(
                "times",
                "上课时间",
                "课表 · 上课时间",
                "times",
                keywords = "节次 钟点 课时 time periods",
            ),
            SettingsDestination(
                "breaks",
                "课程时间与课间设置",
                "上课时间",
                "times",
                "课程时间与课间设置",
                "午休 下午休息 大课间 小课间 统一课间 自动推算 break lunch",
            ),
            SettingsDestination("courses", "已添加课程", "课表", "courses", keywords = "编辑 管理 course"),
            SettingsDestination(
                "assistant",
                "课表助手",
                "智能体验",
                "assistant",
                keywords = "问答 空闲 日程 草稿 assistant ai",
            ),
            SettingsDestination(
                "ai",
                "智能服务",
                "智能体验 · DeepSeek",
                "aiSettings",
                keywords = "api key 密钥 隐私 授权 用量 费用 deepseek ai",
            ),
            SettingsDestination(
                "agenda",
                "完成后处理",
                "日程管理",
                "agendaSettings",
                "完成后处理",
                "日程 完成 置灰 自动删除 agenda completed",
            ),
            SettingsDestination(
                "retention",
                "已完成保留时长",
                "日程管理",
                "agendaSettings",
                "已完成保留时长",
                "清理 永久 7天 30天 保留",
            ),
            SettingsDestination(
                "completed",
                "显示已完成日程",
                "日程设置 · 单日日程小组件",
                "agendaSettings",
                "显示已完成日程",
                "桌面 组件 隐藏 底部 widget completed",
            ),
            SettingsDestination(
                "appearance",
                "课表外观",
                "外观与显示",
                "appearance",
                keywords = "背景 照片 图片 取景 配色 透明 圆角 字体 高度 wallpaper photo appearance",
            ),
            SettingsDestination(
                "theme",
                "显示主题",
                "外观与显示 · 应用界面",
                "appearanceHub",
                "显示主题",
                "浅色 深色 夜间 跟随系统 theme dark light",
            ),
            SettingsDestination(
                "display",
                "课程显示",
                "外观与显示",
                "scheduleDisplay",
                keywords = "单双周 非本周 周六 周日 节数 教师 教室 网格 周末",
            ),
            SettingsDestination(
                "merge",
                "合并日程与课程",
                "外观与显示",
                "appearanceHub",
                "合并日程与课程",
                "投影 合并 merge agenda",
            ),
            SettingsDestination(
                "glass",
                "液态玻璃与动态效果",
                "外观与显示",
                "glassSettings",
                keywords = "玻璃 减少透明度 减少动态效果 动画 动态配色 liquid glass motion transparency",
            ),
            SettingsDestination(
                "widget",
                "桌面小组件",
                "显示与提醒",
                "widget",
                keywords = "今日 本周 周课表 单日日程 周日程 widget desktop",
            ),
            SettingsDestination(
                "reminders",
                "提醒设置",
                "显示与提醒",
                "remindersHub",
                keywords = "闹钟 通知 权限 强提醒 alarm notification reminder",
            ),
            SettingsDestination(
                "feedback",
                "提醒声音与震感",
                "提醒设置 · 共用设置",
                "reminderFeedback",
                keywords = "铃声 振动 震动 声音 触感 haptic sound vibration",
            ),
            SettingsDestination(
                "import",
                "教务与文件导入",
                "导入、备份与导出",
                "import",
                keywords = "学校 浏览器 桌面 模式 csv excel html 文件 import browser",
            ),
            SettingsDestination(
                "smart",
                "智能导入",
                "导入课表",
                "smartImport",
                keywords = "识别 截图 粘贴 表格 ai import screenshot",
            ),
            SettingsDestination(
                "backup",
                "备份与导出",
                "数据与工具",
                "dataHub",
                "备份与导出",
                "分享 恢复 备份 日历 ics export backup share",
            ),
            SettingsDestination("advanced", "课程工具", "数据与工具", "advanced", keywords = "调课 高级"),
            SettingsDestination(
                "general",
                "通用设置",
                "应用",
                "generalSettings",
                keywords = "语言 更新 浏览器 缓存 隐私 language update cache privacy",
            ),
            SettingsDestination("help", "常见问题", "应用", "help", keywords = "帮助 使用 help faq"),
            SettingsDestination(
                "about",
                "关于 iTimeTable",
                "应用",
                "about",
                keywords = "版本 开源 许可 作者 about version license",
            ),
        )

    fun find(query: String, translate: (String) -> String = { it }): List<SettingsDestination> {
        val terms =
            query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        return destinations
            .mapNotNull { item ->
                val titles =
                    listOf(item.title, translate(item.title)).map { it.lowercase(Locale.ROOT) }
                val other =
                    (item.path + " " + translate(item.path) + " " + item.keywords).lowercase(
                        Locale.ROOT
                    )
                if (!terms.all { term -> titles.any { term in it } || term in other }) null
                else {
                    val score =
                        terms.fold(0) { total, term ->
                            total +
                                when {
                                    titles.any { it == term } -> 100
                                    titles.any { it.startsWith(term) } -> 40
                                    titles.any { term in it } -> 20
                                    else -> 1
                                }
                        }
                    item to score
                }
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }
}
