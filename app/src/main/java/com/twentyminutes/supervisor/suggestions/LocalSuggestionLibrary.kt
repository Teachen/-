package com.twentyminutes.supervisor.suggestions

import java.time.Instant
import java.time.ZoneId

/** Fully offline fallback. Templates deliberately describe methods, not invented quotes. */
class LocalSuggestionLibrary {
    private data class Template(
        val periods: Set<DayPeriod>,
        val suggestion: SuggestionSet,
    )

    private enum class DayPeriod { MORNING, DAY, EVENING, NIGHT }

    fun suggest(
        request: SuggestionRequest,
        variation: Int = 0,
    ): SuggestionSet {
        val hour = Instant.ofEpochMilli(request.nowEpochMillis)
            .atZone(ZoneId.systemDefault())
            .hour
        val period = when (hour) {
            in 5..10 -> DayPeriod.MORNING
            in 11..16 -> DayPeriod.DAY
            in 17..21 -> DayPeriod.EVENING
            else -> DayPeriod.NIGHT
        }
        val candidates = templates.filter { period in it.periods }.ifEmpty { templates }
        val previousInsight = request.previous?.insight
        val seed = request.appLabel.hashCode() +
            request.activeMinutes * 31 +
            request.thresholdMinutes * 17 +
            variation
        var index = Math.floorMod(seed, candidates.size)
        if (candidates[index].suggestion.insight == previousInsight && candidates.size > 1) {
            index = (index + 1) % candidates.size
        }
        val selected = candidates[index].suggestion
        return selected.copy(source = SuggestionSource.LOCAL)
    }

    private fun local(
        insight: String,
        first: ActionSuggestion,
        second: ActionSuggestion,
    ) = SuggestionSet(insight, listOf(first, second), SuggestionSource.LOCAL)

