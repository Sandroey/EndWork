package com.example.mpfor200.screens.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Actual pure planner entry; never reads or writes SettingsManager. */
class AppSettingPlannerTest {
    @Test fun negatedCommandsDoNotProposeEitherToggle() {
        for (raw in listOf(
            "不要启用云端滤镜", "不启用自动发布", "别启用自动定位开关",
            "不许开启云端滤镜", "请勿打开水印", "不关闭署名水印",
            "不要打开水印", "不要关闭自动发布", "不用使用云端滤镜",
            "不是不启用自动发布", "能不能不要开启云端滤镜"
        )) {
            assertNull(raw, AppSettingPlanner.plan(raw))
        }
    }

    @Test fun unpunctuatedAndPoliteQuestionsLocateRatherThanMutate() {
        for ((raw, target) in listOf(
            "水印要打开吗" to AppSettingTarget.WATERMARK,
            "打开水印吗" to AppSettingTarget.WATERMARK,
            "打开水印？！" to AppSettingTarget.WATERMARK,
            "要不要打开水印" to AppSettingTarget.WATERMARK,
            "水印是否开启" to AppSettingTarget.WATERMARK,
            "请问水印要打开吗" to AppSettingTarget.WATERMARK,
            "如果我打开自动发布会怎么样" to AppSettingTarget.AUTO_PUBLISH,
            "自动发布可以开启吗" to AppSettingTarget.AUTO_PUBLISH,
            "帮我看看怎么关闭自动发布" to AppSettingTarget.AUTO_PUBLISH,
            "请帮我解释开启云端滤镜" to AppSettingTarget.CLOUD_FILTERS,
            "能不能打开水印" to AppSettingTarget.WATERMARK,
            "开启云端滤镜会收费吗" to AppSettingTarget.CLOUD_FILTERS,
            "水印怎么开？" to AppSettingTarget.WATERMARK,
            "拍照定位在哪" to AppSettingTarget.AUTO_LOCATION
        )) {
            assertEquals(raw, AppSettingPlan(target), AppSettingPlanner.plan(raw))
        }
    }

    @Test fun quotedConditionalCompoundAndCompletedTextNeverBecomesACommand() {
        for ((raw, target) in listOf(
            "如果我同意，打开自动发布" to AppSettingTarget.AUTO_PUBLISH,
            "打开自动发布，前提是我同意" to AppSettingTarget.AUTO_PUBLISH,
            "要是我同意就开启云端滤镜" to AppSettingTarget.CLOUD_FILTERS,
            "如果我打开自动发布会怎么样" to AppSettingTarget.AUTO_PUBLISH,
            "他说“关闭自动发布”" to AppSettingTarget.AUTO_PUBLISH,
            "“打开水印”是什么意思" to AppSettingTarget.WATERMARK,
            "「开启云端滤镜」" to AppSettingTarget.CLOUD_FILTERS,
            "我已经打开水印了" to AppSettingTarget.WATERMARK,
            "自动发布关闭了" to AppSettingTarget.AUTO_PUBLISH,
            "打开水印，拍张照片" to AppSettingTarget.WATERMARK,
            "关闭本地滤镜" to AppSettingTarget.CLOUD_FILTERS,
            "打开拍摄滤镜设置" to AppSettingTarget.CLOUD_FILTERS
        )) {
            assertEquals(raw, AppSettingPlan(target), AppSettingPlanner.plan(raw))
        }
    }