    private val templates = listOf(
        Template(
            setOf(DayPeriod.MORNING),
            local(
                "高手不会先把清醒交给推荐流，而是先决定今天最重要的一件事。",
                ActionSuggestion("写下唯一重点", "在纸上或备忘录写下一件今天最值得完成的事，并补上第一步。", 3),
                ActionSuggestion("完成一个晨间块", "把手机放到另一个房间，用接下来半小时推进那件最重要的事。", 30),
            ),
        ),
        Template(
            setOf(DayPeriod.MORNING),
            local(
                "真正拉开差距的往往不是更忙，而是更早进入有明确产出的工作。",
                ActionSuggestion("清空桌面", "收走无关物品，只留下下一项任务需要的东西。", 5),
                ActionSuggestion("二十五分钟专注", "选一个小任务，设好 25 分钟专注块，结束后再决定是否继续。", 25),
            ),
        ),
        Template(
            setOf(DayPeriod.MORNING, DayPeriod.DAY),
            local(
                "厉害的人会保护注意力，把零碎时间换成身体和头脑的可用状态。",
                ActionSuggestion("走动并喝水", "离开座位喝一杯水，走到窗边活动肩颈。", 5),
                ActionSuggestion("整理下一步", "用十分钟列出接下来最重要的三步，删掉一项不必要的事。", 10),
            ),
        ),
        Template(
            setOf(DayPeriod.DAY),
            local(
                "长期主义者不要求每一刻都高效，但会主动决定休息怎样结束。",
                ActionSuggestion("真正休息十分钟", "闭眼、远眺或散步，不额外打开另一个信息流。", 10),
                ActionSuggestion("完成一件拖延小事", "挑一件五分钟内能收尾的小事，做完就划掉。", 15),
            ),
        ),
        Template(
            setOf(DayPeriod.DAY),
            local(
                "高手会把时间投给能累积的东西，而不只是让当下更快过去。",
                ActionSuggestion("练习一项基本功", "读、写、练或复盘二十分钟，只选一个具体动作。", 20),
                ActionSuggestion("联系一个重要的人", "给一位重要的人发消息或打电话，专注交流二十分钟。", 20),
            ),
        ),
        Template(
            setOf(DayPeriod.DAY),
            local(
                "忙不是价值本身；清楚知道下一步的人，才更容易把时间变成结果。",
                ActionSuggestion("关掉一个循环", "找出今天反复想到却没推进的一件事，写下下一步和截止时间。", 8),
                ActionSuggestion("做一轮桌面整理", "只整理眼前一米范围，让接下来的工作少一个干扰。", 15),
            ),
        ),
        Template(
            setOf(DayPeriod.DAY, DayPeriod.EVENING),
            local(
                "别人用算法填满空隙，高手会先决定这个空隙要服务什么。",
                ActionSuggestion("补充一点能量", "吃点合适的东西或喝水，不看新内容，让注意力降下来。", 10),
                ActionSuggestion("推进个人项目", "打开你真正想推进的项目，完成一个看得见的小步骤。", 30),
            ),
        ),
        Template(
            setOf(DayPeriod.EVENING),
            local(
                "高质量的晚上通常不是塞满安排，而是留出一段不被推荐流接管的时间。",
                ActionSuggestion("散步十五分钟", "把手机留在家里或口袋里，去外面走一圈并观察周围。", 15),
                ActionSuggestion("安排一个晚间专注块", "关掉提示，用半小时阅读、学习或完成一件家事。", 30),
            ),
        ),
        Template(
            setOf(DayPeriod.EVENING),
            local(
                "厉害的人也会放松，但他们更愿意选择让自己恢复的放松方式。",
                ActionSuggestion("准备一个简单环境", "收起桌面、调暗一盏灯，为接下来的休息做无屏准备。", 6),
                ActionSuggestion("和家人朋友聊一会儿", "找一个人认真聊十五分钟，不边聊边刷。", 15),
            ),
        ),
        Template(
            setOf(DayPeriod.EVENING),
            local(
                "会休息是一种能力：主动结束输入，身体才知道一天正在收尾。",
                ActionSuggestion("拉伸肩颈", "离开屏幕做几组缓慢拉伸，让呼吸和姿势都松下来。", 8),
                ActionSuggestion("完成睡前清单", "洗澡、准备明天的东西，再决定今晚几点放下手机。", 25),
            ),
        ),
        Template(
            setOf(DayPeriod.NIGHT),
            local(
                "真正重视明天的人，会在今晚替明天的自己减少一点阻力。",
                ActionSuggestion("写下明天第一件事", "只写一行：明天起床后最先做什么。", 2),
                ActionSuggestion("准备明天的物品", "把衣物、文件或早餐所需物品放到明早顺手的位置。", 10),
            ),
        ),
        Template(
            setOf(DayPeriod.NIGHT),
            local(
                "高手管理的不只是时间，还有第二天的清醒程度。",
                ActionSuggestion("开始无屏收尾", "把手机放到够不到的位置，先去洗漱或换衣服。", 10),
                ActionSuggestion("提前躺下十分钟", "关灯躺好，用呼吸或轻音乐代替新的信息输入。", 10),
            ),
        ),
        Template(
            setOf(DayPeriod.NIGHT, DayPeriod.EVENING),
            local(
                "今天已经发生的事不必用更多刷屏消化，你可以选择怎样结束它。",
                ActionSuggestion("复盘一句", "写下今天做成的一件事，以及明天值得继续的一点。", 4),
                ActionSuggestion("进入休息状态", "收拾设备、洗漱并调暗屏幕，给今天一个明确终点。", 20),
            ),
        ),
        Template(
            setOf(DayPeriod.MORNING, DayPeriod.DAY, DayPeriod.EVENING, DayPeriod.NIGHT),
            local(
                "有意识地停一下，本身就是把方向盘拿回来。",
                ActionSuggestion("先离开三十秒", "站起来远离屏幕，慢慢呼吸，让下一次选择不是自动发生。", 1),
                ActionSuggestion("写下真正想做的事", "选一件现在就能开始、做完会有满足感的事，立刻做前五分钟。", 10),
            ),
        ),
    )
}