    @Test fun fullDirectAndDelegatedCommandsKeepTheirExactTargetAndPolarity() {
        for ((raw, expected) in listOf(
            "打开水印" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "关闭署名水印" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "帮我打开水印" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "可以帮我打开水印吗？" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "请问，能帮我打开水印吗？" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "能不能帮我关闭水印" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "请把水印打开" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "水印关闭吧" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "打开自动发布作品" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, true),
            "关闭自动发布" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "帮我开启自动记录拍摄地点" to AppSettingPlan(AppSettingTarget.AUTO_LOCATION, true),
            "关掉拍照定位" to AppSettingPlan(AppSettingTarget.AUTO_LOCATION, false),
            "开启云端滤镜" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, true),
            "切回本地滤镜" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false),
            "切换成云端滤镜" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, true),
            "开启本地滤镜" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false),
            "请帮我关闭自动发布，可以吗" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false)
        )) {
            assertEquals(raw, expected, AppSettingPlanner.plan(raw))
        }
    }

    @Test fun bareSettingsAreLocateOnlyAndUnrelatedRoutesRemainUntouched() {
        for ((raw, target) in listOf(
            "水印" to AppSettingTarget.WATERMARK,
            "署名水印？" to AppSettingTarget.WATERMARK,
            "自动发布作品" to AppSettingTarget.AUTO_PUBLISH,
            "自动记录拍摄地点" to AppSettingTarget.AUTO_LOCATION,
            "云端滤镜" to AppSettingTarget.CLOUD_FILTERS,
            "清除图片缓存" to AppSettingTarget.CLEAR_CACHE,
            "版本号" to AppSettingTarget.ABOUT
        )) {
            val plan = AppSettingPlanner.plan(raw)
            assertEquals(raw, AppSettingPlan(target), plan)
            assertTrue(raw, plan!!.isLocateOnly)
        }
        for (raw in listOf(
            "怎么去除照片上的水印", "推荐南京的拍摄地点", "关于夜景构图怎么拍",
            "关闭水印并打开地图", "帮我打开系统设置", "开启水印同时关闭云端滤镜"
        )) {
            assertNull(raw, AppSettingPlanner.plan(raw))
        }
    }

    @Test fun narrowlyFramedColloquialCommandsKeepTheExactTargetAndPolarity() {
        for ((raw, expected) in listOf(
            "请帮我把自动发布关了" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "把自动发布关了" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "自动发布关掉，谢谢" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "麻烦你给我关掉自动发布" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "关掉自动发布啊" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "自动发布关掉哈" to AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false),
            "麻烦帮我把水印开起来" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "请开水印，谢谢" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "水印麻烦打开" to AppSettingPlan(AppSettingTarget.WATERMARK, true),
            "帮我把水印关了" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "把水印给关掉" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "关水印呗" to AppSettingPlan(AppSettingTarget.WATERMARK, false),
            "云端滤镜关了吧" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false),
            "请帮我把云端滤镜关了" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false),
            "从云端滤镜切回本地" to AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false)
        )) {
            assertEquals(raw, expected, AppSettingPlanner.plan(raw))
        }
    }

    @Test fun colloquialSyntaxCannotTurnNegationsReportsQuotesOrConditionsIntoToggles() {
        for (raw in listOf(
            "不要帮我把水印关了", "别把自动发布关了", "帮我别把水印关了",
            "不想开水印，谢谢", "不要关水印呗", "不要从云端滤镜切回本地",
            "如果我同意，帮我把水印关了", "把自动发布关了，前提是我同意",
            "如果我同意，自动发布关掉，谢谢", "如果有必要，麻烦你给我关掉自动发布",
            "要是关掉自动发布啊，后面还能发吗", "如果从云端滤镜切回本地会怎么样",
            "他说‘水印麻烦打开’", "请解释‘请开水印，谢谢’", "他说：帮我把水印关了",
            "‘把水印给关掉’该怎么翻译", "‘麻烦帮我把水印开起来’是什么意思",
            "他说‘从云端滤镜切回本地’", "我已经把水印关了", "我把自动发布关了",
            "水印关了", "自动发布关了啊", "云端滤镜关了哈", "水印开起来了",
            "云端滤镜关了吧？", "关水印呗？", "自动发布关掉，谢谢？",
            "水印麻烦打开吗", "关闭本地滤镜啊", "把本地滤镜给关掉",
            "帮我把本地滤镜关了", "从本地滤镜切回云端", "请帮我把云端滤镜关了再开启水印"
        )) {
            assertNull(raw, AppSettingPlanner.plan(raw)?.desiredToggle)
        }
        // A simple completed report is still an ordinary locate-only plan.
        assertEquals(AppSettingPlan(AppSettingTarget.WATERMARK), AppSettingPlanner.plan("水印关了"))
        assertEquals(AppSettingPlan(AppSettingTarget.AUTO_PUBLISH), AppSettingPlanner.plan("自动发布关了啊"))
    }
}
